// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.mixins.ae2.TileCableBusAccessor;

import appeng.api.parts.IPart;
import appeng.parts.CableBusContainer;
import appeng.tile.networking.TileCableBus;

/** A block replacement transaction that retains the original AE2 container and all its parts. */
public final class QuantumBusReplacement {

    private QuantumBusReplacement() {}

    public interface Placement {

        boolean install();

        void restore();
    }

    static boolean installPrepared(Placement placement) {
        boolean committed;
        try {
            committed = placement.install();
        } catch (RuntimeException | Error failure) {
            try {
                placement.restore();
            } catch (RuntimeException | Error rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
        if (!committed) placement.restore();
        return committed;
    }

    public static boolean replace(TileCableBus original, TileEntityNetworkQuantumNode node, Placement placement) {
        CableBusContainer container = original.getCableBus();
        if (container.isEmpty() || container.getPart(ForgeDirection.UNKNOWN) != null) {
            return false;
        }
        // An adopted part must also be accepted when the client rebuilds the node's first update.
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (QuantumNodePartRules.conflicts(container.getPart(side))) return false;
        }
        // Check the rollback capability before detaching anything.
        TileCableBusAccessor restorer = (TileCableBusAccessor) (Object) original;
        boolean committed = false;
        try {
            node.adoptPartContainer(container);
            committed = placement.install();
            return committed;
        } finally {
            if (!committed) {
                try {
                    // setHost clears the previous host before rebinding. Assign cb only afterwards.
                    container.setHost(original);
                    for (ForgeDirection side : ForgeDirection.values()) {
                        IPart part = container.getPart(side);
                        if (part != null) {
                            part.setPartHostInfo(side, container, original);
                        }
                    }
                } finally {
                    restorer.gtswn$setCableBus(container);
                    placement.restore();
                }
            }
        }
    }

    /** Remove only the quantum core; the original parts stay live in a native AE2 host. */
    public static boolean removeCore(TileEntityNetworkQuantumNode original, TileCableBus bus, Placement placement) {
        CableBusContainer container = original.getPartContainer();
        if (!original.hasParts() || (container.getPart(ForgeDirection.UNKNOWN) != null
            && !(container.getPart(ForgeDirection.UNKNOWN) instanceof QuantumNodeCablePart))) {
            return false;
        }
        TileCableBusAccessor target = (TileCableBusAccessor) (Object) bus;
        NBTTagCompound proxyState = original.snapshotProxyForReplacement();
        boolean committed = false;
        try {
            try {
                container.setHost(bus);
                for (ForgeDirection side : ForgeDirection.values()) {
                    IPart part = container.getPart(side);
                    if (part != null) {
                        part.setPartHostInfo(side, container, bus);
                    }
                }
            } finally {
                target.gtswn$setCableBus(container);
            }
            committed = placement.install();
            return committed;
        } finally {
            if (!committed) {
                try {
                    original.adoptPartContainer(container);
                } finally {
                    original.restoreProxyAfterReplacement(proxyState);
                    placement.restore();
                }
            }
        }
    }
}
