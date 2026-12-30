// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.panel;

import java.math.BigInteger;

import net.minecraft.nbt.NBTTagCompound;

import com.miaokatze.gtswn.common.util.EUDataSet;

/** 网络信息屏数据集（每玩家一份，8 窗口 × 61 点 FIFO）。 */
public class NetworkInfoDataSet extends WindowChain<NetworkInfoSample> {

    // 全局采样锁（用 world tick）：多屏共享时去重，距离上次采样 ≥ 100 ticks (5s) 才允许新采样
    private long lastSampleTick = -1L;

    // Pending clock-epoch boundary: retain history, but never derive a rate across a rollback.
    private boolean sampleClockReset;

    // 旧公共 API 最近一次请求 tick（overworld tick），保留 6000t 兼容租约。
    // 不持久化；已加载信息屏改用下方短租约，重载首 tick 即续租。
    private long lastRequestTick = -1L;

    /** Short server observation demand; independent of the public API's legacy 6000-tick lease. */
    private long observationIssued = -1L, observationUntil = -1L, observationClock = -1L;
    public static final long MAX_OBSERVATION_TICKS = 200L;

    /** 局部 EU/t 计算数据集（per-player 共享，从 TileEntity 迁移至此）。 */
    private final EUDataSet eutDataSet = new EUDataSet();

    // 最近一次采样的真实时间戳（System.currentTimeMillis，v1.5.15 新增）。
    // 与 lastSampleTick（world tick）不同：world tick 在每次会话重置为 0，无法跨会话比较；
    // 此字段使用真实时间，用于 cleanupStale 判断玩家是否长期未活跃，从而清理其数据集释放内存。
    private long lastSampleTimeMs = 0L;

    public NetworkInfoDataSet() {
        // eager：构造即建全部 8 窗口，toNBT 无条件写全 8 个 series 键（与原 EU 序列化语义一致）
        super(true);
    }

    @Override
    protected NetworkInfoSample createDerived(NetworkInfoSample source, double aggregate) {
        // eu/timeMs/tick 用触发点瞬时值，eut 用上一级窗口最近 N 点均值
        return new NetworkInfoSample(source.timeMs, source.tick, source.eu, aggregate);
    }

    @Override
    protected double aggregateOf(NetworkInfoSample sample) {
        return sample.eut;
    }

    @Override
    protected NBTTagCompound sampleToNBT(NetworkInfoSample sample) {
        return sample.toNBT();
    }

    @Override
    protected NetworkInfoSample sampleFromNBT(NBTTagCompound tag) {
        return NetworkInfoSample.fromNBT(tag);
    }

    /** 主入口：接收一个原始采样点（每 5s 一次），按流入计数链分发到各级窗口（均值录入）。 */
    public void addSample(BigInteger eu, long tick, long timeMs) {
        // v1.5.15：记录真实时间戳，供 cleanupStale 跨会话判断玩家活跃度
        this.lastSampleTimeMs = System.currentTimeMillis();
        // v1.5.16：先记录到 EU/t 数据集（per-player 共享，从 TileEntity 迁移至此）
        eutDataSet.add(eu, tick);
        // A discontinuity uses the existing unavailable-rate value (0), not a measured zero energy flow.
        double eut = sampleClockReset ? 0.0D : eutDataSet.calculateRecentEUT();
        sampleClockReset = false;
        // 5m 集始终以瞬时值录入（行为不变），再沿流入计数链分发
        NetworkInfoSample sample = new NetworkInfoSample(timeMs, tick, eu, eut);
        addToWindow(WINDOW_5_MIN, sample);
        flow(sample);
    }

    /** 采样锁：多屏共享时去重。距离上次采样 ≥ 100 ticks (5s) 才允许触发新采样。 */
    public boolean tryAcquireSampleLock(long currentTick) {
        if (lastSampleTick >= 0L && currentTick < lastSampleTick) resetSampleClock(currentTick);
        if (lastSampleTick < 0L || currentTick - lastSampleTick >= 100L) {
            lastSampleTick = currentTick;
            return true;
        }
        return false;
    }

    /** Reset only cadence/rate continuity; saved windows and measurement history remain intact. */
    void resetSampleClock(long currentTick) {
        sampleClockReset = true;
        // The public monitor API may already have sampled this tick before the scheduler END event.
        // Equality is ambiguous across epochs: keep dedup, conservatively break the next rate interval.
        if (lastSampleTick == currentTick) return;
        lastSampleTick = -1L;
    }

    /** 旧公共 API 更新最近请求 tick（逻辑请求，非网络包）。 */
    public void updateRequestTick(long tick) {
        this.lastRequestTick = tick;
    }

    /** Main-thread renewal from a validated screen, portable observer or explicit authorized job. */
    public void renewObservation(long tick, long durationTicks) {
        if (tick < 0 || durationTicks <= 0) return;
        observeClock(tick);
        long duration = Math.min(MAX_OBSERVATION_TICKS, durationTicks);
        long until = tick > Long.MAX_VALUE - duration ? Long.MAX_VALUE : tick + duration;
        observationIssued = tick;
        observationUntil = Math.max(observationUntil, until);
    }

    private void observeClock(long tick) {
        if (observationClock >= 0 && tick < observationClock) {
            observationIssued = observationUntil = -1L;
        }
        observationClock = tick;
    }

    /** 调度器判断短租约或旧公共 API 租约（6000t）是否仍活跃。 */
    public boolean isRequestActive(long currentTick) {
        // Expired/future requests cannot revive on a later clock adjustment without a real observation.
        if (lastRequestTick >= 0L && (currentTick < lastRequestTick || currentTick - lastRequestTick >= 6000L)) {
            lastRequestTick = -1L;
        }
        observeClock(currentTick);
        if (observationIssued >= 0L && (currentTick < observationIssued || currentTick >= observationUntil)) {
            observationIssued = observationUntil = -1L;
        }
        return lastRequestTick >= 0L || observationIssued >= 0L;
    }

    /** v1.5.15：获取最近一次采样的真实时间戳（System.currentTimeMillis）。 */
    public long getLastSampleTimeMs() {
        return lastSampleTimeMs;
    }

    /** 是否处于冷启动状态（数据点不足 2 个，无法计算斜率）。 */
    public boolean isColdStarting() {
        return eutDataSet.size() < 2;
    }

    /** 是否处于长期静默状态（静默模式持续 ≥ 300s = 6000 ticks）。 */
    public boolean isLongTermSilent() {
        return eutDataSet.isLongTermSilent();
    }

    /**
     * 清空所有窗口与计数器、采样锁。
     */
    public void clear() {
        clearWindows();
        lastSampleTick = -1L;
        sampleClockReset = false;
        observationIssued = observationUntil = observationClock = -1L;
        // v1.5.16：清空 EU/t 测量历史（per-player 共享，从 TileEntity 迁移至此）
        eutDataSet.clear();
    }

    /**
     * NBT 序列化：写 8 个 series compound + 7 个 counter + lastSampleTick + lastSampleTimeMs
     * + eutMeasurementHistory（键名与写入顺序与 O2-14 前逐字段版逐字一致）。
     */
    public NBTTagCompound toNBT() {
        NBTTagCompound tag = new NBTTagCompound();
        writeWindowsToNBT(tag);
        tag.setLong("lastSampleTick", lastSampleTick);
        // Optional additive field: retain an unsampled boundary across saves; old NBT defaults to false.
        tag.setBoolean("sampleClockReset", sampleClockReset);
        // v1.5.15：持久化真实时间戳，跨会话判断玩家活跃度
        tag.setLong("lastSampleTimeMs", lastSampleTimeMs);
        // v1.5.16：持久化 EU/t 测量历史（per-player 共享，从 TileEntity 迁移至此）
        // saveToNBT 向 tag 写入子键 "eutMeasurementHistory"，不会覆盖其他字段
        eutDataSet.saveToNBT(tag, "eutMeasurementHistory");
        return tag;
    }

    /** NBT 反序列化：读取 8 个 series + 7 个 counter + lastSampleTick + EU 侧自有字段。 */
    public void readFromNBT(NBTTagCompound tag) {
        clear();
        lastRequestTick = -1L;
        if (tag == null) {
            return;
        }
        readWindowsFromNBT(tag);
        lastSampleTick = tag.getLong("lastSampleTick");
        sampleClockReset = tag.getBoolean("sampleClockReset");
        // v1.5.15：读取真实时间戳；旧存档无此 key 时返回 0（视为远古数据，将被 cleanupStale 清理）
        lastSampleTimeMs = tag.getLong("lastSampleTimeMs");
        // v1.5.16：读取 EU/t 测量历史（per-player 共享，从 TileEntity 迁移至此）
        // 旧存档无此 key 时跳过，eutDataSet 保持空（冷启动）
        if (tag.hasKey("eutMeasurementHistory")) {
            eutDataSet.loadFromNBT(tag, "eutMeasurementHistory");
        }
        // 旧格式（"samples" 键）忽略，数据集保持空（旧数据丢弃，不迁移）
    }
}
