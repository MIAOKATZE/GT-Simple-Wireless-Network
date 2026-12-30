// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.tile;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;

import com.miaokatze.gtswn.common.panel.NetworkScreen;

import appeng.hooks.TickHandler;

public class TileEntityNetworkInfoPanelExtender extends TileEntity {

    private int coreX;
    private int coreY;
    private int coreZ;
    private boolean partOfScreen;
    private NetworkScreen screen;

    @Override
    public boolean canUpdate() {
        return false;
    }

    @Override
    public void validate() {
        super.validate();
        if (partOfScreen && worldObj != null && !worldObj.isRemote) {
            TickHandler.INSTANCE.addCallable(worldObj, ignored -> {
                checkStaleCoreMembership();
                return null;
            });
        }
    }

    void checkStaleCoreMembership() {
        if (isInvalid() || !partOfScreen || worldObj == null || worldObj.isRemote) return;
        // Unload alone is not deletion. Once the core is loaded, stale saved attachments can be retired.
        if (!worldObj.blockExists(coreX, coreY, coreZ)) return;
        TileEntityNetworkInfoPanel core = getCore();
        if (core == null) {
            detachFromCore();
            return;
        }
        NetworkScreen current = core.getScreen();
        if (current != null && (xCoord < current.minX || xCoord > current.maxX
            || yCoord < current.minY
            || yCoord > current.maxY
            || zCoord < current.minZ
            || zCoord > current.maxZ
            || getBlockMetadata() != current.facing)) detachFromCore();
    }

    public void attachToCore(TileEntityNetworkInfoPanel core, NetworkScreen nextScreen) {
        coreX = core.xCoord;
        coreY = core.yCoord;
        coreZ = core.zCoord;
        partOfScreen = true;
        screen = nextScreen;
        markDirty();
        if (worldObj != null) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        }
    }

    public void detachFromCore() {
        partOfScreen = false;
        screen = null;
        markDirty();
        if (worldObj != null) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        }
    }

    /** Membership belongs to one core even when two proposed display rectangles overlap. */
    public boolean isAttachedTo(TileEntityNetworkInfoPanel core) {
        return partOfScreen && coreX == core.xCoord && coreY == core.yCoord && coreZ == core.zCoord;
    }

    public TileEntityNetworkInfoPanel getCore() {
        if (!partOfScreen || worldObj == null || !worldObj.blockExists(coreX, coreY, coreZ)) {
            return null;
        }
        TileEntity tile = worldObj.getTileEntity(coreX, coreY, coreZ);
        if (tile instanceof TileEntityNetworkInfoPanel) {
            return (TileEntityNetworkInfoPanel) tile;
        }
        return null;
    }

    public NetworkScreen getScreen() {
        return screen;
    }

    public boolean isPartOfScreen() {
        return partOfScreen;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        coreX = tag.getInteger("coreX");
        coreY = tag.getInteger("coreY");
        coreZ = tag.getInteger("coreZ");
        partOfScreen = tag.getBoolean("partOfScreen");
        screen = tag.hasKey("screen") ? NetworkScreen.fromNBT(tag.getCompoundTag("screen")) : null;
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        tag.setInteger("coreX", coreX);
        tag.setInteger("coreY", coreY);
        tag.setInteger("coreZ", coreZ);
        tag.setBoolean("partOfScreen", partOfScreen);
        if (screen != null) {
            tag.setTag("screen", screen.toNBT());
        }
    }

    @Override
    public Packet getDescriptionPacket() {
        NBTTagCompound tag = new NBTTagCompound();
        writeToNBT(tag);
        return new S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 1, tag);
    }

    @Override
    public void onDataPacket(NetworkManager net, S35PacketUpdateTileEntity pkt) {
        readFromNBT(pkt.func_148857_g());
    }
}
