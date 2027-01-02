// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IIcon;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.client.render.RenderNetworkQuantumNode;
import com.miaokatze.gtswn.common.block.BlockNetworkQuantumNode;
import com.miaokatze.gtswn.common.items.ItemBlockNetworkQuantumNode;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.gtswn.register.BlockRegistrar;

import appeng.api.AEApi;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.events.MENetworkBootingStatusChange;
import appeng.api.networking.events.MENetworkCellArrayUpdate;
import appeng.api.networking.events.MENetworkChannelsChanged;
import appeng.api.networking.events.MENetworkControllerChange;
import appeng.api.networking.events.MENetworkCraftingCpuChange;
import appeng.api.networking.events.MENetworkEventSubscribe;
import appeng.api.networking.events.MENetworkPostCacheConstruction;
import appeng.api.networking.events.MENetworkPowerIdleChange;
import appeng.api.networking.events.MENetworkPowerStatusChange;
import appeng.api.networking.events.MENetworkPowerStorage;
import appeng.api.networking.events.MENetworkSecurityChange;
import appeng.api.networking.events.MENetworkStorageEvent;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.networking.ticking.ITickManager;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.ticking.TickingRequest;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartCollisionHelper;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartRenderHelper;
import appeng.api.parts.PartItemStack;
import appeng.api.util.AECableType;
import appeng.api.util.AEColor;
import appeng.integration.IntegrationRegistry;
import appeng.integration.IntegrationType;
import appeng.integration.abstraction.IFMP;
import appeng.parts.networking.PartCable;
import appeng.tile.networking.TileCableBus;
import appeng.util.Platform;
import codechicken.multipart.TileMultipart;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

/** A quantum center installed in the native cable bus. */
public final class QuantumNodePart extends PartCable implements IGridTickable {

    private static final TickingRequest TICK_REQUEST = new TickingRequest(20, 400, false, false);
    private static final ThreadLocal<PlacementState> PLACEMENT = new ThreadLocal<>();
    /** Coalesced per-anchor channel-change rechecks drained at ServerTickEvent END after AE2 finalizes channels. */
    private static final Map<AnchorKey, QuantumNodePart> PENDING_CHANNEL_RECHECKS = new HashMap<>();

    private final TileEntityNetworkQuantumNode quantumNode = new TileEntityNetworkQuantumNode();
    private boolean inWorld;
    private boolean gridActivated;
    private boolean removingFromWorld;
    private int lastUsedChannels = -1;

    public QuantumNodePart(ItemBlockNetworkQuantumNode item) {
        // PartCable's constructor requires an AE ItemMultiPart. Replace its item and proxy representation immediately.
        super(
            AEApi.instance()
                .definitions()
                .parts()
                .cableGlass()
                .stack(AEColor.Transparent, 1));
        initializeItem(item);
    }

    void initializeItem(ItemBlockNetworkQuantumNode item) {
        setItemStack(new ItemStack(item));
        getProxy().setColor(AEColor.Transparent);
        getProxy().setFlags(GridFlags.DENSE_CAPACITY);
        getProxy().setIdlePowerUsage(PowerMultiplier.CONFIG.divide(Config.quantumNodeIdlePowerUsage));
    }

    public static ItemStack identityStack() {
        return new ItemStack(BlockRegistrar.networkQuantumNode);
    }

    public TileEntityNetworkQuantumNode quantumNode() {
        return this.quantumNode;
    }

    public static QuantumNodePart centerOf(TileEntity tile) {
        if (!(tile instanceof IPartHost host)) return null;
        if (!(tile instanceof TileCableBus)) {
            IFMP fmp = IntegrationRegistry.INSTANCE.getInstanceIfEnabled(IntegrationType.FMP);
            // FMP validates a replacement before its IPartHost delegate is bound.
            if (fmp != null && tile instanceof TileMultipart) host = fmp.getCableContainer(tile);
        }
        return centerIn(tile, host);
    }

    static QuantumNodePart centerIn(TileEntity tile, IPartHost host) {
        // A retired multipart tile can still list a container that has moved to its replacement.
        if (host == null || (host != tile && host.getTile() != tile)) return null;
        IPart center = host.getPart(ForgeDirection.UNKNOWN);
        return center instanceof QuantumNodePart part ? part : null;
    }

    public static TileEntityNetworkQuantumNode find(TileEntity tile) {
        if (tile instanceof TileEntityNetworkQuantumNode oldNode) return oldNode;
        QuantumNodePart part = centerOf(tile);
        return part == null ? null : part.quantumNode();
    }

    /** Install one trusted center and keep existing side parts and facades intact if placement fails. */
    public static boolean installConfigured(TileCableBus host, EntityPlayer player,
        Consumer<TileEntityNetworkQuantumNode> configure) {
        if (host.getWorldObj() == null || host.getWorldObj().isRemote || host.getPart(ForgeDirection.UNKNOWN) != null)
            return false;
        PlacementState previous = PLACEMENT.get();
        PlacementState placement = new PlacementState(host, configure);
        boolean committed = false;
        PLACEMENT.set(placement);
        try {
            ForgeDirection side = host.addPart(identityStack(), ForgeDirection.UNKNOWN, player);
            committed = side == ForgeDirection.UNKNOWN && placement.part != null
                && centerOf(host) == placement.part
                && host.getWorldObj()
                    .getTileEntity(host.xCoord, host.yCoord, host.zCoord) == host;
            return committed;
        } finally {
            if (previous == null) PLACEMENT.remove();
            else PLACEMENT.set(previous);
            if (!committed && placement.part != null && centerOf(host) == placement.part) {
                host.removePart(ForgeDirection.UNKNOWN, true);
                host.markForSave();
                host.markForUpdate();
                host.notifyNeighbors();
            }
        }
    }

    private static final class PlacementState {

        private final TileCableBus host;
        private final Consumer<TileEntityNetworkQuantumNode> configure;
        private QuantumNodePart part;

        private PlacementState(TileCableBus host, Consumer<TileEntityNetworkQuantumNode> configure) {
            this.host = host;
            this.configure = configure;
        }
    }

    @Override
    public void setPartHostInfo(ForgeDirection side, IPartHost host, TileEntity tile) {
        super.setPartHostInfo(side, host, tile);
        this.quantumNode.attachNativePart(this, tile);
    }

    @Override
    public void onPlacement(EntityPlayer player, ItemStack held, ForgeDirection side) {
        PlacementState placement = PLACEMENT.get();
        TileEntity tile = getTile();
        if (placement == null || placement.part != null
            || tile != placement.host
            || tile.getWorldObj() == null
            || tile.getWorldObj().isRemote
            || centerOf(tile) != this) {
            super.onPlacement(player, held, side);
            return;
        }
        placement.part = this;
        super.onPlacement(player, held, side);
        placement.configure.accept(this.quantumNode);
    }

    @Override
    public void addToWorld() {
        if (this.inWorld) return;
        this.inWorld = true;
        if (this.quantumNode.hasAnchor()) {
            activateBoundGrid(false);
        } else {
            this.quantumNode.nativePartReady();
        }
    }

    public void activateBoundGrid() {
        activateBoundGrid(true);
    }

    private void activateBoundGrid(boolean connectExistingSides) {
        if (!this.inWorld || this.gridActivated || !this.quantumNode.hasAnchor()) return;
        this.gridActivated = true;
        try {
            this.quantumNode.nativePartReady();
            super.addToWorld();
            this.quantumNode.nativePartBound(connectExistingSides);
            wakeNativePart();
        } catch (RuntimeException | Error failure) {
            removeFromWorld();
            throw failure;
        }
    }

    public void wakeNativePart() {
        if (this.removingFromWorld) return;
        IGridNode node = getGridNode();
        if (node == null || node.getGrid() == null) return;
        ITickManager tickManager = node.getGrid()
            .getCache(ITickManager.class);
        if (tickManager != null) tickManager.wakeDevice(node);
    }

    @Override
    public void gridChanged() {
        super.gridChanged();
        quantumNode.sharedColdGridChanged();
        if (!quantumNode.isLinked()) quantumNode.requestImmediateMaintenance();
        else wakeNativePart();
    }

    @Override
    public void removeFromWorld() {
        if (this.removingFromWorld) return;
        this.removingFromWorld = true;
        this.inWorld = false;
        this.gridActivated = false;
        QuantumSharedBridgeHub.Branch departing = null;
        try {
            departing = this.quantumNode.nativePartRemoved();
        } finally {
            try {
                super.removeFromWorld();
            } finally {
                try {
                    this.quantumNode.nativePartRemovalComplete(departing);
                } finally {
                    this.removingFromWorld = false;
                }
            }
        }
    }

    @Override
    public IGridNode getGridNode() {
        // A native neighbor or storage callback can rediscover this host while its proxy is being retired.
        return this.removingFromWorld ? null : super.getGridNode();
    }

    @Override
    public IGridNode getGridNode(ForgeDirection side) {
        return getGridNode();
    }

    @Override
    public TickingRequest getTickingRequest(IGridNode node) {
        return TICK_REQUEST;
    }

    @Override
    public TickRateModulation tickingRequest(IGridNode node, int ticksSinceLastCall) {
        return this.quantumNode.maintainNativePart();
    }

    private int currentMaxUsedChannels() {
        IGridNode node = getGridNode();
        if (node == null) return -1;
        int max = 0;
        for (appeng.api.networking.IGridConnection connection : node.getConnections()) {
            max = Math.max(max, connection.getUsedChannels());
        }
        return max;
    }

    // AE registers listeners on its actual grid machine, which is this part.
    @MENetworkEventSubscribe
    public void onAe2ChannelsChanged(MENetworkChannelsChanged event) {
        this.quantumNode.onAe2ChannelsChanged(event);
        int used = currentMaxUsedChannels();
        boolean changed = used != this.lastUsedChannels;
        if (changed) {
            this.lastUsedChannels = used;
        }
        if (!this.quantumNode.hasAnchor()) return;
        if (!this.quantumNode.isLinked()) {
            this.quantumNode.requestImmediateMaintenance();
            return;
        }
        scheduleChannelRecheck(this);
    }

    static void scheduleChannelRecheck(QuantumNodePart part) {
        if (part == null || part.removingFromWorld) return;
        TileEntityNetworkQuantumNode qn = part.quantumNode;
        if (!qn.hasAnchor()) return;
        AnchorKey key = new AnchorKey(qn.getAnchorDim(), qn.getAnchorX(), qn.getAnchorY(), qn.getAnchorZ());
        if (PENDING_CHANNEL_RECHECKS.putIfAbsent(key, part) == null) {
            invalidateStatsForPart(part, key);
        }
    }

    private static void invalidateStatsForPart(QuantumNodePart part, AnchorKey key) {
        QuantumNetworkStatsCache.invalidate(key);
        IGridNode node = part.getProxy() == null ? null : part.getGridNode();
        if (node != null) {
            IGrid grid = node.getGrid();
            if (grid != null) {
                QuantumNetworkStatsCache.invalidateGrid(grid);
            }
        }
    }

    /** Drain coalesced channel-change rechecks at tick END so overload checks never miss a same-bucket transition. */
    public static void drainPendingChannelRechecks() {
        if (PENDING_CHANNEL_RECHECKS.isEmpty()) return;
        List<Map.Entry<AnchorKey, QuantumNodePart>> pending = new ArrayList<>(PENDING_CHANNEL_RECHECKS.entrySet());
        PENDING_CHANNEL_RECHECKS.clear();
        for (Map.Entry<AnchorKey, QuantumNodePart> entry : pending) {
            AnchorKey key = entry.getKey();
            QuantumNodePart part = entry.getValue();
            invalidateStatsForPart(part, key);
            if (!part.removingFromWorld && part.quantumNode.hasAnchor()) {
                part.quantumNode.requestImmediateMaintenance();
            }
        }
    }

    public static void clearPendingChannelRechecks() {
        PENDING_CHANNEL_RECHECKS.clear();
    }

    public static void clearPendingChannelRechecks(int dimension) {
        if (PENDING_CHANNEL_RECHECKS.isEmpty()) return;
        PENDING_CHANNEL_RECHECKS.entrySet()
            .removeIf(
                e -> e.getKey()
                    .getDimension() == dimension);
    }

    @MENetworkEventSubscribe
    public void onAe2ControllerChange(MENetworkControllerChange event) {
        this.quantumNode.onAe2ControllerChange(event);
        if (!this.quantumNode.isLinked()) this.quantumNode.requestImmediateMaintenance();
        else wakeNativePart();
    }

    @MENetworkEventSubscribe
    public void onAe2PowerStatusChange(MENetworkPowerStatusChange event) {
        this.quantumNode.onAe2PowerStatusChange(event);
    }

    @MENetworkEventSubscribe
    public void onAe2PowerIdleChange(MENetworkPowerIdleChange event) {
        this.quantumNode.onAe2PowerIdleChange(event);
    }

    @MENetworkEventSubscribe
    public void onAe2PowerStorage(MENetworkPowerStorage event) {
        this.quantumNode.onAe2PowerStorage(event);
    }

    @MENetworkEventSubscribe
    public void onAe2StorageEvent(MENetworkStorageEvent event) {
        this.quantumNode.onAe2StorageEvent(event);
    }

    @MENetworkEventSubscribe
    public void onAe2SecurityChange(MENetworkSecurityChange event) {
        this.quantumNode.onAe2SecurityChange(event);
        this.quantumNode.wakeForSecurityChange();
    }

    @MENetworkEventSubscribe
    public void onAe2CraftingCpuChange(MENetworkCraftingCpuChange event) {
        this.quantumNode.onAe2CraftingCpuChange(event);
    }

    @MENetworkEventSubscribe
    public void onAe2CellArrayUpdate(MENetworkCellArrayUpdate event) {
        this.quantumNode.onAe2CellArrayUpdate(event);
    }

    @MENetworkEventSubscribe
    public void onAe2BootingStatusChange(MENetworkBootingStatusChange event) {
        this.quantumNode.onAe2BootingStatusChange(event);
        wakeNativePart();
    }

    @MENetworkEventSubscribe
    public void onAe2GridCreated(MENetworkPostCacheConstruction event) {
        this.quantumNode.onAe2GridCreated(event);
        wakeNativePart();
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        this.quantumNode.readNativePartNBT(tag);
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        this.quantumNode.writeNativePartNBT(tag);
    }

    @Override
    public void writeToStream(ByteBuf data) throws IOException {
        data.writeByte(this.quantumNode.getColorIndex());
        data.writeBoolean(this.quantumNode.isLinked());
        data.writeByte(this.quantumNode.computeConnectedSidesMask());
    }

    @Override
    public boolean readFromStream(ByteBuf data) throws IOException {
        boolean changed = this.quantumNode
            .readNativePartVisual(data.readUnsignedByte(), data.readBoolean(), data.readUnsignedByte() & 0x3f);
        TileEntity host = getTile();
        World world = host == null ? null : host.getWorldObj();
        if (world != null && world.isRemote) {
            GTSimpleWirelessNetwork.proxy.handleSyncQuantumNodeVisual(world, this.quantumNode);
        }
        return changed;
    }

    @Override
    public ItemStack getItemStack(PartItemStack type) {
        return type == PartItemStack.Wrench || type == PartItemStack.Break ? null
            : new ItemStack(getItemStack().getItem());
    }

    @Override
    public void getDrops(List<ItemStack> drops, boolean wrenched) {
        this.quantumNode.collectRecoveredPartDrops(drops);
    }

    @Override
    public boolean changeColor(AEColor color, EntityPlayer player) {
        return false;
    }

    @Override
    public AECableType getCableConnectionType() {
        return AECableType.DENSE;
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection side) {
        return getCableConnectionType();
    }

    @Override
    public boolean isConnected(ForgeDirection side) {
        if (side == ForgeDirection.UNKNOWN) return false;
        IGridNode node = getGridNode();
        if (node != null) return node.getConnectedSides()
            .contains(side);
        return (this.quantumNode.getConnectedSidesMask() & 1 << side.ordinal()) != 0;
    }

    @Override
    public boolean onPartActivate(EntityPlayer player, Vec3 hit) {
        if (player.getHeldItem() != null) return false;
        if (!player.worldObj.isRemote) {
            String key = this.quantumNode.isLinked() ? "gtswn.chat.quantum.node_online"
                : this.quantumNode.getOfflineReason() == TileEntityNetworkQuantumNode.OfflineReason.NONE
                    ? "gtswn.chat.quantum.node_offline"
                    : this.quantumNode.getOfflineReasonKey();
            player.addChatComponentMessage(new ChatComponentTranslation(key));
            QuantumConnectionInfo.node(player, this.quantumNode);
        }
        return true;
    }

    @Override
    public void securityBreak() {
        TileEntity tile = getTile();
        IPartHost host = getHost();
        if (this.removingFromWorld || tile == null
            || tile.getWorldObj() == null
            || tile.getWorldObj().isRemote
            || host == null
            || host.getPart(ForgeDirection.UNKNOWN) != this) return;
        host.removePart(ForgeDirection.UNKNOWN, false);
        if (host.getPart(ForgeDirection.UNKNOWN) == this) return;
        List<ItemStack> drops = new ArrayList<>();
        getDrops(drops, false);
        if (!drops.isEmpty()) {
            Platform.spawnDrops(tile.getWorldObj(), tile.xCoord, tile.yCoord, tile.zCoord, drops);
        }
        if (host.isEmpty()) host.cleanup();
    }

    @Override
    public void getBoxes(IPartCollisionHelper helper) {
        double min = QuantumNodeGeometry.CORE_MIN * 16;
        double max = QuantumNodeGeometry.CORE_MAX * 16;
        helper.addBox(min, min, min, max, max, max);
        IPartHost host = getHost();
        if (host == null) return;
        TileEntity tile = getTile();
        int mask = tile != null && tile.getWorldObj() != null && !tile.getWorldObj().isRemote
            ? this.quantumNode.computeConnectedSidesMask()
            : this.quantumNode.getConnectedSidesMask();
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if ((mask & 1 << side.ordinal()) == 0) continue;
            double[] bounds = QuantumNodeGeometry.armBounds(side, host.getPart(side));
            if (bounds == null) continue;
            helper
                .addBox(bounds[0] * 16, bounds[1] * 16, bounds[2] * 16, bounds[3] * 16, bounds[4] * 16, bounds[5] * 16);
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderStatic(int x, int y, int z, IPartRenderHelper helper, RenderBlocks renderer) {
        RenderNetworkQuantumNode.renderPart(x, y, z, this, helper, renderer);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderInventory(IPartRenderHelper helper, RenderBlocks renderer) {
        RenderNetworkQuantumNode.INSTANCE.renderInventoryBlock(BlockRegistrar.networkQuantumNode, 0, 0, renderer);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getBreakingTexture() {
        return ((BlockNetworkQuantumNode) BlockRegistrar.networkQuantumNode)
            .getLayerIcon(this.quantumNode.isLinkedClient(), 0, this.quantumNode.getColorIndex());
    }
}
