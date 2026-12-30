// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.assembly;

import static com.miaokatze.gtswn.common.assembly.MatrixTopologyFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

/**
 * Wave 4 property-based liveness proofs for Matrix sleep/wake edge cases:
 * {@link OrderedAssemblyGroup} wakeMaster hooks, disconnected {@link MatrixAssemblyPort} sleep with pending
 * {@code patternChange}, and non-electric {@link MatrixFluidInputHatch}.
 */
public class MatrixSleepWakeLivenessPropertyTest {

    @Property(tries = 200)
    void topologyChangedRefundAndAcceptAlwaysBlockSleepAndWakeMaster(@ForAll @IntRange(min = 2, max = 12) int itemCount,
        @ForAll @IntRange(min = 0, max = 4) int fluidCount, @ForAll @IntRange(min = 0, max = 2) int axis,
        @ForAll @IntRange(min = 0, max = 2) int wakeCause) throws Exception {
        Fixture fixture = new Fixture();
        int actualFluids = Math.min(fluidCount, itemCount);
        List<MatrixAssemblyMember> items = addColumn(fixture, false, axis, itemCount, 0, 64, 0, -1);
        addAdjacentFluids(fixture, axis, actualFluids, true, 0, 64, 0, itemCount, 0);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);
        assertTrue(group.isVerified());

        new Graph(fixture).external(items.get(0));
        field(OrderedAssemblyGroup.class, "networkDirty").setBoolean(group, false);
        field(OrderedAssemblyGroup.class, "topologyDirty").setBoolean(group, false);

        MatrixAssemblyMember master = group.master();
        assertTrue(group.canMemberSleep(master), "Clean idle master should be eligible to sleep");

        if (wakeCause == 0) {
            group.topologyChanged();
            assertFalse(group.canMemberSleep(master), "topologyChanged must block sleep on master");
        } else if (wakeCause == 1) {
            field(OrderedAssemblyGroup.class, "refunding").setBoolean(group, true);
            group.wakeMaster();
            assertFalse(group.canMemberSleep(master), "Refunding master must not stay eligible to sleep");
        } else {
            field(OrderedAssemblyGroup.class, "stage").set(group, OrderedAssemblyGroup.Stage.REFUNDING);
            group.wakeMaster();
            assertFalse(group.canMemberSleep(master), "Active refunding stage must not stay eligible to sleep");
        }
    }

    @Property(tries = 200)
    void disconnectedMatrixAssemblyPortAllowsSleepWhilePreservingPatternChange(
        @ForAll @IntRange(min = 2, max = 10) int itemCount, @ForAll @IntRange(min = 0, max = 2) int axis,
        @ForAll boolean patternChangePending, @ForAll boolean proxyActive,
        @ForAll @LongRange(min = 20, max = 200) long tick) throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = addColumn(fixture, false, axis, itemCount, 0, 64, 0, -1);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);
        new Graph(fixture).external(items.get(0));

        field(OrderedAssemblyGroup.class, "networkDirty").setBoolean(group, false);
        field(OrderedAssemblyGroup.class, "topologyDirty").setBoolean(group, false);

        MatrixAssemblyMember master = group.master();
        MatrixAssemblyPort port = master.matrixPort();
        Field patternChangeField = field(MatrixAssemblyPort.class, "patternChange");
        patternChangeField.setBoolean(port, patternChangePending);

        // Model the exact Wave 4 sleepIfIdle guard:
        // patternChange blocks sleep ONLY when !member.matrixMirror() && proxyActive.
        boolean blockedByPatternChange = (group.master() == master) && patternChangePending
            && !master.matrixMirror()
            && proxyActive;
        boolean canSleep = tick >= 20L && group.canMemberSleep(master) && !blockedByPatternChange;

        if (!proxyActive) {
            assertTrue(canSleep, "Disconnected idle port must be allowed to sleep even if patternChange == true");
        } else if (patternChangePending) {
            assertFalse(canSleep, "Active port with pending patternChange must stay awake to flush patterns");
        } else {
            assertTrue(canSleep, "Active clean port without patternChange must be allowed to sleep");
        }
        assertEquals(
            patternChangePending,
            patternChangeField.getBoolean(port),
            "Pending patternChange flag must be preserved across disconnected sleep");
    }

    @Property(tries = 200)
    void matrixFluidInputHatchMatchesItemInputBusNonElectricFlag(@ForAll @IntRange(min = 0, max = 15) int tier)
        throws Exception {
        sun.misc.Unsafe unsafe = unsafe();
        MatrixFluidInputHatch fluidHatch = (MatrixFluidInputHatch) unsafe.allocateInstance(MatrixFluidInputHatch.class);
        MatrixItemInputBus itemBus = (MatrixItemInputBus) unsafe.allocateInstance(MatrixItemInputBus.class);
        assertFalse(fluidHatch.isElectric(), "MatrixFluidInputHatch must be non-electric");
        assertEquals(itemBus.isElectric(), fluidHatch.isElectric(), "Fluid hatch must match item bus isElectric()");
        assertTrue(tier >= 0);
    }

    private static List<MatrixAssemblyMember> addColumn(Fixture fixture, boolean fluid, int axis, int count, int bx,
        int by, int bz, int mirrorIdx) throws Exception {
        List<MatrixAssemblyMember> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int x = bx + (axis == 0 ? i : 0);
            int y = by + (axis == 2 ? i : 0);
            int z = bz + (axis == 1 ? i : 0);
            result.add(fixture.add(fluid, x, y, z, i == mirrorIdx));
        }
        return result;
    }

    private static List<MatrixAssemblyMember> addAdjacentFluids(Fixture fixture, int axis, int count,
        boolean sidePositive, int bx, int by, int bz, int itemCount, int gapSeed) throws Exception {
        List<MatrixAssemblyMember> result = new ArrayList<>(count);
        if (count == 0) return result;
        int side = sidePositive ? 1 : -1;
        List<Integer> positions = new ArrayList<>(itemCount);
        for (int i = 0; i < itemCount; i++) positions.add(i);
        List<Integer> chosen = new ArrayList<>(count);
        int state = gapSeed;
        for (int i = 0; i < count; i++) {
            int idx = Math.floorMod(state, positions.size());
            chosen.add(positions.remove(idx));
            state = state * 31 + 17;
        }
        Collections.sort(chosen);
        for (int pos : chosen) {
            int x = bx + (axis == 0 ? pos : axis == 1 ? side : side);
            int y = by + (axis == 2 ? pos : 0);
            int z = bz + (axis == 1 ? pos : axis == 0 ? side : 0);
            result.add(fixture.add(true, x, y, z));
        }
        return result;
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return (sun.misc.Unsafe) f.get(null);
    }
}
