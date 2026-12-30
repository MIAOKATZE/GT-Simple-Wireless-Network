// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Lock-free self-arming main-thread queue backed by {@link ServerTickTaskQueue#enqueueEnd(Runnable)}.
 *
 * <p>
 * On idle ticks, nothing is registered in {@code ServerTickTaskQueue}'s hook array so idle cost is O(1).
 * Arming tracks {@link ServerTickTaskQueue#currentGeneration()} so a server-stop {@code clearTasks()} that
 * discards a pending drain runnable can never leave the queue permanently wedged across save switches.
 */
public final class SelfArmingMainThreadQueue<T> {

    private final ConcurrentLinkedQueue<T> queue = new ConcurrentLinkedQueue<>();
    private final AtomicLong armedGeneration = new AtomicLong(0L);
    private final Consumer<T> consumer;
    private final int maxPerTick;
    private final Consumer<Runnable> scheduler;

    public SelfArmingMainThreadQueue(Consumer<T> consumer) {
        this(consumer, Integer.MAX_VALUE, ServerTickTaskQueue::enqueueEnd);
    }

    public SelfArmingMainThreadQueue(Consumer<T> consumer, int maxPerTick) {
        this(consumer, maxPerTick, ServerTickTaskQueue::enqueueEnd);
    }

    public SelfArmingMainThreadQueue(Consumer<T> consumer, int maxPerTick, Consumer<Runnable> scheduler) {
        if (consumer == null) throw new NullPointerException("consumer");
        if (maxPerTick <= 0) throw new IllegalArgumentException("maxPerTick must be > 0");
        if (scheduler == null) throw new NullPointerException("scheduler");
        this.consumer = consumer;
        this.maxPerTick = maxPerTick;
        this.scheduler = scheduler;
    }

    private long tryArm() {
        long gen = ServerTickTaskQueue.currentGeneration();
        while (true) {
            long cur = armedGeneration.get();
            if (cur == gen) return 0L;
            if (armedGeneration.compareAndSet(cur, gen)) return gen;
        }
    }

    public boolean enqueue(T item) {
        if (item == null) return false;
        queue.offer(item);
        long gen = tryArm();
        if (gen != 0L) {
            scheduler.accept(() -> drainAndDisarm(gen));
        }
        return true;
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }

    public boolean isArmed() {
        return armedGeneration.get() == ServerTickTaskQueue.currentGeneration();
    }

    public void clear() {
        queue.clear();
        armedGeneration.set(0L);
    }

    private void drainAndDisarm(long gen) {
        int processed = 0;
        T item;
        try {
            while (processed < maxPerTick && (item = queue.poll()) != null) {
                processed++;
                consumer.accept(item);
            }
        } finally {
            armedGeneration.compareAndSet(gen, 0L);
            if (!queue.isEmpty()) {
                long nextGen = tryArm();
                if (nextGen != 0L) {
                    scheduler.accept(() -> drainAndDisarm(nextGen));
                }
            }
        }
    }

    /**
     * Reusable self-arming trigger for existing map-backed or coalescing packet queues.
     */
    public static final class Trigger {

        private final AtomicLong armedGeneration = new AtomicLong(0L);
        private final Runnable drainStep;
        private final BooleanSupplier hasMore;
        private final Consumer<Runnable> scheduler;

        public Trigger(Runnable drainStep, BooleanSupplier hasMore) {
            this(drainStep, hasMore, ServerTickTaskQueue::enqueueEnd);
        }

        public Trigger(Runnable drainStep, BooleanSupplier hasMore, Consumer<Runnable> scheduler) {
            this.drainStep = drainStep;
            this.hasMore = hasMore;
            this.scheduler = scheduler;
        }

        private long tryArm() {
            long gen = ServerTickTaskQueue.currentGeneration();
            while (true) {
                long cur = armedGeneration.get();
                if (cur == gen) return 0L;
                if (armedGeneration.compareAndSet(cur, gen)) return gen;
            }
        }

        public void arm() {
            long gen = tryArm();
            if (gen != 0L) {
                scheduler.accept(() -> drainAndDisarm(gen));
            }
        }

        public boolean isArmed() {
            return armedGeneration.get() == ServerTickTaskQueue.currentGeneration();
        }

        public void clear() {
            armedGeneration.set(0L);
        }

        private void drainAndDisarm(long gen) {
            try {
                drainStep.run();
            } finally {
                armedGeneration.compareAndSet(gen, 0L);
                if (hasMore.getAsBoolean()) {
                    long nextGen = tryArm();
                    if (nextGen != 0L) {
                        scheduler.accept(() -> drainAndDisarm(nextGen));
                    }
                }
            }
        }
    }
}
