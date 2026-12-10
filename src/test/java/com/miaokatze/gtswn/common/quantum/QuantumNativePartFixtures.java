// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ObjectIntIdentityMap;
import net.minecraft.util.RegistryNamespaced;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.ISaveHandler;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.items.ItemBlockNetworkQuantumNode;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.config.Settings;
import appeng.api.config.StorageFilter;
import appeng.api.exceptions.FailedConnection;
import appeng.api.exceptions.SecurityConnectionException;
import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridCache;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.pathing.IPathingGrid;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartDeprecated;
import appeng.api.parts.IPartItem;
import appeng.core.AEConfig;
import appeng.core.features.AEFeature;
import appeng.hooks.TickHandler;
import appeng.me.Grid;
import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.helpers.AENetworkProxy;
import appeng.parts.AEBasePart;
import appeng.parts.CableBusContainer;
import appeng.parts.networking.PartQuartzFiber;
import appeng.tile.networking.TileCableBus;
import appeng.util.ConfigManager;
import appeng.util.IWorldCallable;
import appeng.util.ReadOnlyCollection;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import sun.misc.Unsafe;

/** Shared headless part, cable-bus, and migration world fixtures for quantum native part tests. */
final class QuantumNativePartFixtures {

    static ItemBlockNetworkQuantumNode item;
    static final Item RECOVERED = new Item();
    static final Item STORAGE_BUS = new StorageBusFixtureItem();
    static final DeprecatedBusFixtureItem DEPRECATED_BUS = new DeprecatedBusFixtureItem();
    static final Item FIBER = new PendingFiberItem();

    private QuantumNativePartFixtures() {}

    static synchronized void registerFixtureItems() throws Exception {
        if (item != null) return;
        QuantumControllerSuspensionTest.initializeHeadlessPlatform();
        // The Forge loader strips absent integration interfaces before ItemMultiPart initializes. In this JVM,
        // supply only the base proxy and let the production initializer assign the actual part identity.
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Unsafe unsafe = (Unsafe) unsafeField.get(null);
        Field proxyField = AEBasePart.class.getDeclaredField("proxy");
        proxyField.setAccessible(true);
        Field nodeField = QuantumNodePart.class.getDeclaredField("quantumNode");
        nodeField.setAccessible(true);

        item = new ItemBlockNetworkQuantumNode(null) {

            @Override
            public IPart createPartFromItemStack(ItemStack stack) {
                try {
                    QuantumNodePart part = (QuantumNodePart) unsafe.allocateInstance(QuantumNodePart.class);
                    AENetworkProxy proxy = new FixtureNetworkProxy(part);
                    proxy.setValidSides(EnumSet.noneOf(ForgeDirection.class));
                    proxyField.set(part, proxy);
                    nodeField.set(part, new TileEntityNetworkQuantumNode());
                    part.initializeItem(this);
                    return part;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            }
        };
        for (Field field : RegistryNamespaced.class.getDeclaredFields()) {
            if (field.getType() == ObjectIntIdentityMap.class) {
                field.setAccessible(true);
                ObjectIntIdentityMap ids = (ObjectIntIdentityMap) field.get(Item.itemRegistry);
                ids.func_148746_a(item, 31181);
                ids.func_148746_a(RECOVERED, 31182);
                ids.func_148746_a(STORAGE_BUS, 31184);
                ids.func_148746_a(DEPRECATED_BUS, 31185);
                ids.func_148746_a(FIBER, 31183);
                return;
            }
        }
        throw new AssertionError("Missing vanilla item ID map");
    }

    static GridConnection fixtureConnection(GridNode node, ForgeDirection direction) throws Exception {
        Unsafe unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        GridConnection connection = (GridConnection) unsafe.allocateInstance(GridConnection.class);
        field(GridConnection.class, "sideA").set(connection, node);
        field(GridConnection.class, "sideB").set(connection, new GridNode(node.getGridBlock()));
        field(GridConnection.class, "fromAtoB").set(connection, direction);
        return connection;
    }

    static int streamedMask(FixtureBus source, FixtureBus client) throws Exception {
        ByteBuf data = Unpooled.buffer();
        try {
            source.getCableBus()
                .writeToStream(data);
            client.getCableBus()
                .readFromStream(data);
            assertEquals(0, data.readableBytes());
            return QuantumNodePart.centerOf(client)
                .quantumNode()
                .getConnectedSidesMask();
        } finally {
            data.release();
        }
    }

    static QuantumNodePart installClientCenter(FixtureWorld world) {
        FixtureBus bus = new FixtureBus();
        bus.setWorldObj(world);
        world.tile = bus;
        assertEquals(ForgeDirection.UNKNOWN, bus.addPart(new ItemStack(item), ForgeDirection.UNKNOWN, null));
        return QuantumNodePart.centerOf(bus);
    }

    static boolean syncVisual(QuantumNodePart part, boolean linked) throws Exception {
        ByteBuf data = Unpooled.buffer();
        try {
            data.writeByte(3)
                .writeBoolean(linked)
                .writeByte(5);
            return part.readFromStream(data);
        } finally {
            data.release();
        }
    }

    static QuantumNodePart installWiringFixture(FixtureBus bus) throws Exception {
        assertEquals(ForgeDirection.UNKNOWN, bus.addPart(new ItemStack(item), ForgeDirection.UNKNOWN, null));
        QuantumNodePart part = QuantumNodePart.centerOf(bus);
        field(QuantumNodePart.class, "quantumNode").set(part, new RecordingNativeNode());
        part.setPartHostInfo(ForgeDirection.UNKNOWN, bus.getCableBus(), bus);
        for (ForgeDirection side : new ForgeDirection[] { ForgeDirection.EAST, ForgeDirection.WEST }) {
            assertEquals(side, bus.addPart(new ItemStack(FIBER), side, null));
            PendingFiber fiber = (PendingFiber) bus.getPart(side);
            fiber.inner = gridNode(Collections.emptyList());
            fiber.outer = gridNode(Collections.emptyList());
        }
        return part;
    }

    static IGridNode gridNode(List<IGridConnection> edges) {
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (node, method, args) -> {
                assertEquals("getConnections", method.getName());
                return new ReadOnlyCollection<>(edges);
            });
    }

    static IGridConnection edgeTo(IGridNode neighbor) {
        return (IGridConnection) Proxy.newProxyInstance(
            IGridConnection.class.getClassLoader(),
            new Class<?>[] { IGridConnection.class },
            (edge, method, args) -> {
                assertEquals("getOtherSide", method.getName());
                return neighbor;
            });
    }

    static void loadConvertedFixture(NBTTagCompound data, FixtureBus bus) {
        DEPRECATED_BUS.reading = bus;
        try {
            QuantumLegacyNodeMigration.loadVerifiedParts(data, bus.getCableBus());
        } finally {
            DEPRECATED_BUS.reading = null;
        }
    }

    static NBTTagCompound proxyIdentity(int player, long security, long storage) {
        NBTTagCompound state = new NBTTagCompound();
        state.setInteger("p", player);
        state.setLong("k", security);
        state.setLong("g", storage);
        return state;
    }

    static NBTTagCompound save(TileCableBus bus) {
        NBTTagCompound saved = new NBTTagCompound();
        bus.getCableBus()
            .writeToNBT(saved);
        return saved;
    }

    static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    static NBTTagCompound binding() {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("anchorDim", -17);
        data.setInteger("anchorX", 24);
        data.setInteger("anchorY", 40);
        data.setInteger("anchorZ", -48);
        data.setInteger("color", 7);
        data.setString("anchorGeneration", "generation");
        return data;
    }

    static NBTTagCompound legacyInstallData(Item sideItem) {
        return legacyInstallData(sideItem, ForgeDirection.EAST, 37);
    }

    static NBTTagCompound legacyInstallData(Item sideItem, ForgeDirection side, int priority) {
        NBTTagCompound data = binding();
        NBTTagCompound attachments = new NBTTagCompound();
        NBTTagCompound state = new NBTTagCompound();
        state.setInteger("priority", priority);
        int ordinal = side.ordinal();
        attachments.setTag("def:" + ordinal, new ItemStack(sideItem).writeToNBT(new NBTTagCompound()));
        attachments.setTag("extra:" + ordinal, state);
        data.setTag("partContainer", attachments);
        return data;
    }

    static InstallWorld installWorld() throws Exception {
        InstallWorld world = (InstallWorld) ((Unsafe) field(Unsafe.class, "theUnsafe").get(null))
            .allocateInstance(InstallWorld.class);
        field(World.class, "provider").set(world, new WorldProviderSurface());
        world.loadedTileEntityList = new ArrayList<>();
        world.prepared = new FixtureBus();
        world.preparedOwner = world.prepared.getCableBus();
        world.original = new Block(Material.rock) {};
        world.multipart = new Block(Material.rock) {

            @Override
            public TileEntity createTileEntity(World ignored, int metadata) {
                return world.prepared;
            }
        };
        world.block = world.original;
        world.metadata = 3;
        return world;
    }

    static final class DeprecatedBusFixtureItem extends Item implements IPartItem {

        FixtureBus reading;
        ForgeDirection side = ForgeDirection.EAST;

        @Override
        public IPart createPartFromItemStack(ItemStack stack) {
            return new DeprecatedBusConfigPart(stack, reading, side);
        }
    }

    static final class DeprecatedBusConfigPart extends AEBasePart implements IPartDeprecated {

        private final FixtureBus reading;
        private final ForgeDirection side;
        private final int conversion;
        private NBTTagCompound convertedDefinition;

        DeprecatedBusConfigPart(ItemStack stack, FixtureBus reading, ForgeDirection side) {
            super(stack);
            this.reading = reading;
            this.side = side;
            this.conversion = stack.getItemDamage();
        }

        @Override
        public NBTTagCompound transformPart(NBTTagCompound definition) {
            if (conversion == 1) return null;
            Item replacement = conversion == 2 ? RECOVERED : STORAGE_BUS;
            convertedDefinition = new ItemStack(replacement, conversion == 3 ? 2 : 1).writeToNBT(definition);
            return convertedDefinition;
        }

        @Override
        public NBTTagCompound transformNBT(NBTTagCompound previous) {
            NBTTagCompound converted = conversion == 4 ? null : previous;
            if (converted != null) {
                converted.setInteger("priority", converted.getInteger("legacyPriority"));
                converted.removeTag("legacyPriority");
                if (conversion == 5) converted.removeTag("part");
            }
            if (reading != null) QuantumLegacyNodeMigration
                .recordNativeConversion(reading.getCableBus(), side, convertedDefinition, converted);
            return converted;
        }
    }

    static final class StorageBusFixtureItem extends Item implements IPartItem {

        @Override
        public IPart createPartFromItemStack(ItemStack stack) {
            return new StorageBusConfigPart(stack);
        }
    }

    static final class StorageBusConfigPart extends AEBasePart {

        final ConfigManager settings = new ConfigManager((manager, setting, value) -> {});
        int priority;

        StorageBusConfigPart(ItemStack stack) {
            super(stack);
            settings.registerSetting(Settings.STORAGE_FILTER, StorageFilter.NONE);
        }

        @Override
        public void readFromNBT(NBTTagCompound data) {
            super.readFromNBT(data);
            settings.readFromNBT(data);
            priority = data.getInteger("priority");
        }

        @Override
        public void writeToNBT(NBTTagCompound data) {
            super.writeToNBT(data);
            settings.writeToNBT(data);
            data.setInteger("priority", priority);
        }
    }

    static final class PendingFiberItem extends Item implements IPartItem {

        @Override
        public IPart createPartFromItemStack(ItemStack stack) {
            return new PendingFiber(stack);
        }
    }

    static final class NativeAttachmentFixture implements AutoCloseable {

        final FixtureBus bus = new FixtureBus();
        final FixtureWorld world;
        final Grid grid;
        final GridNode center, inner;
        final PendingFiber fiber;
        final AttachmentRecoveryNode owner;
        final AEConfig previousConfig;
        IGridConnection bridge;
        boolean anchorAvailable;
        boolean buildAllowed;
        int nativeRefusals;

        NativeAttachmentFixture() throws Exception {
            Unsafe unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
            world = (FixtureWorld) unsafe.allocateInstance(FixtureWorld.class);
            world.loaded = true;
            world.tile = bus;
            field(World.class, "provider").set(world, new WorldProviderSurface());

            FixtureBus original = new FixtureBus();
            assertEquals(ForgeDirection.UNKNOWN, original.addPart(new ItemStack(item), ForgeDirection.UNKNOWN, null));
            QuantumNodePart.centerOf(original)
                .readFromNBT(binding());
            assertEquals(ForgeDirection.EAST, original.addPart(new ItemStack(FIBER), ForgeDirection.EAST, null));
            NBTTagCompound config = new NBTTagCompound();
            config.setTag("part", proxyIdentity(41, 42L, 43L));
            config.setTag("outer", proxyIdentity(71, 72L, 73L));
            original.getPart(ForgeDirection.EAST)
                .readFromNBT(config);

            NBTTagCompound saved = save(original);
            bus.getCableBus()
                .readFromNBT(saved);
            fiber = (PendingFiber) bus.getPart(ForgeDirection.EAST);
            QuantumNodePart centerPart = QuantumNodePart.centerOf(bus);
            owner = new AttachmentRecoveryNode();
            field(QuantumNodePart.class, "quantumNode").set(centerPart, owner);
            centerPart.setPartHostInfo(ForgeDirection.UNKNOWN, bus.getCableBus(), bus);
            centerPart.readFromNBT(saved.getCompoundTag("extra:6"));
            bus.setWorldObj(world);
            owner.getWorldObj();

            grid = (Grid) unsafe.allocateInstance(Grid.class);
            field(Grid.class, "id").set(grid, UUID.randomUUID());
            Map<Class<? extends IGridCache>, IGridCache> caches = new HashMap<>();
            caches.put(
                IPathingGrid.class,
                (IPathingGrid) Proxy.newProxyInstance(
                    IPathingGrid.class.getClassLoader(),
                    new Class<?>[] { IPathingGrid.class },
                    (pathing, method, args) -> {
                        assertEquals("repath", method.getName());
                        return null;
                    }));
            field(Grid.class, "caches").set(grid, caches);
            field(Grid.class, "machines").set(grid, new HashMap<>());
            center = gridNode(centerPart.getProxy());
            ((FixtureNetworkProxy) centerPart.getProxy()).node = center;
            inner = gridNode(fiber.getProxy());
            fiber.inner = inner;
            fiber.outer = new GridNode((AENetworkProxy) field(PartQuartzFiber.class, "outerProxy").get(fiber));

            AEConfig configFixture = (AEConfig) unsafe.allocateInstance(AEConfig.class);
            field(AEConfig.class, "featureFlags").set(configFixture, EnumSet.noneOf(AEFeature.class));
            previousConfig = AEConfig.instance;
            AEConfig.instance = configFixture;
        }

        GridNode gridNode(IGridBlock block) throws Exception {
            GridNode node = new GridNode(block) {

                @Override
                public void updateState() {}
            };
            field(GridNode.class, "myGrid").set(node, grid);
            return node;
        }

        void load() throws Exception {
            fiber.inner = null;
            bus.getCableBus()
                .addToWorld();
            fiber.inner = inner;
            try {
                if (!QuantumConnectionSecurity.permitsNativeConnectionAfterOverride(center, inner))
                    throw new SecurityConnectionException();
                new GridConnection(center, inner, ForgeDirection.UNKNOWN);
            } catch (SecurityConnectionException denied) {
                nativeRefusals++;
                owner.rememberNativeSideConnection(bus.getCableBus(), ForgeDirection.EAST, center, inner);
            }
        }

        void bridgeReady() throws Exception {
            anchorAvailable = true;
            if (bridge == null) {
                bridge = new GridConnection(center, gridNode(center.getGridBlock()), ForgeDirection.UNKNOWN);
                field(TileEntityNetworkQuantumNode.class, "connection").set(owner, bridge);
            }
            Method rediscover = TileEntityNetworkQuantumNode.class
                .getDeclaredMethod("rediscoverNativeNeighbors", IGridNode.class, IGridConnection.class);
            rediscover.setAccessible(true);
            rediscover.invoke(owner, center, bridge);
        }

        void runRecovery() throws Exception {
            for (IWorldCallable<?> callback : takeCallbacks()) {
                callback.call(world);
            }
        }

        @SuppressWarnings("unchecked")
        Queue<IWorldCallable<?>> takeCallbacks() throws ReflectiveOperationException {
            Map<World, Queue<IWorldCallable<?>>> queued = (Map<World, Queue<IWorldCallable<?>>>) field(
                TickHandler.class,
                "callQueue").get(TickHandler.INSTANCE);
            return queued.remove(world);
        }

        void assertNativeEdge(IGridConnection edge) {
            assertTrue(edge instanceof GridConnection);
            assertEquals(
                1,
                inner.getConnections()
                    .size());
            assertSame(
                edge,
                inner.getConnections()
                    .iterator()
                    .next());
            assertTrue(QuantumConnectionMembership.contains(center, edge));
            assertSame(inner, edge.getOtherSide(center));
            assertSame(center, edge.getOtherSide(inner));
            assertEquals(ForgeDirection.UNKNOWN, edge.getDirection(center));
            assertEquals(ForgeDirection.UNKNOWN, edge.getDirection(inner));
        }

        void removeEdge(IGridConnection edge) throws Exception {
            Method remove = GridNode.class.getDeclaredMethod("removeConnection", IGridConnection.class);
            remove.setAccessible(true);
            remove.invoke(edge.a(), edge);
            remove.invoke(edge.b(), edge);
        }

        void unload() throws Exception {
            field(TileEntityNetworkQuantumNode.class, "connection").set(owner, null);
            bus.getCableBus()
                .removeFromWorld();
        }

        @Override
        public void close() throws Exception {
            try {
                takeCallbacks();
                unload();
            } finally {
                AEConfig.instance = previousConfig;
            }
        }

        final class AttachmentRecoveryNode extends TileEntityNetworkQuantumNode {

            int recoveryAttempts;

            @Override
            public void nativePartReady() {
                nativeHostLoaded();
            }

            @Override
            public boolean isNativeConnectionAuthorized(IGridNode first, IGridNode second) {
                return anchorAvailable ? buildAllowed : super.isNativeConnectionAuthorized(first, second);
            }

            @Override
            protected void connectPartNodes(IGridNode first, IGridNode second) throws FailedConnection {
                recoveryAttempts++;
                if (!QuantumConnectionSecurity.permitsNativeConnectionAfterOverride(first, second))
                    throw new SecurityConnectionException();
                super.connectPartNodes(first, second);
            }
        }
    }

    static final class PendingFiber extends PartQuartzFiber {

        IGridNode inner, outer;

        PendingFiber(ItemStack stack) {
            super(stack);
        }

        @Override
        public IGridNode getGridNode() {
            return inner;
        }

        @Override
        public IGridNode getExternalFacingNode() {
            return outer;
        }

        @Override
        public void addToWorld() {}

        @Override
        public void writeToNBT(NBTTagCompound tag) {
            super.writeToNBT(tag);
            try {
                saveDeferredProxy(getProxy(), tag);
                saveDeferredProxy((AENetworkProxy) field(PartQuartzFiber.class, "outerProxy").get(this), tag);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        }

        private void saveDeferredProxy(AENetworkProxy proxy, NBTTagCompound tag) throws ReflectiveOperationException {
            QuantumSidePartProxyPersistence.writeDeferred(
                this,
                (IGridNode) field(AENetworkProxy.class, "node").get(proxy),
                (String) field(AENetworkProxy.class, "nbtName").get(proxy),
                (NBTTagCompound) field(AENetworkProxy.class, "data").get(proxy),
                tag);
        }
    }

    static final class RecordingNativeNode extends TileEntityNetworkQuantumNode {

        final List<IGridConnection> existing = new ArrayList<>();
        final IGridNode core = gridNode(existing);
        final List<IGridNode> wired = new ArrayList<>();

        @Override
        public IGridNode getCoreGridNode() {
            return core;
        }

        @Override
        protected void connectPartNodes(IGridNode first, IGridNode second) {
            assertSame(core, first);
            wired.add(second);
            existing.add(edgeTo(second));
        }
    }

    static final class InstallWorld extends World {

        Block original, multipart, block;
        TileEntity tile;
        FixtureBus prepared;
        CableBusContainer preparedOwner;
        int metadata, fault, blockWrites, tileWrites;

        InstallWorld() {
            super((ISaveHandler) null, "migration", (WorldProvider) null, (WorldSettings) null, (Profiler) null);
        }

        TileEntityNetworkQuantumNode legacy(NBTTagCompound saved) {
            TileEntityNetworkQuantumNode node = new TileEntityNetworkQuantumNode();
            node.readFromNBT(saved);
            node.setWorldObj(this);
            this.tile = node;
            loadedTileEntityList.add(node);
            return node;
        }

        @Override
        public boolean blockExists(int x, int y, int z) {
            return true;
        }

        @Override
        public Block getBlock(int x, int y, int z) {
            return block;
        }

        @Override
        public int getBlockMetadata(int x, int y, int z) {
            return metadata;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return tile;
        }

        @Override
        public boolean setBlock(int x, int y, int z, Block selected, int meta, int flags) {
            blockWrites++;
            if (selected == multipart && fault == 1) return false;
            if (tile != null) tile.invalidate();
            block = selected;
            metadata = meta;
            tile = selected == multipart ? new FixtureBus() : new TileEntityNetworkQuantumNode();
            tile.setWorldObj(this);
            if (tile.canUpdate()) loadedTileEntityList.add(tile);
            if (selected == multipart && fault == 2) throw new IllegalStateException("Injected after setBlock");
            return true;
        }

        @Override
        public void setTileEntity(int x, int y, int z, TileEntity value) {
            tileWrites++;
            if (value == null || value.isInvalid()) return;
            if (value.canUpdate()) loadedTileEntityList.add(value);
            if (tile != null) tile.invalidate();
            value.setWorldObj(this);
            tile = value;
            if (value == prepared && fault == 3) throw new IllegalStateException("Injected after installing the tile");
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

    static final class FixtureBus extends TileCableBus {

        int updates;
        Runnable changed;

        @Override
        public void markForSave() {}

        @Override
        public void markForUpdate() {
            updates++;
        }

        @Override
        public void partChanged() {
            if (changed != null) changed.run();
        }
    }

    static final class FixtureNetworkProxy extends AENetworkProxy {

        GridNode node;
        Runnable beforeInvalidation;
        int invalidations;

        FixtureNetworkProxy(QuantumNodePart part) {
            super(part, "part", null, true);
        }

        @Override
        public IGridNode getNode() {
            return node;
        }

        @Override
        public void invalidate() {
            invalidations++;
            if (beforeInvalidation != null) beforeInvalidation.run();
            node = null;
            super.invalidate();
        }
    }

    static final class FixtureWorld extends World {

        TileEntity tile;
        IChunkProvider provider;
        boolean loaded;

        FixtureWorld() {
            super((ISaveHandler) null, "fixture", (WorldProvider) null, (WorldSettings) null, (Profiler) null);
        }

        @Override
        public boolean blockExists(int x, int y, int z) {
            return loaded;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            assertTrue("An unloaded chunk must not be queried", loaded);
            return tile;
        }

        @Override
        public IChunkProvider getChunkProvider() {
            return provider;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return provider;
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
