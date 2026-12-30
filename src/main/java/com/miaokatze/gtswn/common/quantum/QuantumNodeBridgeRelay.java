// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.networking.IGridNode;
import appeng.api.util.DimensionalCoord;

/** A runtime bridge endpoint represents the quantum node's actor without changing the controller's owner. */
public final class QuantumNodeBridgeRelay implements QuantumGridBridgeHost {

    private final TileEntityNetworkQuantumNode owner;
    private final DimensionalCoord location;
    private IGridNode node;

    public QuantumNodeBridgeRelay(TileEntityNetworkQuantumNode owner, DimensionalCoord location) {
        this.owner = owner;
        this.location = location;
    }

    public void attach(IGridNode node) {
        this.node = node;
    }

    public TileEntityNetworkQuantumNode owner() {
        return owner;
    }

    public boolean isOwned() {
        return node != null && owner.ownsBridgeRelay(node);
    }

    @Override
    public DimensionalCoord getLocation() {
        return location;
    }

    @Override
    public IGridNode getGridNode(ForgeDirection direction) {
        return node;
    }

    @Override
    public void securityBreak() {
        owner.bridgeSecurityBreak(node);
        node = null;
    }
}
