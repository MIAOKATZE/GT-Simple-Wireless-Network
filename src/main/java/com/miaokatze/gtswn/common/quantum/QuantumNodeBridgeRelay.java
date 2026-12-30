// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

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
