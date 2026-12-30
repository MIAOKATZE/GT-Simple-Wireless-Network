// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.device;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import com.miaokatze.gtswn.common.performance.PerformanceAudit;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.miaokatzecore.testkit.Deadline;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.IMachineProgress;

/**
 * Bounded server sampling of active terminal bindings. Actual energy is attributed to controller calls,
 * registered model providers carry a distinct evidence flag.
 * Instantaneous readings use a 20-tick window; the 60-point averages use all changes since each previous observation.
 */
public class DeviceSampleScheduler {

    private static final java.util.Set<DeviceSampleScheduler> INSTANCES = java.util.Collections
        .newSetFromMap(new java.util.WeakHashMap<DeviceSampleScheduler, Boolean>());

    private final LongSupplier nanoClock;

    public DeviceSampleScheduler() {
        this(System::nanoTime);
    }

    DeviceSampleScheduler(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
        INSTANCES.add(this);
    }

    /** Drop the old world's strong reference even when no new integrated world is opened. */
    public static void clearSession() {
        for (DeviceSampleScheduler scheduler : new ArrayList<>(INSTANCES)) {
            scheduler.samplingWorld = null;
            scheduler.workQueue.clear();
            scheduler.samplingTerminals.clear();
            scheduler.terminalIndex.clear();
            scheduler.terminalIndexBuilt = false;
            scheduler.fifoStates.clear();
            scheduler.intervalCounter = 0;
        }
    }

    /** 每 tick 采样排水预算（台） */
    private static final int PER_TICK_BUDGET = 100;

    /** 协作时间预算：只能在工作项之间让出，不能中断单台机器的原生回调。 */
    private static final long PER_TICK_BUDGET_NANOS = 2_000_000L;

    /** 采样工作队列（去重；仅服务端主线程访问） */
    private final LinkedHashSet<String> workQueue = new LinkedHashSet<>();

    /** 采样间隔计数器（仅主线程） */
    private int intervalCounter = 0;
    private World samplingWorld;
    private final List<Map.Entry<UUID, DeviceTerminalDataStore.TerminalData>> samplingTerminals = new ArrayList<>();
    private final ReverseIndex<Map.Entry<UUID, DeviceTerminalDataStore.TerminalData>> terminalIndex = new ReverseIndex<>();
    private boolean terminalIndexBuilt = false;

    /**
     * Reverse index mapping {@code machineKey -> LinkedHashSet<T>} (preserving terminal registration order)
     * alongside {@code terminal -> Set<String>} for O(deg) incremental updates and removals.
     */
    public static final class ReverseIndex<T> {

        private final Map<String, LinkedHashSet<T>> keyToTerminals = new HashMap<>();
        private final Map<T, LinkedHashSet<String>> terminalToKeys = new LinkedHashMap<>();

        public void subscribe(T terminal, String machineKey) {
            if (terminal == null || machineKey == null) return;
            terminalToKeys.computeIfAbsent(terminal, ignored -> new LinkedHashSet<>())
                .add(machineKey);
            keyToTerminals.computeIfAbsent(machineKey, ignored -> new LinkedHashSet<>())
                .add(terminal);
        }

        public void subscribeAll(T terminal, Collection<String> machineKeys) {
            if (terminal == null || machineKeys == null || machineKeys.isEmpty()) return;
            LinkedHashSet<String> keys = terminalToKeys.computeIfAbsent(terminal, ignored -> new LinkedHashSet<>());
            for (String key : machineKeys) {
                if (key == null) continue;
                keys.add(key);
                keyToTerminals.computeIfAbsent(key, ignored -> new LinkedHashSet<>())
                    .add(terminal);
            }
            if (keys.isEmpty()) terminalToKeys.remove(terminal);
        }

        public void unsubscribe(T terminal, String machineKey) {
            if (terminal == null || machineKey == null) return;
            LinkedHashSet<String> keys = terminalToKeys.get(terminal);
            if (keys != null && keys.remove(machineKey) && keys.isEmpty()) {
                terminalToKeys.remove(terminal);
            }
            LinkedHashSet<T> terminals = keyToTerminals.get(machineKey);
            if (terminals != null && terminals.remove(terminal) && terminals.isEmpty()) {
                keyToTerminals.remove(machineKey);
            }
        }

        public void replaceSubscriptions(T terminal, Collection<String> machineKeys) {
            removeTerminal(terminal);
            subscribeAll(terminal, machineKeys);
        }

        public void removeTerminal(T terminal) {
            if (terminal == null) return;
            LinkedHashSet<String> keys = terminalToKeys.remove(terminal);
            if (keys == null) return;
            for (String key : keys) {
                LinkedHashSet<T> terminals = keyToTerminals.get(key);
                if (terminals != null && terminals.remove(terminal) && terminals.isEmpty()) {
                    keyToTerminals.remove(key);
                }
            }
        }

        public void removeKey(String machineKey) {
            if (machineKey == null) return;
            LinkedHashSet<T> terminals = keyToTerminals.remove(machineKey);
            if (terminals == null) return;
            for (T terminal : terminals) {
                LinkedHashSet<String> keys = terminalToKeys.get(terminal);
                if (keys != null && keys.remove(machineKey) && keys.isEmpty()) {
                    terminalToKeys.remove(terminal);
                }
            }
        }

        public Set<T> lookup(String machineKey) {
            LinkedHashSet<T> terminals = keyToTerminals.get(machineKey);
            return terminals == null ? Collections.emptySet() : Collections.unmodifiableSet(terminals);
        }

        public void clear() {
            keyToTerminals.clear();
            terminalToKeys.clear();
        }

        public boolean isEmpty() {
            return keyToTerminals.isEmpty() && terminalToKeys.isEmpty();
        }

        public int keyCount() {
            return keyToTerminals.size();
        }

        public int terminalCount() {
            return terminalToKeys.size();
        }
    }

    /** FIFO 增量均值会话缓存：机器键 →（终端 UUID → 上次推进后的 runningSum 状态）。 */
    private final Map<String, Map<UUID, FifoState>> fifoStates = new HashMap<>();

    /** runningSum 会话缓存条目：上次推进后的三通道 (sum, sumIn, sumOut) 与 (idx, count)，须与记录状态一致才可增量推进 */
    private static final class FifoState {

        final int[] nonzero = new int[2];

        /** 流入通道（fifoIn）有效样本之和 */
        double sumIn;

        /** 流出通道（fifoOut）有效样本之和 */
        double sumOut;

        /** 上次推进后的写指针 */
        int idx;

        /** 上次推进后的有效样本数 */
        int count;
    }

    /**
     * ServerTickEvent（END 相）：先排空请求队列（每 tick 响应 GUI 轮询），再推进采样。
     */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            return;
        }
        // 主线程排空包 8 请求队列（版本未变则跳过重发，防轮询压力）
        if (event.phase == TickEvent.Phase.START) {
            World world = server.worldServerForDimension(0);
            if (world != null) DeviceFlowMonitor.tick(server, world.getTotalWorldTime());
            return;
        }
        DeviceTerminalRequestQueue.drain();
        World overworld = server.worldServerForDimension(0);
        if (overworld == null) {
            return;
        }
        if (samplingWorld != overworld) {
            samplingWorld = overworld;
            samplingTerminals.clear();
            terminalIndex.clear();
            terminalIndexBuilt = false;
            workQueue.clear();
            fifoStates.clear();
            intervalCounter = 0;
        }
        com.miaokatze.gtswn.common.monitoring.MonitoringProfiles profiles = com.miaokatze.gtswn.common.monitoring.MonitoringProfiles
            .get(overworld);
        boolean hasProfiles = !profiles.isEmpty();
        if (hasProfiles) {
            profiles.tickNonDeviceJobs(overworld.getTotalWorldTime());
        }
        // Dormant fast-path: skip interval accumulation and refill allocations when no terminals/profiles/work exist.
        if (this.workQueue.isEmpty() && !DeviceTerminalDataStore.hasActiveTerminals() && !hasProfiles) {
            this.intervalCounter = 0;
            return;
        }
        // 采样间隔（读时钳 ≥20t，防 Config 调 0 引发每 tick 全量采样）
        int intervalTicks = Math.max(20, Config.deviceSampleIntervalSeconds * 20);
        this.intervalCounter++;
        if (this.intervalCounter >= intervalTicks) {
            this.intervalCounter = 0;
            refillWorkQueue(overworld);
        }
        if (!this.workQueue.isEmpty()) {
            drainSamples(server, overworld);
        }
    }

    /** 玩家登出：清理请求队列的已收版本缓存（防跨玩家 UUID 残留累积） */
    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!event.player.worldObj.isRemote) {
            if (event.player instanceof net.minecraft.entity.player.EntityPlayerMP)
                DeviceTerminalRequestQueue.onPlayerLoggedOut((net.minecraft.entity.player.EntityPlayerMP) event.player);
            DeviceTerminalSettings.onLogout(event.player.getUniqueID());
            com.miaokatze.gtswn.network.DeviceTerminalActionQueue.onLogout(event.player.getUniqueID());
        }
    }

    /**
     * 到点填充：全部活跃终端的绑定键去重入队（同键多终端共享只采一次，结果分发到各终端）。
     */
    private void refillWorkQueue(World overworld) {
        DeviceTerminalDataStore store = DeviceTerminalDataStore.get(overworld);
        com.miaokatze.gtswn.common.monitoring.MonitoringProfiles profiles = com.miaokatze.gtswn.common.monitoring.MonitoringProfiles
            .get(overworld);
        samplingTerminals.clear();
        samplingTerminals.addAll(profiles.samplingTerminals(store, overworld.getTotalWorldTime()));
        rebuildTerminalIndex();
        for (Map.Entry<UUID, DeviceTerminalDataStore.TerminalData> entry : samplingTerminals)
            if (profiles.maySample(entry.getKey())) this.workQueue.addAll(entry.getValue().boundKeys);
        this.fifoStates.keySet()
            .retainAll(this.workQueue);
    }

    private void rebuildTerminalIndex() {
        terminalIndex.clear();
        for (Map.Entry<UUID, DeviceTerminalDataStore.TerminalData> entry : samplingTerminals) {
            if (entry != null && entry.getValue() != null) {
                terminalIndex.subscribeAll(entry, entry.getValue().boundKeys);
            }
        }
        terminalIndexBuilt = true;
    }

    /**
     * 每 tick 采样排水（≤{@value #PER_TICK_BUDGET} 台，协作时间预算 2ms）：逐键解析-判别-采样/自愈。
     */
    private void drainSamples(MinecraftServer server, World overworld) {
        long drainStarted = PerformanceAudit.startSlice();
        try {
            if (!terminalIndexBuilt && !samplingTerminals.isEmpty()) {
                rebuildTerminalIndex();
            }
            Deadline deadline = Deadline.startingAt(nanoClock.getAsLong(), PER_TICK_BUDGET_NANOS);
            int processed = 0;
            boolean anyRecordWritten = false;
            DeviceTerminalDataStore store = null;
            DeviceRegistryData registry = null;
            com.miaokatze.gtswn.common.monitoring.MonitoringProfiles profiles = null;
            Map<UUID, Boolean> terminalAllowed = null;
            List<Map.Entry<UUID, DeviceTerminalDataStore.TerminalData>> activeForKey = new ArrayList<>();
            java.util.Iterator<String> it = this.workQueue.iterator();
            // 即使权限初始化已耗尽预算，也推进首项；未出队的后续项保留原顺序，下一 tick 继续。
            while (it.hasNext() && processed < PER_TICK_BUDGET
                && (processed == 0 || deadline.hasTimeRemaining(nanoClock.getAsLong()))) {
                String key = it.next();
                it.remove();
                processed++;
                int[] pos = KeyFormat.parse(key);
                if (pos == null) {
                    // 键格式损坏（正常路径不可达，仅存档手改/损坏时）：自愈出册级联解绑
                    if (registry == null) {
                        registry = DeviceRegistryData.get(overworld);
                        if (store == null) store = DeviceTerminalDataStore.get(overworld);
                    }
                    registry.unregister(key);
                    store.removeKeyFromAll(key);
                    terminalIndex.removeKey(key);
                    // 各终端该键记录已级联销毁：增量均值会话缓存整键清除
                    this.fifoStates.remove(key);
                    continue;
                }
                World world = DimensionManager.getWorld(pos[0]);
                if (world == null || world.getChunkProvider() == null
                    || !world.getChunkProvider()
                        .chunkExists(pos[1] >> 4, pos[3] >> 4)
                    || !world.blockExists(pos[1], pos[2], pos[3])) {
                    for (Map.Entry<UUID, DeviceTerminalDataStore.TerminalData> terminal : terminalIndex.lookup(key)) {
                        DeviceTerminalDataStore.MachineRecord record = terminal.getValue().records.get(key);
                        if (record != null && record.applyLinkSummary(DeviceLinkSummary.UNVERIFIED)) {
                            terminal.getValue().version++;
                        }
                    }
                    // 维度未注册 / 区块未加载：跳过保留旧值（不强加载区块）
                    continue;
                }
                TileEntity te = world.getTileEntity(pos[1], pos[2], pos[3]);
                IGregTechTileEntity gtTE = te instanceof IGregTechTileEntity ? (IGregTechTileEntity) te : null;
                IMetaTileEntity mte = gtTE != null ? gtTE.getMetaTileEntity() : null;
                if (!DeviceMachineTypes.isWorkingMachine(mte)) {
                    // 区块已加载但 TE 不再是可监控机器 → 自愈：出册 + 级联解绑（version++），下一台继续
                    if (registry == null) {
                        registry = DeviceRegistryData.get(overworld);
                        if (store == null) store = DeviceTerminalDataStore.get(overworld);
                    }
                    registry.unregister(key);
                    store.removeKeyFromAll(key);
                    terminalIndex.removeKey(key);
                    // 各终端该键记录已级联销毁：增量均值会话缓存整键清除
                    this.fifoStates.remove(key);
                    continue;
                }
                Set<Map.Entry<UUID, DeviceTerminalDataStore.TerminalData>> boundTerminals = terminalIndex.lookup(key);
                if (boundTerminals.isEmpty()) {
                    DeviceFlowMonitor.forget(mte);
                    this.fifoStates.remove(key);
                    continue;
                }
                // 三态经基座委托（BaseMetaTileEntity 实现 IMachineProgress），cast 基座而非 mte
                int liveMetaTileId = gtTE.getMetaTileID();
                if (store == null) store = DeviceTerminalDataStore.get(overworld);
                if (profiles == null) {
                    profiles = com.miaokatze.gtswn.common.monitoring.MonitoringProfiles.get(overworld);
                    terminalAllowed = new HashMap<>();
                }
                boolean observable = false;
                DeviceLinkTargets.Discovery linkTargets;
                long discoveryStarted = PerformanceAudit.startSlice();
                try {
                    linkTargets = DeviceLinkTargets.discover(mte);
                } finally {
                    PerformanceAudit.endSlice("gtswn.monitor.ditDiscovery", discoveryStarted);
                }
                DeviceLinkSummary linkSummary = linkTargets.summary;
                byte machineKind = DeviceMachineIdentity.kind(mte),
                    machineTier = DeviceMachineIdentity.tier(mte, linkTargets);
                activeForKey.clear();
                for (Map.Entry<UUID, DeviceTerminalDataStore.TerminalData> entry : boundTerminals) {
                    UUID terminalId = entry.getKey();
                    Boolean allowed = terminalAllowed.get(terminalId);
                    if (allowed == null) {
                        allowed = profiles.maySample(terminalId);
                        terminalAllowed.put(terminalId, allowed);
                    }
                    if (!allowed) continue;
                    activeForKey.add(entry);
                    DeviceTerminalDataStore.MachineRecord record = entry.getValue().records.get(key);
                    if (record != null && (record.applyLinkSummary(linkSummary)
                        | record.applyMachineIdentity(gtTE.getOwnerUuid(), machineKind, machineTier)))
                        entry.getValue().version++;
                    if (entry.getValue().boundKeys.contains(key)
                        && store.recognitionMode(entry.getKey(), key, liveMetaTileId, mte)
                            != DeviceTerminalRecognitionMode.IGNORE)
                        observable = true;
                }
                if (!observable) {
                    DeviceFlowMonitor.forget(mte);
                    this.fifoStates.remove(key);
                    continue;
                }
                IMachineProgress progress = (IMachineProgress) gtTE;
                // 三态统一口径：!isAllowedToWork→停机 / isActive→运行 / 其余待机
                int state = !progress.isAllowedToWork() ? DeviceTerminalDataStore.STATE_STOPPED
                    : progress.isActive() ? DeviceTerminalDataStore.STATE_RUNNING : DeviceTerminalDataStore.STATE_IDLE;
                // 静态家族只提供待机时的设备角色；实际流量方向来自控制器交互。
                boolean isGenerator = DeviceMachineTypes.isGeneratorMachine(mte);
                // 瞬时值取实际交互的 20 tick 窗口，平均值取采样间隔内累计量。
                // 实测不依赖采样这一刻的 active 状态，避免丢失间歇运行的产出。
                DeviceFlowMonitor.Reading observed = DeviceFlowMonitor
                    .watch(mte, Math.max(200L, (long) Config.deviceSampleIntervalSeconds * 60L));
                byte evidenceKind = observed == null ? (byte) 3 : observed.warmedUp() ? (byte) 0 : (byte) 2;
                double[] interval = observed == null ? new double[2] : observed.consumeInterval();
                long euIn = observed == null ? 0L : observed.average(0);
                long euOut = observed == null ? 0L : observed.average(1);
                byte originalCapabilities = DevicePowerCapabilities.capabilityMask(mte);
                // Provider values are explicitly modeled; no recipe-demand or hatch-network fallback is used.
                if (state == DeviceTerminalDataStore.STATE_RUNNING && euIn == 0
                    && euOut == 0
                    && interval[0] == 0
                    && interval[1] == 0) {
                    long modeled;
                    long providerStarted = PerformanceAudit.startSlice();
                    try {
                        modeled = DeviceSpecialPowerProvider.readAuthoritativeEut(mte);
                    } finally {
                        PerformanceAudit.endSlice("gtswn.monitor.ditProvider", providerStarted);
                    }
                    if (modeled != 0) {
                        evidenceKind = 1;
                        if (modeled > 0) {
                            euOut = modeled;
                            interval[1] = modeled;
                        } else {
                            euIn = absEut(modeled);
                            interval[0] = euIn;
                        }
                    }
                }
                byte capabilities = DevicePowerCapabilities
                    .observedCapabilities(originalCapabilities, euIn, euOut, interval);
                byte powerType = isGenerator ? DeviceTerminalDataStore.POWER_TYPE_GENERATE
                    : DeviceTerminalDataStore.POWER_TYPE_CONSUME;
                int metaTileId = gtTE.getMetaTileID();
                byte linkNodeType = DeviceMachineIdentity.linkNodeType(mte, linkTargets);
                String localName = mte.getLocalName();
                // 分发到含该键的所有活跃终端（经反向索引 O(deg(key)) 精准分发）
                for (int i = 0; i < activeForKey.size(); i++) {
                    Map.Entry<UUID, DeviceTerminalDataStore.TerminalData> entry = activeForKey.get(i);
                    DeviceTerminalDataStore.TerminalData data = entry.getValue();
                    if (!data.boundKeys.contains(key)) {
                        continue;
                    }
                    DeviceTerminalDataStore.MachineRecord record = data.records.get(key);
                    if (record == null) {
                        // 绑定在而记录缺（旧存档）：补建记录
                        record = new DeviceTerminalDataStore.MachineRecord();
                        data.records.put(key, record);
                    }
                    // 增量均值：输入/输出双通道共用 (idx, count) 滚动；净值由下游派生。
                    if (record.applyLinkSummary(linkSummary)
                        | record.applyMachineIdentity(gtTE.getOwnerUuid(), machineKind, machineTier)) data.version++;
                    byte recognitionMode = store.recognitionMode(entry.getKey(), key, metaTileId, mte);
                    if (recognitionMode == DeviceTerminalRecognitionMode.IGNORE) {
                        if (record.recognitionMode != recognitionMode
                            || record.state != DeviceTerminalDataStore.STATE_IGNORED) {
                            record.resetRecognition(recognitionMode, DevicePowerCapabilities.capabilityMask(mte));
                            data.version++;
                        }
                        Map<UUID, FifoState> ignoredStates = this.fifoStates.get(key);
                        if (ignoredStates != null) ignoredStates.remove(entry.getKey());
                        continue;
                    }
                    byte effectiveCapabilities = capabilities;
                    long sampleEuIn = euIn, sampleEuOut = euOut;
                    byte sampleEvidence = evidenceKind;
                    if (record.recognitionWarmup) {
                        record.recognitionWarmup = false;
                        Map<UUID, FifoState> warmStates = this.fifoStates.get(key);
                        if (warmStates != null) warmStates.remove(entry.getKey());
                        sampleEuIn = sampleEuOut = 0;
                        sampleEvidence = 2;
                    }
                    record.recognitionMode = recognitionMode;
                    record.recordSampleSource(te, world.getTotalWorldTime());
                    double nextInAvg = record.inAvg, nextOutAvg = record.outAvg;
                    if (sampleEvidence <= 1) {
                        FifoState window = fifoState(key, entry.getKey(), record);
                        double runningSumIn = FifoMath.pushScaled(
                            record.fifoIn,
                            record.idx,
                            record.count,
                            window.sumIn,
                            interval[0],
                            window.nonzero,
                            0);
                        double runningSumOut = FifoMath.pushScaled(
                            record.fifoOut,
                            record.idx,
                            record.count,
                            window.sumOut,
                            interval[1],
                            window.nonzero,
                            1);
                        record.fifoIn[record.idx] = interval[0];
                        record.fifoOut[record.idx] = interval[1];
                        record.idx = (record.idx + 1) % DeviceTerminalDataStore.FIFO_SIZE;
                        if (record.count < DeviceTerminalDataStore.FIFO_SIZE) {
                            record.count++;
                        }
                        window.sumIn = runningSumIn;
                        window.sumOut = runningSumOut;
                        window.idx = record.idx;
                        window.count = record.count;
                        nextInAvg = FifoMath.scaledAvg(runningSumIn, record.count, DeviceTerminalDataStore.FIFO_SIZE);
                        nextOutAvg = FifoMath.scaledAvg(runningSumOut, record.count, DeviceTerminalDataStore.FIFO_SIZE);
                    }
                    byte nextCapabilities = record.metaTileId == metaTileId
                        ? (byte) (effectiveCapabilities | (record.capabilityMask & 3))
                        : effectiveCapabilities;
                    if (record.applySample(
                        state,
                        powerType,
                        metaTileId,
                        sampleEvidence,
                        linkNodeType,
                        sampleEuIn,
                        sampleEuOut,
                        nextInAvg,
                        nextOutAvg,
                        pos[0],
                        pos[1],
                        pos[2],
                        pos[3],
                        localName,
                        // Retain the saved/wire fields, clearing old summaries without visiting recipe outputs or
                        // names.
                        "",
                        "",
                        nextCapabilities)) data.version++;
                    profiles.sampled(entry.getKey(), overworld.getTotalWorldTime());
                    anyRecordWritten = true;
                }
            }
            if (anyRecordWritten && store != null) {
                // 轮末统一标脏：本轮有任何终端记录成功写入才标（每轮至多一次；version++ 在上方逐终端完成）
                store.markDirty();
            }
        } finally {
            PerformanceAudit.endSlice("gtswn.monitor.ditDrain", drainStarted);
        }
    }

    /**
     * 取该 (机器键, 终端) 的 FIFO 增量状态：缓存缺失或与记录当前 (idx, count) 不一致时，
     * 用 {@link FifoMath#rebuildSum} 从三条存量 fifo（net/in/out）各一次性重建
     * （旧档首载最多 60 点求和；旧档缺 fifoIn/fifoOut 时数组全 0，重建和为 0）。
     */
    private FifoState fifoState(String key, UUID terminalId, DeviceTerminalDataStore.MachineRecord record) {
        Map<UUID, FifoState> perKey = this.fifoStates.get(key);
        FifoState window = perKey != null ? perKey.get(terminalId) : null;
        if (window == null || window.idx != record.idx || window.count != record.count) {
            window = new FifoState();
            window.sumIn = FifoMath.rebuildScaledSum(record.fifoIn, record.count, window.nonzero, 0);
            window.sumOut = FifoMath.rebuildScaledSum(record.fifoOut, record.count, window.nonzero, 1);
            window.idx = record.idx;
            window.count = record.count;
            if (perKey == null) {
                perKey = new HashMap<>();
                this.fifoStates.put(key, perKey);
            }
            perKey.put(terminalId, window);
        }
        return window;
    }

    private static long absEut(long signed) {
        return signed == Long.MIN_VALUE ? Long.MAX_VALUE : Math.abs(signed);
    }
}
