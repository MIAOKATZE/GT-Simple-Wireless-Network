// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import appeng.api.networking.IGrid;
import appeng.api.networking.pathing.ControllerState;
import appeng.api.networking.pathing.IPathingGrid;

/** Uses the native path cache to suspend channels while a shared relay has no authorized uplink. */
public final class QuantumSharedConflict {

    public interface Pending {

        void gtswn$recalculateSharedController();

        boolean gtswn$hasColdPending();

        void gtswn$markMayHaveColdPending();

        boolean gtswn$blocksSharedInventory();

        void gtswn$setSharedInventoryBlocked(boolean standalone);

        void gtswn$beginSharedInventoryChange();

        void gtswn$endSharedInventoryChange();
    }

    private QuantumSharedConflict() {}

    public static ControllerState resolve(ControllerState stock, boolean standalone, Pending nativePath) {
        if (stock != ControllerState.CONTROLLER_CONFLICT && (standalone || nativePath.gtswn$hasColdPending())) {
            return ControllerState.CONTROLLER_CONFLICT;
        }
        return stock;
    }

    public static void update(IGrid grid) {
        update(grid, null);
    }

    static void update(IGrid grid, QuantumSharedBridgeHub movingRelay) {
        Pending path = path(grid);
        if (path != null) {
            path.gtswn$setSharedInventoryBlocked(QuantumSharedBridgeHub.standaloneConflicts(grid, movingRelay));
            path.gtswn$recalculateSharedController();
        }
    }

    public static boolean blocksInventory(IGrid grid) {
        Pending path = path(grid);
        return path != null && path.gtswn$blocksSharedInventory();
    }

    static Pending beginInventoryChange(IGrid grid) {
        Pending path = path(grid);
        if (path != null) path.gtswn$beginSharedInventoryChange();
        return path;
    }

    private static Pending path(IGrid grid) {
        return grid != null && grid.getCache(IPathingGrid.class) instanceof Pending pending ? pending : null;
    }

    public static void moveColdPending(IGrid previous, IGrid current) {
        Pending currentPath = path(current);
        if (currentPath != null) {
            currentPath.gtswn$markMayHaveColdPending();
            currentPath.gtswn$recalculateSharedController();
        }
        Pending previousPath = path(previous);
        if (previousPath != null) previousPath.gtswn$recalculateSharedController();
    }
}
