// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.panel;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToLongFunction;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanel;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** 无线 EU 监控调度器（per-player 全局采样 + 已加载信息屏按需调度）。 */
public class NetworkInfoMonitorScheduler {

    /** 采样间隔（100t = 5s） */
    private static final long SAMPLE_INTERVAL_TICKS = 100L;

    /** One main-thread server sampler, also shared by accidentally duplicated event handlers. */
    private static final SampleCadence cadence = new SampleCadence();

    /** Per-world min-heap schedules so idle/not-yet-due panels are never iterated on server END ticks. */
    private static final Map<World, DueTickQueue<TileEntityNetworkInfoPanel>> WORLD_SCHEDULES = new IdentityHashMap<>();
    private static final Map<TileEntityNetworkInfoPanel, World> PANEL_WORLDS = new IdentityHashMap<>();
    /** Lazily allocated only when a panel migrates between worlds during a tick. */
    private static List<TileEntityNetworkInfoPanel> movedPanels;

    public static void registerPanel(TileEntityNetworkInfoPanel panel) {
        if (panel == null) return;
        World world = panel.getWorldObj();
        if (world == null || world.isRemote || panel.isInvalid()) {
            unregisterPanel(panel);
            return;
        }
        World previous = PANEL_WORLDS.put(panel, world);
        if (previous != null && previous != world) {
            removeFromWorld(previous, panel);
        }
        WORLD_SCHEDULES.computeIfAbsent(world, ignored -> new DueTickQueue<>())
            .register(panel);
    }

    public static void unregisterPanel(TileEntityNetworkInfoPanel panel) {
        if (panel == null) return;
        World world = PANEL_WORLDS.remove(panel);
        if (world != null) {
            removeFromWorld(world, panel);
        }
    }

    public static void wakePanel(TileEntityNetworkInfoPanel panel) {
        if (panel == null) return;
        World world = PANEL_WORLDS.get(panel);
        if (world == null) return;
        DueTickQueue<TileEntityNetworkInfoPanel> queue = WORLD_SCHEDULES.get(world);
        if (queue != null) queue.wake(panel);
    }

    private static void removeFromWorld(World world, TileEntityNetworkInfoPanel panel) {
        DueTickQueue<TileEntityNetworkInfoPanel> queue = WORLD_SCHEDULES.get(world);
        if (queue == null) return;
        queue.unregister(panel);
        if (queue.isEmpty() && !queue.ticking) {
            WORLD_SCHEDULES.remove(world);
        }
    }

    /** The event bus outlives an integrated server: release its identity tokens even without another tick. */
    public static void clearSession() {
        cadence.clear();
        for (DueTickQueue<TileEntityNetworkInfoPanel> queue : WORLD_SCHEDULES.values()) {
            queue.clear();
        }
        WORLD_SCHEDULES.clear();
        PANEL_WORLDS.clear();
        movedPanels = null;
    }

    /**
     * Min-heap due-tick scheduler with lazy deletion and clock-rewind recovery.
     * Idle ticks inspect at most the heap head in O(1) instead of scanning all registered panels.
     */
    static final class DueTickQueue<T> {

        private static final class Entry<T> {

            final T item;
            final long dueTick;
            boolean cancelled;

            Entry(T item, long dueTick) {
                this.item = item;
                this.dueTick = dueTick;
            }
        }

        private final IdentityHashMap<T, Entry<T>> active = new IdentityHashMap<>();
        private final PriorityQueue<Entry<T>> heap = new PriorityQueue<>(16, Comparator.comparingLong(e -> e.dueTick));
        private final List<Entry<T>> deferred = new ArrayList<>();
        private long lastTick = Long.MIN_VALUE;
        boolean ticking;

        void register(T item) {
            if (item == null) return;
            Entry<T> current = active.get(item);
            if (current != null) {
                if (current.dueTick == Long.MIN_VALUE) return;
                current.cancelled = true;
            }
            Entry<T> next = new Entry<>(item, Long.MIN_VALUE);
            active.put(item, next);
            enqueue(next);
        }

        void unregister(T item) {
            if (item == null) return;
            Entry<T> current = active.remove(item);
            if (current == null) return;
            current.cancelled = true;
            if (!ticking) {
                if (active.isEmpty()) {
                    heap.clear();
                    deferred.clear();
                } else {
                    compactIfNeeded();
                }
            }
        }

        void wake(T item) {
            if (item == null) return;
            Entry<T> current = active.get(item);
            if (current == null || current.dueTick == Long.MIN_VALUE) return;
            current.cancelled = true;
            Entry<T> next = new Entry<>(item, Long.MIN_VALUE);
            active.put(item, next);
            enqueue(next);
        }

        int tickDue(long nowTick, ToLongFunction<T> runner) {
            if (active.isEmpty()) return 0;
            if (lastTick != Long.MIN_VALUE && nowTick < lastTick) {
                rewindAll();
            }
            lastTick = nowTick;
            int executed = 0;
            ticking = true;
            try {
                while (!heap.isEmpty()) {
                    Entry<T> top = heap.peek();
                    if (top.cancelled) {
                        heap.poll();
                        continue;
                    }
                    if (top.dueTick != Long.MIN_VALUE && nowTick < top.dueTick) {
                        break;
                    }
                    heap.poll();
                    long nextDue = runner.applyAsLong(top.item);
                    executed++;
                    if (active.get(top.item) == top) {
                        Entry<T> next = new Entry<>(top.item, nextDue);
                        active.put(top.item, next);
                        deferred.add(next);
                    }
                }
            } finally {
                ticking = false;
                if (!deferred.isEmpty()) {
                    for (int i = 0; i < deferred.size(); i++) {
                        Entry<T> entry = deferred.get(i);
                        if (!entry.cancelled) heap.offer(entry);
                    }
                    deferred.clear();
                }
                if (active.isEmpty()) {
                    heap.clear();
                } else {
                    compactIfNeeded();
                }
            }
            return executed;
        }

        long nextDueTick() {
            while (!heap.isEmpty() && heap.peek().cancelled) {
                heap.poll();
            }
            return heap.isEmpty() ? Long.MAX_VALUE : heap.peek().dueTick;
        }

        int size() {
            return active.size();
        }

        boolean isEmpty() {
            return active.isEmpty();
        }

        void clear() {
            for (Entry<T> entry : active.values()) {
                entry.cancelled = true;
            }
            active.clear();
            heap.clear();
            deferred.clear();
            lastTick = Long.MIN_VALUE;
        }

        private void enqueue(Entry<T> entry) {
            if (ticking) {
                deferred.add(entry);
            } else {
                heap.offer(entry);
                compactIfNeeded();
            }
        }

        private void rewindAll() {
            heap.clear();
            for (Map.Entry<T, Entry<T>> e : active.entrySet()) {
                e.getValue().cancelled = true;
                Entry<T> immediate = new Entry<>(e.getKey(), Long.MIN_VALUE);
                e.setValue(immediate);
                heap.offer(immediate);
            }
        }

        private void compactIfNeeded() {
            if (heap.size() > Math.max(16, active.size() * 4)) {
                heap.clear();
                heap.addAll(active.values());
            }
        }
    }

    /** Main-thread cadence; identity tokens deliberately use reference equality. */
    static final class SampleCadence {

        private Object server;
        private Object world;
        private long lastObservedTick = -1L;
        private long lastSampleTick = -1L;
        private boolean clockRewound;

        void clear() {
            server = null;
            world = null;
            lastObservedTick = -1L;
            lastSampleTick = -1L;
            clockRewound = false;
        }

        boolean shouldSample(Object currentServer, Object currentWorld, long tick) {
            boolean changed = server != currentServer || world != currentWorld;
            clockRewound = !changed && tick < lastObservedTick;
            if (changed || clockRewound) lastSampleTick = -1L;
            server = currentServer;
            world = currentWorld;
            lastObservedTick = tick;
            if (lastSampleTick < 0L || tick - lastSampleTick >= SAMPLE_INTERVAL_TICKS) {
                lastSampleTick = tick;
                return true;
            }
            return false;
        }
    }

    /** 采样异常日志的冷却窗口（JVM 单调纳秒，30 秒）：与 world/tick 解耦，保留「仍在复发」信号。 */
    private static final long LOG_COOLDOWN_NANOS = 30_000_000_000L;

    /** 上次输出时刻（{@link System#nanoTime} 原点，0 表示尚未输出过 ⇒ 首次必然输出）。 */
    private static long lastLoggedNanos = 0L;

    /** 服务器 tick 事件处理（END phase 执行，避免与方块 updateEntity 冲突）。 */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        // 仅在 END phase 执行，确保方块 updateEntity 已完成
        if (event.phase != TickEvent.Phase.END) return;

        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return;

        // 使用 overworld 的 getTotalWorldTime() 作为 tick 基准，
        // 与 TileEntity.updateEntity() 中的 worldObj.getTotalWorldTime() 保持一致，
        // 确保 NetworkInfoDataSet.tryAcquireSampleLock 的 100t 间隔判定正确。
        // 不使用 MinecraftServer.getTickCounter()，因为：
        // 1) getTickCounter() 返回 int（约 3.4 年后溢出），getTotalWorldTime() 返回 long
        // 2) 两者基准不同，混用会导致 tryAcquireSampleLock 失效
        World overworld = server.worldServerForDimension(0);
        if (overworld == null) return;
        long tick = overworld.getTotalWorldTime();

        // Advance loaded panels (canUpdate() == false) before global sampling so observation leases renew first.
        tickLoadedPanels(tick);

        // 每 100t 采样一次
        if (cadence.shouldSample(server, overworld, tick)) {
            sampleAllActive(overworld, tick, cadence.clockRewound);
        }
    }

    private static void tickLoadedPanels(long overworldTick) {
        if (WORLD_SCHEDULES.isEmpty()) return;
        for (Iterator<Map.Entry<World, DueTickQueue<TileEntityNetworkInfoPanel>>> it = WORLD_SCHEDULES.entrySet()
            .iterator(); it.hasNext();) {
            Map.Entry<World, DueTickQueue<TileEntityNetworkInfoPanel>> entry = it.next();
            World world = entry.getKey();
            DueTickQueue<TileEntityNetworkInfoPanel> queue = entry.getValue();
            if (world == null || world.isRemote || queue.isEmpty()) {
                for (Iterator<Map.Entry<TileEntityNetworkInfoPanel, World>> pit = PANEL_WORLDS.entrySet()
                    .iterator(); pit.hasNext();) {
                    if (pit.next()
                        .getValue() == world) pit.remove();
                }
                queue.clear();
                it.remove();
                continue;
            }
            long panelTick = world.getTotalWorldTime();
            queue.tickDue(panelTick, panel -> {
                World currentWorld = panel.getWorldObj();
                if (panel.isInvalid() || currentWorld == null || currentWorld.isRemote) {
                    queue.unregister(panel);
                    PANEL_WORLDS.remove(panel);
                    return Long.MAX_VALUE;
                }
                if (currentWorld != world) {
                    queue.unregister(panel);
                    PANEL_WORLDS.remove(panel);
                    if (movedPanels == null) movedPanels = new ArrayList<>();
                    movedPanels.add(panel);
                    return Long.MAX_VALUE;
                }
                return panel.tickScheduled(panelTick, overworldTick);
            });
            if (queue.isEmpty()) {
                it.remove();
            }
        }
        if (movedPanels != null) {
            List<TileEntityNetworkInfoPanel> pending = movedPanels;
            movedPanels = null;
            for (int i = 0; i < pending.size(); i++) {
                registerPanel(pending.get(i));
            }
        }
    }

    /** 采样所有活跃 dataSet（每 100t 执行一次）。 */
    private void sampleAllActive(World overworld, long tick, boolean clockRewound) {
        NetworkInfoDataStore store = NetworkInfoDataStore.get(overworld);
        long timeMs = System.currentTimeMillis();

        // 遍历当前仍有采样需求的 dataSet
        // getActiveEntries 返回快照 List，避免 ConcurrentModificationException
        for (Map.Entry<String, NetworkInfoDataSet> entry : activeEntriesForSampling(store, tick, clockRewound)) {
            try {
                if (sampleNativeEntry(
                    entry,
                    tick,
                    timeMs,
                    NetworkInfoDataStore::resolveAccount,
                    account -> com.miaokatze.gtswn.common.monitoring.NativeWirelessEUSnapshot
                        .balance(overworld, account)))
                    store.markDirty();
            } catch (Exception e) {
                // 单个 dataSet 采样异常不影响其他 dataSet
                long now = System.nanoTime();
                if (lastLoggedNanos == 0L || now - lastLoggedNanos >= LOG_COOLDOWN_NANOS) {
                    lastLoggedNanos = now;
                    GTSimpleWirelessNetwork.LOG.error("[网络信息屏] 单个数据集采样异常（不影响其他数据集）", e);
                }
            }
        }
    }

    /** Same native dataset/lock is used by panels, explicit jobs and the public immediate-sample API. */
    public static boolean sampleNativeEntry(Map.Entry<String, NetworkInfoDataSet> entry, long tick, long timeMs,
        Function<UUID, UUID> accountResolver, Function<UUID, BigInteger> energyReader) {
        UUID account = NetworkInfoDataStore.nativeAccount(entry.getKey());
        if (account == null || !account.equals(accountResolver.apply(account))) return false;
        NetworkInfoDataSet dataSet = entry.getValue();
        if (!dataSet.tryAcquireSampleLock(tick)) return false;
        BigInteger eu = energyReader.apply(account);
        // Missing native data and a membership change during the read are gaps, not measured zeroes.
        if (eu == null || !account.equals(accountResolver.apply(account))) return false;
        dataSet.addSample(eu, tick, timeMs);
        return true;
    }

    static List<Map.Entry<String, NetworkInfoDataSet>> activeEntriesForSampling(NetworkInfoDataStore store, long tick,
        boolean clockRewound) {
        // Inactive/future-request entries can be re-observed later, so reset continuity before filtering.
        if (clockRewound) store.resetSampleClocks(tick);
        return store.getActiveEntries(tick);
    }
}
