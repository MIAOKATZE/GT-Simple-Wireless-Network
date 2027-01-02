// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import net.minecraft.nbt.NBTTagCompound;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.common.storage.WirelessStorageStatus;

import appeng.api.config.Actionable;
import appeng.api.networking.IGridNode;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.ticking.TickingRequest;
import appeng.tile.TileEvent;
import appeng.tile.events.TileEventType;

/** Both native AE cell tiles share the same wireless contract and the same injection guard. */
public interface WirelessEnergyCell extends IGridTickable, WirelessStorageStatus {

    WirelessEnergyCellState wirelessState();

    default boolean consumeWirelessDeposit(double amount, Actionable mode) {
        return wirelessState().consumeDeposit(amount, mode);
    }

    @TileEvent(TileEventType.WORLD_NBT_WRITE)
    default void writeWirelessState(NBTTagCompound tag) {
        wirelessState().write(tag);
    }

    @Override
    default TickingRequest getTickingRequest(IGridNode node) {
        return wirelessState().requestTicks();
    }

    @Override
    default TickRateModulation tickingRequest(IGridNode node, int ticksSinceLastCall) {
        return wirelessState().tick(node);
    }

    @Override
    default WirelessStorageKind wirelessKind() {
        return wirelessState().kind;
    }

    @Override
    default Number wirelessStored() {
        return wirelessState().tile.getAECurrentPower();
    }

    @Override
    default Number wirelessCapacity() {
        return wirelessState().tile.getAEMaxPower();
    }

    @Override
    default java.util.UUID wirelessOwner() {
        return wirelessState().owner();
    }

    @Override
    default long wirelessTicksRemaining() {
        return wirelessState().ticksRemaining();
    }
}
