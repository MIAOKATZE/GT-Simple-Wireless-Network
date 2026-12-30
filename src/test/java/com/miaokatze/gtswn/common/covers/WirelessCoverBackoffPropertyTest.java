// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.covers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.jqwik.api.constraints.Size;

/**
 * Property-based proofs for Wave 5 wireless cover adaptive backoff, world-clock sync deadlines,
 * instant host-EU-mutation wake, and EU conservation equivalence against a 1-tick polling oracle.
 */
class WirelessCoverBackoffPropertyTest {

    @Property(tries = 200)
    void energyCoverAdaptiveBackoffConservesEuAndMatchesOneTickOracle(
        @ForAll @LongRange(min = 100L, max = 50_000L) long hostCap,
        @ForAll @LongRange(min = 100L, max = 100_000L) long bufferCap,
        @ForAll @IntRange(min = 10, max = 120) int refillInterval,
        @ForAll @IntRange(min = 1, max = 19) int initialTickOffset,
        @ForAll @Size(min = 40, max = 160) List<@IntRange(min = 0, max = 2500) Integer> hostDrains) {

        long netOracle = 10_000_000L;
        long bufOracle = bufferCap;
        long hostOracle = hostCap;
        long ticksSinceRefillOracle = 0;

        long netOpt = 10_000_000L;
        long bufOpt = bufferCap;
        long hostOpt = hostCap;
        int backoff = WirelessCoverBackoff.STEP_1;
        long nextSync = Long.MIN_VALUE;

        long baseTick = 10_000L + initialTickOffset;
        int ticksRunOpt = 0;

        for (int i = 0; i < hostDrains.size(); i++) {
            long worldTick = baseTick + i;
            long drain = Math.min(hostDrains.get(i), hostOracle);

            // External host EU consumption happens before cover tick (DeviceEnergyMutationMixin wakes cover!)
            hostOracle -= drain;
            long drainOpt = Math.min(hostDrains.get(i), hostOpt);
            if (drainOpt > 0) {
                hostOpt -= drainOpt;
                backoff = WirelessCoverBackoff.STEP_1; // Instant wake via DeviceEnergyMutationMixin
            }

            // --- Oracle (1-tick polling) ---
            ticksSinceRefillOracle++;
            if (ticksSinceRefillOracle >= refillInterval) {
                ticksSinceRefillOracle = 0;
                long need = bufferCap - bufOracle;
                long pull = Math.min(need, netOracle);
                bufOracle += pull;
                netOracle -= pull;
            }
            long roomOracle = hostCap - hostOracle;
            if (roomOracle > 0 && bufOracle > 0) {
                long moved = Math.min(roomOracle, bufOracle);
                hostOracle += moved;
                bufOracle -= moved;
            }

            // --- Optimized (adaptive backoff + world-clock deadline) ---
            int rate = WirelessCoverBackoff.effectiveTickRate(true, backoff, worldTick, nextSync);
            assertTrue(rate >= 1 && rate <= 20, "configured cover tick rate must stay in [1, 20]");
            if (worldTick % rate == 0) {
                ticksRunOpt++;
                if (nextSync == Long.MIN_VALUE) {
                    nextSync = WirelessCoverBackoff.initialSyncDeadline(worldTick, 0, refillInterval);
                }
                boolean didWork = false;
                if (worldTick >= nextSync) {
                    nextSync = worldTick + refillInterval;
                    long need = bufferCap - bufOpt;
                    long pull = Math.min(need, netOpt);
                    if (pull > 0) {
                        bufOpt += pull;
                        netOpt -= pull;
                        didWork = true;
                    }
                }
                long roomOpt = hostCap - hostOpt;
                if (roomOpt > 0 && bufOpt > 0) {
                    long moved = Math.min(roomOpt, bufOpt);
                    hostOpt += moved;
                    bufOpt -= moved;
                    didWork = true;
                }
                if (didWork) {
                    backoff = WirelessCoverBackoff.STEP_1;
                } else {
                    backoff = WirelessCoverBackoff.nextStep(backoff);
                }
            }

            // Exact EU conservation on every single tick
            long totalConsumedOracle = hostDrains.subList(0, i + 1)
                .stream()
                .mapToLong(Integer::longValue)
                .sum();
            assertEquals(hostOracle, hostOpt, "host EU must match 1-tick oracle at tick " + i);
            assertEquals(bufOracle, bufOpt, "cover buffer EU must match 1-tick oracle at tick " + i);
            assertEquals(netOracle, netOpt, "wireless network EU must match 1-tick oracle at tick " + i);
            assertTrue(totalConsumedOracle >= 0);
        }

        assertTrue(ticksRunOpt <= hostDrains.size(), "adaptive cover never runs more ticks than 1-tick oracle");
    }

    @Property(tries = 200)
    void dynamoCoverAdaptiveBackoffConservesEuAndMatchesOneTickOracle(
        @ForAll @LongRange(min = 100L, max = 50_000L) long hostCap,
        @ForAll @LongRange(min = 100L, max = 100_000L) long bufferCap,
        @ForAll @IntRange(min = 10, max = 120) int uploadInterval,
        @ForAll @IntRange(min = 1, max = 19) int initialTickOffset,
        @ForAll @Size(min = 40, max = 160) List<@IntRange(min = 0, max = 2500) Integer> hostGens) {

        long netOracle = 0L;
        long bufOracle = 0L;
        long hostOracle = 0L;
        long ticksSinceUploadOracle = 0;

        long netOpt = 0L;
        long bufOpt = 0L;
        long hostOpt = 0L;
        int backoff = WirelessCoverBackoff.STEP_1;
        long nextSync = Long.MIN_VALUE;

        long baseTick = 20_000L + initialTickOffset;

        for (int i = 0; i < hostGens.size(); i++) {
            long worldTick = baseTick + i;
            long genOracle = Math.min(hostGens.get(i), hostCap - hostOracle);
            hostOracle += genOracle;

            long genOpt = Math.min(hostGens.get(i), hostCap - hostOpt);
            if (genOpt > 0) {
                hostOpt += genOpt;
                backoff = WirelessCoverBackoff.STEP_1; // Instant wake via DeviceEnergyMutationMixin
            }

            // --- Oracle ---
            long movedOracle = Math.min(hostOracle, bufferCap - bufOracle);
            hostOracle -= movedOracle;
            bufOracle += movedOracle;
            ticksSinceUploadOracle++;
            if (ticksSinceUploadOracle >= uploadInterval) {
                ticksSinceUploadOracle = 0;
                netOracle += bufOracle;
                bufOracle = 0;
            }

            // --- Optimized ---
            int rate = WirelessCoverBackoff.effectiveTickRate(true, backoff, worldTick, nextSync);
            if (worldTick % rate == 0) {
                if (nextSync == Long.MIN_VALUE) {
                    nextSync = WirelessCoverBackoff.initialSyncDeadline(worldTick, 0, uploadInterval);
                }
                boolean didWork = false;
                long movedOpt = Math.min(hostOpt, bufferCap - bufOpt);
                if (movedOpt > 0) {
                    hostOpt -= movedOpt;
                    bufOpt += movedOpt;
                    didWork = true;
                }
                if (worldTick >= nextSync) {
                    nextSync = worldTick + uploadInterval;
                    if (bufOpt > 0) {
                        netOpt += bufOpt;
                        bufOpt = 0;
                        didWork = true;
                    }
                }
                backoff = didWork ? WirelessCoverBackoff.STEP_1 : WirelessCoverBackoff.nextStep(backoff);
            }

            assertEquals(hostOracle, hostOpt, "dynamo host EU must match 1-tick oracle at tick " + i);
            assertEquals(bufOracle, bufOpt, "dynamo buffer EU must match 1-tick oracle at tick " + i);
            assertEquals(netOracle, netOpt, "wireless network EU must match 1-tick oracle at tick " + i);
        }
    }

    @Property(tries = 200)
    void effectiveTickRateNeverOvershootsSyncDeadlineForAnyModuloPhase(
        @ForAll @LongRange(min = 1L, max = 1_000_000L) long startTick,
        @ForAll @IntRange(min = 1, max = 1000) int remainingUntilDeadline,
        @ForAll @IntRange(min = 1, max = 20) int requestedBackoff) {

        long deadline = startTick + remainingUntilDeadline;
        boolean firedOnOrBeforeDeadline = false;
        long firedAt = -1L;

        for (long t = startTick; t <= deadline; t++) {
            int rate = WirelessCoverBackoff.effectiveTickRate(true, requestedBackoff, t, deadline);
            assertTrue(rate >= 1 && rate <= 20);
            if (t % rate == 0) {
                firedOnOrBeforeDeadline = true;
                firedAt = t;
            }
        }
        assertTrue(
            firedOnOrBeforeDeadline && firedAt == deadline,
            "Cover must fire on exact deadline tick " + deadline + " (last fired=" + firedAt + ")");
    }

    @Property(tries = 200)
    void unconfiguredCoverSleepsAtZeroAndWakesImmediatelyWhenConfigured(
        @ForAll @LongRange(min = 0L, max = 1_000_000L) long worldTick,
        @ForAll @IntRange(min = 1, max = 20) int backoffStep,
        @ForAll @LongRange(min = 0L, max = 1_000_000L) long nextSync) {

        assertEquals(0, WirelessCoverBackoff.effectiveTickRate(false, backoffStep, worldTick, nextSync));
        assertEquals(
            WirelessCoverBackoff.STEP_1,
            WirelessCoverBackoff.effectiveTickRate(true, WirelessCoverBackoff.STEP_1, worldTick, nextSync));
    }
}
