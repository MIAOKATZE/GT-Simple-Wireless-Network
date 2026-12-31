// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.gtswn.mixins.ae2.GridPivotAccessor;

import appeng.api.AEApi;
import appeng.api.config.SecurityPermissions;
import appeng.api.exceptions.FailedConnection;
import appeng.api.exceptions.SecurityConnectionException;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.util.DimensionalCoord;
import appeng.me.GridNode;

/** A real, off-world AE node with one upstream edge and one edge per admitted native center. */
public final class QuantumSharedBridgeHub implements QuantumGridBridgeHost {

    private static final Map<String, QuantumSharedBridgeHub> HUBS = new HashMap<>();
    private static final Map<TileEntity, QuantumSharedBridgeHub> TARGETS = new IdentityHashMap<>();

    private static final Set<QuantumSharedBridgeHub> COLD = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<QuantumSharedBridgeHub> COLD_REVIEW = Collections.newSetFromMap(new IdentityHashMap<>());
    private QuantumSharedColdAdmission.Anchor joiningCold;
    private boolean coldGrafts;
    private long rejectedMemberTick = Long.MIN_VALUE;
    private long rejectedMemberTopology;
    private long rejectedMemberPolicy;
    private final String generation;
    private final Map<TileEntityNetworkQuantumNode, Branch> members = new IdentityHashMap<>();
    private AnchorKey key;
    private final QuantumSharedHubResidency residency;
    private final QuantumSharedHubData saved;
    private static boolean clearingRuntime;
    private IGridNode node;
    private IGridNode target;
    private IGridNode joiningCenter;
    private IGridNode joiningAnchor;
    private IGrid announcedGrid;
    private IGridConnection uplink;
    private QuantumSecurityFailure lastDenial;
    private boolean editing, cuttingUplink;

    public static final class Branch {

        private final QuantumSharedBridgeHub hub;
        private final TileEntityNetworkQuantumNode owner;
        private final IGridNode center;
        private final IGridConnection edge;
        private boolean leaving;

        private Branch(QuantumSharedBridgeHub hub, TileEntityNetworkQuantumNode owner, IGridNode center,
            IGridConnection edge) {
            this.hub = hub;
            this.owner = owner;
            this.center = center;
            this.edge = edge;
        }

        public IGridConnection edge() {
            return edge;
        }

        public IGridNode target() {
            if (!hub.liveUplink() || !(hub.target.getMachine() instanceof TileEntity)) return null;
            TileEntity controller = (TileEntity) hub.target.getMachine();
            return isLoadedController(controller, controller.getWorldObj()) ? hub.target : null;
        }

        public boolean live() {
            return hub.members.get(owner) == this && reciprocal(edge);
        }

        public boolean linked() {
            return !leaving && live()
                && hub.matches(owner)
                && hub.liveUplink()
                && center.getGrid() == hub.target.getGrid();
        }

        public void dropUplink() {
            hub.dropUplink();
        }

        public boolean leave() {
            if (leaving) return false;
            hub.remove(this);
            return true;
        }

        public boolean prepareNativeCenterRemoval() {
            return hub.prepareNativeCenterRemoval(this);
        }

        public void finishNativeCenterRemoval() {
            leaving = false;
            owner.wakeNativePart();
        }

        public boolean move(AnchorKey destination, String generation) {
            return live() && hub.move(owner, destination, generation);
        }
    }

    private QuantumSharedBridgeHub(String generation, AnchorKey key, IGridNode anchor) {
        this(generation, key, new DimensionalCoord((TileEntity) anchor.getMachine()));
    }

    private QuantumSharedBridgeHub(String generation, AnchorKey key, DimensionalCoord location) {
        this.generation = generation;
        this.key = key;
        this.residency = new QuantumSharedHubResidency(location);
        this.node = AEApi.instance()
            .createGridNode(this);
        this.saved = QuantumSharedHubData.get(location.getWorld());
        if (saved != null) saved.restore(generation, node);
    }

    /** Only a live, validated anchor can create a record, including the first join of an old save. */
    private void remember() {
        if (saved == null || clearingRuntime || cuttingUplink || !liveUplink()) return;
        World world = target.getWorld();
        if (world != null && QuantumControllerRegistry.get(world)
            .isStoredCanonical(QuantumControllerRegistry.pack(key.getX(), key.getY(), key.getZ()), generation))
            saved.remember(generation, node);
    }

    private static Branch branch(IGridNode center) {
        if (center == null) return null;
        TileEntityNetworkQuantumNode owner = QuantumNodeTypes.core(center.getMachine());
        Branch found = owner == null ? null : owner.sharedBridgeBranch();
        return found != null && found.center == center && found.live() ? found : null;
    }

    public static IGridNode relayFor(IGridNode center) {
        Branch branch = branch(center);
        return branch == null ? null : branch.hub.node;
    }

    public static IGridConnection branchFor(IGridNode center) {
        Branch branch = branch(center);
        return branch == null ? null : branch.edge;
    }

    public static IGridConnection uplinkFor(IGridNode relay) {
        if (!isRelay(relay)) return null;
        QuantumSharedBridgeHub hub = (QuantumSharedBridgeHub) relay.getMachine();
        return hub.liveUplink() ? hub.uplink : null;
    }

    public static boolean isRelay(IGridNode node) {
        return node != null && node.getMachine() instanceof QuantumSharedBridgeHub
            && ((QuantumSharedBridgeHub) node.getMachine()).node == node;
    }

    static AnchorKey anchorKey(IGridHost host) {
        return host instanceof QuantumSharedBridgeHub hub && hub.node != null ? hub.key : null;
    }

    static boolean removeOverriddenUplink(IGridConnection edge) {
        if (edge == null) return false;
        QuantumSharedBridgeHub hub = null;
        if (isRelay(edge.a())) hub = (QuantumSharedBridgeHub) edge.a()
            .getMachine();
        else if (isRelay(edge.b())) hub = (QuantumSharedBridgeHub) edge.b()
            .getMachine();
        if (hub == null || hub.uplink != edge) return false;
        hub.dropUplink(true);
        return true;
    }

    /** Native cache recalc asks only the occupied hub nodes AE already indexes on this Grid. */
    public static boolean standaloneConflicts(IGrid grid) {
        return standaloneConflicts(grid, null);
    }

    static boolean standaloneConflicts(IGrid grid, QuantumSharedBridgeHub movingRelay) {
        if (grid == null || grid.isEmpty()
            || !grid.getMachinesClasses()
                .contains(QuantumSharedBridgeHub.class))
            return false;
        for (IGridNode candidate : grid.getMachines(QuantumSharedBridgeHub.class)) {
            if (!isRelay(candidate) || candidate.getGrid() != grid) continue;
            QuantumSharedBridgeHub hub = (QuantumSharedBridgeHub) candidate.getMachine();
            // During native propagation a reciprocal uplink survives its endpoints moving at different times.
            if (!hub.cuttingUplink && (movingRelay == null ? hub.liveUplink() : reciprocal(hub.uplink))) continue;
            for (Branch branch : hub.members.values()) {
                // AE may move the relay before visiting its still attached centers.
                if (!branch.leaving && (hub == movingRelay || branch.center.getGrid() == grid)
                    && reciprocal(branch.edge)) return true;
            }
        }
        return false;
    }

    private static void signalConflict(IGrid first, IGrid next) {
        if (first != null && !first.isEmpty()) QuantumSharedConflict.update(first);
        if (next != null && next != first && !next.isEmpty()) QuantumSharedConflict.update(next);
    }

    private static AnchorKey key(TileEntityNetworkQuantumNode owner) {
        return new AnchorKey(owner.getAnchorDim(), owner.getAnchorX(), owner.getAnchorY(), owner.getAnchorZ());
    }

    private boolean matches(TileEntityNetworkQuantumNode owner) {
        return generation.equals(owner.getAnchorGeneration()) && key.getDimension() == owner.getAnchorDim()
            && key.getX() == owner.getAnchorX()
            && key.getY() == owner.getAnchorY()
            && key.getZ() == owner.getAnchorZ();
    }

    private static boolean isLoadedController(TileEntity controller, World world) {
        return world != null && !controller.isInvalid()
            && world.blockExists(controller.xCoord, controller.yCoord, controller.zCoord)
            && world.getTileEntity(controller.xCoord, controller.yCoord, controller.zCoord) == controller;
    }

    public static Branch join(TileEntityNetworkQuantumNode owner, IGridNode center, IGridNode anchor)
        throws FailedConnection {
        String generation = owner.getAnchorGeneration();
        if (generation.isEmpty() || !(anchor.getMachine() instanceof TileEntity)) {
            owner.sharedBridgeRecordDenial(QuantumSecurityFailure.INVALID_TARGET);
            throw new SecurityConnectionException();
        }
        TileEntity controller = (TileEntity) anchor.getMachine();
        World world = controller.getWorldObj();
        if (!isLoadedController(controller, world) || world.provider.dimensionId != owner.getAnchorDim()
            || controller.xCoord != owner.getAnchorX()
            || controller.yCoord != owner.getAnchorY()
            || controller.zCoord != owner.getAnchorZ()
            || !QuantumControllerRegistry.get(world)
                .isCurrentController(
                    world,
                    QuantumControllerRegistry.pack(controller.xCoord, controller.yCoord, controller.zCoord))) {
            owner.sharedBridgeRecordDenial(QuantumSecurityFailure.INVALID_TARGET);
            throw new SecurityConnectionException();
        }
        QuantumSharedBridgeHub hub = HUBS.get(generation);
        if (hub == null) {
            hub = new QuantumSharedBridgeHub(generation, key(owner), anchor);
            HUBS.put(generation, hub);
        }
        if (!hub.matches(owner) || hub.editing) {
            hub.denied(owner, QuantumSecurityFailure.TOPOLOGY_DISCONNECTED);
            throw new SecurityConnectionException();
        }
        Branch present = hub.members.get(owner);
        hub.editing = true;
        try {
            boolean opened = !hub.liveUplink() || hub.target != anchor;
            if (opened) hub.open(owner, center, anchor);
            if (present != null) {
                if (present.center != center || !present.live()) throw new SecurityConnectionException();
                if (opened) hub.remember();
                return present;
            }
            if (!opened) {
                QuantumSecurityFailure failure = owner.sharedBridgeAuthorization(center, hub.node);
                if (failure != QuantumSecurityFailure.NONE) {
                    hub.denied(owner, failure);
                    throw new SecurityConnectionException();
                }
            }
            if (!preservesMemberNativePermission(center, hub.node)) {
                hub.denied(owner, QuantumSecurityFailure.BUILD_REQUIRED);
                throw new SecurityConnectionException();
            }
            IGridConnection edge;
            hub.joiningCenter = center;
            try {
                edge = AEApi.instance()
                    .createGridConnection(center, hub.node);
            } catch (SecurityConnectionException failureAtBranch) {
                hub.denied(owner, QuantumSecurityFailure.TOPOLOGY_DISCONNECTED);
                throw failureAtBranch;
            } finally {
                hub.joiningCenter = null;
            }
            if (!hub.liveUplink() || !reciprocal(edge)) {
                keepPivot(hub.node, center, edge);
                destroy(edge);
                hub.denied(owner, QuantumSecurityFailure.TOPOLOGY_DISCONNECTED);
                throw new SecurityConnectionException();
            }
            Branch branch = new Branch(hub, owner, center, edge);
            hub.members.put(owner, branch);
            if (!hub.residency.hasCarrier()) hub.tryCarrier(branch, null, null);
            if (opened) hub.remember();
            return branch;
        } finally {
            hub.editing = false;
            hub.retireIfEmpty();
        }
    }

    public static Branch joinDormant(TileEntityNetworkQuantumNode owner, IGridNode center,
        QuantumSharedColdAdmission.Anchor anchor) throws FailedConnection {
        if (center == null || owner.sharedHubLoadedCarrierLocation(center, null) == null) return null;
        String generation = owner.getAnchorGeneration();
        QuantumSharedBridgeHub hub = HUBS.get(generation);
        if (hub != null && (hub.editing || !hub.matches(owner) || hub.liveUplink())) return null;
        long tick = MinecraftServer.getServer()
            .getTickCounter();
        long topology = QuantumSecurityTopology.current();
        long policy = QuantumPolicyEpoch.current();
        boolean reviewMembers = hub != null && !hub.coldGrafts;
        if (reviewMembers && tick == hub.rejectedMemberTick
            && topology == hub.rejectedMemberTopology
            && policy == hub.rejectedMemberPolicy) return null;
        if (!TileEntityNetworkQuantumNode.hasSharedColdConnectionBudget()
            || reviewMembers && !owner.canCheckSharedColdMembers()) return null;
        IGridNode existing = hub == null ? null : hub.node;
        if (!QuantumSharedColdAdmission.permitted(owner, center, existing, anchor)) return null;
        if (reviewMembers) {
            TileEntityNetworkQuantumNode.recordSharedColdMemberProof();
            // Existing hot branches cannot lend an unverified source to a new cold admission.
            for (Branch member : hub.members.values()) {
                if (!member.live()
                    || !QuantumSharedColdAdmission.permitted(member.owner, member.center, existing, anchor)) {
                    // Share only this tick's denial. Live native construction still checks current permissions.
                    hub.rejectedMemberTick = tick;
                    hub.rejectedMemberTopology = topology;
                    hub.rejectedMemberPolicy = policy;
                    return null;
                }
            }
        }
        if (!owner.reserveSharedColdAttempt()) return null;
        if (hub == null) {
            hub = new QuantumSharedBridgeHub(
                generation,
                anchor.key,
                owner.sharedHubLoadedCarrierLocation(center, null));
            hub.node.setPlayerID(center.getPlayerID());
            HUBS.put(generation, hub);
        }
        hub.editing = true;
        hub.joiningCenter = center;
        hub.joiningCold = anchor;
        try {
            IGridConnection edge = AEApi.instance()
                .createGridConnection(center, hub.node);
            if (!reciprocal(edge) || hub.liveUplink()) {
                if (hub.members.isEmpty()) keepPivot(center, hub.node, edge);
                else keepPivot(hub.node, center, edge);
                destroy(edge);
                return null;
            }
            Branch member = new Branch(hub, owner, center, edge);
            hub.members.put(owner, member);
            if (!hub.residency.hasCarrier()) hub.tryCarrier(member, null, null);
            hub.coldGrafts = true;
            COLD.add(hub);
            signalConflict(null, hub.node.getGrid());
            return member;
        } finally {
            hub.joiningCold = null;
            hub.joiningCenter = null;
            hub.editing = false;
            hub.retireIfEmpty();
        }
    }

    public static boolean isJoiningDormant(IGridNode center, IGridNode relay) {
        if (center == null || !isRelay(relay)) return false;
        QuantumSharedBridgeHub hub = (QuantumSharedBridgeHub) relay.getMachine();
        if (!hub.editing || hub.joiningCenter != center || hub.joiningCold == null || hub.liveUplink()) return false;
        TileEntityNetworkQuantumNode owner = QuantumNodeTypes.core(center.getMachine());
        return owner != null && owner.getCoreGridNode() == center && hub.matches(owner);
    }

    public static boolean permitsDormantConstruction(IGridNode center, IGridNode relay) {
        TileEntityNetworkQuantumNode owner = QuantumNodeTypes.core(center.getMachine());
        return QuantumSharedColdAdmission
            .permitted(owner, center, relay, QuantumSharedColdAdmission.dormantAnchor(owner));
    }

    /** Ordinary wires keep their native policy. Reject a foreign authority only at a proof-restored cold graph. */
    public static boolean permitsColdNativeMerge(IGridNode first, IGridNode second) {
        if (COLD.isEmpty()) return true;
        IGrid a = first.getGrid(), b = second.getGrid();
        if (a == b) return true;
        boolean aCold = coldGrid(a), bCold = coldGrid(b);
        if (!aCold && !bCold) return true;
        QuantumSharedColdAdmission.Sources left = QuantumSharedColdAdmission.sources(first, null);
        QuantumSharedColdAdmission.Sources right = QuantumSharedColdAdmission.sources(second, null);
        return left.safe && right.safe
            && (!aCold || right.station == null
                || left.station == right.station
                || left.station == null && openingTo(first, second))
            && (!bCold || left.station == null
                || right.station == left.station
                || right.station == null && openingTo(second, first));
    }

    /** Only the exact uplink whose members open() just checked may bring the original authority back. */
    private static boolean openingTo(IGridNode relay, IGridNode anchor) {
        return isRelay(relay) && ((QuantumSharedBridgeHub) relay.getMachine()).joiningAnchor == anchor;
    }

    private static boolean coldGrid(IGrid grid) {
        if (grid == null || !grid.getMachinesClasses()
            .contains(QuantumSharedBridgeHub.class)) return false;
        for (IGridNode candidate : grid.getMachines(QuantumSharedBridgeHub.class)) {
            if (isRelay(candidate) && candidate.getGrid() == grid && COLD.contains(candidate.getMachine())) return true;
        }
        return false;
    }

    public static void coldSecurityChanged(IGrid grid) {
        if (COLD.isEmpty() || !grid.getMachinesClasses()
            .contains(QuantumSharedBridgeHub.class)) return;
        for (IGridNode candidate : grid.getMachines(QuantumSharedBridgeHub.class)) {
            if (isRelay(candidate) && candidate.getGrid() == grid && COLD.contains(candidate.getMachine()))
                COLD_REVIEW.add((QuantumSharedBridgeHub) candidate.getMachine());
        }
    }

    public static void recheckColdSecurity() {
        if (COLD_REVIEW.isEmpty()) return;
        for (QuantumSharedBridgeHub hub : new ArrayList<>(COLD_REVIEW)) {
            COLD_REVIEW.remove(hub);
            if (!COLD.contains(hub) || hub.node == null || hub.liveUplink()) continue;
            for (Branch member : new ArrayList<>(hub.members.values())) {
                if (member.live() && !QuantumSharedColdAdmission.permitted(
                    member.owner,
                    member.center,
                    hub.node,
                    QuantumSharedColdAdmission.currentAuthority(member.owner))) {
                    member.owner.sharedColdWithdraw(
                        QuantumSharedColdAdmission.explicitlyRevoked(member.owner, member.center, hub.node));
                }
            }
        }
    }

    private void finishColdGrafts() {
        coldGrafts = false;
        rejectedMemberTick = Long.MIN_VALUE;
        COLD.remove(this);
        COLD_REVIEW.remove(this);
    }

    public static boolean coldPendingOn(IGrid grid) {
        if (!grid.getMachinesClasses()
            .contains(QuantumNodePart.class)) return false;
        for (IGridNode candidate : grid.getMachines(QuantumNodePart.class)) {
            TileEntityNetworkQuantumNode owner = QuantumNodeTypes.core(candidate.getMachine());
            if (owner != null && candidate.getGrid() == grid && owner.sharedColdPending()) return true;
        }
        return false;
    }

    public static boolean isJoiningBranch(IGridNode center, IGridNode relay) {
        if (center == null || !isRelay(relay)) return false;
        QuantumSharedBridgeHub hub = (QuantumSharedBridgeHub) relay.getMachine();
        if (hub.joiningCenter != center || !hub.editing || !hub.liveUplink()) return false;
        TileEntityNetworkQuantumNode owner = QuantumNodeTypes.core(center.getMachine());
        return owner != null && owner.getCoreGridNode() == center && hub.matches(owner);
    }

    public static boolean permitsBranchWithoutOverride(IGridNode center, IGridNode relay) {
        TileEntityNetworkQuantumNode owner = QuantumNodeTypes.core(center.getMachine());
        return QuantumConnectionSecurity.permitsSharedBranchWithoutOverride(owner, center, relay);
    }

    static boolean removeOverriddenBranch(IGridConnection edge) {
        // AE pathing may orient the same native edge toward either endpoint.
        Branch branch = branch(edge.a());
        if (branch == null || branch.edge != edge) branch = branch(edge.b());
        if (branch == null || branch.edge != edge || edge.getOtherSide(branch.center) != branch.hub.node) return false;
        branch.owner.sharedBridgeWithdraw(QuantumSecurityFailure.NONE);
        return true;
    }

    private static boolean preservesMemberNativePermission(IGridNode center, IGridNode relay) {
        if (!(center instanceof GridNode) || !(relay instanceof GridNode)) return false;
        if (center.getPlayerID() == relay.getPlayerID() || center.getGrid() == relay.getGrid()) return true;
        long sourceKey = ((GridNode) center).getLastSecurityKey();
        long relayKey = ((GridNode) relay).getLastSecurityKey();
        if (sourceKey == -1 || sourceKey == relayKey
            || !powered(center.getGrid())
            || relayKey != -1 && powered(relay.getGrid())) return true;
        // AE Platform.securityCheck uses the relay actor for this secured-source-only edge.
        // Require that the originating actor would also pass that same native source check.
        if (QuantumConnectionSecurity.bypassesNativeCheck(center, relay)) return true;
        ISecurityGrid security = center.getGrid()
            .getCache(ISecurityGrid.class);
        return security == null || !security.isAvailable()
            || security.hasPermission(center.getPlayerID(), SecurityPermissions.BUILD);
    }

    private static boolean powered(IGrid grid) {
        if (grid == null) return false;
        IEnergyGrid energy = grid.getCache(IEnergyGrid.class);
        return energy != null && energy.isNetworkPowered();
    }

    private void open(TileEntityNetworkQuantumNode starter, IGridNode center, IGridNode anchor)
        throws FailedConnection {
        QuantumSecurityFailure starterFailure = starter.sharedBridgeAuthorization(center, anchor);
        if (starterFailure != QuantumSecurityFailure.NONE || center.getPlayerID() < 0
            || center.getPlayerID() != starter.getNativeOwnerID()) {
            denied(
                starter,
                starterFailure == QuantumSecurityFailure.NONE ? QuantumSecurityFailure.ACTOR_UNKNOWN : starterFailure);
            throw new SecurityConnectionException();
        }
        TileEntity controller = (TileEntity) anchor.getMachine();
        QuantumSharedBridgeHub existing = TARGETS.get(controller);
        if (existing != null && existing != this) {
            denied(starter, QuantumSecurityFailure.TOPOLOGY_DISCONNECTED);
            throw new SecurityConnectionException();
        }
        dropUplink();
        // Authorization of each previously admitted center is fresh and independent of the uplink actor.
        boolean wasOccupied = !members.isEmpty();
        Branch existingStarter = members.get(starter);
        ArrayList<Branch> sideRecovery = null;
        for (Branch branch : new ArrayList<>(members.values())) {
            if (!branch.live()) {
                remove(branch);
                continue;
            }
            if (!matches(branch.owner)) {
                denied(starter, QuantumSecurityFailure.TOPOLOGY_DISCONNECTED);
                throw new SecurityConnectionException();
            }
            QuantumSecurityFailure failure = branch.owner.sharedBridgeAuthorization(branch.center, anchor);
            if (failure == QuantumSecurityFailure.BUILD_REQUIRED || failure == QuantumSecurityFailure.ACTOR_UNKNOWN) {
                denied(branch.owner, failure);
                branch.owner.sharedBridgeWithdraw(failure);
                continue;
            }
            if (failure != QuantumSecurityFailure.NONE) {
                denied(starter, failure);
                throw new SecurityConnectionException();
            }
            if (branch != existingStarter && branch.owner.hasPendingNativeSides()) {
                if (sideRecovery == null) sideRecovery = new ArrayList<>();
                sideRecovery.add(branch);
            }
        }
        if (existingStarter != null && members.get(starter) != existingStarter || wasOccupied && members.isEmpty()) {
            if (existingStarter == null) denied(starter, QuantumSecurityFailure.NETWORK_NOT_READY);
            // The old runtime hub is retired by join's finally block. Retry a fresh admission on its own.
            throw new SecurityConnectionException();
        }
        node.setPlayerID(center.getPlayerID());
        if (node.getGrid() == null) node.updateState();
        // The true native constructor remains authoritative, including reverse-security rejection.
        IGrid before = node.getGrid();
        // Native merge can expose its storage callbacks before the new connection is attached at both ends.
        QuantumSharedConflict.Pending joiningPath = members.isEmpty() ? null
            : QuantumSharedConflict.beginInventoryChange(anchor.getGrid());
        try {
            IGridConnection edge;
            joiningAnchor = anchor;
            try {
                edge = AEApi.instance()
                    .createGridConnection(node, anchor);
            } finally {
                joiningAnchor = null;
            }
            target = anchor;
            uplink = edge;
            TARGETS.put(controller, this);
            finishColdGrafts();
            lastDenial = null;
            signalConflict(before, node.getGrid());
            if (sideRecovery != null) {
                for (Branch branch : sideRecovery) {
                    if (branch.linked()) branch.owner.restoreSidesAfterSharedUplink(branch.center, branch.edge);
                }
            }
        } catch (SecurityConnectionException failureAtUplink) {
            denied(starter, QuantumSecurityFailure.TOPOLOGY_DISCONNECTED);
            throw failureAtUplink;
        } finally {
            if (joiningPath != null) joiningPath.gtswn$endSharedInventoryChange();
        }
    }

    private boolean move(TileEntityNetworkQuantumNode owner, AnchorKey destination, String generation) {
        if (editing || !this.generation.equals(generation)) return false;
        if (key.equals(destination)) return true;
        if (!matches(owner)) return false;
        if (uplink != null) dropUplink();
        key = destination;
        rejectedMemberTick = Long.MIN_VALUE;
        return true;
    }

    private boolean liveUplink() {
        return target != null && reciprocal(uplink) && node.getGrid() == target.getGrid();
    }

    public static void controllerUnloading(TileEntity controller) {
        QuantumSharedBridgeHub hub = TARGETS.get(controller);
        if (hub != null && hub.target.getMachine() == controller) hub.dropUplink();
    }

    private boolean tryCarrier(Branch branch, World excludedWorld, Branch leaving) {
        if (branch == leaving || branch.leaving
            || !branch.live()
            || branch.center.getGrid() != node.getGrid()
            || !matches(branch.owner)) return false;
        DimensionalCoord candidate = branch.owner.sharedHubLoadedCarrierLocation(branch.center, excludedWorld);
        if (candidate == null) return false;
        residency.moveTo(branch.center, candidate);
        return true;
    }

    private void rehome(World excludedWorld, Branch leaving) {
        if (clearingRuntime) return;
        for (Branch candidate : members.values()) {
            if (tryCarrier(candidate, excludedWorld, leaving)) return;
        }
        // Until an eligible successor is present, keep the previous weak AE location for ordinary teardown.
        residency.forgetCarrier();
    }

    public static void worldUnloading(World world) {
        for (TileEntity controller : new ArrayList<>(TARGETS.keySet())) {
            if (controller.getWorldObj() == world) controllerUnloading(controller);
        }
        for (QuantumSharedBridgeHub hub : new ArrayList<>(HUBS.values())) {
            if (hub.residency.livesIn(world)) hub.rehome(world, null);
            for (Branch branch : new ArrayList<>(hub.members.values())) {
                if (branch.owner.getWorldObj() == world) branch.owner.sharedBridgeWithdraw(QuantumSecurityFailure.NONE);
            }
        }
    }

    public static void clearRuntime() {
        clearingRuntime = true;
        try {
            for (QuantumSharedBridgeHub hub : new ArrayList<>(HUBS.values())) {
                for (Branch branch : new ArrayList<>(hub.members.values())) {
                    branch.owner.sharedBridgeWithdraw(QuantumSecurityFailure.NONE);
                }
                hub.retireIfEmpty();
            }
            if (!HUBS.isEmpty() || !TARGETS.isEmpty())
                throw new IllegalStateException("Shared AE edges survived server retirement");
            COLD.clear();
            COLD_REVIEW.clear();
        } finally {
            clearingRuntime = false;
        }
    }

    private void dropUplink() {
        dropUplink(false);
    }

    private void dropUplink(boolean preferTargetPivot) {
        if (uplink == null || cuttingUplink) return;
        cuttingUplink = true;
        IGrid oldHubGrid = node.getGrid();
        IGridNode oldTarget = target;
        QuantumSharedConflict.Pending cuttingPath = members.isEmpty() ? null
            : QuantumSharedConflict.beginInventoryChange(oldHubGrid);
        try {
            // On upstream loss retain the live remote component. On final retirement or security revoke retain the
            // anchor.
            if (preferTargetPivot || members.isEmpty()) keepPivot(oldTarget, node, uplink);
            else keepPivot(node, oldTarget, uplink);
            destroy(uplink);
            TARGETS.remove(oldTarget.getMachine(), this);
            target = null;
            uplink = null;
        } finally {
            cuttingUplink = false;
            try {
                IGrid currentHubGrid = node.getGrid();
                IGrid formerTargetGrid = oldTarget.getGrid();
                signalConflict(oldHubGrid, currentHubGrid);
                if (formerTargetGrid != oldHubGrid && formerTargetGrid != currentHubGrid)
                    signalConflict(formerTargetGrid, null);
            } finally {
                if (cuttingPath != null) cuttingPath.gtswn$endSharedInventoryChange();
                for (TileEntityNetworkQuantumNode owner : new ArrayList<>(members.keySet())) {
                    owner.wakeNativePart();
                }
            }
        }
    }

    private void remove(Branch branch) {
        if (branch.leaving || members.get(branch.owner) != branch) return;
        branch.leaving = true;
        if (residency.uses(branch.center)) rehome(null, branch);
        IGrid before = node.getGrid();
        try {
            // Keep the remaining shared component, even when the controller has already left.
            keepPivot(node, branch.center, branch.edge);
            destroy(branch.edge);
            members.remove(branch.owner);
            rejectedMemberTick = Long.MIN_VALUE;
            if (members.isEmpty()) signalConflict(before, node.getGrid());
            retireIfEmpty();
        } finally {
            branch.leaving = false;
            branch.owner.wakeNativePart();
        }
    }

    private boolean prepareNativeCenterRemoval(Branch branch) {
        if (branch.leaving || clearingRuntime
            || node == null
            || !(branch.center instanceof GridNode)
            || members.size() == 1 && !liveUplink()) return false;
        IGrid grid = node.getGrid();
        if (!(grid instanceof GridPivotAccessor) || !ownsRetiringCenter(branch, grid)) return false;
        var connections = branch.center.getConnections();
        if (connections.size() < 2) return false;
        ArrayList<IGridConnection> physical = new ArrayList<>(connections.size() - 1);
        for (IGridConnection edge : connections) {
            if (edge == branch.edge) continue;
            if (!edge.hasDirection() || !reciprocal(edge)) return false;
            physical.add(edge);
        }

        boolean prepared = false;
        branch.leaving = true;
        try {
            if (residency.uses(branch.center)) rehome(null, branch);
            for (IGridConnection edge : physical) {
                if (!ownsRetiringCenter(branch, grid)) return false;
                if (!reciprocal(edge)) continue;
                keepPivot(node, branch.center, edge);
                edge.destroy();
            }
            // Let the native GridNode clear its storage and destroy its final wireless edge itself.
            prepared = ownsRetiringCenter(branch, grid) && branch.center.getConnections()
                .size() == 1;
            return prepared;
        } finally {
            if (!prepared) branch.leaving = false;
        }
    }

    private boolean ownsRetiringCenter(Branch branch, IGrid original) {
        return node != null && node.getGrid() == original
            && branch.center.getGrid() == original
            && branch.owner.sharedBridgeBranch() == branch
            && branch.owner.ownsNativeRetiringCenter(branch.center)
            && branch.live();
    }

    private void retireIfEmpty() {
        if (editing || cuttingUplink || !members.isEmpty() || HUBS.get(generation) != this) return;
        editing = true;
        try {
            dropUplink();
            IGrid previous = announcedGrid;
            IGrid retired = node.getGrid();
            node.destroy();
            node = null;
            announcedGrid = null;
            finishColdGrafts();
            residency.clear();
            HUBS.remove(generation, this);
            signalConflict(previous, retired);
        } finally {
            editing = false;
        }
    }

    private void denied(TileEntityNetworkQuantumNode owner, QuantumSecurityFailure failure) {
        owner.sharedBridgeRecordDenial(failure);
        if (failure == lastDenial) return;
        lastDenial = failure;
        GTSimpleWirelessNetwork.LOG
            .warn("GTSWN_SHARED_HUB_DENIED generation={} anchor={} reason={}", generation, key, failure);
    }

    private static boolean reciprocal(IGridConnection edge) {
        return edge != null && QuantumConnectionMembership.contains(edge.a(), edge)
            && QuantumConnectionMembership.contains(edge.b(), edge);
    }

    private static void destroy(IGridConnection edge) {
        if (edge != null && (QuantumConnectionMembership.contains(edge.a(), edge)
            || QuantumConnectionMembership.contains(edge.b(), edge))) edge.destroy();
    }

    private static void keepPivot(IGridNode keep, IGridNode other, IGridConnection edge) {
        if (keep instanceof GridNode && other != null
            && reciprocal(edge)
            && keep.getGrid() == other.getGrid()
            && keep.getGrid() instanceof GridPivotAccessor)
            ((GridPivotAccessor) keep.getGrid()).gtswn$setPivot((GridNode) keep);
    }

    @Override
    public DimensionalCoord getLocation() {
        return residency.location();
    }

    @Override
    public void gridChanged() {
        IGrid previous = announcedGrid;
        IGrid current = node == null ? null : node.getGrid();
        if (previous != current) {
            announcedGrid = current;
            if (!members.isEmpty()) {
                if (current != null) remember();
                if (previous != null && !previous.isEmpty()) QuantumSharedConflict.update(previous, this);
                if (current != null && !current.isEmpty()) QuantumSharedConflict.update(current, this);
            }
        }
    }

    @Override
    public IGridNode getGridNode(ForgeDirection direction) {
        return node;
    }

    @Override
    public void securityBreak() {
        dropUplink();
    }
}
