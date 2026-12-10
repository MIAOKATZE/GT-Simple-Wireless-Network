// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.DEPRECATED_BUS;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.RECOVERED;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.STORAGE_BUS;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.binding;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.edgeTo;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.field;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.fixtureConnection;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.gridNode;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.installClientCenter;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.installWiringFixture;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.installWorld;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.legacyInstallData;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.loadConvertedFixture;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.proxyIdentity;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.save;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.streamedMask;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.syncVisual;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import org.junit.BeforeClass;
import org.junit.Test;

import com.miaokatze.gtswn.client.QuantumVoxelParticleHandler;
import com.miaokatze.gtswn.common.items.ItemBlockNetworkQuantumNode;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.FixtureBus;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.FixtureNetworkProxy;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.FixtureWorld;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.InstallWorld;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.NativeAttachmentFixture;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.PendingFiber;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.RecordingNativeNode;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.StorageBusConfigPart;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.crossmod.mm.AEPartCopy;
import com.miaokatze.gtswn.main.CommonProxy;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import appeng.api.config.Settings;
import appeng.api.config.StorageFilter;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.parts.PartItemStack;
import appeng.api.util.AEColor;
import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.helpers.AENetworkProxy;
import appeng.parts.networking.PartQuartzFiber;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import sun.misc.Unsafe;

public class QuantumNodeNativePartTest {

    private static ItemBlockNetworkQuantumNode item;
    private static final Item FIBER = QuantumNativePartFixtures.FIBER;

    @BeforeClass
    public static synchronized void registerFixtureItems() throws Exception {
        QuantumNativePartFixtures.registerFixtureItems();
        item = QuantumNativePartFixtures.item;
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
}
