// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import net.minecraft.entity.player.EntityPlayerMP;

import com.miaokatze.gtswn.common.util.PlayerRequestQueue;
import com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue;
import com.miaokatze.gtswn.common.util.ServerTickTaskQueue;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

/**
 * Shared self-arming packet/request queue primitives for {@code com.miaokatze.gtswn.network}.
 * Consolidates queue/arm/drain/clear/logout boilerplate while strictly preserving Wave 6A's
 * {@link ServerTickTaskQueue#currentGeneration()} cross-save reset safety via
 * {@link SelfArmingMainThreadQueue.Trigger}.
 */
public final class NetworkPacketQueue {

    private NetworkPacketQueue() {}

    /** Self-arming per-player deduplicated FIFO queue with fixed per-tick drain budget. */
    public static class PerPlayer<T> extends PlayerRequestQueue<T> {

        private final int tickBudget;
        private final Function<T, EntityPlayerMP> playerExtractor;
        private final Consumer<T> processor;
        private final Runnable beforeDrain;
        private final SelfArmingMainThreadQueue.Trigger trigger;

        public PerPlayer(int tickBudget, Function<T, EntityPlayerMP> playerExtractor, Consumer<T> processor) {
            this(tickBudget, playerExtractor, processor, null, null, ServerTickTaskQueue::enqueueEnd);
        }

        public PerPlayer(int tickBudget, Function<T, EntityPlayerMP> playerExtractor, Consumer<T> processor,
            Runnable beforeDrain, BooleanSupplier extraHasMore, Consumer<Runnable> scheduler) {
            this.tickBudget = tickBudget;
            this.playerExtractor = playerExtractor;
            this.processor = processor;
            this.beforeDrain = beforeDrain;
            BooleanSupplier hasMore = extraHasMore == null ? () -> !isEmpty()
                : () -> !isEmpty() || extraHasMore.getAsBoolean();
            this.trigger = new SelfArmingMainThreadQueue.Trigger(this::drain, hasMore, scheduler);
        }

        public void enqueue(EntityPlayerMP player, T payload) {
            offer(player, payload);
            trigger.arm();
        }

        public void arm() {
            trigger.arm();
        }

        public void drain() {
            if (beforeDrain != null) beforeDrain.run();
            drainAtMost(tickBudget);
        }

        public void clear() {
            clearPending();
            trigger.clear();
        }

        public boolean isArmed() {
            return trigger.isArmed();
        }

        @Override
        protected EntityPlayerMP playerOf(T payload) {
            return playerExtractor.apply(payload);
        }

        @Override
        protected void process(T payload) {
            processor.accept(payload);
        }
    }

    /** Self-arming bounded per-key coalescing FIFO queue with global and per-player caps. */
    public static final class Coalescing<T> {

        private final PlayerRequestQueue.Coalescing<T> backing;
        private final SelfArmingMainThreadQueue.Trigger trigger;
        private final Runnable drainStep;

        public Coalescing(int maxPending, int maxPerPlayer, Function<T, UUID> playerIdOf, Runnable drainStep,
            BooleanSupplier extraHasMore) {
            this(maxPending, maxPerPlayer, playerIdOf, drainStep, extraHasMore, ServerTickTaskQueue::enqueueEnd);
        }

        public Coalescing(int maxPending, int maxPerPlayer, Function<T, UUID> playerIdOf, Runnable drainStep,
            BooleanSupplier extraHasMore, Consumer<Runnable> scheduler) {
            this.backing = new PlayerRequestQueue.Coalescing<>(maxPending, maxPerPlayer, playerIdOf);
            this.drainStep = drainStep;
            BooleanSupplier hasMore = extraHasMore == null ? () -> !backing.isEmpty()
                : () -> !backing.isEmpty() || extraHasMore.getAsBoolean();
            this.trigger = new SelfArmingMainThreadQueue.Trigger(this::drain, hasMore, scheduler);
        }

        @SuppressWarnings("unchecked")
        public static <T> Coalescing<T> withBudget(int maxPending, int maxPerPlayer, int tickBudget,
            Function<T, UUID> playerIdOf, Consumer<T> processor, Consumer<Runnable> scheduler) {
            final Coalescing<T>[] holder = new Coalescing[1];
            holder[0] = new Coalescing<>(maxPending, maxPerPlayer, playerIdOf, () -> {
                for (int i = 0; i < tickBudget; i++) {
                    T item = holder[0].poll();
                    if (item == null) break;
                    processor.accept(item);
                }
            }, null, scheduler);
            return holder[0];
        }

        public PlayerRequestQueue.Coalescing<T> backing() {
            return backing;
        }

        public void offer(UUID playerId, String key, T item) {
            backing.offer(playerId, key, item);
            trigger.arm();
        }

        public T poll() {
            return backing.poll();
        }

        public void drain() {
            drainStep.run();
        }

        public void removePlayer(UUID playerId) {
            backing.removePlayer(playerId);
        }

        public void clear() {
            backing.clear();
            trigger.clear();
        }

        public boolean isEmpty() {
            return backing.isEmpty();
        }

        public boolean isArmed() {
            return trigger.isArmed();
        }
    }

    /** Self-arming bounded FIFO queue backed by {@link ArrayBlockingQueue} with fixed per-tick drain budget. */
    public static final class BoundedFifo<T> {

        private final ArrayBlockingQueue<T> queue;
        private final int tickBudget;
        private final Consumer<T> processor;
        private final String logTag;
        private final SelfArmingMainThreadQueue.Trigger trigger;

        public BoundedFifo(int capacity, int tickBudget, Consumer<T> processor, String logTag) {
            this(capacity, tickBudget, processor, logTag, ServerTickTaskQueue::enqueueEnd);
        }

        public BoundedFifo(int capacity, int tickBudget, Consumer<T> processor, String logTag,
            Consumer<Runnable> scheduler) {
            this.queue = new ArrayBlockingQueue<>(capacity);
            this.tickBudget = tickBudget;
            this.processor = processor;
            this.logTag = logTag;
            this.trigger = new SelfArmingMainThreadQueue.Trigger(this::drain, () -> !queue.isEmpty(), scheduler);
        }

        public ArrayBlockingQueue<T> backing() {
            return queue;
        }

        public boolean offer(T item) {
            if (item == null) return false;
            if (!queue.offer(item)) return false;
            trigger.arm();
            return true;
        }

        public void drain() {
            for (int processed = 0; processed < tickBudget; processed++) {
                T item = queue.poll();
                if (item == null) break;
                try {
                    processor.accept(item);
                } catch (RuntimeException failure) {
                    if (logTag != null) GTSimpleWirelessNetwork.LOG.error(logTag, failure);
                }
            }
        }

        public void removeIf(Predicate<T> filter) {
            queue.removeIf(filter);
        }

        public void clear() {
            queue.clear();
            trigger.clear();
        }

        public boolean isEmpty() {
            return queue.isEmpty();
        }

        public boolean isArmed() {
            return trigger.isArmed();
        }
    }

    /** Self-arming single-slot-per-player {@link ConcurrentHashMap} queue with atomic drain and logout discard. */
    public static final class SinglePerPlayerMap<T> {

        private final Map<UUID, T> backing;
        private final Consumer<T> processor;
        private final String logTag;
        private final SelfArmingMainThreadQueue.Trigger trigger;

        public SinglePerPlayerMap(Map<UUID, T> backing, Consumer<T> processor, String logTag) {
            this(backing, processor, logTag, ServerTickTaskQueue::enqueueEnd);
        }

        public SinglePerPlayerMap(Map<UUID, T> backing, Consumer<T> processor, String logTag,
            Consumer<Runnable> scheduler) {
            this.backing = backing;
            this.processor = processor;
            this.logTag = logTag;
            this.trigger = new SelfArmingMainThreadQueue.Trigger(this::drain, () -> !backing.isEmpty(), scheduler);
        }

        public void enqueueIfAbsent(UUID playerId, T job) {
            if (playerId == null || job == null) return;
            backing.putIfAbsent(playerId, job);
            trigger.arm();
        }

        public void drain() {
            for (Map.Entry<UUID, T> entry : backing.entrySet()) {
                if (backing.remove(entry.getKey(), entry.getValue())) {
                    try {
                        processor.accept(entry.getValue());
                    } catch (RuntimeException failure) {
                        if (logTag != null) GTSimpleWirelessNetwork.LOG.error(logTag, failure);
                    }
                }
            }
        }

        public void discardPlayer(Object player, Function<T, EntityPlayerMP> playerOf) {
            backing.forEach((id, job) -> { if (playerOf.apply(job) == player) backing.remove(id, job); });
        }

        public void clear() {
            backing.clear();
            trigger.clear();
        }

        public boolean isEmpty() {
            return backing.isEmpty();
        }

        public boolean isArmed() {
            return trigger.isArmed();
        }
    }
}
