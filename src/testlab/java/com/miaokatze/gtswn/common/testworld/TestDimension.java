// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.io.File;

import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;

import com.miaokatze.gtswn.common.util.DebugTestGate;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.miaokatzecore.testlab.base.TestLabDimensionBase;

/** Fixed save identity. A collision is reported immediately and never silently remapped. */
public final class TestDimension {

    private static TestLabDimensionBase base;
    private static int id = Integer.MIN_VALUE;
    private static String problem = "not initialized";

    private TestDimension() {}

    public static void init(File directory) {
        if (!DebugTestGate.isEnabled()) {
            base = null;
            problem = DebugTestGate.DISABLED_MESSAGE;
            return;
        }
        int requested = Config.testDimensionId;
        TestLabDimensionBase candidate = new TestLabDimensionBase(
            requested,
            WorldProviderTest.class,
            false,
            "GTSWN-TEST");
        if (!candidate.register(true)) {
            base = null;
            problem = candidate.problem();
            GTSimpleWirelessNetwork.LOG
                .error("[GTSWN-TEST] {}. Test commands disabled; saves were not remapped.", problem);
            return;
        }
        base = candidate;
        id = requested;
        problem = null;
    }

    public static int dimId() {
        return id;
    }

    public static String problem() {
        return problem;
    }

    public static boolean isTest(World world) {
        TestLabDimensionBase current = base;
        if (current != null && current.dimensionId() == id && problem == null) return current.isLab(world);
        return world != null && world.provider instanceof WorldProviderTest && world.provider.dimensionId == id;
    }

    public static boolean ownsWorld(World world) {
        TestLabDimensionBase current = base;
        return current != null && current.dimensionId() == id && problem == null && current.ownsWorld(world);
    }

    static boolean isRegistered() {
        TestLabDimensionBase current = base;
        return current != null && current.dimensionId() == id && problem == null && current.isRegistered();
    }

    static boolean isLoaded() {
        return isRegistered() && DimensionManager.getWorld(id) != null;
    }

    public static WorldServer ensureWorld() {
        DebugTestGate.requireEnabled();
        if (problem != null) throw new IllegalStateException(problem);
        TestLabDimensionBase current = base;
        if (current == null || current.dimensionId() != id)
            throw new IllegalStateException("GTSWN-TEST world unavailable");
        return current.world();
    }
}
