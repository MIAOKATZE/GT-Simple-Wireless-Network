// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import org.junit.Test;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.me.cache.CraftingGridCache;
import appeng.util.ReadOnlyCollection;

public class QuantumNodeBridgeRelayTest {

    @Test
    @SuppressWarnings("unchecked")
    public void worldUnloadDiscardsDeferredNodesByWorldIdentityWithoutChunkCallbacks() throws Exception {
        World oldWorld = QuantumControllerPlacementTest.world();
        World replacement = QuantumControllerPlacementTest.world();
        World otherDimension = QuantumControllerPlacementTest.world();
        otherDimension.provider.dimensionId = 7516;
        assertEquals(oldWorld.provider.dimensionId, replacement.provider.dimensionId);
        TileEntityNetworkQuantumNode abandoned = new TileEntityNetworkQuantumNode();
        TileEntityNetworkQuantumNode surviving = new TileEntityNetworkQuantumNode();
        TileEntityNetworkQuantumNode reloaded = new TileEntityNetworkQuantumNode();
        abandoned.setWorldObj(oldWorld);
        surviving.setWorldObj(otherDimension);
        reloaded.setWorldObj(replacement);
        Set<TileEntityNetworkQuantumNode> queue = (Set<TileEntityNetworkQuantumNode>) field("DEFERRED_BRIDGES")
            .get(null);
        queue.add(abandoned);
        queue.add(surviving);
        try {
            QuantumTileLifecycle.worldUnloading(oldWorld);
            assertFalse("A queued center from the unloaded world would still be run", queue.contains(abandoned));
            assertTrue("Another loaded dimension retains its own queued work", queue.contains(surviving));
            Method enqueue = TileEntityNetworkQuantumNode.class.getDeclaredMethod("enqueueDeferredBridge");
            enqueue.setAccessible(true);
            enqueue.invoke(abandoned);
            assertFalse(
                "Another unload listener cannot restore the old world's queued work",
                queue.contains(abandoned));
            enqueue.invoke(reloaded);
            assertTrue("A replacement World with the same dimension can queue work", queue.contains(reloaded));
        } finally {
            queue.remove(abandoned);
            queue.remove(surviving);
            queue.remove(reloaded);
            QuantumTileLifecycle.worldLoaded(oldWorld);
        }
    }

    @Test
    public void worldUnloadRetiresOnlyThatWorldsColorBindings() throws Exception {
        final int anchorDimension = 7517;
        final long anchor = QuantumControllerRegistry.pack(39, 68, -279);
        World oldWorld = QuantumControllerPlacementTest.world();
        World replacement = QuantumControllerPlacementTest.world();
        World survivingWorld = QuantumControllerPlacementTest.world();
        survivingWorld.provider.dimensionId = 7516;
        TileEntityNetworkQuantumNode oldNode = new TileEntityNetworkQuantumNode();
        TileEntityNetworkQuantumNode survivingNode = new TileEntityNetworkQuantumNode();
        TileEntityNetworkQuantumNode newNode = new TileEntityNetworkQuantumNode();
        assertEquals(oldWorld.provider.dimensionId, replacement.provider.dimensionId);
        assertEquals(oldNode.xCoord, newNode.xCoord);
        assertEquals(oldNode.yCoord, newNode.yCoord);
        assertEquals(oldNode.zCoord, newNode.zCoord);
        oldNode.setAnchor(anchorDimension, 39, 68, -279);
        survivingNode.setAnchor(anchorDimension, 39, 68, -279);
        newNode.setAnchor(anchorDimension, 39, 68, -279);
        oldNode.setWorldObj(oldWorld);
        survivingNode.setWorldObj(survivingWorld);
        newNode.setWorldObj(replacement);
        try {
            QuantumNetworkColorSync.track(oldNode);
            QuantumNetworkColorSync.track(survivingNode);
            assertEquals(
                Integer.valueOf(2),
                QuantumNetworkColorSync.bindingVotes(anchorDimension, Collections.singleton(anchor))
                    .get(anchor));
            QuantumTileLifecycle.worldUnloading(oldWorld);
            QuantumNetworkColorSync.track(oldNode);
            assertEquals(
                "The surviving cross-dimension binding is the only vote",
                Integer.valueOf(1),
                QuantumNetworkColorSync.bindingVotes(anchorDimension, Collections.singleton(anchor))
                    .get(anchor));
            QuantumNetworkColorSync.track(newNode);
            assertEquals(
                "The replacement world can register the same node coordinates",
                Integer.valueOf(2),
                QuantumNetworkColorSync.bindingVotes(anchorDimension, Collections.singleton(anchor))
                    .get(anchor));
        } finally {
            QuantumNetworkColorSync.untrack(oldNode);
            QuantumNetworkColorSync.untrack(survivingNode);
            QuantumNetworkColorSync.untrack(newNode);
            QuantumTileLifecycle.worldLoaded(oldWorld);
        }
    }

    @Test
    public void unloadingMultipleBridgesRestoresTheCallersNativeCraftingBatchOnFailure() throws Exception {
        TileEntity controller = QuantumControllerPlacementTest.controller(QuantumControllerPlacementTest.world(), 87);
        int dimension = controller.getWorldObj().provider.dimensionId;
        int initialDepth = CraftingDepth.current();
        List<Integer> observed = new ArrayList<>();
        List<TileEntityNetworkQuantumNode> nodes = new ArrayList<>();
        RuntimeException stop = new RuntimeException("fixture bridge failed");
        CraftingGridCache.pauseRebuilds();
        try {
            for (int i = 0; i < 2; i++) {
                TileEntityNetworkQuantumNode node = new TileEntityNetworkQuantumNode() {

                    @Override
                    public void detachUnloadingAnchor(TileEntity anchor) {
                        assertSame(controller, anchor);
                        observed.add(CraftingDepth.current());
                        if (observed.size() == 2) throw stop;
                    }
                };
                node.setAnchor(dimension, controller.xCoord, controller.yCoord, controller.zCoord);
                node.setWorldObj(controller.getWorldObj());
                nodes.add(node);
                QuantumNetworkColorSync.track(node);
            }
            try {
                QuantumTileLifecycle.unloaded(controller);
                fail("The bridge failure must reach the caller");
            } catch (RuntimeException error) {
                assertSame(stop, error);
            }
            assertEquals(java.util.Arrays.asList(initialDepth + 2, initialDepth + 2), observed);
            assertFalse(QuantumTileLifecycle.isUnloading(controller));
            assertEquals(initialDepth + 1, CraftingDepth.current());
        } finally {
            for (TileEntityNetworkQuantumNode node : nodes) QuantumNetworkColorSync.untrack(node);
            CraftingGridCache.unpauseRebuilds();
        }
        assertEquals(initialDepth, CraftingDepth.current());
    }

    private static final class CraftingDepth extends CraftingGridCache {

        private CraftingDepth() {
            super(null);
        }

        private static int current() {
            return pauseRebuilds;
        }
    }

    @Test
    public void relayAddsNeitherIdleDemandNorChannelDemandAndMustBeOwnedByTheActualNode() throws Exception {
        TileEntityNetworkQuantumNode owner = new TileEntityNetworkQuantumNode();
        QuantumNodeBridgeRelay relay = new QuantumNodeBridgeRelay(owner, null);
        assertEquals(0, relay.getIdlePowerUsage(), 0);
        assertEquals(EnumSet.of(GridFlags.DENSE_CAPACITY), relay.getFlags());
        assertFalse(relay.isWorldAccessible());
        assertTrue(
            relay.getConnectableSides()
                .isEmpty());
        assertNull(relay.getMachineRepresentation());
        IGridNode endpoint = endpoint(new ArrayList<>(), new AtomicInteger());
        relay.attach(endpoint);
        assertFalse(relay.isOwned());
        field("bridgeRelayNode").set(owner, endpoint);
        assertTrue(relay.isOwned());
    }

    @Test
    public void dequantizationDestroysBothEdgesAndRelayOnceWhileKeepingTheAnchor() throws Exception {
        TileEntityNetworkQuantumNode owner = new TileEntityNetworkQuantumNode();
        owner.setAnchor(7, 11, 64, 33);
        List<IGridConnection> localEdges = new ArrayList<>(), relayEdges = new ArrayList<>(),
            targetEdges = new ArrayList<>();
        AtomicInteger localDestroyed = new AtomicInteger(), targetDestroyed = new AtomicInteger(),
            relayDestroyed = new AtomicInteger();
        IGridNode local = endpoint(localEdges, new AtomicInteger()), relay = endpoint(relayEdges, relayDestroyed),
            target = endpoint(targetEdges, new AtomicInteger());
        IGridConnection localEdge = edge(local, relay, localEdges, relayEdges, localDestroyed),
            targetEdge = edge(relay, target, relayEdges, targetEdges, targetDestroyed);
        field("connection").set(owner, localEdge);
        field("anchorConnection").set(owner, targetEdge);
        field("bridgeRelayNode").set(owner, relay);
        field("bridgeTargetNode").set(owner, target);
        owner.disconnectFromDequantizedAnchor();
        owner.disconnectFromDequantizedAnchor();
        owner.invalidate();
        owner.onChunkUnload();
        assertEquals(1, localDestroyed.get());
        assertEquals(1, targetDestroyed.get());
        assertEquals(1, relayDestroyed.get());
        assertTrue(localEdges.isEmpty());
        assertTrue(relayEdges.isEmpty());
        assertTrue(targetEdges.isEmpty());
        assertNull(field("connection").get(owner));
        assertNull(field("anchorConnection").get(owner));
        assertNull(field("bridgeRelayNode").get(owner));
        assertEquals(7, owner.getAnchorDim());
        assertEquals(11, owner.getAnchorX());
    }

    @Test
    public void nativeRelayOwnsTheSplitBeforeEitherBridgeEdgeIsManuallyDestroyed() throws Exception {
        TileEntityNetworkQuantumNode owner = new TileEntityNetworkQuantumNode();
        List<IGridConnection> localEdges = new ArrayList<>(), relayEdges = new ArrayList<>(),
            targetEdges = new ArrayList<>();
        AtomicInteger localDestroyed = new AtomicInteger(), targetDestroyed = new AtomicInteger(),
            relayDestroyed = new AtomicInteger();
        IGridNode local = endpoint(localEdges, new AtomicInteger()),
            target = endpoint(targetEdges, new AtomicInteger());
        IGridNode relay = (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> {
                if (method.getName()
                    .equals("getConnections")) return new ReadOnlyCollection<>(relayEdges);
                if (method.getName()
                    .equals("destroy")) {
                    relayDestroyed.incrementAndGet();
                    assertEquals(
                        "Native teardown must see both original edges before selecting retained pivots",
                        2,
                        relayEdges.size());
                    // Match native connection insertion order: anchor first, local second.
                    while (!relayEdges.isEmpty()) relayEdges.get(0)
                        .destroy();
                }
                return null;
            });
        IGridConnection targetEdge = edge(relay, target, relayEdges, targetEdges, targetDestroyed),
            localEdge = edge(local, relay, localEdges, relayEdges, localDestroyed);
        field("connection").set(owner, localEdge);
        field("anchorConnection").set(owner, targetEdge);
        field("bridgeRelayNode").set(owner, relay);
        field("bridgeTargetNode").set(owner, target);

        owner.invalidate();
        owner.onChunkUnload();
        owner.disconnectFromDequantizedAnchor();

        assertEquals(1, relayDestroyed.get());
        assertEquals(1, targetDestroyed.get());
        assertEquals(1, localDestroyed.get());
        assertTrue(localEdges.isEmpty());
        assertTrue(relayEdges.isEmpty());
        assertTrue(targetEdges.isEmpty());
        assertNull(field("connection").get(owner));
        assertNull(field("anchorConnection").get(owner));
        assertNull(field("bridgeRelayNode").get(owner));
        assertNull(field("bridgeTargetNode").get(owner));
    }

    private static Field field(String name) throws Exception {
        Field field = TileEntityNetworkQuantumNode.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    @Test
    public void earlyUnloadKeepsAdoptedPhysicalConnectionAndBinding() throws Exception {
        TileEntityNetworkQuantumNode owner = new TileEntityNetworkQuantumNode();
        owner.setAnchor(7, 11, 64, 33);
        List<IGridConnection> localEdges = new ArrayList<>(), targetEdges = new ArrayList<>();
        AtomicInteger destroyed = new AtomicInteger();
        IGridConnection physical = edge(
            endpoint(localEdges, new AtomicInteger()),
            endpoint(targetEdges, new AtomicInteger()),
            localEdges,
            targetEdges,
            destroyed);
        field("connection").set(owner, physical);
        owner.nativeHostUnloading();
        owner.nativeHostUnloading();
        owner.nativeHostLoaded();
        assertSame(physical, field("connection").get(owner));
        assertEquals(0, destroyed.get());
        assertEquals(1, localEdges.size());
        assertEquals(1, targetEdges.size());
        assertEquals(7, owner.getAnchorDim());
        assertEquals(11, owner.getAnchorX());
    }

    @Test
    public void earlyUnloadDetachesOnlyOwnedRelayAndIsIdempotent() throws Exception {
        TileEntityNetworkQuantumNode owner = new TileEntityNetworkQuantumNode();
        owner.setAnchor(7, 11, 64, 33);
        List<IGridConnection> localEdges = new ArrayList<>(), relayEdges = new ArrayList<>(),
            targetEdges = new ArrayList<>(), externalEdges = new ArrayList<>();
        AtomicInteger localDestroyed = new AtomicInteger(), targetDestroyed = new AtomicInteger(),
            relayDestroyed = new AtomicInteger(), physicalDestroyed = new AtomicInteger();
        IGridNode local = endpoint(localEdges, new AtomicInteger()), relay = endpoint(relayEdges, relayDestroyed),
            target = endpoint(targetEdges, new AtomicInteger());
        IGridConnection physical = edge(
            local,
            endpoint(externalEdges, new AtomicInteger()),
            localEdges,
            externalEdges,
            physicalDestroyed);
        field("connection").set(owner, edge(local, relay, localEdges, relayEdges, localDestroyed));
        field("anchorConnection").set(owner, edge(relay, target, relayEdges, targetEdges, targetDestroyed));
        field("bridgeRelayNode").set(owner, relay);
        field("bridgeTargetNode").set(owner, target);
        owner.detachUnloadingAnchor(new TileEntity());
        assertEquals(0, relayDestroyed.get());
        owner.nativeHostUnloading();
        owner.nativeHostUnloading();
        assertEquals(1, relayDestroyed.get());
        assertEquals(1, localDestroyed.get());
        assertEquals(1, targetDestroyed.get());
        assertEquals(0, physicalDestroyed.get());
        assertSame(physical, localEdges.get(0));
        assertTrue(relayEdges.isEmpty());
        assertTrue(targetEdges.isEmpty());
        assertEquals(7, owner.getAnchorDim());
        assertEquals(11, owner.getAnchorX());
    }

    private static IGridNode endpoint(List<IGridConnection> edges, AtomicInteger destroyed) {
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> {
                if (method.getName()
                    .equals("getConnections")) return new ReadOnlyCollection<>(edges);
                if (method.getName()
                    .equals("destroy")) destroyed.incrementAndGet();
                return null;
            });
    }

    private static IGridConnection edge(IGridNode first, IGridNode second, List<IGridConnection> firstEdges,
        List<IGridConnection> secondEdges, AtomicInteger destroyed) {
        IGridConnection edge = (IGridConnection) Proxy.newProxyInstance(
            IGridConnection.class.getClassLoader(),
            new Class<?>[] { IGridConnection.class },
            (proxy, method, args) -> {
                if (method.getName()
                    .equals("a")) return first;
                if (method.getName()
                    .equals("b")) return second;
                if (method.getName()
                    .equals("equals")) return proxy == args[0];
                if (method.getName()
                    .equals("hashCode")) return System.identityHashCode(proxy);
                if (method.getName()
                    .equals("destroy")) {
                    destroyed.incrementAndGet();
                    firstEdges.remove(proxy);
                    secondEdges.remove(proxy);
                }
                return null;
            });
        firstEdges.add(edge);
        secondEdges.add(edge);
        return edge;
    }
}
