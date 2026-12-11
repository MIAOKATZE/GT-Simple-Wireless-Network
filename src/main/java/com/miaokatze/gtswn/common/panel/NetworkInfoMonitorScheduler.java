// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.panel;

import java.math.BigInteger;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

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

    /** Loaded server-side info panels mapped to their next due world tick (Long.MIN_VALUE = immediate). */
    private static final Map<TileEntityNetworkInfoPanel, Long> LOADED_PANELS = new IdentityHashMap<>();

    public static void registerPanel(TileEntityNetworkInfoPanel panel) {
        if (panel != null) LOADED_PANELS.put(panel, Long.MIN_VALUE);
    }

    public static void unregisterPanel(TileEntityNetworkInfoPanel panel) {
        if (panel != null) LOADED_PANELS.remove(panel);
    }

    public static void wakePanel(TileEntityNetworkInfoPanel panel) {
        if (panel != null && LOADED_PANELS.containsKey(panel)) {
            LOADED_PANELS.put(panel, Long.MIN_VALUE);
        }
    }

    /** The event bus outlives an integrated server: release its identity tokens even without another tick. */
    public static void clearSession() {
        cadence.clear();
        LOADED_PANELS.clear();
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
        if (LOADED_PANELS.isEmpty()) return;
        for (Iterator<Map.Entry<TileEntityNetworkInfoPanel, Long>> it = LOADED_PANELS.entrySet().iterator(); it
            .hasNext();) {
            Map.Entry<TileEntityNetworkInfoPanel, Long> entry = it.next();
            TileEntityNetworkInfoPanel panel = entry.getKey();
            World world = panel.getWorldObj();
            if (panel.isInvalid() || world == null || world.isRemote) {
                it.remove();
                continue;
            }
            long panelTick = world.getTotalWorldTime();
            long due = entry.getValue();
            if (due != Long.MIN_VALUE && panelTick < due) continue;
            entry.setValue(panel.tickScheduled(panelTick, overworldTick));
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
