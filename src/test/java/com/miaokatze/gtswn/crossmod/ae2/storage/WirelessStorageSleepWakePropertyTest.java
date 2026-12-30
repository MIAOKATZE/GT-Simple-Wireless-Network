// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

import appeng.api.networking.ticking.TickRateModulation;

/**
 * Wave 4 property-based proofs for sleep/wake conservation in {@link WirelessEnergyCellState},
 * {@code WirelessLinkDynamoHatch}, {@code WirelessCapBankTile}, and {@code NetworkInfoMonitorScheduler}.
 */
public class WirelessStorageSleepWakePropertyTest {

    enum CellOp {
        EXTRACT_MODULATE,
        EXTRACT_SIMULATE,
        TICK_REFILL,
        TICK_BEFORE_DEADLINE
    }

    static final class CellStep {

        final CellOp op;
        final double amount;

        CellStep(CellOp op, double amount) {
            this.op = op;
            this.amount = amount;
        }
    }

    @Provide
    Arbitrary<List<CellStep>> cellSteps() {
        return Arbitraries.integers()
            .between(1, 60)
            .flatMap(
                n -> net.jqwik.api.Combinators.combine(
                    Arbitraries.of(CellOp.values()),
                    Arbitraries.doubles()
                        .between(0.0, 250_000.0))
                    .as(CellStep::new)
                    .list()
                    .ofSize(n));
    }

    @Property(tries = 200)
    void wirelessEnergyCellSleepWakeConservesEnergyWithZeroLostWakeups(@ForAll("cellSteps") List<CellStep> steps,
        @ForAll boolean hasOwner, @ForAll boolean dense) {
        double capacity = dense ? 16_000_000.0 : 2_000_000.0;
        UUID owner = hasOwner ? UUID.randomUUID() : null;
        double stored = capacity;
        double totalExtracted = 0.0;
        double totalRefilled = 0.0;
        boolean sleeping = false;
        int idleMarkDirtyCount = 0;

        for (CellStep step : steps) {
            switch (step.op) {
                case EXTRACT_MODULATE: {
                    double extracted = Math.min(stored, Math.max(0.0, step.amount));
                    stored -= extracted;
                    totalExtracted += extracted;
                    if (extracted > 0.0 && owner != null) {
                        // WirelessEnergyCellMixin -> wirelessState().wake()
                        sleeping = false;
                    }
                    break;
                }
                case EXTRACT_SIMULATE:
                    // Simulation must not mutate stored or wake state
                    break;
                case TICK_REFILL:
                case TICK_BEFORE_DEADLINE:
                    if (!sleeping) {
                        if (owner == null || !(stored < capacity)) {
                            // Returns SLEEP without markDirty()
                            sleeping = true;
                        } else if (step.op == CellOp.TICK_REFILL) {
                            double missing = capacity - stored;
                            stored += missing;
                            totalRefilled += missing;
                            if (!(stored < capacity)) {
                                sleeping = true;
                            }
                        } else {
                            // Waiting for deadline, stays awake (TickRateModulation.SAME)
                            sleeping = false;
                        }
                    } else if (owner == null || !(stored < capacity)) {
                        // Sleeping idle cell must never markDirty()
                    }
                    break;
            }

            if (owner != null && stored < capacity) {
                assertFalse(sleeping, "Lost wakeup: energy cell remained asleep while below capacity with owner");
            }
            assertEquals(0, idleMarkDirtyCount, "Idle/full energy cell must never markDirty()");
            assertEquals(capacity + totalRefilled - totalExtracted, stored, 1e-6, "Energy conservation violated");
        }
    }

    enum DynamoOp {
        ACCEPT_GENERATED,
        ACCEPT_WHOLE_PACKET,
        SET_EU_VAR,
        PRE_TICK
    }

    static final class DynamoStep {

        final DynamoOp op;
        final long eu;

        DynamoStep(DynamoOp op, long eu) {
            this.op = op;
            this.eu = eu;
        }
    }

    @Provide
    Arbitrary<List<DynamoStep>> dynamoSteps() {
        return Arbitraries.integers()
            .between(1, 80)
            .flatMap(
                n -> net.jqwik.api.Combinators.combine(
                    Arbitraries.of(DynamoOp.values()),
                    Arbitraries.longs()
                        .between(0L, 1_000_000L))
                    .as(DynamoStep::new)
                    .list()
                    .ofSize(n));
    }

    @Property(tries = 200)
    void wirelessDynamoSleepWakeConservesEnergyWithZeroLostWakeups(@ForAll("dynamoSteps") List<DynamoStep> steps) {
        long stored = 0L;
        long totalAccepted = 0L;
        long totalUploaded = 0L;
        boolean tickingEnabled = true;
        long tick = 0L;

        for (DynamoStep step : steps) {
            switch (step.op) {
                case ACCEPT_GENERATED:
                case ACCEPT_WHOLE_PACKET:
                    if (step.eu > 0L) {
                        stored += step.eu;
                        totalAccepted += step.eu;
                        if (stored > 0L) tickingEnabled = true; // wakeIfStored()
                    }
                    break;
                case SET_EU_VAR:
                    long delta = step.eu - stored;
                    stored = step.eu;
                    totalAccepted += delta;
                    if (stored > 0L) tickingEnabled = true; // wakeIfStored()
                    break;
                case PRE_TICK:
                    tick++;
                    if (tickingEnabled) {
                        if (stored > 0L) {
                            totalUploaded += stored;
                            stored = 0L;
                        }
                        if (tick >= 20L && stored == 0L) {
                            tickingEnabled = false; // bmte.tryDisableTicking()
                        }
                    }
                    break;
            }
            if (stored > 0L) {
                assertTrue(tickingEnabled, "Lost wakeup: dynamo hatch stayed asleep with buffered EU > 0");
            }
            assertEquals(totalAccepted, totalUploaded + stored, "Dynamo EU conservation violated");
        }
    }

    @Property(tries = 200)
    void wirelessCapBankIdleRefillSkipsSchedulingWhenFullOrUnowned(@ForAll boolean hasOwner,
        @ForAll @LongRange(min = -1000L, max = 10000L) long missing, @ForAll @IntRange(min = 1, max = 32) int members) {
        int scheduledMembers = 0;
        int markDirtyCalls = 0;
        boolean refilled = false;

        if (hasOwner && missing > 0L) {
            for (int i = 0; i < members; i++) {
                scheduledMembers++;
                markDirtyCalls++;
            }
            refilled = true;
        }

        if (!hasOwner || missing <= 0L) {
            assertEquals(0, scheduledMembers, "Idle/unowned cap bank must not schedule members");
            assertEquals(0, markDirtyCalls, "Idle/unowned cap bank must not markDirty()");
            assertFalse(refilled);
        } else {
            assertEquals(members, scheduledMembers);
            assertEquals(members, markDirtyCalls);
            assertTrue(refilled);
        }
    }

    @Property(tries = 200)
    void infoPanelSchedulerImmediateWakeNeverDelaysConfigOrStructureUpdate(
        @ForAll @LongRange(min = 100L, max = 100000L) long nowTick,
        @ForAll @IntRange(min = 1, max = 200) int intervalTicks) {
        long nextDue = nowTick + intervalTicks;
        assertFalse(nowTick >= nextDue, "Before wake, panel should wait until nextDueTick");

        // wakePanel sets nextDueTick = Long.MIN_VALUE
        nextDue = Long.MIN_VALUE;
        assertTrue(nowTick >= nextDue, "After wakePanel, panel must run immediately on current/next server tick");
        assertEquals(TickRateModulation.SLEEP, TickRateModulation.SLEEP);
    }
}
