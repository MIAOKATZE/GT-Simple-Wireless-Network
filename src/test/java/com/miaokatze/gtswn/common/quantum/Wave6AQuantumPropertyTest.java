// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.util.IReadOnlyCollection;

/**
 * Wave 6A property-based proofs for {@link QuantumControllerRegistry} {@code <= 0} generation pruning,
 * {@link QuantumIncorporationRegistry} local+anchor chunk-load wake, and {@code onWorldUnload} eviction.
 */
class Wave6AQuantumPropertyTest {

    @Property(tries = 200)
    @SuppressWarnings("unchecked")
    void decrementGenerationCountPrunesWhenRemainingZeroOrNegative(
        @ForAll @IntRange(min = 1, max = 10) int initialCount, @ForAll @IntRange(min = 1, max = 15) int delta)
        throws Exception {
        QuantumControllerRegistry registry = new QuantumControllerRegistry(QuantumControllerRegistry.DATA_NAME);
        String gen = "gen-" + initialCount + "-" + delta;

        Field countsField = QuantumControllerRegistry.class.getDeclaredField("generationCounts");
        countsField.setAccessible(true);
        Map<String, Integer> counts = (Map<String, Integer>) countsField.get(registry);

        Field anchorsField = QuantumControllerRegistry.class.getDeclaredField("canonicalAnchors");
        anchorsField.setAccessible(true);
        Map<String, Object> anchors = (Map<String, Object>) anchorsField.get(registry);

        Field suspendedField = QuantumControllerRegistry.class.getDeclaredField("suspendedGenerations");
        suspendedField.setAccessible(true);
        Set<String> suspended = (Set<String>) suspendedField.get(registry);

        Class<?> anchorClass = Class
            .forName("com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry$CanonicalAnchor");
        Constructor<?> anchorCtor = anchorClass.getDeclaredConstructor(long.class, String.class);
        anchorCtor.setAccessible(true);

        counts.put(gen, initialCount);
        anchors.put(gen, anchorCtor.newInstance(QuantumControllerRegistry.pack(0, 64, 0), gen));
        suspended.add(gen);

        Method decrement = QuantumControllerRegistry.class
            .getDeclaredMethod("decrementGenerationCount", String.class, int.class);
        decrement.setAccessible(true);
        decrement.invoke(registry, gen, delta);

        if (initialCount - delta <= 0) {
            assertFalse(counts.containsKey(gen), "generationCounts must prune <= 0 entries");
            assertFalse(anchors.containsKey(gen), "canonicalAnchors must prune <= 0 entries");
            assertFalse(suspended.contains(gen), "suspendedGenerations must prune <= 0 entries");
        } else {
            assertEquals(
                initialCount - delta,
                counts.get(gen)
                    .intValue());
            assertTrue(anchors.containsKey(gen));
        }
    }

    @Property(tries = 200)
    void localChunkLoadWakesOnlyDisconnectedEntriesInMatchingChunk(@ForAll @IntRange(min = -20, max = 20) int chunkX,
        @ForAll @IntRange(min = -20, max = 20) int chunkZ,
        @ForAll @LongRange(min = 100L, max = 1000L) long scheduledTick) throws Exception {
        QuantumIncorporationRegistry reg = new QuantumIncorporationRegistry("test_incorp_local");

        QuantumIncorporationRegistry.Entry target = new QuantumIncorporationRegistry.Entry();
        target.position = QuantumControllerRegistry.pack((chunkX << 4) + 3, 64, (chunkZ << 4) + 5);
        target.dim = 0;
        target.ax = 1000;
        target.ay = 64;
        target.az = 1000;
        reg.registerForTest(target);
        reg.scheduleForTest(target, scheduledTick);

        QuantumIncorporationRegistry.Entry other = new QuantumIncorporationRegistry.Entry();
        other.position = QuantumControllerRegistry.pack(((chunkX + 1) << 4) + 3, 64, (chunkZ << 4) + 5);
        other.dim = 0;
        other.ax = 1000;
        other.ay = 64;
        other.az = 1000;
        reg.registerForTest(other);
        reg.scheduleForTest(other, scheduledTick + 50);

        int woken = reg.wakeLocalChunk(chunkX, chunkZ);
        assertEquals(1, woken, "Only the entry in the loaded local chunk should wake");
        assertEquals(0L, reg.peekScheduledTick(), "Woken entry must reschedule immediately at tick 0");

        Field nextAttempt = QuantumIncorporationRegistry.Entry.class.getDeclaredField("nextAttempt");
        nextAttempt.setAccessible(true);
        assertEquals(0L, nextAttempt.getLong(target));
        assertEquals(scheduledTick + 50, nextAttempt.getLong(other));
    }

    @Property(tries = 200)
    void anchorChunkLoadWakesDisconnectedEntriesAndSkipsConnected(@ForAll @IntRange(min = -10, max = 10) int dim,
        @ForAll @IntRange(min = -20, max = 20) int anchorChunkX,
        @ForAll @IntRange(min = -20, max = 20) int anchorChunkZ, @ForAll boolean alreadyConnected) throws Exception {
        QuantumIncorporationRegistry reg = new QuantumIncorporationRegistry("test_incorp_anchor");

        QuantumIncorporationRegistry.Entry entry = new QuantumIncorporationRegistry.Entry();
        entry.position = QuantumControllerRegistry.pack(0, 64, 0);
        entry.dim = dim;
        entry.ax = (anchorChunkX << 4) + 7;
        entry.ay = 64;
        entry.az = (anchorChunkZ << 4) + 9;
        reg.registerForTest(entry);
        reg.scheduleForTest(entry, 500L);

        if (alreadyConnected) {
            IGrid grid = (IGrid) Proxy
                .newProxyInstance(IGrid.class.getClassLoader(), new Class<?>[] { IGrid.class }, (p, m, a) -> null);
            IGridConnection conn = (IGridConnection) Proxy.newProxyInstance(
                IGridConnection.class.getClassLoader(),
                new Class<?>[] { IGridConnection.class },
                (p, m, a) -> {
                    if ("equals".equals(m.getName())) return p == a[0];
                    if ("hashCode".equals(m.getName())) return System.identityHashCode(p);
                    return null;
                });
            IGridConnection billingConn = (IGridConnection) Proxy.newProxyInstance(
                IGridConnection.class.getClassLoader(),
                new Class<?>[] { IGridConnection.class },
                (p, m, a) -> {
                    if ("equals".equals(m.getName())) return p == a[0];
                    if ("hashCode".equals(m.getName())) return System.identityHashCode(p);
                    return null;
                });
            IGridNode localNode = mockNode(grid, Collections.singletonList(conn));
            IGridNode billingNode = mockNode(grid, Arrays.asList(conn, billingConn));
            IGridNode targetNode = mockNode(grid, Collections.singletonList(billingConn));
            setField(entry, "connection", conn);
            setField(entry, "billingConnection", billingConn);
            setField(entry, "local", localNode);
            setField(entry, "billingNode", billingNode);
            setField(entry, "target", targetNode);
        }

        int woken = reg.wakeAnchorChunk(dim, anchorChunkX, anchorChunkZ);
        if (alreadyConnected) {
            assertEquals(0, woken, "Connected entry must not be woken on anchor chunk load");
        } else {
            assertEquals(1, woken, "Disconnected entry must wake on anchor chunk load");
            assertEquals(0L, reg.peekScheduledTick());
        }
    }

    @Property(tries = 200)
    @SuppressWarnings("unchecked")
    void onWorldUnloadEvictsOnlyMatchingDimensionFromFullCache(@ForAll @IntRange(min = -5, max = 5) int unloadedDim,
        @ForAll @IntRange(min = 1, max = 5) int deltaDim) throws Exception {
        int keptDim = unloadedDim + deltaDim;
        QuantumNetworkData.clearCache();
        try {
            IGrid grid = (IGrid) Proxy
                .newProxyInstance(IGrid.class.getClassLoader(), new Class<?>[] { IGrid.class }, (p, m, a) -> null);
            Class<?> entryClass = Class.forName("com.miaokatze.gtswn.common.quantum.QuantumNetworkData$FullCacheEntry");
            Constructor<?> ctor = entryClass
                .getDeclaredConstructor(IGrid.class, long.class, long.class, long.class, QuantumNetworkData.class);
            ctor.setAccessible(true);

            Field cacheField = QuantumNetworkData.class.getDeclaredField("FULL_CACHE");
            cacheField.setAccessible(true);
            Map<AnchorKey, Object> cache = (Map<AnchorKey, Object>) cacheField.get(null);

            AnchorKey unloadedKey = new AnchorKey(unloadedDim, 0, 64, 0);
            AnchorKey keptKey = new AnchorKey(keptDim, 0, 64, 0);
            QuantumNetworkData data = new QuantumNetworkData();
            data.entries = Collections.emptyList();
            cache.put(unloadedKey, ctor.newInstance(grid, 1L, 1L, 1L, data));
            cache.put(keptKey, ctor.newInstance(grid, 1L, 1L, 1L, data));

            QuantumNetworkData.onWorldUnload(unloadedDim);
            assertNull(cache.get(unloadedKey), "Unloaded dimension must be evicted from FULL_CACHE");
            assertNotNull(cache.get(keptKey), "Other dimensions must remain cached");
        } finally {
            QuantumNetworkData.clearCache();
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass()
            .getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    @SuppressWarnings("unchecked")
    private static IGridNode mockNode(IGrid grid, java.util.List<IGridConnection> conns) {
        IReadOnlyCollection<IGridConnection> ro = (IReadOnlyCollection<IGridConnection>) Proxy.newProxyInstance(
            IReadOnlyCollection.class.getClassLoader(),
            new Class<?>[] { IReadOnlyCollection.class },
            (p, m, a) -> {
                switch (m.getName()) {
                    case "size":
                        return conns.size();
                    case "isEmpty":
                        return conns.isEmpty();
                    case "iterator":
                        return conns.iterator();
                    case "contains":
                        return conns.contains(a[0]);
                    default:
                        return null;
                }
            });
        return (IGridNode) Proxy
            .newProxyInstance(IGridNode.class.getClassLoader(), new Class<?>[] { IGridNode.class }, (p, m, a) -> {
                switch (m.getName()) {
                    case "getGrid":
                        return grid;
                    case "getConnections":
                        return ro;
                    default:
                        return null;
                }
            });
    }
}
