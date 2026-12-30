// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.multiplayer.ChunkProviderClient;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import com.miaokatze.gtswn.client.QuantumVoxelParticleHandler;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.ClientProxy;
import com.miaokatze.gtswn.main.CommonProxy;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import appeng.api.parts.IPart;
import appeng.tile.networking.TileCableBus;
import cpw.mods.fml.common.eventhandler.EventBus;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.IEventListener;
import cpw.mods.fml.common.eventhandler.ListenerList;
import cpw.mods.fml.common.gameevent.TickEvent;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class NativeParticleRetentionTest {

    private final QuantumVoxelParticleHandler handler = QuantumVoxelParticleHandler.INSTANCE;
    private final TickEvent.ClientTickEvent end = new TickEvent.ClientTickEvent(TickEvent.Phase.END);
    private FixtureWorld world;
    private Minecraft client, previousClient;
    private CommonProxy previousProxy;
    private boolean previousEnabled;
    private int previousDensity;
    private static Item center, side;
    private final IEventListener chunkDispatch = event -> {
        if (event instanceof ChunkEvent.Unload) handler.unloadChunk((ChunkEvent.Unload) event);
    };
    private int forgeBusId;

    @BeforeClass
    public static void registerParts() throws Exception {
        QuantumNodeNativePartTest.registerFixtureItems();
        center = (Item) field(QuantumNodeNativePartTest.class, "item").get(null);
        side = (Item) field(QuantumNodeNativePartTest.class, "FIBER").get(null);
        for (Class<?> type : new Class<?>[] { QuantumNodePart.class, TileEntityNetworkQuantumNode.class,
            QuantumVoxelParticleHandler.class, ClientProxy.class, TileCableBus.class, ChunkProviderClient.class }) {
            System.out.println(
                type.getSimpleName() + " loaded from "
                    + type.getProtectionDomain()
                        .getCodeSource()
                        .getLocation());
        }
    }

    @Before
    public void createClient() throws Exception {
        previousClient = Minecraft.getMinecraft();
        previousProxy = GTSimpleWirelessNetwork.proxy;
        previousEnabled = Config.quantumParticlesEnabled;
        previousDensity = Config.quantumParticleDensityPercent;
        world = allocate(FixtureWorld.class);
        world.isRemote = true;
        world.failLookupAfter = -1;
        world.chunks = new ChunkProviderClient(world);
        world.loadedTileEntityList = new ArrayList<>();
        field(World.class, "field_147483_b").set(world, new ArrayList<>());
        field(World.class, "unloadedEntityList").set(world, new ArrayList<>());
        field(World.class, "rand").set(world, new Random(41) {

            @Override
            public double nextDouble() {
                return 0;
            }
        });
        client = allocate(Minecraft.class);
        field(Minecraft.class, "theMinecraft").set(null, client);
        field(Minecraft.class, "field_152352_aC").set(client, Thread.currentThread());
        client.theWorld = world;
        client.gameSettings = new GameSettings();
        client.thePlayer = allocate(EntityClientPlayerMP.class);
        client.thePlayer.posY = 64;
        client.renderViewEntity = client.thePlayer;
        GTSimpleWirelessNetwork.proxy = new ClientProxy();
        Config.quantumParticlesEnabled = true;
        Config.quantumParticleDensityPercent = 100;
        // Plain JUnit never initializes FML's active mod owner and EventTransformer. Use the Forge
        // Bus listener list directly while the native ChunkProvider/Chunk still posts the real event.
        forgeBusId = field(EventBus.class, "busID").getInt(MinecraftForge.EVENT_BUS);
        new ChunkEvent.Unload(new Chunk(world, 0, 0)).getListenerList()
            .register(forgeBusId, EventPriority.NORMAL, chunkDispatch);
    }

    @After
    public void restoreClient() throws Exception {
        ListenerList.unregisterAll(forgeBusId, chunkDispatch);
        if (world != null) handler.unload(new WorldEvent.Unload(world));
        Config.quantumParticlesEnabled = previousEnabled;
        Config.quantumParticleDensityPercent = previousDensity;
        GTSimpleWirelessNetwork.proxy = previousProxy;
        field(Minecraft.class, "theMinecraft").set(null, previousClient);
    }

    @Test
    public void sameLoadedChunkMustNotRetainRemovedCentersDuringBothOffModes() throws Exception {
        client.gameSettings.particleSetting = 2;
        world.chunks.loadChunk(0, 0);
        FixtureBus live = installBus(2);
        TileEntityNetworkQuantumNode survivor = attachLinked(live);
        FixtureBus target = installBus(5);
        IPart fiber = target.getPart(ForgeDirection.UP);
        List<TileEntityNetworkQuantumNode> removed = new ArrayList<>();
        int keptWithVanillaDisabled = 0;
        for (int cycle = 0; cycle < 64; cycle++) {
            if (cycle == 32) {
                keptWithVanillaDisabled = retained(removed);
                client.gameSettings.particleSetting = 0;
                Config.quantumParticleDensityPercent = 0;
            }
            removed.add(attachLinked(target));
            removeCenterFromRealStream(target);
            assertNull(target.getPart(ForgeDirection.UNKNOWN));
            assertSame(fiber, target.getPart(ForgeDirection.UP));
            assertSame(target, world.getTileEntity(5, 64, 0));
            handler.tick(end);
            assertTrue(particles().isEmpty());
        }
        int keptWithDensityZero = retained(removed.subList(32, 64));
        int storedWhileOff = sources().size();
        assertTrue(sources().contains(survivor));
        assertTrue(world.loadedTileEntityList.isEmpty());
        Config.quantumParticleDensityPercent = 100;
        handler.tick(end);
        assertEquals(1, sources().size());
        assertTrue(sources().contains(survivor));
        assertTrue("An unchanged active source needs no replacement network packet", particlesFrom(survivor) > 0);
        System.out.println(
            "disabled native removal staleWithVanillaOff=" + keptWithVanillaDisabled
                + " staleWithDensityZero="
                + keptWithDensityZero
                + " strongSourcesWhileOff="
                + storedWhileOff
                + " reenabledParticles="
                + particlesFrom(survivor));
        assertEquals(
            "Removed centers still reachable in the same loaded chunk while particles are off",
            0,
            keptWithVanillaDisabled + keptWithDensityZero);
    }

    @Test
    public void nativeClientChunkUnloadsRetireSourcesWhileRenderingIsOff() throws Exception {
        client.gameSettings.particleSetting = 2;
        world.chunks.loadChunk(0, 0);
        TileEntityNetworkQuantumNode survivor = attachLinked(installBus(2));
        for (int cycle = 0; cycle < 24; cycle++) {
            int chunk = cycle % 2 + 1;
            Chunk loaded = world.chunks.loadChunk(chunk, 0);
            FixtureBus host = installBus(chunk * 16 + 1);
            TileEntityNetworkQuantumNode remote = attachLinked(host);
            assertTrue(sources().contains(remote));
            assertFalse(loaded.isEmpty());
            world.chunks.unloadChunk(chunk, 0);
            assertTrue(
                world.chunks.provideChunk(chunk, 0)
                    .isEmpty());
            assertFalse(
                "Real native ChunkEvent.Unload must synchronously prune the detached source",
                sources().contains(remote));
            assertTrue(sources().contains(survivor));
        }
        assertEquals(1, sources().size());
        client.gameSettings.particleSetting = 0;
        handler.tick(end);
        assertTrue(particlesFrom(survivor) > 0);
        System.out
            .println("normal native chunk unload cycles=24 stale=0 reenabledParticles=" + particlesFrom(survivor));
    }

    @Test
    public void sourceScratchPreservesPostPruneOrderAndClearsAfterFailedTick() throws Exception {
        world.chunks.loadChunk(0, 0);
        for (int x = 1; x <= 10; x++) attachLinked(installBus(x));
        world.chunks.provideChunk(0, 0).chunkTileEntityMap.remove(new ChunkPosition(3, 64, 0));
        world.chunks.provideChunk(0, 0).chunkTileEntityMap.remove(new ChunkPosition(7, 64, 0));

        Method collect = handler.getClass()
            .getDeclaredMethod("collectSources", World.class);
        collect.setAccessible(true);
        List<?> scratch = (List<?>) field(handler.getClass(), "sources").get(handler);
        collect.invoke(handler, world);
        assertEquals(8, sources().size());
        assertEquals(new ArrayList<>(sources()), scratch);
        scratch.clear();

        world.failLookupAfter = 1;
        try {
            handler.tick(end);
            fail("The second tile lookup should fail after one source has already been collected");
        } catch (IllegalStateException expected) {
            assertEquals("fixture lookup", expected.getMessage());
        }
        assertTrue("A failed tick left a strong reference in its scratch list", scratch.isEmpty());
        world.failLookupAfter = -1;
        handler.tick(end);
        assertTrue("A successful tick left a strong reference in its scratch list", scratch.isEmpty());
    }

    private FixtureBus installBus(int x) {
        FixtureBus host = new FixtureBus();
        host.setWorldObj(world);
        host.xCoord = x;
        host.yCoord = 64;
        Chunk chunk = world.chunks.provideChunk(x >> 4, 0);
        assertFalse(chunk.isEmpty());
        chunk.chunkTileEntityMap.put(new ChunkPosition(x & 15, 64, 0), host);
        assertEquals(ForgeDirection.UP, host.addPart(new ItemStack(side), ForgeDirection.UP, null));
        return host;
    }

    private static TileEntityNetworkQuantumNode attachLinked(FixtureBus host) throws Exception {
        assertEquals(ForgeDirection.UNKNOWN, host.addPart(new ItemStack(center), ForgeDirection.UNKNOWN, null));
        QuantumNodePart part = QuantumNodePart.centerOf(host);
        ByteBuf visual = Unpooled.buffer();
        try {
            visual.writeByte(3)
                .writeBoolean(true)
                .writeByte(5);
            assertTrue(part.readFromStream(visual));
            assertEquals(0, visual.readableBytes());
        } finally {
            visual.release();
        }
        return part.quantumNode();
    }

    private static void removeCenterFromRealStream(FixtureBus host) throws Exception {
        FixtureBus sender = new FixtureBus();
        assertEquals(ForgeDirection.UP, sender.addPart(new ItemStack(side), ForgeDirection.UP, null));
        ByteBuf state = Unpooled.buffer();
        try {
            sender.getCableBus()
                .writeToStream(state);
            host.getCableBus()
                .readFromStream(state);
            assertEquals(0, state.readableBytes());
        } finally {
            state.release();
        }
    }

    private int retained(List<TileEntityNetworkQuantumNode> removed) throws Exception {
        Set<?> current = sources();
        int count = 0;
        for (TileEntityNetworkQuantumNode node : removed) if (current.contains(node)) count++;
        return count;
    }

    private Set<?> sources() throws Exception {
        return (Set<?>) field(handler.getClass(), "nodes").get(handler);
    }

    private List<?> particles() throws Exception {
        return (List<?>) field(handler.getClass(), "particles").get(handler);
    }

    private int particlesFrom(TileEntityNetworkQuantumNode source) throws Exception {
        int count = 0;
        for (Object particle : particles()) if (field(particle.getClass(), "source").get(particle) == source) count++;
        return count;
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field found = type.getDeclaredField(name);
        found.setAccessible(true);
        return found;
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        return type.cast(
            unsafe.getMethod("allocateInstance", Class.class)
                .invoke(field(unsafe, "theUnsafe").get(null), type));
    }

    private static final class FixtureBus extends TileCableBus {

        @Override
        public void markForSave() {}

        @Override
        public void markForUpdate() {}

        @Override
        public void partChanged() {}
    }

    private static final class FixtureWorld extends WorldClient {

        ChunkProviderClient chunks;
        int failLookupAfter;

        FixtureWorld() {
            super(null, null, 0, null, null);
        }

        @Override
        public ChunkProviderClient getChunkProvider() {
            return chunks;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            if (failLookupAfter >= 0 && failLookupAfter-- == 0) throw new IllegalStateException("fixture lookup");
            Chunk chunk = chunks.provideChunk(x >> 4, z >> 4);
            return chunk.chunkTileEntityMap.get(new ChunkPosition(x & 15, y, z & 15));
        }
    }
}
