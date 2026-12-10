// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ObjectIntIdentityMap;
import net.minecraft.util.RegistryNamespaced;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.mixins.ae2.QuantumIncorporationGridNodeMixin;

import appeng.api.exceptions.SecurityConnectionException;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.util.DimensionalCoord;
import appeng.me.GridConnection;
import appeng.parts.AEBasePart;
import appeng.parts.CableBusContainer;
import appeng.tile.networking.TileCableBus;
import appeng.util.ReadOnlyCollection;
import sun.misc.Unsafe;

/**
 * D1 property-based invariants for quantum topology cold recovery, legacy migration rollback,
 * physical connection non-destructiveness, cross-dimension late-load independence, and pre-save cleanup.
 *
 * Anchored to historical bug commits: 6c69230, 9bb069d, cbae909, 23b0f08, 2b445ca.
 */
public class QuantumTopologyColdRecoveryPropertyTest {

    private static final Item IDENTITY_ITEM = new Item();
    private static final Item DROP_ITEM = new Item();
    private static volatile boolean itemsRegistered;

    private static synchronized void ensureItemsRegistered() throws Exception {
        if (itemsRegistered) return;
        for (Field field : RegistryNamespaced.class.getDeclaredFields()) {
            if (field.getType() == ObjectIntIdentityMap.class) {
                field.setAccessible(true);
                ObjectIntIdentityMap ids = (ObjectIntIdentityMap) field.get(Item.itemRegistry);
                if (ids.func_148747_b(IDENTITY_ITEM) < 0) ids.func_148746_a(IDENTITY_ITEM, 31281);
                if (ids.func_148747_b(DROP_ITEM) < 0) ids.func_148746_a(DROP_ITEM, 31282);
                itemsRegistered = true;
                return;
            }
        }
        throw new AssertionError("Missing vanilla item ID map");
    }

    static final class MigrationHop {

        final int sourceIndex;
        final int targetIndex;
        final boolean paired;
        final long fromKey;
        final long toKey;

        MigrationHop(int sourceIndex, int targetIndex, boolean paired, long fromKey, long toKey) {
            this.sourceIndex = sourceIndex;
            this.targetIndex = targetIndex;
            this.paired = paired;
            this.fromKey = fromKey;
            this.toKey = toKey;
        }
    }

    @Provide
    Arbitrary<List<MigrationHop>> migrationHops() {
        Arbitrary<Integer> idx = Arbitraries.integers()
            .between(0, 4);
        Arbitrary<Boolean> paired = Arbitraries.of(true, false);
        Arbitrary<Long> keys = Arbitraries.longs()
            .between(1L, 100_000L);
        Arbitrary<MigrationHop> hop = idx.flatMap(
            s -> idx.flatMap(t -> paired.flatMap(p -> keys.flatMap(fk -> keys.map(tk -> new MigrationHop(s, t, p, fk, tk))))));
        return hop.list()
            .ofMinSize(1)
            .ofMaxSize(12);
    }

    // -------------------------------------------------------------------------
    // Invariant 1 (6c69230): Legacy migration rollback & zero lost side-parts
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void migrationJournalRoundTripsAndConvergesWithoutRedirectLoops(
        @ForAll @IntRange(min = -4, max = 4) int dimension,
        @ForAll("migrationHops") List<MigrationHop> hops,
        @ForAll @IntRange(min = 0, max = 4) int startIndex,
        @ForAll @IntRange(min = 0, max = 14) int initialCursor,
        @ForAll boolean initiallyPaired) {
        QuantumMigrationJournal journal = new QuantumMigrationJournal("prop_d1_journal");
        AnchorKey[] anchors = new AnchorKey[5];
        long[] packed = new long[5];
        for (int i = 0; i < anchors.length; i++) {
            int x = i * 17 - 34;
            int y = 64 + i;
            int z = -i * 13;
            anchors[i] = new AnchorKey(dimension, x, y, z);
            packed[i] = QuantumControllerRegistry.pack(x, y, z);
        }

        String currentGen = "gen-0";
        long seq = 0;
        for (int i = 0; i < hops.size(); i++) {
            MigrationHop hop = hops.get(i);
            String nextGen = "gen-" + (i + 1);
            Set<Long> members = Collections.singleton(packed[hop.sourceIndex]);
            if (hop.paired) {
                seq = journal.appendClusterMigration(
                    dimension,
                    members,
                    anchors[hop.targetIndex],
                    nextGen,
                    Long.toString(hop.fromKey),
                    Long.toString(hop.toKey));
            } else {
                seq = journal.appendClusterMigration(dimension, members, anchors[hop.targetIndex], nextGen);
            }
            assertEquals(i + 1L, seq, "migration sequence must increment strictly by 1");
            currentGen = nextGen;
        }
        assertEquals(hops.size(), journal.currentSequence());

        String startKey = initiallyPaired ? Long.toString(hops.get(0).fromKey) : "";
        QuantumMigrationJournal.Resolution before = journal
            .resolve(anchors[startIndex], initialCursor, currentGen, startKey);
        assertEquals(
            Math.max((long) initialCursor, journal.currentSequence()),
            before.sequence,
            "cursor must advance monotonically to at least currentSequence");
        if (!initiallyPaired) {
            assertEquals("", before.encryptionKey, "unpaired item must never acquire a fabricated pairing key");
        }

        NBTTagCompound tag = new NBTTagCompound();
        journal.writeToNBT(tag);
        QuantumMigrationJournal reloaded = new QuantumMigrationJournal("prop_d1_journal_reloaded");
        reloaded.readFromNBT(tag);
        assertEquals(journal.currentSequence(), reloaded.currentSequence());

        QuantumMigrationJournal.Resolution after = reloaded
            .resolve(anchors[startIndex], initialCursor, currentGen, startKey);
        assertEquals(before.anchor, after.anchor, "NBT round-trip must preserve resolved anchor");
        assertEquals(before.sequence, after.sequence, "NBT round-trip must preserve resolved sequence");
        assertEquals(before.generation, after.generation, "NBT round-trip must preserve resolved generation");
        assertEquals(before.encryptionKey, after.encryptionKey, "NBT round-trip must preserve resolved key");

        // Idempotency: re-resolving from the returned cursor must be a no-op.
        QuantumMigrationJournal.Resolution idempotent = reloaded
            .resolve(after.anchor, after.sequence, after.generation, after.encryptionKey);
        assertEquals(after.anchor, idempotent.anchor);
        assertEquals(after.sequence, idempotent.sequence);
        assertEquals(after.generation, idempotent.generation);
        assertEquals(after.encryptionKey, idempotent.encryptionKey);
    }

    @Property(tries = 200)
    void legacyMigrationBuildRollbackAndDeferredSidePartPersistenceLoseZeroParts(
        @ForAll @IntRange(min = -3, max = 3) int anchorDim,
        @ForAll @IntRange(min = -512, max = 512) int anchorX,
        @ForAll @IntRange(min = 1, max = 250) int anchorY,
        @ForAll @IntRange(min = -512, max = 512) int anchorZ,
        @ForAll @IntRange(min = 0, max = 6) int dropCount,
        @ForAll @IntRange(min = 0, max = 2) int installOutcome,
        @ForAll boolean rollbackThrows,
        @ForAll ForgeDirection partSide,
        @ForAll boolean nodeAlreadyCreated,
        @ForAll boolean destinationAlreadyHasTag,
        @ForAll @IntRange(min = 1, max = 9999) int proxyKey) throws Exception {
        ensureItemsRegistered();

        // 1a. QuantumLegacyNodeMigration.buildNativeData preserves all binding fields and recoveredPartDrops.
        NBTTagCompound legacy = new NBTTagCompound();
        legacy.setInteger("x", anchorX + 1);
        legacy.setInteger("y", anchorY);
        legacy.setInteger("z", anchorZ - 1);
        legacy.setInteger("anchorDim", anchorDim);
        legacy.setInteger("anchorX", anchorX);
        legacy.setInteger("anchorY", anchorY);
        legacy.setInteger("anchorZ", anchorZ);
        legacy.setString("anchorGeneration", "gen-" + proxyKey);
        legacy.setLong("lastAppliedMigration", proxyKey);
        legacy.setString("placerUUID", "00000000-0000-0000-0000-000000000001");
        legacy.setString("placerName", "Tester");
        legacy.setInteger("color", proxyKey & 15);
        NBTTagCompound nativeProxy = new NBTTagCompound();
        nativeProxy.setInteger("p", 7);
        nativeProxy.setLong("k", proxyKey);
        nativeProxy.setLong("g", proxyKey + 1L);
        legacy.setTag("proxy", nativeProxy);
        NBTTagList drops = new NBTTagList();
        for (int i = 0; i < dropCount; i++) {
            NBTTagCompound stackTag = new NBTTagCompound();
            new ItemStack(DROP_ITEM, i + 1, 0).writeToNBT(stackTag);
            drops.appendTag(stackTag);
        }
        if (dropCount > 0) legacy.setTag("recoveredPartDrops", drops);

        NBTTagCompound built = QuantumLegacyNodeMigration.buildNativeData(legacy, new ItemStack(IDENTITY_ITEM, 1, 0));
        NBTTagCompound extra = built.getCompoundTag("extra:6");
        assertEquals(anchorDim, extra.getInteger("anchorDim"));
        assertEquals(anchorX, extra.getInteger("anchorX"));
        assertEquals(anchorY, extra.getInteger("anchorY"));
        assertEquals(anchorZ, extra.getInteger("anchorZ"));
        assertEquals("gen-" + proxyKey, extra.getString("anchorGeneration"));
        assertEquals(proxyKey, extra.getLong("lastAppliedMigration"));
        assertEquals(nativeProxy, extra.getCompoundTag("part"));
        assertEquals(dropCount, extra.getTagList("recoveredPartDrops", 10).tagCount());
        assertTrue(built.hasKey("def:6", 10));

        // 1b. QuantumBusReplacement.installPrepared rollback contract.
        AtomicInteger restoreCalls = new AtomicInteger();
        RuntimeException primaryError = new RuntimeException("install-failed");
        RuntimeException secondaryError = new RuntimeException("restore-failed");
        QuantumBusReplacement.Placement placement = new QuantumBusReplacement.Placement() {

            @Override
            public boolean install() {
                if (installOutcome == 0) return true;
                if (installOutcome == 1) return false;
                throw primaryError;
            }

            @Override
            public void restore() {
                restoreCalls.incrementAndGet();
                if (rollbackThrows) throw secondaryError;
            }
        };
        if (installOutcome == 0) {
            assertTrue(QuantumBusReplacement.installPrepared(placement));
            assertEquals(0, restoreCalls.get(), "successful install must never call restore");
        } else if (installOutcome == 1) {
            if (rollbackThrows) {
                RuntimeException thrown = assertThrows(
                    RuntimeException.class,
                    () -> QuantumBusReplacement.installPrepared(placement));
                assertSame(secondaryError, thrown);
            } else {
                assertFalse(QuantumBusReplacement.installPrepared(placement));
            }
            assertEquals(1, restoreCalls.get(), "rejected install must call restore exactly once");
        } else {
            RuntimeException thrown = assertThrows(
                RuntimeException.class,
                () -> QuantumBusReplacement.installPrepared(placement));
            assertSame(primaryError, thrown);
            assertEquals(1, restoreCalls.get(), "throwing install must call restore exactly once");
            if (rollbackThrows) {
                assertEquals(1, thrown.getSuppressed().length);
                assertSame(secondaryError, thrown.getSuppressed()[0]);
            } else {
                assertEquals(0, thrown.getSuppressed().length);
            }
        }

        // 1c. QuantumSidePartProxyPersistence.writeDeferred retains deferred proxy iff eligible.
        TileCableBus bus = new TileCableBus();
        QuantumNodePart centerPart = (QuantumNodePart) allocate(QuantumNodePart.class);
        SidePartStub sidePart = (SidePartStub) allocate(SidePartStub.class);
        CableBusContainer container = new CableBusContainer(bus) {

            @Override
            public IPart getPart(ForgeDirection side) {
                if (side == ForgeDirection.UNKNOWN) return centerPart;
                return side == partSide ? sidePart : null;
            }
        };
        sidePart.stubSide = partSide;
        sidePart.stubHost = container;
        NBTTagCompound pending = new NBTTagCompound();
        NBTTagCompound deferred = new NBTTagCompound();
        deferred.setLong("k", proxyKey);
        pending.setTag("proxy", deferred);
        NBTTagCompound destination = new NBTTagCompound();
        NBTTagCompound preexisting = new NBTTagCompound();
        preexisting.setLong("k", -1L);
        if (destinationAlreadyHasTag) destination.setTag("proxy", preexisting);

        IGridNode liveNode = nodeAlreadyCreated ? emptyGridNode(null, null, 1) : null;
        QuantumSidePartProxyPersistence.writeDeferred(sidePart, liveNode, "proxy", pending, destination);

        boolean shouldWrite = !nodeAlreadyCreated && !destinationAlreadyHasTag && partSide != ForgeDirection.UNKNOWN;
        if (shouldWrite) {
            assertEquals(deferred, destination.getCompoundTag("proxy"));
            assertTrue(destination.getCompoundTag("proxy") != deferred, "must copy NBT rather than alias");
        } else if (destinationAlreadyHasTag) {
            assertEquals(preexisting, destination.getCompoundTag("proxy"), "must never overwrite existing tag");
        } else {
            assertFalse(destination.hasKey("proxy"), "ineligible state must not write deferred proxy");
        }
    }

    // -------------------------------------------------------------------------
    // Invariant 2 (9bb069d): Cold-recovery auth convergence & no duplicate auth storms
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void coldRecoveryDenialCacheConvergesWithoutDuplicateAuthStorms(
        @ForAll @IntRange(min = 1, max = 12) int sameTickRetries,
        @ForAll @IntRange(min = 1, max = 4) int existingMembers,
        @ForAll @IntRange(min = 0, max = 2) int invalidationMode,
        @ForAll @IntRange(min = 1, max = 500) int baseTick) throws Exception {
        Map<String, QuantumSharedBridgeHub> hubs = sharedHubsMap();
        String generation = "prop-cold-storm-" + baseTick + "-" + existingMembers;
        World world = QuantumControllerPlacementTest.world();
        world.provider.dimensionId = 7601;
        AnchorKey anchorKey = new AnchorKey(7601, 10, 64, 20);
        QuantumSharedColdAdmission.Anchor coldAnchor = new QuantumSharedColdAdmission.Anchor(anchorKey, null);

        try (ServerClock clock = new ServerClock()) {
            clock.tick(baseTick);
            resetSharedColdBudgets();

            QuantumSharedBridgeHub hub = allocateHub(generation, anchorKey, new DimensionalCoord(world, 10, 64, 20));
            IGridNode hubNode = emptyGridNode(hub, emptyGrid(), 1);
            field(QuantumSharedBridgeHub.class, "node").set(hub, hubNode);
            hubs.put(generation, hub);

            Map<TileEntityNetworkQuantumNode, QuantumSharedBridgeHub.Branch> members = hubMembers(hub);
            for (int i = 0; i < existingMembers; i++) {
                TileEntityNetworkQuantumNode memberOwner = new TileEntityNetworkQuantumNode();
                memberOwner.setAnchor(7601, 10, 64, 20);
                setGeneration(memberOwner, generation);
                memberOwner.setWorldObj(world);
                IGridNode memberCenter = emptyGridNode(memberOwner, emptyGrid(), 1);
                List<IGridConnection> edgesA = new ArrayList<>();
                List<IGridConnection> edgesB = new ArrayList<>();
                IGridConnection edge = mockEdge(memberCenter, hubNode, edgesA, edgesB, new AtomicInteger());
                members.put(memberOwner, allocateBranch(hub, memberOwner, memberCenter, edge));
            }

            // Simulate the hub having already recorded a member-proof denial for (baseTick, topology, policy).
            long topology = QuantumSecurityTopology.current();
            long policy = QuantumPolicyEpoch.current();
            field(QuantumSharedBridgeHub.class, "rejectedMemberTick").setLong(hub, baseTick);
            field(QuantumSharedBridgeHub.class, "rejectedMemberTopology").setLong(hub, topology);
            field(QuantumSharedBridgeHub.class, "rejectedMemberPolicy").setLong(hub, policy);

            AtomicInteger budgetChecks = new AtomicInteger();
            TileEntityNetworkQuantumNode challenger = new TileEntityNetworkQuantumNode() {

                @Override
                public DimensionalCoord sharedHubLoadedCarrierLocation(IGridNode center, World excludedWorld) {
                    return new DimensionalCoord(world, 12, 64, 20);
                }

                @Override
                public boolean canCheckSharedColdMembers() {
                    budgetChecks.incrementAndGet();
                    return true;
                }
            };
            challenger.setAnchor(7601, 10, 64, 20);
            setGeneration(challenger, generation);
            challenger.setWorldObj(world);
            IGridNode challengerCenter = emptyGridNode(challenger, emptyGrid(), 1);

            // Within the same (tick, topology, policy), all retries must short-circuit before budget/auth checks.
            for (int i = 0; i < sameTickRetries; i++) {
                assertNull(
                    QuantumSharedBridgeHub.joinDormant(challenger, challengerCenter, coldAnchor),
                    "cached same-tick denial must short-circuit without re-running member auth");
            }
            assertEquals(
                0,
                budgetChecks.get(),
                "no duplicate member-auth budget checks may fire during same-tick/same-epoch retries");

            // Invalidating tick, topology epoch, or policy epoch must lift the cache and allow a fresh check.
            if (invalidationMode == 0) {
                clock.tick(baseTick + 1);
            } else if (invalidationMode == 1) {
                QuantumSecurityTopology.changed();
            } else {
                QuantumPolicyEpoch.changed();
            }
            assertNull(QuantumSharedBridgeHub.joinDormant(challenger, challengerCenter, coldAnchor));
            assertEquals(
                1,
                budgetChecks.get(),
                "advancing tick, topology, or policy epoch must invalidate the cached denial");
        } finally {
            hubs.remove(generation);
            clearSharedHubStaticState();
            resetSharedColdBudgets();
        }
    }

    // -------------------------------------------------------------------------
    // Invariant 3 (cbae909): Cold rejection non-destructiveness on native cables
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void coldRejectionOnlySkipsExactMatchingDiscoveryAndNeverDestroysNativeCables(
        @ForAll ForgeDirection discoveryFace,
        @ForAll ForgeDirection exceptionFace,
        @ForAll @IntRange(min = 0, max = 3) int mismatchMode,
        @ForAll boolean firstIsQuantumCenter,
        @ForAll boolean secondIsQuantumCenter) throws Exception {
        clearSharedHubStaticState();
        try {
            IGridNode peer = firstIsQuantumCenter ? quantumCenterNode() : ordinaryNode();
            IGridNode source = secondIsQuantumCenter ? quantumCenterNode() : ordinaryNode();
            IGridNode stranger = ordinaryNode();

            // Adjacent quantum-center blocking is symmetric and true iff both are quantum centers.
            boolean expectedBlock = firstIsQuantumCenter && secondIsQuantumCenter;
            assertEquals(expectedBlock, QuantumPhysicalConnection.blocksAdjacentCenters(peer, source));
            assertEquals(expectedBlock, QuantumPhysicalConnection.blocksAdjacentCenters(source, peer));

            // Ordinary native cables with no active cold graph are never blocked by cold merge policy.
            IGridNode gridPeer = emptyGridNode(peer.getMachine(), emptyGrid(), 1);
            IGridNode gridSource = emptyGridNode(source.getMachine(), emptyGrid(), 2);
            assertTrue(
                QuantumSharedBridgeHub.permitsColdNativeMerge(gridPeer, gridSource),
                "ordinary native cables must not be blocked when no cold graph is active");

            // ColdMergeDenied only suppresses destruction for the exact (peer, source, face) triple on native cables.
            IGridNode cablePeer = ordinaryNode();
            IGridNode cableSource = ordinaryNode();
            SecurityConnectionException failure;
            boolean expectSwallowed = false;
            if (mismatchMode == 0) {
                failure = new QuantumPhysicalConnection.ColdMergeDenied(cablePeer, cableSource, exceptionFace);
                expectSwallowed = (exceptionFace == discoveryFace);
            } else if (mismatchMode == 1) {
                failure = new QuantumPhysicalConnection.ColdMergeDenied(stranger, cableSource, discoveryFace);
            } else if (mismatchMode == 2) {
                failure = new QuantumPhysicalConnection.ColdMergeDenied(cablePeer, stranger, discoveryFace);
            } else {
                failure = new SecurityConnectionException();
            }

            if (expectSwallowed) {
                assertNull(
                    invokeDiscover(cablePeer, cableSource, discoveryFace, failedWith(failure)),
                    "exact ColdMergeDenied must return null without breaking the native machine/cable");
            } else {
                InvocationTargetException thrown = assertThrows(
                    InvocationTargetException.class,
                    () -> invokeDiscover(cablePeer, cableSource, discoveryFace, failedWith(failure)));
                assertSame(failure, thrown.getCause(), "non-matching security failure must propagate unchanged");
            }
        } finally {
            clearSharedHubStaticState();
        }
    }

    // -------------------------------------------------------------------------
    // Invariant 4 (23b0f08): Cross-dimension late-load order independence
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void crossDimensionLateLoadAndRelayResidencyAreOrderIndependent(
        @ForAll @IntRange(min = 10001, max = 10099) int anchorDim,
        @ForAll @IntRange(min = 2, max = 5) int remoteDimCount,
        @ForAll @IntRange(min = 0, max = 4) int unloadOrderSeed,
        @ForAll @IntRange(min = -200, max = 200) int anchorX,
        @ForAll @IntRange(min = 10, max = 200) int anchorY,
        @ForAll @IntRange(min = -200, max = 200) int anchorZ) throws Exception {
        // 4a. Unloaded anchor dimension always makes waitForAnchor hold regardless of remote dimension order.
        assertNull(DimensionManager.getWorld(anchorDim), "synthetic anchor dimension must not be mounted");
        for (int i = 0; i < remoteDimCount; i++) {
            TileEntityNetworkQuantumNode remote = new TileEntityNetworkQuantumNode();
            remote.setAnchor(anchorDim, anchorX, anchorY, anchorZ);
            setGeneration(remote, "gen-late-" + anchorDim);
            assertTrue(
                QuantumSharedColdAdmission.waitForAnchor(remote),
                "node bound to an unmounted anchor dimension must wait for anchor regardless of load order");

            // QuantumNodeBridgeRelay contract: zero idle power, DENSE_CAPACITY, non-world-accessible, clean break.
            World remoteWorld = QuantumControllerPlacementTest.world();
            remoteWorld.provider.dimensionId = anchorDim + 100 + i;
            QuantumNodeBridgeRelay relay = new QuantumNodeBridgeRelay(
                remote,
                new DimensionalCoord(remoteWorld, i, 64, 0));
            assertEquals(0.0, relay.getIdlePowerUsage());
            assertEquals(EnumSet.of(GridFlags.DENSE_CAPACITY), relay.getFlags());
            assertFalse(relay.isWorldAccessible());
            assertTrue(relay.getConnectableSides().isEmpty());
            IGridNode relayNode = emptyGridNode(relay, null, 1);
            relay.attach(relayNode);
            assertFalse(relay.isOwned());
            field(TileEntityNetworkQuantumNode.class, "bridgeRelayNode").set(remote, relayNode);
            assertTrue(relay.isOwned());
            relay.securityBreak();
            assertNull(relay.getGridNode(ForgeDirection.UNKNOWN));
            assertFalse(relay.isOwned());
        }

        // 4b. QuantumSharedHubResidency handoff across arbitrary dimension unload permutations.
        List<World> worlds = new ArrayList<>();
        List<IGridNode> carriers = new ArrayList<>();
        for (int i = 0; i < remoteDimCount; i++) {
            World w = QuantumControllerPlacementTest.world();
            w.provider.dimensionId = anchorDim + 200 + i;
            worlds.add(w);
            carriers.add(emptyGridNode(null, null, 1));
        }

        int initialIdx = unloadOrderSeed % remoteDimCount;
        QuantumSharedHubResidency residency = new QuantumSharedHubResidency(
            new DimensionalCoord(worlds.get(initialIdx), 0, 64, 0));
        residency.moveTo(carriers.get(initialIdx), new DimensionalCoord(worlds.get(initialIdx), 0, 64, 0));
        assertTrue(residency.hasCarrier());
        assertTrue(residency.livesIn(worlds.get(initialIdx)));

        Set<Integer> unloaded = new HashSet<>();
        for (int step = 0; step < remoteDimCount; step++) {
            int unloadIdx = (unloadOrderSeed + step) % remoteDimCount;
            World unloading = worlds.get(unloadIdx);
            unloaded.add(unloadIdx);
            if (residency.livesIn(unloading)) {
                int survivor = -1;
                for (int j = 0; j < remoteDimCount; j++) {
                    if (!unloaded.contains(j)) {
                        survivor = j;
                        break;
                    }
                }
                if (survivor >= 0) {
                    residency.moveTo(
                        carriers.get(survivor),
                        new DimensionalCoord(worlds.get(survivor), survivor, 64, 0));
                    assertTrue(residency.hasCarrier());
                    assertFalse(residency.livesIn(unloading));
                    assertTrue(residency.livesIn(worlds.get(survivor)));
                } else {
                    residency.forgetCarrier();
                    assertFalse(residency.hasCarrier());
                }
            }
        }
        residency.clear();
        assertFalse(residency.hasCarrier());
        assertNull(residency.location());
    }

    // -------------------------------------------------------------------------
    // Invariant 5 (2b445ca): Pre-save / world-unload shared-relay cleanup idempotency
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void preSaveAndWorldUnloadCleanupAreIdempotentWithZeroDanglingSharedHubs(
        @ForAll @IntRange(min = 1, max = 5) int hubCount,
        @ForAll @IntRange(min = 1, max = 3) int dimCount,
        @ForAll @IntRange(min = 1, max = 3) int branchesPerHub,
        @ForAll @IntRange(min = 1, max = 3) int clearRepetitions,
        @ForAll boolean unloadWorldsBeforeClear) throws Exception {
        clearSharedHubStaticState();
        Map<String, QuantumSharedBridgeHub> hubs = sharedHubsMap();
        Map<TileEntity, QuantumSharedBridgeHub> targets = sharedTargetsMap();
        Set<QuantumSharedBridgeHub> cold = sharedColdSet();
        Set<QuantumSharedBridgeHub> coldReview = sharedColdReviewSet();

        List<QuantumControllerPlacementTest.FixtureWorld> worlds = new ArrayList<>();
        for (int d = 0; d < dimCount; d++) {
            QuantumControllerPlacementTest.FixtureWorld w = QuantumControllerPlacementTest.world();
            w.provider.dimensionId = 7800 + d;
            worlds.add(w);
        }

        try {
            for (int h = 0; h < hubCount; h++) {
                String gen = "prop-cleanup-" + h;
                QuantumControllerPlacementTest.FixtureWorld anchorWorld = worlds.get(h % dimCount);
                AnchorKey key = new AnchorKey(anchorWorld.provider.dimensionId, h * 10, 64, 0);
                QuantumSharedBridgeHub hub = allocateHub(gen, key, new DimensionalCoord(anchorWorld, h * 10, 64, 0));
                IGrid sharedGrid = emptyGrid();
                List<IGridConnection> hubEdges = new ArrayList<>();
                AtomicInteger hubNodeDestroyed = new AtomicInteger();
                IGridNode hubNode = trackingGridNode(hub, sharedGrid, hubEdges, hubNodeDestroyed);
                field(QuantumSharedBridgeHub.class, "node").set(hub, hubNode);
                hubs.put(gen, hub);
                cold.add(hub);
                coldReview.add(hub);

                // Optional controller uplink registered in TARGETS.
                TileEntity controller = QuantumControllerPlacementTest.controller(anchorWorld, h * 10);
                List<IGridConnection> ctrlEdges = new ArrayList<>();
                IGridNode ctrlNode = trackingGridNode(controller, sharedGrid, ctrlEdges, new AtomicInteger());
                IGridConnection uplink = mockEdge(hubNode, ctrlNode, hubEdges, ctrlEdges, new AtomicInteger());
                field(QuantumSharedBridgeHub.class, "target").set(hub, ctrlNode);
                field(QuantumSharedBridgeHub.class, "uplink").set(hub, uplink);
                targets.put(controller, hub);

                Map<TileEntityNetworkQuantumNode, QuantumSharedBridgeHub.Branch> members = hubMembers(hub);
                for (int b = 0; b < branchesPerHub; b++) {
                    World branchWorld = worlds.get((h + b) % dimCount);
                    List<IGridConnection> centerEdges = new ArrayList<>();
                    final QuantumSharedBridgeHub.Branch[] holder = new QuantumSharedBridgeHub.Branch[1];
                    TileEntityNetworkQuantumNode owner = new TileEntityNetworkQuantumNode() {

                        @Override
                        public void sharedBridgeWithdraw(QuantumSecurityFailure reason) {
                            if (holder[0] != null) holder[0].leave();
                        }
                    };
                    owner.setAnchor(anchorWorld.provider.dimensionId, h * 10, 64, 0);
                    setGeneration(owner, gen);
                    owner.setWorldObj(branchWorld);
                    IGridNode center = trackingGridNode(owner, sharedGrid, centerEdges, new AtomicInteger());
                    IGridConnection edge = mockEdge(center, hubNode, centerEdges, hubEdges, new AtomicInteger());
                    QuantumSharedBridgeHub.Branch branch = allocateBranch(hub, owner, center, edge);
                    holder[0] = branch;
                    members.put(owner, branch);
                }
            }

            if (unloadWorldsBeforeClear) {
                for (World w : worlds) {
                    QuantumSharedBridgeHub.worldUnloading(w);
                    // Second unload of the same world must be idempotent.
                    QuantumSharedBridgeHub.worldUnloading(w);
                }
            }

            for (int r = 0; r < clearRepetitions; r++) {
                QuantumSharedBridgeHub.clearRuntime();
                assertTrue(hubs.isEmpty(), "HUBS must be empty after pre-save clearRuntime");
                assertTrue(targets.isEmpty(), "TARGETS must be empty after pre-save clearRuntime");
                assertTrue(cold.isEmpty(), "COLD must be empty after pre-save clearRuntime");
                assertTrue(coldReview.isEmpty(), "COLD_REVIEW must be empty after pre-save clearRuntime");
            }
        } finally {
            clearSharedHubStaticState();
            for (World w : worlds) QuantumTileLifecycle.worldLoaded(w);
        }
    }

    // -------------------------------------------------------------------------
    // Pure-Java reflection & mock helpers (zero MC world boot)
    // -------------------------------------------------------------------------

    private static final class SidePartStub extends AEBasePart {

        ForgeDirection stubSide;
        CableBusContainer stubHost;

        private SidePartStub() {
            super(null);
        }

        @Override
        public ForgeDirection getSide() {
            return stubSide;
        }

        @Override
        public appeng.api.parts.IPartHost getHost() {
            return stubHost;
        }
    }

    private static final class ServerClock implements AutoCloseable {

        final Field singleton;
        final Object previous;
        final MinecraftServer server;

        ServerClock() throws Exception {
            Field found = null;
            for (Field candidate : MinecraftServer.class.getDeclaredFields()) {
                if (Modifier.isStatic(candidate.getModifiers()) && candidate.getType() == MinecraftServer.class) {
                    candidate.setAccessible(true);
                    found = candidate;
                }
            }
            assertNotNull(found);
            singleton = found;
            previous = singleton.get(null);
            server = (MinecraftServer) allocate(DedicatedServer.class);
            singleton.set(null, server);
        }

        void tick(int tick) throws Exception {
            field(MinecraftServer.class, "tickCounter").setInt(server, tick);
        }

        @Override
        public void close() throws Exception {
            singleton.set(null, previous);
        }
    }

    private static Object invokeDiscover(IGridNode peer, IGridNode source, ForgeDirection face,
        Operation<GridConnection> original) throws Exception {
        Method method = QuantumIncorporationGridNodeMixin.class.getDeclaredMethod(
            "gtswn$discoverWithoutBreakingMachine",
            IGridNode.class,
            IGridNode.class,
            ForgeDirection.class,
            Operation.class);
        method.setAccessible(true);
        return method.invoke(new QuantumIncorporationGridNodeMixin() {}, peer, source, face, original);
    }

    private static Operation<GridConnection> failedWith(SecurityConnectionException failure) {
        return args -> throwChecked(failure);
    }

    @SuppressWarnings("unchecked")
    private static <E extends Exception> GridConnection throwChecked(Exception failure) throws E {
        throw (E) failure;
    }

    private static IGridNode ordinaryNode() {
        IGridHost host = (IGridHost) Proxy.newProxyInstance(
            IGridHost.class.getClassLoader(),
            new Class<?>[] { IGridHost.class },
            (proxy, method, args) -> null);
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> "getMachine".equals(method.getName()) ? host : null);
    }

    private static IGridNode quantumCenterNode() {
        TileEntityNetworkQuantumNode host = new TileEntityNetworkQuantumNode();
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> "getMachine".equals(method.getName()) ? host : null);
    }

    private static IGridNode emptyGridNode(Object machine, IGrid grid, int playerId) {
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getMachine":
                        return machine;
                    case "getGrid":
                        return grid;
                    case "getPlayerID":
                        return playerId;
                    case "getConnections":
                        return new ReadOnlyCollection<>(Collections.emptyList());
                    case "destroy":
                        return null;
                    default:
                        return null;
                }
            });
    }

    private static IGridNode trackingGridNode(Object machine, IGrid grid, List<IGridConnection> edges,
        AtomicInteger destroyed) {
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getMachine":
                        return machine;
                    case "getGrid":
                        return grid;
                    case "getPlayerID":
                        return 1;
                    case "getConnections":
                        return new ReadOnlyCollection<>(new ArrayList<>(edges));
                    case "destroy":
                        destroyed.incrementAndGet();
                        edges.clear();
                        return null;
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "equals":
                        return proxy == args[0];
                    default:
                        return null;
                }
            });
    }

    private static IGridConnection mockEdge(IGridNode a, IGridNode b, List<IGridConnection> aEdges,
        List<IGridConnection> bEdges, AtomicInteger destroyed) {
        IGridConnection edge = (IGridConnection) Proxy.newProxyInstance(
            IGridConnection.class.getClassLoader(),
            new Class<?>[] { IGridConnection.class },
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "a":
                        return a;
                    case "b":
                        return b;
                    case "getOtherSide":
                        return args[0] == a ? b : a;
                    case "hasDirection":
                        return false;
                    case "destroy":
                        destroyed.incrementAndGet();
                        aEdges.remove(proxy);
                        bEdges.remove(proxy);
                        return null;
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "equals":
                        return proxy == args[0];
                    default:
                        return null;
                }
            });
        aEdges.add(edge);
        bEdges.add(edge);
        return edge;
    }

    private static IGrid emptyGrid() {
        return (IGrid) Proxy.newProxyInstance(
            IGrid.class.getClassLoader(),
            new Class<?>[] { IGrid.class },
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getMachinesClasses":
                        return Collections.emptySet();
                    case "getMachines":
                        return new ReadOnlyCollection<>(Collections.emptyList());
                    case "isEmpty":
                        return true;
                    default:
                        return null;
                }
            });
    }

    private static QuantumSharedBridgeHub allocateHub(String generation, AnchorKey key, DimensionalCoord location)
        throws Exception {
        QuantumSharedBridgeHub hub = (QuantumSharedBridgeHub) allocate(QuantumSharedBridgeHub.class);
        field(QuantumSharedBridgeHub.class, "generation").set(hub, generation);
        field(QuantumSharedBridgeHub.class, "key").set(hub, key);
        field(QuantumSharedBridgeHub.class, "residency").set(hub, new QuantumSharedHubResidency(location));
        field(QuantumSharedBridgeHub.class, "members").set(hub, new java.util.IdentityHashMap<>());
        field(QuantumSharedBridgeHub.class, "rejectedMemberTick").setLong(hub, Long.MIN_VALUE);
        return hub;
    }

    private static QuantumSharedBridgeHub.Branch allocateBranch(QuantumSharedBridgeHub hub,
        TileEntityNetworkQuantumNode owner, IGridNode center, IGridConnection edge) throws Exception {
        Constructor<QuantumSharedBridgeHub.Branch> ctor = QuantumSharedBridgeHub.Branch.class.getDeclaredConstructor(
            QuantumSharedBridgeHub.class,
            TileEntityNetworkQuantumNode.class,
            IGridNode.class,
            IGridConnection.class);
        ctor.setAccessible(true);
        return ctor.newInstance(hub, owner, center, edge);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, QuantumSharedBridgeHub> sharedHubsMap() throws Exception {
        return (Map<String, QuantumSharedBridgeHub>) field(QuantumSharedBridgeHub.class, "HUBS").get(null);
    }

    @SuppressWarnings("unchecked")
    private static Map<TileEntity, QuantumSharedBridgeHub> sharedTargetsMap() throws Exception {
        return (Map<TileEntity, QuantumSharedBridgeHub>) field(QuantumSharedBridgeHub.class, "TARGETS").get(null);
    }

    @SuppressWarnings("unchecked")
    private static Set<QuantumSharedBridgeHub> sharedColdSet() throws Exception {
        return (Set<QuantumSharedBridgeHub>) field(QuantumSharedBridgeHub.class, "COLD").get(null);
    }

    @SuppressWarnings("unchecked")
    private static Set<QuantumSharedBridgeHub> sharedColdReviewSet() throws Exception {
        return (Set<QuantumSharedBridgeHub>) field(QuantumSharedBridgeHub.class, "COLD_REVIEW").get(null);
    }

    @SuppressWarnings("unchecked")
    private static Map<TileEntityNetworkQuantumNode, QuantumSharedBridgeHub.Branch> hubMembers(
        QuantumSharedBridgeHub hub) throws Exception {
        return (Map<TileEntityNetworkQuantumNode, QuantumSharedBridgeHub.Branch>) field(
            QuantumSharedBridgeHub.class,
            "members").get(hub);
    }

    private static void clearSharedHubStaticState() throws Exception {
        sharedHubsMap().clear();
        sharedTargetsMap().clear();
        sharedColdSet().clear();
        sharedColdReviewSet().clear();
        field(QuantumSharedBridgeHub.class, "clearingRuntime").setBoolean(null, false);
    }

    private static void resetSharedColdBudgets() throws Exception {
        for (String name : new String[] { "sharedColdBudgetTick", "sharedColdMemberProofTick" }) {
            try {
                field(TileEntityNetworkQuantumNode.class, name).setLong(null, Long.MIN_VALUE);
            } catch (NoSuchFieldException ignored) {}
        }
    }

    private static void setGeneration(TileEntityNetworkQuantumNode node, String generation) throws Exception {
        field(TileEntityNetworkQuantumNode.class, "anchorGeneration").set(node, generation);
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object allocate(Class<?> type) throws Exception {
        Field f = Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        Unsafe unsafe = (Unsafe) f.get(null);
        return unsafe.allocateInstance(type);
    }
}
