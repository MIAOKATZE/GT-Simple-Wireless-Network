// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.EmptyChunk;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import com.google.common.collect.Iterables;
import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumNetworkColorSync;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.definitions.IBlockDefinition;
import appeng.api.definitions.IBlocks;
import appeng.api.definitions.IItemDefinition;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.hooks.TickHandler;
import appeng.me.helpers.AENetworkProxy;
import appeng.tile.AEBaseTile;
import appeng.tile.misc.TileInterface;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.util.item.AEItemStack;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Flows through native Forge dimension unload without stopping the world which runs Testlab. */
public final class NativeDimensionReloadScenario implements TestScenario {

    static final String ID = "quantum.native_dimension_reload";
    private static final int Y = TestWorldFixtures.Y, ANCHOR_X = -20, ANCHOR_Z = -12, SURVIVOR_X = -12;
    private static final int AUX_Z = -8, WIRED_X = 8, WIRED_Z = 8, STONES = 11;
    private static final int[] AUX_X = { -16, 0, 16 };
    private final TileEntityNetworkQuantumNode[] oldCenters = new TileEntityNetworkQuantumNode[AUX_X.length];
    private WorldServer runner, oldWorld, replacement;
    private MinecraftServer server;
    private ForgeChunkManager.Ticket ticket;
    private FakePlayer owner;
    private TileEntity controller, creative, survivorHost;
    private TileInterface lastPlacedInterface;
    private Field proxyNode;
    private int unloadRequestedAt;
    private TileEntityNetworkQuantumNode survivor;
    private ItemStack terminal;
    private Path auxiliaryDirectory;
    private Field pendingBridges;
    private Method bindingVotes;
    private BitSet allocatedDimensions;
    private IGrid originalWiredGrid;
    private String generation, unloadWitnessFailure;
    private int dimension, providerType, stage, oldPendingAtUnload, votesAtUnload, oldPendingAfterLateRetry,
        votesAfterLateTrack;
    private int loadEvents, unloadEvents;
    private boolean ownedRegistration, listeningForge, listeningFml, waitingForFailureCleanup;
    private boolean auxiliaryTickSeen, auxiliaryFixturePlaced;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "One native Forge world unloads and reloads under its original dimension ID";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 520;
    }

    @Override
    public void start(TestContext ctx) throws Exception {
        runner = ctx.world();
        TestWorldFixtures.requireTestWorld(runner);
        server = MinecraftServer.getServer();
        require(
            ctx,
            !ownedRegistration && server.isDedicatedServer() && noRealPlayers(),
            "A fresh owned dedicated Testlab save with no connected players is required");
        Path root = DimensionManager.getCurrentSaveRootDirectory()
            .toPath()
            .toRealPath();
        String folder = root.getFileName()
            .toString();
        require(
            ctx,
            folder.startsWith("MiaoHost-"),
            "Only the owned disposable dedicated save may host an auxiliary world");
        UUID.fromString(folder.substring("MiaoHost-".length()));
        require(
            ctx,
            runner.getSaveHandler()
                .getWorldDirectory()
                .toPath()
                .toRealPath()
                .equals(root),
            "The Testlab runner uses the verified disposable save root");
        dimension = DimensionManager.getNextFreeDimId();
        require(
            ctx,
            dimension > 1 && dimension != runner.provider.dimensionId
                && !DimensionManager.isDimensionRegistered(dimension)
                && DimensionManager.getWorld(dimension) == null,
            "Forge provides a free auxiliary dimension ID");
        providerType = DimensionManager.getProviderType(runner.provider.dimensionId);
        Field dimensionMap = DimensionManager.class.getDeclaredField("dimensionMap");
        dimensionMap.setAccessible(true);
        allocatedDimensions = (BitSet) dimensionMap.get(null);
        require(
            ctx,
            !allocatedDimensions.get(dimension),
            "The exact auxiliary ID starts with a clear Forge allocation bit");
        auxiliaryDirectory = root.resolve(WorldProviderTest.auxiliarySaveFolder(dimension));
        require(
            ctx,
            !Files.exists(auxiliaryDirectory, LinkOption.NOFOLLOW_LINKS),
            "The auxiliary provider save folder is vacant");
        pendingBridges = TileEntityNetworkQuantumNode.class.getDeclaredField("DEFERRED_BRIDGES");
        pendingBridges.setAccessible(true);
        proxyNode = AENetworkProxy.class.getDeclaredField("node");
        proxyNode.setAccessible(true);
        bindingVotes = QuantumNetworkColorSync.class.getDeclaredMethod("bindingVotes", int.class, Set.class);
        bindingVotes.setAccessible(true);
        oldWorld = replacement = null;
        originalWiredGrid = null;
        unloadWitnessFailure = null;
        auxiliaryTickSeen = auxiliaryFixturePlaced = false;
        lastPlacedInterface = null;
        unloadRequestedAt = -1;
        stage = loadEvents = unloadEvents = 0;
        owner = TestWorldFixtures.player(runner, TestWorldFixtures.owner("native-dimension-reload"));
        IBlocks blocks = AEApi.instance()
            .definitions()
            .blocks();
        controller = place(runner, ANCHOR_X, ANCHOR_Z, blocks.controller());
        creative = place(runner, ANCHOR_X - 1, ANCHOR_Z, blocks.energyCellCreative());
        require(ctx, runner.isAirBlock(SURVIVOR_X, Y, ANCHOR_Z), "The surviving center's coordinate is vacant");
        survivor = TestWorldFixtures.placeQuantumNode(runner, SURVIVOR_X, Y, ANCHOR_Z);
        survivorHost = runner.getTileEntity(SURVIVOR_X, Y, ANCHOR_Z);
        DimensionManager.registerDimension(dimension, providerType);
        ownedRegistration = true;
        require(ctx, allocatedDimensions.get(dimension), "Forge marks the auxiliary ID allocated while registered");
        MinecraftForge.EVENT_BUS.register(this);
        listeningForge = true;
        watchFml();
        loadAuxiliary(ctx, true);
        ctx.event(
            "native_dimension_loaded",
            "dimension=" + dimension
                + " world="
                + identity(oldWorld)
                + " runner="
                + identity(runner)
                + " folder="
                + auxiliaryDirectory.getFileName());
    }

    @Override
    public void tick(TestContext ctx) throws Exception {
        if (!noRealPlayers() || DimensionManager.getWorld(runner.provider.dimensionId) != runner)
            throw new IllegalStateException("The private Testlab runner changed or has a real player");
        if (stage == 0) {
            if (!auxiliaryFixturePlaced) {
                if (!auxiliaryTickSeen) return;
                placeAuxiliaryFixture(ctx);
                auxiliaryFixturePlaced = true;
                stopWatchingFml();
                return;
            }
            if (!ItemNetworkQuantumTerminal.isControllerActive((TileController) controller)) return;
            terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
            owner.setPosition(ANCHOR_X + .5, Y, ANCHOR_Z + 2.5);
            owner.inventory.setInventorySlotContents(0, terminal);
            ((ItemNetworkQuantumTerminal) terminal.getItem()).onItemUseFirst(
                terminal,
                owner,
                runner,
                ANCHOR_X,
                Y,
                ANCHOR_Z,
                ForgeDirection.SOUTH.ordinal(),
                .5F,
                .5F,
                .5F);
            require(ctx, ItemNetworkQuantumTerminal.isBound(terminal), "Normal terminal use binds the real controller");
            bind(ctx, survivor);
            generation = survivor.getAnchorGeneration();
            require(ctx, !generation.isEmpty(), "The controller has a real saved anchor generation");
            stage = 1;
            return;
        }
        if (stage == 1) {
            if (originalWiredGrid == null) {
                if (!survivor.isLinked()) return;
                originalWiredGrid = wiredGrid(oldWorld);
                if (originalWiredGrid == null) return;
                require(
                    ctx,
                    originalWiredGrid != node(controller).getGrid() && votes() == 1,
                    "The ordinary wired grid is separate and the surviving runner center has one vote");
                IMEMonitor<IAEItemStack> storage = storage(originalWiredGrid);
                require(
                    ctx,
                    storage.injectItems(stone(STONES), Actionable.MODULATE, new PlayerSource(owner, null)) == null
                        && stones(storage) == STONES,
                    "The actual independent ME chest stores eleven stones before unload");
                return;
            }
            for (TileEntityNetworkQuantumNode center : oldCenters) bind(ctx, center);
            // Use the real policy retry queue and its production tick budget, including normal native bridge creation.
            for (TileEntityNetworkQuantumNode center : oldCenters) center.retryAfterNativeSecurityChange();
            require(
                ctx,
                pending(oldWorld) == 3,
                "The three actual installed centers enter the native policy retry queue");
            TileEntityNetworkQuantumNode.retryDeferredBridges();
            int links = 0;
            for (TileEntityNetworkQuantumNode center : oldCenters) if (center.isLinked()) links++;
            require(
                ctx,
                links == 2 && pending(oldWorld) == 1 && votes() == 4,
                "Two real bridges consume the tick budget, leaving one genuine queued center and four same-anchor votes");
            ctx.event(
                "native_dimension_before_unload",
                "dimension=" + dimension + " linked=" + links + " pending=1 votes=4 wiredStone=11");
            stage = 2;
            watchFml();
            return;
        }
        if (stage == 2) {
            if (DimensionManager.getWorld(dimension) != null || unloadEvents == 0) return;
            stopWatchingFml();
            if (server.getTickCounter() < unloadRequestedAt + 3) return;
            if (unloadWitnessFailure != null) require(ctx, false, unloadWitnessFailure);
            require(ctx, lastPlacedInterface != null, "The last world tick placed the owned native ME interface");
            boolean retiredMember = registeredInterfaceMember(lastPlacedInterface);
            ctx.event(
                "native_dimension_last_ready",
                "retiredWorld=" + identity(oldWorld)
                    + " requestedTick="
                    + unloadRequestedAt
                    + " observedTick="
                    + server.getTickCounter()
                    + " registeredMember="
                    + retiredMember);
            require(
                ctx,
                !retiredMember,
                "A native interface placed just before dimension retirement must not join a grid in the retired World");
            require(
                ctx,
                Files.isRegularFile(auxiliaryDirectory.resolve("region/r.-1.-1.mca"), LinkOption.NOFOLLOW_LINKS),
                "Forge saved the actual auxiliary Anvil region before discarding the old World");
            ctx.event(
                "native_dimension_old_unloaded",
                "oldWorld=" + identity(oldWorld)
                    + " oldPending="
                    + oldPendingAtUnload
                    + " votes="
                    + votesAtUnload
                    + " afterLateRetry="
                    + oldPendingAfterLateRetry
                    + " afterLateTrack="
                    + votesAfterLateTrack);
            loadAuxiliary(ctx, false);
            require(
                ctx,
                replacement != oldWorld && replacement.provider.dimensionId == oldWorld.provider.dimensionId
                    && loadEvents == 2,
                "A real Forge load creates a different World object with the same dimension and save folder in the same JVM");
            ctx.event(
                "native_dimension_reloaded",
                "dimension=" + dimension
                    + " oldWorld="
                    + identity(oldWorld)
                    + " newWorld="
                    + identity(replacement)
                    + " runner="
                    + identity(runner));
            stage = 3;
            return;
        }
        if (stage == 3) {
            IGrid wired = wiredGrid(replacement);
            if (wired == null) return;
            TileEntity restoredInterface = replacement.getTileEntity(WIRED_X + 4, Y, WIRED_Z);
            require(
                ctx,
                restoredInterface instanceof TileInterface && restoredInterface != lastPlacedInterface,
                "The normally saved interface loads as a distinct tile in the replacement World");
            if (!registeredInterfaceMember((TileInterface) restoredInterface)) return;
            for (int index = 0; index < AUX_X.length; index++) {
                TileEntityNetworkQuantumNode restored = QuantumNodePart
                    .find(replacement.getTileEntity(AUX_X[index], Y, AUX_Z));
                if (restored == null || !restored.isLinked()) return;
                require(
                    ctx,
                    restored != oldCenters[index] && restored.getWorldObj() == replacement
                        && restored.hasAnchor()
                        && generation.equals(restored.getAnchorGeneration())
                        && restored.getAnchorDim() == runner.provider.dimensionId
                        && restored.getAnchorX() == ANCHOR_X
                        && restored.getAnchorZ() == ANCHOR_Z
                        && owner.getUniqueID()
                            .toString()
                            .equals(restored.getPlacerUUID())
                        && restored.getCoreGridNode()
                            .getGrid() == node(controller).getGrid(),
                    "Each persisted replacement object naturally reconnects to the original authorized anchor and grid");
            }
            require(
                ctx,
                wired != originalWiredGrid && wired != node(controller).getGrid() && stones(storage(wired)) == STONES,
                "The independent powered wired network reloads its real original stock from the same save");
            ctx.event(
                "native_dimension_rebound",
                "generation=" + generation
                    + " replacementCenters=3 votes="
                    + votes()
                    + " oldPending="
                    + pending(oldWorld)
                    + " wiredStone="
                    + stones(storage(wired)));
            boolean correct = unloadWitnessFailure == null && oldPendingAtUnload == 0
                && oldPendingAfterLateRetry == 0
                && votesAtUnload == 1
                && votesAfterLateTrack == 1
                && votes() == 4
                && pending(oldWorld) == 0
                && survivor.isLinked();
            if (!correct)
                unloadWitnessFailure = unloadWitnessFailure == null ? "Old World queue or votes survived or reappeared"
                    : unloadWitnessFailure;
            releaseTicket();
            DimensionManager.unloadWorld(dimension);
            stage = 4;
            return;
        }
        if (DimensionManager.getWorld(dimension) != null || unloadEvents < 2) return;
        unregisterAuxiliary();
        int remainingVotes = votes();
        ctx.event(
            "native_dimension_released",
            "dimension=" + dimension
                + " worldsUnloaded="
                + unloadEvents
                + " registered="
                + DimensionManager.isDimensionRegistered(dimension)
                + " ticket="
                + (ticket != null)
                + " allocationBit="
                + allocatedDimensions.get(dimension)
                + " survivingVotes="
                + remainingVotes);
        require(
            ctx,
            unloadWitnessFailure == null,
            unloadWitnessFailure == null ? "No old World state survives" : unloadWitnessFailure);
        require(
            ctx,
            remainingVotes == 1 && pending(replacement) == 0,
            "Releasing the replacement leaves only the untouched runner vote and no auxiliary retry");
        ctx.pass(
            "Native same-JVM dimension reload discards old pending work and votes while preserving the replacement and wired stock");
    }

    @SubscribeEvent
    public void onWorldLoad(WorldEvent.Load event) {
        if (ownedRegistration && event.world.provider.dimensionId == dimension) loadEvents++;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onWorldUnload(WorldEvent.Unload event) {
        if (!ownedRegistration || (event.world != oldWorld && event.world != replacement)) return;
        unloadEvents++;
        if (event.world != oldWorld) return;
        try {
            oldPendingAtUnload = pending(oldWorld);
            votesAtUnload = votes();
            for (TileEntityNetworkQuantumNode center : oldCenters) {
                center.retryAfterNativeSecurityChange();
                QuantumNetworkColorSync.track(center);
            }
            oldPendingAfterLateRetry = pending(oldWorld);
            votesAfterLateTrack = votes();
        } catch (ReflectiveOperationException | RuntimeException failure) {
            unloadWitnessFailure = failure.toString();
        }
    }

    @SubscribeEvent
    public void onAuxiliaryTick(TickEvent.WorldTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.world != oldWorld) return;
        auxiliaryTickSeen = true;
        if (stage != 2 || unloadRequestedAt >= 0) return;
        unloadRequestedAt = server.getTickCounter();
        try {
            lastPlacedInterface = (TileInterface) place(
                oldWorld,
                WIRED_X + 4,
                WIRED_Z,
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .iface(),
                auxiliaryPlacer());
            if (proxyNode.get(lastPlacedInterface.getProxy()) != null) {
                unloadWitnessFailure = "The last-tick native interface became ready before the unload request";
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            unloadWitnessFailure = failure.toString();
        } finally {
            releaseTicket();
            DimensionManager.unloadWorld(dimension);
        }
    }

    /** Inspect the existing proxy field without asking AE to create a missing node. */
    private boolean registeredInterfaceMember(TileInterface tile) throws IllegalAccessException {
        IGridNode existing = (IGridNode) proxyNode.get(tile.getProxy());
        IGrid grid = existing == null ? null : existing.getGrid();
        return grid != null && Iterables.contains(TickHandler.INSTANCE.getGridList(), grid)
            && grid.getMachines(TileInterface.class)
                .contains(existing);
    }

    @SubscribeEvent
    public void releaseAfterFailure(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !waitingForFailureCleanup
            || DimensionManager.getWorld(dimension) != null) return;
        waitingForFailureCleanup = false;
        stopWatchingFml();
        try {
            unregisterAuxiliary();
            GTSimpleWirelessNetwork.LOG
                .info("[GTSWN-TEST] Failed dimension-reload fixture released its auxiliary dimension {}", dimension);
        } catch (IllegalStateException ownershipFailure) {
            GTSimpleWirelessNetwork.LOG.error(
                "[GTSWN-TEST] Failed dimension-reload fixture could not release owned dimension {}",
                dimension,
                ownershipFailure);
        } finally {
            forgetWorlds();
        }
    }

    @Override
    public void cleanup(TestContext ctx) {
        releaseTicket();
        if (ownedRegistration) {
            WorldServer loaded = DimensionManager.getWorld(dimension);
            if (loaded == null) unregisterAuxiliary();
            else {
                require(
                    ctx,
                    (loaded == oldWorld || loaded == replacement) && loaded.playerEntities.isEmpty(),
                    "Only the exact vacant auxiliary world may be queued for teardown");
                waitingForFailureCleanup = true;
                watchFml();
                DimensionManager.unloadWorld(dimension);
                ctx.event(
                    "native_dimension_failure_cleanup",
                    "Exact private dimension queued for Forge unload before unregister: " + dimension);
            }
        }
        if (owner != null) owner.inventory.setInventorySlotContents(0, null);
        if (controller != null && runner.getTileEntity(ANCHOR_X, Y, ANCHOR_Z) == controller) {
            QuantumControllerRegistry.get(runner)
                .dequantize(ANCHOR_X, Y, ANCHOR_Z);
            removeOwned(ANCHOR_X, controller);
        }
        removeOwned(SURVIVOR_X, survivorHost);
        removeOwned(ANCHOR_X - 1, creative);
        if (!waitingForFailureCleanup) forgetWorlds();
    }

    private void loadAuxiliary(TestContext ctx, boolean initial) {
        DimensionManager.initDimension(dimension);
        WorldServer world = DimensionManager.getWorld(dimension);
        if (initial) oldWorld = world;
        else replacement = world;
        require(
            ctx,
            world != null && world != runner
                && world.provider instanceof WorldProviderTest
                && WorldProviderTest.auxiliarySaveFolder(dimension)
                    .equals(world.provider.getSaveFolder())
                && world.playerEntities.isEmpty()
                && Files.isDirectory(auxiliaryDirectory, LinkOption.NOFOLLOW_LINKS),
            "Forge loaded the auxiliary provider from the verified disposable folder with no players");
        ticket = ForgeChunkManager
            .requestTicket(GTSimpleWirelessNetwork.instance, world, ForgeChunkManager.Type.NORMAL);
        require(ctx, ticket != null, "Forge issues an auxiliary ticket for the exact fixture chunks");
        ticket.getModData()
            .setBoolean("GTSWNTestRun", true);
        for (int x : AUX_X) loadFixtureChunk(ctx, world, x, AUX_Z);
        loadFixtureChunk(ctx, world, WIRED_X, WIRED_Z);
        require(
            ctx,
            ticket.getChunkList()
                .size() == 4,
            "Exactly four owned auxiliary chunks are held");
    }

    private void loadFixtureChunk(TestContext ctx, WorldServer world, int x, int z) {
        int chunkX = x >> 4, chunkZ = z >> 4;
        ForgeChunkManager.forceChunk(ticket, new ChunkCoordIntPair(chunkX, chunkZ));
        boolean wasLoaded = world.theChunkProviderServer.chunkExists(chunkX, chunkZ);
        Chunk chunk = world.theChunkProviderServer.loadChunk(chunkX, chunkZ);
        boolean loaded = world.theChunkProviderServer.chunkExists(chunkX, chunkZ);
        ctx.event(
            "native_dimension_fixture_chunk",
            "world=" + identity(world)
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
            "The fixture holds an actual loaded chunk at the requested coordinates");
    }

    private void placeAuxiliaryFixture(TestContext ctx) {
        require(
            ctx,
            DimensionManager.getWorld(dimension) == oldWorld && loadEvents == 1,
            "The registered auxiliary World has already completed a native tick");
        FakePlayer placer = auxiliaryPlacer();
        IBlocks blocks = AEApi.instance()
            .definitions()
            .blocks();
        for (int index = 0; index < AUX_X.length; index++) {
            oldCenters[index] = installAuxiliaryCenter(ctx, AUX_X[index], placer, blocks.multiPart());
        }
        place(oldWorld, WIRED_X, WIRED_Z, blocks.energyCellCreative(), placer);
        TileEntity chest = place(oldWorld, WIRED_X + 1, WIRED_Z, blocks.chest(), placer);
        require(
            ctx,
            chest instanceof IInventory && chest.getWorldObj() == oldWorld,
            "The wired ME chest is in the auxiliary World");
        ((IInventory) chest).setInventorySlotContents(
            1,
            AEApi.instance()
                .definitions()
                .items()
                .cell1k()
                .maybeStack(1)
                .get());
        place(oldWorld, WIRED_X + 2, WIRED_Z, blocks.iface(), placer);
    }

    private TileEntityNetworkQuantumNode installAuxiliaryCenter(TestContext ctx, int x, FakePlayer placer,
        IBlockDefinition multipart) {
        Block expected = multipart.maybeBlock()
            .get();
        try {
            place(oldWorld, x, AUX_Z, multipart, placer);
        } catch (RuntimeException failure) {
            ctx.event(
                "native_dimension_center_placement",
                placementFacts(x, expected) + " addPart=NOT_ATTEMPTED cause=" + failure);
            throw failure;
        }
        String placed = placementFacts(x, expected);
        TileEntity tile = oldWorld.getTileEntity(x, Y, AUX_Z);
        ItemStack identity = QuantumNodePart.identityStack();
        TileCableBus bus = tile instanceof TileCableBus && tile.getWorldObj() == oldWorld ? (TileCableBus) tile : null;
        ctx.event("native_dimension_center_host", placed);
        boolean empty = bus != null && bus.getPart(ForgeDirection.UNKNOWN) == null;
        boolean accepts = empty && bus.canAddPart(identity, ForgeDirection.UNKNOWN);
        ForgeDirection side = accepts ? bus.addPart(identity, ForgeDirection.UNKNOWN, placer) : null;
        TileEntity observed = oldWorld.getTileEntity(x, Y, AUX_Z);
        TileEntityNetworkQuantumNode center = QuantumNodePart.find(observed);
        ctx.event(
            "native_dimension_center_placement",
            placed + " empty="
                + empty
                + " canAddPart="
                + accepts
                + " addPart="
                + (accepts ? String.valueOf(side) : "NOT_ATTEMPTED")
                + " installed="
                + (center != null)
                + " sameHost="
                + (observed == tile));
        require(
            ctx,
            oldWorld.getBlock(x, Y, AUX_Z) == expected && side == ForgeDirection.UNKNOWN
                && observed == bus
                && center != null
                && !center.hasAnchor(),
            "A fresh actual AE cable host accepts the unbound native quantum center in the auxiliary World");
        return center;
    }

    private String placementFacts(int x, Block expected) {
        Block actual = oldWorld.getBlock(x, Y, AUX_Z);
        TileEntity tile = oldWorld.getTileEntity(x, Y, AUX_Z);
        return "dimension=" + dimension
            + " world="
            + identity(oldWorld)
            + " registered="
            + (DimensionManager.getWorld(dimension) == oldWorld)
            + " provider="
            + oldWorld.provider.getClass()
                .getName()
            + " x="
            + x
            + " y="
            + Y
            + " z="
            + AUX_Z
            + " block="
            + Block.blockRegistry.getNameForObject(actual)
            + " expectedBlock="
            + (actual == expected)
            + " meta="
            + oldWorld.getBlockMetadata(x, Y, AUX_Z)
            + " tile="
            + (tile == null ? "null"
                : tile.getClass()
                    .getName())
            + " tileWorld="
            + (tile != null && tile.getWorldObj() == oldWorld);
    }

    private void watchFml() {
        if (listeningFml) return;
        FMLCommonHandler.instance()
            .bus()
            .register(this);
        listeningFml = true;
    }

    private void stopWatchingFml() {
        if (!listeningFml) return;
        FMLCommonHandler.instance()
            .bus()
            .unregister(this);
        listeningFml = false;
    }

    private void releaseTicket() {
        if (ticket == null) return;
        ForgeChunkManager.releaseTicket(ticket);
        ticket = null;
    }

    private void unregisterAuxiliary() {
        stopWatchingFml();
        if (listeningForge) MinecraftForge.EVENT_BUS.unregister(this);
        listeningForge = false;
        if (!ownedRegistration || DimensionManager.getWorld(dimension) != null
            || !DimensionManager.isDimensionRegistered(dimension)
            || DimensionManager.getProviderType(dimension) != providerType)
            throw new IllegalStateException(
                "The unloaded auxiliary dimension no longer has the original owned registration");
        DimensionManager.unregisterDimension(dimension);
        // Forge 1.7.10 retains the positive ID's bit after unregistering. Return only the one we leased.
        allocatedDimensions.clear(dimension);
        ownedRegistration = false;
    }

    private void forgetWorlds() {
        Arrays.fill(oldCenters, null);
        runner = oldWorld = replacement = null;
        server = null;
        owner = null;
        controller = creative = survivorHost = null;
        survivor = null;
        terminal = null;
        originalWiredGrid = null;
        allocatedDimensions = null;
        lastPlacedInterface = null;
    }

    private void removeOwned(int x, TileEntity tile) {
        if (tile == null || runner.getTileEntity(x, Y, ANCHOR_Z) != tile) return;
        if (tile instanceof AEBaseTile) ((AEBaseTile) tile).disableDrops();
        runner.setBlockToAir(x, Y, ANCHOR_Z);
    }

    private void bind(TestContext ctx, TileEntityNetworkQuantumNode center) {
        ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, center, owner);
        require(ctx, center.hasAnchor(), "The production terminal binds each actual AE center");
    }

    private TileEntity place(WorldServer world, int x, int z, IItemDefinition item) {
        return place(world, x, z, item, owner);
    }

    private FakePlayer auxiliaryPlacer() {
        FakePlayer placer = new FakePlayer(oldWorld, owner.getGameProfile());
        TestWorldFixtures.ensureActorConnection(placer);
        return placer;
    }

    private TileEntity place(WorldServer world, int x, int z, IItemDefinition item, FakePlayer placer) {
        if (!world.isAirBlock(x, Y, z))
            throw new IllegalStateException("Occupied owned fixture coordinate " + x + ":" + z);
        return TestWorldFixtures.aeOwnedBlock(
            world,
            x,
            Y,
            z,
            item.maybeStack(1)
                .get(),
            placer);
    }

    private boolean noRealPlayers() {
        return server.getConfigurationManager().playerEntityList.isEmpty();
    }

    private int pending(WorldServer world) throws ReflectiveOperationException {
        int count = 0;
        for (Object entry : (Set<?>) pendingBridges.get(null)) {
            if (((TileEntityNetworkQuantumNode) entry).getWorldObj() == world) count++;
        }
        return count;
    }

    private int votes() throws ReflectiveOperationException {
        long anchor = QuantumControllerRegistry.pack(ANCHOR_X, Y, ANCHOR_Z);
        Map<?, ?> result = (Map<?, ?>) bindingVotes
            .invoke(null, runner.provider.dimensionId, Collections.singleton(anchor));
        return result.containsKey(anchor) ? (Integer) result.get(anchor) : 0;
    }

    private static IGrid wiredGrid(WorldServer world) {
        IGridNode energy = node(world.getTileEntity(WIRED_X, Y, WIRED_Z));
        IGridNode chest = node(world.getTileEntity(WIRED_X + 1, Y, WIRED_Z));
        IGridNode iface = node(world.getTileEntity(WIRED_X + 2, Y, WIRED_Z));
        if (energy == null || chest == null || iface == null || !chest.isActive() || !iface.isActive()) return null;
        IGrid grid = chest.getGrid();
        return grid != null && energy.getGrid() == grid
            && iface.getGrid() == grid
            && ((IEnergyGrid) grid.getCache(IEnergyGrid.class)).isNetworkPowered() ? grid : null;
    }

    private static IGridNode node(TileEntity tile) {
        return tile instanceof IGridHost ? ((IGridHost) tile).getGridNode(ForgeDirection.UNKNOWN) : null;
    }

    private static IMEMonitor<IAEItemStack> storage(IGrid grid) {
        return ((IStorageGrid) grid.getCache(IStorageGrid.class)).getItemInventory();
    }

    private static IAEItemStack stone(int amount) {
        return AEItemStack.create(new ItemStack(Blocks.stone, amount));
    }

    private static long stones(IMEMonitor<IAEItemStack> storage) {
        IAEItemStack found = storage.getStorageList()
            .findPrecise(stone(1));
        return found == null ? 0 : found.getStackSize();
    }

    private static int identity(WorldServer world) {
        return System.identityHashCode(world);
    }

    private static void require(TestContext ctx, boolean condition, String detail) {
        TestWorldFixtures.require(ctx, condition, detail);
    }
}
