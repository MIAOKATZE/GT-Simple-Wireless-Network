// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import java.util.IdentityHashMap;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.pathfinding.IPathItem;
import appeng.tile.networking.TileController;

/** Channel assignment only. Bridge ownership, authorization and lifetime stay with the shared hub. */
public final class QuantumSharedChannelRoutes {

    private static final ThreadLocal<Calculation> CURRENT = new ThreadLocal<>();

    private QuantumSharedChannelRoutes() {}

    public static boolean isDedicatedUplink(GridConnection edge) {
        if (edge.hasDirection()) return false;
        IGridNode a = edge.a();
        IGridNode b = edge.b();
        return isUplinkFor(a, b, edge) || isUplinkFor(b, a, edge);
    }

    private static boolean isUplinkFor(IGridNode relay, IGridNode anchor, IGridConnection edge) {
        if (QuantumSharedBridgeHub.uplinkFor(relay) != edge) return false;
        Object controller = anchor.getMachine();
        return controller instanceof TileController && isLive(relay, anchor, edge);
    }

    private static boolean isLive(IGridNode node, IGridNode peer, IGridConnection edge) {
        IGrid grid = node.getGrid();
        return grid != null && peer.getGrid() == grid
            && QuantumConnectionMembership.contains(node, edge)
            && QuantumConnectionMembership.contains(peer, edge);
    }

    private static boolean isDedicatedRoute(Calculation calculation, GridNode node, GridConnection edge) {
        if (edge.hasDirection() || (edge.a() != node && edge.b() != node) || node.hasFlag(GridFlags.CANNOT_CARRY))
            return false;
        IGridNode peer = edge.getOtherSide(node);
        if (isUplinkFor(node, peer, edge)) return true;
        GridConnection relayRoute = calculation.selected.get(peer);
        if (relayRoute == null) return false;
        return QuantumSharedBridgeHub.branchFor(node) == edge && QuantumSharedBridgeHub.relayFor(node) == peer
            && QuantumSharedBridgeHub.uplinkFor(peer) == relayRoute
            && isDedicatedUplink(relayRoute)
            && isLive(node, peer, edge);
    }

    public static Calculation begin(IGrid grid, boolean hasDedicatedUplink) {
        Calculation previous = CURRENT.get();
        if (hasDedicatedUplink) CURRENT.set(new Calculation(grid));
        else if (previous != null) CURRENT.remove();
        return previous;
    }

    public static void finish(Calculation previous, boolean hasDedicatedUplink) {
        if (previous != null) CURRENT.set(previous);
        else if (hasDedicatedUplink) CURRENT.remove();
    }

    public static void select(GridNode node, IPathItem incoming) {
        Calculation current = CURRENT.get();
        if (current == null || current.grid != node.getGrid()) return;
        if (incoming instanceof GridConnection && isDedicatedRoute(current, node, (GridConnection) incoming))
            current.selected.put(node, (GridConnection) incoming);
        else current.selected.remove(node);
    }

    public static boolean usesDedicatedCapacity(GridNode node) {
        Calculation current = CURRENT.get();
        if (current == null || current.grid != node.getGrid()) return false;
        GridConnection selected = current.selected.get(node);
        return selected != null && isDedicatedRoute(current, node, selected);
    }

    public static final class Calculation {

        private final IGrid grid;
        private final IdentityHashMap<GridNode, GridConnection> selected = new IdentityHashMap<>();

        private Calculation(IGrid grid) {
            this.grid = grid;
        }
    }
}
