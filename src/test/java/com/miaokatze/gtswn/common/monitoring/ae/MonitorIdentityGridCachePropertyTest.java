// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.monitoring.ae;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.UUID;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.nbt.NBTTagCompound;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridStorage;

/**
 * Wave 6A property-based proofs for {@link MonitorIdentityGridCache}:
 * cross-grid {@code REMOVALS} isolation, bounded {@code TRANSFERS} cap, and {@code clearSession()} safety generation.
 */
class MonitorIdentityGridCachePropertyTest {

    private static Object handleObjectMethods(Object proxy, java.lang.reflect.Method method, Object[] args) {
        String name = method.getName();
        if ("hashCode".equals(name)) return System.identityHashCode(proxy);
        if ("equals".equals(name)) return args != null && args.length == 1 && proxy == args[0];
        if ("toString".equals(name)) return "DummyProxy@" + Integer.toHexString(System.identityHashCode(proxy));
        return null;
    }

    private static IGrid dummyGrid() {
        return (IGrid) Proxy.newProxyInstance(
            IGrid.class.getClassLoader(),
            new Class<?>[] { IGrid.class },
            MonitorIdentityGridCachePropertyTest::handleObjectMethods);
    }

    private static IGridNode dummyNode() {
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            MonitorIdentityGridCachePropertyTest::handleObjectMethods);
    }

    private static IGridStorage dummyStorage(long id) {
        NBTTagCompound tag = new NBTTagCompound();
        return (IGridStorage) Proxy.newProxyInstance(
            IGridStorage.class.getClassLoader(),
            new Class<?>[] { IGridStorage.class },
            (proxy, method, args) -> {
                String name = method.getName();
                if ("getID".equals(name)) return id;
                if ("dataObject".equals(name)) return tag;
                return handleObjectMethods(proxy, method, args);
            });
    }

    private static Field field(String name) throws Exception {
        Field f = MonitorIdentityGridCache.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @Property(tries = 200)
    @SuppressWarnings("unchecked")
    void crossGridRemovalsIsolationPreventsOnUpdateTickFromEvictingOtherGrids(
        @ForAll @IntRange(min = 1, max = 8) int gridANodes,
        @ForAll @IntRange(min = 1, max = 8) int gridBNodes) throws Exception {
        MonitorIdentityGridCache.clearSession();
        try {
            MonitorIdentityGridCache cacheA = new MonitorIdentityGridCache(dummyGrid());
            MonitorIdentityGridCache cacheB = new MonitorIdentityGridCache(dummyGrid());
            field("server").setBoolean(cacheA, true);
            field("server").setBoolean(cacheB, true);

            Map<IGridNode, WeakReference<MonitorIdentityGridCache>> removals =
                (Map<IGridNode, WeakReference<MonitorIdentityGridCache>>) field("REMOVALS").get(null);

            IGridNode[] nodesA = new IGridNode[gridANodes];
            IGridNode[] nodesB = new IGridNode[gridBNodes];
            for (int i = 0; i < gridANodes; i++) {
                nodesA[i] = dummyNode();
                cacheA.removeNode(nodesA[i], null);
            }
            for (int i = 0; i < gridBNodes; i++) {
                nodesB[i] = dummyNode();
                cacheB.removeNode(nodesB[i], null);
            }
            assertEquals(gridANodes + gridBNodes, removals.size());

            // Grid A ticking must evict ONLY Grid A's entries and leave Grid B's untouched.
            cacheA.onUpdateTick();
            assertEquals(gridBNodes, removals.size());
            for (IGridNode b : nodesB) {
                WeakReference<MonitorIdentityGridCache> ref = removals.get(b);
                assertNotNull(ref);
                assertSame(cacheB, ref.get());
            }
        } finally {
            MonitorIdentityGridCache.clearSession();
        }
    }

    @Property(tries = 200)
    @SuppressWarnings("unchecked")
    void transfersCapClearsTableAndBumpsSafetyGeneration(
        @ForAll @IntRange(min = 1, max = 32) int extraEntries) throws Exception {
        MonitorIdentityGridCache.clearSession();
        try {
            Map<IGridStorage, GridIdentityState.Origin> transfers =
                (Map<IGridStorage, GridIdentityState.Origin>) field("TRANSFERS").get(null);
            int limit = field("TRANSFER_LIMIT").getInt(null);
            Field genField = field("safetyGeneration");
            Method putTransfer = MonitorIdentityGridCache.class.getDeclaredMethod(
                "putTransfer",
                IGridStorage.class,
                GridIdentityState.Origin.class);
            putTransfer.setAccessible(true);

            long gen0 = genField.getLong(null);
            IGridStorage[] keepAlive = new IGridStorage[limit + extraEntries];
            for (int i = 0; i < limit; i++) {
                keepAlive[i] = dummyStorage(i);
                putTransfer.invoke(null, keepAlive[i], new GridIdentityState.Origin(UUID.randomUUID()));
            }
            assertEquals(limit, transfers.size());
            assertEquals(gen0, genField.getLong(null));

            // Inserting past TRANSFER_LIMIT must clear TRANSFERS and bump safetyGeneration.
            for (int i = 0; i < extraEntries; i++) {
                keepAlive[limit + i] = dummyStorage(limit + i);
                putTransfer.invoke(null, keepAlive[limit + i], new GridIdentityState.Origin(UUID.randomUUID()));
            }
            assertTrue(genField.getLong(null) > gen0, "Overflowing TRANSFERS must advance safetyGeneration");
            assertTrue(transfers.size() <= extraEntries, "TRANSFERS must remain bounded after overflow");
        } finally {
            MonitorIdentityGridCache.clearSession();
        }
    }

    @Property(tries = 200)
    @SuppressWarnings("unchecked")
    void clearSessionInvalidatesObservedGenerationAndEmptiesMaps(
        @ForAll @IntRange(min = 1, max = 10) int entryCount) throws Exception {
        MonitorIdentityGridCache.clearSession();
        try {
            MonitorIdentityGridCache cache = new MonitorIdentityGridCache(dummyGrid());
            field("server").setBoolean(cache, true);
            GridIdentityState state = (GridIdentityState) field("state").get(cache);
            state.join(new GridIdentityState.Origin(UUID.randomUUID()));
            state.addNode();
            for (int i = 0; i < entryCount; i++) {
                cache.removeNode(dummyNode(), null);
            }
            Map<IGridNode, ?> removals = (Map<IGridNode, ?>) field("REMOVALS").get(null);
            assertEquals(entryCount, removals.size());

            MonitorIdentityGridCache.clearSession();
            assertEquals(0, removals.size());
            assertNull(cache.monitoringIdentity(), "Stale cache must not publish identity after clearSession()");
        } finally {
            MonitorIdentityGridCache.clearSession();
        }
    }
}
