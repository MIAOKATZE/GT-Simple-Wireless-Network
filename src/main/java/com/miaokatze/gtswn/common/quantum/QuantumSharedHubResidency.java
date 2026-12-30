// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import net.minecraft.world.World;

import appeng.api.networking.IGridNode;
import appeng.api.util.DimensionalCoord;

/** A runtime-only AE location, independent of the bound controller key, generation and player. */
final class QuantumSharedHubResidency {

    private IGridNode carrier;
    private DimensionalCoord location;

    QuantumSharedHubResidency(DimensionalCoord initial) {
        location = initial;
    }

    DimensionalCoord location() {
        return location;
    }

    boolean livesIn(World world) {
        return location != null && location.getWorld() == world;
    }

    boolean hasCarrier() {
        return carrier != null;
    }

    void forgetCarrier() {
        carrier = null;
    }

    boolean uses(IGridNode candidate) {
        return candidate != null && carrier == candidate;
    }

    void moveTo(IGridNode admittedCenter, DimensionalCoord verifiedLocation) {
        if (admittedCenter == null || verifiedLocation == null || verifiedLocation.getWorld() == null) {
            throw new IllegalArgumentException("A shared hub carrier must be a live admitted center");
        }
        carrier = admittedCenter;
        location = verifiedLocation;
    }

    void clear() {
        carrier = null;
        location = null;
    }
}
