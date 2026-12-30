// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network.telemetry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

/** Property-based invariants for {@link TelemetryByteBudget} overflow safety and token bounds. */
public class TelemetryByteBudgetPropertyTest {

    @Provide
    Arbitrary<Long> extremePositiveLongs() {
        return Arbitraries.oneOf(
            Arbitraries.of(
                1L,
                2L,
                19L,
                20L,
                21L,
                100L,
                1_000_000L,
                Long.MAX_VALUE / 1200L,
                Long.MAX_VALUE / 20L,
                Long.MAX_VALUE / 2L,
                Long.MAX_VALUE - 1L,
                Long.MAX_VALUE),
            Arbitraries.longs()
                .between(1L, Long.MAX_VALUE));
    }

    @Provide
    Arbitrary<List<Long>> tickSequences() {
        Arbitrary<Long> tick = Arbitraries.oneOf(
            Arbitraries.of(
                Long.MIN_VALUE,
                Long.MIN_VALUE + 1L,
                -1200L,
                -1L,
                0L,
                1L,
                20L,
                1200L,
                Long.MAX_VALUE - 1200L,
                Long.MAX_VALUE - 1L,
                Long.MAX_VALUE),
            Arbitraries.longs());
        return tick.list()
            .ofMinSize(1)
            .ofMaxSize(16);
    }

    @Property(tries = 200)
    void arbitraryRateCapacityAndTickSequencesNeverOverflowOrViolateBounds(@ForAll("extremePositiveLongs") long rate,
        @ForAll("extremePositiveLongs") long capacity, @ForAll("tickSequences") List<Long> ticks,
        @ForAll @IntRange(min = 0, max = 100_000) int requestedBytes) {
        TelemetryByteBudget budget = new TelemetryByteBudget(rate, capacity);
        for (long tick : ticks) {
            assertTrue(budget.available(0, tick), "0 bytes must always be available");
            long remaining = budget.remaining();
            assertTrue(remaining >= 0L && remaining <= capacity, "remaining must stay within [0, capacity]");
            if (budget.available(requestedBytes, tick)) {
                budget.consume(requestedBytes);
                long afterConsume = budget.remaining();
                assertTrue(afterConsume >= 0L && afterConsume <= capacity, "remaining after consume must stay bounded");
            }
        }
    }

    @Property(tries = 200)
    void fractionalRatesAccumulateRemainderWithoutExceedingCapacity(@ForAll @LongRange(min = 1, max = 500) long rate,
        @ForAll @LongRange(min = 1, max = 2000) long capacity, @ForAll @IntRange(min = 1, max = 60) int steps) {
        TelemetryByteBudget budget = new TelemetryByteBudget(rate, capacity);
        int initialConsume = (int) Math.min(capacity, Integer.MAX_VALUE);
        assertTrue(budget.available(initialConsume, 0L));
        budget.consume(initialConsume);
        assertEquals(0L, budget.remaining());

        long tick = 0L;
        for (int i = 0; i < steps; i++) {
            tick += 1L;
            assertTrue(budget.available(0, tick));
            long rem = budget.remaining();
            assertTrue(rem >= 0L && rem <= capacity, "remaining must stay in [0, capacity]");
        }
        long expected = Math.min(capacity, (steps * rate) / 20L);
        assertEquals(
            expected,
            budget.remaining(),
            "exact refill across 1-tick steps must match floor(ticks * rate / 20)");
    }

    @Property(tries = 200)
    void clockRollbackRestoresFullCapacityAndAdmitsZeroBytes(@ForAll("extremePositiveLongs") long rate,
        @ForAll("extremePositiveLongs") long capacity, @ForAll @LongRange(min = 10, max = 1_000_000) long startTick,
        @ForAll @LongRange(min = 1, max = 1000) long rollbackDelta) {
        TelemetryByteBudget budget = new TelemetryByteBudget(rate, capacity);
        int drain = (int) Math.min(capacity, 1024L);
        assertTrue(budget.available(drain, startTick));
        budget.consume(drain);

        long rolledBackTick = startTick - rollbackDelta;
        assertTrue(budget.available(0, rolledBackTick), "0 bytes must be available after rollback");
        assertEquals(capacity, budget.remaining(), "rollback must restore full capacity");
    }
}
