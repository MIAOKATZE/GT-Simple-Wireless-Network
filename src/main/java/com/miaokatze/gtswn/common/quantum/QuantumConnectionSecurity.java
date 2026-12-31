// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.IntSupplier;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.config.Config;

import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.ISecurityProvider;
import appeng.api.parts.IPartHost;
import appeng.parts.AEBasePart;
import appeng.tile.networking.TileController;

/** Limits the administrator's safety override to connections owned by actual GTSWN quantum hosts. */
public final class QuantumConnectionSecurity {

    private static final Set<IGridConnection> BYPASSED = Collections.newSetFromMap(new WeakHashMap<>());
    private static long bypassRevision;
    private static long restoredBypassRevision = -1L, restoredNativeRevision = -1L;
    private static long restoredPolicyEpoch = -1L, restoredStructureEpoch = -1L;
    private static boolean restoredTracked, restoredSafety;

    private QuantumConnectionSecurity() {}

    public static boolean bypassesNativeCheck(IGridNode first, IGridNode second) {
        if (!isQuantumHost(first) && !isQuantumHost(second)) return false;
        return localOverride(first, second, new Context());
    }

    public static void clearConnections() {
        BYPASSED.clear();
        bypassRevision++;
        restoredTracked = false;
    }

    /**
     * A live bridge may reuse the last complete OFF-exemption inspection while all observed facts
     * are unchanged. ON/native ACL authorization is never retained by this shortcut.
     */
    public static boolean hasUnchangedOverride(IGridConnection first, IGridConnection second) {
        return first != null && second != null
            && restoredTracked
            && restoredSafety == Config.quantumSafetyEnabled
            && restoredNativeRevision == QuantumSecurityTopology.current()
            && restoredPolicyEpoch == QuantumPolicyEpoch.current()
            && restoredStructureEpoch == QuantumTerminalSyncEpoch.current()
            && restoredBypassRevision == bypassRevision
            && BYPASSED.contains(first)
            && BYPASSED.contains(second)
            && isLive(first)
            && isLive(second);
    }

    private static boolean isQuantumHost(IGridNode node) {
        if (node == null) return false;
        IGridHost host = node.getMachine();
        return QuantumNodeTypes.core(host) != null
            || host instanceof QuantumNodeBridgeRelay && ((QuantumNodeBridgeRelay) host).isOwned()
            || QuantumSharedBridgeHub.isRelay(node)
            || QuantumIncorporationRegistry.isBillingHost(host);
    }

    public static boolean permitsNativeConnection(IGridNode first, IGridNode second) {
        if (bypassesNativeCheck(first, second)) return true;
        return permitsNativeConnectionAfterOverride(first, second);
    }

    /** The constructor has already evaluated the override; do not repeat that complete query. */
    public static boolean permitsNativeConnectionAfterOverride(IGridNode first, IGridNode second) {
        for (IGridNode endpoint : new IGridNode[] { first, second }) {
            if (endpoint == null) continue;
            IGridHost host = endpoint.getMachine();
            TileEntityNetworkQuantumNode core = QuantumNodeTypes.core(host);
            if (core != null && !core.isNativeConnectionAuthorized(first, second)) return false;
            if (host instanceof QuantumNodeBridgeRelay) {
                QuantumNodeBridgeRelay relay = (QuantumNodeBridgeRelay) host;
                if (!relay.isOwned() || !relay.owner()
                    .isNativeConnectionAuthorized(
                        relay.owner()
                            .getCoreGridNode(),
                        endpoint == first ? second : first))
                    return false;
            }
            if (!QuantumIncorporationRegistry.permitsBillingConnection(host, first, second)) return false;
        }
        return true;
    }

    /** Native provider configuration remains authoritative even while its powered cache is booting. */
    public static boolean mayBridge(World anchorWorld, int x, int y, int z, IGridNode first, IGridNode second,
        IntSupplier actor) {
        return bridgeFailure(anchorWorld, x, y, z, first, second, actor) == QuantumSecurityFailure.NONE;
    }

    public static QuantumSecurityFailure bridgeFailure(World anchorWorld, int x, int y, int z, IGridNode first,
        IGridNode second, IntSupplier actor) {
        return bridgeFailure(anchorWorld, x, y, z, first, second, actor, true, null);
    }

    public static QuantumSecurityFailure bindingFailure(TileEntityNetworkQuantumNode owner, IGridNode first,
        IGridNode second) {
        return bindingFailure(owner, first, second, true);
    }

    private static QuantumSecurityFailure bindingFailure(TileEntityNetworkQuantumNode owner, IGridNode first,
        IGridNode second, boolean allowOverride) {
        return bridgeFailure(
            DimensionManager.getWorld(owner.getAnchorDim()),
            owner.getAnchorX(),
            owner.getAnchorY(),
            owner.getAnchorZ(),
            first,
            second,
            owner::getNativeOwnerID,
            allowOverride,
            owner.hasEstablishedBinding() ? owner : null);
    }

    static boolean permitsSharedBranchWithoutOverride(TileEntityNetworkQuantumNode owner, IGridNode center,
        IGridNode hub) {
        return permitsConnectionWithoutOverride(owner, center, hub);
    }

    /**
     * An ordinary lower-level permission remains authoritative for the two parts physically mounted in one bus.
     * In particular a quartz fiber's remote node does not own the mounted side's grid-node slot.
     */
    public static boolean permitsMountedSideWithoutOverride(IGridNode first, IGridNode second) {
        if (first.getMachine() instanceof QuantumNodePart) return permitsMountedSide(first, second);
        return second.getMachine() instanceof QuantumNodePart && permitsMountedSide(second, first);
    }

    private static boolean permitsMountedSide(IGridNode centerNode, IGridNode sideNode) {
        QuantumNodePart center = (QuantumNodePart) centerNode.getMachine();
        if (!(sideNode.getMachine() instanceof AEBasePart side) || side.getSide() == null
            || side.getSide() == ForgeDirection.UNKNOWN) return false;
        IPartHost host = center.getHost();
        if (host == null || side.getHost() != host
            || host.getPart(ForgeDirection.UNKNOWN) != center
            || host.getPart(side.getSide()) != side
            || center.getGridNode() != centerNode
            || side.getGridNode() != sideNode) return false;
        TileEntityNetworkQuantumNode owner = center.quantumNode();
        return owner.hasAnchor() && permitsConnectionWithoutOverride(owner, centerNode, sideNode);
    }

    /** Recognize the actual ports before AE merges the grids and their security providers. */
    public static boolean permitsPhysicalSideWithoutOverride(IGridNode first, IGridNode second,
        ForgeDirection fromFirst) {
        if (permitsMountedSideWithoutOverride(first, second)) return true;
        if (fromFirst == null || fromFirst == ForgeDirection.UNKNOWN) return false;
        if (first.getMachine() instanceof QuantumNodePart center)
            return permitsAdjacentHost(center, first, second, fromFirst);
        return second.getMachine() instanceof QuantumNodePart center
            && permitsAdjacentHost(center, second, first, fromFirst.getOpposite());
    }

    private static boolean permitsAdjacentHost(QuantumNodePart center, IGridNode centerNode, IGridNode peer,
        ForgeDirection direction) {
        IPartHost bus = center.getHost();
        if (bus == null || bus.getPart(ForgeDirection.UNKNOWN) != center
            || center.getGridNode() != centerNode
            || isQuantumHost(peer)) return false;
        TileEntity tile = bus.getTile();
        if (!(tile instanceof IGridHost local) || tile.isInvalid()) return false;
        World world = tile.getWorldObj();
        if (QuantumSharedColdAdmission.loadedTile(world, tile.xCoord, tile.yCoord, tile.zCoord) != tile
            || local.getGridNode(direction) != centerNode) return false;
        TileEntity adjacent = QuantumSharedColdAdmission.loadedTile(
            world,
            tile.xCoord + direction.offsetX,
            tile.yCoord + direction.offsetY,
            tile.zCoord + direction.offsetZ);
        if (!(adjacent instanceof IGridHost other) || adjacent.isInvalid()
            || other.getGridNode(direction.getOpposite()) != peer) return false;
        TileEntityNetworkQuantumNode owner = center.quantumNode();
        return owner.hasAnchor() && permitsConnectionWithoutOverride(owner, centerNode, peer);
    }

    private static boolean permitsConnectionWithoutOverride(TileEntityNetworkQuantumNode owner, IGridNode first,
        IGridNode second) {
        return bindingFailure(owner, first, second, false) == QuantumSecurityFailure.NONE;
    }

    private static QuantumSecurityFailure bridgeFailure(World anchorWorld, int x, int y, int z, IGridNode first,
        IGridNode second, IntSupplier actor, boolean allowOverride, TileEntityNetworkQuantumNode established) {
        Context context = new Context();
        if (allowOverride && localOverride(first, second, context)) return QuantumSecurityFailure.NONE;
        Inventory inventory = new Inventory();
        context.collect(first, inventory);
        context.collect(second, inventory);
        int dimension = anchorWorld == null ? 0 : anchorWorld.provider.dimensionId;
        Scope anchor = new Scope(anchorWorld, established == null ? dimension : established.getAnchorDim(), x, y, z);
        if (allowOverride && allowsLocalScope(anchor, first, second, context)) return QuantumSecurityFailure.NONE;
        context.collectAnchor(anchor, inventory);
        boolean required;
        long checkedRevision;
        int checkedGridCount;
        do {
            checkedRevision = context.nativeRevision;
            checkedGridCount = inventory.grids.size();
            required = anchorWorld == null || Config.quantumSafetyEnabled && context.safetyEnabled(anchor)
                || !inventory.providers.isEmpty();
            for (Scope scope : context.scopes(inventory.grids)) {
                // Only this previously joined network may be absent. Still check every visible provider below.
                if (scope.world == null && established != null && scope.sameNetwork(anchor)) continue;
                if (scope.world == null) return QuantumSecurityFailure.UNLOADED;
                if (!Config.quantumSafetyEnabled || !context.safetyEnabled(scope)) continue;
                required = true;
                Inventory known = new Inventory();
                context.collectAnchor(scope, known);
                if (known.providers.isEmpty() && !sameAnchor(scope, anchorWorld, x, y, z))
                    return QuantumSecurityFailure.NO_PROVIDER;
                context.collectAnchor(scope, inventory);
            }
            // A normal anchor lookup can merge/split grids or replace a provider while checking a scope.
            // Revisit the current scopes as well as rebuilding the provider inventory before authorizing.
        } while (checkedRevision != context.nativeRevision || checkedGridCount != inventory.grids.size());
        if (!required) return QuantumSecurityFailure.NONE;
        if (inventory.providers.isEmpty()) {
            if (established != null && !QuantumSharedColdAdmission.staleGeneration(established))
                return QuantumSecurityFailure.NONE;
            return QuantumSecurityFailure.NO_PROVIDER;
        }
        if (inventory.providers.size() != 1) return QuantumSecurityFailure.MULTIPLE_PROVIDERS;
        int id = actor.getAsInt();
        if (id < 0) return QuantumSecurityFailure.ACTOR_UNKNOWN;
        ISecurityProvider provider = inventory.providers.iterator()
            .next();
        if (provider.getOwner() < 0) {
            if (established != null && !QuantumSharedColdAdmission.staleGeneration(established)) {
                IGridNode source = context.anchorSource(new ScopeKey(anchor, null));
                if (source != null && source.getGrid() != null
                    && context.providers(source.getGrid())
                        .contains(provider))
                    return QuantumSecurityFailure.NONE;
            }
            return QuantumSecurityFailure.BUILD_REQUIRED;
        }
        return grantsBuild(provider, id) ? QuantumSecurityFailure.NONE : QuantumSecurityFailure.BUILD_REQUIRED;
    }

    static boolean permitsProvider(ISecurityProvider provider, int actor) {
        return provider != null && actor >= 0 && provider.getOwner() >= 0 && grantsBuild(provider, actor);
    }

    private static boolean grantsBuild(ISecurityProvider provider, int actor) {
        HashMap<Integer, EnumSet<SecurityPermissions>> permissions = new HashMap<>();
        provider.readPermissions(permissions);
        EnumSet<SecurityPermissions> grants = permissions.get(actor);
        if (grants == null) grants = permissions.get(-1);
        return grants != null && grants.contains(SecurityPermissions.BUILD);
    }

    public static void recordConnection(IGridConnection connection) {
        recordActual(connection, bypassesNativeCheck(connection.a(), connection.b()));
    }

    public static void recordActual(IGridConnection connection, boolean bypassed) {
        if (!bypassed) return;
        // The verdict belongs to the pre-merge constructor invocation. Only recheck immutable host
        // types here: grid membership and security enrollment can change during mergeGrids.
        for (IGridNode endpoint : new IGridNode[] { connection.a(), connection.b() }) {
            IGridHost host = endpoint.getMachine();
            if (QuantumNodeTypes.core(host) != null || host instanceof QuantumNodeBridgeRelay
                || QuantumSharedBridgeHub.isRelay(endpoint)
                || QuantumIncorporationRegistry.isBillingHost(host)) {
                if (BYPASSED.add(connection)) bypassRevision++;
                return;
            }
        }
    }

    /** Destroy every live edge admitted under the override before native authorization resumes. */
    public static void restoreNativeChecks() {
        if (BYPASSED.isEmpty()) return;
        long nativeRevision = QuantumSecurityTopology.current();
        long policyEpoch = QuantumPolicyEpoch.current();
        long structureEpoch = QuantumTerminalSyncEpoch.current();
        long edgesRevision = bypassRevision;
        if (restoredTracked && restoredSafety == Config.quantumSafetyEnabled
            && restoredNativeRevision == nativeRevision
            && restoredPolicyEpoch == policyEpoch
            && restoredStructureEpoch == structureEpoch
            && restoredBypassRevision == edgesRevision) return;
        Context context = new Context(true);
        Set<TileEntityNetworkQuantumNode> refresh = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayList<IGridConnection> previous = new ArrayList<>();
        for (IGridConnection edge : new ArrayList<>(BYPASSED)) {
            if (!isLive(edge)) {
                BYPASSED.remove(edge);
                continue;
            }
            context.beginAuthorization();
            if (!localOverride(edge.a(), edge.b(), context)) {
                previous.add(edge);
                BYPASSED.remove(edge);
            }
        }
        for (IGridConnection edge : previous) {
            for (IGridNode endpoint : new IGridNode[] { edge.a(), edge.b() }) {
                TileEntityNetworkQuantumNode node = endpoint == null ? null
                    : QuantumNodeTypes.core(endpoint.getMachine());
                if (node != null && node.isNativeConnectionAuthorized(edge.a(), edge.b())) refresh.add(node);
            }
        }
        for (IGridConnection edge : previous) {
            if (isLive(edge)) QuantumSharedBridgeHub.removeOverriddenBranch(edge);
        }
        for (IGridConnection edge : previous) {
            if (isLive(edge) && !QuantumSharedBridgeHub.removeOverriddenUplink(edge)) edge.destroy();
        }
        for (TileEntityNetworkQuantumNode node : refresh) {
            IGridNode core = node.getCoreGridNode();
            if (core != null) core.updateState();
            node.retryAfterNativeSecurityChange();
        }
        // Capture the versions from BEFORE the work. Getter/destroy callbacks and newly recorded
        // edges may have emitted another change, which must remain pending for the next tick.
        restoredNativeRevision = nativeRevision;
        restoredPolicyEpoch = policyEpoch;
        restoredStructureEpoch = structureEpoch;
        restoredBypassRevision = edgesRevision;
        restoredSafety = Config.quantumSafetyEnabled;
        restoredTracked = context.allTracked;
    }

    private static boolean isLive(IGridConnection edge) {
        return QuantumConnectionMembership.contains(edge.a(), edge)
            || QuantumConnectionMembership.contains(edge.b(), edge);
    }

    public static boolean bypassesNetworkSafety(ItemStack terminal, IGridNode other) {
        int[] anchor = ItemNetworkQuantumTerminal.getAnchor(terminal);
        if (anchor == null) return false;
        Scope scope = new Scope(DimensionManager.getWorld(anchor[0]), anchor[0], anchor[1], anchor[2], anchor[3]);
        Context context = new Context();
        return allowsLocalScope(scope, context.anchorNode(scope), other, context);
    }

    static boolean bypassesNetworkSafety(World world, int x, int y, int z, IGridNode first, IGridNode second) {
        return world != null
            && allowsLocalScope(new Scope(world, world.provider.dimensionId, x, y, z), first, second, new Context());
    }

    private static boolean localOverride(IGridNode first, IGridNode second, Context context) {
        Scope scope = first == null ? null : scope(first.getMachine());
        if (scope != null && allowsLocalScope(scope, first, second, context)) return true;
        scope = second == null ? null : scope(second.getMachine());
        return scope != null && allowsLocalScope(scope, first, second, context);
    }

    private static boolean isLocalScopeExempt(Scope own, Context context) {
        return own.world != null && !QuantumTerminalAccess.networkSafetyIdentity(own.world, own.x, own.y, own.z)
            .isEmpty() && (!Config.quantumSafetyEnabled || !context.safetyEnabled(own));
    }

    private static boolean allowsLocalScope(Scope own, IGridNode first, IGridNode second, Context context) {
        if (!isLocalScopeExempt(own, context)) return false;
        // A local connection starts with two endpoints and one anchor. Provider sets grow for larger networks.
        Inventory local = context.localInventory(3);
        context.collect(first, local);
        context.collect(second, local);
        context.collectAnchor(own, local);
        Inventory anchor = context.localInventory(1);
        context.collectAnchor(own, anchor);
        // OFF exempts this anchor's providers; it cannot grant entry into a separate protected AE grid.
        if (!anchor.providers.containsAll(local.providers)) return false;
        for (Scope other : context.scopes(local.grids)) {
            if (own.sameNetwork(other)) continue;
            if (other.world == null || Config.quantumSafetyEnabled && context.safetyEnabled(other)) return false;
        }
        return isLocalScopeExempt(own, context);
    }

    private static Scope scope(IGridHost host) {
        TileEntityNetworkQuantumNode node = QuantumNodeTypes.owner(host);
        if (node != null && node.hasAnchor()) return new Scope(
            DimensionManager.getWorld(node.getAnchorDim()),
            node.getAnchorDim(),
            node.getAnchorX(),
            node.getAnchorY(),
            node.getAnchorZ());
        AnchorKey hubAnchor = QuantumSharedBridgeHub.anchorKey(host);
        if (hubAnchor != null) return new Scope(
            DimensionManager.getWorld(hubAnchor.getDimension()),
            hubAnchor.getDimension(),
            hubAnchor.getX(),
            hubAnchor.getY(),
            hubAnchor.getZ());
        AnchorKey anchor = QuantumIncorporationRegistry.billingAnchor(host);
        if (anchor != null) return new Scope(
            DimensionManager.getWorld(anchor.getDimension()),
            anchor.getDimension(),
            anchor.getX(),
            anchor.getY(),
            anchor.getZ());
        Object machine = host;
        if (machine instanceof TileController) {
            TileEntity tile = (TileEntity) machine;
            World world = tile.getWorldObj();
            if (world != null && QuantumControllerRegistry.get(world)
                .isQuantized(tile.xCoord, tile.yCoord, tile.zCoord))
                return new Scope(world, world.provider.dimensionId, tile.xCoord, tile.yCoord, tile.zCoord);
        }
        return null;
    }

    private static boolean sameAnchor(Scope scope, World world, int x, int y, int z) {
        return world != null && scope.dimension == world.provider.dimensionId
            && scope.members.contains(QuantumControllerRegistry.pack(x, y, z));
    }

    /** One synchronous operation/batch only. No policy, inventory or verdict survives into another tick. */
    private static final class Context {

        private final Map<IGrid, Set<ISecurityProvider>> providersByGrid = new IdentityHashMap<>();
        private final Map<IGrid, Map<ScopeKey, Scope>> scopesByGrid = new IdentityHashMap<>();
        // One authorization usually checks a single world/component identity.
        private World firstPolicyWorld;
        private Set<Long> firstPolicyMembers;
        private boolean firstPolicyEnabled;
        private Map<World, Map<Set<Long>, Boolean>> policies;
        private final Map<ScopeKey, AnchorObservation> anchors = new HashMap<>();
        private final ArrayList<Inventory> inventories = new ArrayList<>();
        private final Inventory[] reusableLocalInventories;
        private int usedLocalInventories;
        private long policyEpoch = Long.MIN_VALUE;
        private long nativeRevision;
        private long observedNativeRevision = QuantumSecurityTopology.current();
        private long observedPolicyEpoch = QuantumPolicyEpoch.current();
        private long observedStructureEpoch = QuantumTerminalSyncEpoch.current();
        private boolean allTracked = true;

        Context() {
            this(false);
        }

        Context(boolean restoreBatch) {
            // localOverride can inspect either endpoint. Each side uses one combined and one anchor inventory.
            reusableLocalInventories = restoreBatch ? new Inventory[4] : null;
        }

        void beginAuthorization() {
            inventories.clear();
            for (int slot = 0; slot < usedLocalInventories; slot++) {
                reusableLocalInventories[slot].resetLocal();
            }
            usedLocalInventories = 0;
            if (!allTracked) {
                anchors.clear();
                discardSnapshots();
            }
            refreshSnapshots();
        }

        private void observe(IGrid grid) {
            if (!(grid instanceof QuantumSecurityTopology.TrackedGrid)) allTracked = false;
        }

        private void refreshSnapshots() {
            long nativeVersion = QuantumSecurityTopology.current();
            long policyVersion = QuantumPolicyEpoch.current();
            long structureVersion = QuantumTerminalSyncEpoch.current();
            if (observedNativeRevision == nativeVersion && observedPolicyEpoch == policyVersion
                && observedStructureEpoch == structureVersion) return;
            observedNativeRevision = nativeVersion;
            observedPolicyEpoch = policyVersion;
            observedStructureEpoch = structureVersion;
            anchors.clear();
            clearSnapshots();
        }

        Inventory localInventory(int expectedGrids) {
            if (reusableLocalInventories == null || usedLocalInventories == reusableLocalInventories.length) {
                return new Inventory(expectedGrids);
            }
            int slot = usedLocalInventories++;
            Inventory inventory = reusableLocalInventories[slot];
            if (inventory == null) {
                inventory = new Inventory(expectedGrids);
                reusableLocalInventories[slot] = inventory;
            }
            return inventory;
        }

        private void register(Inventory inventory) {
            if (inventory.registered) return;
            inventory.registered = true;
            inventories.add(inventory);
        }

        void collect(IGridNode node, Inventory inventory) {
            register(inventory);
            if (node != null && inventory.sources.add(node)) collectSource(node, inventory);
        }

        void collectAnchor(Scope scope, Inventory inventory) {
            anchorNode(scope);
            register(inventory);
            ScopeKey key = new ScopeKey(scope, null);
            inventory.anchors.add(key);
            collectSource(anchorSource(key), inventory);
        }

        private IGridNode anchorSource(ScopeKey key) {
            AnchorObservation known = anchors.get(key);
            int x = QuantumControllerRegistry.unpackX(key.position);
            int y = QuantumControllerRegistry.unpackY(key.position);
            int z = QuantumControllerRegistry.unpackZ(key.position);
            if (known == null || known.tile.isInvalid()
                || key.world == null
                || !key.world.blockExists(x, y, z)
                || key.world.getTileEntity(x, y, z) != known.tile) return null;
            return known.node;
        }

        private void collectSource(IGridNode node, Inventory inventory) {
            if (node == null) return;
            // A pending provider has an authoritative host and ACL even before its grid exists.
            if (node.getMachine() instanceof ISecurityProvider)
                inventory.providers.add((ISecurityProvider) node.getMachine());
            IGrid grid = node.getGrid();
            observe(grid);
            if (grid != null && inventory.grids.add(grid)) {
                Set<ISecurityProvider> current = providers(grid);
                if (!current.isEmpty()) inventory.providers.addAll(current);
            }
        }

        boolean safetyEnabled(Scope scope) {
            refreshSnapshots();
            if (scope.world == null) return false;
            long currentEpoch = QuantumPolicyEpoch.current();
            if (policyEpoch != currentEpoch) {
                clearPolicies();
                policyEpoch = currentEpoch;
            }
            Set<Long> members = QuantumTerminalAccess.networkMembers(scope.world, scope.x, scope.y, scope.z);
            if (firstPolicyWorld == scope.world && firstPolicyMembers == members) return firstPolicyEnabled;
            Map<Set<Long>, Boolean> worldPolicies = policies == null ? null : policies.get(scope.world);
            if (worldPolicies != null) {
                Boolean cached = worldPolicies.get(members);
                if (cached != null) return cached;
            }
            boolean enabled = QuantumNetworkSecurityRegistry.get(scope.world)
                .isSafetyEnabled(scope.world, members);
            // Cold synchronization may assign identities or propagate the component's explicit policy.
            long synchronizedEpoch = QuantumPolicyEpoch.current();
            if (policyEpoch != synchronizedEpoch) {
                clearPolicies();
                policyEpoch = synchronizedEpoch;
                worldPolicies = null;
            }
            if (firstPolicyWorld == null) {
                firstPolicyWorld = scope.world;
                firstPolicyMembers = members;
                firstPolicyEnabled = enabled;
            } else {
                if (worldPolicies == null) {
                    if (policies == null) policies = new IdentityHashMap<>();
                    worldPolicies = new IdentityHashMap<>();
                    policies.put(scope.world, worldPolicies);
                }
                worldPolicies.put(members, enabled);
            }
            return enabled;
        }

        Set<ISecurityProvider> providers(IGrid grid) {
            refreshSnapshots();
            observe(grid);
            Set<ISecurityProvider> found = providersByGrid.get(grid);
            if (found != null) return found;
            for (Class<? extends IGridHost> type : grid.getMachinesClasses()) {
                if (!ISecurityProvider.class.isAssignableFrom(type)) continue;
                for (IGridNode node : grid.getMachines(type)) {
                    IGridHost machine = node.getMachine();
                    if (machine instanceof ISecurityProvider) {
                        if (found == null) found = Collections.newSetFromMap(new IdentityHashMap<>(2));
                        found.add((ISecurityProvider) machine);
                    }
                }
            }
            if (found == null) found = Collections.emptySet();
            providersByGrid.put(grid, found);
            return found;
        }

        Iterable<Scope> scopes(Set<IGrid> grids) {
            refreshSnapshots();
            Map<ScopeKey, Scope> found = new LinkedHashMap<>();
            for (IGrid grid : grids) {
                observe(grid);
                Map<ScopeKey, Scope> cached = scopesByGrid.get(grid);
                if (cached == null) {
                    cached = new LinkedHashMap<>();
                    QuantumSecurityTopology.TrackedGrid tracked = grid instanceof QuantumSecurityTopology.TrackedGrid
                        ? (QuantumSecurityTopology.TrackedGrid) grid
                        : null;
                    QuantumSecurityScopeIndex index = tracked == null ? null : tracked.quantumSecurityScopes();
                    if (index != null) {
                        // The native membership index groups source coordinates before resolving worlds/components.
                        // Policy and component membership are deliberately resolved again for this authorization.
                        List<AnchorKey> anchors = index.anchors();
                        for (int i = 0; i < anchors.size(); i++) {
                            AnchorKey anchor = anchors.get(i);
                            Scope scope = new Scope(
                                DimensionManager.getWorld(anchor.getDimension()),
                                anchor.getDimension(),
                                anchor.getX(),
                                anchor.getY(),
                                anchor.getZ());
                            cached.putIfAbsent(new ScopeKey(scope, null), scope);
                        }
                        Map<World, CoveredControllers> coveredControllers = new IdentityHashMap<>();
                        List<QuantumSecurityScopeIndex.ControllerMember> controllers = index.controllers();
                        for (int i = 0; i < controllers.size(); i++) {
                            QuantumSecurityScopeIndex.ControllerMember member = controllers.get(i);
                            IGridNode node = member.node;
                            IGridHost host = node.getMachine();
                            Object machine = host;
                            TileEntity tile = (TileEntity) machine;
                            if (!(host instanceof QuantumPolicyEpoch.TrackedController)) allTracked = false;
                            World world = tile.getWorldObj();
                            if (world == null) continue;
                            CoveredControllers covered = coveredControllers
                                .computeIfAbsent(world, ignored -> new CoveredControllers());
                            long position = QuantumControllerRegistry.pack(tile.xCoord, tile.yCoord, tile.zCoord);
                            boolean loaded = world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
                                && world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile;
                            if (loaded && node.getGrid() == grid && covered.contains(member.positionKey(position)))
                                continue;
                            Scope scope = scope(host);
                            if (scope == null) continue;
                            IGrid actual = loaded ? node.getGrid() : null;
                            cached.putIfAbsent(new ScopeKey(scope, actual), scope);
                            if (actual == grid) {
                                // Every peer still checks its loaded identity/native membership before skipping.
                                covered.include(scope.members);
                            }
                        }
                    } else if (tracked == null || !tracked.tracksQuantumSecurityScopes()) {
                        for (Class<? extends IGridHost> type : grid.getMachinesClasses()) {
                            if (!TileController.class.isAssignableFrom(type)
                                && !QuantumNodePart.class.isAssignableFrom(type)
                                && !TileEntityNetworkQuantumNode.class.isAssignableFrom(type)
                                && !QuantumNodeBridgeRelay.class.isAssignableFrom(type)
                                && !QuantumIncorporationRegistry.isBillingClass(type)) continue;
                            for (IGridNode node : grid.getMachines(type)) {
                                IGridHost host = node.getMachine();
                                Object machine = host;
                                if (machine instanceof TileController
                                    && !(host instanceof QuantumPolicyEpoch.TrackedController)) allTracked = false;
                                Scope scope = scope(host);
                                if (scope == null) continue;
                                // The machine-set node already exists. Never resolve a remote anchor to build a key.
                                IGrid actual = machine instanceof TileController && scope.world != null
                                    && scope.world.blockExists(scope.x, scope.y, scope.z)
                                    && scope.world.getTileEntity(scope.x, scope.y, scope.z) == host ? node.getGrid()
                                        : null;
                                cached.putIfAbsent(new ScopeKey(scope, actual), scope);
                            }
                        }
                    }
                    scopesByGrid.put(grid, cached);
                }
                for (Map.Entry<ScopeKey, Scope> entry : cached.entrySet())
                    found.putIfAbsent(entry.getKey(), entry.getValue());
            }
            return found.values();
        }

        IGridNode anchorNode(Scope scope) {
            refreshSnapshots();
            if (scope.world == null) return null;
            ScopeKey key = new ScopeKey(scope, null);
            if (!scope.world.blockExists(scope.x, scope.y, scope.z)) {
                if (anchors.remove(key) != null) clearSnapshots();
                return null;
            }
            TileEntity tile = scope.world.getTileEntity(scope.x, scope.y, scope.z);
            if (!(tile instanceof IGridHost) || tile.isInvalid()) {
                if (anchors.remove(key) != null) clearSnapshots();
                return null;
            }
            if (tile instanceof TileController && !(tile instanceof QuantumPolicyEpoch.TrackedController))
                allTracked = false;
            AnchorObservation known = anchors.get(key);
            IGrid currentGrid = known == null || known.node == null ? null : known.node.getGrid();
            if (known != null && known.tile == tile) {
                if (known.grid != currentGrid) {
                    clearSnapshots();
                    known.grid = currentGrid;
                }
                return known.node;
            }
            // A hooked native grid proves whether this normal lookup actually changed membership.
            // Unhooked grids retain the conservative invalidation used for arbitrary lazy getters.
            long beforeNative = QuantumSecurityTopology.current();
            long beforePolicy = QuantumPolicyEpoch.current();
            IGridNode node = ((IGridHost) tile).getGridNode(ForgeDirection.UNKNOWN);
            IGrid grid = node == null ? null : node.getGrid();
            observe(grid);
            // Booting null results are stable until a natural tick/readiness callback, not advanced by this query.
            anchors.put(key, new AnchorObservation(tile, node));
            if (!(grid instanceof QuantumSecurityTopology.TrackedGrid)
                || beforeNative != QuantumSecurityTopology.current()
                || beforePolicy != QuantumPolicyEpoch.current()) {
                observedNativeRevision = QuantumSecurityTopology.current();
                observedPolicyEpoch = QuantumPolicyEpoch.current();
                observedStructureEpoch = QuantumTerminalSyncEpoch.current();
                clearSnapshots();
            }
            return anchorSource(key);
        }

        private void clearSnapshots() {
            discardSnapshots();
            // Every accumulator must reflect the same current inventories. A union would retain revoked providers.
            for (int index = 0; index < inventories.size(); index++) {
                Inventory inventory = inventories.get(index);
                inventory.clearResult(reusableLocalInventories != null);
                for (IGridNode source : inventory.sources) collectSource(source, inventory);
                for (ScopeKey anchor : inventory.anchors) collectSource(anchorSource(anchor), inventory);
            }
        }

        private void discardSnapshots() {
            nativeRevision++;
            providersByGrid.clear();
            scopesByGrid.clear();
            clearPolicies();
        }

        private void clearPolicies() {
            firstPolicyWorld = null;
            firstPolicyMembers = null;
            if (policies != null) policies.clear();
        }
    }

    /** Component membership snapshots are immutable until the registry replaces them. */
    private static final class CoveredControllers {

        private Set<Long> positions;
        private boolean ownsUnion;

        boolean contains(Long position) {
            return positions != null && positions.contains(position);
        }

        void include(Set<Long> component) {
            if (positions == null) {
                positions = component;
            } else if (positions != component) {
                if (!ownsUnion) {
                    positions = new HashSet<>(positions);
                    ownsUnion = true;
                }
                positions.addAll(component);
            }
        }
    }

    private static final class Inventory {

        private static final int LOCAL_PROVIDERS = 2;
        final Set<IGrid> grids;
        Set<ISecurityProvider> providers;
        final Set<IGridNode> sources = Collections.newSetFromMap(new IdentityHashMap<>(2));
        final Set<ScopeKey> anchors = new HashSet<>();
        boolean registered;
        private boolean exceededLocalProviderCount;

        Inventory() {
            grids = Collections.newSetFromMap(new IdentityHashMap<>());
            providers = Collections.newSetFromMap(new IdentityHashMap<>());
        }

        Inventory(int expectedGrids) {
            grids = Collections.newSetFromMap(new IdentityHashMap<>(expectedGrids));
            providers = localProviders();
        }

        private static Set<ISecurityProvider> localProviders() {
            return Collections.newSetFromMap(new IdentityHashMap<>(LOCAL_PROVIDERS));
        }

        void clearResult(boolean restoreBatch) {
            if (restoreBatch && providers.size() > LOCAL_PROVIDERS) exceededLocalProviderCount = true;
            grids.clear();
            providers.clear();
        }

        void resetLocal() {
            grids.clear();
            // A wide provider set must not retain or clear its expanded table on ordinary edges.
            if (exceededLocalProviderCount || providers.size() > LOCAL_PROVIDERS) providers = localProviders();
            else providers.clear();
            sources.clear();
            anchors.clear();
            registered = false;
            exceededLocalProviderCount = false;
        }
    }

    private static final class AnchorObservation {

        final TileEntity tile;
        final IGridNode node;
        IGrid grid;

        AnchorObservation(TileEntity tile, IGridNode node) {
            this.tile = tile;
            this.node = node;
            grid = node == null ? null : node.getGrid();
        }
    }

    /** Loaded controllers may share a component only inside the same actual native grid. */
    private static final class ScopeKey {

        final World world;
        final int dimension;
        final long position;
        final Set<Long> members;
        final IGrid grid;

        ScopeKey(Scope scope, IGrid grid) {
            world = scope.world;
            dimension = scope.dimension;
            position = grid == null ? QuantumControllerRegistry.pack(scope.x, scope.y, scope.z) : 0L;
            members = grid == null ? null : scope.members;
            this.grid = grid;
        }

        @Override
        public int hashCode() {
            int hash = System.identityHashCode(world) * 31 + dimension;
            hash = hash * 31 + System.identityHashCode(members);
            hash = hash * 31 + System.identityHashCode(grid);
            return hash * 31 + Long.hashCode(position);
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof ScopeKey)) return false;
            ScopeKey key = (ScopeKey) other;
            return world == key.world && dimension == key.dimension
                && position == key.position
                && members == key.members
                && grid == key.grid;
        }
    }

    private static final class Scope {

        final World world;
        final int dimension, x, y, z;
        final Set<Long> members;

        Scope(World world, int dimension, int x, int y, int z) {
            this.world = world;
            this.dimension = dimension;
            this.x = x;
            this.y = y;
            this.z = z;
            members = world == null ? Collections.singleton(QuantumControllerRegistry.pack(x, y, z))
                : QuantumTerminalAccess.networkMembers(world, x, y, z);
        }

        boolean sameNetwork(Scope other) {
            return dimension == other.dimension
                && (members == other.members || !Collections.disjoint(members, other.members));
        }
    }
}
