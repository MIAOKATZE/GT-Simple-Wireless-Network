// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.dashboard;

import static com.miaokatze.gtswn.common.tile.screen.ScreenStructureUtil.*;

import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

public final class DashboardTile extends TileEntity {

    public UUID owner;
    DashboardRuntime.Channel channel;
    private long revision = -1;
    private WallShape<DashboardTile> shape;
    boolean conflict;
    private boolean unloadedEdge;
    private long retry;

    @Override
    public boolean canUpdate() {
        return false;
    }

    @Override
    public void validate() {
        super.validate();
        DashboardRuntime.changed(this, true);
    }

    @Override
    public void invalidate() {
        DashboardRuntime.changed(this, false);
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        DashboardRuntime.changed(this, false);
    }

    /** No special controller block. Keep a single copy on a surviving neighbour when this cell is mined. */
    public void transferMount(int f) {
        if (channel == null || f < 0 || f > 5) return;
        for (int axis = 0; axis < 2; axis++) for (int sign = -1; sign <= 1; sign += 2) {
            int x = xCoord + (axis == 0 ? sign * RIGHT_X[f] : 0);
            int y = yCoord + (axis == 1 ? sign * DOWN_Y[f] : 0);
            int z = zCoord + sign * (axis == 0 ? RIGHT_Z[f] : DOWN_Z[f]);
            if (!worldObj.blockExists(x, y, z) || worldObj.getBlockMetadata(x, y, z) != f
                || !(worldObj.getTileEntity(x, y, z) instanceof DashboardTile next)
                || next.channel != null
                || !channel.owner.equals(next.owner)) continue;
            DashboardRuntime.changed(this, false);
            next.channel = channel;
            channel = null;
            next.markDirty();
            DashboardRuntime.changed(next, true);
            return;
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        if (owner != null) tag.setString("owner", owner.toString());
        if (channel != null) {
            tag.setString("mount", channel.id.toString());
            tag.setByteArray("layout", channel.saved);
        }
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        owner = null;
        channel = null;
        try {
            owner = UUID.fromString(tag.getString("owner"));
            if (tag.hasKey("mount")) {
                byte[] data = tag.getByteArray("layout");
                if (Board.decode(data, true) != null)
                    channel = new DashboardRuntime.Channel(owner, UUID.fromString(tag.getString("mount")), data);
            }
        } catch (IllegalArgumentException corrupt) {
            channel = null;
        }
    }

    WallShape<DashboardTile> shape(long generation) {
        if (channel != null && revision == generation && (!unloadedEdge || worldObj.getTotalWorldTime() < retry))
            return shape;
        conflict = false;
        unloadedEdge = false;
        revision = generation;
        int f = getBlockMetadata();
        if (owner == null || f < 0 || f > 5) return shape = null;
        boolean[] incomplete = { false };
        shape = WallShape.scan((u, v) -> {
            int x = xCoord + u * RIGHT_X[f], y = yCoord + v * DOWN_Y[f], z = zCoord + u * RIGHT_Z[f] + v * DOWN_Z[f];
            if (y < 0 || y >= worldObj.getHeight()) return null;
            if (!worldObj.blockExists(x, y, z)) {
                unloadedEdge = true;
                incomplete[0] = true;
                return null;
            }
            if (worldObj.getBlock(x, y, z) != getBlockType() || worldObj.getBlockMetadata(x, y, z) != f) return null;
            if (!(worldObj.getTileEntity(x, y, z) instanceof DashboardTile tile) || !owner.equals(tile.owner)) {
                incomplete[0] = true;
                return null;
            }
            if (tile != this && tile.channel != null) conflict = true;
            return tile;
        });
        if (incomplete[0]) shape = null;
        if (unloadedEdge) retry = worldObj.getTotalWorldTime() + 80;
        WallShape<DashboardTile> result = shape;
        if (channel == null) shape = null;
        return result;
    }
}
