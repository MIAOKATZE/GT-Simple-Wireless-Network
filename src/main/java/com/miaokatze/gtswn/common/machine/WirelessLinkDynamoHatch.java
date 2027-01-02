// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.machine;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.miaokatze.gtswn.common.gui.WirelessLinkDynamoGui;
import com.miaokatze.gtswn.common.resonance.ResonanceRelief;
import com.miaokatze.gtswn.common.util.CoverMaths;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.Textures;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechDeviceInformation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.misc.WirelessNetworkManager;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import tectech.thing.metaTileEntity.hatch.MTEHatchDynamoMulti;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public final class WirelessLinkDynamoHatch extends MTEHatchDynamoMulti {

    private int workingVoltageTier = VoltageIndex.MAX;
    private final Set<MTEMultiBlockBase> observedControllers = Collections.newSetFromMap(new WeakHashMap<>());

    private final WirelessDynamoBuffer buffer = new WirelessDynamoBuffer() {

        @Override
        long stored() {
            return WirelessLinkDynamoHatch.super.getEUVar();
        }

        @Override
        void store(long value) {
            WirelessLinkDynamoHatch.super.setEUVar(value);
        }

        @Override
        boolean credit(long gross) {
            UUID owner = getBaseMetaTileEntity().getOwnerUuid();
            if (owner == null || (owner.getMostSignificantBits() == 0 && owner.getLeastSignificantBits() == 0)) {
                return false;
            }
            long net = CoverMaths.afterUplinkLoss(gross, ResonanceRelief.rates(owner).secondaryUplink);
            return net > 0 && WirelessNetworkManager.addEUToGlobalEnergyMap(owner, net);
        }
    };

    public WirelessLinkDynamoHatch(int id, String name, String localName) {
        super(id, name, localName, VoltageIndex.MAX, Integer.MAX_VALUE);
    }

    private WirelessLinkDynamoHatch(String name, String[] description, ITexture[][][] textures) {
        super(name, VoltageIndex.MAX, Integer.MAX_VALUE, description, textures);
    }

    @Override
    public WirelessLinkDynamoHatch newMetaEntity(IGregTechTileEntity tile) {
        return new WirelessLinkDynamoHatch(mName, mDescriptionArray, mTextures);
    }

    @Override
    public String getLocalName() {
        return StatCollector.translateToLocal("gtswn.machine.wireless_link_dynamo_hatch");
    }

    @Override
    public String[] getDescription() {
        return new String[0];
    }

    public int getWorkingAmperage() {
        return Amperes;
    }

    public int getWorkingVoltageTier() {
        return workingVoltageTier;
    }

    @Override
    public long getOutputTier() {
        return workingVoltageTier;
    }

    @Override
    public long maxEUOutput() {
        return GTValues.V[workingVoltageTier];
    }

    public void setWorkingAmperage(int value) {
        setWorkingSettings(workingVoltageTier, Math.max(1, value));
    }

    public static boolean acceptsWorkingSettings(int tier, int amperage) {
        return WirelessDynamoSettings.accepts(tier, amperage);
    }

    public void setWorkingSettings(int tier, int amperage) {
        if (!acceptsWorkingSettings(tier, amperage) || (tier == workingVoltageTier && amperage == Amperes)) return;
        IGregTechTileEntity tile = getBaseMetaTileEntity();
        if (tile != null && tile.getWorld() != null && !tile.isServerSide()) return;
        workingVoltageTier = tier;
        Amperes = amperage;
        markDirty();
        if (!isValid() || tile.getWorld() == null) return;
        for (var it = observedControllers.iterator(); it.hasNext();) {
            MTEMultiBlockBase controller = it.next();
            if (controller.mMachine && controller.isValid()
                && controller.getBaseMetaTileEntity()
                    .getWorld() == tile.getWorld()
                && controller instanceof WirelessDynamoControllerAccess access
                && access.gtswn$containsWirelessDynamo(this)) {
                controller.setStructureUpdateTime(1);
            } else {
                it.remove();
            }
        }
    }

    public void observeController(MTEMultiBlockBase controller) {
        if (controller instanceof WirelessDynamoControllerAccess) observedControllers.add(controller);
    }

    @Override
    public void setAmperes(int amperage) {
        setWorkingAmperage(amperage);
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        new WirelessDynamoSettings(workingVoltageTier, getWorkingAmperage()).write(tag, false);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        WirelessDynamoSettings settings = WirelessDynamoSettings.read(tag);
        workingVoltageTier = settings.tier();
        Amperes = settings.amperage();
    }

    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        new WirelessDynamoSettings(workingVoltageTier, getWorkingAmperage()).write(tag, true);
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setInteger(WirelessDynamoSettings.VOLTAGE_TIER_KEY, workingVoltageTier);
    }

    @Override
    public void getWailaBody(ItemStack stack, List<String> lines, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        super.getWailaBody(stack, lines, accessor, config);
        // The parent appends its fixed-tier throughput after the general GT lines.
        lines.remove(lines.size() - 1);
        NBTTagCompound tag = accessor.getNBTData();
        if (!tag.hasKey("amperage", 4)) return;
        for (String line : workingInformation(WirelessDynamoSettings.readTier(tag), tag.getLong("amperage"))) {
            lines.add(IGregTechDeviceInformation.decode(line));
        }
    }

    @Override
    public String[] getInfoData() {
        return workingInformation(workingVoltageTier, getWorkingAmperage());
    }

    private static String[] workingInformation(int tier, long amperage) {
        long voltage = GTValues.V[tier];
        BigInteger throughput = BigInteger.valueOf(voltage)
            .multiply(BigInteger.valueOf(amperage));
        return new String[] {
            IGregTechDeviceInformation.encode(
                "gtswn.link_dynamo.working_rating",
                GTValues.VN[tier],
                formatNumber(voltage),
                formatNumber(amperage)),
            IGregTechDeviceInformation.encode("gt.tileentity.throughput", formatNumber(throughput)) };
    }

    @Override
    public long maxEUStore() {
        return Long.MAX_VALUE;
    }

    @Override
    public boolean isEnetOutput() {
        return false;
    }

    @Override
    public boolean isOutputFacing(ForgeDirection side) {
        return false;
    }

    @Override
    public ConnectionType getConnectionType() {
        return ConnectionType.WIRELESS;
    }

    private boolean isServerTile() {
        IGregTechTileEntity tile = getBaseMetaTileEntity();
        return tile != null && tile.getWorld() != null && tile.isServerSide();
    }

    private long worldTick() {
        return getBaseMetaTileEntity().getWorld()
            .getTotalWorldTime();
    }

    private boolean hasValidOwner() {
        IGregTechTileEntity tile = getBaseMetaTileEntity();
        if (tile == null) return false;
        UUID owner = tile.getOwnerUuid();
        return owner != null && (owner.getMostSignificantBits() != 0L || owner.getLeastSignificantBits() != 0L);
    }

    private boolean canUploadStored() {
        long stored = buffer.stored();
        return stored > 0L && hasValidOwner()
            && CoverMaths
                .afterUplinkLoss(stored, ResonanceRelief.rates(getBaseMetaTileEntity().getOwnerUuid()).secondaryUplink)
                > 0L;
    }

    private final java.util.function.BooleanSupplier wakeOnRelief = () -> {
        IGregTechTileEntity tile = getBaseMetaTileEntity();
        if (tile == null || tile.isDead() || buffer.stored() == 0) return true;
        wakeIfStored();
        return !(tile instanceof gregtech.api.metatileentity.BaseMetaTileEntity host) || !host.isTickDisabled();
    };

    private void wakeIfStored() {
        if (getBaseMetaTileEntity() instanceof gregtech.api.metatileentity.BaseMetaTileEntity bmte
            && bmte.isTickDisabled()
            && bmte.getWorld() != null
            && bmte.getWorld().loadedTileEntityList != null
            && canUploadStored()) {
            bmte.enableTicking();
        }
    }

    /** Partial acceptance is meaningful to a controller that can offer the rest to its next dynamo. */
    public long acceptGeneratedEU(long offered) {
        if (!isServerTile()) return 0L;
        long accepted = buffer.receive(offered, false, worldTick());
        wakeIfStored();
        return accepted;
    }

    /** The GT base returns a boolean, so a rejected packet must leave the entire packet with its sender. */
    public boolean acceptWholePacket(long offered) {
        if (offered <= 0 || !isServerTile()) return false;
        boolean accepted = buffer.receive(offered, true, worldTick()) == offered;
        wakeIfStored();
        return accepted;
    }

    @Override
    public void setEUVar(long value) {
        if (value < 0) return;
        if (isServerTile()) {
            buffer.setAbsolute(value, worldTick());
            wakeIfStored();
        } else super.setEUVar(value);
    }

    @Override
    public void onFirstTick(IGregTechTileEntity tile) {
        super.onFirstTick(tile);
        if (tile.isServerSide()) buffer.restored(worldTick());
        else GTSimpleWirelessNetwork.proxy.registerDynamoVisual(tile);
    }

    @Override
    public void onPreTick(IGregTechTileEntity tile, long tick) {
        super.onPreTick(tile, tick);
        if (tile.isServerSide()) {
            if (tick > 0 && tick % Config.wirelessLinkDynamoSyncIntervalTicks == 0) {
                buffer.periodic(worldTick());
            }
            if (tick >= 20 && !canUploadStored()
                && tile instanceof gregtech.api.metatileentity.BaseMetaTileEntity bmte
                && bmte.getWorld() != null
                && bmte.getWorld().loadedTileEntityList != null) {
                if (buffer.stored() > 0) ResonanceRelief.awaitUpload(wakeOnRelief);
                bmte.tryDisableTicking();
            }
        }
    }

    @Override
    public void onBlockDestroyed() {
        if (isServerTile()) buffer.settle(worldTick());
        super.onBlockDestroyed();
    }

    @Override
    public void onExplosion() {
        if (isServerTile()) buffer.settle(worldTick());
        super.onExplosion();
    }

    @Override
    public boolean onRightclick(IGregTechTileEntity tile, EntityPlayer player) {
        return WirelessLinkDynamoGui.open(this, tile, player);
    }

    @Override
    protected boolean useMui2() {
        return true;
    }

    @Override
    protected boolean forceUseMui2() {
        return true;
    }

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager sync, UISettings settings) {
        return WirelessLinkDynamoGui.build(this, data, sync, settings);
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity tile, ForgeDirection side, ForgeDirection facing, int colorIndex,
        boolean active, boolean redstone) {
        ITexture casing = getCasingTexture();
        if (casing == null) casing = Textures.BlockIcons.MACHINE_CASINGS[VoltageIndex.LV][colorIndex + 1];
        return side == facing ? getTexturesActive(casing) : new ITexture[] { casing };
    }

    @Override
    public ITexture[] getTexturesActive(ITexture casing) {
        return WirelessLinkDynamoTextures.front(casing);
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture casing) {
        return WirelessLinkDynamoTextures.front(casing);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister register) {
        super.registerIcons(register);
        WirelessLinkDynamoTextures.init();
    }

}
