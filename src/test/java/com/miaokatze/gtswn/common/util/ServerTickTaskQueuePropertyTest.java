// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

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
}
