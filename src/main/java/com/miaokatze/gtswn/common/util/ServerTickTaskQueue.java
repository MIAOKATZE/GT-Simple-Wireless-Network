// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Single shared ServerTickEvent main-thread dispatcher for packet drain queues and deferred tasks.
 * Replaces 18+ individual FML ServerTickEvent listeners with one registration in CommonProxy,
 * preserving exact START/END phase semantics and deterministic registration/FIFO drain order.
 */
public final class ServerTickTaskQueue {

    public static final TickEvent.ServerTickEvent START_EVENT = new TickEvent.ServerTickEvent(TickEvent.Phase.START);
    public static final TickEvent.ServerTickEvent END_EVENT = new TickEvent.ServerTickEvent(TickEvent.Phase.END);

    private static final Object HOOK_LOCK = new Object();
    private static final Map<String, Runnable> START_HOOK_MAP = new LinkedHashMap<>();
    private static final Map<String, Runnable> END_HOOK_MAP = new LinkedHashMap<>();
    private static volatile Runnable[] startHooks = new Runnable[0];
    private static volatile Runnable[] endHooks = new Runnable[0];

    private static final ConcurrentLinkedQueue<Runnable> START_TASKS = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<Runnable> END_TASKS = new ConcurrentLinkedQueue<>();
    private static final AtomicLong GENERATION = new AtomicLong(1L);

    private static volatile boolean registered = false;

    public ServerTickTaskQueue() {}

    /** Monotonic session generation incremented on {@link #clearTasks()} to invalidate stale self-arming latches. */
    public static long currentGeneration() {
        return GENERATION.get();
    }

    /** Register the single shared FML ServerTickEvent listener once (idempotent). */
    public static void register() {
        if (registered) return;
        synchronized (HOOK_LOCK) {
            if (registered) return;
            FMLCommonHandler.instance()
                .bus()
                .register(new ServerTickTaskQueue());
            registered = true;
        }
    }

    /** Register an idempotent per-tick drain hook executed on TickEvent.Phase.START in registration order. */
    public static void registerStartHook(String key, Runnable hook) {
        if (key == null || hook == null) return;
        synchronized (HOOK_LOCK) {
            START_HOOK_MAP.put(key, hook);
            startHooks = START_HOOK_MAP.values()
                .toArray(new Runnable[0]);
        }
    }

    /** Register an idempotent per-tick drain hook executed on TickEvent.Phase.END in registration order. */
    public static void registerEndHook(String key, Runnable hook) {
        if (key == null || hook == null) return;
        synchronized (HOOK_LOCK) {
            END_HOOK_MAP.put(key, hook);
            endHooks = END_HOOK_MAP.values()
                .toArray(new Runnable[0]);
        }
    }

    /** Enqueue a one-shot main-thread task to run on the next TickEvent.Phase.START in FIFO order. */
    public static void enqueueStart(Runnable task) {
        if (task != null) START_TASKS.offer(task);
    }

    /** Enqueue a one-shot main-thread task to run on the next TickEvent.Phase.END in FIFO order. */
    public static void enqueueEnd(Runnable task) {
        if (task != null) END_TASKS.offer(task);
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            SavedDataUtil.bindServerThread(Thread.currentThread());
            drainStart();
        } else if (event.phase == TickEvent.Phase.END) {
            drainEnd();
        }
    }

    /** Drain all START-phase hooks and queued one-shot tasks. */
    public static void drainStart() {
        for (Runnable hook : startHooks) {
            hook.run();
        }
        drainQueue(START_TASKS);
    }

    /** Drain all END-phase hooks and queued one-shot tasks. */
    public static void drainEnd() {
        for (Runnable hook : endHooks) {
            hook.run();
        }
        drainQueue(END_TASKS);
    }

    private static final ThreadLocal<ArrayList<Runnable>> DRAIN_SCRATCH = ThreadLocal.withInitial(ArrayList::new);
    private static final ThreadLocal<int[]> DRAIN_DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private static void drainQueue(ConcurrentLinkedQueue<Runnable> queue) {
        if (queue.isEmpty()) return;
        int[] depth = DRAIN_DEPTH.get();
        boolean reentrant = depth[0] > 0;
        ArrayList<Runnable> batch = reentrant ? new ArrayList<>() : DRAIN_SCRATCH.get();
        Runnable task;
        while ((task = queue.poll()) != null) {
            batch.add(task);
        }
        depth[0]++;
        try {
            for (int i = 0, n = batch.size(); i < n; i++) {
                batch.get(i)
                    .run();
            }
        } finally {
            depth[0]--;
            if (!reentrant) batch.clear();
        }
    }

    /** Clear pending one-shot tasks on server stop (keeps registered permanent hooks). */
    public static void clearTasks() {
        GENERATION.incrementAndGet();
        START_TASKS.clear();
        END_TASKS.clear();
    }

    /** Test-only full reset (clears both hooks and pending tasks). */
    static void resetForTest() {
        GENERATION.incrementAndGet();
        synchronized (HOOK_LOCK) {
            START_HOOK_MAP.clear();
            END_HOOK_MAP.clear();
            startHooks = new Runnable[0];
            endHooks = new Runnable[0];
        }
        START_TASKS.clear();
        END_TASKS.clear();
    }

    static int endHookCount() {
        return endHooks.length;
    }

    static int startHookCount() {
        return startHooks.length;
    }
}
