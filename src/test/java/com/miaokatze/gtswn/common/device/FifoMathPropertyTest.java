// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.device;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.jqwik.api.constraints.Size;

/**
 * Wave 6A property-based proofs for {@link FifoMath}:
 * {@code idx <= count} / wraparound invariants against {@code rebuildSum}, scaled-sum residual clearing,
 * and out-of-bounds index safety.
 */
class FifoMathPropertyTest {

    @Property(tries = 200)
    void longFifoPushMatchesRebuildSumAcrossWraparound(
        @ForAll @IntRange(min = 1, max = 32) int capacity,
        @ForAll @Size(min = 1, max = 80) List<@LongRange(min = 0L, max = 1_000_000L) Long> values) {
        long[] fifo = new long[capacity];
        int idx = 0;
        int count = 0;
        long runningSum = 0L;

        for (long val : values) {
            // Invariant: idx <= count when count < capacity
            assertEquals(true, count >= capacity || idx <= count);
            runningSum = FifoMath.push(fifo, idx, count, runningSum, val);
            fifo[idx] = val;
            idx = (idx + 1) % capacity;
            if (count < capacity) count++;

            assertEquals(FifoMath.rebuildSum(fifo, count), runningSum);
            assertEquals((double) runningSum / count, FifoMath.avg(runningSum, count), 1e-12);
        }
    }

    @Property(tries = 200)
    void doubleFifoPushMatchesRebuildSumAcrossWraparound(
        @ForAll @IntRange(min = 1, max = 24) int capacity,
        @ForAll @Size(min = 1, max = 60) List<@DoubleRange(min = 0.0, max = 1e6) Double> values) {
        double[] fifo = new double[capacity];
        int idx = 0;
        int count = 0;
        double sum = 0.0;

        for (double val : values) {
            sum = FifoMath.push(fifo, idx, count, sum, val);
            fifo[idx] = val;
            idx = (idx + 1) % capacity;
            if (count < capacity) count++;

            assertEquals(FifoMath.rebuildSum(fifo, count), sum, 1e-6);
        }
    }

    @Property(tries = 200)
    void scaledFifoClearsFloatingResidualWhenAllSamplesReturnToZero(
        @ForAll @IntRange(min = 1, max = 20) int capacity,
        @ForAll @Size(min = 1, max = 20) List<@DoubleRange(min = 0.1, max = 1e12) Double> nonzeroPrefix) {
        double[] fifo = new double[capacity];
        int[] nonzero = new int[1];
        int idx = 0;
        int count = 0;
        double scaledSum = 0.0;

        for (double val : nonzeroPrefix) {
            scaledSum = FifoMath.pushScaled(fifo, idx, count, scaledSum, val, nonzero, 0);
            fifo[idx] = val;
            idx = (idx + 1) % capacity;
            if (count < capacity) count++;
        }
        // Overwrite entire ring with 0.0
        for (int i = 0; i < capacity; i++) {
            scaledSum = FifoMath.pushScaled(fifo, idx, count, scaledSum, 0.0, nonzero, 0);
            fifo[idx] = 0.0;
            idx = (idx + 1) % capacity;
            if (count < capacity) count++;
        }
        assertEquals(0, nonzero[0]);
        assertEquals(0.0, scaledSum, "Zeroed window must have exact 0.0 scaled sum without residual");
    }

    @Property(tries = 200)
    void outOfBoundsIndexNeverMutatesRunningSum(
        @ForAll @IntRange(min = 1, max = 16) int capacity,
        @ForAll @IntRange(min = -10, max = 30) int badIdx,
        @ForAll @LongRange(min = 0L, max = 10_000L) long initialSum) {
        if (badIdx >= 0 && badIdx < capacity) return;
        long[] fifo = new long[capacity];
        assertEquals(initialSum, FifoMath.push(fifo, badIdx, 0, initialSum, 999L));
        double[] dfifo = new double[capacity];
        assertEquals((double) initialSum, FifoMath.push(dfifo, badIdx, 0, (double) initialSum, 999.0));
    }
}
