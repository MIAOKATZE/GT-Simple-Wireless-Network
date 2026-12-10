// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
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
import net.minecraft.world.WorldProvider;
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

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.config.SecurityPermissions;
import appeng.api.exceptions.SecurityConnectionException;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IMachineSet;
import appeng.api.networking.security.ISecurityProvider;
import appeng.api.parts.IPart;
import appeng.api.util.AECableType;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.parts.AEBasePart;
import appeng.parts.CableBusContainer;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.util.ReadOnlyCollection;

/** Shared headless world, AE grid, controller, provider, and server-clock fixtures for quantum security/retry tests. */
final class QuantumSecurityTestFixtures {

    private QuantumSecurityTestFixtures() {}

    static int size(Iterable<?> values) {
        int count = 0;
        for (Object ignored : values) count++;
        return count;
    }

    static MaintenanceNode quantum(MaintenanceFixture fixture, int x) throws Exception {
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

    static Set<Long> component(FixtureWorld world, int x) {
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

    static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
        Method method = type.getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }

    static Object allocate(Class<?> type) throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        return unsafe.getMethod("allocateInstance", Class.class)
            .invoke(field(unsafe, "theUnsafe").get(null), type);
    }

    static IGridNode node() {
        return node(null, null);
    }

    static IGrid grid() {
        return (IGrid) Proxy.newProxyInstance(
            IGrid.class.getClassLoader(),
            new Class<?>[] { IGrid.class },
            (proxy, called, args) -> null);
    }

    static IGridNode node(IGridHost machine, World world) {
        return node(machine, world, null);
    }

    static IGridNode node(IGridHost machine, World world, IGrid grid) {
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

        @SuppressWarnings("unchecked")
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

    static final class MaintenanceNode extends TileEntityNetworkQuantumNode {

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

    static final class Provider {

        int owner = 1, ownerReads, aclReads;
        boolean granted = true;
        final IGridHost host;

        Provider() {
            this(false);
        }

        @SuppressWarnings("unchecked")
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

        @SuppressWarnings("unchecked")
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

        FixtureWorld() {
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

    static final class NativeJoins implements AutoCloseable {

        static final int ANCHOR_DIM = 37200;
        final RetryWorld anchor = world(ANCHOR_DIM);
        final RetryWorld local = world(37201);
        final RetryWorld other = world(37202);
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
            for (RetryWorld world : new RetryWorld[] { anchor, local, other }) {
                previousWorlds.put(world.provider.dimensionId, worlds.put(world.provider.dimensionId, world));
            }
        }

        static RetryWorld world(int dimension) throws Exception {
            RetryWorld world = (RetryWorld) allocate(RetryWorld.class);
            world.tiles = new HashMap<>();
            WorldProviderSurface provider = new WorldProviderSurface();
            provider.dimensionId = dimension;
            field(World.class, "provider").set(world, provider);
            field(World.class, "perWorldStorage").set(world, new MapStorage(null));
            return world;
        }

        QuantumNodePart center(RetryWorld world, int x) throws Exception {
            RetryBus host = new RetryBus();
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

        QuantumNodePart activate(RetryWorld world, int x, boolean late) throws Exception {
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

        QuantumNodePart load(RetryWorld world, int x, NBTTagCompound saved) throws Exception {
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

    static final class RetryBus extends TileCableBus {

        QuantumNodePart center;

        @Override
        public IPart getPart(ForgeDirection side) {
            return side == ForgeDirection.UNKNOWN ? center : null;
        }

        @Override
        public void markDirty() {}
    }

    static final class Player extends EntityPlayerMP {

        Player() {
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

    static final class PartsFixture {

        final RetryWorld world = (RetryWorld) allocate(RetryWorld.class);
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

    static final class Device extends TileEntity implements IGridHost {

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

    static final class TargetController extends TileController {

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

    static final class ServerClock implements AutoCloseable {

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

    static final class RetryWorld extends WorldServer {

        long tick;
        TileEntity tile;
        Map<Integer, TileEntity> tiles;
        int tileReads;

        RetryWorld() {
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
}
