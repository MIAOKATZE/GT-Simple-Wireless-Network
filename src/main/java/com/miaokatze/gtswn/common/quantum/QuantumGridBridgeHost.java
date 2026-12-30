// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import java.util.EnumSet;

import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.networking.GridFlags;
import appeng.api.networking.GridNotification;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridHost;
import appeng.api.util.AECableType;
import appeng.api.util.AEColor;

/** Shared non-world-accessible dense bridge defaults for off-world quantum AE2 grid hosts. */
interface QuantumGridBridgeHost extends IGridBlock, IGridHost {

    @Override
    default double getIdlePowerUsage() {
        return 0;
    }

    @Override
    default EnumSet<GridFlags> getFlags() {
        return EnumSet.of(GridFlags.DENSE_CAPACITY);
    }

    @Override
    default boolean isWorldAccessible() {
        return false;
    }

    @Override
    default AEColor getGridColor() {
        return AEColor.Transparent;
    }

    @Override
    default void onGridNotification(GridNotification notification) {}

    @Override
    default void setNetworkStatus(IGrid grid, int channelsInUse) {}

    @Override
    default EnumSet<ForgeDirection> getConnectableSides() {
        return EnumSet.noneOf(ForgeDirection.class);
    }

    @Override
    default IGridHost getMachine() {
        return this;
    }

    @Override
    default void gridChanged() {}

    @Override
    default ItemStack getMachineRepresentation() {
        return null;
    }

    @Override
    default AECableType getCableConnectionType(ForgeDirection direction) {
        return AECableType.NONE;
    }
}
