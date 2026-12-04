// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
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
import java.util.Set;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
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
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import org.junit.BeforeClass;
import org.junit.Test;

import com.miaokatze.gtswn.client.QuantumVoxelParticleHandler;
import com.miaokatze.gtswn.common.items.ItemBlockNetworkQuantumNode;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.crossmod.mm.AEPartCopy;
import com.miaokatze.gtswn.main.CommonProxy;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import appeng.api.config.Settings;
import appeng.api.config.StorageFilter;
import appeng.api.exceptions.FailedConnection;
import appeng.api.exceptions.SecurityConnectionException;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridCache;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.pathing.IPathingGrid;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartDeprecated;
import appeng.api.parts.IPartItem;
import appeng.api.parts.PartItemStack;
import appeng.api.util.AEColor;
import appeng.core.AEConfig;
import appeng.core.features.AEFeature;
import appeng.hooks.TickHandler;
import appeng.me.Grid;
import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.helpers.AENetworkProxy;
import appeng.parts.AEBasePart;
import appeng.parts.networking.PartQuartzFiber;
import appeng.tile.networking.TileCableBus;
import appeng.util.ConfigManager;
import appeng.util.IWorldCallable;
import appeng.util.ReadOnlyCollection;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import sun.misc.Unsafe;

public class QuantumNodeNativePartTest {

    private static ItemBlockNetworkQuantumNode item;
    private static final Item RECOVERED = new Item();
    private static final Item STORAGE_BUS = new StorageBusFixtureItem();
    private static final DeprecatedBusFixtureItem DEPRECATED_BUS = new DeprecatedBusFixtureItem();
    private static final Item FIBER = new PendingFiberItem();

    @BeforeClass
    public static synchronized void registerFixtureItems() throws Exception {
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

    @Test
    public void nativeCenterUsesTheActualHostWithoutAllocatingLegacyHostState() throws Exception {
        FixtureBus bus = new FixtureBus();
        assertEquals(ForgeDirection.UNKNOWN, bus.addPart(new ItemStack(item), ForgeDirection.UNKNOWN, null));
        TileEntityNetworkQuantumNode node = QuantumNodePart.centerOf(bus)
            .quantumNode();
        assertSame(bus.getCableBus(), node.getPartContainer());
        for (String name : new String[] { "partContainer", "cablePart", "partConnectionRetries",
            "adjacentConnectionRetries" }) {
            assertNull(name, field(TileEntityNetworkQuantumNode.class, name).get(node));
        }

        TileEntityNetworkQuantumNode legacy = new TileEntityNetworkQuantumNode();
        assertFalse(legacy.hasParts());
        assertSame(legacy.getPartContainer(), legacy.getPartContainer());
        assertSame(legacy.getCablePart(), legacy.getPart(ForgeDirection.UNKNOWN));
    }

    @Test
    public void nativeSideAndDirectionalChangesMarkTheRealHostForUpdate() throws Exception {
        FixtureBus bus = new FixtureBus();
        assertEquals(ForgeDirection.UNKNOWN, bus.addPart(new ItemStack(item), ForgeDirection.UNKNOWN, null));
        QuantumNodePart center = QuantumNodePart.centerOf(bus);
        FixtureNetworkProxy proxy = (FixtureNetworkProxy) center.getProxy();
        bus.setWorldObj(
            (FixtureWorld) ((Unsafe) field(Unsafe.class, "theUnsafe").get(null)).allocateInstance(FixtureWorld.class));
        int previous = bus.updates;
        assertEquals(ForgeDirection.EAST, bus.addPart(new ItemStack(FIBER), ForgeDirection.EAST, null));
        assertTrue(bus.updates > previous);

        proxy.node = new GridNode(proxy);
        Method addConnection = GridNode.class.getDeclaredMethod("addConnection", IGridConnection.class);
        Method removeConnection = GridNode.class.getDeclaredMethod("removeConnection", IGridConnection.class);
        addConnection.setAccessible(true);
        removeConnection.setAccessible(true);
        int east = 1 << ForgeDirection.EAST.ordinal();
        int west = 1 << ForgeDirection.WEST.ordinal();

        previous = bus.updates;
        GridConnection wireless = fixtureConnection(proxy.node, ForgeDirection.UNKNOWN);
        addConnection.invoke(proxy.node, wireless);
        assertEquals(previous, bus.updates);
        assertEquals(
            east,
            center.quantumNode()
                .computeConnectedSidesMask());

        GridConnection physical = fixtureConnection(proxy.node, ForgeDirection.WEST);
        addConnection.invoke(proxy.node, physical);
        assertEquals(previous + 1, bus.updates);

        FixtureBus client = new FixtureBus();
        assertEquals(east | west, streamedMask(bus, client));

        previous = bus.updates;
        removeConnection.invoke(proxy.node, physical);
        assertEquals(previous + 1, bus.updates);
        assertEquals(east, streamedMask(bus, client));

        proxy.node = null;
        previous = bus.updates;
        bus.removePart(ForgeDirection.EAST, false);
        assertNull(bus.getPart(ForgeDirection.EAST));
        assertTrue(bus.updates > previous);
        assertEquals(0, streamedMask(bus, client));
    }

    private static GridConnection fixtureConnection(GridNode node, ForgeDirection direction) throws Exception {
        // Test the native endpoint notification without creating a world-owned AE grid and its caches.
        Unsafe unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        GridConnection connection = (GridConnection) unsafe.allocateInstance(GridConnection.class);
        field(GridConnection.class, "sideA").set(connection, node);
        field(GridConnection.class, "sideB").set(connection, new GridNode(node.getGridBlock()));
        field(GridConnection.class, "fromAtoB").set(connection, direction);
        return connection;
    }

    private static int streamedMask(FixtureBus source, FixtureBus client) throws Exception {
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

    @Test
    public void nativeCenterIsUnavailableToDiscoveryDuringReentrantProxyInvalidation() {
        FixtureBus bus = new FixtureBus();
        assertEquals(ForgeDirection.UNKNOWN, bus.addPart(new ItemStack(item), ForgeDirection.UNKNOWN, null));
        QuantumNodePart part = QuantumNodePart.centerOf(bus);
        FixtureNetworkProxy proxy = (FixtureNetworkProxy) part.getProxy();
        proxy.node = new GridNode(proxy);
        assertSame(proxy.node, part.getGridNode());
        proxy.beforeInvalidation = () -> {
            assertNull(part.getGridNode());
            assertNull(part.getGridNode(ForgeDirection.EAST));
            part.removeFromWorld();
        };

        part.removeFromWorld();

        assertEquals(1, proxy.invalidations);
        assertNull(part.getGridNode());
    }

    @Test
    public void nativeContainerRecreatesTheCenterIdentityFromDiskAndClientStream() throws Exception {
        FixtureBus original = new FixtureBus();
        ItemStack offered = new ItemStack(item, 1, 3);
        offered.setTagCompound(binding());
        assertEquals(ForgeDirection.UNKNOWN, original.addPart(offered, ForgeDirection.EAST, null));
        QuantumNodePart part = QuantumNodePart.centerOf(original);
        assertNotNull(part);
        assertSame(part.quantumNode(), QuantumNodeTypes.core(part));
        assertNull(AEPartCopy.transferablePart(original, ForgeDirection.UNKNOWN));
        assertFalse(
            part.quantumNode()
                .hasAnchor());
        assertNull(part.getGridNode());
        assertSame(
            item,
            part.getProxy()
                .getMachineRepresentation()
                .getItem());
        assertTrue(
            part.getProxy()
                .hasFlag(GridFlags.DENSE_CAPACITY));
        assertFalse(part.changeColor(AEColor.Red, null));
        assertEquals(AEColor.Transparent, part.getCableColor());
        for (PartItemStack use : new PartItemStack[] { PartItemStack.World, PartItemStack.Network,
            PartItemStack.Pick }) {
            assertSame(
                item,
                part.getItemStack(use)
                    .getItem());
            assertEquals(
                0,
                part.getItemStack(use)
                    .getItemDamage());
            assertNull(
                part.getItemStack(use)
                    .getTagCompound());
        }
        assertNull(part.getItemStack(PartItemStack.Break));
        assertNull(part.getItemStack(PartItemStack.Wrench));

        part.readFromNBT(binding());
        assertEquals(ForgeDirection.EAST, original.addPart(new ItemStack(FIBER), ForgeDirection.EAST, null));
        NBTTagCompound saved = new NBTTagCompound();
        original.getCableBus()
            .writeToNBT(saved);
        assertSame(
            item,
            ItemStack.loadItemStackFromNBT(saved.getCompoundTag("def:6"))
                .getItem());
        assertEquals(
            7,
            saved.getCompoundTag("extra:6")
                .getInteger("color"));

        FixtureBus restored = new FixtureBus();
        restored.getCableBus()
            .readFromNBT(saved);
        QuantumNodePart restoredPart = QuantumNodePart.centerOf(restored);
        assertNotNull(restoredPart);
        FixtureWorld world = (FixtureWorld) ((Unsafe) field(Unsafe.class, "theUnsafe").get(null))
            .allocateInstance(FixtureWorld.class);
        restored.setWorldObj(world);
        assertNull(restoredPart.getGridNode());
        assertEquals(
            -17,
            restoredPart.quantumNode()
                .getAnchorDim());
        assertEquals(
            "generation",
            restoredPart.quantumNode()
                .getAnchorGeneration());
        NBTTagCompound secondSave = new NBTTagCompound();
        restored.getCableBus()
            .writeToNBT(secondSave);
        assertEquals(saved, secondSave);

        ByteBuf data = Unpooled.buffer();
        try {
            restored.getCableBus()
                .writeToStream(data);
            FixtureBus client = new FixtureBus();
            client.getCableBus()
                .readFromStream(data);
            assertEquals(0, data.readableBytes());
            QuantumNodePart decoded = QuantumNodePart.centerOf(client);
            assertNotNull(decoded);
            assertSame(
                item,
                decoded.getItemStack(PartItemStack.Network)
                    .getItem());
            assertFalse(
                decoded.quantumNode()
                    .hasAnchor());
            assertEquals(
                7,
                decoded.quantumNode()
                    .getColorIndex());
            assertFalse(
                decoded.quantumNode()
                    .isLinkedClient());
            assertTrue(client.getPart(ForgeDirection.EAST) instanceof PartQuartzFiber);
            assertEquals(
                1 << ForgeDirection.EAST.ordinal(),
                decoded.quantumNode()
                    .getConnectedSidesMask());
        } finally {
            data.release();
        }
    }

    @Test
    public void nativeVisualSyncTracksOnlyTheLiveLinkedCenterAndClearsOnUnload() throws Exception {
        FixtureWorld world = (FixtureWorld) ((Unsafe) field(Unsafe.class, "theUnsafe").get(null))
            .allocateInstance(FixtureWorld.class);
        field(World.class, "isRemote").setBoolean(world, true);
        world.loaded = true;
        world.provider = (IChunkProvider) Proxy.newProxyInstance(
            IChunkProvider.class.getClassLoader(),
            new Class<?>[] { IChunkProvider.class },
            (provider, method, args) -> {
                assertEquals("chunkExists", method.getName());
                return world.loaded;
            });

        QuantumVoxelParticleHandler handler = QuantumVoxelParticleHandler.INSTANCE;
        Set<?> sources = (Set<?>) field(QuantumVoxelParticleHandler.class, "nodes").get(handler);
        List<Runnable> received = new ArrayList<>();
        CommonProxy previous = GTSimpleWirelessNetwork.proxy;
        GTSimpleWirelessNetwork.proxy = new CommonProxy() {

            @Override
            public void handleSyncQuantumNodeVisual(World syncedWorld, TileEntityNetworkQuantumNode node) {
                assertSame(world, syncedWorld);
                received.add(() -> handler.updateNativeNode(syncedWorld, node));
            }
        };

        try {
            QuantumNodePart first = installClientCenter(world);
            assertTrue(syncVisual(first, true));
            assertFalse(syncVisual(first, true));
            received.remove(0)
                .run();
            received.remove(0)
                .run();
            assertEquals(Collections.singleton(first.quantumNode()), sources);
            assertSame(world, field(QuantumVoxelParticleHandler.class, "currentWorld").get(handler));

            assertTrue(syncVisual(first, false));
            received.remove(0)
                .run();
            assertTrue(sources.isEmpty());

            assertTrue(syncVisual(first, true));
            QuantumNodePart replacement = installClientCenter(world);
            received.remove(0)
                .run();
            assertTrue(sources.isEmpty());
            assertTrue(syncVisual(replacement, true));
            received.remove(0)
                .run();
            assertEquals(Collections.singleton(replacement.quantumNode()), sources);

            assertFalse(syncVisual(replacement, true));
            handler.unload(new WorldEvent.Unload(world));
            world.loaded = false;
            received.remove(0)
                .run();
            assertTrue(sources.isEmpty());
            assertNull(field(QuantumVoxelParticleHandler.class, "currentWorld").get(handler));
        } finally {
            GTSimpleWirelessNetwork.proxy = previous;
            handler.unload(new WorldEvent.Unload(world));
        }
    }

    private static QuantumNodePart installClientCenter(FixtureWorld world) {
        FixtureBus bus = new FixtureBus();
        bus.setWorldObj(world);
        world.tile = bus;
        assertEquals(ForgeDirection.UNKNOWN, bus.addPart(new ItemStack(item), ForgeDirection.UNKNOWN, null));
        return QuantumNodePart.centerOf(bus);
    }

    private static boolean syncVisual(QuantumNodePart part, boolean linked) throws Exception {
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

    @Test
    public void ordinaryHostLoadOwnsWiringWhileLateBindingRecoversOnlyMissingInnerNodes() throws Exception {
        FixtureBus ordinaryHost = new FixtureBus();
        QuantumNodePart ordinary = installWiringFixture(ordinaryHost);
        RecordingNativeNode ordinaryCore = (RecordingNativeNode) ordinary.quantumNode();
        ordinary.readFromNBT(binding());
        ordinary.addToWorld();
        ordinary.activateBoundGrid();
        assertTrue(ordinaryCore.wired.isEmpty());

        FixtureBus lateHost = new FixtureBus();
        QuantumNodePart late = installWiringFixture(lateHost);
        RecordingNativeNode lateCore = (RecordingNativeNode) late.quantumNode();
        PendingFiber east = (PendingFiber) lateHost.getPart(ForgeDirection.EAST);
        PendingFiber west = (PendingFiber) lateHost.getPart(ForgeDirection.WEST);
        lateCore.existing.add(edgeTo(west.getGridNode()));

        late.addToWorld();
        assertFalse(lateCore.hasAnchor());
        assertTrue(lateCore.wired.isEmpty());
        late.readFromNBT(binding());
        late.activateBoundGrid();
        late.activateBoundGrid();

        assertEquals(1, lateCore.wired.size());
        assertSame(east.getGridNode(), lateCore.wired.get(0));
        assertSame(east, lateHost.getPart(ForgeDirection.EAST));
        assertSame(west, lateHost.getPart(ForgeDirection.WEST));
        assertSame(late, QuantumNodePart.centerOf(lateHost));
    }

    @Test
    public void savedQuartzFiberRecoversItsNativeInnerEdgeAfterTheBridgeIsReady() throws Exception {
        try (NativeAttachmentFixture fixture = new NativeAttachmentFixture()) {
            assertNull(DimensionManager.getWorld(fixture.owner.getAnchorDim()));
            assertFalse(QuantumConnectionSecurity.permitsNativeConnectionAfterOverride(fixture.center, fixture.inner));
            fixture.load();
            assertEquals(1, fixture.nativeRefusals);
            assertTrue(fixture.owner.hasPendingNativeSides());
            assertFalse(fixture.owner.isLinked());
            assertSame(fixture.fiber, fixture.bus.getPart(ForgeDirection.EAST));
            assertTrue(
                fixture.inner.getConnections()
                    .isEmpty());

            fixture.buildAllowed = true;
            fixture.bridgeReady();
            assertTrue(fixture.owner.isLinked());
            fixture.runRecovery();

            assertEquals(
                "The online center must recover the original UNKNOWN side edge",
                1,
                fixture.inner.getConnections()
                    .size());
            IGridConnection edge = fixture.inner.getConnections()
                .iterator()
                .next();
            fixture.assertNativeEdge(edge);
            assertSame(fixture.fiber, fixture.bus.getPart(ForgeDirection.EAST));
            assertTrue(
                fixture.fiber.getExternalFacingNode()
                    .getConnections()
                    .isEmpty());
            NBTTagCompound config = save(fixture.bus).getCompoundTag("extra:5");
            assertEquals(proxyIdentity(41, 42L, 43L), config.getCompoundTag("part"));
            assertEquals(proxyIdentity(71, 72L, 73L), config.getCompoundTag("outer"));

            fixture.bridgeReady();
            fixture.runRecovery();
            fixture.assertNativeEdge(edge);
            assertEquals(1, fixture.owner.recoveryAttempts);
            assertFalse(fixture.owner.hasPendingNativeSides());
        }
    }

    @Test
    public void bridgeReadyWithoutFailedNativeLoadDoesNotTryToWireTheHost() throws Exception {
        try (NativeAttachmentFixture fixture = new NativeAttachmentFixture()) {
            fixture.anchorAvailable = true;
            fixture.buildAllowed = true;
            fixture.load();
            assertFalse(fixture.owner.hasPendingNativeSides());
            IGridConnection edge = fixture.inner.getConnections()
                .iterator()
                .next();
            fixture.removeEdge(edge);
            fixture.bridgeReady();
            fixture.runRecovery();

            assertEquals(0, fixture.nativeRefusals);
            assertEquals(0, fixture.owner.recoveryAttempts);
            assertTrue(
                fixture.inner.getConnections()
                    .isEmpty());
        }
    }

    @Test
    public void bridgeRecoveryKeepsAnEdgeThatWasAlreadyRestored() throws Exception {
        try (NativeAttachmentFixture fixture = new NativeAttachmentFixture()) {
            fixture.load();
            fixture.buildAllowed = true;
            IGridConnection existing = new GridConnection(fixture.center, fixture.inner, ForgeDirection.UNKNOWN);
            fixture.bridgeReady();
            fixture.runRecovery();

            fixture.assertNativeEdge(existing);
            assertEquals(0, fixture.owner.recoveryAttempts);
            assertFalse(fixture.owner.hasPendingNativeSides());
        }
    }

    @Test
    public void bridgeRecoveryDoesNotWireTheReplacementOfARefusedSidePart() throws Exception {
        try (NativeAttachmentFixture fixture = new NativeAttachmentFixture()) {
            fixture.load();
            fixture.bus.removePart(ForgeDirection.EAST, true);
            assertEquals(ForgeDirection.EAST, fixture.bus.addPart(new ItemStack(FIBER), ForgeDirection.EAST, null));
            PendingFiber replacement = (PendingFiber) fixture.bus.getPart(ForgeDirection.EAST);
            replacement.inner = fixture.gridNode(replacement.getProxy());

            fixture.buildAllowed = true;
            fixture.bridgeReady();
            fixture.runRecovery();

            assertSame(replacement, fixture.bus.getPart(ForgeDirection.EAST));
            assertTrue(
                replacement.inner.getConnections()
                    .isEmpty());
            assertTrue(
                fixture.inner.getConnections()
                    .isEmpty());
            assertEquals(0, fixture.owner.recoveryAttempts);
            assertFalse(fixture.owner.hasPendingNativeSides());
        }
    }

    @Test
    public void bridgeRecoveryRechecksAuthorizationAndKeepsDeniedPartInstalled() throws Exception {
        try (NativeAttachmentFixture fixture = new NativeAttachmentFixture()) {
            fixture.load();
            fixture.bridgeReady();
            fixture.runRecovery();

            assertTrue(fixture.owner.isLinked());
            assertSame(fixture.fiber, fixture.bus.getPart(ForgeDirection.EAST));
            assertTrue(
                fixture.inner.getConnections()
                    .isEmpty());
            assertTrue(fixture.owner.hasPendingNativeSides());
        }
    }

    @Test
    public void unloadDiscardsAQueuedSideRecovery() throws Exception {
        try (NativeAttachmentFixture fixture = new NativeAttachmentFixture()) {
            fixture.load();
            fixture.buildAllowed = true;
            fixture.bridgeReady();
            fixture.unload();
            fixture.runRecovery();

            assertNull(
                QuantumNodePart.centerOf(fixture.bus)
                    .getGridNode());
            assertTrue(
                fixture.inner.getConnections()
                    .isEmpty());
            assertEquals(0, fixture.owner.recoveryAttempts);
            assertFalse(fixture.owner.hasPendingNativeSides());
        }
    }

    private static QuantumNodePart installWiringFixture(FixtureBus bus) throws Exception {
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

    private static IGridNode gridNode(List<IGridConnection> edges) {
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (node, method, args) -> {
                assertEquals("getConnections", method.getName());
                return new ReadOnlyCollection<>(edges);
            });
    }

    private static IGridConnection edgeTo(IGridNode neighbor) {
        return (IGridConnection) Proxy.newProxyInstance(
            IGridConnection.class.getClassLoader(),
            new Class<?>[] { IGridConnection.class },
            (edge, method, args) -> {
                assertEquals("getOtherSide", method.getName());
                return neighbor;
            });
    }

    @Test
    public void deferredRecoveryIsOwnedByThePartAndCollectedOnlyOnce() {
        FixtureBus bus = new FixtureBus();
        bus.addPart(new ItemStack(item), ForgeDirection.UNKNOWN, null);
        QuantumNodePart part = QuantumNodePart.centerOf(bus);
        assertNotNull(part);
        NBTTagCompound data = binding();
        NBTTagList recovery = new NBTTagList();
        recovery.appendTag(new ItemStack(RECOVERED, 3).writeToNBT(new NBTTagCompound()));
        data.setTag("recoveredPartDrops", recovery);
        part.readFromNBT(data);

        bus.removePart(ForgeDirection.UNKNOWN, false);
        List<ItemStack> returned = new ArrayList<>();
        part.getDrops(returned, true);
        part.getDrops(returned, false);
        assertEquals(1, returned.size());
        assertSame(
            RECOVERED,
            returned.get(0)
                .getItem());
        assertEquals(3, returned.get(0).stackSize);
        assertTrue(
            bus.getCableBus()
                .isEmpty());

        bus.addPart(new ItemStack(item), ForgeDirection.UNKNOWN, null);
        QuantumNodePart next = QuantumNodePart.centerOf(bus);
        assertNotNull(next);
        next.readFromNBT(data);
        List<ItemStack> blockDrops = bus.getCableBus()
            .getDrops(new ArrayList<>());
        // Native AE collects the null Break stack as well and Platform.spawnDrops ignores that entry.
        assertEquals(2, blockDrops.size());
        assertNull(blockDrops.get(0));
        assertSame(
            RECOVERED,
            blockDrops.get(1)
                .getItem());
        assertEquals(3, blockDrops.get(1).stackSize);
        assertTrue(
            bus.getCableBus()
                .getNoDrops(new ArrayList<>())
                .isEmpty());
    }

    @Test
    public void migratedFiberKeepsBothUnconsumedProxyIdentitiesAcrossASecondNativeLoad() throws Exception {
        NBTTagCompound contents = new NBTTagCompound();
        contents.setTag("def:5", new ItemStack(FIBER).writeToNBT(new NBTTagCompound()));
        NBTTagCompound outside = proxyIdentity(71, 72L, 73L);
        NBTTagCompound inside = proxyIdentity(41, 42L, 43L);
        NBTTagCompound side = new NBTTagCompound();
        side.setTag("part", inside);
        side.setTag("outer", outside);
        contents.setTag("extra:5", side);
        NBTTagCompound old = new NBTTagCompound();
        old.setTag("partContainer", contents);

        NBTTagCompound prepared = QuantumLegacyNodeMigration.buildNativeData(old, new ItemStack(item));
        FixtureBus first = new FixtureBus();
        first.getCableBus()
            .readFromNBT(prepared);
        QuantumLegacyNodeMigration.verifyRestoredParts(prepared, first.getCableBus());
        PendingFiber firstFiber = (PendingFiber) first.getPart(ForgeDirection.EAST);
        AENetworkProxy firstInner = firstFiber.getProxy();
        AENetworkProxy firstOuter = (AENetworkProxy) field(PartQuartzFiber.class, "outerProxy").get(firstFiber);
        assertFalse(firstInner.isReady());
        assertFalse(firstOuter.isReady());
        assertNull(field(AENetworkProxy.class, "node").get(firstInner));
        assertNull(field(AENetworkProxy.class, "node").get(firstOuter));
        NBTTagCompound firstSave = save(first);
        assertEquals(side, firstSave.getCompoundTag("extra:5"));
        assertEquals(side, prepared.getCompoundTag("extra:5"));

        first.invalidate();
        FixtureBus second = new FixtureBus();
        second.getCableBus()
            .readFromNBT(firstSave);
        assertEquals(side, save(second).getCompoundTag("extra:5"));
        PendingFiber secondFiber = (PendingFiber) second.getPart(ForgeDirection.EAST);
        NBTTagCompound live = proxyIdentity(91, 92L, 93L);
        IGridNode nativeNode = (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (node, method, args) -> {
                assertEquals("saveToNBT", method.getName());
                ((NBTTagCompound) args[1]).setTag((String) args[0], live.copy());
                return null;
            });
        field(AENetworkProxy.class, "node").set(secondFiber.getProxy(), nativeNode);
        NBTTagCompound afterReady = save(second).getCompoundTag("extra:5");
        assertEquals(live, afterReady.getCompoundTag("part"));
        assertEquals(outside, afterReady.getCompoundTag("outer"));

        FixtureBus ordinary = new FixtureBus();
        ordinary.getCableBus()
            .readFromNBT(contents);
        NBTTagCompound ordinarySave = save(ordinary).getCompoundTag("extra:5");
        assertFalse(ordinarySave.hasKey("part"));
        assertFalse(ordinarySave.hasKey("outer"));
    }

    @Test
    public void acceptsNativeStorageBusNormalizationDuringLegacyMigration() {
        ForgeDirection side = ForgeDirection.EAST;
        String definitionKey = "def:" + side.ordinal();
        String stateKey = "extra:" + side.ordinal();
        String filter = Settings.STORAGE_FILTER.name();

        // The native ConfigManager accepts this rv1/rv2 alias and serializes the corrected name.
        NBTTagCompound historical = new NBTTagCompound();
        historical.setString(filter, "EXTACTABLE_ONLY");
        historical.setInteger("priority", 37);
        NBTTagCompound contents = new NBTTagCompound();
        contents.setTag(definitionKey, new ItemStack(STORAGE_BUS).writeToNBT(new NBTTagCompound()));
        contents.setTag(stateKey, historical);
        NBTTagCompound legacy = binding();
        legacy.setTag("partContainer", contents);
        NBTTagCompound unchanged = (NBTTagCompound) legacy.copy();

        NBTTagCompound prepared = QuantumLegacyNodeMigration.buildNativeData(legacy, new ItemStack(item));
        FixtureBus bus = new FixtureBus();
        QuantumLegacyNodeMigration.loadVerifiedParts(prepared, bus.getCableBus());
        StorageBusConfigPart storage = (StorageBusConfigPart) bus.getPart(side);
        assertNotNull(storage);
        assertEquals(StorageFilter.EXTRACTABLE_ONLY, storage.settings.getSetting(Settings.STORAGE_FILTER));
        NBTTagCompound saved = save(bus);
        NBTTagCompound nativeState = saved.getCompoundTag(stateKey);
        assertEquals("EXTRACTABLE_ONLY", nativeState.getString(filter));
        assertEquals(37, nativeState.getInteger("priority"));
        assertEquals(contents.getCompoundTag(definitionKey), saved.getCompoundTag(definitionKey));
        assertEquals(unchanged, legacy);
        assertEquals(
            "EXTACTABLE_ONLY",
            prepared.getCompoundTag(stateKey)
                .getString(filter));

        FixtureBus reloaded = new FixtureBus();
        reloaded.getCableBus()
            .readFromNBT(saved);
        assertEquals(saved, save(reloaded));
    }

    @Test
    public void acceptsTheReplacementProducedByNativeDeprecatedPartConversion() {
        ForgeDirection side = ForgeDirection.EAST;
        String definitionKey = "def:" + side.ordinal();
        String stateKey = "extra:" + side.ordinal();
        NBTTagCompound previous = new NBTTagCompound();
        previous.setInteger("legacyPriority", 37);
        NBTTagCompound contents = new NBTTagCompound();
        contents.setTag(definitionKey, new ItemStack(DEPRECATED_BUS).writeToNBT(new NBTTagCompound()));
        contents.setTag(stateKey, previous);
        NBTTagCompound legacy = binding();
        legacy.setTag("partContainer", contents);
        NBTTagCompound unchanged = (NBTTagCompound) legacy.copy();

        NBTTagCompound prepared = QuantumLegacyNodeMigration.buildNativeData(legacy, new ItemStack(item));
        FixtureBus bus = new FixtureBus();
        loadConvertedFixture(prepared, bus);

        NBTTagCompound saved = save(bus);
        assertTrue(bus.getPart(side) instanceof StorageBusConfigPart);
        assertSame(
            STORAGE_BUS,
            ItemStack.loadItemStackFromNBT(saved.getCompoundTag(definitionKey))
                .getItem());
        assertEquals(
            37,
            saved.getCompoundTag(stateKey)
                .getInteger("priority"));
        assertEquals(unchanged, legacy);

        FixtureBus reloaded = new FixtureBus();
        reloaded.getCableBus()
            .readFromNBT(saved);
        assertEquals(saved, save(reloaded));
    }

    @Test
    public void rejectsLossyNativeDeprecatedConversions() {
        ForgeDirection side = ForgeDirection.EAST;
        String definitionKey = "def:" + side.ordinal();
        String stateKey = "extra:" + side.ordinal();
        for (int damage = 1; damage <= 5; damage++) {
            NBTTagCompound previous = new NBTTagCompound();
            previous.setInteger("legacyPriority", 37);
            previous.setTag("part", proxyIdentity(12, 31, 42));
            NBTTagCompound data = new NBTTagCompound();
            data.setTag(definitionKey, new ItemStack(DEPRECATED_BUS, 1, damage).writeToNBT(new NBTTagCompound()));
            data.setTag(stateKey, previous);
            NBTTagCompound legacy = binding();
            legacy.setTag("partContainer", data);
            NBTTagCompound unchanged = (NBTTagCompound) legacy.copy();
            NBTTagCompound prepared = QuantumLegacyNodeMigration.buildNativeData(legacy, new ItemStack(item));
            assertThrows(IllegalArgumentException.class, () -> loadConvertedFixture(prepared, new FixtureBus()));
            assertEquals(unchanged, legacy);
        }
    }

    private static void loadConvertedFixture(NBTTagCompound data, FixtureBus bus) {
        DEPRECATED_BUS.reading = bus;
        try {
            QuantumLegacyNodeMigration.loadVerifiedParts(data, bus.getCableBus());
        } finally {
            DEPRECATED_BUS.reading = null;
        }
    }

    private static final class DeprecatedBusFixtureItem extends Item implements IPartItem {

        private FixtureBus reading;

        @Override
        public IPart createPartFromItemStack(ItemStack stack) {
            return new DeprecatedBusConfigPart(stack, reading);
        }
    }

    // Implements the native conversion contract with a fixture-only registration.
    private static final class DeprecatedBusConfigPart extends AEBasePart implements IPartDeprecated {

        private final FixtureBus reading;
        private final int conversion;
        private NBTTagCompound convertedDefinition;

        DeprecatedBusConfigPart(ItemStack stack, FixtureBus reading) {
            super(stack);
            this.reading = reading;
            this.conversion = stack.getItemDamage();
        }

        @Override
        public NBTTagCompound transformPart(NBTTagCompound definition) {
            if (conversion == 1) return null;
            Item replacement = conversion == 2 ? RECOVERED : STORAGE_BUS;
            // Exercise AE's in-place conversion contract.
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
            // JUnit runs without LaunchWrapper. Supply the same hook values as the production Mixin.
            if (reading != null) QuantumLegacyNodeMigration
                .recordNativeConversion(reading.getCableBus(), ForgeDirection.EAST, convertedDefinition, converted);
            return converted;
        }
    }

    private static final class StorageBusFixtureItem extends Item implements IPartItem {

        @Override
        public IPart createPartFromItemStack(ItemStack stack) {
            return new StorageBusConfigPart(stack);
        }
    }

    private static final class StorageBusConfigPart extends AEBasePart {

        private final ConfigManager settings = new ConfigManager((manager, setting, value) -> {});
        private int priority;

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

    private static NBTTagCompound proxyIdentity(int player, long security, long storage) {
        NBTTagCompound state = new NBTTagCompound();
        state.setInteger("p", player);
        state.setLong("k", security);
        state.setLong("g", storage);
        return state;
    }

    private static NBTTagCompound save(FixtureBus bus) {
        NBTTagCompound saved = new NBTTagCompound();
        bus.getCableBus()
            .writeToNBT(saved);
        return saved;
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static final class PendingFiberItem extends Item implements IPartItem {

        @Override
        public IPart createPartFromItemStack(ItemStack stack) {
            return new PendingFiber(stack);
        }
    }

    private static final class NativeAttachmentFixture implements AutoCloseable {

        private final FixtureBus bus = new FixtureBus();
        private final FixtureWorld world;
        private final Grid grid;
        private final GridNode center, inner;
        private final PendingFiber fiber;
        private final AttachmentRecoveryNode owner;
        private final AEConfig previousConfig;
        private IGridConnection bridge;
        private boolean anchorAvailable;
        private boolean buildAllowed;
        private int nativeRefusals;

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

        private GridNode gridNode(IGridBlock block) throws Exception {
            GridNode node = new GridNode(block) {

                @Override
                public void updateState() {
                    // Native adjacent discovery has no adjacent tiles in this fixture.
                }
            };
            field(GridNode.class, "myGrid").set(node, grid);
            return node;
        }

        private void load() throws Exception {
            // Plain JUnit has neither the AE registries nor the transformer. Run the real host lifecycle,
            // then exercise the same constructor and the quantum hooks at the refused-side boundary.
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

        private void bridgeReady() throws Exception {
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

        private void runRecovery() throws Exception {
            for (IWorldCallable<?> callback : takeCallbacks()) {
                callback.call(world);
            }
        }

        @SuppressWarnings("unchecked")
        private Queue<IWorldCallable<?>> takeCallbacks() throws ReflectiveOperationException {
            Map<World, Queue<IWorldCallable<?>>> queued = (Map<World, Queue<IWorldCallable<?>>>) field(
                TickHandler.class,
                "callQueue").get(TickHandler.INSTANCE);
            return queued.remove(world);
        }

        private void assertNativeEdge(IGridConnection edge) {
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

        private void removeEdge(IGridConnection edge) throws Exception {
            Method remove = GridNode.class.getDeclaredMethod("removeConnection", IGridConnection.class);
            remove.setAccessible(true);
            remove.invoke(edge.a(), edge);
            remove.invoke(edge.b(), edge);
        }

        private void unload() throws Exception {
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

        private final class AttachmentRecoveryNode extends TileEntityNetworkQuantumNode {

            private int recoveryAttempts;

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

    private static final class PendingFiber extends PartQuartzFiber {

        private IGridNode inner, outer;

        PendingFiber(ItemStack stack) {
            super(stack);
        }

        @Override
        public IGridNode getGridNode() {
            // The fixture never launches Forge. The native proxy would query FML before checking readiness.
            return inner;
        }

        @Override
        public IGridNode getExternalFacingNode() {
            return outer;
        }

        @Override
        public void addToWorld() {
            // The fixture supplies grid nodes instead of starting the Forge-owned proxies.
        }

        @Override
        public void writeToNBT(NBTTagCompound tag) {
            super.writeToNBT(tag);
            // Plain JUnit has no LaunchWrapper transformer. Invoke the hook with the real native proxy fields.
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

    private static final class RecordingNativeNode extends TileEntityNetworkQuantumNode {

        private final List<IGridConnection> existing = new ArrayList<>();
        private final IGridNode core = gridNode(existing);
        private final List<IGridNode> wired = new ArrayList<>();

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

    private static NBTTagCompound binding() {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("anchorDim", -17);
        data.setInteger("anchorX", 24);
        data.setInteger("anchorY", 40);
        data.setInteger("anchorZ", -48);
        data.setInteger("color", 7);
        data.setString("anchorGeneration", "generation");
        return data;
    }

    @Test
    public void rollsBackAnInstallationFailureBeforeAndAfterTheReplacementIsStaged() throws Exception {
        for (int fault = 1; fault <= 3; fault++) {
            InstallWorld world = installWorld();
            world.fault = fault;
            NBTTagCompound saved = legacyInstallData(STORAGE_BUS);
            NBTTagCompound unchanged = (NBTTagCompound) saved.copy();
            TileEntityNetworkQuantumNode source = world.legacy(saved);

            assertEquals(
                QuantumLegacyNodeMigration.Result.RESTORED_LEGACY,
                QuantumLegacyNodeMigration.migrate(source, saved, world.multipart, new ItemStack(item)));

            assertSame(world.original, world.block);
            assertSame(source, world.tile);
            assertFalse(source.isInvalid());
            assertEquals(
                1L,
                world.loadedTileEntityList.stream()
                    .filter(tile -> tile == source)
                    .count());
            assertEquals(3, world.metadata);
            assertEquals(unchanged, saved);
            assertFalse(
                source.getPartContainer()
                    .isInWorld());
            assertTrue(source.getPart(ForgeDirection.EAST) instanceof StorageBusConfigPart);
            assertSame(source.getPartContainer(), world.preparedOwner);
            assertTrue(
                world.prepared.getCableBus()
                    .isEmpty());
        }
    }

    @Test
    public void refusesToOverwriteAHostThatChangesDuringPreparation() throws Exception {
        InstallWorld world = installWorld();
        NBTTagCompound saved = legacyInstallData(STORAGE_BUS);
        NBTTagCompound unchanged = (NBTTagCompound) saved.copy();
        TileEntityNetworkQuantumNode source = world.legacy(saved);
        TileEntity alternate = new TileEntityNetworkQuantumNode();
        world.prepared.changed = () -> world.tile = alternate;

        assertEquals(
            QuantumLegacyNodeMigration.Result.HOST_CHANGED,
            QuantumLegacyNodeMigration.migrate(source, saved, world.multipart, new ItemStack(item)));

        assertSame(world.original, world.block);
        assertSame(alternate, world.tile);
        assertEquals(3, world.metadata);
        assertEquals(0, world.blockWrites);
        assertEquals(0, world.tileWrites);
        assertEquals(unchanged, saved);
        assertFalse(source.hasParts());
    }

    @Test
    public void leavesTheOriginalHostAndItsNbtWhenAPartCannotBeVerified() throws Exception {
        InstallWorld world = installWorld();
        NBTTagCompound saved = legacyInstallData(RECOVERED);
        NBTTagCompound unchanged = (NBTTagCompound) saved.copy();
        TileEntityNetworkQuantumNode source = world.legacy(saved);

        assertThrows(
            IllegalArgumentException.class,
            () -> QuantumLegacyNodeMigration.migrate(source, saved, world.multipart, new ItemStack(item)));

        assertSame(world.original, world.block);
        assertSame(source, world.tile);
        assertEquals(3, world.metadata);
        assertEquals(0, world.blockWrites);
        assertEquals(0, world.tileWrites);
        assertEquals(unchanged, saved);
        assertFalse(source.hasParts());
    }

    private static NBTTagCompound legacyInstallData(Item sideItem) {
        NBTTagCompound data = binding();
        NBTTagCompound attachments = new NBTTagCompound();
        NBTTagCompound state = new NBTTagCompound();
        state.setInteger("priority", 37);
        int side = ForgeDirection.EAST.ordinal();
        attachments.setTag("def:" + side, new ItemStack(sideItem).writeToNBT(new NBTTagCompound()));
        attachments.setTag("extra:" + side, state);
        data.setTag("partContainer", attachments);
        return data;
    }

    private static InstallWorld installWorld() throws Exception {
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

    private static final class InstallWorld extends World {

        private Block original, multipart, block;
        private TileEntity tile;
        private FixtureBus prepared;
        private appeng.parts.CableBusContainer preparedOwner;
        private int metadata, fault, blockWrites, tileWrites;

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
            // Minecraft leaves invalidated tiles in its tick list until the next tile update pass.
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

    private static final class FixtureBus extends TileCableBus {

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

    private static final class FixtureNetworkProxy extends AENetworkProxy {

        private GridNode node;
        private Runnable beforeInvalidation;
        private int invalidations;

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

    private static final class FixtureWorld extends World {

        private TileEntity tile;
        private IChunkProvider provider;
        private boolean loaded;

        private FixtureWorld() {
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
