// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.covers;

import static gregtech.common.misc.WirelessNetworkManager.addEUToGlobalEnergyMap;

import java.io.EOFException;
import java.util.UUID;
import java.util.function.LongSupplier;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;

import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.network.NetworkUtils;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.DoubleSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.google.common.io.ByteArrayDataInput;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.resonance.ResonanceRelief;
import com.miaokatze.gtswn.common.util.CoverMaths;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.network.NodeRevealRequestQueue;
import com.miaokatze.gtswn.network.PacketLinkNodeInstalled;
import com.miaokatze.gtswn.register.TextureManager;

import codegt.mui2.v7.modules.ReadoutMagnitude;
import codegt.mui2.v7.modules.V8ControlSurfaces;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.covers.CoverContext;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.ICoverable;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.modularui2.CoverGuiData;
import gregtech.api.util.GTUtility;
import gregtech.common.covers.Cover;
import gregtech.common.gui.modularui.cover.base.CoverBaseGui;
import io.netty.buffer.ByteBuf;

/** 无线链路节点覆盖板抽象基类 */
public abstract class GTswnCoverWirelessBase extends Cover {

    /** 当前缓冲池 EU / Current buffer EU */
    protected long storedEU = 0L;

    /** 是否已配置 / Whether the cover has been configured */
    protected boolean configured = false;

    // The low bit preserves the old boolean packet values. Only fresh covers default to both directions.
    private static final int INPUT = 1;
    private static final int OUTPUT = 2;
    private static final int BOTH = INPUT | OUTPUT;
    private int logistics = BOTH;

    /** Installation events are transient and are never restored from NBT. */
    private transient boolean installationBroadcast;

    /** Mixin bridge on {@link BaseMetaTileEntity} storing a 6-bit mask of sides carrying wireless covers. */
    public interface CoverMaskHost {

        byte gtswn$wirelessCoverMask();

        void gtswn$setWirelessCoverBit(int sideOrdinal, boolean present);
    }

    /** Current adaptive tick step (1 -> 2 -> 4 -> 10 -> 20). */
    protected transient int adaptiveTickRate = WirelessCoverBackoff.STEP_1;

    /** Cached effective tick rate returned by {@link #getMinimumTickRate()} without world-time lookups every tick. */
    private transient int cachedTickRate = WirelessCoverBackoff.STEP_1;

    /** Persisted elapsed ticks since the last wireless network sync. */
    protected long ticksSinceLastSync = 0L;

    /** World-clock deadline ({@code world.getTotalWorldTime()}) for the next network refill/upload sync. */
    protected transient long nextSyncWorldTick = Long.MIN_VALUE;

    /** v1.7.21 节点显形修复（旧世界空索引自愈）：构造即挂起延迟注册。 */
    public GTswnCoverWirelessBase(CoverContext context) {
        super(context, null);
        enqueueDeferredNodeRegistration();
    }

    /** NBT 恢复路径的延迟注册挂起（服务端限定）： */
    private void enqueueDeferredNodeRegistration() {
        ICoverable tileEntity = coveredTile.get();
        if (tileEntity == null) {
            return;
        }
        World world = tileEntity.getWorld();
        if (world != null && world.isRemote) {
            return;
        }
        if (world == null && FMLCommonHandler.instance()
            .getEffectiveSide() == Side.CLIENT) {
            return;
        }
        NodeRevealRequestQueue.enqueueNodeRegistration(this);
    }

    @Override
    public boolean isRedstoneSensitive(long aTimer) {
        return false;
    }

    /**
     * Configuration copying is always enabled. Tool integration guards the separate stored-energy boundary.
     */
    @Override
    public boolean allowsCopyPasteTool() {
        return true;
    }

    @Override
    public boolean allowsTickRateAddition() {
        return false;
    }

    @Override
    public boolean alwaysLookConnected() {
        return true;
    }

    protected boolean isActiveForTicking() {
        return configured;
    }

    protected final long currentWorldTick() {
        ICoverable tileEntity = coveredTile.get();
        if (tileEntity == null) return Long.MIN_VALUE;
        World world = tileEntity.getWorld();
        return world != null && world.getWorldInfo() != null ? world.getTotalWorldTime() : Long.MIN_VALUE;
    }

    protected final void markHostCoverBit(boolean present) {
        ICoverable tileEntity = coveredTile.get();
        if (tileEntity instanceof CoverMaskHost host) {
            ForgeDirection side = getSide();
            if (side != null) {
                host.gtswn$setWirelessCoverBit(side.ordinal(), present);
            }
        }
    }

    protected final void refreshCachedTickRate(long now) {
        this.cachedTickRate = WirelessCoverBackoff
            .effectiveTickRate(isActiveForTicking(), adaptiveTickRate, now, nextSyncWorldTick);
    }

    protected final boolean pollSyncDue(long now, boolean force) {
        int interval = Math.max(1, Config.interactionRateTicks);
        if (nextSyncWorldTick == Long.MIN_VALUE && now != Long.MIN_VALUE) {
            nextSyncWorldTick = WirelessCoverBackoff.initialSyncDeadline(now, ticksSinceLastSync, interval);
        }
        boolean due = force
            || (now != Long.MIN_VALUE && nextSyncWorldTick != Long.MIN_VALUE && now >= nextSyncWorldTick);
        if (!due && now == Long.MIN_VALUE) {
            ticksSinceLastSync++;
            due = ticksSinceLastSync >= interval;
        }
        if (due) {
            ticksSinceLastSync = 0L;
            nextSyncWorldTick = now != Long.MIN_VALUE ? now + interval : Long.MIN_VALUE;
        } else if (now != Long.MIN_VALUE && nextSyncWorldTick != Long.MIN_VALUE) {
            ticksSinceLastSync = WirelessCoverBackoff
                .elapsedTicks(now, nextSyncWorldTick, ticksSinceLastSync, interval);
        }
        return due;
    }

    protected final void resetBackoff() {
        resetBackoff(currentWorldTick());
    }

    protected final void resetBackoff(long now) {
        this.adaptiveTickRate = WirelessCoverBackoff.STEP_1;
        refreshCachedTickRate(now);
    }

    protected final void advanceBackoff() {
        advanceBackoff(currentWorldTick());
    }

    protected final void advanceBackoff(long now) {
        this.adaptiveTickRate = WirelessCoverBackoff.nextStep(this.adaptiveTickRate);
        refreshCachedTickRate(now);
    }

    public final void wakeFromHostMutation() {
        this.adaptiveTickRate = WirelessCoverBackoff.STEP_1;
        this.cachedTickRate = isActiveForTicking() ? WirelessCoverBackoff.STEP_1 : 0;
    }

    public static void wakeCoversOnHost(BaseMetaTileEntity bmte, byte mask) {
        if (bmte == null || mask == 0) return;
        int bits = mask & 0x3F;
        while (bits != 0) {
            int sideOrdinal = Integer.numberOfTrailingZeros(bits);
            bits &= bits - 1;
            ForgeDirection side = ForgeDirection.VALID_DIRECTIONS[sideOrdinal];
            Cover cover = bmte.getCoverAtSide(side);
            if (cover instanceof GTswnCoverWirelessBase wireless) {
                wireless.wakeFromHostMutation();
            } else if (bmte instanceof CoverMaskHost host) {
                host.gtswn$setWirelessCoverBit(sideOrdinal, false);
            }
        }
    }

    @Override
    public int getMinimumTickRate() {
        return isActiveForTicking() ? cachedTickRate : 0;
    }

    @Override
    public boolean hasCoverGUI() {
        return true;
    }

    public final boolean isInputAllowed() {
        return (logistics & INPUT) != 0;
    }

    @Override
    public final boolean letsItemsIn(int slot) {
        return isInputAllowed();
    }

    @Override
    public final boolean letsFluidIn(Fluid fluid) {
        return isInputAllowed();
    }

    @Override
    public final boolean letsItemsOut(int slot) {
        return (logistics & OUTPUT) != 0;
    }

    @Override
    public final boolean letsFluidOut(Fluid fluid) {
        return (logistics & OUTPUT) != 0;
    }

    @Override
    protected void readDataFromNbt(NBTBase nbt) {
        logistics = INPUT;
        if (nbt instanceof NBTTagCompound tag) {
            if (tag.hasKey("allowInput") && !tag.getBoolean("allowInput")) logistics = 0;
            if (tag.getBoolean("allowOutput")) logistics |= OUTPUT;
            if (tag.hasKey("storedEU")) this.storedEU = tag.getLong("storedEU");
            if (tag.hasKey("configured")) this.configured = tag.getBoolean("configured");
        }
        markHostCoverBit(true);
        refreshCachedTickRate(Long.MIN_VALUE);
    }

    @Override
    protected NBTBase saveDataToNbt() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setBoolean("allowInput", isInputAllowed());
        tag.setBoolean("allowOutput", (logistics & OUTPUT) != 0);
        tag.setLong("storedEU", storedEU);
        tag.setBoolean("configured", configured);
        return tag;
    }

    @Override
    protected void readDataFromPacket(ByteArrayDataInput data) {
        try {
            int mode = data.readUnsignedByte();
            if (mode > BOTH) throw new IllegalArgumentException("Invalid cover logistics mode");
            logistics = mode;
        } catch (IllegalStateException error) {
            // Old cover packets end after their energy fields. Only a missing new tail is optional.
            if (!(error.getCause() instanceof EOFException)) throw error;
            logistics = INPUT;
        }
    }

    @Override
    protected void writeDataToByteBuf(ByteBuf buffer) {
        buffer.writeByte(logistics);
    }

    /** Recheck the live host and its native tool permission for every UI/tool mutation. */
    private boolean canConfigureLogistics(EntityPlayer player) {
        ICoverable tile = getTile();
        if (player == null || tile == null
            || tile.getWorld() == null
            || tile.getWorld().isRemote
            || player.worldObj != tile.getWorld()
            || !player.isEntityAlive()
            || !(tile instanceof TileEntity host)
            || host.isInvalid()
            || tile.getWorld()
                .getTileEntity(tile.getXCoord(), tile.getYCoord(), tile.getZCoord()) != host
            || tile.getCoverAtSide(getSide()) != this
            || player.getDistanceSq(tile.getXCoord() + 0.5, tile.getYCoord() + 0.5, tile.getZCoord() + 0.5)
                > gregtech.api.modularui2.MetaTileEntityGuiHandler.MAX_INTERACTION_DISTANCE)
            return false;
        return !(tile instanceof BaseMetaTileEntity machine) || !machine.privateAccess()
            || player.getUniqueID()
                .equals(machine.getOwnerUuid());
    }

    private static int nextMode(int mode) {
        return (mode + 1) & BOTH;
    }

    final void setLogistics(EntityPlayer player, int mode) {
        if (mode < 0 || mode > BOTH || mode == logistics || !canConfigureLogistics(player)) return;
        logistics = mode;
        getTile().markDirty();
    }

    @Override
    public final void onCoverScrewdriverClick(EntityPlayer player, float x, float y, float z) {
        int previous = logistics;
        setLogistics(player, nextMode(previous));
        if (previous != logistics) player.addChatMessage(
            new ChatComponentTranslation(
                "gtswn.chat.cover.logistics",
                new ChatComponentTranslation("gtswn.gui.cover.mode." + logistics)));
    }

    @Override
    @SideOnly(Side.CLIENT)
    public ITexture getOverlayTexture() {
        return TextureManager
            .getLinkNodeCoverTexture(Config.tapMaterial, nodeTypeId() == WirelessNodeRegistry.TYPE_ENERGY);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public ITexture getSpecialFaceTexture() {
        return getOverlayTexture();
    }

    public abstract double getAmperage();

    /** Server-side validation is mandatory because the GUI value allows client updates. */
    public abstract void setAmperage(double value);

    protected abstract long getDisplayVoltage();

    protected abstract long getDisplayCapacity();

    /** Read-only live dashboard values; no NBT serialization or cover mutation. */
    public final long dashboardVoltage() {
        return getDisplayVoltage();
    }

    public final long dashboardCapacity() {
        return getDisplayCapacity();
    }

    public final long dashboardStored() {
        return storedEU;
    }

    public final boolean dashboardConfigured() {
        return configured;
    }

    public long getRemainingTicks() {
        return WirelessCoverBackoff
            .remainingTicks(currentWorldTick(), nextSyncWorldTick, ticksSinceLastSync, Config.interactionRateTicks);
    }

    /**
     * GT .265/.275/.277 still call this MUI1 entry from cover tabs. Its non-null placeholder completes
     * the native window sync protocol; the queued handoff opens the actual MUI2 editor afterwards.
     */
    @Override
    protected com.gtnewhorizons.modularui.api.screen.ModularWindow createWindow(
        gregtech.api.gui.modularui.CoverUIBuildContext context) {
        return com.gtnewhorizons.modularui.api.screen.ModularWindow.builder(1, 1)
            .build();
    }

    @Override
    public com.gtnewhorizons.modularui.common.internal.wrapper.ModularUIContainer createCoverContainer(
        EntityPlayer player) {
        // Preserve the native container installation; opening MUI2 here would be overwritten by MUI1.
        com.gtnewhorizons.modularui.common.internal.wrapper.ModularUIContainer container = super.createCoverContainer(
            player);
        if (container != null) com.miaokatze.gtswn.common.gui.CoverUiRedirectQueue.enqueue(player, this, container);
        return container;
    }

    @Override
    public com.gtnewhorizons.modularui.api.screen.ModularWindow createCoverWindow(EntityPlayer player) {
        // The tab path retains the host container, so that exact container guards its deferred handoff.
        com.gtnewhorizons.modularui.api.screen.ModularWindow window = super.createCoverWindow(player);
        com.miaokatze.gtswn.common.gui.CoverUiRedirectQueue.enqueue(player, this, player.openContainer);
        return window;
    }

    @Override
    public boolean onCoverShiftRightClick(EntityPlayer player) {
        ICoverable tile = getTile();
        if (tile == null || !(player instanceof net.minecraft.entity.player.EntityPlayerMP serverPlayer)) return false;
        gregtech.api.modularui2.CoverUIFactory.INSTANCE.open(serverPlayer, getCoverID(), tile, getSide());
        return true;
    }

    @Override
    protected CoverBaseGui<?> getCoverGui() {
        return new CoverBaseGui<GTswnCoverWirelessBase>(this) {

            @Override
            protected String getGuiId() {
                return "cover.gtswn_wireless";
            }

            @Override
            protected ModularPanel createBasePanel(PanelSyncManager syncManager, UISettings settings,
                CoverGuiData data) {
                syncManager.addCloseListener(
                    player -> {
                        if (!NetworkUtils.isClient(player)) cover.getTile()
                            .markDirty();
                    });
                ModularPanel panel = GtswnV9.panel(getGuiId() + "." + data.getSide(), 360, 216);
                // CoverBaseGui sizes the panel to its children, so keep the padding in that measured area.
                ParentWidget<?> body = new ParentWidget<>().pos(0, 0)
                    .size(360, 216);
                panel.child(body);
                ItemStack coverItem = GTUtility.intToStack(cover.getCoverID());
                ParentWidget<?> heading = GtswnV9.band("wireless_cover.heading", 12, 8, 336, 24);
                if (coverItem != null) {
                    heading.child(
                        new ItemDrawable(coverItem).asWidget()
                            .name("wireless_cover.item")
                            .pos(5, 3)
                            .size(18));
                    heading.child(GtswnV9.label("wireless_cover.title", coverItem::getDisplayName, 29, 2, 286, 20));
                }
                body.child(heading);

                ParentWidget<?> controls = GtswnV9.band("wireless_cover.controls", 12, 36, 336, 57);
                controls
                    .child(GtswnV9.label("wireless_cover.current-label", () -> coverText("current"), 7, 4, 100, 19));
                controls.child(
                    V8ControlSurfaces.skinInput(GtswnV9.SKIN, new TextFieldWidget())
                        .name("wireless_cover.amperage")
                        .pos(111, 4)
                        .size(126, 19)
                        .numbersDouble(value -> CoverMaths.validAmperage(value) ? value : CoverMaths.MIN_AMPERAGE)
                        .value(new DoubleSyncValue(cover::getAmperage, cover::setAmperage).allowC2S())
                        .setFocusOnGuiOpen(true));
                controls.child(
                    GtswnV9.label("wireless_cover.current-hint", () -> coverText("current_hint"), 7, 24, 322, 12));
                controls
                    .child(GtswnV9.label("wireless_cover.input-label", () -> coverText("logistics"), 7, 36, 210, 19));
                IntSyncValue mode = new IntSyncValue(
                    () -> cover.logistics,
                    value -> { if (!syncManager.isClient()) cover.setLogistics(syncManager.getPlayer(), value); })
                        .allowC2S();
                syncManager.syncValue("logistics", mode);
                controls.child(
                    GtswnV9
                        .button(
                            "wireless_cover.allow_input",
                            () -> coverText("mode." + mode.getIntValue()),
                            () -> mode.setValue(nextMode(mode.getIntValue())))
                        .pos(218, 36)
                        .size(111, 18)
                        .addTooltipLine(coverText("logistics_hint"))
                        .addTooltipLine(coverText("logistics_side")));
                body.child(controls);

                ParentWidget<?> readings = GtswnV9.band("wireless_cover.readings", 12, 97, 336, 88);
                addReading(syncManager, readings, "voltage", cover::getDisplayVoltage, "EU/t", 2);
                addReading(syncManager, readings, "capacity", cover::getDisplayCapacity, "EU", 31);
                addReading(syncManager, readings, "stored", () -> cover.storedEU, "EU", 60);
                body.child(readings);

                LongSyncValue next = new LongSyncValue(cover::getRemainingTicks);
                syncManager.syncValue("next", next);
                body.child(
                    GtswnV9
                        .status(
                            "wireless_cover.reading.3",
                            () -> coverText("next") + " " + next.getLongValue() + " " + coverText("ticks"))
                        .pos(12, 190)
                        .size(336, 20));
                return panel;
            }

            private void addReading(PanelSyncManager syncManager, ParentWidget<?> readings, String id,
                LongSupplier getter, String unit, int y) {
                LongSyncValue value = new LongSyncValue(getter);
                syncManager.syncValue(id, value);
                readings.child(GtswnV9.label("wireless_cover.label." + id, () -> coverText(id), 7, y, 109, 28));
                readings.child(
                    GtswnV9
                        .readout(
                            "wireless_cover.reading." + id,
                            () -> ReadoutMagnitude.compact(value.getLongValue()),
                            unit,
                            () -> coverText(id) + " " + value.getLongValue() + " " + unit,
                            211,
                            28,
                            true)
                        .pos(118, y));
            }

            private String coverText(String key) {
                return StatCollector.translateToLocal("gtswn.gui.cover." + key);
            }
        };
    }

    /** 从机器获取拥有者 UUID */
    public UUID wirelessOwner() {
        return getOwner(coveredTile.get());
    }

    protected static UUID getOwner(ICoverable te) {
        if (te instanceof BaseMetaTileEntity igte) {
            return igte.getOwnerUuid();
        }
        return null;
    }

    /** 卸载时：将缓冲池剩余 EU 发回无线电网（计算上行损耗） */
    @Override
    public void onCoverRemoval() {
        markHostCoverBit(false);
        ICoverable host = coveredTile.get();
        // GT also calls this hook when applying a removal packet on the client. WAILA can have
        // synchronized a funded buffer there; the integrated server shares GT's static energy map.
        if (host == null || host.getWorld() == null || host.getWorld().isRemote) return;
        unregisterFromNodeRegistry();
        host.markDirty();
        if (this.storedEU > 0) {
            UUID owner = getOwner(host);
            if (owner != null) {
                long actualAdded = CoverMaths.afterUplinkLoss(this.storedEU, ResonanceRelief.rates(owner).uplink);
                if (actualAdded > 0) {
                    addEUToGlobalEnergyMap(owner, actualAdded);
                }
            }
            this.storedEU = 0;
        }
    }

    /** 节点类型标识（显形协议包内 type 字节来源）：{@code 0}=能源无线 {@code 1}=动力无线， */
    public abstract byte nodeTypeId();

    /** 节点索引注册的单一幂等入口（v1.7.21）：{@link #onPlayerAttach}（GT5U */
    public boolean registerIntoNodeIndex() {
        ICoverable tileEntity = coveredTile.get();
        if (tileEntity == null) {
            return true;
        }
        World world = tileEntity.getWorld();
        if (world == null) {
            return false;
        }
        if (world.isRemote) {
            return true;
        }
        if (tileEntity.getCoverAtSide(getSide()) != this) {
            return true;
        }
        int x = tileEntity.getXCoord(), y = tileEntity.getYCoord(), z = tileEntity.getZCoord();
        if (!world.blockExists(x, y, z) || world.getTileEntity(x, y, z) != tileEntity) {
            return true;
        }
        WirelessNodeRegistry.get(world)
            .register(world, x, y, z, nodeTypeId());
        return true;
    }

    /** 附着时（GT5U {@code CoverPlacer.placeCover} 在 attachCover 之后回调）： */
    @Override
    public void onPlayerAttach(EntityPlayer player, ItemStack coverItem) {
        markHostCoverBit(true);
        resetBackoff();
        registerIntoNodeIndex();
        ICoverable host = coveredTile.get();
        if (host == null || host.getWorld() == null || host.getWorld().isRemote) return;
        // GT's attach/detach updates the cover slots, but does not dirty the host chunk for saving.
        host.markDirty();
        if (!installationBroadcast) {
            installationBroadcast = true;
            PacketLinkNodeInstalled.broadcast(host, getSide(), this instanceof GTswn_Cover_EnergyWireless);
        }
    }

    /** 基础 TE 被破坏时（GT5U 仅服务端生存破坏路径回调）：出册节点索引。 */
    @Override
    public void onBaseTEDestroyed() {
        markHostCoverBit(false);
        unregisterFromNodeRegistry();
    }

    /**
     * 从所在世界的节点注册表出册（幂等：未册无效果；仅服务端；TE 已失效时静默跳过）。
     */
    private void unregisterFromNodeRegistry() {
        ICoverable tileEntity = coveredTile.get();
        if (tileEntity == null || tileEntity.getWorld() == null || tileEntity.getWorld().isRemote) {
            return;
        }
        World world = tileEntity.getWorld();
        WirelessNodeRegistry.get(world)
            .unregister(world, tileEntity.getXCoord(), tileEntity.getYCoord(), tileEntity.getZCoord());
    }
}
