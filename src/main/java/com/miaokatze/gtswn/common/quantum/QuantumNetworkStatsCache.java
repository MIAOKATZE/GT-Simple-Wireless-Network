// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.function.LongPredicate;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.performance.PerformanceAudit;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IMachineSet;
import appeng.tile.networking.TileController;

/** 主线程量子网络频道统计缓存。 */
public final class QuantumNetworkStatsCache {

    /**
     * 统计时间桶宽（tick）。v1.6.20：由 20t 放宽到 100t——过载/预警统计时效从 ≤1s
     * 放宽到 ≤5s，3 分钟爆炸倒计时语义不变；结构变更仍走 revision 即时失效。
     */
    private static final long CACHE_INTERVAL_TICKS = 100L;
    private static final long RETAIN_BUCKETS = 4L;

    private static final Map<AnchorKey, CacheEntry> CACHE = new HashMap<>();
    private static final Map<Integer, Long> LAST_PRUNE_BUCKET_BY_DIM = new HashMap<>();

    private QuantumNetworkStatsCache() {}

    /** 获取锚点网络统计；同一 100 tick 桶内只计算一次。 */
    public static Snapshot getOrCompute(AnchorKey key, World anchorWorld, IGrid grid) {
        if (anchorWorld == null || grid == null) {
            return null;
        }

        int dimension = anchorWorld.provider.dimensionId;
        long bucket = anchorWorld.getTotalWorldTime() / CACHE_INTERVAL_TICKS;
        prune(dimension, bucket);
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(anchorWorld);
        key = registry.canonicalKey(key);
        long revision = registry.getRevision();
        CacheEntry cached = CACHE.get(key);
        if (cached != null && cached.bucket == bucket && cached.revision == revision && cached.get() == grid) {
            // v1.6.19：性能审计——缓存命中计数
            PerformanceAudit.recordStatsHit();
            cached.lastAccessBucket = bucket;
            return cached.snapshot;
        }

        // v1.6.19：性能审计——缓存未命中计数
        PerformanceAudit.recordStatsMiss();
        // v1.6.23：性能审计——统计原始计算切片（gtswn.statsRaw：洪泛+频道公式+网格遍历总时长）
        long sliceT0 = PerformanceAudit.startSlice();
        try {
            if (!anchorWorld.blockExists(key.getX(), key.getY(), key.getZ())) {
                return null;
            }
            TileEntity anchorTile = anchorWorld.getTileEntity(key.getX(), key.getY(), key.getZ());
            if (!(anchorTile instanceof TileController) || anchorTile.isInvalid()) {
                return null;
            }
            long anchorPacked = QuantumControllerRegistry.pack(key.getX(), key.getY(), key.getZ());
            Set<Long> registered = registry.registeredStructure(anchorPacked);
            Set<Long> online = onlineStructure(anchorWorld, key.getX(), key.getY(), key.getZ(), registered);
            if (online.isEmpty()) {
                return null;
            }
            Set<Long> ownershipStructure = registered.isEmpty() ? online : registered;

            // v1.6.23：性能审计——其中 AE2 网格部分单独切片（ae2.gridQuery）
            int usedChannels = 0;
            int quantumNodeCount = 0;
            Set<IGridConnection> quantumConnections = Collections.newSetFromMap(new IdentityHashMap<>());
            long qT0 = PerformanceAudit.startSlice();
            try {
                // O2-B08：节点类经 QuantumNodeTypes 注册表取用（quantum→tile 拆环，grid.getMachines
                // 需具体 Class）；未注册（理论不可达——TE 注册期即加载）按零节点处理。
                // usedChannels 口径：单节点取其全部连接的 max
                Class<? extends IGridHost> nodeClass = QuantumNodeTypes.nodeClass();
                if (nodeClass != null) {
                    IMachineSet nodes = grid.getMachines(nodeClass);
                    quantumNodeCount = nodes.size();
                    for (IGridNode node : nodes) {
                        int nodeMax = 0;
                        for (IGridConnection connection : node.getConnections()) {
                            quantumConnections.add(connection);
                            nodeMax = Math.max(nodeMax, connection.getUsedChannels());
                        }
                        usedChannels += nodeMax;
                    }
                }
            } finally {
                PerformanceAudit.endSlice(PerformanceAudit.SLICE_AE2_GRID_QUERY, qT0);
            }

            // v1.8.19：总预算单一口径——只由当前已加载物理控制器结构暴露面数决定，
            // 不随量子节点/桥接连接数膨胀，也不计入未加载区块内的控制器块
            int totalChannels = QuantumControllerRegistry.computeTotalChannels(online);
            int[] incorporation = QuantumIncorporationRegistry
                .incorporationStats(key.getDimension(), ownershipStructure, grid, quantumConnections);
            usedChannels += incorporation[2];
            Snapshot snapshot = new Snapshot(
                anchorWorld.getTotalWorldTime(),
                totalChannels,
                usedChannels,
                quantumNodeCount,
                incorporation[0],
                incorporation[1],
                ownershipStructure);
            CACHE.put(key, new CacheEntry(grid, bucket, revision, snapshot));
            return snapshot;
        } finally {
            PerformanceAudit.endSlice(PerformanceAudit.SLICE_GTSWN_STATS_RAW, sliceT0);
        }
    }

    /** Read-only projection for publication: never computes, renews interest, or extends cache lifetime. */
    public static Snapshot getCached(AnchorKey key, World world, IGrid grid) {
        if (key == null || world == null || grid == null) return null;
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
        CacheEntry entry = CACHE.get(registry.canonicalKey(key));
        return entry != null && entry.get() == grid && entry.revision == registry.getRevision() ? entry.snapshot : null;
    }

    /** Compute the currently loaded physical controller component containing the anchor. */
    static Set<Long> onlineStructure(World anchorWorld, int x, int y, int z, Set<Long> registered) {
        if (anchorWorld == null) return Collections.emptySet();
        long start = QuantumControllerRegistry.pack(x, y, z);
        return onlineConnectedComponent(start, registered, packed -> {
            int px = QuantumControllerRegistry.unpackX(packed);
            int py = QuantumControllerRegistry.unpackY(packed);
            int pz = QuantumControllerRegistry.unpackZ(packed);
            if (!anchorWorld.blockExists(px, py, pz)) return false;
            TileEntity te = anchorWorld.getTileEntity(px, py, pz);
            return te instanceof TileController && !te.isInvalid();
        });
    }

    /**
     * Pure 6-neighbor BFS from {@code start} restricted to loaded controllers (and registered members when non-empty).
     */
    static Set<Long> onlineConnectedComponent(long start, Set<Long> registered, LongPredicate isLoadedController) {
        if (isLoadedController == null) return Collections.emptySet();
        boolean filterRegistered = registered != null && !registered.isEmpty();
        if ((filterRegistered && !registered.contains(start)) || !isLoadedController.test(start)) {
            return Collections.emptySet();
        }
        Set<Long> visited = new HashSet<>();
        Queue<Long> queue = new ArrayDeque<>();
        visited.add(start);
        queue.add(start);
        while (!queue.isEmpty() && visited.size() < 512) {
            long current = queue.poll();
            int cx = QuantumControllerRegistry.unpackX(current);
            int cy = QuantumControllerRegistry.unpackY(current);
            int cz = QuantumControllerRegistry.unpackZ(current);
            for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) {
                long next = QuantumControllerRegistry.pack(cx + d.offsetX, cy + d.offsetY, cz + d.offsetZ);
                if (visited.contains(next)) continue;
                if (filterRegistered && !registered.contains(next)) continue;
                if (isLoadedController.test(next)) {
                    visited.add(next);
                    queue.add(next);
                }
            }
        }
        return visited;
    }

    /** Explicitly invalidate one anchor's cached stats entry (e.g. on channel change or chunk load/unload). */
    public static void invalidate(AnchorKey key) {
        if (key == null) return;
        CACHE.remove(key);
    }

    /** Explicitly invalidate both raw and canonical cache entries for an anchor in a loaded world. */
    public static void invalidate(AnchorKey key, World anchorWorld) {
        if (key == null) return;
        CACHE.remove(key);
        if (anchorWorld != null) {
            AnchorKey canonical = QuantumControllerRegistry.get(anchorWorld)
                .canonicalKey(key);
            if (!canonical.equals(key)) {
                CACHE.remove(canonical);
            }
        }
    }

    /** Explicitly invalidate all cached stats entries bound to a specific AE2 grid. */
    public static void invalidateGrid(IGrid grid) {
        if (grid == null || CACHE.isEmpty()) return;
        CACHE.entrySet()
            .removeIf(e -> {
                IGrid cached = e.getValue()
                    .get();
                return cached == null || cached == grid;
            });
    }

    /** 清理服务器切换或测试之间的运行时缓存。 */
    public static void clear() {
        CACHE.clear();
        LAST_PRUNE_BUCKET_BY_DIM.clear();
    }

    /** Evict entries belonging to an unloaded dimension so old grids are never retained. */
    public static void onWorldUnload(int dimension) {
        LAST_PRUNE_BUCKET_BY_DIM.remove(dimension);
        CACHE.entrySet()
            .removeIf(
                e -> e.getKey()
                    .getDimension() == dimension
                    || e.getValue()
                        .get() == null);
    }

    private static void prune(int dimension, long currentBucket) {
        Long last = LAST_PRUNE_BUCKET_BY_DIM.get(dimension);
        if (last != null && last == currentBucket) {
            return;
        }
        LAST_PRUNE_BUCKET_BY_DIM.put(dimension, currentBucket);
        Iterator<Map.Entry<AnchorKey, CacheEntry>> iterator = CACHE.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            Map.Entry<AnchorKey, CacheEntry> pair = iterator.next();
            CacheEntry entry = pair.getValue();
            if (entry.get() == null || (pair.getKey()
                .getDimension() == dimension && entry.lastAccessBucket < currentBucket - RETAIN_BUCKETS)) {
                iterator.remove();
            }
        }
    }

    /** 不可变服务端统计快照。 */
    public static final class Snapshot {

        /** Actual calculation time, retained unchanged on cache hits. */
        public final long sampleTick;
        public final int totalChannels;
        public final int usedChannels;
        public final int quantumNodeCount;
        public final int incorporationCount;
        public final int incorporationChannels;
        private final Set<Long> structure;

        private Snapshot(long sampleTick, int totalChannels, int usedChannels, int quantumNodeCount,
            int incorporationCount, int incorporationChannels, Set<Long> structure) {
            this.sampleTick = sampleTick;
            this.totalChannels = totalChannels;
            this.usedChannels = usedChannels;
            this.quantumNodeCount = quantumNodeCount;
            this.incorporationCount = incorporationCount;
            this.incorporationChannels = incorporationChannels;
            // v1.6.20：直接包装洪泛返回的集合（构造后无人修改，消费者只读）免拷贝
            this.structure = Collections.unmodifiableSet(structure);
        }

        public Set<Long> getStructure() {
            return this.structure;
        }
    }

    // A grid can retain its worlds through AE grid caches. Only its identity is needed on a cache hit.
    private static final class CacheEntry extends WeakReference<IGrid> {

        private final long bucket;
        private final long revision;
        private final Snapshot snapshot;
        private long lastAccessBucket;

        private CacheEntry(IGrid grid, long bucket, long revision, Snapshot snapshot) {
            super(grid);
            this.bucket = bucket;
            this.revision = revision;
            this.snapshot = snapshot;
            this.lastAccessBucket = bucket;
        }
    }
}
