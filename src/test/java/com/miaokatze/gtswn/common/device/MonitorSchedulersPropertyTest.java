// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.device;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

import com.miaokatze.gtswn.common.charging.MonitorChargingHandler;

/**
 * Property-based proofs for Wave 5 {@link DeviceFlowMonitor} minExpiryTick O(1) idle skipping
 * and {@link MonitorChargingHandler} 20-tick idle sleep equivalence.
 */
class MonitorSchedulersPropertyTest {

    @Property(tries = 200)
    void deviceFlowMonitorMinExpiryMatchesFullMapSweepOracle(
        @ForAll @IntRange(min = 2, max = 10) int machineCount,
        @ForAll @Size(min = 25, max = 120) List<@IntRange(min = 0, max = 120) Integer> ttlEvents) {

        DeviceFlowMonitor.clear();
        Object server = new Object();
        Object[] machines = new Object[machineCount];
        for (int i = 0; i < machineCount; i++) machines[i] = new Object();

        Map<Object, Long> oracleExpiry = new IdentityHashMap<>();
        long tick = 0L;
        DeviceFlowMonitor.tick(server, tick);

        for (int i = 0; i < ttlEvents.size(); i++) {
            tick++;
            DeviceFlowMonitor.tick(server, tick);
            if (tick % 20 == 0) {
                final long currentTick = tick;
                oracleExpiry.values()
                    .removeIf(exp -> exp < currentTick);
            }

            int raw = ttlEvents.get(i);
            if (raw > 0) {
                Object machine = machines[raw % machineCount];
                long ttl = (raw % 60) + 1;
                DeviceFlowMonitor.watch(machine, ttl);
                Long prev = oracleExpiry.get(machine);
                if (prev == null || prev < tick) {
                    oracleExpiry.put(machine, tick + ttl);
                } else {
                    oracleExpiry.put(machine, Math.max(prev, tick + ttl));
                }
            }

            assertEquals(
                oracleExpiry.size(),
                DeviceFlowMonitor.trackedCountForTest(),
                "Tracked count must match full-scan oracle at tick " + tick);
            assertEquals(
                !oracleExpiry.isEmpty(),
                DeviceFlowMonitor.hasTracked(),
                "hasTracked flag must match oracle at tick " + tick);
        }
        DeviceFlowMonitor.clear();
    }

    @Property(tries = 200)
    void monitorChargingIdleSleepNeverMissesSpecialIntervalOrQuietTransition(
        @ForAll @IntRange(min = 0, max = 5000) int startTick,
        @ForAll @IntRange(min = 20, max = 420) int duration) {

        int sleepUntil = Integer.MIN_VALUE;
        for (int t = startTick; t < startTick + duration; t++) {
            boolean scanned = MonitorChargingHandler.shouldScan(true, t, sleepUntil);
            if (t % 20 == 0) {
                assertTrue(scanned, "Must ALWAYS scan on 20-tick boundary (remind/refill/toolbox): t=" + t);
            }
            if (t % 200 == 0) {
                assertTrue(scanned, "Must ALWAYS scan on 200-tick refill boundary: t=" + t);
            }
            if (scanned) {
                sleepUntil = MonitorChargingHandler.nextSleepUntilTick(t, false, false, false);
                assertTrue(sleepUntil > t && sleepUntil <= t + 20, "Idle sleep must be bounded to (0, 20] ticks");
            }
        }
    }

    @Property(tries = 200)
    void monitorChargingStaysAwakeWheneverChargingRefillingOrQuietTransitioning(
        @ForAll @IntRange(min = 0, max = 100_000) int tick,
        @ForAll boolean anyCharged,
        @ForAll boolean anyRefilled,
        @ForAll boolean anyQuietTransition) {

        int sleepUntil = MonitorChargingHandler.nextSleepUntilTick(tick, anyCharged, anyRefilled, anyQuietTransition);
        if (anyCharged || anyRefilled || anyQuietTransition) {
            assertEquals(tick + 1, sleepUntil, "Active/transitioning monitor must wake on immediate next tick");
            assertTrue(MonitorChargingHandler.shouldScan(true, tick + 1, sleepUntil));
        } else {
            assertEquals(0, Math.floorMod(sleepUntil, 20), "Idle sleep must align to next 20-tick boundary");
            assertTrue(sleepUntil > tick && sleepUntil <= tick + 20);
        }
    }

    @Property(tries = 200)
    void monitorChargingWithoutBatteryMatchesTwentyTickPolling(
        @ForAll @IntRange(min = 0, max = 100_000) int tick,
        @ForAll @IntRange(min = 0, max = 100_000) int sleepUntil) {

        assertEquals(
            tick % 20 == 0,
            MonitorChargingHandler.shouldScan(false, tick, sleepUntil),
            "Without installed battery, scan schedule must match exact 20-tick polling");
    }
}
