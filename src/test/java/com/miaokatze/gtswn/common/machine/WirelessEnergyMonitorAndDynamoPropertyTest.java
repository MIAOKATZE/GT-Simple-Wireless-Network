// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.machine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.List;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.jqwik.api.constraints.Size;
import net.minecraft.nbt.NBTTagCompound;

/**
 * Wave 6A property-based proofs for {@link MTEWirelessEnergyMonitor} (normalized hysteresis,
 * {@code thresholdStep}, corrupt-NBT clamping) and {@link WirelessDynamoBuffer} EU conservation.
 */
class WirelessEnergyMonitorAndDynamoPropertyTest {

    @Provide
    Arbitrary<BigInteger> bigEuValues() {
        return Arbitraries.longs()
            .between(-1_000_000_000_000L, 1_000_000_000_000L)
            .map(BigInteger::valueOf);
    }

    @Provide
    Arbitrary<Long> extremeLongs() {
        return Arbitraries.oneOf(
            Arbitraries.of(0L, 1L, -1L, 9L, 10L, -10L, Long.MAX_VALUE, Long.MIN_VALUE, Long.MIN_VALUE + 1L),
            Arbitraries.longs());
    }

    @Property(tries = 200)
    void hysteresisModes3And4AreOrderIndependentAndStableInsideBand(
        @ForAll("bigEuValues") BigInteger eu,
        @ForAll("bigEuValues") BigInteger p1,
        @ForAll("bigEuValues") BigInteger p2,
        @ForAll boolean prevOutput,
        @ForAll @IntRange(min = 3, max = 4) int mode) {
        boolean out = MTEWirelessEnergyMonitor.computeRedstoneOutput(mode, eu, p1, p2, prevOutput);
        boolean swapped = MTEWirelessEnergyMonitor.computeRedstoneOutput(mode, eu, p2, p1, prevOutput);
        assertEquals(out, swapped, "Hysteresis modes 3/4 must normalize (param1, param2) regardless of order");

        BigInteger lo = p1.min(p2);
        BigInteger hi = p1.max(p2);
        if (eu.compareTo(lo) >= 0 && eu.compareTo(hi) <= 0) {
            if ((mode == 3 && (prevOutput || eu.compareTo(hi) < 0))
                || (mode == 4 && (prevOutput || eu.compareTo(lo) > 0))) {
                assertEquals(prevOutput, out, "Inside hysteresis deadband must preserve previous output");
            }
        }
    }

    @Property(tries = 200)
    void thresholdStepAlwaysReturnsExactPowerOfTenWithoutOverflow(@ForAll("extremeLongs") long current) {
        long step = MTEWirelessEnergyMonitor.thresholdStep(current);
        assertTrue(step >= 1L, "thresholdStep must be positive: " + step);
        long tmp = step;
        while (tmp > 1L) {
            assertEquals(0L, tmp % 10L, "thresholdStep must be an exact power of 10: " + step);
            tmp /= 10L;
        }
        long abs = current == Long.MIN_VALUE ? Long.MAX_VALUE : Math.abs(current);
        if (abs == 0L) {
            assertEquals(1L, step);
        } else {
            assertTrue(step <= abs, "step must not exceed |current|");
            assertTrue(step > abs / 10L, "step must be the leading decimal decade of |current|");
        }
    }

    @Property(tries = 200)
    void corruptNbtLoadNeverThrowsAndClampsModesAndRates(
        @ForAll @IntRange(min = -10, max = 10) int rawRedstoneMode,
        @ForAll @IntRange(min = -5, max = 5) int rawAnchorMode,
        @ForAll boolean nonFiniteRates,
        @ForAll boolean corruptParams) throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field theUnsafe = unsafeClass.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        Object unsafe = theUnsafe.get(null);
        MTEWirelessEnergyMonitor monitor = (MTEWirelessEnergyMonitor) unsafeClass
            .getMethod("allocateInstance", Class.class)
            .invoke(unsafe, MTEWirelessEnergyMonitor.class);

        // Initialize minimal fields normally set by constructor
        Field dataSetField = MTEWirelessEnergyMonitor.class.getDeclaredField("dataSet");
        dataSetField.setAccessible(true);
        dataSetField.set(monitor, new com.miaokatze.gtswn.common.util.EUDataSet());
        Field nativeHistoryField = MTEWirelessEnergyMonitor.class.getDeclaredField("nativeHistory");
        nativeHistoryField.setAccessible(true);
        nativeHistoryField.set(
            monitor,
            new com.miaokatze.gtswn.common.monitoring.NativeEUHistory());
        Field p1Field = MTEWirelessEnergyMonitor.class.getDeclaredField("param1Value");
        p1Field.setAccessible(true);
        p1Field.set(monitor, BigInteger.ZERO);
        Field p2Field = MTEWirelessEnergyMonitor.class.getDeclaredField("param2Value");
        p2Field.setAccessible(true);
        p2Field.set(monitor, BigInteger.ZERO);

        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setInteger("redstoneMode", rawRedstoneMode);
        nbt.setInteger("anchorMode", rawAnchorMode);
        if (nonFiniteRates) {
            nbt.setDouble("euPerTick", Double.NaN);
            nbt.setDouble("realtimeEuPerTick", Double.POSITIVE_INFINITY);
        } else {
            nbt.setDouble("euPerTick", 123.45D);
            nbt.setDouble("realtimeEuPerTick", -67.89D);
        }
        if (corruptParams) {
            nbt.setString("param1Value", "not_a_number_@@");
            nbt.setString("param2Value", "");
        } else {
            nbt.setString("param1Value", "1000000");
            nbt.setString("param2Value", "500000");
        }

        monitor.loadNBTData(nbt);

        Field rmField = MTEWirelessEnergyMonitor.class.getDeclaredField("redstoneMode");
        rmField.setAccessible(true);
        int clampedRm = rmField.getInt(monitor);
        assertTrue(clampedRm >= 0 && clampedRm <= 4, "redstoneMode must clamp to [0, 4]");

        Field amField = MTEWirelessEnergyMonitor.class.getDeclaredField("anchorMode");
        amField.setAccessible(true);
        int clampedAm = amField.getInt(monitor);
        assertTrue(clampedAm >= 0 && clampedAm <= 2, "anchorMode must clamp to [0, 2]");

        Field eutField = MTEWirelessEnergyMonitor.class.getDeclaredField("euPerTick");
        eutField.setAccessible(true);
        assertTrue(Double.isFinite(eutField.getDouble(monitor)), "euPerTick must be finite after load");
        Field rtField = MTEWirelessEnergyMonitor.class.getDeclaredField("realtimeEuPerTick");
        rtField.setAccessible(true);
        assertTrue(Double.isFinite(rtField.getDouble(monitor)), "realtimeEuPerTick must be finite after load");
        if (corruptParams) {
            assertEquals(BigInteger.ZERO, p1Field.get(monitor));
            assertEquals(BigInteger.ZERO, p2Field.get(monitor));
        }
    }

    @Property(tries = 200)
    void wirelessDynamoBufferConservesEuAcrossArbitraryOperations(
        @ForAll @Size(min = 1, max = 40) List<@LongRange(min = 0L, max = Long.MAX_VALUE / 4) Long> offers,
        @ForAll @Size(min = 1, max = 40) List<Boolean> creditAllowed) {
        final long[] stored = { 0L };
        final BigInteger[] credited = { BigInteger.ZERO };
        final int[] creditIdx = { 0 };
        WirelessDynamoBuffer buffer = new WirelessDynamoBuffer() {
            @Override
            long stored() {
                return stored[0];
            }

            @Override
            void store(long value) {
                stored[0] = value;
            }

            @Override
            boolean credit(long gross) {
                boolean ok = creditAllowed.get(creditIdx[0]++ % creditAllowed.size());
                if (ok) credited[0] = credited[0].add(BigInteger.valueOf(gross));
                return ok;
            }
        };

        BigInteger accepted = BigInteger.ZERO;
        long tick = 0L;
        for (long offer : offers) {
            long taken = buffer.receive(offer, false, tick);
            assertTrue(taken >= 0L && taken <= offer);
            accepted = accepted.add(BigInteger.valueOf(taken));
            if ((tick & 3L) == 0L) buffer.periodic(++tick);
            else tick++;
        }
        assertTrue(stored[0] >= 0L);
        assertEquals(accepted, credited[0].add(BigInteger.valueOf(stored[0])), "EU must be strictly conserved");
    }

    @Property(tries = 200)
    void wirelessDynamoBufferFullUploadBlockedResetsOnlyOnZeroStore(
        @ForAll @LongRange(min = 1L, max = 1_000_000L) long extraOffer) {
        final long[] stored = { Long.MAX_VALUE };
        final int[] uploadAttempts = { 0 };
        WirelessDynamoBuffer buffer = new WirelessDynamoBuffer() {
            @Override
            long stored() {
                return stored[0];
            }

            @Override
            void store(long value) {
                stored[0] = value;
            }

            @Override
            boolean credit(long gross) {
                uploadAttempts[0]++;
                return false;
            }
        };

        assertEquals(0L, buffer.receive(extraOffer, false, 1L));
        assertEquals(1, uploadAttempts[0], "Failed full upload must block immediate retry");
        assertEquals(0L, buffer.receive(extraOffer, false, 2L));
        assertEquals(1, uploadAttempts[0], "Blocked full upload must not retry on receive()");
        buffer.setAbsolute(0L, 3L);
        assertEquals(extraOffer, buffer.receive(extraOffer, false, 4L));
        assertFalse(stored[0] < 0L);
    }
}
