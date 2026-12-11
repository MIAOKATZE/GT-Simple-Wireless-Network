// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.nbt.NBTTagCompound;

/** Property-based invariants for {@link WindowChain} counter clamping and overflow-safe aggregation. */
public class WindowChainPropertyTest {

    private static final String[] COUNTER_KEYS = { "counter5m", "counter1h", "counter8h", "counter24h", "counter7d",
        "counter1M", "counter3M" };
    private static final int[] THRESHOLDS = { 12, 8, 3, 7, 4, 3, 4 };

    private static final class TestChain extends WindowChain<Double> {

        TestChain(boolean eager) {
            super(eager);
        }

        void record(double value) {
            addToWindow(WINDOW_5_MIN, value);
            flow(value);
        }

        @Override
        protected Double createDerived(Double source, double aggregate) {
            return aggregate;
        }

        @Override
        protected double aggregateOf(Double sample) {
            return sample == null ? 0.0D : sample;
        }

        @Override
        protected NBTTagCompound sampleToNBT(Double sample) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setDouble("v", sample == null ? 0.0D : sample);
            return tag;
        }

        @Override
        protected Double sampleFromNBT(NBTTagCompound tag) {
            return tag.getDouble("v");
        }
    }

    @Provide
    Arbitrary<List<Integer>> corruptedCounters() {
        Arbitrary<Integer> raw = Arbitraries.oneOf(
            Arbitraries.of(Integer.MIN_VALUE, -100, -1, 0, 1, 11, 12, 100, Integer.MAX_VALUE),
            Arbitraries.integers());
        return raw.list().ofSize(COUNTER_KEYS.length);
    }

    @Provide
    Arbitrary<List<Double>> extremeFiniteTwelve() {
        Arbitrary<Double> val = Arbitraries.oneOf(
            Arbitraries.of(
                -Double.MAX_VALUE,
                -1e308,
                -1e307,
                -1.0,
                0.0,
                1.0,
                1e307,
                1e308,
                Double.MAX_VALUE),
            Arbitraries.doubles().between(-1e308, 1e308));
        return val.list().ofSize(12);
    }

    @Property(tries = 200)
    void readWindowsFromNBTClampsCorruptedCountersToValidThresholds(
        @ForAll("corruptedCounters") List<Integer> rawCounters) {
        NBTTagCompound nbt = new NBTTagCompound();
        for (int w = 0; w < COUNTER_KEYS.length; w++) {
            nbt.setInteger(COUNTER_KEYS[w], rawCounters.get(w));
        }

        TestChain chain = new TestChain(true);
        chain.readWindowsFromNBT(nbt);

        NBTTagCompound saved = new NBTTagCompound();
        chain.writeWindowsToNBT(saved);
        for (int w = 0; w < COUNTER_KEYS.length; w++) {
            int clamped = saved.getInteger(COUNTER_KEYS[w]);
            assertTrue(
                clamped >= 0 && clamped < THRESHOLDS[w],
                "counter " + COUNTER_KEYS[w] + " must be clamped to [0, " + (THRESHOLDS[w] - 1) + "]");
        }
    }

    @Property(tries = 200)
    void averageAggregateNeverOverflowsToInfinityOnLargeFiniteSamples(
        @ForAll("extremeFiniteTwelve") List<Double> samples) {
        TestChain chain = new TestChain(true);
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (double s : samples) {
            min = Math.min(min, s);
            max = Math.max(max, s);
            chain.record(s);
        }

        List<Double> hourSamples = chain.query(WindowChain.WINDOW_1_HOUR);
        assertEquals(1, hourSamples.size(), "12 five-minute samples must trigger exactly 1 one-hour aggregate");
        double avg = hourSamples.get(0);
        assertTrue(Double.isFinite(avg), "derived aggregate must never overflow to Infinity/NaN");
        assertTrue(avg >= min && avg <= max, "derived aggregate must remain within [min, max]");
    }

    @Property(tries = 200)
    void windowChainFifoCapacityAndNbtRoundTripPreserveBounds(
        @ForAll @IntRange(min = 0, max = 140) int count, @ForAll boolean eager) {
        TestChain chain = new TestChain(eager);
        for (int i = 0; i < count; i++) {
            chain.record(i * 1.5D);
        }

        for (int w = 0; w < WindowChain.WINDOW_COUNT; w++) {
            assertTrue(chain.size(w) <= WindowChain.CAPACITY, "window " + w + " must never exceed CAPACITY");
        }
        assertEquals(Math.min(count, WindowChain.CAPACITY), chain.size(WindowChain.WINDOW_5_MIN));

        NBTTagCompound nbt = new NBTTagCompound();
        chain.writeWindowsToNBT(nbt);
        TestChain restored = new TestChain(eager);
        restored.readWindowsFromNBT(nbt);
        for (int w = 0; w < WindowChain.WINDOW_COUNT; w++) {
            assertEquals(chain.size(w), restored.size(w), "NBT round-trip must preserve window " + w + " size");
        }
        assertEquals(chain.newest(), restored.newest(), "NBT round-trip must preserve newest sample");
    }
}
