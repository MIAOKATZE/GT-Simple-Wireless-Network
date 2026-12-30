// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.allocate;
import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.component;
import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.controller;
import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.field;
import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.world;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.LongHashMap;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.Controller;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.FixtureWorld;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.Grid;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.MaintenanceNode;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.Provider;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.config.Config;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IMachineSet;
import appeng.api.networking.pathing.ControllerState;
import appeng.api.networking.pathing.IPathingGrid;
import appeng.api.parts.IPart;
import appeng.api.util.AECableType;
import appeng.tile.networking.TileCableBus;
import appeng.util.ReadOnlyCollection;

/**
 * P2 property-based invariants for shared-bridge conflict monotonicity, immediate inventory blocking
 * on uplink revocation while preserving authorized native adjacent cables, and incremental
 * {@link QuantumSecurityScopeIndex} equivalence with full-scan membership and clean world-unload purging.
 *
 * Anchored to historical commits: 3463aba, 06bb9c0, cd45fef, 3f68689, ddf6124, 8ba3ac1, 42a1df2.
 */
public class QuantumSharedConflictAndScopePropertyTest {

    // -------------------------------------------------------------------------
    // Invariant 1 (3463aba, 06bb9c0): resolve() & update() monotonicity
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void resolveIsMonotonicTowardConflictAndNeverRelaxesExistingConflict(@ForAll ControllerState stock,
        @ForAll boolean standalone, @ForAll boolean coldPending) {
        TrackingPending path = new TrackingPending();
        path.coldPending = coldPending;

        ControllerState resolved = QuantumSharedConflict.resolve(stock, standalone, path);
        boolean shouldConflict = stock == ControllerState.CONTROLLER_CONFLICT || standalone || coldPending;
        assertEquals(
            shouldConflict ? ControllerState.CONTROLLER_CONFLICT : stock,
            resolved,
            "resolve must elevate to CONTROLLER_CONFLICT iff stock is conflict or standalone/coldPending holds");

        // Monotonicity: enabling either conflict flag can never relax CONTROLLER_CONFLICT.
        path.coldPending = true;
        assertEquals(
            ControllerState.CONTROLLER_CONFLICT,
            QuantumSharedConflict.resolve(resolved, standalone, path),
            "adding coldPending must never relax conflict state");
        path.coldPending = coldPending;
        assertEquals(
            ControllerState.CONTROLLER_CONFLICT,
            QuantumSharedConflict.resolve(resolved, true, path),
            "adding standalone conflict must never relax conflict state");

        // Identity when neither standalone nor coldPending is active.
        if (!standalone && !coldPending) {
            assertEquals(stock, resolved, "absent conflict signals must preserve stock controller state");
        }
    }

    // -------------------------------------------------------------------------
    // Invariant 2 (3463aba, 3469ae1): moveColdPending across merges/splits
    // -------------------------------------------------------------------------

    static final class TransferStep {

        final int previousIndex;
        final int currentIndex;
        final boolean previousHasPending;
        final boolean currentHasPending;
        final boolean currentStandalone;

        TransferStep(int previousIndex, int currentIndex, boolean previousHasPending, boolean currentHasPending,
            boolean currentStandalone) {
            this.previousIndex = previousIndex;
            this.currentIndex = currentIndex;
            this.previousHasPending = previousHasPending;
            this.currentHasPending = currentHasPending;
            this.currentStandalone = currentStandalone;
        }
    }

    @Provide
    Arbitrary<List<TransferStep>> transferSteps() {
        Arbitrary<Integer> gridIdx = Arbitraries.integers()
            .between(-1, 3); // -1 represents null grid
        Arbitrary<Boolean> flag = Arbitraries.of(true, false);
        Arbitrary<TransferStep> step = gridIdx.flatMap(
            prev -> gridIdx.flatMap(
                curr -> flag
                    .flatMap(pp -> flag.flatMap(cp -> flag.map(st -> new TransferStep(prev, curr, pp, cp, st))))));
        return step.list()
            .ofMinSize(1)
            .ofMaxSize(12);
    }

    @Property(tries = 200)
    void moveColdPendingPreservesMonotonicityAcrossGridMergeAndSplitSequences(
        @ForAll("transferSteps") List<TransferStep> steps) {
        TrackingPending[] paths = new TrackingPending[4];
        IGrid[] grids = new IGrid[4];
        for (int i = 0; i < 4; i++) {
            paths[i] = new TrackingPending();
            grids[i] = gridWithPathing(paths[i]);
        }
        // Index 3 uses a plain non-Pending IPathingGrid to verify null-safe / non-Pending tolerance.
        IGrid plainGrid = gridWithPathing(
            (IPathingGrid) Proxy.newProxyInstance(
                IPathingGrid.class.getClassLoader(),
                new Class<?>[] { IPathingGrid.class },
                (p, m, a) -> null));
        grids[3] = plainGrid;

        for (TransferStep step : steps) {
            IGrid prev = step.previousIndex < 0 ? null : grids[step.previousIndex];
            IGrid curr = step.currentIndex < 0 ? null : grids[step.currentIndex];
            if (step.previousIndex >= 0 && step.previousIndex < 3) {
                paths[step.previousIndex].coldPending = step.previousHasPending;
            }
            if (step.currentIndex >= 0 && step.currentIndex < 3) {
                paths[step.currentIndex].coldPending = step.currentHasPending;
            }

            int prevRecalcsBefore = step.previousIndex >= 0 && step.previousIndex < 3
                ? paths[step.previousIndex].recalcCalls
                : 0;
            int currRecalcsBefore = step.currentIndex >= 0 && step.currentIndex < 3
                ? paths[step.currentIndex].recalcCalls
                : 0;
            int currMarksBefore = step.currentIndex >= 0 && step.currentIndex < 3
                ? paths[step.currentIndex].markColdCalls
                : 0;

            QuantumSharedConflict.moveColdPending(prev, curr);

            if (step.currentIndex >= 0 && step.currentIndex < 3) {
                TrackingPending currPath = paths[step.currentIndex];
                assertEquals(
                    currMarksBefore + 1,
                    currPath.markColdCalls,
                    "current grid must always be marked mayHaveColdPending on transfer");
                int expectedDelta = step.previousIndex == step.currentIndex ? 2 : 1;
                assertEquals(
                    currRecalcsBefore + expectedDelta,
                    currPath.recalcCalls,
                    "current grid must recalculate shared controller after transfer");
                assertEquals(
                    ControllerState.CONTROLLER_CONFLICT,
                    QuantumSharedConflict.resolve(ControllerState.CONTROLLER_ONLINE, step.currentStandalone, currPath),
                    "marked destination grid must resolve to CONTROLLER_CONFLICT until cold pending clears");
            }
            if (step.previousIndex >= 0 && step.previousIndex < 3 && step.previousIndex != step.currentIndex) {
                assertEquals(
                    prevRecalcsBefore + 1,
                    paths[step.previousIndex].recalcCalls,
                    "previous grid must recalculate shared controller when cold pending moves away");
            }

            // Inventory blocking query must be safe on null and non-Pending grids.
            if (curr == null || curr == plainGrid) {
                assertFalse(QuantumSharedConflict.blocksInventory(curr));
            }
        }
    }

    // -------------------------------------------------------------------------
    // Invariant 3 (3463aba, 06bb9c0, cd45fef): Uplink revocation blocks inventory
    // immediately without tearing down authorized native adjacent cables
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    @SuppressWarnings("unchecked")
    void uplinkRevocationBlocksInventoryImmediatelyWithoutTearingDownAuthorizedAdjacentCables(
        @ForAll boolean uplinkActive, @ForAll boolean cuttingUplink, @ForAll boolean branchLeaving,
        @ForAll boolean actorGrantedBuild, @ForAll boolean adjacentIsQuantumPeer,
        @ForAll boolean adjacentMatchesDirection, @ForAll ForgeDirection rawDirection, @ForAll boolean high)
        throws Exception {
        ForgeDirection direction = rawDirection == ForgeDirection.UNKNOWN ? ForgeDirection.EAST : rawDirection;
        boolean previousSafety = Config.quantumSafetyEnabled;
        Config.quantumSafetyEnabled = true;
        QuantumConnectionSecurity.clearConnections();

        int dim = 37310;
        Map<Integer, WorldServer> worlds = (Map<Integer, WorldServer>) field(DimensionManager.class, "worlds")
            .get(null);
        WorldServer previousWorld = null;
        FixtureWorld world = null;
        try {
            // Part A: Immediate shared-inventory blocking on uplink revocation vs. leaving-branch exemption (3463aba,
            // 06bb9c0).
            TrackingPending path = new TrackingPending();
            QuantumSharedBridgeHub hub = (QuantumSharedBridgeHub) allocate(QuantumSharedBridgeHub.class);
            Map<TileEntityNetworkQuantumNode, QuantumSharedBridgeHub.Branch> members = new IdentityHashMap<>();
            field(QuantumSharedBridgeHub.class, "members").set(hub, members);

            List<IGridConnection> relayEdges = new ArrayList<>();
            List<IGridConnection> centerEdges = new ArrayList<>();
            List<IGridConnection> targetEdges = new ArrayList<>();
            IGridNode[] relayRef = new IGridNode[1];
            IGrid[] gridRef = new IGrid[1];
            IGrid grid = (IGrid) Proxy
                .newProxyInstance(IGrid.class.getClassLoader(), new Class<?>[] { IGrid.class }, (p, m, a) -> {
                    if ("getCache".equals(m.getName()) && a[0] == IPathingGrid.class) return path;
                    if ("isEmpty".equals(m.getName())) return false;
                    if ("getMachinesClasses".equals(m.getName()))
                        return new ReadOnlyCollection<>(Collections.singleton(QuantumSharedBridgeHub.class));
                    if ("getMachines".equals(m.getName()))
                        return new MachineSet(QuantumSharedBridgeHub.class, Collections.singletonList(relayRef[0]));
                    return null;
                });
            gridRef[0] = grid;
            IGridNode relayNode = connectedNode(hub, grid, relayEdges);
            IGridNode centerNode = connectedNode(new PlainHost(), grid, centerEdges);
            IGridNode targetNode = connectedNode(new PlainHost(), grid, targetEdges);
            relayRef[0] = relayNode;
            field(QuantumSharedBridgeHub.class, "node").set(hub, relayNode);
            field(QuantumSharedBridgeHub.class, "target").set(hub, targetNode);
            field(QuantumSharedBridgeHub.class, "cuttingUplink").setBoolean(hub, cuttingUplink);

            IGridConnection branchEdge = edge(centerNode, relayNode);
            centerEdges.add(branchEdge);
            relayEdges.add(branchEdge);
            if (uplinkActive) {
                IGridConnection uplinkEdge = edge(relayNode, targetNode);
                relayEdges.add(uplinkEdge);
                targetEdges.add(uplinkEdge);
                field(QuantumSharedBridgeHub.class, "uplink").set(hub, uplinkEdge);
            }

            QuantumSharedBridgeHub.Branch branch = (QuantumSharedBridgeHub.Branch) allocate(
                QuantumSharedBridgeHub.Branch.class);
            field(QuantumSharedBridgeHub.Branch.class, "hub").set(branch, hub);
            field(QuantumSharedBridgeHub.Branch.class, "center").set(branch, centerNode);
            field(QuantumSharedBridgeHub.Branch.class, "edge").set(branch, branchEdge);
            field(QuantumSharedBridgeHub.Branch.class, "leaving").setBoolean(branch, branchLeaving);
            TileEntityNetworkQuantumNode ownerStub = (TileEntityNetworkQuantumNode) allocate(MaintenanceNode.class);
            members.put(ownerStub, branch);

            QuantumSharedConflict.update(grid);
            boolean expectedBlocked = (cuttingUplink || !uplinkActive) && !branchLeaving;
            assertEquals(
                expectedBlocked,
                QuantumSharedConflict.blocksInventory(grid),
                "uplink revocation or absence must immediately block shared inventory iff a non-leaving branch exists");
            assertEquals(1, path.recalcCalls, "update must immediately trigger shared controller recalculation");
            assertEquals(
                expectedBlocked ? ControllerState.CONTROLLER_CONFLICT : ControllerState.CONTROLLER_ONLINE,
                QuantumSharedConflict.resolve(ControllerState.CONTROLLER_ONLINE, expectedBlocked, path));

            // Part B: Authorized native adjacent cable remains permitted without override even when uplink is revoked
            // (cd45fef).
            world = world();
            world.provider.dimensionId = dim;
            previousWorld = worlds.put(dim, world);

            Grid anchorGrid = new Grid();
            Controller anchorCtrl = controller(world, 0, anchorGrid);
            QuantumNetworkSecurityRegistry.get(world)
                .setSafety(world, component(world, 0), true);
            Provider provider = new Provider();
            provider.granted = actorGrantedBuild;
            anchorGrid.add(provider.host);

            int cx = 4, cy = high ? 2048 : 64, cz = 4;
            int ax = cx + direction.offsetX, ay = cy + direction.offsetY, az = cz + direction.offsetZ;

            AdjBus localBus = new AdjBus();
            localBus.setWorldObj(world);
            localBus.xCoord = cx;
            localBus.yCoord = cy;
            localBus.zCoord = cz;

            QuantumNodePart centerPart = (QuantumNodePart) allocate(QuantumNodePart.class);
            MaintenanceNode owner = (MaintenanceNode) allocate(MaintenanceNode.class);
            owner.setWorldObj(world);
            field(TileEntityNetworkQuantumNode.class, "anchorDim").setInt(owner, dim);
            field(TileEntityNetworkQuantumNode.class, "anchorX").setInt(owner, 0);
            field(TileEntityNetworkQuantumNode.class, "anchorY").setInt(owner, 64);
            field(TileEntityNetworkQuantumNode.class, "anchorZ").setInt(owner, 0);
            field(QuantumNodePart.class, "quantumNode").set(centerPart, owner);

            Grid localGrid = new Grid();
            IGridNode localCenterNode = localGrid.add(centerPart);
            owner.nativeNode = localCenterNode;
            localBus.centerPart = centerPart;
            localBus.centerNode = localCenterNode;
            field(appeng.parts.AEBasePart.class, "host").set(centerPart, localBus);
            field(appeng.parts.AEBasePart.class, "tile").set(centerPart, localBus);
            field(appeng.parts.AEBasePart.class, "proxy")
                .set(centerPart, new FixedNodeProxy(centerPart, localCenterNode));

            IGridNode peerNode;
            TileEntity adjacentTile;
            if (adjacentIsQuantumPeer) {
                MaintenanceNode peerQuantum = (MaintenanceNode) allocate(MaintenanceNode.class);
                peerQuantum.setWorldObj(world);
                peerNode = localGrid.add(peerQuantum);
                peerQuantum.nativeNode = peerNode;
                AdjHostTile hostTile = new AdjHostTile(
                    peerNode,
                    adjacentMatchesDirection ? direction.getOpposite() : direction);
                hostTile.setWorldObj(world);
                hostTile.xCoord = ax;
                hostTile.yCoord = ay;
                hostTile.zCoord = az;
                adjacentTile = hostTile;
            } else {
                PlainHost cable = new PlainHost();
                peerNode = localGrid.add(cable);
                AdjHostTile hostTile = new AdjHostTile(
                    peerNode,
                    adjacentMatchesDirection ? direction.getOpposite() : direction);
                hostTile.setWorldObj(world);
                hostTile.xCoord = ax;
                hostTile.yCoord = ay;
                hostTile.zCoord = az;
                adjacentTile = hostTile;
            }

            Chunk chunk = new Chunk(world, 0, 0);
            chunk.isChunkLoaded = true;
            chunk.chunkTileEntityMap.put(new ChunkPosition(cx & 15, cy, cz & 15), localBus);
            chunk.chunkTileEntityMap.put(new ChunkPosition(ax & 15, ay, az & 15), adjacentTile);
            world.theChunkProviderServer = (ChunkProviderServer) allocate(ChunkProviderServer.class);
            world.theChunkProviderServer.loadedChunkHashMap = new LongHashMap();
            world.theChunkProviderServer.loadedChunkHashMap.add(ChunkCoordIntPair.chunkXZ2Int(0, 0), chunk);

            // A loaded column alone cannot authorize access to a dormant vertical neighbor.
            world.tiles.put(QuantumControllerRegistry.pack(cx, cy, cz), localBus);
            assertNull(QuantumSharedColdAdmission.loadedTile(world, ax, ay, az));
            world.tiles.put(QuantumControllerRegistry.pack(ax, ay, az), adjacentTile);
            assertSame(adjacentTile, QuantumSharedColdAdmission.loadedTile(world, ax, ay, az));

            boolean expectedAdjacentPermitted = !adjacentIsQuantumPeer && adjacentMatchesDirection && actorGrantedBuild;
            assertEquals(
                expectedAdjacentPermitted,
                QuantumConnectionSecurity.permitsPhysicalSideWithoutOverride(localCenterNode, peerNode, direction),
                "physical adjacent check must preserve authorized native cables and reject quantum/mismatched/unauthorized peers");
            // Symmetry with opposite direction when endpoints are swapped.
            assertEquals(
                expectedAdjacentPermitted,
                QuantumConnectionSecurity
                    .permitsPhysicalSideWithoutOverride(peerNode, localCenterNode, direction.getOpposite()),
                "permitsPhysicalSideWithoutOverride must be symmetric with opposite direction");
            assertNotNull(anchorCtrl);
        } finally {
            if (world != null) QuantumSecurityScopeIndex.worldUnloading(world);
            if (previousWorld == null) worlds.remove(dim);
            else worlds.put(dim, previousWorld);
            QuantumConnectionSecurity.clearConnections();
            Config.quantumSafetyEnabled = previousSafety;
        }
    }

    // -------------------------------------------------------------------------
    // Invariant 4 (42a1df2, ddf6124, 8ba3ac1): QuantumSecurityScopeIndex
    // incremental add/remove/anchor-change matches full-scan & worldUnloading
    // -------------------------------------------------------------------------

    static final class ScopeOp {

        final int kind; // 0=addCtrl, 1=addOwnerNode, 2=removeNode, 3=changeAnchor, 4=clearAnchor
        final int target;
        final int dim;
        final int x;

        ScopeOp(int kind, int target, int dim, int x) {
            this.kind = kind;
            this.target = target;
            this.dim = dim;
            this.x = x;
        }
    }

    @Provide
    Arbitrary<List<ScopeOp>> scopeOps() {
        Arbitrary<Integer> kind = Arbitraries.integers()
            .between(0, 4);
        Arbitrary<Integer> target = Arbitraries.integers()
            .between(0, 5);
        Arbitrary<Integer> dim = Arbitraries.integers()
            .between(-2, 2);
        Arbitrary<Integer> x = Arbitraries.integers()
            .between(0, 3);
        Arbitrary<ScopeOp> op = kind
            .flatMap(k -> target.flatMap(t -> dim.flatMap(d -> x.map(xv -> new ScopeOp(k, t, d, xv)))));
        return op.list()
            .ofMinSize(2)
            .ofMaxSize(24);
    }

    @Property(tries = 200)
    void securityScopeIndexIncrementalMutationsMatchFullScanOracleAndPurgeOnWorldUnload(
        @ForAll("scopeOps") List<ScopeOp> ops, @ForAll @IntRange(min = -5, max = 5) int sharedDimId) throws Exception {
        FixtureWorld worldA = world();
        FixtureWorld worldB = world();
        worldA.provider.dimensionId = sharedDimId;
        worldB.provider.dimensionId = sharedDimId;

        QuantumSecurityScopeIndex index = null;
        List<IGridNode> liveNodes = new ArrayList<>();
        Set<IGridNode> liveControllers = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<IGridNode, MaintenanceNode> liveOwnerNodes = new IdentityHashMap<>();
        MaintenanceNode[] owners = new MaintenanceNode[6];
        Controller[] controllers = new Controller[6];

        try {
            for (int i = 0; i < 6; i++) {
                MaintenanceNode owner = (MaintenanceNode) allocate(MaintenanceNode.class);
                FixtureWorld ownerWorld = (i % 2 == 0) ? worldA : worldB;
                owner.setWorldObj(ownerWorld);
                owner.xCoord = i * 16;
                owner.yCoord = 64;
                owner.zCoord = 0;
                field(TileEntityNetworkQuantumNode.class, "anchorDim").setInt(owner, sharedDimId);
                field(TileEntityNetworkQuantumNode.class, "anchorX").setInt(owner, i);
                field(TileEntityNetworkQuantumNode.class, "anchorY").setInt(owner, 64);
                field(TileEntityNetworkQuantumNode.class, "anchorZ").setInt(owner, 0);
                field(TileEntityNetworkQuantumNode.class, "anchorGeneration").set(owner, "gen-" + i);
                owners[i] = owner;

                Controller ctrl = (Controller) allocate(Controller.class);
                ctrl.setWorldObj(ownerWorld);
                ctrl.xCoord = i * 16 + 1;
                ctrl.yCoord = 64;
                controllers[i] = ctrl;
            }

            for (ScopeOp op : ops) {
                switch (op.kind) {
                    case 0: {
                        Controller ctrl = controllers[op.target];
                        IGridNode node = simpleNode(ctrl);
                        index = QuantumSecurityScopeIndex.withMember(index, node);
                        liveNodes.add(node);
                        liveControllers.add(node);
                        break;
                    }
                    case 1: {
                        MaintenanceNode owner = owners[op.target];
                        IGridNode node = simpleNode(owner);
                        index = QuantumSecurityScopeIndex.withMember(index, node);
                        liveNodes.add(node);
                        liveOwnerNodes.put(node, owner);
                        break;
                    }
                    case 2: {
                        if (!liveNodes.isEmpty()) {
                            int removeIdx = Math.floorMod(op.target, liveNodes.size());
                            IGridNode removed = liveNodes.remove(removeIdx);
                            liveControllers.remove(removed);
                            liveOwnerNodes.remove(removed);
                            if (index != null) index.remove(removed);
                        }
                        break;
                    }
                    case 3: {
                        MaintenanceNode owner = owners[op.target];
                        field(TileEntityNetworkQuantumNode.class, "anchorDim").setInt(owner, op.dim);
                        field(TileEntityNetworkQuantumNode.class, "anchorX").setInt(owner, op.x);
                        field(TileEntityNetworkQuantumNode.class, "anchorY").setInt(owner, 64);
                        field(TileEntityNetworkQuantumNode.class, "anchorZ").setInt(owner, 0);
                        field(TileEntityNetworkQuantumNode.class, "anchorGeneration").set(owner, "gen-edit");
                        QuantumSecurityScopeIndex.anchorChanged(owner);
                        break;
                    }
                    case 4: {
                        MaintenanceNode owner = owners[op.target];
                        field(TileEntityNetworkQuantumNode.class, "anchorDim").setInt(owner, 0);
                        field(TileEntityNetworkQuantumNode.class, "anchorX").setInt(owner, 0);
                        field(TileEntityNetworkQuantumNode.class, "anchorY").setInt(owner, -1);
                        field(TileEntityNetworkQuantumNode.class, "anchorZ").setInt(owner, 0);
                        field(TileEntityNetworkQuantumNode.class, "anchorGeneration").set(owner, "");
                        QuantumSecurityScopeIndex.anchorChanged(owner);
                        break;
                    }
                    default:
                        break;
                }

                // Full-scan oracle comparison after every single mutation.
                Set<AnchorKey> expectedAnchors = new HashSet<>();
                boolean expectedHasBound = false;
                for (MaintenanceNode owner : liveOwnerNodes.values()) {
                    if (owner.hasAnchor()) {
                        expectedAnchors.add(
                            new AnchorKey(
                                owner.getAnchorDim(),
                                owner.getAnchorX(),
                                owner.getAnchorY(),
                                owner.getAnchorZ()));
                        expectedHasBound = true;
                    }
                }
                if (index != null) {
                    assertEquals(
                        expectedAnchors,
                        new HashSet<>(index.anchors()),
                        "incremental anchors() must match full-scan oracle");
                    assertEquals(
                        !liveOwnerNodes.isEmpty(),
                        index.hasQuantumMembers(),
                        "hasQuantumMembers() must match live owner membership");
                    assertEquals(
                        expectedHasBound,
                        index.hasBoundQuantumMembers(),
                        "hasBoundQuantumMembers() must match live bound owners");
                    Set<IGridNode> actualCtrls = Collections.newSetFromMap(new IdentityHashMap<>());
                    for (QuantumSecurityScopeIndex.ControllerMember m : index.controllers()) {
                        actualCtrls.add(m.node);
                    }
                    assertEquals(liveControllers, actualCtrls, "incremental controllers() must match full-scan oracle");
                }
            }

            // World unload isolation: unloading worldA must purge ONLY worldA's owners while keeping worldB's owners
            // even though both share the exact same dimensionId.
            Set<TileEntityNetworkQuantumNode> expectedWorldBOwners = Collections.newSetFromMap(new IdentityHashMap<>());
            for (MaintenanceNode owner : liveOwnerNodes.values()) {
                if (owner.getWorldObj() == worldB) expectedWorldBOwners.add(owner);
            }

            QuantumSecurityScopeIndex.worldUnloading(worldA);
            Set<TileEntityNetworkQuantumNode> remainingLoaded = Collections.newSetFromMap(new IdentityHashMap<>());
            for (TileEntityNetworkQuantumNode loaded : QuantumSecurityScopeIndex.loadedOwners()) {
                assertFalse(
                    loaded.getWorldObj() == worldA,
                    "worldUnloading(worldA) must purge every loaded owner belonging to worldA");
                if (loaded.getWorldObj() == worldB) remainingLoaded.add(loaded);
            }
            assertEquals(
                expectedWorldBOwners,
                remainingLoaded,
                "worldUnloading(worldA) must preserve every live owner on worldB at the same dimensionId");
        } finally {
            if (index != null) {
                for (IGridNode node : liveNodes) index.remove(node);
            }
            QuantumSecurityScopeIndex.worldUnloading(worldA);
            QuantumSecurityScopeIndex.worldUnloading(worldB);
        }
    }

    // -------------------------------------------------------------------------
    // Minimal pure-Java fixtures
    // -------------------------------------------------------------------------

    private static final class TrackingPending implements IPathingGrid, QuantumSharedConflict.Pending {

        boolean coldPending;
        boolean blocked;
        int recalcCalls;
        int markColdCalls;

        @Override
        public void gtswn$recalculateSharedController() {
            recalcCalls++;
        }

        @Override
        public boolean gtswn$hasColdPending() {
            return coldPending;
        }

        @Override
        public void gtswn$markMayHaveColdPending() {
            markColdCalls++;
            coldPending = true;
        }

        @Override
        public boolean gtswn$blocksSharedInventory() {
            return blocked;
        }

        @Override
        public void gtswn$setSharedInventoryBlocked(boolean standalone) {
            blocked = standalone;
        }

        @Override
        public void gtswn$beginSharedInventoryChange() {}

        @Override
        public void gtswn$endSharedInventoryChange() {}

        @Override
        public boolean isNetworkBooting() {
            return false;
        }

        @Override
        public ControllerState getControllerState() {
            return ControllerState.CONTROLLER_ONLINE;
        }

        @Override
        public void repath() {}

        @Override
        public void onUpdateTick() {}

        @Override
        public void removeNode(IGridNode gridNode, IGridHost machine) {}

        @Override
        public void addNode(IGridNode gridNode, IGridHost machine) {}

        @Override
        public void onSplit(appeng.api.networking.IGridStorage destinationStorage) {}

        @Override
        public void onJoin(appeng.api.networking.IGridStorage sourceStorage) {}

        @Override
        public void populateGridStorage(appeng.api.networking.IGridStorage destinationStorage) {}
    }

    private static final class PlainHost implements IGridHost {

        @Override
        public IGridNode getGridNode(ForgeDirection dir) {
            return null;
        }

        @Override
        public AECableType getCableConnectionType(ForgeDirection dir) {
            return AECableType.SMART;
        }

        @Override
        public void securityBreak() {}
    }

    private static final class AdjBus extends TileCableBus {

        QuantumNodePart centerPart;
        IGridNode centerNode;

        @Override
        public IPart getPart(ForgeDirection side) {
            return side == ForgeDirection.UNKNOWN ? centerPart : null;
        }

        @Override
        public IGridNode getGridNode(ForgeDirection dir) {
            return centerNode;
        }
    }

    private static final class AdjHostTile extends TileEntity implements IGridHost {

        private final IGridNode peerNode;
        private final ForgeDirection expectedSide;

        AdjHostTile(IGridNode peerNode, ForgeDirection expectedSide) {
            this.peerNode = peerNode;
            this.expectedSide = expectedSide;
        }

        @Override
        public IGridNode getGridNode(ForgeDirection dir) {
            return dir == expectedSide ? peerNode : null;
        }

        @Override
        public AECableType getCableConnectionType(ForgeDirection dir) {
            return AECableType.SMART;
        }

        @Override
        public void securityBreak() {}
    }

    private static final class FixedNodeProxy extends appeng.me.helpers.AENetworkProxy {

        private final IGridNode fixed;

        FixedNodeProxy(QuantumNodePart part, IGridNode fixed) {
            super(part, "part", null, true);
            this.fixed = fixed;
        }

        @Override
        public IGridNode getNode() {
            return fixed;
        }
    }

    private static final class MachineSet extends ReadOnlyCollection<IGridNode> implements IMachineSet {

        private final Class<? extends IGridHost> type;

        MachineSet(Class<? extends IGridHost> type, List<IGridNode> nodes) {
            super(nodes);
            this.type = type;
        }

        @Override
        public Class<? extends IGridHost> getMachineClass() {
            return type;
        }
    }

    private static IGrid gridWithPathing(IPathingGrid pathing) {
        return (IGrid) Proxy.newProxyInstance(
            IGrid.class.getClassLoader(),
            new Class<?>[] { IGrid.class },
            (p, m, a) -> "getCache".equals(m.getName()) && a[0] == IPathingGrid.class ? pathing : null);
    }

    private static IGridNode simpleNode(IGridHost host) {
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> {
                if ("getMachine".equals(method.getName())) return host;
                if ("equals".equals(method.getName())) return proxy == args[0];
                if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                return null;
            });
    }

    private static IGridNode connectedNode(IGridHost host, IGrid grid, List<IGridConnection> edges) {
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> {
                if ("getMachine".equals(method.getName())) return host;
                if ("getGrid".equals(method.getName())) return grid;
                if ("getConnections".equals(method.getName())) return new ReadOnlyCollection<>(edges);
                if ("equals".equals(method.getName())) return proxy == args[0];
                if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                return null;
            });
    }

    private static IGridConnection edge(IGridNode a, IGridNode b) {
        return (IGridConnection) Proxy.newProxyInstance(
            IGridConnection.class.getClassLoader(),
            new Class<?>[] { IGridConnection.class },
            (proxy, method, args) -> {
                if ("a".equals(method.getName())) return a;
                if ("b".equals(method.getName())) return b;
                if ("equals".equals(method.getName())) return proxy == args[0];
                if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                return null;
            });
    }
}
