// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.LongHashMap;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraft.world.storage.ISaveHandler;
import net.minecraft.world.storage.MapStorage;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode.OfflineReason;

import appeng.api.exceptions.SecurityConnectionException;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.util.AECableType;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.parts.AEBasePart;
import appeng.parts.CableBusContainer;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.util.ReadOnlyCollection;

public class QuantumMaintenanceRetryTest {

    @Test
    @SuppressWarnings("unchecked")
    public void retryWindowSkipsEvenLoadedAnchorsAndTheirNativeAuthorizationInputs() throws Exception {
        int dimension = 37175;
        Map<Integer, WorldServer> worlds = (Map<Integer, WorldServer>) field(DimensionManager.class, "worlds")
            .get(null);
        FixtureWorld world = (FixtureWorld) allocate(FixtureWorld.class);
        world.tile = new Device();
        MapStorage storage = new MapStorage(null);
        storage.setData(QuantumControllerRegistry.DATA_NAME, new QuantumControllerRegistry("unused") {

            @Override
            public boolean isSuspendedAnchor(long position, String generation) {
                throw new AssertionError("Retry window must precede anchor and permission resolution");
            }
        });
        field(net.minecraft.world.World.class, "perWorldStorage").set(world, storage);
        field(net.minecraft.world.World.class, "provider").set(world, new WorldProviderSurface());
        WorldServer previous = worlds.put(dimension, world);
        try {
            QuantumIncorporationRegistry registry = new QuantumIncorporationRegistry("retry-fixture");
            QuantumIncorporationRegistry.Entry entry = new QuantumIncorporationRegistry.Entry();
            entry.dim = dimension;
            field(entry.getClass(), "nextAttempt").setLong(entry, 100);
            Method maintain = method(
                QuantumIncorporationRegistry.class,
                "maintain",
                net.minecraft.world.World.class,
                QuantumIncorporationRegistry.Entry.class);
            for (int tick = 0; tick < 100; tick++) {
                world.tick = tick;
                field(entry.getClass(), "lastIsolation").setLong(entry, tick);
                maintain.invoke(registry, world, entry);
            }
            assertEquals(0, ((Device) world.tile).nodeReads);
        } finally {
            if (previous == null) worlds.remove(dimension);
            else worlds.put(dimension, previous);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void suspendedSameGenerationBindingsRetryNaturallyAfterResumingEvenAtMaximumBackoff() throws Exception {
        int dimension = 37176;
        Map<Integer, WorldServer> worlds = (Map<Integer, WorldServer>) field(DimensionManager.class, "worlds")
            .get(null);
        FixtureWorld anchor = (FixtureWorld) allocate(FixtureWorld.class);
        FixtureWorld local = (FixtureWorld) allocate(FixtureWorld.class);
        Device device = new Device();
        device.rejectReads = false;
        local.tile = device;
        TargetController target = (TargetController) allocate(TargetController.class);
        anchor.tile = target;
        boolean[] suspended = { true };
        QuantumControllerRegistry controllers = new QuantumControllerRegistry("resume-controller-fixture") {

            @Override
            public boolean isSuspendedAnchor(long position, String generation) {
                assertEquals("same-generation", generation);
                return suspended[0];
            }
        };
        MapStorage storage = new MapStorage(null);
        storage.setData(QuantumControllerRegistry.DATA_NAME, controllers);
        field(net.minecraft.world.World.class, "perWorldStorage").set(anchor, storage);
        WorldProviderSurface provider = new WorldProviderSurface();
        provider.dimensionId = dimension;
        field(net.minecraft.world.World.class, "provider").set(anchor, provider);
        WorldServer previous = worlds.put(dimension, anchor);
        try (ServerClock clock = new ServerClock()) {
            QuantumIncorporationRegistry registry = new QuantumIncorporationRegistry("resume-fixture");
            QuantumIncorporationRegistry.Entry entry = new QuantumIncorporationRegistry.Entry();
            entry.dim = dimension;
            entry.anchorGeneration = "same-generation";
            field(entry.getClass(), "block").set(entry, "fixture-block");
            field(entry.getClass(), "tileClass").set(entry, Device.class.getName());
            field(entry.getClass(), "identity").set(entry, "same-incorporation");
            field(entry.getClass(), "owner").set(entry, "same-owner");
            ((Map<Long, QuantumIncorporationRegistry.Entry>) field(registry.getClass(), "entries").get(registry))
                .put(entry.position, entry);
            method(registry.getClass(), "index", entry.getClass()).invoke(registry, entry);
            field(entry.getClass(), "normalizedRegistry").set(entry, controllers);
            field(entry.getClass(), "normalizedRevision").setLong(entry, controllers.getRevision());
            field(entry.getClass(), "normalizedKey").set(entry, method(entry.getClass(), "anchorKey").invoke(entry));
            field(entry.getClass(), "normalizedGeneration").set(entry, entry.anchorGeneration);
            field(entry.getClass(), "normalizedValid").setBoolean(entry, true);
            NBTTagCompound before = new NBTTagCompound();
            registry.writeToNBT(before);
            registry.controllerSuspended(dimension, Collections.singleton(0L));
            Method maintain = method(
                registry.getClass(),
                "maintain",
                net.minecraft.world.World.class,
                entry.getClass());
            for (int tick : new int[] { 0, 20, 60, 140, 300 }) {
                local.tick = tick;
                field(entry.getClass(), "lastIsolation").setLong(entry, tick);
                maintain.invoke(registry, local, entry);
            }
            assertEquals(500, field(entry.getClass(), "nextAttempt").getLong(entry));
            assertEquals(200, field(entry.getClass(), "backoff").getInt(entry));
            suspended[0] = false;
            for (int tick = 301; tick <= 500; tick++) {
                local.tick = tick;
                clock.tick(tick);
                field(entry.getClass(), "lastIsolation").setLong(entry, tick);
                maintain.invoke(registry, local, entry);
            }
            assertEquals(1, target.nodeReads);
            assertTrue(device.nodeReads > 0);
            assertSame(
                entry,
                registry.snapshot()
                    .iterator()
                    .next());
            NBTTagCompound after = new NBTTagCompound();
            registry.writeToNBT(after);
            assertEquals(before, after);
        } finally {
            if (previous == null) worlds.remove(dimension);
            else worlds.put(dimension, previous);
        }
    }

    @Test
    public void disconnectedEntriesWaitBeforeNativeGettersAndDoNotSpendBudgetOnMissingAnchors() throws Exception {
        FixtureWorld world = (FixtureWorld) allocate(FixtureWorld.class);
        Device tile = new Device();
        world.tile = tile;
        QuantumIncorporationRegistry registry = new QuantumIncorporationRegistry("retry-fixture");
        Method maintain = method(
            QuantumIncorporationRegistry.class,
            "maintain",
            net.minecraft.world.World.class,
            QuantumIncorporationRegistry.Entry.class);
        int previousBudget = field(QuantumIncorporationRegistry.class, "connectionsThisTick").getInt(null);
        field(QuantumIncorporationRegistry.class, "connectionsThisTick").setInt(null, 0);
        try {
            for (int index = 0; index < 6; index++) {
                QuantumIncorporationRegistry.Entry entry = new QuantumIncorporationRegistry.Entry();
                entry.position = QuantumControllerRegistry.pack(index, 64, 0);
                entry.dim = 2_147_483_000;
                field(entry.getClass(), "nextAttempt").setLong(entry, 100);
                for (int tick = 0; tick < 100; tick++) {
                    world.tick = tick;
                    // Isolation has its own existing 20t schedule; this assertion targets bridge retries.
                    field(entry.getClass(), "lastIsolation").setLong(entry, tick);
                    maintain.invoke(registry, world, entry);
                }
                world.tick = 100;
                field(entry.getClass(), "lastIsolation").setLong(entry, 100);
                maintain.invoke(registry, world, entry);
                assertEquals(120, field(entry.getClass(), "nextAttempt").getLong(entry));
                assertEquals(40, field(entry.getClass(), "backoff").getInt(entry));
            }
            assertEquals(0, tile.nodeReads);
            assertEquals(0, field(QuantumIncorporationRegistry.class, "connectionsThisTick").getInt(null));
        } finally {
            field(QuantumIncorporationRegistry.class, "connectionsThisTick").setInt(null, previousBudget);
        }
    }

    @Test
    public void failedPartConnectionUsesTwentyToTwoHundredTickBackoff() throws Exception {
        try (ServerClock clock = new ServerClock()) {
            PartsFixture fixture = new PartsFixture();
            int[] reads = fixture.add(ForgeDirection.DOWN);
            for (int tick = 0; tick <= 500; tick++) fixture.tick(clock, tick);
            assertEquals("Attempts at 0, 20, 60, 140, 300 and 500 only", 6, reads[0]);
        }
    }

    @Test
    public void sixFailingFacesMakeProgressUnderTheSharedTwoAttemptBudget() throws Exception {
        try (ServerClock clock = new ServerClock()) {
            PartsFixture fixture = new PartsFixture();
            ArrayList<int[]> reads = new ArrayList<>();
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) reads.add(fixture.add(side));
            int previous = 0;
            for (int tick = 0; tick < 3; tick++) {
                fixture.tick(clock, tick);
                int total = 0;
                for (int[] count : reads) total += count[0];
                assertEquals(2, total - previous);
                previous = total;
            }
            for (int[] count : reads) assertEquals(1, count[0]);
            for (int tick = 3; tick < 20; tick++) fixture.tick(clock, tick);
            for (int[] count : reads) assertEquals(1, count[0]);
        }
    }

    @Test
    public void replacingPartOrCoreBypassesTheOldIdentitiesRetryWindow() throws Exception {
        try (ServerClock clock = new ServerClock()) {
            PartsFixture fixture = new PartsFixture();
            int[] old = fixture.add(ForgeDirection.DOWN);
            fixture.tick(clock, 0);
            int[] replacement = fixture.add(ForgeDirection.DOWN);
            fixture.tick(clock, 1);
            assertEquals(1, old[0]);
            assertEquals(1, replacement[0]);
            fixture.core = node();
            field(AENetworkProxy.class, "node").set(fixture.proxy, fixture.core);
            fixture.tick(clock, 2);
            assertEquals(2, replacement[0]);
        }
    }

    @Test
    public void explicitFirstBindingAttemptsAtTheNextDrainForEveryPlacementPhase() throws Exception {
        try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
            int x = 0;
            for (boolean late : new boolean[] { false, true }) {
                for (boolean afterDrain : new boolean[] { false, true }) {
                    // Consecutive x coordinates visit all 20 maintenance phases because gcd(31, 20) is 1.
                    for (int phase = 0; phase < 20; phase++, x++) {
                        int placedAt = 100 + x * 100;
                        joins.tick(clock, placedAt);
                        if (afterDrain) TileEntityNetworkQuantumNode.retryDeferredBridges();
                        QuantumNodePart part = joins.activate(joins.local, x, late);
                        part.activateBoundGrid();
                        assertTrue(joins.attempts.isEmpty());
                        int firstDrain = placedAt + (afterDrain ? 1 : 0);
                        joins.tick(clock, firstDrain);
                        int anchorReads = joins.anchor.tileReads;
                        TileEntityNetworkQuantumNode.retryDeferredBridges();
                        assertEquals("First drain for x=" + x, Collections.singletonList(x), joins.attempts);
                        assertEquals(anchorReads + 1, joins.anchor.tileReads);
                        assertEquals(
                            OfflineReason.NO_PERMISSION,
                            part.quantumNode()
                                .getOfflineReason());
                        assertFalse(
                            part.quantumNode()
                                .isLinked());

                        part.activateBoundGrid();
                        part.tickingRequest(part.getGridNode(), 20);
                        TileEntityNetworkQuantumNode.retryDeferredBridges();
                        joins.tick(clock, firstDrain + 20);
                        part.tickingRequest(part.getGridNode(), 20);
                        assertEquals(
                            "The rejection retains a 40-tick retry window",
                            Collections.singletonList(x),
                            joins.attempts);
                        assertEquals(anchorReads + 1, joins.anchor.tileReads);
                        joins.tick(clock, firstDrain + 40);
                        part.tickingRequest(part.getGridNode(), 20);
                        assertEquals(Arrays.asList(x, x), joins.attempts);
                        joins.attempts.clear();
                    }
                }
            }
        }
    }

    @Test
    public void freshBindingToAnAbsentAnchorKeepsTheOrdinarySchedule() throws Exception {
        try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
            joins.worlds.remove(NativeJoins.ANCHOR_DIM);
            joins.tick(clock, 100);
            QuantumNodePart placed = joins.activate(joins.local, 1, true);
            TileEntityNetworkQuantumNode node = placed.quantumNode();
            OfflineReason initialReason = node.getOfflineReason();
            assertFalse(joins.deferred.contains(node));
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            assertEquals(initialReason, node.getOfflineReason());

            joins.worlds.put(NativeJoins.ANCHOR_DIM, joins.anchor);
            joins.tick(clock, 120);
            placed.tickingRequest(placed.getGridNode(), 20);
            assertTrue(joins.attempts.isEmpty());
            joins.tick(clock, 140);
            placed.tickingRequest(placed.getGridNode(), 20);
            assertEquals(Collections.singletonList(1), joins.attempts);
        }
    }

    @Test
    public void savedNativeBindingCanUseTheLiveAclAtTheFirstAeCallbackWhenItsAnchorLoadsLater() throws Exception {
        try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
            NBTTagCompound saved = joins.savedBinding();
            joins.worlds.remove(NativeJoins.ANCHOR_DIM);
            joins.tick(clock, 100);
            QuantumNodePart loaded = joins.load(joins.local, 1, saved);
            TileEntityNetworkQuantumNode node = loaded.quantumNode();
            OfflineReason initialReason = node.getOfflineReason();
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            assertTrue(node.sharedColdPending());
            assertTrue(joins.attempts.isEmpty());

            joins.tick(clock, 117);
            joins.worlds.put(NativeJoins.ANCHOR_DIM, joins.anchor);
            joins.tick(clock, 120);
            loaded.tickingRequest(loaded.getGridNode(), 20);
            loaded.tickingRequest(loaded.getGridNode(), 20);
            assertTrue(joins.attempts.isEmpty());
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            assertEquals(Collections.singletonList(1), joins.attempts);
            assertEquals(initialReason, node.getOfflineReason());
            assertFalse(node.isLinked());
            assertEquals(42L, node.sharedColdReceipt());

            joins.tick(clock, 140);
            loaded.tickingRequest(loaded.getGridNode(), 20);
            assertEquals(Arrays.asList(1, 1), joins.attempts);
            assertEquals(OfflineReason.NO_PERMISSION, node.getOfflineReason());
            joins.tick(clock, 160);
            loaded.tickingRequest(loaded.getGridNode(), 20);
            assertEquals(Arrays.asList(1, 1), joins.attempts);
            joins.tick(clock, 180);
            loaded.tickingRequest(loaded.getGridNode(), 20);
            assertEquals(Arrays.asList(1, 1, 1), joins.attempts);
        }
    }

    @Test
    public void absentStartupProxyOrProviderLeavesTheOrdinaryColdRetryWindow() throws Exception {
        for (boolean missingProvider : new boolean[] { false, true }) {
            try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
                joins.tick(clock, 100);
                QuantumNodePart loaded = joins.load(joins.local, 1, joins.savedBinding());
                TileEntityNetworkQuantumNode node = loaded.quantumNode();
                OfflineReason initialReason = node.getOfflineReason();
                AENetworkProxy anchorProxy = ((IGridProxyable) joins.anchor.tiles.get(0)).getProxy();
                if (missingProvider) joins.denial = QuantumSecurityFailure.NO_PROVIDER;
                else field(AENetworkProxy.class, "isReady").setBoolean(anchorProxy, false);

                joins.tick(clock, 120);
                loaded.tickingRequest(loaded.getGridNode(), 20);
                TileEntityNetworkQuantumNode.retryDeferredBridges();
                assertEquals(missingProvider ? Collections.singletonList(1) : Collections.emptyList(), joins.attempts);
                assertEquals(initialReason, node.getOfflineReason());
                assertEquals(20, field(TileEntityNetworkQuantumNode.class, "reconnectBackoff").getInt(node));
                assertEquals(42L, node.sharedColdReceipt());

                joins.attempts.clear();
                joins.denial = QuantumSecurityFailure.BUILD_REQUIRED;
                field(AENetworkProxy.class, "isReady").setBoolean(anchorProxy, true);
                joins.tick(clock, 121);
                TileEntityNetworkQuantumNode.retryDeferredBridges();
                assertTrue(joins.attempts.isEmpty());
                joins.tick(clock, 140);
                loaded.tickingRequest(loaded.getGridNode(), 20);
                assertEquals(Collections.singletonList(1), joins.attempts);
            }
        }
    }

    @Test
    public void earlyNativeJoinFailureAfterAuthorizationKeepsTheOrdinaryColdRetryWindow() throws Exception {
        try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
            joins.tick(clock, 100);
            QuantumNodePart loaded = joins.load(joins.local, 1, joins.savedBinding());
            TileEntityNetworkQuantumNode node = loaded.quantumNode();
            OfflineReason initialReason = node.getOfflineReason();
            TileEntity controller = joins.anchor.tiles.get(0);
            joins.denial = QuantumSecurityFailure.NONE;
            joins.afterAuthorization = () -> joins.anchor.tiles.remove(0);

            joins.tick(clock, 120);
            loaded.tickingRequest(loaded.getGridNode(), 20);
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            assertEquals(Collections.singletonList(1), joins.attempts);
            assertEquals(initialReason, node.getOfflineReason());
            assertFalse(node.isLinked());
            assertEquals(42L, node.sharedColdReceipt());

            joins.anchor.tiles.put(0, controller);
            joins.denial = QuantumSecurityFailure.BUILD_REQUIRED;
            joins.tick(clock, 140);
            loaded.tickingRequest(loaded.getGridNode(), 20);
            assertEquals(Arrays.asList(1, 1), joins.attempts);
        }
    }

    @Test
    public void aPendingMigrationDisqualifiesTheEarlyAttemptToTheOldAnchor() throws Exception {
        try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
            joins.tick(clock, 100);
            QuantumNodePart loaded = joins.load(joins.local, 1, joins.savedBinding());
            long target = QuantumControllerRegistry.pack(16, 64, 0);
            String targetGeneration = QuantumControllerRegistry.get(joins.anchor)
                .canonicalAnchor(target).generation;
            QuantumMigrationJournal.get(joins.local)
                .append(
                    NativeJoins.ANCHOR_DIM,
                    Collections.singleton(QuantumControllerRegistry.pack(0, 64, 0)),
                    new AnchorKey(NativeJoins.ANCHOR_DIM, 16, 64, 0),
                    joins.generation,
                    targetGeneration);

            joins.tick(clock, 120);
            loaded.tickingRequest(loaded.getGridNode(), 20);
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            assertTrue(joins.attempts.isEmpty());
            assertEquals(
                0,
                loaded.quantumNode()
                    .getAnchorX());

            joins.tick(clock, 140);
            loaded.tickingRequest(loaded.getGridNode(), 20);
            assertTrue(joins.attempts.isEmpty());
            assertEquals(
                16,
                loaded.quantumNode()
                    .getAnchorX());
        }
    }

    @Test
    public void dormantSavedBindingCannotUseTheEarlyOpportunityOrAccelerateGrafts() throws Exception {
        try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
            joins.anchor.theChunkProviderServer.loadedChunkHashMap.remove(0L);
            joins.tick(clock, 100);
            QuantumNodePart dormant = joins.load(joins.local, 2, joins.savedBinding());
            assertTrue(
                dormant.quantumNode()
                    .sharedColdPending());
            assertFalse(joins.deferred.contains(dormant.quantumNode()));
            int anchorReads = joins.anchor.tileReads;
            for (int pulse = 120; pulse <= 200; pulse += 20) {
                joins.tick(clock, pulse);
                dormant.tickingRequest(dormant.getGridNode(), 20);
                TileEntityNetworkQuantumNode.retryDeferredBridges();
            }
            assertTrue(joins.attempts.isEmpty());
            assertEquals(anchorReads, joins.anchor.tileReads);
            assertEquals(
                20,
                field(TileEntityNetworkQuantumNode.class, "reconnectBackoff").getInt(dormant.quantumNode()));
            assertEquals(
                42L,
                dormant.quantumNode()
                    .sharedColdReceipt());
        }
    }

    @Test
    public void optionalColdChecksUseAtMostTheSlotsLeftAfterFreshPlacements() throws Exception {
        try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
            NBTTagCompound saved = joins.savedBinding();
            joins.tick(clock, 100);
            QuantumNodePart first = joins.load(joins.local, 1, saved);
            QuantumNodePart second = joins.load(joins.other, 2, saved);
            QuantumNodePart third = joins.load(joins.local, 3, saved);

            joins.tick(clock, 120);
            joins.denial = QuantumSecurityFailure.NO_PROVIDER;
            for (QuantumNodePart part : Arrays.asList(first, second, third))
                part.tickingRequest(part.getGridNode(), 20);
            joins.activate(joins.local, 4, false);
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            assertEquals(Arrays.asList(4, 1), joins.attempts);
            assertEquals(1, field(TileEntityNetworkQuantumNode.class, "connectsThisTick").getInt(null));

            joins.attempts.clear();
            joins.tick(clock, 121);
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            assertTrue(joins.attempts.isEmpty());
            joins.tick(clock, 140);
            for (QuantumNodePart part : Arrays.asList(first, second, third))
                part.tickingRequest(part.getGridNode(), 20);
            assertEquals(Arrays.asList(1, 2, 3), joins.attempts);
        }
    }

    @Test
    public void newJoinsShareTheRemainingGlobalSlotsAcrossDimensionsAndRetainQueueOrder() throws Exception {
        try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
            joins.tick(clock, 100);
            QuantumNodePart first = joins.activate(joins.local, 1, false);
            QuantumNodePart second = joins.activate(joins.other, 2, true);
            assertTrue(
                first.quantumNode()
                    .reserveSharedColdAttempt());
            first.tickingRequest(first.getGridNode(), 20);
            second.tickingRequest(second.getGridNode(), 20);
            assertTrue(joins.attempts.isEmpty());
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            assertEquals(Collections.singletonList(1), joins.attempts);
            assertEquals(1, field(TileEntityNetworkQuantumNode.class, "connectsThisTick").getInt(null));

            QuantumNodePart third = joins.activate(joins.local, 3, false);
            joins.tick(clock, 101);
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            assertEquals(Arrays.asList(1, 2, 3), joins.attempts);
            assertEquals(
                "Authorization refusals consume checks but no connection slots",
                0,
                field(TileEntityNetworkQuantumNode.class, "connectsThisTick").getInt(null));
            assertEquals(
                OfflineReason.NO_PERMISSION,
                third.quantumNode()
                    .getOfflineReason());
            assertTrue(joins.deferred.isEmpty());
        }
    }

    @Test
    public void deferredColdMemberProofsCannotJumpTheQueueOrDelayRegularBridges() throws Exception {
        try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
            joins.tick(clock, 100);
            TileEntityNetworkQuantumNode first = joins.activate(joins.local, 1, false)
                .quantumNode();
            TileEntityNetworkQuantumNode second = joins.activate(joins.other, 2, true)
                .quantumNode();
            TileEntityNetworkQuantumNode regular = joins.activate(joins.local, 3, false)
                .quantumNode();
            try {
                assertTrue(TileEntityNetworkQuantumNode.hasSharedColdConnectionBudget());
                assertTrue(first.canCheckSharedColdMembers());
                TileEntityNetworkQuantumNode.recordSharedColdMemberProof();
                TileEntityNetworkQuantumNode.recordSharedColdMemberProof();
                assertFalse(first.canCheckSharedColdMembers());
                assertTrue(regular.reserveSharedColdAttempt());
                TileEntityNetworkQuantumNode.retryDeferredBridges();
                assertTrue(joins.attempts.isEmpty());

                joins.tick(clock, 101);
                assertTrue(TileEntityNetworkQuantumNode.hasSharedColdConnectionBudget());
                assertFalse(second.canCheckSharedColdMembers());
                joins.deferred.add(regular);
                TileEntityNetworkQuantumNode.retryDeferredBridges();
                assertEquals(Arrays.asList(3, 1, 2), joins.attempts);
            } finally {
                first.nativeHostUnloading();
                second.nativeHostUnloading();
            }
        }
    }

    @Test
    public void pendingFirstJoinsAreDroppedWithTheirHostOrBinding() throws Exception {
        try (ServerClock clock = new ServerClock(); NativeJoins joins = new NativeJoins()) {
            joins.tick(clock, 100);
            joins.activate(joins.local, 1, false);
            joins.local.tiles.put(1, new FixtureBus());
            joins.activate(joins.local, 2, false)
                .removeFromWorld();
            joins.activate(joins.local, 3, true)
                .quantumNode()
                .nativeHostUnloading();
            QuantumNodePart retargeted = joins.activate(joins.local, 4, false);
            retargeted.quantumNode()
                .setAnchor(NativeJoins.ANCHOR_DIM, 16, 64, 0, "");
            joins.activate(joins.other, 5, true);
            QuantumNodePart restored = joins.activate(joins.local, 6, false);
            NBTTagCompound saved = new NBTTagCompound();
            restored.writeToNBT(saved);
            restored.readFromNBT(saved);
            joins.worlds.put(joins.other.provider.dimensionId, NativeJoins.world(joins.other.provider.dimensionId));

            TileEntityNetworkQuantumNode.retryDeferredBridges();
            joins.tick(clock, 101);
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            assertTrue(joins.attempts.isEmpty());
            assertTrue(joins.deferred.isEmpty());
        }
    }

    private static final class NativeJoins implements AutoCloseable {

        private static final int ANCHOR_DIM = 37200;
        final FixtureWorld anchor = world(ANCHOR_DIM);
        final FixtureWorld local = world(37201);
        final FixtureWorld other = world(37202);
        final Player player = (Player) allocate(Player.class);
        final List<Integer> attempts = new ArrayList<>();
        final List<QuantumNodePart> centers = new ArrayList<>();
        final Map<Integer, WorldServer> previousWorlds = new HashMap<>();
        final Map<Integer, WorldServer> worlds;
        final Set<TileEntityNetworkQuantumNode> deferred;
        final Set<TileEntityNetworkQuantumNode> previousDeferred;
        final Set<TileEntityNetworkQuantumNode> coldJoins;
        final Set<TileEntityNetworkQuantumNode> previousColdJoins;
        final String generation;
        QuantumSecurityFailure denial = QuantumSecurityFailure.BUILD_REQUIRED;
        Runnable afterAuthorization = () -> {};

        @SuppressWarnings("unchecked")
        NativeJoins() throws Exception {
            TargetController controller = (TargetController) allocate(TargetController.class);
            TileEntity tile = controller;
            tile.yCoord = 64;
            tile.setWorldObj(anchor);
            anchor.tiles.put(0, tile);
            controller.proxy = new AENetworkProxy((IGridProxyable) tile, "proxy", null, true);
            field(AENetworkProxy.class, "node").set(controller.proxy, node((IGridHost) tile, anchor, grid()));
            controller.proxy.onReady();

            Chunk chunk = new Chunk(anchor, 0, 0);
            chunk.isChunkLoaded = true;
            chunk.chunkTileEntityMap.put(new ChunkPosition(0, 64, 0), tile);
            anchor.theChunkProviderServer = (ChunkProviderServer) allocate(ChunkProviderServer.class);
            anchor.theChunkProviderServer.loadedChunkHashMap = new LongHashMap();
            anchor.theChunkProviderServer.loadedChunkHashMap.add(0L, chunk);
            QuantumControllerRegistry registry = QuantumControllerRegistry.get(anchor);
            registry.quantize(0, 64, 0);
            registry.quantize(16, 64, 0);
            generation = registry.canonicalAnchor(QuantumControllerRegistry.pack(0, 64, 0)).generation;

            worlds = (Map<Integer, WorldServer>) field(DimensionManager.class, "worlds").get(null);
            deferred = (Set<TileEntityNetworkQuantumNode>) field(TileEntityNetworkQuantumNode.class, "DEFERRED_BRIDGES")
                .get(null);
            previousDeferred = new LinkedHashSet<>(deferred);
            deferred.clear();
            coldJoins = (Set<TileEntityNetworkQuantumNode>) field(
                TileEntityNetworkQuantumNode.class,
                "FIRST_COLD_JOINS").get(null);
            previousColdJoins = new LinkedHashSet<>(coldJoins);
            coldJoins.clear();
            for (FixtureWorld world : new FixtureWorld[] { anchor, local, other }) {
                previousWorlds.put(world.provider.dimensionId, worlds.put(world.provider.dimensionId, world));
            }
        }

        static FixtureWorld world(int dimension) throws Exception {
            FixtureWorld world = (FixtureWorld) allocate(FixtureWorld.class);
            world.tiles = new HashMap<>();
            WorldProviderSurface provider = new WorldProviderSurface();
            provider.dimensionId = dimension;
            field(World.class, "provider").set(world, provider);
            field(World.class, "perWorldStorage").set(world, new MapStorage(null));
            return world;
        }

        QuantumNodePart center(FixtureWorld world, int x) throws Exception {
            FixtureBus host = new FixtureBus();
            host.setWorldObj(world);
            host.xCoord = x;
            host.yCoord = 64;
            world.tiles.put(x, host);
            QuantumNodePart part = (QuantumNodePart) allocate(QuantumNodePart.class);
            TileEntityNetworkQuantumNode tile = new TileEntityNetworkQuantumNode() {

                @Override
                public boolean isNativeConnectionAuthorized(IGridNode first, IGridNode second) {
                    assertSame(getCoreGridNode(), first);
                    assertSame(
                        ((IGridProxyable) anchor.tiles.get(0)).getProxy()
                            .getNode(),
                        second);
                    attempts.add(x);
                    sharedBridgeRecordDenial(denial);
                    if (denial != QuantumSecurityFailure.NONE) return false;
                    afterAuthorization.run();
                    return true;
                }
            };
            AENetworkProxy proxy = new AENetworkProxy(part, "part", null, true);
            field(AENetworkProxy.class, "node").set(proxy, node(part, world, grid()));
            field(QuantumNodePart.class, "quantumNode").set(part, tile);
            field(AEBasePart.class, "proxy").set(part, proxy);
            host.center = part;
            part.setPartHostInfo(ForgeDirection.UNKNOWN, host.getCableBus(), host);
            centers.add(part);
            return part;
        }

        void bind(QuantumNodePart part, boolean late) {
            TileEntityNetworkQuantumNode tile = part.quantumNode();
            if (late) tile.setPlacer(player);
            tile.setAnchor(ANCHOR_DIM, 0, 64, 0, generation);
            if (!late) tile.setPlacer(player);
        }

        QuantumNodePart activate(FixtureWorld world, int x, boolean late) throws Exception {
            QuantumNodePart part = center(world, x);
            if (late) part.addToWorld();
            bind(part, late);
            if (!late) part.addToWorld();
            return part;
        }

        NBTTagCompound savedBinding() throws Exception {
            QuantumNodePart staged = center(local, 0);
            bind(staged, false);
            NBTTagCompound saved = new NBTTagCompound();
            staged.writeToNBT(saved);
            saved.setLong("qh", 42L);
            return saved;
        }

        QuantumNodePart load(FixtureWorld world, int x, NBTTagCompound saved) throws Exception {
            QuantumNodePart part = center(world, x);
            part.readFromNBT(saved);
            part.addToWorld();
            return part;
        }

        void tick(ServerClock clock, int tick) throws Exception {
            clock.tick(tick);
            local.tick = tick;
            other.tick = tick;
        }

        @Override
        public void close() {
            for (QuantumNodePart part : centers) QuantumNetworkColorSync.untrack(part.quantumNode());
            deferred.clear();
            deferred.addAll(previousDeferred);
            coldJoins.clear();
            coldJoins.addAll(previousColdJoins);
            previousWorlds.forEach((dimension, world) -> {
                if (world == null) worlds.remove(dimension);
                else worlds.put(dimension, world);
            });
        }
    }

    private static final class FixtureBus extends TileCableBus {

        QuantumNodePart center;

        @Override
        public IPart getPart(ForgeDirection side) {
            return side == ForgeDirection.UNKNOWN ? center : null;
        }

        @Override
        public void markDirty() {}
    }

    private static final class Player extends EntityPlayerMP {

        private Player() {
            super(null, null, null, null);
        }

        @Override
        public UUID getUniqueID() {
            return new UUID(0, 1);
        }

        @Override
        public String getCommandSenderName() {
            return "fixture-member";
        }
    }

    private static final class PartsFixture {

        final FixtureWorld world = (FixtureWorld) allocate(FixtureWorld.class);
        final TileEntityNetworkQuantumNode tile = new TileEntityNetworkQuantumNode() {

            @Override
            protected void connectPartNodes(IGridNode core, IGridNode part) throws SecurityConnectionException {
                throw new SecurityConnectionException();
            }
        };
        final Map<ForgeDirection, IPart> parts = new EnumMap<>(ForgeDirection.class);
        final AENetworkProxy proxy = new AENetworkProxy(tile, "proxy", null, true);
        IGridNode core = node();

        PartsFixture() throws Exception {
            tile.setWorldObj(world);
            field(AENetworkProxy.class, "node").set(proxy, core);
            field(TileEntityNetworkQuantumNode.class, "gridProxy").set(tile, proxy);
            field(TileEntityNetworkQuantumNode.class, "partContainer").set(tile, new CableBusContainer(tile) {

                @Override
                public IPart getPart(ForgeDirection side) {
                    return parts.get(side);
                }
            });
        }

        int[] add(ForgeDirection side) {
            int[] reads = { 0 };
            parts.put(
                side,
                (IPart) Proxy.newProxyInstance(
                    IPart.class.getClassLoader(),
                    new Class<?>[] { IPart.class },
                    (ignored, called, args) -> {
                        if (called.getName()
                            .equals("getGridNode")) {
                            reads[0]++;
                            return core;
                        }
                        return null;
                    }));
            return reads;
        }

        void tick(ServerClock clock, int tick) throws Exception {
            world.tick = tick;
            clock.tick(tick);
            method(TileEntityNetworkQuantumNode.class, "rewirePartConnections").invoke(tile);
        }
    }

    private static IGridNode node() {
        return node(null, null);
    }

    private static IGrid grid() {
        return (IGrid) Proxy.newProxyInstance(
            IGrid.class.getClassLoader(),
            new Class<?>[] { IGrid.class },
            (proxy, called, args) -> null);
    }

    private static IGridNode node(IGridHost machine, World world) {
        return node(machine, world, null);
    }

    private static IGridNode node(IGridHost machine, World world, IGrid grid) {
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, called, args) -> {
                if (called.getName()
                    .equals("getMachine")) return machine;
                if (called.getName()
                    .equals("getWorld")) return world;
                if (called.getName()
                    .equals("getGrid")) return grid;
                if (called.getName()
                    .equals("getConnections")) return new ReadOnlyCollection<>(new ArrayList<IGridConnection>());
                if (called.getName()
                    .equals("equals")) return proxy == args[0];
                if (called.getName()
                    .equals("hashCode")) return System.identityHashCode(proxy);
                return null;
            });
    }

    private static final class Device extends TileEntity implements IGridHost {

        int nodeReads;
        boolean rejectReads = true;

        @Override
        public IGridNode getGridNode(ForgeDirection side) {
            nodeReads++;
            if (rejectReads) throw new AssertionError("Retry window must precede native getters");
            return null;
        }

        @Override
        public AECableType getCableConnectionType(ForgeDirection side) {
            return AECableType.NONE;
        }

        @Override
        public void securityBreak() {}
    }

    private static final class TargetController extends TileController {

        int nodeReads;
        AENetworkProxy proxy;

        @Override
        public AENetworkProxy getProxy() {
            return proxy;
        }

        @Override
        public boolean canBeRotated() {
            return false;
        }

        @Override
        public IGridNode getGridNode(ForgeDirection side) {
            nodeReads++;
            return null;
        }
    }

    private static final class ServerClock implements AutoCloseable {

        final Field singleton;
        final Object previous;
        final MinecraftServer server = (MinecraftServer) allocate(DedicatedServer.class);
        final long previousBudgetTick = field(TileEntityNetworkQuantumNode.class, "connectBudgetTick").getLong(null);
        final int previousBudgetCount = field(TileEntityNetworkQuantumNode.class, "connectsThisTick").getInt(null);
        final long previousIncorporationTick = field(QuantumIncorporationRegistry.class, "budgetTick").getLong(null);
        final int previousIncorporationCount = field(QuantumIncorporationRegistry.class, "connectionsThisTick")
            .getInt(null);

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
            singleton.set(null, server);
            field(TileEntityNetworkQuantumNode.class, "connectBudgetTick").setLong(null, Long.MIN_VALUE);
            field(QuantumIncorporationRegistry.class, "budgetTick").setLong(null, Long.MIN_VALUE);
        }

        void tick(int tick) throws Exception {
            field(MinecraftServer.class, "tickCounter").setInt(server, tick);
        }

        @Override
        public void close() throws Exception {
            singleton.set(null, previous);
            field(TileEntityNetworkQuantumNode.class, "connectBudgetTick").setLong(null, previousBudgetTick);
            field(TileEntityNetworkQuantumNode.class, "connectsThisTick").setInt(null, previousBudgetCount);
            field(QuantumIncorporationRegistry.class, "budgetTick").setLong(null, previousIncorporationTick);
            field(QuantumIncorporationRegistry.class, "connectionsThisTick").setInt(null, previousIncorporationCount);
        }
    }

    private static final class FixtureWorld extends WorldServer {

        long tick;
        TileEntity tile;
        Map<Integer, TileEntity> tiles;
        int tileReads;

        private FixtureWorld() {
            super(null, (ISaveHandler) null, "retry-fixture", 0, (WorldSettings) null, (Profiler) null);
        }

        @Override
        public long getTotalWorldTime() {
            return tick;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            tileReads++;
            return tiles == null ? tile : tiles.get(x);
        }

        @Override
        public boolean blockExists(int x, int y, int z) {
            return true;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }

        @Override
        public Entity getEntityByID(int id) {
            return null;
        }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
        Method method = type.getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }

    private static Object allocate(Class<?> type) throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        return unsafe.getMethod("allocateInstance", Class.class)
            .invoke(field(unsafe, "theUnsafe").get(null), type);
    }
}
