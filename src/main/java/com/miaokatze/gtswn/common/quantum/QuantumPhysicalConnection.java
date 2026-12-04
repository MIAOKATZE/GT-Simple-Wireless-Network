// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.exceptions.SecurityConnectionException;
import appeng.api.networking.IGridNode;
import appeng.me.GridNode;
import appeng.util.Platform;

/** Policy for world-adjacent AE discovery. Internal parts and the wireless bridge have no direction. */
public final class QuantumPhysicalConnection {

    private QuantumPhysicalConnection() {}

    public static boolean isQuantumCenter(IGridNode node) {
        return QuantumNodeTypes.core(node.getMachine()) != null;
    }

    public static boolean blocksAdjacentCenters(IGridNode first, IGridNode second) {
        return isQuantumCenter(first) && isQuantumCenter(second);
    }

    public static boolean allowsDiscovery(GridNode peer, GridNode source) {
        return QuantumConnectionSecurity.bypassesNativeCheck(peer, source)
            || QuantumConnectionSecurity.permitsNativeConnectionAfterOverride(peer, source)
                && !Platform.securityCheck(peer, source);
    }

    /** A physical connection that failed only the quantum cold-grid merge rule. */
    public static final class ColdMergeDenied extends SecurityConnectionException {

        private static final long serialVersionUID = 1L;
        private final IGridNode peer;
        private final IGridNode source;
        private final ForgeDirection direction;

        public ColdMergeDenied(IGridNode peer, IGridNode source, ForgeDirection direction) {
            this.peer = peer;
            this.source = source;
            this.direction = direction;
        }

        public boolean isFor(IGridNode peer, IGridNode source, ForgeDirection direction) {
            return this.peer == peer && this.source == source && this.direction == direction;
        }
    }
}
