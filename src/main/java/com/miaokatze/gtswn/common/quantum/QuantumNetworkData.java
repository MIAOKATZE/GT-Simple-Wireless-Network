// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.performance.PerformanceAudit;
import com.miaokatze.gtswn.config.Config;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IMachineSet;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.storage.IStorageGrid;
import appeng.me.GridAccessException;
import appeng.me.cache.GridStorageCache;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;

/** 量子终端网络数据装配器 + 数据载体 POJO（T5，规划 plan_20260722152445.md §6）。 */
public class QuantumNetworkData {

    /** 设备列表截断上限（规划 §6：entryCount ≤ 128，防包体积膨胀） */
    public static final int MAX_ENTRIES = 128;

    /** 完整终端快照缓存间隔：与 stats 缓存 100t 桶对齐，快照最大陈旧约 5s。 */
    private static final long FULL_CACHE_INTERVAL_TICKS = 100L;

    /** 完整快照缓存保留窗口（时间桶）。 */
    private static final long FULL_CACHE_RETAIN_BUCKETS = 4L;

    private static final Map<AnchorKey, FullCacheEntry> FULL_CACHE = new HashMap<>();
    private static final Map<Integer, Long> LAST_PRUNE_BUCKET_BY_DIM = new HashMap<>();

    // B2-14：删除原「不改 T1-T4 已完成文件」纪律下的冗余字符串副本，改引物品侧 public 常量；
    // 字面量逐字不变（编译期常量内联），旧存档终端 NBT 字节级零差异

    /** 锚点解析成功且网格可用 */
    public boolean online;

    /** Networks default to local OFF. Missing/old snapshots never grant management capability. */
    public boolean globalSafetyEnabled = true;
    public boolean networkSafetyEnabled;
    public boolean canChangeNetworkSafety;
    public String networkSafetyIdentity = "";
    public long networkSafetyRequestToken;
    /** A native manager may recover the safety switch without gaining access to network metrics. */
    public boolean managementOnly;
    /** Per-response diagnostics; never used for authorization or stored in a shared snapshot. */
    public int nativeSecurityStatus;
    public int pairingStatus;

    /** 锚点控制器维度与坐标 */
    public int anchorDim;
    public int anchorX;
    public int anchorY;
    public int anchorZ;

    /** 总频道数 =（控制器数 × 6 − 相连面数）× 32 */
    public int totalChannels;
    public boolean channelsInfinite;

    /** 已消耗频道 = Σ 各量子节点连接 max + 未重复计入的量子并入桥真实频道用量 */
    public int usedChannels;

    /** 网络中量子节点（TileEntityNetworkQuantumNode）数量（v1.6.9 新增，供终端 UI 紧凑显示） */
    public int quantumNodeCount;
    /** 当前桥接在线的量子并入方块数及其真实桥接频道用量。 */
    public int incorporationCount;
    public int incorporationChannels;

    /** 网络平均能量消耗（AE/t，近 10 tick 平均） */
    public double avgPowerUsage;

    /** 网络平均能量注入（AE/t，近 10 tick 平均） */
    public double avgPowerInjection;

    /** 网络当前储能（AE） */
    public double storedPower;

    /** 网络储能上限（AE） */
    public double maxStoredPower;

    /** 能量网络是否拥有无限储能（创造能量单元等） */
    public boolean powerInfinite;

    /** 物品存储字节：已用 / 总计 */
    public double itemBytesUsed;
    public double itemBytesTotal;

    /** 流体存储字节：已用 / 总计 */
    public double fluidBytesUsed;
    public double fluidBytesTotal;

    /** 源质存储字节：已用 / 总计（无 Thaumcraft 时恒为 0） */
    public double essentiaBytesUsed;
    public double essentiaBytesTotal;

    /** 设备总数（全部机器类的节点数之和） */
    public int totalMachines;

    /** 聚合后的设备条目（按数量降序，≤ {@link #MAX_ENTRIES} 条）。 */
    public List<DeviceEntry> entries = new ArrayList<>();

    /**
     * 设备条目：一类机器的图标与数量。
     */
    public static class DeviceEntry {

        /** 设备图标（machineRepresentation 的副本，stackSize 固定 1） */
        public final ItemStack icon;

        /** 该类设备在网络中的节点数量 */
        public final int count;

        public DeviceEntry(ItemStack icon, int count) {
            this.icon = icon;
            this.count = count;
        }
    }

    /** 从玩家手持的已绑定量子终端装配（包 5 Handler 入口）。 */
    public static QuantumNetworkData assemble(EntityPlayer player, ItemStack held) {
        boolean canRead = QuantumTerminalAccess.validate(player, held) || QuantumTerminalAccess.canManage(player, held);
        if (!canRead && !QuantumTerminalAccess.canChangeNetworkSafety(player, held)) return null;
        if (held == null || !(held.getItem() instanceof ItemNetworkQuantumTerminal)) {
            return null;
        }
        NBTTagCompound tag = held.stackTagCompound;
        if (tag == null || tag.getByte(ItemNetworkQuantumTerminal.NBT_BOUND) != 1) {
            return null;
        }
        if (!canRead) {
            // Deliberately bypass FULL_CACHE: this response contains no network metrics or actor-shared capability.
            QuantumNetworkData data = offlineFromStack(held);
            World world = DimensionManager.getWorld(data.anchorDim);
            data.networkSafetyIdentity = QuantumTerminalAccess
                .networkSafetyIdentity(world, data.anchorX, data.anchorY, data.anchorZ);
            data.online = !data.networkSafetyIdentity.isEmpty();
            data.networkSafetyEnabled = QuantumTerminalAccess
                .isNetworkSafetyEnabled(world, data.anchorX, data.anchorY, data.anchorZ);
            data.managementOnly = true;
            return data;
        }
        return assemble(
            tag.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM),
            tag.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_X),
            tag.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Y),
            tag.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Z));
    }

    /** 从手持已绑定终端构造「离线快照」（v1.6.1 问题 4b 兜底）： */
    public static QuantumNetworkData offlineFromStack(ItemStack held) {
        if (held == null || !(held.getItem() instanceof ItemNetworkQuantumTerminal)) {
            return null;
        }
        NBTTagCompound tag = held.stackTagCompound;
        if (tag == null || tag.getByte(ItemNetworkQuantumTerminal.NBT_BOUND) != 1) {
            return null;
        }
        QuantumNetworkData data = new QuantumNetworkData();
        // online 默认 false = 离线语义；仅锚点四维标有效，供 GUI 离线面板显示绑定目标
        data.anchorDim = tag.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM);
        data.anchorX = tag.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_X);
        data.anchorY = tag.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Y);
        data.anchorZ = tag.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Z);
        return data;
    }

    /** 按锚点四维标装配网络快照（仅服务端调用）。 */
    public static QuantumNetworkData assemble(int anchorDim, int anchorX, int anchorY, int anchorZ) {
        boolean channelsInfinite = QuantumControllerRegistry.isChannelsInfinite();

        // 1. 维度解析：维度不存在或未加载 → 离线
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            return offlineAt(anchorDim, anchorX, anchorY, anchorZ, channelsInfinite);
        }
        World world = server.worldServerForDimension(anchorDim);
        if (world == null) {
            return offlineAt(anchorDim, anchorX, anchorY, anchorZ, channelsInfinite);
        }
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
        AnchorKey canonical = registry.canonicalKey(new AnchorKey(anchorDim, anchorX, anchorY, anchorZ));
        anchorX = canonical.getX();
        anchorY = canonical.getY();
        anchorZ = canonical.getZ();
        // 2-3. 锚点可达性判定（区块已加载 + 位置是 ME 控制器，O2-B08 抽至 AnchorReachability
        // 与节点建连同源单源；requireQuantized=false——装配原实现不查量子化状态，口径保持）
        AnchorReachability.Result reach = AnchorReachability.resolve(world, anchorX, anchorY, anchorZ, false, false);
        if (reach.status != AnchorReachability.Status.OK) {
            return offlineAt(anchorDim, anchorX, anchorY, anchorZ, channelsInfinite);
        }
        // 4. 获取锚点所属网格；GridAccessException（节点/网格未就绪）→ 离线
        // 编译坑规避：必须经 IGridProxyable 接口调 getProxy()，且源表达式静态类型为 TileEntity——
        // 直接从 TileController 调用会触发 javac 解析 AEPowerTile 类层次上挂的
        // Mekanism/CoFH/RotaryCraft 可选接口（不在编译 classpath，报「无法访问」）
        AENetworkProxy proxy = ((IGridProxyable) reach.anchorTE).getProxy();
        final IGrid grid;
        try {
            grid = proxy.getGrid();
        } catch (GridAccessException e) {
            return offlineAt(anchorDim, anchorX, anchorY, anchorZ, channelsInfinite);
        }

        long bucket = world.getTotalWorldTime() / FULL_CACHE_INTERVAL_TICKS;
        long policyEpoch = QuantumPolicyEpoch.current();
        pruneFullCache(anchorDim, bucket);
        AnchorKey cacheKey = canonical;
        FullCacheEntry cached = FULL_CACHE.get(cacheKey);
        if (cached != null && cached.bucket == bucket
            && cached.revision == registry.getRevision()
            && cached.policyEpoch == policyEpoch
            && cached.get() == grid) {
            cached.lastAccessBucket = bucket;
            // v1.6.20：缓存与命中返回共享同一对象（装配完成后无服务端修改点，客户端反序列化自建副本）
            // SWN-OPT-13：entries 已在入缓存前冻结为 unmodifiableList，命中返回的即冻结实例
            return cached.data;
        }
        QuantumNetworkData data = offlineAt(anchorDim, anchorX, anchorY, anchorZ, channelsInfinite);
        data.online = true;
        data.networkSafetyEnabled = QuantumTerminalAccess.isNetworkSafetyEnabled(world, anchorX, anchorY, anchorZ);
        data.networkSafetyIdentity = QuantumTerminalAccess.networkSafetyIdentity(world, anchorX, anchorY, anchorZ);

        // 5-6. 总频道、已用频道和量子节点数共享同一份主线程统计快照。
        QuantumNetworkStatsCache.Snapshot stats = QuantumNetworkStatsCache.getOrCompute(cacheKey, world, grid);
        if (stats == null) {
            return data;
        }
        data.totalChannels = stats.totalChannels;
        data.usedChannels = stats.usedChannels;
        data.quantumNodeCount = stats.quantumNodeCount;
        data.incorporationCount = stats.incorporationCount;
        data.incorporationChannels = stats.incorporationChannels;

        // 7-9. AE2 能量/存储/设备枚举读取（v1.6.23：归入 ae2.gridQuery 切片，区分 AE2 侧耗时）
        // O2-18：GUI（v1.6.9 紧凑化 + O2-17 短回包）已不消费这些字段，Config 门控默认跳过
        // （每 100t 每锚点免一次能量/存储/设备全枚举）；代码保留不物理删除——审计模式
        // （quantumTerminalAssembleFullData=true）保留诊断价值，未来 GUI 回扩时要用
        if (!Config.quantumTerminalAssembleFullData) {
            data.entries = Collections.unmodifiableList(data.entries);
            FULL_CACHE.put(cacheKey, new FullCacheEntry(grid, bucket, registry.getRevision(), policyEpoch, data));
            return data;
        }
        long qT0 = PerformanceAudit.startSlice();
        try {
            // 7. 能量四项（IEnergyGrid 缓存，AE2 保证该缓存恒存在，仍做 null 防御）
            IEnergyGrid energy = grid.getCache(IEnergyGrid.class);
            if (energy != null) {
                data.avgPowerUsage = energy.getAvgPowerUsage();
                data.avgPowerInjection = energy.getAvgPowerInjection();
                data.storedPower = energy.getStoredPower();
                data.maxStoredPower = energy.getMaxStoredPower();
                data.powerInfinite = energy.getHasInfiniteStore();
            }

            // 8. 物品 / 流体 / 源质 存储字节统计（IStorageGrid 实际实现为 GridStorageCache）
            IStorageGrid storageGrid = grid.getCache(IStorageGrid.class);
            if (storageGrid instanceof GridStorageCache) {
                GridStorageCache storage = (GridStorageCache) storageGrid;
                data.itemBytesUsed = storage.getItemBytesUsed();
                data.itemBytesTotal = storage.getItemBytesTotal();
                data.fluidBytesUsed = storage.getFluidBytesUsed();
                data.fluidBytesTotal = storage.getFluidBytesTotal();
                data.essentiaBytesUsed = storage.getEssentiaBytesUsed();
                data.essentiaBytesTotal = storage.getEssentiaBytesTotal();
            }

            // 9. 设备列表聚合：逐机器类统计数量，图标取该类第一个有效 machineRepresentation
            // （仿 ContainerNetworkStatus 的遍历方式；getMachines 对未知类返回空集而非 null，已核实 Grid.java:214-220）
            int total = 0;
            List<DeviceEntry> aggregated = new ArrayList<>();
            for (Class<? extends IGridHost> machineClass : grid.getMachinesClasses()) {
                if (machineClass == QuantumNodeBridgeRelay.class || machineClass == QuantumSharedBridgeHub.class)
                    continue;
                IMachineSet machines = grid.getMachines(machineClass);
                if (machines.isEmpty()) {
                    continue;
                }
                int count = machines.size();
                total += count;
                ItemStack icon = null;
                for (IGridNode node : machines) {
                    IGridBlock gridBlock = node.getGridBlock();
                    if (gridBlock == null) {
                        continue;
                    }
                    ItemStack rep = gridBlock.getMachineRepresentation();
                    if (rep != null && rep.getItem() != null) {
                        // 复制防外部修改；stackSize 固定 1，真实数量由 count 字段表达
                        icon = rep.copy();
                        icon.stackSize = 1;
                        break;
                    }
                }
                // 无有效图标的类不进入列表（数量仍计入 totalMachines）
                if (icon != null) {
                    aggregated.add(new DeviceEntry(icon, count));
                }
            }
            data.totalMachines = total;
            // 按数量降序排序，超出 MAX_ENTRIES 截断（规划 §6 防包体积膨胀）
            aggregated.sort((a, b) -> Integer.compare(b.count, a.count));
            if (aggregated.size() > MAX_ENTRIES) {
                aggregated = new ArrayList<>(aggregated.subList(0, MAX_ENTRIES));
            }
            data.entries.addAll(aggregated);
        } finally {
            PerformanceAudit.endSlice(PerformanceAudit.SLICE_AE2_GRID_QUERY, qT0);
        }

        // v1.6.20：直接缓存装配结果对象（免 copy）；返回路径与缓存共享同一实例，
        // 装配完成后服务端无修改点（PacketSyncQuantumTerminalData.toBytes 只读）
        // SWN-OPT-13：入缓存前冻结 entries，把「无修改点」约定升级为运行期强制
        data.entries = Collections.unmodifiableList(data.entries);
        FULL_CACHE.put(cacheKey, new FullCacheEntry(grid, bucket, registry.getRevision(), policyEpoch, data));
        return data;
    }

    private static QuantumNetworkData offlineAt(int dimension, int x, int y, int z, boolean channelsInfinite) {
        QuantumNetworkData data = new QuantumNetworkData();
        data.anchorDim = dimension;
        data.anchorX = x;
        data.anchorY = y;
        data.anchorZ = z;
        data.channelsInfinite = channelsInfinite;
        return data;
    }

    /** 清理服务器切换或测试之间的完整快照缓存。 */
    public static void clearCache() {
        FULL_CACHE.clear();
        LAST_PRUNE_BUCKET_BY_DIM.clear();
    }

    /** Evict entries belonging to an unloaded dimension so old grids are never retained. */
    public static void onWorldUnload(int dimension) {
        LAST_PRUNE_BUCKET_BY_DIM.remove(dimension);
        FULL_CACHE.entrySet()
            .removeIf(
                e -> e.getKey()
                    .getDimension() == dimension
                    || e.getValue()
                        .get() == null);
    }

    private static void pruneFullCache(int dimension, long currentBucket) {
        Long last = LAST_PRUNE_BUCKET_BY_DIM.get(dimension);
        if (last != null && last == currentBucket) {
            return;
        }
        LAST_PRUNE_BUCKET_BY_DIM.put(dimension, currentBucket);
        Iterator<Map.Entry<AnchorKey, FullCacheEntry>> iterator = FULL_CACHE.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            Map.Entry<AnchorKey, FullCacheEntry> pair = iterator.next();
            FullCacheEntry entry = pair.getValue();
            if (entry.get() == null || (pair.getKey()
                .getDimension() == dimension && entry.lastAccessBucket < currentBucket - FULL_CACHE_RETAIN_BUCKETS)) {
                iterator.remove();
            }
        }
    }

    private static final class FullCacheEntry extends WeakReference<IGrid> {

        private final long bucket;
        private final long revision;
        private final long policyEpoch;
        private final QuantumNetworkData data;
        private long lastAccessBucket;

        private FullCacheEntry(IGrid grid, long bucket, long revision, long policyEpoch, QuantumNetworkData data) {
            super(grid);
            this.bucket = bucket;
            this.revision = revision;
            this.policyEpoch = policyEpoch;
            this.data = data;
            this.lastAccessBucket = bucket;
        }
    }
}
