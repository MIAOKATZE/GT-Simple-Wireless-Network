// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.assembly;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.UUID;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyAdapter;
import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblySession;
import com.miaokatze.gtswn.common.quantum.QuantumTileLifecycle;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.core.AppEng;
import appeng.core.sync.GuiBridge;
import appeng.items.tools.quartz.ToolQuartzCuttingKnife;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** Shared AE lifecycle and durable identity for the two physical member types. */
public final class MatrixAssemblyPort {

    private final MatrixAssemblyMember member;
    private final MatrixPatternInventory patterns = new MatrixPatternInventory(this);
    private UUID memberId = UUID.randomUUID();
    private AENetworkProxy proxy;
    private OrderedAssemblyGroup group;
    private boolean patternChange = true;
    private boolean wasActive;
    private NBTTagCompound preservedRoot;
    private String fault = "";
    private String faultDetail = "";
    private int connectionMask;
    private NBTTagCompound restoredLedger;
    private boolean dropped;
    private MatrixMirrorLink mirrorLink;
    private String customName;
    private boolean terminalHidden;

    public MatrixAssemblyPort(MatrixAssemblyMember member) {
        this.member = member;
    }

    public MatrixAssemblyMember member() {
        return member;
    }

    private boolean terminalSource() {
        return !member.matrixMirror() && group != null && !group.isMirror() && group.master() == member;
    }

    boolean terminalVisible() {
        return terminalSource() && !terminalHidden;
    }

    // The preference belongs to the physical pattern bank. Changing it must not invalidate crafting or wake a batch.
    public boolean setTerminalVisible(boolean visible) {
        boolean hidden = !visible;
        if (!terminalSource() || preservedRoot != null || terminalHidden == hidden) return false;
        terminalHidden = hidden;
        if (member.getBaseMetaTileEntity() != null) member.getBaseMetaTileEntity()
            .markDirty();
        return true;
    }

    public String customName() {
        return customName;
    }

    public void customName(String name) {
        // Names belong to physical members, independently of their shared pattern bank or batch lock.
        if (preservedRoot != null) return;
        String next = name == null || name.isEmpty() ? null : name;
        if (java.util.Objects.equals(customName, next)) return;
        customName = next;
        if (member.getBaseMetaTileEntity() != null) member.getBaseMetaTileEntity()
            .markDirty();
    }

    public String displayName() {
        return customName == null ? ((IMetaTileEntity) member).getLocalName() : customName;
    }

    public String rawDisplayName() {
        return customName == null ? defaultNameKey() : customName;
    }

    public String defaultNameKey() {
        if (member.matrixFluid()) {
            return member.matrixMirror() ? "gtswn.matrix.fluid.mirror.name" : "gtswn.matrix.fluid.name";
        }
        return member.matrixMirror() ? "gtswn.matrix.item.mirror.name" : "gtswn.matrix.item.name";
    }

    public boolean isQuartzCuttingKnife(EntityPlayer player) {
        if (player == null || player.inventory == null) return false;
        ItemStack held = player.inventory.getCurrentItem();
        return held != null && held.getItem() instanceof ToolQuartzCuttingKnife;
    }

    @FunctionalInterface
    interface RenamerOpener {

        void open(IGregTechTileEntity tile, EntityPlayer player, ForgeDirection side);
    }

    static RenamerOpener renamerOpener = (tile, player, side) -> player.openGui(
        AppEng.instance(),
        GuiBridge.GUI_RENAMER.ordinal() << 5 | side.ordinal(),
        tile.getWorld(),
        tile.getXCoord(),
        tile.getYCoord(),
        tile.getZCoord());

    public boolean openRenamer(IGregTechTileEntity tile, EntityPlayer player, ForgeDirection side) {
        ItemStack held = player.inventory.getCurrentItem();
        if (held == null || !(held.getItem() instanceof ToolQuartzCuttingKnife)) return false;
        if (ForgeEventFactory.onItemUseStart(player, held, 1) <= 0) return false;
        if (tile.isServerSide()) {
            renamerOpener.open(tile, player, side);
        }
        return true;
    }

    public UUID memberId() {
        return memberId;
    }

    public MatrixPatternInventory patterns() {
        return patterns;
    }

    public OrderedAssemblyGroup group() {
        return group;
    }

    public void bind(OrderedAssemblyGroup next) {
        if (group == next) return;
        boolean wasMaster = group != null && group.master() == member;
        boolean nextMaster = next != null && next.master() == member;
        group = next;
        if (next != null) next.networkChanged();
        if (next != null) restoredLedger = null;
        patternChange = true;
        // AE classifies channel requirements when a node joins its path cache.
        // A newly elected master may already be connected, so recreate only on a real role change.
        boolean rebuild = wasMaster != nextMaster && proxy != null && proxy.isReady();
        if (rebuild) {
            // invalidate clears ready and destroys the node, including its native security identity.
            NBTTagCompound nodeData = new NBTTagCompound();
            proxy.writeToNBT(nodeData);
            proxy.invalidate();
            proxy.readFromNBT(nodeData);
        }
        getProxy().setFlags(nextMaster ? new GridFlags[] { GridFlags.REQUIRE_CHANNEL } : new GridFlags[0]);
        refreshConnectionSides();
        if (rebuild && !member.matrixMirror()) getProxy().onReady();
        wake();
    }

    public AENetworkProxy getProxy() {
        if (proxy == null) {
            proxy = new AENetworkProxy(
                (IGridProxyable) member,
                "matrixProxy",
                ((IMetaTileEntity) member).getStackForm(1),
                true);
            proxy.setValidSides(validSides());
            proxy.setIdlePowerUsage(1.0);
        }
        return proxy;
    }

    public IGridNode node() {
        return member.matrixMirror() ? null : getProxy().getNode();
    }

    public DimensionalCoord location() {
        return new DimensionalCoord((TileEntity) member.getBaseMetaTileEntity());
    }

    public void ready() {
        if (!member.matrixMirror()) getProxy().onReady();
        OrderedAssemblyGroup.refreshTopology(member);
    }

    public void removed() {
        if (group != null) group.invalidate("member_unloaded");
        if (proxy != null) proxy.invalidate();
    }

    /**
     * Chunk/world unload path: GTProxy.onWorldUnload iterates World.loadedTileEntityList directly with
     * processingLoadedTiles == false, so waking a sleeping master via enableTicking() would mutate that list and
     * trigger ConcurrentModificationException.
     */
    public void unloaded() {
        if (group != null) group.invalidateForUnload("member_unloaded");
        if (proxy != null) proxy.onChunkUnload();
    }

    public void structureChecked(NativeAssemblySession session, boolean formed) {
        OrderedAssemblyGroup.structureChecked(member, session, formed);
    }

    public void stateChanged() {
        if (group != null) group.memberChanged();
        member.getBaseMetaTileEntity()
            .markDirty();
    }

    public void changed() {
        stateChanged();
        if (group == null || group.master() == member) {
            patternChange = true;
            wake();
        } else {
            group.wakeMaster();
        }
    }

    public void networkChanged() {
        if (group != null) {
            group.networkChanged();
            group.wakeMaster();
        }
        changed();
    }

    private boolean supportsTickSleep() {
        return member.getBaseMetaTileEntity() instanceof gregtech.api.metatileentity.BaseMetaTileEntity bmte
            && bmte.getWorld() != null
            && bmte.getWorld().loadedTileEntityList != null;
    }

    void wake() {
        if (group != null && group.isWakeSuppressed()) return;
        if (!supportsTickSleep()) return;
        gregtech.api.metatileentity.BaseMetaTileEntity bmte = (gregtech.api.metatileentity.BaseMetaTileEntity) member
            .getBaseMetaTileEntity();
        World world = bmte.getWorld();
        if (QuantumTileLifecycle.isWorldUnloading(world)) return;
        MinecraftServer server = MinecraftServer.getServer();
        if (server != null && !world.isRemote && !server.isServerRunning()) return;
        bmte.enableTicking();
    }

    void sleepIfIdle(long tick) {
        if (tick < 20 || !supportsTickSleep()) return;
        if (group == null || !group.canMemberSleep(member)) return;
        if (group.master() == member && patternChange && !member.matrixMirror() && getProxy().isActive()) return;
        ((gregtech.api.metatileentity.BaseMetaTileEntity) member.getBaseMetaTileEntity()).tryDisableTicking();
    }

    public void tick(long tick) {
        if (group != null && group.isVerified() && group.master() != member) {
            sleepIfIdle(tick);
            return;
        }
        OrderedAssemblyGroup.topologyTick(member, tick);
        if (group != null && group.master() == member) group.tick();
        if (group == null || group.master() == member) {
            boolean active = !member.matrixMirror() && getProxy().isActive();
            if (active != wasActive) {
                wasActive = active;
                patternChange = true;
                if (group != null) group.networkChanged();
            }
            if (patternChange && !member.matrixMirror() && tick % 10 == 0 && getProxy().isReady()) {
                try {
                    getProxy().getGrid()
                        .postEvent(new MENetworkCraftingPatternChange((ICraftingProvider) member, node()));
                    patternChange = false;
                } catch (GridAccessException ignored) {
                    // Disconnected grids have no crafting cache to notify. Retain the pending event.
                }
            }
        }
        sleepIfIdle(tick);
    }

    public boolean busy() {
        return group == null || group.isMirror()
            || group.master() != member
            || !getProxy().isActive()
            || !group.accepting();
    }

    public void provideCrafting(ICraftingProviderHelper helper) {
        if (group != null && !group.isMirror() && group.master() == member && getProxy().isActive())
            group.provideCrafting(helper);
    }

    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        return !busy() && group.acceptAlreadyVerified(details, table);
    }

    boolean permitsInputAccess() {
        // The group certificate covers the bounded component; the addressed physical member is
        // still checked on every read. Never cache real ItemStack/FluidStack contents or amounts.
        return group != null && OrderedAssemblyGroup.isPresent(member)
            && !quarantined()
            && (NativeAssemblyAdapter.permitsNativeAccess(member) ? group.permitsMachineWork()
                : group.permitsOrdinaryInput());
    }

    boolean permitsMutationAccess() {
        return group != null && group.prepareMutationAccess() && permitsInputAccess();
    }

    /** GT block notifications invalidate same-tick read certificates without pretending stock changed. */
    public void topologyChanged() {
        if (group != null) group.topologyChanged();
    }

    MatrixAssemblyMember inputMember() {
        return group == null ? member : group.materialMember(member);
    }

    public NBTTagCompound copySource() {
        OrderedAssemblyGroup.refreshTopology(member);
        if (member.matrixMirror()) return mirrorLink == null ? null : mirrorLink.save();
        return group != null && !group.isMirror() && group.editable() ? MatrixMirrorLink.copy(member, group) : null;
    }

    void copyToDataStick(EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP)) return;
        ItemStack stick = player.inventory.getCurrentItem();
        if (!ItemList.Tool_DataStick.isStackEqual(stick, false, true)) return;
        NBTTagCompound data = copySource();
        if (data == null) {
            player.addChatMessage(new ChatComponentTranslation("gtswn.matrix.data_stick.copy_failed"));
            return;
        }
        stick.setTagCompound(data);
        int[] position = data.getIntArray("anchor");
        stick.setStackDisplayName(
            StatCollector.translateToLocalFormatted(
                "gtswn.matrix.data_stick.name",
                data.getInteger("dimension"),
                position[0],
                position[1],
                position[2]));
        player.addChatMessage(new ChatComponentTranslation("gtswn.matrix.data_stick.copied"));
    }

    boolean tryBindDataStick(EntityPlayer player) {
        if (!member.matrixMirror()) return false;
        ItemStack stick = player.inventory.getCurrentItem();
        if (!ItemList.Tool_DataStick.isStackEqual(stick, false, true) || !stick.hasTagCompound()
            || !MatrixMirrorLink.DATA_TYPE.equals(
                stick.getTagCompound()
                    .getString("type")))
            return false;
        if (player instanceof EntityPlayerMP) player.addChatMessage(
            new ChatComponentTranslation(
                bindMirror(stick.getTagCompound()) ? "gtswn.matrix.data_stick.linked"
                    : "gtswn.matrix.data_stick.link_failed"));
        return true;
    }

    public boolean bindMirror(NBTTagCompound data) {
        if (!member.matrixMirror() || data == null) return false;
        OrderedAssemblyGroup.refreshTopology(member);
        if (group == null || !group.canChangeMirror()) return false;
        try {
            MatrixMirrorLink next = new MatrixMirrorLink(data);
            OrderedAssemblyGroup source = next.source(
                member.getBaseMetaTileEntity()
                    .getWorld());
            if (source == null || source == group || !source.editable() || next.mapping(source, group, member) == null)
                return false;
            mirrorLink = next;
            group.mirrorChanged();
            changed();
            return true;
        } catch (IllegalArgumentException rejected) {
            return false;
        }
    }

    MatrixMirrorLink mirrorLink() {
        return mirrorLink;
    }

    public boolean clearMirror() {
        if (!member.matrixMirror() || group == null || !group.canChangeMirror()) return false;
        mirrorLink = null;
        group.mirrorChanged();
        changed();
        return true;
    }

    public int connectionMask() {
        return connectionMask;
    }

    public void connectionMask(int mask) {
        if (connectionMask == mask) return;
        connectionMask = mask;
        if (group != null) group.networkChanged();
        refreshConnectionSides();
        member.getBaseMetaTileEntity()
            .issueTileUpdate();
    }

    public void readConnectionMask(int mask) {
        connectionMask = mask;
    }

    static EnumSet<ForgeDirection> connectionSides(ForgeDirection front, int verifiedMask) {
        EnumSet<ForgeDirection> sides = EnumSet.of(front);
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS)
            if ((verifiedMask & side.flag) != 0) sides.add(side);
        return sides;
    }

    public AECableType cableType(ForgeDirection side) {
        if (member.matrixMirror() || group != null && group.isMirror()) return AECableType.NONE;
        return connectionSides(
            member.getBaseMetaTileEntity()
                .getFrontFacing(),
            connectionMask).contains(side) ? AECableType.SMART : AECableType.NONE;
    }

    public void facingChanged() {
        if (group != null) group.invalidate("member_facing");
        OrderedAssemblyGroup.refreshTopology(member);
        refreshConnectionSides();
    }

    void refreshConnectionSides() {
        if (proxy == null) return;
        proxy.setValidSides(validSides());
    }

    private EnumSet<ForgeDirection> validSides() {
        return member.matrixMirror() || group != null && group.isMirror() ? EnumSet.noneOf(ForgeDirection.class)
            : connectionSides(
                member.getBaseMetaTileEntity()
                    .getFrontFacing(),
                connectionMask);
    }

    public void open(EntityPlayer player) {
        if (member.getBaseMetaTileEntity()
            .isClientSide()) return;
        OrderedAssemblyGroup.refreshTopology(member);
        ((gregtech.api.metatileentity.CommonMetaTileEntity) member).openGui(player);
    }

    public boolean canDismantle() {
        if (quarantined() || group != null && !(group.isMirror() ? group.canChangeMirror() : group.editable()))
            return false;
        ItemStack item = member.matrixItem();
        FluidStack fluid = member.matrixFluidStack();
        if (item != null && item.stackSize > 0 || fluid != null && fluid.amount > 0) return false;
        for (int i = 0; i < MatrixPatternInventory.SIZE; i++) if (patterns.getStackInSlot(i) != null) return false;
        return true;
    }

    public void dropContents() {
        if (dropped || member.getBaseMetaTileEntity()
            .isClientSide()) return;
        dropped = true;
        ItemStack item = member.matrixItem();
        member.matrixSetItem(null);
        if (item != null) drop(item);
        for (int i = 0; i < MatrixPatternInventory.SIZE; i++) {
            ItemStack pattern = patterns.getStackInSlot(i);
            patterns.clearForDestruction(i);
            if (pattern != null) drop(pattern);
        }
        removed();
    }

    private void drop(ItemStack stack) {
        var tile = member.getBaseMetaTileEntity();
        tile.getWorld()
            .spawnEntityInWorld(
                new EntityItem(
                    tile.getWorld(),
                    tile.getXCoord() + .5,
                    tile.getYCoord() + .5,
                    tile.getZCoord() + .5,
                    stack.copy()));
    }

    public boolean quarantined() {
        return !fault.isEmpty();
    }

    public String fault() {
        return fault;
    }

    public String faultDetail() {
        return faultDetail;
    }

    public void quarantine(String reason) {
        fault = reason;
        faultDetail = "";
        changed();
    }

    public NBTTagCompound restoredLedger() {
        return restoredLedger;
    }

    public void load(NBTTagCompound root) {
        preservedRoot = (NBTTagCompound) root.copy();
        customName = null;
        terminalHidden = false;
        restoredLedger = null;
        mirrorLink = null;
        fault = "";
        faultDetail = "";
        if (root.hasKey("gtswnMatrix") && !root.hasKey("gtswnMatrix", 10)) {
            fault = "unknown_schema";
            faultDetail = "gtswn_matrix_tag_type";
            return;
        }
        NBTTagCompound data = root.getCompoundTag("gtswnMatrix");
        if (root.hasKey("gtswnMatrix") && (!data.hasKey("schema", 3) || data.getInteger("schema") != 1)) {
            fault = "unknown_schema";
            faultDetail = data.hasKey("schema", 3) ? "schema_version:" + data.getInteger("schema") : "schema_missing";
            return;
        }
        try {
            ItemStack legacy = loadLegacyItem(root);
            ItemStack item = data.hasKey("item") ? loadItem(requireCompound(data, "item")) : legacy;
            if (legacy != null && data.hasKey("item") && !ItemStack.areItemStacksEqual(legacy, item))
                throw new IllegalArgumentException("conflicting_item_payload");
            FluidStack fluid = loadFluid(root);
            if (member.matrixFluid() && item != null || !member.matrixFluid() && fluid != null)
                throw new IllegalArgumentException("wrong_member_payload");
            if (root.hasKey("gtswnMatrix")) {
                if (!data.hasKey("member", 8)) throw new IllegalArgumentException("member_identity");
                memberId = UUID.fromString(data.getString("member"));
                patterns.load(compoundList(data, "patterns"));
                if (data.hasKey("ledger")) {
                    NBTTagCompound ledger = requireCompound(data, "ledger");
                    if (!ledger.hasKey("stage", 8)) throw new IllegalArgumentException("ledger_stage");
                    OrderedAssemblyGroup.Stage.valueOf(ledger.getString("stage"));
                    restoredLedger = (NBTTagCompound) ledger.copy();
                }
                if (data.hasKey("fault") && !data.hasKey("fault", 8)) throw new IllegalArgumentException("fault_type");
                fault = data.getString("fault");
                terminalHidden = data.getBoolean("terminalHidden");
                if (data.hasKey("customName")) {
                    if (!data.hasKey("customName", 8)) throw new IllegalArgumentException("custom_name_type");
                    String name = data.getString("customName");
                    customName = name.isEmpty() ? null : name;
                }
                if (data.hasKey("mirror")) {
                    if (!member.matrixMirror()) throw new IllegalArgumentException("wrong_member_role");
                    mirrorLink = new MatrixMirrorLink(requireCompound(data, "mirror"));
                }
            }
            if (member.matrixFluid()) member.matrixSetFluid(fluid);
            else member.matrixSetItem(item);
            if (fault.isEmpty()) preservedRoot = null;
        } catch (IllegalArgumentException ex) {
            fault = "invalid_saved_data";
            faultDetail = ex.getMessage() == null ? "" : ex.getMessage();
        }
        if (preservedRoot == null && root.hasKey("matrixProxy", 10)) getProxy().readFromNBT(root);
    }

    public void save(NBTTagCompound root) {
        if (preservedRoot != null) {
            for (Object key : new ArrayList<>(root.func_150296_c())) root.removeTag((String) key);
            for (Object key : preservedRoot.func_150296_c()) {
                String name = (String) key;
                root.setTag(
                    name,
                    preservedRoot.getTag(name)
                        .copy());
            }
            return;
        }
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("schema", 1);
        data.setString("member", memberId.toString());
        data.setString("fault", fault);
        if (terminalHidden) data.setBoolean("terminalHidden", true);
        if (customName != null) data.setString("customName", customName);
        data.setTag("patterns", patterns.save());
        if (mirrorLink != null) data.setTag("mirror", mirrorLink.save());
        ItemStack item = member.matrixItem();
        if (item != null && item.stackSize > 0) data.setTag("item", saveItem(item));
        // Retire the legacy view rather than leaving a second stale source on a reused NBT root.
        root.setTag("Inventory", new NBTTagList());
        FluidStack fluid = member.matrixFluidStack();
        if (fluid == null || fluid.amount <= 0) root.removeTag("mFluid");
        else root.setTag("mFluid", fluid.writeToNBT(new NBTTagCompound()));
        NBTTagCompound ledger = group != null && group.master() == member ? group.saveLedger() : restoredLedger;
        if (ledger != null) data.setTag("ledger", ledger.copy());
        root.setTag("gtswnMatrix", data);
        if (proxy != null) proxy.writeToNBT(root);
    }

    /** The real slot is durable independently of native inventory access and byte-sized legacy counts. */
    private static NBTTagCompound saveItem(ItemStack stack) {
        String name = Item.itemRegistry.getNameForObject(stack.getItem());
        if (name == null || stack.stackSize <= 0) throw new IllegalArgumentException("invalid_item_payload");
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("registry", name);
        tag.setInteger("damage", stack.getItemDamage());
        tag.setInteger("count", stack.stackSize);
        if (stack.hasTagCompound()) tag.setTag(
            "tag",
            stack.getTagCompound()
                .copy());
        return tag;
    }

    private static ItemStack loadItem(NBTTagCompound tag) {
        if (!tag.hasKey("registry", 8) || !tag.hasKey("damage", 3)
            || !tag.hasKey("count", 3)
            || tag.hasKey("tag") && !tag.hasKey("tag", 10)) throw new IllegalArgumentException("invalid_item_payload");
        int count = tag.getInteger("count");
        if (count <= 0) return null;
        String name = tag.getString("registry");
        Item item = (Item) Item.itemRegistry.getObject(name);
        if (item == null || !name.equals(Item.itemRegistry.getNameForObject(item)))
            throw new IllegalArgumentException("unknown_item:" + name);
        ItemStack stack = new ItemStack(item, count, tag.getInteger("damage"));
        if (tag.hasKey("tag")) stack.setTagCompound(
            (NBTTagCompound) tag.getCompoundTag("tag")
                .copy());
        return stack;
    }

    private static ItemStack loadLegacyItem(NBTTagCompound root) {
        NBTTagList inventory = compoundList(root, "Inventory");
        if (inventory.tagCount() == 0) return null;
        if (inventory.tagCount() != 1) throw new IllegalArgumentException("legacy_inventory_size");
        NBTTagCompound tag = inventory.getCompoundTagAt(0);
        if (!tag.hasKey("IntSlot", 3) || tag.getInteger("IntSlot") != 0
            || !tag.hasKey("id", 2)
            || !tag.hasKey("Damage", 2)
            || !tag.hasKey("Count", 1) && !tag.hasKey("Count", 3)
            || tag.hasKey("tag") && !tag.hasKey("tag", 10)) throw new IllegalArgumentException("legacy_inventory");
        int count = tag.getInteger("Count");
        if (count <= 0) return null;
        ItemStack stack = ItemStack.loadItemStackFromNBT(tag);
        if (stack == null) throw new IllegalArgumentException("legacy_item");
        stack.stackSize = count;
        return stack;
    }

    private static FluidStack loadFluid(NBTTagCompound root) {
        if (!root.hasKey("mFluid")) return null;
        NBTTagCompound tag = requireCompound(root, "mFluid");
        if (!tag.hasKey("FluidName", 8) || !tag.hasKey("Amount", 3) || tag.hasKey("Tag") && !tag.hasKey("Tag", 10))
            throw new IllegalArgumentException("invalid_fluid_payload");
        if (tag.getInteger("Amount") <= 0) return null;
        FluidStack fluid = FluidStack.loadFluidStackFromNBT(tag);
        if (fluid == null) throw new IllegalArgumentException("unknown_fluid:" + tag.getString("FluidName"));
        return fluid;
    }

    private static NBTTagCompound requireCompound(NBTTagCompound root, String key) {
        if (!root.hasKey(key, 10)) throw new IllegalArgumentException("invalid_compound");
        return root.getCompoundTag(key);
    }

    private static NBTTagList compoundList(NBTTagCompound root, String key) {
        if (!root.hasKey(key)) return new NBTTagList();
        if (!root.hasKey(key, 9)) throw new IllegalArgumentException("invalid_list");
        NBTTagList list = (NBTTagList) root.getTag(key);
        if (list.tagCount() > 0 && list.func_150303_d() != 10)
            throw new IllegalArgumentException("invalid_list_element");
        return list;
    }
}
