// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.enderio.storage;

import java.math.BigDecimal;
import java.util.UUID;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.common.storage.WirelessStoragePlacement;
import com.miaokatze.gtswn.common.storage.WirelessStoragePower;
import com.miaokatze.gtswn.common.storage.WirelessStorageStatus;

import crazypants.enderio.machine.IoMode;
import crazypants.enderio.machine.capbank.CapBankType;
import crazypants.enderio.machine.capbank.TileCapBank;
import crazypants.enderio.machine.capbank.network.ICapBankNetwork;
import crazypants.enderio.machine.capbank.network.NetworkUtil;

public final class WirelessCapBankTile extends TileCapBank implements WirelessStorageStatus {

    private static final String NEXT_REFILL = "gtswnNextRefill";
    private static final String OWNER_MOST = "gtswnOwnerMost";
    private static final String OWNER_LEAST = "gtswnOwnerLeast";

    private WirelessCapBankType tier;
    private UUID owner;
    private long nextRefill = -1;
    private boolean placed;

    public WirelessCapBankTile() {}

    WirelessCapBankTile(int meta) {
        tier = WirelessCapBankType.fromMeta(meta);
    }

    @Override
    public CapBankType getType() {
        if (tier != null) return tier;
        return worldObj == null ? WirelessCapBankType.STANDARD : WirelessCapBankType.fromMeta(getBlockMetadata());
    }

    boolean beginPlacement(EntityLivingBase placer) {
        if (placed) return false;
        placed = true;
        // Rebuild from the carried charge and the new owner if a neighbour already enrolled this tile.
        if (getNetwork() != null) getNetwork().destroyNetwork();
        tier = WirelessCapBankType.fromMeta(getBlockMetadata());
        owner = placer instanceof EntityPlayer ? ((EntityPlayer) placer).getGameProfile()
            .getId() : null;
        return true;
    }

    void finishPlacement() {
        schedule(worldObj.getTotalWorldTime() + wirelessKind().intervalTicks());
        markDirty();
        WirelessStoragePlacement.afterNativePlacement(this, () -> {
            if (getNetwork() == null) NetworkUtil.ensureValidNetwork(this);
            ICapBankNetwork network = getNetwork();
            if (network != null) {
                refillNetwork(network, worldObj.getTotalWorldTime());
                if (network instanceof WirelessCapBankNetworkAccess shares) shares.gtswn$flushWirelessShares();
            }
        });
    }

    private void ensureDeadline() {
        if (nextRefill < 0 && worldObj != null && !worldObj.isRemote) {
            schedule(worldObj.getTotalWorldTime() + wirelessKind().intervalTicks());
        }
    }

    private void schedule(long due) {
        if (nextRefill != due) {
            nextRefill = due;
            if (worldObj != null && !worldObj.isRemote) markDirty();
        }
    }

    @Override
    public boolean canConnectTo(TileCapBank neighbour) {
        if (!(neighbour instanceof WirelessCapBankTile) || owner == null) return false;
        WirelessCapBankTile other = (WirelessCapBankTile) neighbour;
        return owner.equals(other.owner) && getType() == other.getType();
    }

    /** Merges two member deadlines without overwriting a valid deadline with an uninitialized (-1) sentinel. */
    static long mergeNextRefill(long joining, long representative) {
        return WirelessStoragePlacement.mergeNextRefill(joining, representative);
    }

    @Override
    public boolean setNetwork(ICapBankNetwork network) {
        // The client receives an already-authoritative network ID, often before member NBT arrives.
        if (worldObj != null && worldObj.isRemote) return super.setNetwork(network);
        if (network != null) {
            ensureDeadline();
            if (!network.getMembers()
                .isEmpty()) {
                TileCapBank first = network.getMembers()
                    .iterator()
                    .next();
                if (!canConnectTo(first)) return false;
                WirelessCapBankTile representative = (WirelessCapBankTile) first;
                long merged = mergeNextRefill(nextRefill, representative.nextRefill);
                if (merged >= 0L) {
                    if (merged != representative.nextRefill) {
                        for (TileCapBank member : network.getMembers()) {
                            ((WirelessCapBankTile) member).schedule(merged);
                        }
                    }
                    schedule(merged);
                }
            }
        }
        return super.setNetwork(network);
    }

    /** Called once for this native network, before equipment charging, external output and member writeback. */
    public void tickWirelessNetwork(ICapBankNetwork network) {
        if (worldObj == null || worldObj.isRemote || getNetwork() != network) return;
        ensureDeadline();
        long now = worldObj.getTotalWorldTime();
        if (now < nextRefill) return;
        refillNetwork(network, now);
    }

    private void refillNetwork(ICapBankNetwork network, long now) {
        long missing = network.getMaxEnergyStoredL() - network.getEnergyStoredL();
        if (owner == null || missing <= 0) return;
        long due = now + wirelessKind().intervalTicks();
        for (TileCapBank member : network.getMembers()) {
            ((WirelessCapBankTile) member).schedule(due);
        }
        WirelessStoragePower.refill(
            owner,
            wirelessKind(),
            BigDecimal.valueOf(missing),
            () -> BigDecimal.valueOf(network.getEnergyStoredL()),
            () -> {
                long remaining = Math.min(missing, network.getMaxEnergyStoredL() - network.getEnergyStoredL());
                while (remaining > 0) {
                    int part = (int) Math.min(remaining, Integer.MAX_VALUE);
                    network.addEnergy(part);
                    remaining -= part;
                }
            });
    }

    @Override
    public void setEnergyStored(int amount) {
        int old = getEnergyStored();
        super.setEnergyStored(amount);
        if (old != getEnergyStored() && worldObj != null && !worldObj.isRemote) markDirty();
    }

    @Override
    public int receiveEnergy(ForgeDirection side, int amount, boolean simulate) {
        return 0;
    }

    @Override
    public int getMaxEnergyRecieved(ForgeDirection side) {
        return 0;
    }

    @Override
    public int getMaxInput() {
        return 0;
    }

    @Override
    public boolean isInputEnabled(ForgeDirection side) {
        return false;
    }

    @Override
    public void addEnergy(int amount) {
        if (amount < 0) super.addEnergy(amount);
    }

    @Override
    public boolean supportsMode(ForgeDirection side, IoMode mode) {
        return !mode.pulls() && super.supportsMode(side, mode);
    }

    @Override
    public IoMode toggleIoModeForFace(ForgeDirection side) {
        IoMode current = getIoMode(side);
        IoMode next = current == IoMode.PUSH ? IoMode.DISABLED
            : current == IoMode.DISABLED && supportsMode(side, IoMode.NONE) ? IoMode.NONE : IoMode.PUSH;
        setIoMode(side, next);
        return getIoMode(side);
    }

    @Override
    public void setIoMode(ForgeDirection side, IoMode mode, boolean updateReceptors) {
        IoMode actual = mode == IoMode.PULL ? IoMode.DISABLED : mode == IoMode.PUSH_PULL ? IoMode.PUSH : mode;
        super.setIoMode(side, actual, updateReceptors);
    }

    @Override
    public String getInventoryName() {
        return getType().getUnlocalizedName() + ".name";
    }

    @Override
    public WirelessStorageKind wirelessKind() {
        return ((WirelessCapBankType) getType()).kind;
    }

    @Override
    public Number wirelessStored() {
        return getEnergyStoredL();
    }

    @Override
    public Number wirelessCapacity() {
        return getMaxEnergyStoredL();
    }

    @Override
    public java.util.UUID wirelessOwner() {
        return owner;
    }

    @Override
    public long wirelessTicksRemaining() {
        return nextRefill < 0 || worldObj == null ? wirelessKind().intervalTicks()
            : Math.max(0, nextRefill - worldObj.getTotalWorldTime());
    }

    @Override
    public void writeCommonNBT(NBTTagCompound tag) {
        ICapBankNetwork network = getNetwork();
        if (network instanceof WirelessCapBankNetworkAccess) {
            ((WirelessCapBankNetworkAccess) network).gtswn$flushWirelessShares();
        }
        super.writeCommonNBT(tag);
        if (nextRefill >= 0) tag.setLong(NEXT_REFILL, nextRefill);
    }

    @Override
    public void readCommonNBT(NBTTagCompound tag) {
        if (tier == null) {
            tier = CapBankType.VIBRANT.getUid()
                .equals(tag.getString("type")) ? WirelessCapBankType.VIBRANT : WirelessCapBankType.STANDARD;
        }
        super.readCommonNBT(tag);
        if (tag.hasKey(NEXT_REFILL)) nextRefill = Math.max(-1L, tag.getLong(NEXT_REFILL));
    }

    @Override
    protected void writeCustomNBT(NBTTagCompound tag) {
        super.writeCustomNBT(tag);
        if (owner != null) {
            tag.setLong(OWNER_MOST, owner.getMostSignificantBits());
            tag.setLong(OWNER_LEAST, owner.getLeastSignificantBits());
        }
    }

    @Override
    protected void readCustomNBT(NBTTagCompound tag) {
        super.readCustomNBT(tag);
        owner = tag.hasKey(OWNER_MOST) && tag.hasKey(OWNER_LEAST)
            ? new UUID(tag.getLong(OWNER_MOST), tag.getLong(OWNER_LEAST))
            : null;
    }
}
