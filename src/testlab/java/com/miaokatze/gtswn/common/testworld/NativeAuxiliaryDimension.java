// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.EmptyChunk;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.ForgeChunkManager;

import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.miaokatzecore.testlab.base.TestLabDimensionBase;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** An exact Forge dimension and chunk lease inside the dedicated runner's disposable save. */
public final class NativeAuxiliaryDimension {

    private static final Set<NativeAuxiliaryDimension> ACTIVE = Collections.newSetFromMap(new ConcurrentHashMap<>());

    final int id;
    final Path directory;
    private final int providerType;
    private final BitSet allocatedDimensions;
    private WorldServer world;
    private ForgeChunkManager.Ticket ticket;
    private boolean registered = true;
    private boolean closing;

    private NativeAuxiliaryDimension(int id, Path directory, int providerType, BitSet allocatedDimensions) {
        this.id = id;
        this.directory = directory;
        this.providerType = providerType;
        this.allocatedDimensions = allocatedDimensions;
    }

    static NativeAuxiliaryDimension reserve(TestContext ctx) throws Exception {
        WorldServer runner = ctx.world();
        MinecraftServer server = MinecraftServer.getServer();
        TestWorldFixtures.requireTestWorld(runner);
        require(
            ctx,
            server.isDedicatedServer() && server.getConfigurationManager().playerEntityList.isEmpty(),
            "An owned dedicated Testlab save with no connected players is required");
        Path root = DimensionManager.getCurrentSaveRootDirectory()
            .toPath()
            .toRealPath();
        String folder = root.getFileName()
            .toString();
        require(ctx, folder.startsWith("MiaoHost-"), "Only the owned disposable save may host an auxiliary world");
        UUID.fromString(folder.substring("MiaoHost-".length()));
        require(
            ctx,
            runner.getSaveHandler()
                .getWorldDirectory()
                .toPath()
                .toRealPath()
                .equals(root),
            "The runner uses the verified disposable save root");

        int id = DimensionManager.getNextFreeDimId();
        require(
            ctx,
            id > 1 && id != runner.provider.dimensionId
                && !DimensionManager.isDimensionRegistered(id)
                && DimensionManager.getWorld(id) == null,
            "Forge provides a free auxiliary dimension ID");
        int providerType = DimensionManager.getProviderType(runner.provider.dimensionId);
        Field dimensionMap = DimensionManager.class.getDeclaredField("dimensionMap");
        dimensionMap.setAccessible(true);
        BitSet allocatedDimensions = (BitSet) dimensionMap.get(null);
        require(ctx, !allocatedDimensions.get(id), "The auxiliary ID starts with a clear Forge allocation bit");
        Path directory = root.resolve(WorldProviderTest.auxiliarySaveFolder(id));
        require(ctx, !Files.exists(directory, LinkOption.NOFOLLOW_LINKS), "The auxiliary save folder is vacant");
        DimensionManager.registerDimension(id, providerType);
        NativeAuxiliaryDimension auxiliary = new NativeAuxiliaryDimension(
            id,
            directory,
            providerType,
            allocatedDimensions);
        ACTIVE.add(auxiliary);
        return auxiliary;
    }

    static boolean ownsActiveWorld(World candidate) {
        if (candidate == null) return false;
        for (NativeAuxiliaryDimension auxiliary : ACTIVE) {
            if (auxiliary.owns(candidate)) return true;
        }
        return false;
    }

    private boolean owns(World candidate) {
        return registered && world != null
            && candidate == world
            && TestLabDimensionBase.ownsWorld(candidate, id, providerType, WorldProviderTest.class);
    }

    WorldServer load(TestContext ctx) {
        if (!registered || closing || DimensionManager.getWorld(id) != null)
            throw new IllegalStateException("The auxiliary dimension cannot be loaded from its present state");
        DimensionManager.initDimension(id);
        world = DimensionManager.getWorld(id);
        require(
            ctx,
            world != null && world != ctx.world()
                && world.provider instanceof WorldProviderTest
                && directory.getFileName()
                    .toString()
                    .equals(world.provider.getSaveFolder())
                && world.playerEntities.isEmpty()
                && Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS),
            "Forge created the auxiliary world from the verified disposable folder with no players");
        ticket = ForgeChunkManager
            .requestTicket(GTSimpleWirelessNetwork.instance, world, ForgeChunkManager.Type.NORMAL);
        require(ctx, ticket != null, "Forge issues the exact auxiliary world a Testlab chunk ticket");
        ticket.getModData()
            .setBoolean("GTSWNTestRun", true);
        return world;
    }

    void holdChunk(TestContext ctx, int x, int z) {
        int chunkX = x >> 4, chunkZ = z >> 4;
        ForgeChunkManager.forceChunk(ticket, new ChunkCoordIntPair(chunkX, chunkZ));
        boolean wasLoaded = world.theChunkProviderServer.chunkExists(chunkX, chunkZ);
        Chunk chunk = world.theChunkProviderServer.loadChunk(chunkX, chunkZ);
        boolean loaded = world.theChunkProviderServer.chunkExists(chunkX, chunkZ);
        ctx.event(
            "native_dimension_fixture_chunk",
            "world=" + System.identityHashCode(world)
                + " chunkX="
                + chunkX
                + " chunkZ="
                + chunkZ
                + " before="
                + wasLoaded
                + " after="
                + loaded
                + " autoProvide="
                + world.theChunkProviderServer.loadChunkOnProvideRequest
                + " class="
                + (chunk == null ? "null"
                    : chunk.getClass()
                        .getName()));
        require(
            ctx,
            loaded && chunk != null
                && !(chunk instanceof EmptyChunk)
                && chunk.xPosition == chunkX
                && chunk.zPosition == chunkZ,
            "An actual owned fixture chunk is loaded at the requested coordinates");
    }

    int heldChunks() {
        return ticket == null ? 0
            : ticket.getChunkList()
                .size();
    }

    boolean isRegistered() {
        return registered;
    }

    boolean isAllocated() {
        return allocatedDimensions.get(id);
    }

    boolean isUnloaded() {
        return DimensionManager.getWorld(id) == null;
    }

    void unload() {
        if (DimensionManager.getWorld(id) != world || world == null || !world.playerEntities.isEmpty())
            throw new IllegalStateException("Only the exact vacant auxiliary world may be queued for teardown");
        releaseTicket();
        DimensionManager.unloadWorld(id);
    }

    void close() {
        if (!registered || closing) return;
        if (isUnloaded()) unregister();
        else {
            unload();
            closing = true;
            FMLCommonHandler.instance()
                .bus()
                .register(this);
        }
    }

    @SubscribeEvent
    public void releaseAfterUnload(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !closing || !isUnloaded()) return;
        FMLCommonHandler.instance()
            .bus()
            .unregister(this);
        closing = false;
        try {
            unregister();
            GTSimpleWirelessNetwork.LOG.info("[GTSWN-TEST] Released auxiliary dimension {}", id);
        } catch (IllegalStateException failure) {
            GTSimpleWirelessNetwork.LOG.error("[GTSWN-TEST] Could not release auxiliary dimension {}", id, failure);
        }
    }

    private void releaseTicket() {
        if (ticket == null) return;
        ForgeChunkManager.releaseTicket(ticket);
        ticket = null;
    }

    private void unregister() {
        if (!registered || !isUnloaded()
            || !DimensionManager.isDimensionRegistered(id)
            || DimensionManager.getProviderType(id) != providerType)
            throw new IllegalStateException("The unloaded auxiliary dimension no longer has the owned registration");
        releaseTicket();
        DimensionManager.unregisterDimension(id);
        // Forge 1.7.10 retains positive dimension IDs in this bitset after unregistering.
        allocatedDimensions.clear(id);
        registered = false;
        world = null;
        ACTIVE.remove(this);
    }

    private static void require(TestContext ctx, boolean condition, String detail) {
        TestWorldFixtures.require(ctx, condition, detail);
    }
}
