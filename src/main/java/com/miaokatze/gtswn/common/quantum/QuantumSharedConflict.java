// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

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
    }

    private QuantumSharedConflict() {}

    public static ControllerState resolve(IGrid grid, ControllerState stock, Pending nativePath) {
        if (stock != ControllerState.CONTROLLER_CONFLICT
            && (QuantumSharedBridgeHub.standaloneConflicts(grid) || nativePath.gtswn$hasColdPending())) {
            return ControllerState.CONTROLLER_CONFLICT;
        }
        return stock;
    }

    public static void update(IGrid grid) {
        if (grid == null) return;
        IPathingGrid path = grid.getCache(IPathingGrid.class);
        if (path instanceof Pending) ((Pending) path).gtswn$recalculateSharedController();
    }

    public static void moveColdPending(IGrid previous, IGrid current) {
        if (current != null) {
            IPathingGrid path = current.getCache(IPathingGrid.class);
            if (path instanceof Pending) ((Pending) path).gtswn$markMayHaveColdPending();
        }
        update(previous);
        update(current);
    }
}
