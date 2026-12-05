// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraftforge.common.util.ForgeDirection;

/** Shared camera route and expected native behavior for the non-OP client and Linux fixture. */
public final class WirelessStorageClientRoute {

    @com.github.bsideup.jabel.Desugar
    public record Step(String name, String action, int x, int y, int z, ForgeDirection face, String chat, String gui) {}

    public static final int Y = 70, Z = 0;
    public static final int AE = -21, BANK = -15, VIBRANT = -9, HATCH = -3, COVER = 4, ORIGINAL_AE = 11, ORDINARY = 18,
        QUANTUM = 25, DENSE = -28;
    public static final int PARTICLE_Y = 65, PARTICLE_Z = 16, PARTICLE_HATCH = 0, PARTICLE_LV = 2, PARTICLE_HV = -2;
    public static final String RUN = "GTSWN_StorageRun", INDEX = "GTSWN_StorageStep";
    public static final int REVIEW_HATCH_TICKS = 1601, REVIEW_NODE_TICKS = 613;
    public static final int ENERGY_COVER_SLOT = 0, POWER_COVER_SLOT = 5;

    public static int reviewStorageSlot(int type) {
        return type == 0 ? 1 : type == 1 ? 7 : type;
    }

    public static final List<Step> STEPS;

    static {
        List<Step> steps = new ArrayList<>();
        int[] targets = { AE, BANK, VIBRANT, HATCH, DENSE };
        String[] labels = { "ae", "bank", "vibrant", "hatch", "dense" };
        for (int i = 0; i < targets.length; i++) for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) steps.add(
            new Step(
                labels[i] + "-"
                    + side.name()
                        .toLowerCase(java.util.Locale.ROOT),
                "alt",
                targets[i],
                Y,
                Z,
                side,
                i == 3 ? "hatch" : "storage",
                ""));
        for (int i = 0; i < targets.length; i++) steps.add(
            new Step(
                "ordinary-" + labels[i],
                "normal",
                targets[i],
                Y,
                Z,
                ForgeDirection.NORTH,
                "",
                targets[i] == AE || targets[i] == DENSE ? "" : targets[i] == HATCH ? "hatch" : "bank"));
        steps.add(new Step("ae-parent", "normal", ORIGINAL_AE, Y, Z, ForgeDirection.NORTH, "", ""));
        steps.add(new Step("ordinary-machine", "normal", ORDINARY, Y, Z, ForgeDirection.NORTH, "", "machine"));
        steps.add(new Step("energy-cover", "alt", COVER, Y, Z, ForgeDirection.NORTH, "energy_node", ""));
        steps.add(new Step("power-cover", "alt", COVER, Y, Z, ForgeDirection.EAST, "power_node", ""));
        steps.add(new Step("uncovered", "alt", COVER, Y, Z, ForgeDirection.WEST, "", "machine"));
        steps.add(new Step("ordinary-energy-cover", "normal", COVER, Y, Z, ForgeDirection.NORTH, "", "machine"));
        steps.add(new Step("ordinary-power-cover", "normal", COVER, Y, Z, ForgeDirection.EAST, "", "machine"));
        steps.add(new Step("stale-face", "stale", COVER, Y, Z, ForgeDirection.NORTH, "", ""));
        steps.add(new Step("quantum-info", "alt", QUANTUM, Y, Z, ForgeDirection.NORTH, "quantum", ""));
        steps.add(new Step("old-quantum-packet", "legacy", QUANTUM, Y, Z, ForgeDirection.EAST, "quantum", ""));
        steps.add(new Step("combined-wireless-quantum", "alt", AE, Y, Z, ForgeDirection.NORTH, "storage", ""));
        steps.add(new Step("shared-bank-balance", "alt", BANK, Y, Z, ForgeDirection.NORTH, "storage", ""));
        steps.add(new Step("energy-cover-settings", "shift", COVER, Y, Z, ForgeDirection.NORTH, "", "cover"));
        steps.add(new Step("bank-display", "shift", BANK, Y, Z, ForgeDirection.NORTH, "", ""));
        steps.add(new Step("screwdriver", "tool", HATCH, Y, Z, ForgeDirection.NORTH, "", ""));
        steps.add(new Step("place-default-ae", "place", AE, Y - 1, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("place-default-bank", "place", BANK, Y - 1, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("place-default-vibrant", "place", VIBRANT, Y - 1, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("place-default-dense", "place", DENSE, Y - 1, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("world-top-ae", "top", AE, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("world-top-bank", "top", BANK, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("world-top-vibrant", "top", VIBRANT, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("world-top-dense", "top", DENSE, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("login-tooltip-settings", "snapshot", AE, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("legacy-tooltip-settings", "snapshot", AE, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("current-tooltip-settings", "snapshot", AE, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("inventory-items", "items", AE, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("restored-tooltip-settings", "snapshot", AE, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("world-top-bank-output", "port", BANK, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(new Step("world-top-bank-disabled", "port", BANK, Y, Z, ForgeDirection.UP, "", ""));
        steps.add(
            new Step(
                "outgoing-particles",
                "particles",
                PARTICLE_HATCH,
                PARTICLE_Y,
                PARTICLE_Z,
                ForgeDirection.NORTH,
                "",
                ""));
        for (String phase : new String[] { "turned", "occluded", "removed" }) steps.add(
            new Step(phase + "-hatch", phase, PARTICLE_HATCH, PARTICLE_Y, PARTICLE_Z, ForgeDirection.EAST, "", ""));
        STEPS = Collections.unmodifiableList(steps);
    }

    private WirelessStorageClientRoute() {}
}
