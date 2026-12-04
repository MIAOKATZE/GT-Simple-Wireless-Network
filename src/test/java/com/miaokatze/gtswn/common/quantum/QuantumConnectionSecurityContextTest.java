// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.*;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.ISaveHandler;
import net.minecraft.world.storage.MapStorage;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.config.Config;

import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IMachineSet;
import appeng.api.networking.security.ISecurityProvider;
import appeng.api.util.DimensionalCoord;
import appeng.tile.networking.TileController;
import appeng.util.ReadOnlyCollection;

/** Exercise the production authorization entry points with independently split native grids and mutable ACLs. */
public class QuantumConnectionSecurityContextTest {

    private boolean originalSafety;

    @Before
    public void enableSafety() {
        originalSafety = Config.quantumSafetyEnabled;
        Config.quantumSafetyEnabled = true;
        QuantumConnectionSecurity.clearConnections();
    }

    @After
    public void restoreSafety() {
        QuantumConnectionSecurity.clearConnections();
        Config.quantumSafetyEnabled = originalSafety;
    }

    @Test
    public void offForeignComponentsAreReadOnceAndDoNotInitializeUnrelatedControllerNodes() throws Exception {
        FixtureWorld world = world();
        Grid grid = new Grid();
        List<Controller> own = new ArrayList<>(), foreign = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            own.add(controller(world, i, grid));
            foreign.add(controller(world, 32 + i, grid));
        }
        assertTrue(
            QuantumConnectionSecurity.bypassesNetworkSafety(world, 0, 64, 0, own.get(0).node, foreign.get(0).node));
        int reads = 0;
        for (Controller tile : own) reads += tile.policyReads;
        for (Controller tile : foreign) {
            reads += tile.policyReads;
            assertEquals("Scope deduplication must use existing machine-set nodes", 0, tile.nodeLookups);
        }
        assertTrue(
            "Two components require linear policy work, not one full scan per controller: " + reads,
            reads <= 12 * 6);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 32), true);
        assertFalse(
            "The next call must observe foreign ON immediately",
            QuantumConnectionSecurity.bypassesNetworkSafety(world, 0, 64, 0, own.get(0).node, foreign.get(0).node));
    }

    @Test
    public void foreignSplitComponentKeepsTheProviderlessNativeGridAndUnloadedMiddleMember() throws Exception {
        FixtureWorld world = world();
        Controller source = controller(world, 0, new Grid());
        Grid firstGrid = new Grid(), secondGrid = new Grid();
        Controller first = controller(world, 32, firstGrid);
        Controller middle = controller(world, 33, firstGrid);
        Controller second = controller(world, 34, secondGrid);
        world.tiles.remove(QuantumControllerRegistry.pack(33, 64, 0));
        firstGrid.remove(middle.node);
        firstGrid.add(new Provider().host);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 32), true);
        assertEquals(3, component(world, 32).size());
        assertFalse(
            "A foreign ON component's empty split grid cannot be hidden behind its authorized provider grid",
            QuantumConnectionSecurity.mayBridge(world, source.xCoord, 64, 0, first.node, second.node, () -> 7));
        assertTrue("The providerless representative must actually be checked", second.nodeLookups > 0);
    }

    @Test
    public void nativeAclOwnerAndProviderInventoryAreFreshOnEveryAuthorization() throws Exception {
        FixtureWorld world = world();
        Grid grid = new Grid();
        Controller tile = controller(world, 0, grid);
        Provider provider = new Provider();
        IGridNode station = grid.add(provider.host);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 0), true);
        assertTrue(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, tile.node, tile.node, () -> 7));
        provider.granted = false;
        assertFalse(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, tile.node, tile.node, () -> 7));
        provider.granted = true;
        provider.owner = -1;
        assertFalse(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, tile.node, tile.node, () -> 7));
        provider.owner = 1;
        assertTrue(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, tile.node, tile.node, () -> 7));
        grid.remove(station);
        assertFalse(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, tile.node, tile.node, () -> 7));
        grid.add(provider.host);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 0), false);
        int aclReads = provider.aclReads;
        assertTrue(
            QuantumConnectionSecurity.mayBridge(
                world,
                0,
                64,
                0,
                tile.node,
                tile.node,
                () -> { throw new AssertionError("OFF own domain must not resolve an actor"); }));
        assertEquals("OFF own domain does not read its provider ACL", aclReads, provider.aclReads);
    }

    @Test
    public void expandedProviderSetsKeepIdentityAndObserveGridMovesAndRevocation() throws Exception {
        FixtureWorld world = world();
        Grid primary = new Grid(true, true), secondary = new Grid(true, true), unrelated = new Grid(true, true);
        Controller own = controller(world, 0, primary);
        Controller peer = controller(world, 32, secondary);
        List<IGridNode> localStations = new ArrayList<>();
        for (int slot = 0; slot < 6; slot++) {
            localStations.add(primary.add(new Provider(true).host));
        }
        Provider movable = new Provider(true);
        assertEquals(
            localStations.get(0)
                .getMachine(),
            movable.host);
        assertNotSame(
            localStations.get(0)
                .getMachine(),
            movable.host);
        assertTrue(QuantumConnectionSecurity.bypassesNetworkSafety(world, 0, 64, 0, own.node, peer.node));

        IGridNode foreignStation = secondary.add(movable.host);
        assertFalse(QuantumConnectionSecurity.bypassesNetworkSafety(world, 0, 64, 0, own.node, peer.node));
        assertEquals(
            QuantumSecurityFailure.MULTIPLE_PROVIDERS,
            QuantumConnectionSecurity.bridgeFailure(world, 0, 64, 0, own.node, peer.node, () -> 7));
        secondary.remove(foreignStation);
        IGridNode ownStation = primary.add(movable.host);
        assertTrue(QuantumConnectionSecurity.bypassesNetworkSafety(world, 0, 64, 0, own.node, peer.node));

        for (IGridNode station : localStations) primary.remove(station);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 0), true);
        assertTrue(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, own.node, peer.node, () -> 7));
        movable.granted = false;
        assertEquals(
            QuantumSecurityFailure.BUILD_REQUIRED,
            QuantumConnectionSecurity.bridgeFailure(world, 0, 64, 0, own.node, peer.node, () -> 7));
        movable.granted = true;
        primary.remove(ownStation);
        unrelated.add(movable.host);
        assertEquals(
            QuantumSecurityFailure.NO_PROVIDER,
            QuantumConnectionSecurity.bridgeFailure(world, 0, 64, 0, own.node, peer.node, () -> 7));
    }

    @Test
    public void unrelatedSuccessfulDiscoveryDoesNotEraseTheLastFailedBridgeDiagnosis() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 1, 1)) {
            MaintenanceNode node = (MaintenanceNode) fixture.edges.get(0)
                .a()
                .getMachine();
            field(TileEntityNetworkQuantumNode.class, "offlineReason")
                .set(node, TileEntityNetworkQuantumNode.OfflineReason.NO_PERMISSION);
            field(TileEntityNetworkQuantumNode.class, "securityFailure").set(node, QuantumSecurityFailure.NO_PROVIDER);
            assertTrue(node.isNativeConnectionAuthorized(node.nativeNode, fixture.own.node));
            assertEquals(QuantumSecurityFailure.NO_PROVIDER.key(), node.getOfflineReasonKey());
        }
    }

    @Test
    public void globalRecoveryCannotExemptAForeignNativeProvider() throws Exception {
        FixtureWorld world = world();
        Controller own = controller(world, 0, new Grid());
        Grid foreign = new Grid();
        Provider station = new Provider();
        IGridNode remote = foreign.add(station.host);
        Config.quantumSafetyEnabled = false;
        assertFalse(QuantumConnectionSecurity.bypassesNetworkSafety(world, 0, 64, 0, own.node, remote));
        station.granted = false;
        assertEquals(
            QuantumSecurityFailure.BUILD_REQUIRED,
            QuantumConnectionSecurity.bridgeFailure(world, 0, 64, 0, own.node, remote, () -> 7));
        station.granted = true;
        assertTrue(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, own.node, remote, () -> 7));
    }

    @Test
    public void unloadedControllerRepresentativeIsNotReplacedByItsLoadedGridPeer() throws Exception {
        FixtureWorld world = world();
        Controller source = controller(world, 0, new Grid());
        Grid foreign = new Grid();
        Controller missing = controller(world, 32, foreign), loaded = controller(world, 33, foreign);
        foreign.add(new Provider().host);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 32), true);
        world.tiles.remove(QuantumControllerRegistry.pack(missing.xCoord, 64, 0));
        assertFalse(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, loaded.node, source.node, () -> 7));
        assertEquals("Scope collection must not initialize an unloaded anchor", 0, missing.nodeLookups);
    }

    @Test
    public void normalLazyAnchorLookupInvalidatesEarlierProviderInventories() throws Exception {
        // ON skips the OFF override's early lookup: the outer inventory really contains the original station first.
        for (int variant = 0; variant < 4; variant++) {
            FixtureWorld world = world();
            Grid grid = new Grid();
            Controller source = controller(world, 0, grid);
            QuantumNetworkSecurityRegistry.get(world)
                .setSafety(world, component(world, 0), variant != 3);
            Provider initial = new Provider(), replacement = new Provider();
            replacement.owner = variant == 0 || variant == 3 ? -1 : 1;
            boolean removeOnly = variant == 2;
            boolean enableDuringLookup = variant == 3;
            IGridNode initialNode = grid.add(initial.host);
            IGridHost ordinary = (IGridHost) Proxy.newProxyInstance(
                IGridHost.class.getClassLoader(),
                new Class<?>[] { IGridHost.class },
                (proxy, method, args) -> null);
            IGridNode peer = grid.add(ordinary);
            source.onLookup = () -> {
                grid.remove(initialNode);
                if (!removeOnly) grid.add(replacement.host);
                if (enableDuringLookup) QuantumNetworkSecurityRegistry.get(world)
                    .setSafety(world, component(world, 0), true);
            };
            int[] actorReads = { 0 };
            assertEquals(
                "Only the currently authorized replacement may grant access; variant=" + variant,
                variant == 1,
                QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, source.node, peer, () -> {
                    actorReads[0]++;
                    return 7;
                }));
            assertEquals("A removed provider's owner must not authorize this call", 0, initial.ownerReads);
            assertEquals("A removed provider's ACL must not authorize this call", 0, initial.aclReads);
            assertEquals(removeOnly ? 0 : 1, replacement.ownerReads);
            assertEquals(variant == 1 ? 1 : 0, replacement.aclReads);
            assertEquals(removeOnly ? 0 : 1, actorReads[0]);
        }
    }

    @Test(timeout = 3000)
    public void bootingNullAndInvalidAnchorsDoNotRepeatLazyLookups() throws Exception {
        FixtureWorld world = world();
        Grid grid = new Grid();
        Controller source = controller(world, 0, grid);
        Provider station = new Provider();
        grid.add(station.host);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 0), true);
        IGridNode endpoint = source.node;
        source.onLookup = () -> source.node = null;
        assertTrue(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, endpoint, endpoint, () -> 7));
        assertEquals("A synchronous query cannot advance a booting anchor's readiness", 1, source.nodeLookups);
        assertEquals(1, station.ownerReads);
        assertEquals(1, station.aclReads);

        Controller foreign = controller(world, 32, grid);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 32), true);
        foreign.invalid = true;
        assertFalse(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, endpoint, endpoint, () -> 7));
        assertEquals("An invalid tile must not be initialized while awaiting removal", 0, foreign.nodeLookups);

        FixtureWorld offWorld = world();
        Controller off = controller(offWorld, 0, new Grid());
        off.onLookup = () -> off.invalid = true;
        assertFalse(
            "An OFF exemption must not survive its anchor becoming invalid during lookup",
            QuantumConnectionSecurity.bypassesNetworkSafety(offWorld, 0, 64, 0, off.node, off.node));
    }

    @Test(timeout = 3000)
    public void replacedAnchorCannotRetainItsFormerGridProvider() throws Exception {
        FixtureWorld world = world();
        Grid oldGrid = new Grid(), splitGrid = new Grid();
        Controller original = controller(world, 0, oldGrid);
        Controller peer = controller(world, 1, splitGrid);
        Provider station = new Provider();
        oldGrid.add(station.host);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 0), true);
        peer.onLookup = () -> {
            original.invalid = true;
            world.tiles.put(QuantumControllerRegistry.pack(0, 64, 0), new TileEntity());
        };
        assertFalse(
            "A later anchor lookup must discard a former anchor's grid instead of retaining its provider",
            QuantumConnectionSecurity.mayBridge(
                world,
                0,
                64,
                0,
                peer.node,
                peer.node,
                () -> { throw new AssertionError("A removed anchor's station cannot authorize this call"); }));
        assertEquals(0, station.ownerReads);
        assertEquals(0, station.aclReads);
    }

    @Test(timeout = 3000)
    public void foreignQuantumHostsIncludeTheirRemoteOnAnchorProviders() throws Exception {
        int dimension = 37174;
        Map<Integer, WorldServer> worlds = (Map<Integer, WorldServer>) field(DimensionManager.class, "worlds")
            .get(null);
        WorldServer previous = worlds.get(dimension);
        try {
            for (int variant = 0; variant < 4; variant++) {
                FixtureWorld world = world();
                world.provider.dimensionId = dimension;
                worlds.put(dimension, world);
                Grid localGrid = new Grid(), remoteGrid = new Grid();
                Controller own = controller(world, 0, localGrid);
                controller(world, 32, remoteGrid);
                QuantumNetworkSecurityRegistry registry = QuantumNetworkSecurityRegistry.get(world);
                registry.setSafety(world, component(world, 0), true);
                registry.setSafety(world, component(world, 32), true);
                Provider local = new Provider(), remote = new Provider();
                if (variant < 2) localGrid.add(local.host);
                if (variant != 1) remoteGrid.add(remote.host);
                remote.owner = variant == 3 ? 1 : -1;
                // A normal quantum host resides in G1 while its controller anchor belongs to G2.
                TileEntityNetworkQuantumNode quantum = (TileEntityNetworkQuantumNode) allocate(
                    TileEntityNetworkQuantumNode.class);
                quantum.setWorldObj(world);
                field(TileEntityNetworkQuantumNode.class, "anchorDim").setInt(quantum, dimension);
                field(TileEntityNetworkQuantumNode.class, "anchorX").setInt(quantum, 32);
                field(TileEntityNetworkQuantumNode.class, "anchorY").setInt(quantum, 64);
                IGridNode endpoint = localGrid.add(quantum);
                int[] actorReads = { 0 };
                assertEquals(
                    "Only one current, authorized station may authorize both scopes; variant=" + variant,
                    variant == 3,
                    QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, own.node, endpoint, () -> {
                        actorReads[0]++;
                        return 7;
                    }));
                assertEquals(0, local.ownerReads);
                assertEquals(0, local.aclReads);
                assertEquals(variant >= 2 ? 1 : 0, remote.ownerReads);
                assertEquals(variant == 3 ? 1 : 0, remote.aclReads);
                assertEquals(variant >= 2 ? 1 : 0, actorReads[0]);
            }
        } finally {
            if (previous == null) worlds.remove(dimension);
            else worlds.put(dimension, previous);
        }
    }

    @Test
    public void inFlightPolicyEpochInvalidatesTheCallsEarlierOffRead() throws Exception {
        FixtureWorld world = world();
        Controller tile = controller(world, 0, new Grid());
        Class<?> contextType = Class.forName(QuantumConnectionSecurity.class.getName() + "$Context");
        Constructor<?> contextConstructor = contextType.getDeclaredConstructor();
        contextConstructor.setAccessible(true);
        Object context = contextConstructor.newInstance();
        Class<?> scopeType = Class.forName(QuantumConnectionSecurity.class.getName() + "$Scope");
        Constructor<?> scopeConstructor = scopeType
            .getDeclaredConstructor(World.class, int.class, int.class, int.class, int.class);
        scopeConstructor.setAccessible(true);
        Object scope = scopeConstructor.newInstance(world, 0, 0, 64, 0);
        Method enabled = contextType.getDeclaredMethod("safetyEnabled", scopeType);
        enabled.setAccessible(true);
        assertEquals(Boolean.FALSE, enabled.invoke(context, scope));
        tile.gtswn$setNetworkSafetyEnabled(true);
        QuantumPolicyEpoch.changed(); // The production controller mixin emits this from its real setter.
        assertEquals(Boolean.TRUE, enabled.invoke(context, scope));
    }

    @Test
    public void productionRestoreSharesOneDirtyBatchAndDoesNoWorldQueriesOnUnchangedTicks() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 48, 12)) {
            fixture.resetCounts();
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue("One dirty batch must share its controller scan", fixture.grid.machineReads < 12);
            assertTrue("Controller reads must be linear in controllers plus edges", fixture.world.tileReads < 300);
            assertEquals(0, fixture.destroyed);
            // Initial policy synchronization is itself a real event; settle it before counting steady ticks.
            QuantumConnectionSecurity.restoreNativeChecks();
            fixture.resetCounts();
            for (int tick = 0; tick < 40; tick++) QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals("Unchanged production ticks must not enumerate native machines", 0, fixture.grid.machineReads);
            assertEquals("Unchanged production ticks must not touch the world", 0, fixture.world.tileReads);
        }
    }

    @Test
    public void liveOverrideShortcutRequiresBothAuditedEdgesAndEveryCurrentFactVersion() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 12, 3)) {
            IGridConnection first = fixture.edges.get(0), second = fixture.edges.get(1);
            assertFalse(QuantumConnectionSecurity.hasUnchangedOverride(first, second));
            QuantumConnectionSecurity.restoreNativeChecks();
            QuantumConnectionSecurity.restoreNativeChecks();
            fixture.resetCounts();
            for (int tick = 0; tick < 40; tick++) {
                assertTrue(QuantumConnectionSecurity.hasUnchangedOverride(first, second));
                QuantumConnectionSecurity.restoreNativeChecks();
            }
            assertEquals(0, fixture.world.tileReads);
            assertEquals(0, fixture.grid.machineReads);
            assertFalse(
                "A direct/unknown edge has no proven two-edge OFF bridge",
                QuantumConnectionSecurity.hasUnchangedOverride(first, null));
            QuantumPolicyEpoch.changed();
            assertFalse(QuantumConnectionSecurity.hasUnchangedOverride(first, second));
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue(QuantumConnectionSecurity.hasUnchangedOverride(first, second));
            QuantumTerminalSyncEpoch.changed();
            assertFalse(QuantumConnectionSecurity.hasUnchangedOverride(first, second));
            QuantumConnectionSecurity.restoreNativeChecks();
            fixture.addEdge();
            assertFalse(QuantumConnectionSecurity.hasUnchangedOverride(first, second));
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue(QuantumConnectionSecurity.hasUnchangedOverride(first, second));
            first.destroy();
            assertFalse(QuantumConnectionSecurity.hasUnchangedOverride(first, second));
            Config.quantumSafetyEnabled = false;
            assertFalse(QuantumConnectionSecurity.hasUnchangedOverride(null, null));
        }
    }

    @Test
    public void hookedLazyLookupStillReplacesProviderInventoryWithinTheSameNativeGrid() throws Exception {
        FixtureWorld world = world();
        Grid grid = new Grid(true);
        Controller controller = controller(world, 0, grid);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 0), true);
        Provider initial = new Provider(), replacement = new Provider();
        replacement.owner = -1;
        IGridNode initialNode = grid.add(initial.host);
        controller.onLookup = () -> {
            grid.remove(initialNode);
            grid.add(replacement.host);
        };
        assertFalse(QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, controller.node, controller.node, () -> 7));
        assertEquals(0, initial.ownerReads);
        assertEquals(0, initial.aclReads);
        assertEquals(1, replacement.ownerReads);
    }

    @Test
    public void untrackedNativeGridsKeepTheConservativeProductionPolling() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(false, 8, 3)) {
            QuantumConnectionSecurity.restoreNativeChecks();
            assertFalse(QuantumConnectionSecurity.hasUnchangedOverride(fixture.edges.get(0), fixture.edges.get(1)));
            fixture.resetCounts();
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue(
                "Missing native hooks must never silently enable the event-only shortcut",
                fixture.world.tileReads > 0);
            fixture.own.gtswn$setNetworkSafetyEnabled(true);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals(3, fixture.destroyed);
        }
    }

    @Test
    public void partiallyLoadedComponentSleepsUntilItsRealControllerLifecycleChanges() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 16, 4)) {
            Controller missing = fixture.controllers.get(15);
            long position = QuantumControllerRegistry.pack(missing.xCoord, 64, 0);
            fixture.world.tiles.remove(position);
            fixture.grid.remove(missing.node);
            QuantumPolicyEpoch.changed();
            QuantumConnectionSecurity.restoreNativeChecks();
            QuantumConnectionSecurity.restoreNativeChecks();
            fixture.resetCounts();
            for (int tick = 0; tick < 20; tick++) QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals(
                "An unloaded saved member must not restart whole-component polling",
                0,
                fixture.world.tileReads);
            fixture.world.tiles.put(position, missing);
            missing.node = fixture.grid.add(missing);
            missing.gtswn$setNetworkSafetyEnabled(true);
            QuantumPolicyEpoch.changed(); // Real validate/readFromNBT emits this too.
            QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals("A loaded ON member must revoke the old OFF edges immediately", 4, fixture.destroyed);
        }
    }

    @Test
    public void unchangedNativeSecurityKeyStillObservesTwoToThreeProvidersAndAclRevocation() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 8, 4)) {
            Provider first = new Provider(), second = new Provider();
            IGridNode firstNode = fixture.grid.add(first.host), secondNode = fixture.grid.add(second.host);
            QuantumConnectionSecurity.restoreNativeChecks();
            QuantumConnectionSecurity.restoreNativeChecks();
            fixture.resetCounts();
            Provider remaining = new Provider();
            fixture.grid.add(remaining.host);
            assertFalse(QuantumConnectionSecurity.hasUnchangedOverride(fixture.edges.get(0), fixture.edges.get(1)));
            // Native SecurityCache has key=-1 both before and after 2 -> 3 and emits no security event.
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue(
                "Membership must dirty the production sweep even without a key-change event",
                fixture.grid.machineReads > 0);
            assertEquals(0, fixture.destroyed);
            fixture.grid.remove(firstNode);
            fixture.grid.remove(secondNode);
            remaining.granted = false;
            fixture.grid.grid.postEvent(new appeng.api.networking.events.MENetworkSecurityChange());
            fixture.own.gtswn$setNetworkSafetyEnabled(true);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals(4, fixture.destroyed);
            assertTrue("The currently installed native provider ACL must be read", remaining.aclReads > 0);
        }
    }

    @Test
    public void policyChangePartwayThroughProductionBatchRemainsPendingForEarlierEdges() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 24, 12)) {
            Controller foreign = controller(fixture.world, 128, fixture.grid);
            QuantumNetworkSecurityRegistry.get(fixture.world)
                .setSafety(fixture.world, component(fixture.world, 128), false);
            QuantumConnectionSecurity.restoreNativeChecks();
            QuantumConnectionSecurity.restoreNativeChecks();
            fixture.resetCounts();
            QuantumSecurityTopology.changed();
            fixture.world.onRead = () -> {
                if (fixture.world.tileReads >= 70) {
                    fixture.world.onRead = null;
                    foreign.gtswn$setNetworkSafetyEnabled(true);
                }
            };
            QuantumConnectionSecurity.restoreNativeChecks();
            assertNull("Mutation must actually occur inside the batch", fixture.world.onRead);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals("Earlier accepted edges cannot consume a later invalidation", 12, fixture.destroyed);
        }
    }

    @Test
    public void destroyedAndNewlyRecordedEdgesCannotConsumeEachOthersDirtySignal() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 8, 3)) {
            QuantumConnectionSecurity.restoreNativeChecks();
            QuantumConnectionSecurity.restoreNativeChecks();
            fixture.edges.get(0)
                .destroy();
            fixture.addEdge();
            fixture.resetCounts();
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue("A new constructor admission must dirty the production sweep", fixture.world.tileReads > 0);
            assertEquals(1, fixture.destroyed);
            fixture.own.gtswn$setNetworkSafetyEnabled(true);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals(4, fixture.destroyed);
        }
    }

    @Test
    public void pauseResumeKeepsTheOldNodeGenerationAndRechecksItsRebuiltEdge() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 8, 2)) {
            QuantumControllerRegistry registry = QuantumControllerRegistry.get(fixture.world);
            long origin = QuantumControllerRegistry.pack(0, 64, 0);
            String generation = registry.canonicalAnchor(origin).generation;
            IGridNode oldEndpoint = fixture.edges.get(0)
                .a();
            TileEntityNetworkQuantumNode oldNode = (TileEntityNetworkQuantumNode) oldEndpoint.getMachine();
            QuantumConnectionSecurity.restoreNativeChecks();
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue(registry.suspendStructure(origin));
            QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals(2, fixture.destroyed);
            assertEquals(
                "Pausing must not retire the node's durable generation",
                generation,
                oldNode.getAnchorGeneration());
            assertTrue(registry.quantizeAll(component(fixture.world, 0), origin));
            assertEquals(generation, registry.canonicalAnchor(origin).generation);
            assertTrue(QuantumConnectionSecurity.bypassesNativeCheck(oldEndpoint, fixture.own.node));
            fixture.addEdge(oldEndpoint);
            fixture.resetCounts();
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue(
                "Resume and a rebuilt admission must not be skipped by the old stamp",
                fixture.world.tileReads > 0);
            assertEquals("The same old node may reconnect after resume", 2, fixture.destroyed);
        }
    }

    @Test
    public void indexedTenThousandNodeAndRelaySourcesDoConstantWorkPerAdmission() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 1, 0, true)) {
            long visits = 0, reads = 0;
            for (int i = 0; i < 5000; i++) {
                MaintenanceNode quantum = quantum(fixture, 0);
                fixture.grid.add(new QuantumNodeBridgeRelay(quantum, null));
                fixture.grid.hostReads = 0;
                fixture.resetCounts();
                assertTrue(
                    QuantumConnectionSecurity.mayBridge(
                        fixture.world,
                        0,
                        64,
                        0,
                        quantum.nativeNode,
                        fixture.own.node,
                        () -> { throw new AssertionError("OFF must not resolve the actor"); }));
                visits += fixture.grid.hostReads;
                reads += fixture.world.tileReads;
            }
            assertTrue("Admission must not revisit the growing 10k source inventory: " + visits, visits < 5000 * 24);
            assertTrue(
                "World resolution must depend on distinct anchors, not source count: " + reads,
                reads < 5000 * 24);
            assertEquals(1, size(fixture.grid.index.anchors()));
        }
    }

    @Test
    public void trackedOrdinaryGridKeepsAnEmptyScopeWithoutFallingBackToMachines() throws Exception {
        Grid indexed = new Grid(true, true), revisionOnly = new Grid(true, false);
        IGridHost ordinary = (IGridHost) Proxy.newProxyInstance(
            IGridHost.class.getClassLoader(),
            new Class<?>[] { IGridHost.class },
            (proxy, method, args) -> null);
        long revision = QuantumSecurityTopology.current();
        indexed.add(ordinary);
        revisionOnly.add(ordinary);
        assertNull(indexed.index);
        assertEquals(revision, QuantumSecurityTopology.current());

        Class<?> contextType = Class.forName(QuantumConnectionSecurity.class.getName() + "$Context");
        Constructor<?> constructor = contextType.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object context = constructor.newInstance();
        Method scopes = contextType.getDeclaredMethod("scopes", java.util.Set.class);
        scopes.setAccessible(true);
        assertEquals(0, size((Iterable<?>) scopes.invoke(context, Collections.singleton(indexed.grid))));
        assertEquals(0, indexed.machineReads);
        assertEquals(0, size((Iterable<?>) scopes.invoke(context, Collections.singleton(revisionOnly.grid))));
        assertEquals(1, revisionOnly.machineReads);

        Controller controller = controller(world(), 0, indexed);
        assertNotNull(indexed.index);
        assertEquals(1, size(indexed.index.controllers()));
        assertEquals(1, size((Iterable<?>) scopes.invoke(context, Collections.singleton(indexed.grid))));
        indexed.remove(controller.node);
        assertEquals(0, size((Iterable<?>) scopes.invoke(context, Collections.singleton(indexed.grid))));
        assertEquals(0, indexed.machineReads);
    }

    @Test
    public void controllerIterationPreservesOpenMembershipAndRefreshesMovedKeys() throws Exception {
        Grid grid = new Grid(true, true);
        FixtureWorld world = world();
        Controller first = controller(world, 15, grid);
        Iterable<QuantumSecurityScopeIndex.ControllerMember> original = grid.index.controllers();
        QuantumSecurityScopeIndex.ControllerMember member = original.iterator()
            .next();
        assertSame(first.node, member.node);
        long before = QuantumControllerRegistry.pack(15, 64, 0);
        long after = QuantumControllerRegistry.pack(48, 64, -16);
        Long key = member.positionKey(before);
        assertSame(key, member.positionKey(before));
        assertEquals(
            after,
            member.positionKey(after)
                .longValue());
        assertEquals(
            before,
            member.positionKey(before)
                .longValue());

        controller(world, 16, grid);
        Iterable<QuantumSecurityScopeIndex.ControllerMember> both = grid.index.controllers();
        assertSame(both, grid.index.controllers());
        assertEquals(1, size(original));
        assertEquals(2, size(both));
        grid.remove(first.node);
        assertEquals(2, size(both));
        assertEquals(1, size(grid.index.controllers()));
    }

    @Test
    public void indexedSourcesObservePolicyAclAndProviderChangesImmediately() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 1, 0, true)) {
            Grid foreignGrid = new Grid(true, true);
            Controller foreign = controller(fixture.world, 32, foreignGrid);
            MaintenanceNode node = quantum(fixture, 32);
            assertTrue(QuantumConnectionSecurity.bypassesNativeCheck(node.nativeNode, fixture.own.node));
            QuantumNetworkSecurityRegistry registry = QuantumNetworkSecurityRegistry.get(fixture.world);
            registry.setSafety(fixture.world, component(fixture.world, 32), true);
            assertFalse(
                "An ON foreign scope must revoke the OFF exemption immediately",
                QuantumConnectionSecurity.bypassesNativeCheck(node.nativeNode, fixture.own.node));
            assertFalse(
                QuantumConnectionSecurity
                    .mayBridge(fixture.world, 0, 64, 0, node.nativeNode, fixture.own.node, () -> 7));
            Provider provider = new Provider();
            IGridNode station = foreignGrid.add(provider.host);
            assertTrue(
                QuantumConnectionSecurity
                    .mayBridge(fixture.world, 0, 64, 0, node.nativeNode, fixture.own.node, () -> 7));
            provider.granted = false;
            assertFalse(
                "ON authorization must read the current ACL on every call",
                QuantumConnectionSecurity
                    .mayBridge(fixture.world, 0, 64, 0, node.nativeNode, fixture.own.node, () -> 7));
            provider.granted = true;
            foreignGrid.remove(station);
            assertFalse(
                "Removed providers must not remain in an indexed scope",
                QuantumConnectionSecurity
                    .mayBridge(fixture.world, 0, 64, 0, node.nativeNode, fixture.own.node, () -> 7));
            registry.setSafety(fixture.world, component(fixture.world, 32), false);
            assertTrue(QuantumConnectionSecurity.bypassesNativeCheck(node.nativeNode, fixture.own.node));
            Grid external = new Grid(true, true);
            station = external.add(provider.host);
            assertFalse(
                "OFF cannot exempt a separate protected native grid",
                QuantumConnectionSecurity.bypassesNativeCheck(node.nativeNode, station));
            external.remove(station);
        }
    }

    @Test
    public void anIncorporatedDevicesBillingAnchorCannotBindAnotherUnboundCenter() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 1, 0, true)) {
            Constructor<?> constructor = Class.forName(QuantumIncorporationRegistry.class.getName() + "$BillingLeaf")
                .getDeclaredConstructor(QuantumIncorporationRegistry.Entry.class, DimensionalCoord.class);
            constructor.setAccessible(true);
            IGridHost billingHost = (IGridHost) constructor
                .newInstance(new QuantumIncorporationRegistry.Entry(), new DimensionalCoord(fixture.own));
            IGridNode billing = fixture.grid.add(billingHost);
            MaintenanceNode center = quantum(fixture, 0);
            try {
                assertTrue(QuantumNativeCellFilter.isBoundQuantumGrid(fixture.grid.grid));
                center.readNativePartNBT(new NBTTagCompound());
                assertTrue(fixture.grid.index.hasQuantumMembers());
                assertEquals(
                    "The incorporated device retains its billing anchor",
                    1,
                    size(fixture.grid.index.anchors()));
                assertFalse(QuantumNativeCellFilter.isBoundQuantumGrid(fixture.grid.grid));
                center.setAnchor(37175, 0, 64, 0);
                assertTrue(QuantumNativeCellFilter.isBoundQuantumGrid(fixture.grid.grid));
            } finally {
                QuantumNetworkColorSync.untrack(center);
                fixture.grid.remove(center.nativeNode);
                fixture.grid.remove(billing);
            }
        }
    }

    @Test
    public void indexedBindingEditUpdatesOwnerAndRelayAcrossGridsWithoutReenumeration() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 1, 0, true)) {
            Grid relayGrid = new Grid(true, true);
            Grid foreignGrid = new Grid(true, true);
            controller(fixture.world, 32, foreignGrid);
            MaintenanceNode node = quantum(fixture, 0);
            IGridNode relay = relayGrid.add(new QuantumNodeBridgeRelay(node, null));
            QuantumNetworkSecurityRegistry.get(fixture.world)
                .setSafety(fixture.world, component(fixture.world, 32), true);
            // Exercise the production setter, including canonical normalization and generation replacement.
            node.setAnchor(37175, 32, 64, 0, "old-generation-is-not-an-authorization-cache-key");
            try {
                assertEquals(
                    new AnchorKey(37175, 32, 64, 0),
                    fixture.grid.index.anchors()
                        .iterator()
                        .next());
                assertEquals(
                    new AnchorKey(37175, 32, 64, 0),
                    relayGrid.index.anchors()
                        .iterator()
                        .next());
                assertFalse(
                    QuantumConnectionSecurity.bypassesNetworkSafety(fixture.world, 0, 64, 0, fixture.own.node, relay));
                node.setAnchor(37175, 0, 64, 0);
                assertTrue(
                    QuantumConnectionSecurity.bypassesNetworkSafety(fixture.world, 0, 64, 0, fixture.own.node, relay));
                QuantumNetworkColorSync.untrack(node);
                NBTTagCompound replacement = new NBTTagCompound();
                replacement.setInteger("anchorDim", 37175);
                replacement.setInteger("anchorX", 32);
                replacement.setInteger("anchorY", 64);
                replacement.setInteger("anchorZ", 0);
                node.readFromNBT(replacement);
                assertEquals(
                    "Live NBT reload must update the core index",
                    new AnchorKey(37175, 32, 64, 0),
                    fixture.grid.index.anchors()
                        .iterator()
                        .next());
                assertEquals(
                    "Live NBT reload must update the remote relay index",
                    new AnchorKey(37175, 32, 64, 0),
                    relayGrid.index.anchors()
                        .iterator()
                        .next());
                assertFalse(
                    "Reloading an ON anchor must revoke the old OFF exemption immediately",
                    QuantumConnectionSecurity.bypassesNetworkSafety(fixture.world, 0, 64, 0, fixture.own.node, relay));
                relayGrid.remove(relay);
                assertEquals(
                    "A split/removal must remove the old grid's only raw scope",
                    0,
                    size(relayGrid.index.anchors()));
                List<AnchorKey> beforeMerge = fixture.grid.index.anchors();
                IGridNode merged = fixture.grid.add(new QuantumNodeBridgeRelay(node, null));
                assertSame(beforeMerge, fixture.grid.index.anchors());
                fixture.grid.remove(node.nativeNode);
                assertSame(beforeMerge, fixture.grid.index.anchors());
                assertEquals(
                    "The surviving relay keeps the shared anchor reference alive",
                    1,
                    size(fixture.grid.index.anchors()));
                fixture.grid.remove(merged);
                assertEquals(new AnchorKey(37175, 32, 64, 0), beforeMerge.get(0));
                assertEquals("The final unload releases the raw anchor", 0, size(fixture.grid.index.anchors()));
            } finally {
                QuantumNetworkColorSync.untrack(node);
            }
        }
    }

    @Test
    public void indexedControllerDedupPreservesSplitAndUnloadedRepresentatives() throws Exception {
        FixtureWorld world = world();
        Controller own = controller(world, 0, new Grid(true, true));
        Grid firstGrid = new Grid(true, true), secondGrid = new Grid(true, true);
        Controller first = controller(world, 32, firstGrid);
        Controller missing = controller(world, 33, firstGrid);
        Controller second = controller(world, 34, secondGrid);
        firstGrid.add(new Provider().host);
        QuantumNetworkSecurityRegistry.get(world)
            .setSafety(world, component(world, 32), true);
        world.tiles.remove(QuantumControllerRegistry.pack(33, 64, 0));
        assertFalse(
            "An unloaded middle controller cannot disappear behind its loaded peer",
            QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, first.node, own.node, () -> 7));
        assertEquals(0, missing.nodeLookups);
        firstGrid.remove(missing.node);
        assertFalse(
            "A providerless split grid must not inherit its component peer's provider",
            QuantumConnectionSecurity.mayBridge(world, 0, 64, 0, first.node, second.node, () -> 7));
    }

    private static int size(Iterable<?> values) {
        int count = 0;
        for (Object ignored : values) count++;
        return count;
    }

    private static MaintenanceNode quantum(MaintenanceFixture fixture, int x) throws Exception {
        MaintenanceNode node = (MaintenanceNode) allocate(MaintenanceNode.class);
        node.setWorldObj(fixture.world);
        field(TileEntityNetworkQuantumNode.class, "recoveredPartDrops").set(node, new ArrayList<>());
        field(TileEntityNetworkQuantumNode.class, "anchorDim").setInt(node, 37175);
        field(TileEntityNetworkQuantumNode.class, "anchorX").setInt(node, x);
        field(TileEntityNetworkQuantumNode.class, "anchorY").setInt(node, 64);
        field(TileEntityNetworkQuantumNode.class, "anchorGeneration").set(node, "legacy");
        node.nativeNode = fixture.grid.add(node);
        return node;
    }

    /** Production entry point fixture: no modeled maintenance loop, TTL or precomputed verdict. */
    static final class MaintenanceFixture implements AutoCloseable {

        final FixtureWorld world = world();
        final Grid grid;
        final List<Controller> controllers = new ArrayList<>();
        final List<IGridConnection> edges = new ArrayList<>();
        final Map<Integer, WorldServer> worlds;
        final WorldServer previous;
        final Controller own;
        int destroyed;

        MaintenanceFixture(boolean tracked, int controllerCount, int edgeCount) throws Exception {
            this(tracked, controllerCount, edgeCount, false);
        }

        MaintenanceFixture(boolean tracked, int controllerCount, int edgeCount, boolean indexed) throws Exception {
            QuantumConnectionSecurity.clearConnections();
            world.provider.dimensionId = 37175;
            worlds = (Map<Integer, WorldServer>) field(DimensionManager.class, "worlds").get(null);
            previous = worlds.put(37175, world);
            grid = new Grid(tracked, indexed);
            for (int i = 0; i < controllerCount; i++) controllers.add(controller(world, i, grid));
            own = controllers.get(0);
            QuantumNetworkSecurityRegistry.get(world)
                .setSafety(world, component(world, 0), false);
            for (int i = 0; i < edgeCount; i++) addEdge();
        }

        void resetCounts() {
            world.tileReads = 0;
            grid.machineReads = 0;
        }

        void addEdge() throws Exception {
            MaintenanceNode quantum = (MaintenanceNode) allocate(MaintenanceNode.class);
            quantum.setWorldObj(world);
            field(TileEntityNetworkQuantumNode.class, "anchorDim").setInt(quantum, 37175);
            field(TileEntityNetworkQuantumNode.class, "anchorY").setInt(quantum, 64);
            field(TileEntityNetworkQuantumNode.class, "anchorGeneration").set(
                quantum,
                QuantumControllerRegistry.get(world)
                    .canonicalAnchor(QuantumControllerRegistry.pack(0, 64, 0)).generation);
            quantum.nativeNode = grid.add(quantum);
            addEdge(quantum.nativeNode);
        }

        void addEdge(IGridNode a) {
            addEdge(a, grid, own.node);
        }

        IGridConnection addEdge(IGridNode a, Grid peer, IGridNode b) {
            IGridConnection edge = (IGridConnection) Proxy.newProxyInstance(
                IGridConnection.class.getClassLoader(),
                new Class<?>[] { IGridConnection.class },
                (proxy, method, args) -> {
                    if (method.getName()
                        .equals("a")) return a;
                    if (method.getName()
                        .equals("b")) return b;
                    if (method.getName()
                        .equals("equals")) return proxy == args[0];
                    if (method.getName()
                        .equals("hashCode")) return System.identityHashCode(proxy);
                    if (method.getName()
                        .equals("destroy")) {
                        destroyed++;
                        grid.connections.get(a)
                            .removeIf(value -> value == proxy);
                        peer.connections.get(b)
                            .removeIf(value -> value == proxy);
                        if (grid.tracked) QuantumSecurityTopology.membershipChanged(a);
                    }
                    return null;
                });
            grid.connections.get(a)
                .add(edge);
            peer.connections.get(b)
                .add(edge);
            edges.add(edge);
            QuantumConnectionSecurity.recordActual(edge, true);
            return edge;
        }

        @Override
        public void close() {
            QuantumConnectionSecurity.clearConnections();
            if (previous == null) worlds.remove(37175);
            else worlds.put(37175, previous);
        }
    }

    private static final class MaintenanceNode extends TileEntityNetworkQuantumNode {

        IGridNode nativeNode;

        @Override
        public void markDirty() {}

        @Override
        public void setColorIndex(int index) {}

        @Override
        public int getNativeOwnerID() {
            return 7;
        }

        @Override
        public IGridNode getCoreGridNode() {
            return nativeNode;
        }
    }

    private static java.util.Set<Long> component(FixtureWorld world, int x) {
        return QuantumControllerRegistry.get(world)
            .registeredStructure(QuantumControllerRegistry.pack(x, 64, 0));
    }

    static FixtureWorld world() throws Exception {
        FixtureWorld world = (FixtureWorld) allocate(FixtureWorld.class);
        world.tiles = new HashMap<>();
        WorldProvider provider = new WorldProviderSurface();
        provider.dimensionId = 0;
        field(World.class, "provider").set(world, provider);
        field(World.class, "perWorldStorage").set(world, new MapStorage(null));
        return world;
    }

    static Controller controller(FixtureWorld world, int x, Grid grid) throws Exception {
        Controller tile = (Controller) allocate(Controller.class);
        tile.identity = "";
        tile.xCoord = x;
        tile.yCoord = 64;
        tile.setWorldObj(world);
        world.tiles.put(QuantumControllerRegistry.pack(x, 64, 0), tile);
        tile.node = grid.add(tile);
        QuantumControllerRegistry.get(world)
            .quantize(x, 64, 0);
        return tile;
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object allocate(Class<?> type) throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        return unsafe.getMethod("allocateInstance", Class.class)
            .invoke(field(unsafe, "theUnsafe").get(null), type);
    }

    static final class Provider {

        int owner = 1, ownerReads, aclReads;
        boolean granted = true;
        final IGridHost host;

        Provider() {
            this(false);
        }

        Provider(boolean equalProviders) {
            host = (IGridHost) Proxy.newProxyInstance(
                IGridHost.class.getClassLoader(),
                new Class<?>[] { IGridHost.class, ISecurityProvider.class },
                (proxy, method, args) -> {
                    if (equalProviders && method.getName()
                        .equals("equals")) return args[0] instanceof ISecurityProvider;
                    if (equalProviders && method.getName()
                        .equals("hashCode")) return 0;
                    if (method.getName()
                        .equals("getOwner")) {
                        ownerReads++;
                        return owner;
                    }
                    if (method.getName()
                        .equals("readPermissions")) {
                        aclReads++;
                        if (granted) ((HashMap<Integer, EnumSet<SecurityPermissions>>) args[0])
                            .put(7, EnumSet.of(SecurityPermissions.BUILD));
                    }
                    return null;
                });
        }
    }

    static final class Controller extends TileController
        implements QuantumControllerIdentity, QuantumPolicyEpoch.TrackedController {

        String identity;
        IGridNode node;
        boolean safety, invalid;
        int policyReads, nodeLookups;
        Runnable onLookup;

        @Override
        public boolean gtswn$isNetworkSafetyEnabled() {
            policyReads++;
            return safety;
        }

        @Override
        public void gtswn$setNetworkSafetyEnabled(boolean enabled) {
            if (safety == enabled) return;
            safety = enabled;
            QuantumPolicyEpoch.changed();
        }

        @Override
        public String gtswn$getControllerIdentity() {
            return identity;
        }

        @Override
        public void gtswn$setControllerIdentity(String value) {
            if (value.equals(identity)) return;
            identity = value;
            QuantumPolicyEpoch.changed();
        }

        @Override
        public void markDirty() {}

        @Override
        public boolean isInvalid() {
            return invalid;
        }

        @Override
        public IGridNode getGridNode(ForgeDirection direction) {
            nodeLookups++;
            Runnable action = onLookup;
            onLookup = null;
            if (action != null) action.run();
            return node;
        }
    }

    static final class Grid {

        final Map<Class<? extends IGridHost>, List<IGridNode>> machines = new LinkedHashMap<>();
        final Map<IGridNode, List<IGridConnection>> connections = new IdentityHashMap<>();
        final IGrid grid;
        final boolean tracked;
        final boolean indexed;
        int machineReads, hostReads;
        QuantumSecurityScopeIndex index;

        Grid() {
            this(false);
        }

        Grid(boolean tracked) {
            this(tracked, false);
        }

        Grid(boolean tracked, boolean indexed) {
            this.tracked = tracked;
            this.indexed = indexed;
            grid = (IGrid) Proxy.newProxyInstance(
                IGrid.class.getClassLoader(),
                tracked ? new Class<?>[] { IGrid.class, QuantumSecurityTopology.TrackedGrid.class }
                    : new Class<?>[] { IGrid.class },
                (proxy, method, args) -> {
                    if (method.getName()
                        .equals("tracksQuantumSecurityScopes")) return indexed;
                    if (method.getName()
                        .equals("quantumSecurityScopes")) return index;
                    if (method.getName()
                        .equals("getMachinesClasses")) {
                        machineReads++;
                        return new ReadOnlyCollection<>(machines.keySet());
                    }
                    if (method.getName()
                        .equals("getMachines")) {
                        machineReads++;
                        return new Machines((Class<? extends IGridHost>) args[0], machines.get(args[0]));
                    }
                    if (method.getName()
                        .equals("postEvent") && args[0] instanceof appeng.api.networking.events.MENetworkSecurityChange
                        && tracked) QuantumSecurityTopology.changed();
                    return null;
                });
        }

        IGridNode add(IGridHost host) {
            List<IGridConnection> edges = new ArrayList<>();
            IGridNode node = (IGridNode) Proxy.newProxyInstance(
                IGridNode.class.getClassLoader(),
                new Class<?>[] { IGridNode.class },
                (proxy, method, args) -> {
                    if (method.getName()
                        .equals("getGrid")) return grid;
                    if (method.getName()
                        .equals("getMachine")) {
                        hostReads++;
                        return host;
                    }
                    if (method.getName()
                        .equals("getConnections")) return new ReadOnlyCollection<>(edges);
                    if (method.getName()
                        .equals("getPlayerID")) return 7;
                    if (method.getName()
                        .equals("equals")) return proxy == args[0];
                    if (method.getName()
                        .equals("hashCode")) return System.identityHashCode(proxy);
                    return null;
                });
            if (indexed) index = QuantumSecurityScopeIndex.withMember(index, node);
            if (tracked) QuantumSecurityTopology.membershipChanged(node);
            connections.put(node, edges);
            machines.computeIfAbsent(host.getClass(), ignored -> new ArrayList<>())
                .add(node);
            return node;
        }

        void remove(IGridNode node) {
            if (tracked) QuantumSecurityTopology.membershipChanged(node);
            List<IGridNode> entries = machines.get(
                node.getMachine()
                    .getClass());
            entries.removeIf(value -> value == node);
            if (entries.isEmpty()) machines.remove(
                node.getMachine()
                    .getClass());
            if (index != null) index.remove(node);
            if (tracked) QuantumSecurityTopology.membershipChanged(node);
        }
    }

    private static final class Machines extends ReadOnlyCollection<IGridNode> implements IMachineSet {

        private final Class<? extends IGridHost> type;

        Machines(Class<? extends IGridHost> type, List<IGridNode> nodes) {
            super(nodes);
            this.type = type;
        }

        @Override
        public Class<? extends IGridHost> getMachineClass() {
            return type;
        }
    }

    static final class FixtureWorld extends WorldServer {

        Map<Long, TileEntity> tiles;
        int tileReads;
        Runnable onRead;

        private FixtureWorld() {
            super(null, (ISaveHandler) null, "fixture", 0, (WorldSettings) null, (Profiler) null);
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

        @Override
        public boolean blockExists(int x, int y, int z) {
            return tiles.containsKey(QuantumControllerRegistry.pack(x, y, z));
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            tileReads++;
            if (onRead != null) onRead.run();
            return tiles.get(QuantumControllerRegistry.pack(x, y, z));
        }
    }
}
