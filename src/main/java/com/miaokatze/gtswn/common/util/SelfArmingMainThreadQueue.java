// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Lock-free self-arming main-thread queue backed by {@link ServerTickTaskQueue#enqueueEnd(Runnable)}.
 *
 * <p>On idle ticks, nothing is registered in {@code ServerTickTaskQueue}'s hook array so idle cost is O(1).
 * When an item is enqueued from any thread (e.g., Netty IO), {@code armed.compareAndSet(false, true)}
 * schedules a one-shot END-phase drain. After draining and disarming ({@code armed.set(false)}), a
 * post-disarm re-check ({@code if (!queue.isEmpty() && armed.compareAndSet(false, true))}) closes the
 * race window against concurrent producers and automatically continues bounded drains on the next tick.
 */
public final class SelfArmingMainThreadQueue<T> {

    private final ConcurrentLinkedQueue<T> queue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean armed = new AtomicBoolean(false);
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

    public boolean enqueue(T item) {
        if (item == null) return false;
        queue.offer(item);
        if (armed.compareAndSet(false, true)) {
            scheduler.accept(this::drainAndDisarm);
        }
        return true;
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }

    public boolean isArmed() {
        return armed.get();
    }

    public void clear() {
        queue.clear();
    }

    private void drainAndDisarm() {
        int processed = 0;
        T item;
        try {
            while (processed < maxPerTick && (item = queue.poll()) != null) {
                processed++;
                consumer.accept(item);
            }
        } finally {
            armed.set(false);
            if (!queue.isEmpty() && armed.compareAndSet(false, true)) {
                scheduler.accept(this::drainAndDisarm);
            }
        }
    }

    /**
     * Reusable self-arming trigger for existing map-backed or coalescing packet queues.
     */
    public static final class Trigger {

        private final AtomicBoolean armed = new AtomicBoolean(false);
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

        public void arm() {
            if (armed.compareAndSet(false, true)) {
                scheduler.accept(this::drainAndDisarm);
            }
        }

        public boolean isArmed() {
            return armed.get();
        }

        private void drainAndDisarm() {
            try {
                drainStep.run();
            } finally {
                armed.set(false);
                if (hasMore.getAsBoolean() && armed.compareAndSet(false, true)) {
                    scheduler.accept(this::drainAndDisarm);
                }
            }
        }
    }
}
