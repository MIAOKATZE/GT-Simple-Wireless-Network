// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.machine;

import java.util.UUID;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.gui.WirelessLinkDynamoGui;
import com.miaokatze.gtswn.common.util.CoverMaths;
import com.miaokatze.gtswn.common.util.WirelessDeviceTooltip;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.Textures;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.common.misc.WirelessNetworkManager;
import tectech.thing.metaTileEntity.hatch.MTEHatchDynamoMulti;

@IMetaTileEntity.SkipGenerateDescription
@IMetaTileEntity.SkipGenerateName
public final class WirelessLinkDynamoHatch extends MTEHatchDynamoMulti {

    private static final String AMPERAGE_KEY = "gtswnWorkingAmperage";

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
            long net = CoverMaths.afterUplinkLoss(gross, Config.secondaryUplinkLossEU);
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
        return WirelessDeviceTooltip.description(GTSWNItemList.Wireless_Link_Dynamo_Hatch.name(), false);
    }

    public int getWorkingAmperage() {
        return Amperes;
    }

    public void setWorkingAmperage(int value) {
        int amperage = Math.max(1, value);
        if (Amperes != amperage) {
            Amperes = amperage;
            markDirty();
        }
    }

    @Override
    public void setAmperes(int amperage) {
        setWorkingAmperage(amperage);
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setInteger(AMPERAGE_KEY, getWorkingAmperage());
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        Amperes = tag.hasKey(AMPERAGE_KEY, 3) ? Math.max(1, tag.getInteger(AMPERAGE_KEY)) : Integer.MAX_VALUE;
    }

    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        if (getWorkingAmperage() != Integer.MAX_VALUE) tag.setInteger(AMPERAGE_KEY, getWorkingAmperage());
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

    /** Partial acceptance is meaningful to a controller that can offer the rest to its next dynamo. */
    public long acceptGeneratedEU(long offered) {
        return isServerTile() ? buffer.receive(offered, false, worldTick()) : 0L;
    }

    /** The GT base returns a boolean, so a rejected packet must leave the entire packet with its sender. */
    public boolean acceptWholePacket(long offered) {
        return offered > 0 && isServerTile() && buffer.receive(offered, true, worldTick()) == offered;
    }

    @Override
    public void setEUVar(long value) {
        if (value < 0) return;
        if (isServerTile()) buffer.setAbsolute(value, worldTick());
        else super.setEUVar(value);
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
        if (tile.isServerSide() && tick > 0 && tick % Config.wirelessLinkDynamoSyncIntervalTicks == 0) {
            buffer.periodic(worldTick());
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
