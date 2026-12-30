// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

/**
 * Property-based proofs for Wave 5 event-driven quantum schedulers:
 * {@link IncorporationScheduleHeap} min-heap equivalence and {@link DirtyControllerQueue} dedupe/FIFO liveness.
 */
class QuantumEventDrivenSchedulersPropertyTest {

    @Property(tries = 200)
    void incorporationHeapMatchesFullScanOracleAcrossReschedulesAndRemovals(
        @ForAll @IntRange(min = 2, max = 12) int itemCount,
        @ForAll @Size(min = 10, max = 80) List<@IntRange(min = 0, max = 35) Integer> opCodes) {

        String[] items = new String[itemCount];
        for (int i = 0; i < itemCount; i++) items[i] = "entry-" + i;

        IncorporationScheduleHeap<String> heap = new IncorporationScheduleHeap<>();
        Map<String, Long> oracle = new HashMap<>();

        long now = 100L;
        for (int step = 0; step < opCodes.size(); step++) {
            int code = opCodes.get(step);
            String item = items[code % itemCount];
            int action = code / itemCount;
            if (action == 0 || action == 1) {
                long due = now + (code % 7);
                heap.schedule(item, due);
                oracle.put(item, due);
            } else if (action == 2) {
                heap.remove(item);
                oracle.remove(item);
            }
            now++;

            long oracleMin = Long.MAX_VALUE;
            for (long d : oracle.values()) if (d < oracleMin) oracleMin = d;
            assertEquals(oracleMin, heap.peekNextTick(), "peekNextTick must match oracle min");
            assertEquals(oracle.size(), heap.activeSize(), "activeSize must match oracle size");

            Set<String> polledHeap = new HashSet<>();
            String dueItem;
            while ((dueItem = heap.pollDue(now)) != null) {
                assertTrue(polledHeap.add(dueItem), "Item must not be polled twice");
            }

            Set<String> polledOracle = new HashSet<>();
            final long currentTick = now;
            oracle.entrySet()
                .removeIf(e -> {
                    if (e.getValue() <= currentTick) {
                        polledOracle.add(e.getKey());
                        return true;
                    }
                    return false;
                });

            assertEquals(polledOracle, polledHeap, "Due items at tick " + now + " must match full-scan oracle");
        }
    }

    @Property(tries = 200)
    void incorporationHeapSleepsCleanlyUntilPeekNextTick(
        @ForAll @Size(min = 1, max = 20) List<@IntRange(min = 5, max = 200) Integer> delays) {

        IncorporationScheduleHeap<Object> heap = new IncorporationScheduleHeap<>();
        long minDue = Long.MAX_VALUE;
        for (int delay : delays) {
            long due = 1000L + delay;
            heap.schedule(new Object(), due);
            if (due < minDue) minDue = due;
        }

        assertEquals(minDue, heap.peekNextTick());
        assertNull(heap.pollDue(minDue - 1L), "Must return null before peekNextTick");
        assertTrue(heap.pollDue(minDue) != null, "Must wake on exact peekNextTick");
    }

    @Property(tries = 200)
    void dirtyControllerQueueDeduplicatesWithoutLosingFifoLiveness(
        @ForAll @Size(min = 1, max = 100) List<@IntRange(min = 0, max = 25) Integer> positions) {

        DirtyControllerQueue queue = new DirtyControllerQueue();
        LinkedHashSet<Long> expectedOrder = new LinkedHashSet<>();

        for (int p : positions) {
            long packed = ((long) p << 20) | (p & 0xFFFFL);
            boolean first = expectedOrder.add(packed);
            assertEquals(first, queue.enqueue(packed));
        }

        assertEquals(expectedOrder.size(), queue.size());
        List<Long> drained = new ArrayList<>();
        while (!queue.isEmpty()) {
            drained.add(queue.dequeue());
        }
        assertEquals(new ArrayList<>(expectedOrder), drained);
        assertEquals(0, queue.size());
        assertTrue(queue.isEmpty());
    }

    @Property(tries = 200)
    void dirtyControllerQueueAllowsReEnqueueImmediatelyAfterDequeue(@ForAll @IntRange(min = 1, max = 30) int rounds,
        @ForAll @IntRange(min = 0, max = 100_000) int posSeed) {

        DirtyControllerQueue queue = new DirtyControllerQueue();
        long packed = posSeed * 31L + 7L;
        for (int r = 0; r < rounds; r++) {
            assertTrue(queue.enqueue(packed));
            assertFalse(queue.enqueue(packed), "Duplicate while queued must be rejected");
            assertEquals(1, queue.size());
            assertEquals(packed, queue.dequeue());
            assertTrue(queue.isEmpty());
        }
    }
}
