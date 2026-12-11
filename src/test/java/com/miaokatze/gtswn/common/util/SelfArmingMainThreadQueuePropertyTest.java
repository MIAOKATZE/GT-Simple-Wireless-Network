// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

/**
 * Property-based proofs for Wave 5 {@link SelfArmingMainThreadQueue} liveness, strict FIFO ordering,
 * post-disarm re-check under re-entrant/concurrent producers, and zero idle wakeups.
 */
class SelfArmingMainThreadQueuePropertyTest {

    @Property(tries = 200)
    void preservesStrictFifoAndZeroLostItemsAcrossBoundedTickDrains(
        @ForAll @IntRange(min = 1, max = 16) int maxPerTick,
        @ForAll @Size(min = 1, max = 80) List<@IntRange(min = 0, max = 10) Integer> batchSizes) {

        Queue<Runnable> pendingTickTasks = new ArrayDeque<>();
        List<Integer> expected = new ArrayList<>();
        List<Integer> observed = new ArrayList<>();
        SelfArmingMainThreadQueue<Integer> queue = new SelfArmingMainThreadQueue<>(
            observed::add,
            maxPerTick,
            pendingTickTasks::add);

        int seq = 0;
        int idleScheduled = 0;
        for (int batch : batchSizes) {
            for (int i = 0; i < batch; i++) {
                expected.add(seq);
                assertTrue(queue.enqueue(seq++));
            }
            if (batch == 0 && queue.isEmpty() && !pendingTickTasks.isEmpty()) {
                idleScheduled++;
            }
            // Simulate one server END tick: snapshot current batch, re-arms defer to next tick
            List<Runnable> tickBatch = new ArrayList<>(pendingTickTasks);
            pendingTickTasks.clear();
            for (Runnable task : tickBatch) {
                task.run();
            }
        }

        int safety = 0;
        while (!pendingTickTasks.isEmpty() && safety++ < 10_000) {
            List<Runnable> tickBatch = new ArrayList<>(pendingTickTasks);
            pendingTickTasks.clear();
            for (Runnable task : tickBatch) {
                task.run();
            }
        }

        assertEquals(0, idleScheduled, "Idle queue must never schedule work");
        assertTrue(queue.isEmpty(), "Queue must drain completely");
        assertFalse(queue.isArmed(), "Queue must disarm after draining");
        assertEquals(expected, observed, "Strict FIFO order and zero lost items must hold");
    }

    @Property(tries = 200)
    void postDisarmReCheckPreventsLostWakeupsUnderReEntrantEnqueue(
        @ForAll @IntRange(min = 1, max = 30) int chainLength) {

        Queue<Runnable> pendingTickTasks = new ArrayDeque<>();
        List<Integer> observed = new ArrayList<>();
        @SuppressWarnings("unchecked")
        final SelfArmingMainThreadQueue<Integer>[] holder = new SelfArmingMainThreadQueue[1];
        holder[0] = new SelfArmingMainThreadQueue<>(item -> {
            observed.add(item);
            if (item + 1 < chainLength) {
                holder[0].enqueue(item + 1);
            }
        }, 1, pendingTickTasks::add);

        holder[0].enqueue(0);
        int ticks = 0;
        while (!pendingTickTasks.isEmpty() && ticks++ < chainLength + 5) {
            List<Runnable> tickBatch = new ArrayList<>(pendingTickTasks);
            pendingTickTasks.clear();
            for (Runnable r : tickBatch) r.run();
        }

        assertEquals(chainLength, observed.size());
        for (int i = 0; i < chainLength; i++) {
            assertEquals(i, observed.get(i));
        }
        assertFalse(holder[0].isArmed());
    }

    @Property(tries = 200)
    void concurrentProducersNeverLoseItemsOrHangArmed(
        @ForAll @IntRange(min = 2, max = 4) int producerCount,
        @ForAll @IntRange(min = 5, max = 40) int itemsPerProducer) throws Exception {

        java.util.concurrent.ConcurrentLinkedQueue<Runnable> scheduled = new java.util.concurrent.ConcurrentLinkedQueue<>();
        AtomicInteger consumed = new AtomicInteger();
        SelfArmingMainThreadQueue<Integer> queue = new SelfArmingMainThreadQueue<>(
            v -> consumed.incrementAndGet(),
            8,
            scheduled::add);

        ExecutorService pool = Executors.newFixedThreadPool(producerCount);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(producerCount);
        for (int p = 0; p < producerCount; p++) {
            final int id = p;
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < itemsPerProducer; i++) {
                        queue.enqueue(id * 1000 + i);
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread()
                        .interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        while (!done.await(1, TimeUnit.MILLISECONDS)) {
            Runnable r;
            while ((r = scheduled.poll()) != null) r.run();
        }
        pool.shutdownNow();
        // Final drain on main thread
        int safety = 0;
        Runnable r;
        while ((r = scheduled.poll()) != null && safety++ < 10_000) {
            r.run();
        }

        assertEquals(producerCount * itemsPerProducer, consumed.get(), "Zero items may be lost");
        assertTrue(queue.isEmpty());
        assertFalse(queue.isArmed());
    }

    @Property(tries = 200)
    void triggerReArmsUntilHasMoreClearsAndIdlesAtZeroCost(
        @ForAll @IntRange(min = 0, max = 40) int initialWork,
        @ForAll @IntRange(min = 1, max = 8) int perTickWork) {

        Queue<Runnable> pending = new ArrayDeque<>();
        AtomicInteger remaining = new AtomicInteger(initialWork);
        AtomicInteger ticksRun = new AtomicInteger();

        SelfArmingMainThreadQueue.Trigger trigger = new SelfArmingMainThreadQueue.Trigger(() -> {
            ticksRun.incrementAndGet();
            remaining.updateAndGet(v -> Math.max(0, v - perTickWork));
        }, () -> remaining.get() > 0, pending::add);

        if (initialWork > 0) {
            trigger.arm();
            trigger.arm(); // duplicate arm must be idempotent
            assertEquals(1, pending.size());
        }

        int safety = 0;
        while (!pending.isEmpty() && safety++ < 1000) {
            List<Runnable> batch = new ArrayList<>(pending);
            pending.clear();
            for (Runnable r : batch) r.run();
        }

        assertEquals(0, remaining.get());
        assertFalse(trigger.isArmed());
        int expectedTicks = initialWork == 0 ? 0 : (initialWork + perTickWork - 1) / perTickWork;
        assertEquals(expectedTicks, ticksRun.get());
    }
}
