// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.networking.IGrid;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * Wave 6B property-based proofs for:
 * <ol>
 * <li>Split-chunk controller polyomino online capacity (320 -> 192 -> 320 and exposed-face invariant).</li>
 * <li>Same-100t-bucket {@code MENetworkChannelsChanged} overload trigger &amp; cancel regardless of backoff.</li>
 * <li>{@link QuantumControllerRegistry} chunk-key index equivalence with full-dimension scan.</li>
 * </ol>
 */
class Wave6BQuantumPropertyTest {

    @Property(tries = 200)
    void splitChunkTwoBlockControllerTransitions320To192To320OnUnloadAndReload(
        @ForAll @IntRange(min = -50, max = 50) int chunkX,
        @ForAll @IntRange(min = -50, max = 50) int chunkZ,
        @ForAll @IntRange(min = 10, max = 240) int y,
        @ForAll @IntRange(min = 0, max = 15) int localZ) {
        int ax = (chunkX << 4) + 15;
        int az = (chunkZ << 4) + localZ;
        int bx = ((chunkX + 1) << 4);
        long anchor = QuantumControllerRegistry.pack(ax, y, az);
        long neighbor = QuantumControllerRegistry.pack(bx, y, az);

        Set<Long> registered = new HashSet<>();
        registered.add(anchor);
        registered.add(neighbor);

        // Both chunks loaded -> 320 channels
        Set<Long> bothLoaded = QuantumNetworkStatsCache
            .onlineConnectedComponent(anchor, registered, p -> p == anchor || p == neighbor);
        assertEquals(registered, bothLoaded);
        assertEquals(320, QuantumControllerRegistry.computeTotalChannels(bothLoaded));

        // Second chunk unloaded -> 192 channels (only anchor loaded)
        Set<Long> secondUnloaded = QuantumNetworkStatsCache
            .onlineConnectedComponent(anchor, registered, p -> p == anchor);
        assertEquals(Collections.singleton(anchor), secondUnloaded);
        assertEquals(192, QuantumControllerRegistry.computeTotalChannels(secondUnloaded));

        // Second chunk reloaded -> 320 channels again
        Set<Long> reloaded = QuantumNetworkStatsCache
            .onlineConnectedComponent(anchor, registered, p -> p == anchor || p == neighbor);
        assertEquals(registered, reloaded);
        assertEquals(320, QuantumControllerRegistry.computeTotalChannels(reloaded));
    }

    @Property(tries = 200)
    void splitChunkPolyominoOnlineCapacityMatchesExposedFacesOfLoadedConnectedComponent(
        @ForAll @LongRange(min = 1L, max = 100_000L) long seed,
        @ForAll @IntRange(min = 1, max = 16) int size,
        @ForAll @IntRange(min = -10, max = 10) int baseChunkX,
        @ForAll @IntRange(min = -10, max = 10) int baseChunkZ) {
        Random rng = new Random(seed);
        int startX = (baseChunkX << 4) + 15;
        int startY = 64;
        int startZ = (baseChunkZ << 4) + 15;
        long anchor = QuantumControllerRegistry.pack(startX, startY, startZ);

        // Build a random 6-connected polyomino straddling chunk boundaries
        List<Long> ordered = new ArrayList<>();
        Set<Long> registered = new HashSet<>();
        ordered.add(anchor);
        registered.add(anchor);
        while (registered.size() < size) {
            long base = ordered.get(rng.nextInt(ordered.size()));
            ForgeDirection dir = ForgeDirection.VALID_DIRECTIONS[rng.nextInt(ForgeDirection.VALID_DIRECTIONS.length)];
            int nx = QuantumControllerRegistry.unpackX(base) + dir.offsetX;
            int ny = Math.max(1, Math.min(254, QuantumControllerRegistry.unpackY(base) + dir.offsetY));
            int nz = QuantumControllerRegistry.unpackZ(base) + dir.offsetZ;
            long next = QuantumControllerRegistry.pack(nx, ny, nz);
            if (registered.add(next)) {
                ordered.add(next);
            }
        }

        // Choose a random subset of chunks to remain loaded (always keeping the anchor's chunk loaded)
        long anchorChunk = QuantumControllerRegistry.packChunkKey(startX >> 4, startZ >> 4);
        Set<Long> loadedChunks = new HashSet<>();
        loadedChunks.add(anchorChunk);
        for (long pos : registered) {
            long ck = QuantumControllerRegistry.packChunkKey(
                QuantumControllerRegistry.unpackX(pos) >> 4,
                QuantumControllerRegistry.unpackZ(pos) >> 4);
            if (ck != anchorChunk && rng.nextBoolean()) {
                loadedChunks.add(ck);
            }
        }

        Set<Long> online = QuantumNetworkStatsCache.onlineConnectedComponent(anchor, registered, pos -> {
            long ck = QuantumControllerRegistry.packChunkKey(
                QuantumControllerRegistry.unpackX(pos) >> 4,
                QuantumControllerRegistry.unpackZ(pos) >> 4);
            return registered.contains(pos) && loadedChunks.contains(ck);
        });

        assertTrue(online.contains(anchor), "Anchor must always be present when its chunk is loaded");
        assertTrue(registered.containsAll(online), "Online component must be a subset of registered structure");
        for (long pos : online) {
            long ck = QuantumControllerRegistry.packChunkKey(
                QuantumControllerRegistry.unpackX(pos) >> 4,
                QuantumControllerRegistry.unpackZ(pos) >> 4);
            assertTrue(loadedChunks.contains(ck), "Online component must never include unloaded chunks");
        }

        // Verify exposed-face invariant: totalChannels == exposedFaces(online) * 32
        int exposedFaces = 0;
        for (long pos : online) {
            int x = QuantumControllerRegistry.unpackX(pos);
            int y = QuantumControllerRegistry.unpackY(pos);
            int z = QuantumControllerRegistry.unpackZ(pos);
            for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) {
                if (!online.contains(QuantumControllerRegistry.pack(x + d.offsetX, y + d.offsetY, z + d.offsetZ))) {
                    exposedFaces++;
                }
            }
        }
        assertEquals(exposedFaces * 32, QuantumControllerRegistry.computeTotalChannels(online));
    }

    @Property(tries = 200)
    @SuppressWarnings("unchecked")
    void sameBucketChannelsChangedTriggersAndCancelsOverloadRegardlessOfBackoff(
        @ForAll @LongRange(min = 1L, max = 5000L) long bucket,
        @ForAll @IntRange(min = 0, max = 45) int delta1,
        @ForAll @IntRange(min = 1, max = 45) int gap,
        @ForAll @IntRange(min = 20, max = 400) int priorBackoff,
        @ForAll @IntRange(min = -5, max = 5) int dim) throws Exception {
        long bucketStart = bucket * 100L;
        long triggerTick = bucketStart + delta1;
        long cancelTick = bucketStart + delta1 + gap; // strictly in same 100t bucket (< bucketStart + 100)

        QuantumNetworkStatsCache.clear();
        QuantumOverloadCountdown.clear();
        QuantumNodePart.clearPendingChannelRechecks();
        try {
            AnchorKey key = new AnchorKey(dim, 16, 64, 32);
            IGrid grid = (IGrid) Proxy.newProxyInstance(
                IGrid.class.getClassLoader(),
                new Class<?>[] { IGrid.class },
                (p, m, a) -> null);

            // Seed stats cache in the same 100-tick bucket with a healthy snapshot
            putCacheEntry(key, grid, bucket, 1L, bucketStart, 192, 100);
            Map<AnchorKey, Object> cache = statsCacheMap();
            assertNotNull(cache.get(key), "Precondition: healthy snapshot cached in bucket");

            // Allocate QuantumNodePart + QuantumNode with high reconnectBackoff and recent lastMaintenanceTick
            QuantumNodePart part = allocateNodePart(dim, 16, 64, 32, priorBackoff, bucketStart);
            TileEntityNetworkQuantumNode qn = part.quantumNode();
            Field wakeField = TileEntityNetworkQuantumNode.class.getDeclaredField("wakeMaintenanceRequested");
            wakeField.setAccessible(true);
            Field backoffField = TileEntityNetworkQuantumNode.class.getDeclaredField("reconnectBackoff");
            backoffField.setAccessible(true);

            // Simulate MENetworkChannelsChanged overload event in the SAME 100t bucket
            QuantumNodePart.scheduleChannelRecheck(part);
            QuantumNodePart.drainPendingChannelRechecks();

            assertNull(cache.get(key), "Stats cache entry must be invalidated on MENetworkChannelsChanged");
            assertTrue(wakeField.getBoolean(qn), "requestImmediateMaintenance must arm wakeMaintenanceRequested");
            assertEquals(20, backoffField.getInt(qn), "requestImmediateMaintenance must reset reconnectBackoff");
            assertEquals(
                QuantumOverloadCountdown.Result.STARTED,
                QuantumOverloadCountdown.check(key, triggerTick, true),
                "Overload countdown must start in the same 100t bucket");

            // Re-seed cache in the SAME bucket with overloaded snapshot and simulate recovery
            putCacheEntry(key, grid, bucket, 1L, triggerTick, 192, 224);
            wakeField.setBoolean(qn, false);
            backoffField.setInt(qn, priorBackoff);

            QuantumNodePart.scheduleChannelRecheck(part);
            QuantumNodePart.drainPendingChannelRechecks();

            assertNull(cache.get(key), "Stats cache entry must be invalidated on recovery MENetworkChannelsChanged");
            assertTrue(wakeField.getBoolean(qn), "Recovery recheck must arm wakeMaintenanceRequested");
            assertEquals(
                QuantumOverloadCountdown.Result.CANCELLED,
                QuantumOverloadCountdown.check(key, cancelTick, false),
                "Overload countdown must cancel in the same 100t bucket");
        } finally {
            QuantumNetworkStatsCache.clear();
            QuantumOverloadCountdown.clear();
            QuantumNodePart.clearPendingChannelRechecks();
        }
    }

    @Property(tries = 200)
    @SuppressWarnings("unchecked")
    void chunkKeyIndexMatchesFullDimensionScanAcrossRegisterUnregisterAndClear(
        @ForAll @LongRange(min = 1L, max = 100_000L) long seed,
        @ForAll @IntRange(min = 10, max = 80) int ops) throws Exception {
        Random rng = new Random(seed);
        QuantumControllerRegistry registry = new QuantumControllerRegistry(QuantumControllerRegistry.DATA_NAME);
        Field controllersField = QuantumControllerRegistry.class.getDeclaredField("controllers");
        controllersField.setAccessible(true);
        Field byChunkField = QuantumControllerRegistry.class.getDeclaredField("controllersByChunk");
        byChunkField.setAccessible(true);

        List<Long> pool = new ArrayList<>();
        Set<Long> touchedChunks = new HashSet<>();
        for (int i = 0; i < 24; i++) {
            int x = rng.nextInt(128) - 64;
            int y = 60 + rng.nextInt(10);
            int z = rng.nextInt(128) - 64;
            pool.add(QuantumControllerRegistry.pack(x, y, z));
            touchedChunks.add(QuantumControllerRegistry.packChunkKey(x >> 4, z >> 4));
        }
        // Include an untouched negative chunk to verify empty lookups
        touchedChunks.add(QuantumControllerRegistry.packChunkKey(-99, -99));

        for (int step = 0; step < ops; step++) {
            int op = rng.nextInt(10);
            long pos = pool.get(rng.nextInt(pool.size()));
            int x = QuantumControllerRegistry.unpackX(pos);
            int y = QuantumControllerRegistry.unpackY(pos);
            int z = QuantumControllerRegistry.unpackZ(pos);
            if (op < 5) {
                registry.quantize(x, y, z);
            } else if (op < 8) {
                registry.dequantize(x, y, z);
            } else if (op == 8) {
                NBTTagCompound tag = new NBTTagCompound();
                registry.writeToNBT(tag);
                registry.readFromNBT(tag);
            } else {
                // Full clear via empty NBT reload
                registry.readFromNBT(new NBTTagCompound());
            }

            LongOpenHashSet allControllers = (LongOpenHashSet) controllersField.get(registry);
            Long2ObjectOpenHashMap<LongOpenHashSet> byChunk = (Long2ObjectOpenHashMap<LongOpenHashSet>) byChunkField
                .get(registry);

            // No empty buckets should remain in controllersByChunk
            for (LongOpenHashSet bucket : byChunk.values()) {
                assertFalse(bucket.isEmpty(), "controllersByChunk must prune empty chunk buckets");
            }

            // Every touched chunk's indexed enqueue must match full-dimension scan
            for (long chunkKey : touchedChunks) {
                int cx = (int) (chunkKey >> 32);
                int cz = (int) chunkKey;
                Set<Long> expected = new HashSet<>();
                LongIterator it = allControllers.iterator();
                while (it.hasNext()) {
                    long p = it.nextLong();
                    if ((QuantumControllerRegistry.unpackX(p) >> 4) == cx
                        && (QuantumControllerRegistry.unpackZ(p) >> 4) == cz) {
                        expected.add(p);
                    }
                }
                DirtyControllerQueue queue = new DirtyControllerQueue();
                registry.enqueueChunkControllers(cx, cz, queue);
                Set<Long> actual = new HashSet<>();
                while (!queue.isEmpty()) {
                    actual.add(queue.dequeue());
                }
                assertEquals(expected, actual, "Chunk index mismatch at (" + cx + "," + cz + ") step=" + step);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<AnchorKey, Object> statsCacheMap() throws Exception {
        Field f = QuantumNetworkStatsCache.class.getDeclaredField("CACHE");
        f.setAccessible(true);
        return (Map<AnchorKey, Object>) f.get(null);
    }

    private static void putCacheEntry(AnchorKey key, IGrid grid, long bucket, long revision, long sampleTick,
        int totalChannels, int usedChannels) throws Exception {
        Constructor<QuantumNetworkStatsCache.Snapshot> snapCtor = QuantumNetworkStatsCache.Snapshot.class
            .getDeclaredConstructor(long.class, int.class, int.class, int.class, int.class, int.class, Set.class);
        snapCtor.setAccessible(true);
        QuantumNetworkStatsCache.Snapshot snap = snapCtor.newInstance(
            sampleTick,
            totalChannels,
            usedChannels,
            1,
            0,
            0,
            Collections.singleton(QuantumControllerRegistry.pack(key.getX(), key.getY(), key.getZ())));

        Class<?> entryClass = Class
            .forName("com.miaokatze.gtswn.common.quantum.QuantumNetworkStatsCache$CacheEntry");
        Constructor<?> entryCtor = entryClass
            .getDeclaredConstructor(IGrid.class, long.class, long.class, QuantumNetworkStatsCache.Snapshot.class);
        entryCtor.setAccessible(true);
        statsCacheMap().put(key, entryCtor.newInstance(grid, bucket, revision, snap));
    }

    private static QuantumNodePart allocateNodePart(int dim, int ax, int ay, int az, int backoff, long lastMaintTick)
        throws Exception {
        Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);

        QuantumNodePart part = (QuantumNodePart) unsafe.allocateInstance(QuantumNodePart.class);
        TileEntityNetworkQuantumNode qn = (TileEntityNetworkQuantumNode) unsafe
            .allocateInstance(TileEntityNetworkQuantumNode.class);
        setField(part, "quantumNode", qn);
        setField(qn, "anchorDim", dim);
        setField(qn, "anchorX", ax);
        setField(qn, "anchorY", ay);
        setField(qn, "anchorZ", az);
        setField(qn, "reconnectBackoff", backoff);
        setField(qn, "lastMaintenanceTick", lastMaintTick);
        setField(qn, "wakeMaintenanceRequested", false);
        return part;
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {
                // Walk superclass
            }
        }
        throw new NoSuchFieldException(target.getClass().getName() + "." + name);
    }
}
