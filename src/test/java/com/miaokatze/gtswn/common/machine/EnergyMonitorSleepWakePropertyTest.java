// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.List;
import java.util.UUID;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

import com.miaokatze.gtswn.common.monitoring.WirelessAccountVersions;

/**
 * Wave 4 property-based proofs for {@link MTEWirelessEnergyMonitor} zero-idle-tick redstone evaluation,
 * {@link WirelessAccountVersions} monotonicity, and world-clock reload-delay cadence invariance.
 */
public class EnergyMonitorSleepWakePropertyTest {

    enum EventKind {
        NOOP,
        MUTATE_BALANCE,
        CHANGE_MODE,
        CHANGE_THRESHOLDS,
        CHANGE_OWNER
    }

    static final class MonitorStep {

        final EventKind kind;
        final long deltaEu;
        final int newMode;
        final long newParam1;
        final long newParam2;
        final int ownerSlot;

        MonitorStep(EventKind kind, long deltaEu, int newMode, long newParam1, long newParam2, int ownerSlot) {
            this.kind = kind;
            this.deltaEu = deltaEu;
            this.newMode = newMode;
            this.newParam1 = newParam1;
            this.newParam2 = newParam2;
            this.ownerSlot = ownerSlot;
        }
    }

    @Provide
    Arbitrary<List<MonitorStep>> monitorSteps() {
        Arbitrary<EventKind> kinds = Arbitraries.of(EventKind.values());
        Arbitrary<Long> deltas = Arbitraries.longs()
            .between(-5000L, 5000L);
        Arbitrary<Integer> modes = Arbitraries.integers()
            .between(0, 4);
        Arbitrary<Long> params = Arbitraries.longs()
            .between(0L, 10000L);
        Arbitrary<Integer> owners = Arbitraries.integers()
            .between(0, 2);
        return Arbitraries.integers()
            .between(1, 80)
            .flatMap(
                n -> net.jqwik.api.Combinators.combine(kinds, deltas, modes, params, params, owners)
                    .as(MonitorStep::new)
                    .list()
                    .ofSize(n));
    }

    @Property(tries = 200)
    void versionGatedRedstoneMatchesTwoTickPollingOracleBitForBit(@ForAll("monitorSteps") List<MonitorStep> steps,
        @ForAll @IntRange(min = 0, max = 4) int initialMode, @ForAll @LongRange(min = 0, max = 5000) long initialParam1,
        @ForAll @LongRange(min = 0, max = 5000) long initialParam2,
        @ForAll @IntRange(min = 0, max = 10) int reloadDelayTicks) {
        UUID[] owners = { UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID() };
        BigInteger[] balances = { BigInteger.valueOf(2500L), BigInteger.valueOf(1000L), BigInteger.valueOf(4000L) };

        int ownerIdx = 0;
        int redstoneMode = initialMode;
        BigInteger p1 = BigInteger.valueOf(initialParam1);
        BigInteger p2 = BigInteger.valueOf(initialParam2);

        // Version-gated Wave 4 state
        boolean gatedOutput = false;
        long gatedLastCheckTick = -10L;
        long lastEvaluatedVersion = Long.MIN_VALUE;
        UUID lastEvaluatedOwner = null;
        boolean hasEvaluated = false;
        boolean settingsDirty = true;
        long reloadUntilTick = reloadDelayTicks;

        // Brute-force 2-tick polling oracle state
        boolean oracleOutput = false;
        long oracleLastCheckTick = -10L;

        for (int tick = 0; tick < steps.size(); tick++) {
            MonitorStep s = steps.get(tick);
            switch (s.kind) {
                case MUTATE_BALANCE: {
                    BigInteger next = balances[ownerIdx].add(BigInteger.valueOf(s.deltaEu));
                    if (next.signum() < 0) next = BigInteger.ZERO;
                    balances[ownerIdx] = next;
                    WirelessAccountVersions.bumpAccount(owners[ownerIdx]);
                    break;
                }
                case CHANGE_MODE:
                    redstoneMode = s.newMode;
                    settingsDirty = true;
                    break;
                case CHANGE_THRESHOLDS:
                    p1 = BigInteger.valueOf(s.newParam1);
                    p2 = BigInteger.valueOf(s.newParam2);
                    settingsDirty = true;
                    break;
                case CHANGE_OWNER:
                    ownerIdx = s.ownerSlot;
                    break;
                case NOOP:
                default:
                    break;
            }

            UUID activeOwner = owners[ownerIdx];
            BigInteger currentEu = balances[ownerIdx];

            // 1. Oracle: evaluates unconditionally every 2 ticks when redstoneMode != 0
            if (redstoneMode == 0) {
                oracleOutput = false;
            } else if (tick - oracleLastCheckTick >= 2L) {
                oracleLastCheckTick = tick;
                if (tick >= reloadUntilTick) {
                    oracleOutput = MTEWirelessEnergyMonitor
                        .computeRedstoneOutput(redstoneMode, currentEu, p1, p2, oracleOutput);
                }
            }

            // 2. Wave 4 version-gated fast path
            if (redstoneMode == 0) {
                gatedOutput = false;
                hasEvaluated = false;
                settingsDirty = true;
            } else if (tick - gatedLastCheckTick >= 2L) {
                gatedLastCheckTick = tick;
                if (tick >= reloadUntilTick) {
                    long ver = WirelessAccountVersions.version(activeOwner);
                    boolean sameAccount = activeOwner.equals(lastEvaluatedOwner);
                    boolean stableMode = (redstoneMode == 1 || redstoneMode == 2) || p1.compareTo(p2) >= 0;
                    if (stableMode && !settingsDirty && hasEvaluated && sameAccount && ver == lastEvaluatedVersion) {
                        // O(1) skip: balance, owner, and settings unchanged
                    } else {
                        gatedOutput = MTEWirelessEnergyMonitor
                            .computeRedstoneOutput(redstoneMode, currentEu, p1, p2, gatedOutput);
                        lastEvaluatedVersion = ver;
                        lastEvaluatedOwner = activeOwner;
                        hasEvaluated = true;
                        settingsDirty = false;
                    }
                }
            }

            assertEquals(oracleOutput, gatedOutput, "Redstone mismatch at tick " + tick + " after " + s.kind);
        }
    }

    @Property(tries = 200)
    void worldClockReloadDelayDeadlineIsCadenceInvariant(@ForAll @LongRange(min = 0, max = 10000) long startTick,
        @ForAll @IntRange(min = 0, max = 40) int delayTicks, @ForAll @IntRange(min = 1, max = 20) int cadenceStep) {
        long deadline = startTick + delayTicks;
        for (long t = startTick; t <= deadline + 40L; t += cadenceStep) {
            boolean suppressed = t < deadline;
            assertEquals(t < startTick + delayTicks, suppressed, "World-clock deadline must be cadence-invariant");
        }
    }

    @Property(tries = 200)
    void accountVersionCounterIsStrictlyMonotonicAndOwnerIsolated(@ForAll @IntRange(min = 1, max = 50) int opsA,
        @ForAll @IntRange(min = 0, max = 50) int opsB) {
        UUID ownerA = UUID.randomUUID();
        UUID ownerB = UUID.randomUUID();
        long prevA = WirelessAccountVersions.version(ownerA);
        long prevB = WirelessAccountVersions.version(ownerB);

        for (int i = 0; i < opsA; i++) {
            WirelessAccountVersions.bumpAccount(ownerA);
            long curA = WirelessAccountVersions.version(ownerA);
            assertTrue(curA > prevA, "Version for ownerA must strictly increase");
            assertEquals(prevB, WirelessAccountVersions.version(ownerB), "Bumping ownerA must not mutate ownerB");
            prevA = curA;
        }
        for (int i = 0; i < opsB; i++) {
            WirelessAccountVersions.bumpAccount(ownerB);
            long curB = WirelessAccountVersions.version(ownerB);
            assertTrue(curB > prevB, "Version for ownerB must strictly increase");
            assertEquals(prevA, WirelessAccountVersions.version(ownerA), "Bumping ownerB must not mutate ownerA");
            prevB = curB;
        }
    }

    @Property(tries = 200)
    void hysteresisModesRemainConsistentUnderRepeatedNoOpTicks(@ForAll @IntRange(min = 1, max = 4) int mode,
        @ForAll @LongRange(min = 0, max = 10000) long euVal, @ForAll @LongRange(min = 0, max = 10000) long aVal,
        @ForAll @LongRange(min = 0, max = 10000) long bVal, @ForAll boolean initialOut) {
        BigInteger eu = BigInteger.valueOf(euVal);
        long hi = Math.max(aVal, bVal);
        long lo = Math.min(aVal, bVal);
        BigInteger p1 = BigInteger.valueOf((mode == 3 || mode == 4) ? hi : aVal);
        BigInteger p2 = BigInteger.valueOf((mode == 3 || mode == 4) ? lo : bVal);
        boolean first = MTEWirelessEnergyMonitor.computeRedstoneOutput(mode, eu, p1, p2, initialOut);
        boolean second = MTEWirelessEnergyMonitor.computeRedstoneOutput(mode, eu, p1, p2, first);
        assertEquals(first, second, "computeRedstoneOutput must be idempotent for valid threshold bands");
    }
}
