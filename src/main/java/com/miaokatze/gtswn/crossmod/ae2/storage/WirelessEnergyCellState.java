// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import java.math.BigDecimal;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.common.storage.WirelessStoragePlacement;
import com.miaokatze.gtswn.common.storage.WirelessStoragePower;

import appeng.api.config.Actionable;
import appeng.api.networking.IGridNode;
import appeng.api.networking.ticking.ITickManager;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.ticking.TickingRequest;
import appeng.hooks.TickHandler;
import appeng.tile.networking.TileEnergyCell;
import appeng.util.SettingsFrom;

/** Wireless ownership and schedule. All energy belongs to the host's native AE buffer. */
public final class WirelessEnergyCellState {

    private static final String OWNER_MOST = "gtswnWirelessOwnerMost";
    private static final String OWNER_LEAST = "gtswnWirelessOwnerLeast";
    private static final String DEADLINE = "gtswnWirelessNextRefill";
    private static final String NATIVE_POWER = "internalCurrentPower";
    // AE constructs its initial tick rate as (min + max) / 2 using signed int arithmetic.
    private static final int MAX_GRID_DELAY = Integer.MAX_VALUE / 2;

    final TileEnergyCell tile;
    final WirelessStorageKind kind;
    private UUID owner;

    UUID owner() {
        return owner;
    }

    private long nextRefill = -1;
    private int gridDelay;
    private boolean placed;
    private boolean placing;
    private boolean sleeping;
    private double permittedDeposit;

    WirelessEnergyCellState(TileEnergyCell tile, WirelessStorageKind kind) {
        this.tile = tile;
        this.kind = kind;
    }

    void place(EntityPlayer player, Runnable nativePlacement) {
        if (placed) return;
        placed = true;
        acceptInstallation(nativePlacement);
        World world = tile.getWorldObj();
        if (!world.isRemote) {
            owner = player == null ? null : player.getUniqueID();
            nextRefill = world.getTotalWorldTime() + kind.intervalTicks();
            tile.markDirty();
            WirelessStoragePlacement.afterNativePlacement(tile, this::refill);
        }
    }

    private void acceptInstallation(Runnable nativePlacement) {
        placing = true;
        try {
            nativePlacement.run();
        } finally {
            placing = false;
        }
    }

    NBTTagCompound settingsForInstallation(SettingsFrom from, NBTTagCompound tag) {
        if (from != SettingsFrom.DISMANTLE_ITEM) return tag;
        if (!placing || tag == null) return null;
        placing = false;
        return boundedPower(tag);
    }

    NBTTagCompound forDrop(SettingsFrom from, NBTTagCompound tag) {
        if (tag != null && from == SettingsFrom.DISMANTLE_ITEM && nextRefill >= 0) tag.setLong(DEADLINE, nextRefill);
        return tag;
    }

    NBTTagCompound fromSave(NBTTagCompound tag) {
        owner = tag.hasKey(OWNER_MOST, 4) && tag.hasKey(OWNER_LEAST, 4)
            ? new UUID(tag.getLong(OWNER_MOST), tag.getLong(OWNER_LEAST))
            : null;
        nextRefill = readDeadline(tag);
        return boundedPower(tag);
    }

    void write(NBTTagCompound tag) {
        if (owner != null) {
            tag.setLong(OWNER_MOST, owner.getMostSignificantBits());
            tag.setLong(OWNER_LEAST, owner.getLeastSignificantBits());
        }
        if (nextRefill >= 0) tag.setLong(DEADLINE, nextRefill);
    }

    private NBTTagCompound boundedPower(NBTTagCompound tag) {
        NBTTagCompound power = new NBTTagCompound();
        double current = tag.getDouble(NATIVE_POWER);
        power.setDouble(
            NATIVE_POWER,
            Double.isFinite(current) ? Math.max(0, Math.min(current, tile.getAEMaxPower())) : 0);
        return power;
    }

    private static long readDeadline(NBTTagCompound tag) {
        return tag.hasKey(DEADLINE, 4) ? Math.max(-1, tag.getLong(DEADLINE)) : -1;
    }

    void ensureDeadline() {
        World world = tile.getWorldObj();
        if (nextRefill < 0 && world != null && !world.isRemote) {
            nextRefill = world.getTotalWorldTime() + kind.intervalTicks();
            tile.markDirty();
        }
    }

    TickingRequest requestTicks() {
        gridDelay = delayUntilRefill();
        sleeping = false;
        return new TickingRequest(gridDelay, gridDelay, false, false);
    }

    TickRateModulation tick(IGridNode node) {
        sleeping = false;
        World world = tile.getWorldObj();
        if (world == null || world.isRemote || tile.isInvalid()) {
            sleeping = true;
            return TickRateModulation.SLEEP;
        }
        double before = tile.getAECurrentPower();
        double capacity = tile.getAEMaxPower();
        if (owner == null || !(before < capacity) || !Double.isFinite(capacity)) {
            sleeping = true;
            return TickRateModulation.SLEEP;
        }
        long now = world.getTotalWorldTime();
        if (nextRefill < 0) ensureDeadline();
        if (now >= nextRefill) {
            nextRefill = now + kind.intervalTicks();
            double powerBeforeRefill = tile.getAECurrentPower();
            refill();
            // Coalesce markDirty: deposit() already calls markDirty() when power changed.
            if (tile.getAECurrentPower() == powerBeforeRefill) tile.markDirty();
            if (!(tile.getAECurrentPower() < capacity)) {
                sleeping = true;
                return TickRateModulation.SLEEP;
            }
        }
        if (gridDelay != delayUntilRefill()) {
            // Re-arming inside tickingRequest would enqueue both the old and new AE TickTracker.
            TickHandler.INSTANCE.addCallable(null, ignored -> {
                if (!tile.isInvalid() && tile.getProxy()
                    .getNode() == node && node.getGrid() != null) {
                    ITickManager manager = node.getGrid()
                        .getCache(ITickManager.class);
                    manager.updateTickRate(node);
                }
                return null;
            });
        }
        return TickRateModulation.SAME;
    }

    public void wake() {
        if (!sleeping) return;
        World world = tile.getWorldObj();
        if (world == null || world.isRemote || tile.isInvalid() || owner == null) return;
        IGridNode node = tile.getProxy()
            .getNode();
        if (node != null && node.getGrid() != null) {
            ITickManager manager = node.getGrid()
                .getCache(ITickManager.class);
            if (manager != null) {
                sleeping = false;
                manager.wakeDevice(node);
            }
        }
    }

    private int delayUntilRefill() {
        return (int) Math.max(1, Math.min(MAX_GRID_DELAY, ticksRemaining()));
    }

    long ticksRemaining() {
        return nextRefill < 0 || tile.getWorldObj() == null ? kind.intervalTicks()
            : Math.max(
                0,
                nextRefill - tile.getWorldObj()
                    .getTotalWorldTime());
    }

    private void refill() {
        double before = tile.getAECurrentPower();
        double capacity = tile.getAEMaxPower();
        if (owner == null || !(before < capacity) || !Double.isFinite(capacity)) return;
        BigDecimal missing = BigDecimal.valueOf(capacity)
            .subtract(BigDecimal.valueOf(before));
        WirelessStoragePower.refill(
            owner,
            kind,
            missing,
            () -> BigDecimal.valueOf(tile.getAECurrentPower()),
            () -> deposit(capacity - before));
    }

    private void deposit(double amount) {
        double before = tile.getAECurrentPower();
        try {
            if (tile.getProxy()
                .isReady()) {
                permittedDeposit = amount;
                tile.injectAEPower(amount, Actionable.MODULATE);
            } else {
                // A newly placed empty cell has no AE node to publish an injection event to yet.
                // Native onReady imports this same buffer into the grid and updates the charge display.
                NBTTagCompound power = new NBTTagCompound();
                power.setDouble(NATIVE_POWER, before + amount);
                acceptInstallation(() -> tile.uploadSettings(SettingsFrom.DISMANTLE_ITEM, power));
            }
        } finally {
            permittedDeposit = 0;
            if (tile.getAECurrentPower() != before) tile.markDirty();
        }
    }

    /** Consumed before AE posts its synchronous power event. */
    boolean consumeDeposit(double amount, Actionable mode) {
        if (mode != Actionable.MODULATE || !(amount > 0) || amount != permittedDeposit) return false;
        permittedDeposit = 0;
        return true;
    }
}
