// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import net.jqwik.api.constraints.StringLength;

import cpw.mods.fml.common.gameevent.TickEvent;

/** Property tests locking ServerTickTaskQueue START/END phase isolation, FIFO order, and hook idempotence. */
public class ServerTickTaskQueuePropertyTest {

    @Property(tries = 80)
    void phasesAreStrictlyIsolatedAndTasksDrainInExactFifoOrder(
        @ForAll @Size(min = 0, max = 16) List<@IntRange(min = 0, max = 1000) Integer> startIds,
        @ForAll @Size(min = 0, max = 16) List<@IntRange(min = 0, max = 1000) Integer> endIds) {
        ServerTickTaskQueue.resetForTest();
        try {
            List<Integer> observedStart = new ArrayList<>();
            List<Integer> observedEnd = new ArrayList<>();
            for (Integer id : startIds) ServerTickTaskQueue.enqueueStart(() -> observedStart.add(id));
            for (Integer id : endIds) ServerTickTaskQueue.enqueueEnd(() -> observedEnd.add(id));

            ServerTickTaskQueue dispatcher = new ServerTickTaskQueue();
            dispatcher.onServerTick(new TickEvent.ServerTickEvent(TickEvent.Phase.START));
            assertEquals(startIds, observedStart);
            assertTrue(observedEnd.isEmpty());

            dispatcher.onServerTick(new TickEvent.ServerTickEvent(TickEvent.Phase.END));
            assertEquals(endIds, observedEnd);

            // Second tick with empty queues must be a no-op.
            dispatcher.onServerTick(new TickEvent.ServerTickEvent(TickEvent.Phase.START));
            dispatcher.onServerTick(new TickEvent.ServerTickEvent(TickEvent.Phase.END));
            assertEquals(startIds, observedStart);
            assertEquals(endIds, observedEnd);
        } finally {
            ServerTickTaskQueue.resetForTest();
        }
    }

    @Property(tries = 60)
    void hooksPreserveRegistrationOrderAreIdempotentByKeyAndSurviveClearTasks(
        @ForAll @Size(min = 1, max = 12) List<@StringLength(min = 1, max = 10) String> keys) {
        ServerTickTaskQueue.resetForTest();
        try {
            List<String> executed = new ArrayList<>();
            LinkedHashSet<String> uniqueOrder = new LinkedHashSet<>();
            for (String key : keys) {
                uniqueOrder.add(key);
                ServerTickTaskQueue.registerEndHook(key, () -> executed.add(key));
            }
            assertEquals(uniqueOrder.size(), ServerTickTaskQueue.endHookCount());

            ServerTickTaskQueue.enqueueEnd(() -> executed.add("__cleared__"));
            ServerTickTaskQueue.clearTasks();

            ServerTickTaskQueue.drainEnd();
            assertEquals(new ArrayList<>(uniqueOrder), executed);
        } finally {
            ServerTickTaskQueue.resetForTest();
        }
    }

    @Property(tries = 200)
    void reentrantDrainQueueDoesNotCorruptScratchOrDropTasks(@ForAll @IntRange(min = 1, max = 12) int initialCount,
        @ForAll @IntRange(min = 1, max = 6) int nestedCount) {
        ServerTickTaskQueue.resetForTest();
        try {
            List<String> executed = new ArrayList<>();
            for (int i = 0; i < initialCount; i++) {
                final int idx = i;
                ServerTickTaskQueue.enqueueEnd(() -> {
                    executed.add("outer-" + idx);
                    if (idx == 0) {
                        for (int j = 0; j < nestedCount; j++) {
                            final int nIdx = j;
                            ServerTickTaskQueue.enqueueEnd(() -> executed.add("inner-" + nIdx));
                        }
                        ServerTickTaskQueue.drainEnd();
                    }
                });
            }
            ServerTickTaskQueue.drainEnd();
            assertEquals(initialCount + nestedCount, executed.size());
            for (int i = 0; i < initialCount; i++) {
                assertTrue(executed.contains("outer-" + i));
            }
            for (int j = 0; j < nestedCount; j++) {
                assertTrue(executed.contains("inner-" + j));
            }
        } finally {
            ServerTickTaskQueue.resetForTest();
        }
    }

    @Property(tries = 200)
    void clearTasksAdvancesGenerationAndDiscardsPendingOneShotTasks(
        @ForAll @Size(min = 1, max = 10) List<@IntRange(min = 0, max = 999) Integer> staleIds,
        @ForAll @Size(min = 1, max = 10) List<@IntRange(min = 0, max = 999) Integer> freshIds) {
        ServerTickTaskQueue.resetForTest();
        try {
            long genBefore = ServerTickTaskQueue.currentGeneration();
            List<Integer> observed = new ArrayList<>();
            for (Integer id : staleIds) {
                ServerTickTaskQueue.enqueueStart(() -> observed.add(-1));
                ServerTickTaskQueue.enqueueEnd(() -> observed.add(-1));
            }
            ServerTickTaskQueue.clearTasks();
            assertTrue(ServerTickTaskQueue.currentGeneration() > genBefore);

            for (Integer id : freshIds) {
                ServerTickTaskQueue.enqueueEnd(() -> observed.add(id));
            }
            ServerTickTaskQueue.drainStart();
            ServerTickTaskQueue.drainEnd();
            assertEquals(freshIds, observed);
        } finally {
            ServerTickTaskQueue.resetForTest();
        }
    }
}
