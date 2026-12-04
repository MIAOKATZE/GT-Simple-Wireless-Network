// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.UUID;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.mojang.authlib.GameProfile;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.ExtractionMode;
import appeng.api.config.Settings;
import appeng.api.definitions.IItemDefinition;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.StorageName;
import appeng.api.storage.data.IAEItemStack;
import appeng.parts.AEBasePart;
import appeng.parts.misc.PartStorageBus;
import appeng.tile.inventory.IIAEStackInventory;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.util.item.AEItemStack;

/** Loads one saved native storage bus in both orders relative to its controller's Forge dimension. */
final class NativeCrossDimensionSidesScenario implements TestScenario {

    static final String ID = "quantum.native_cross_dimension_sides";
    private static final int X = -10, Z = -8, Y = TestWorldFixtures.Y, STOCK = 11, SETTLE_TICKS = 160;
    private static final ForgeDirection FACE = ForgeDirection.EAST;

    private NativeAuxiliaryDimension anchorDimension, remoteDimension;
    private WorldServer anchorWorld, remoteWorld;
    private TileEntity controller;
    private Endpoint endpoint;
    private GameProfile owner;
    private String generation, lateFailure;
    private NativeJoinTiming timing;
    private Phase phase;
    private long phaseTick, bridgeTick, edgeTick;
    private int coldGateAttempts;

    private enum Phase {
        PLACE,
        BIND,
        SAVE_REMOTE,
        SAVE_ANCHOR,
        LOAD_REMOTE_FIRST,
        INITIAL_REJECTION,
        OBSERVE_LATE,
        LOAD_ANCHOR_FIRST_REMOTE,
        OBSERVE_WARM,
        RELEASE
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Two native Forge dimension load orders preserve the saved quantum attachment and its chest stock";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public boolean preserveFixturesBeforeRun() {
        return true;
    }

    @Override
    public int timeoutTicks() {
        return 720;
    }

    @Override
    public void start(TestContext ctx) throws Exception {
        require(
            ctx,
            (anchorDimension == null || !anchorDimension.isRegistered())
                && (remoteDimension == null || !remoteDimension.isRegistered()),
            "No previous cross-dimension fixture lease is present");
        anchorDimension = NativeAuxiliaryDimension.reserve(ctx);
        remoteDimension = NativeAuxiliaryDimension.reserve(ctx);
        require(
            ctx,
            anchorDimension.id != remoteDimension.id && anchorDimension.isAllocated() && remoteDimension.isAllocated(),
            "Forge allocated two distinct private dimensions for the test");
        anchorWorld = load(ctx, anchorDimension);
        remoteWorld = load(ctx, remoteDimension);
        UUID uuid = TestWorldFixtures.owner(ID);
        owner = new GameProfile(uuid, TestWorldFixtures.actorName(uuid));
        generation = lateFailure = null;
        coldGateAttempts = 0;
        advance(ctx, Phase.PLACE);
    }

    @Override
    public void tick(TestContext ctx) {
        MinecraftServer server = MinecraftServer.getServer();
        requireUnoccupied(server, ctx);
        switch (phase) {
            case PLACE -> {
                if (ctx.tick() - phaseTick < 2) return;
                placeFixtures(ctx);
                advance(ctx, Phase.BIND);
            }
            case BIND -> {
                TileCableBus host = (TileCableBus) remoteWorld.getTileEntity(X, Y, Z);
                if (activeAnchor() == null || !host.getCableBus()
                    .isInWorld()) return;
                bind(ctx, host);
                advance(ctx, Phase.SAVE_REMOTE);
            }
            case SAVE_REMOTE -> {
                IGridNode anchor = activeAnchor();
                if (!online(anchor) || !attachmentReady(anchor) || listed(anchor) != STOCK) return;
                require(
                    ctx,
                    stock() == STOCK && filterIntact(),
                    "The initial native grid has the filtered chest stock");
                ctx.event(
                    "cross_dimension_fixture_saved",
                    "anchorDimension=" + anchorDimension.id
                        + " remoteDimension="
                        + remoteDimension.id
                        + " generation="
                        + generation
                        + " initialStock="
                        + STOCK);
                remoteDimension.unload();
                advance(ctx, Phase.SAVE_ANCHOR);
            }
            case SAVE_ANCHOR -> {
                if (!remoteDimension.isUnloaded()) return;
                requireSaved(ctx, remoteDimension);
                anchorDimension.unload();
                advance(ctx, Phase.LOAD_REMOTE_FIRST);
            }
            case LOAD_REMOTE_FIRST -> {
                if (!anchorDimension.isUnloaded()) return;
                requireSaved(ctx, anchorDimension);
                TestWorldProbes.watchNativeConnections(this::witnessColdGate);
                reloadRemote(ctx, "remote_first", Phase.INITIAL_REJECTION);
                timing.note("anchor_dimension_absent", "Forge has no loaded World for the saved anchor dimension");
            }
            case INITIAL_REJECTION -> {
                IGridNode core = endpoint.center.getCoreGridNode();
                IGridNode side = endpoint.side.getGridNode();
                if (!endpoint.host.getCableBus()
                    .isInWorld() || core == null || side == null) return;
                require(
                    ctx,
                    anchorDimension.isUnloaded() && coldGateAttempts > 0
                        && !endpoint.center.isLinked()
                        && endpoint.side == endpoint.host.getPart(FACE)
                        && edgeCount(core, side) == 0
                        && edgeCount(side, core) == 0,
                    "AE created both native endpoints and attempted their edge while the actual anchor dimension was absent");
                timing.note(
                    "native_side_rejected",
                    "matchingNativeGateAttempts=" + coldGateAttempts
                        + " centerLinked=false forwardEdges=0 reverseEdges=0");
                TestWorldProbes.watchNativeConnections(null);
                WorldServer oldWorld = anchorWorld;
                TileEntity oldController = controller;
                anchorWorld = load(ctx, anchorDimension);
                TileEntity restored = anchorWorld.getTileEntity(X, Y, Z);
                require(
                    ctx,
                    anchorWorld != oldWorld && restored instanceof TileController && restored != oldController,
                    "The actual saved anchor controller came from a different loaded Forge World");
                controller = restored;
                advance(ctx, Phase.OBSERVE_LATE);
            }
            case OBSERVE_LATE -> {
                String result = observe(ctx);
                if (result == null) return;
                lateFailure = result.isEmpty() ? null : result;
                remoteDimension.unload();
                advance(ctx, Phase.LOAD_ANCHOR_FIRST_REMOTE);
            }
            case LOAD_ANCHOR_FIRST_REMOTE -> {
                if (!remoteDimension.isUnloaded() || activeAnchor() == null) return;
                requireSaved(ctx, remoteDimension);
                reloadRemote(ctx, "anchor_first", Phase.OBSERVE_WARM);
                timing.note("anchor_preloaded", "the original controller and its native power are already online");
            }
            case OBSERVE_WARM -> {
                String result = observe(ctx);
                if (result == null) return;
                if (!result.isEmpty()) lateFailure = lateFailure == null ? result : lateFailure + ". " + result;
                remoteDimension.unload();
                anchorDimension.unload();
                advance(ctx, Phase.RELEASE);
            }
            case RELEASE -> {
                if (!remoteDimension.isUnloaded() || !anchorDimension.isUnloaded()) return;
                remoteDimension.close();
                anchorDimension.close();
                require(
                    ctx,
                    !DimensionManager.isDimensionRegistered(remoteDimension.id)
                        && !DimensionManager.isDimensionRegistered(anchorDimension.id)
                        && !remoteDimension.isAllocated()
                        && !anchorDimension.isAllocated()
                        && remoteDimension.heldChunks() == 0
                        && anchorDimension.heldChunks() == 0,
                    "Both Forge worlds, their registrations, allocation bits and tickets were released");
                if (lateFailure == null)
                    ctx.pass("Both actual Forge load orders preserve one active UNKNOWN edge and item stock");
                else ctx.fail(lateFailure);
            }
        }
    }

    private void placeFixtures(TestContext ctx) {
        var blocks = AEApi.instance()
            .definitions()
            .blocks();
        FakePlayer anchorOwner = actor(anchorWorld);
        controller = placeAe(ctx, anchorWorld, X, blocks.controller(), anchorOwner);
        placeAe(ctx, anchorWorld, X - 1, blocks.energyCellCreative(), anchorOwner);

        FakePlayer remoteOwner = actor(remoteWorld);
        TileEntityNetworkQuantumNode center = TestWorldFixtures.placeQuantumNode(remoteWorld, X, Y, Z);
        TileCableBus host = (TileCableBus) remoteWorld.getTileEntity(X, Y, Z);
        require(
            ctx,
            center != null && host != null && center.getWorldObj() == remoteWorld,
            "The private remote world holds an actual AE multipart quantum center");
        TestWorldFixtures.place(remoteWorld, X + 1, Y, Z, Blocks.chest, 2);
        TileEntityChest chest = (TileEntityChest) remoteWorld.getTileEntity(X + 1, Y, Z);
        chest.setInventorySlotContents(0, new ItemStack(Items.iron_ingot, STOCK));
        chest.setInventorySlotContents(1, new ItemStack(Items.gold_ingot, 1));
    }

    private void bind(TestContext ctx, TileCableBus host) {
        FakePlayer anchorOwner = actor(anchorWorld);
        anchorOwner.setPosition(X + .5, Y, Z + 2.5);
        ItemStack terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        anchorOwner.inventory.setInventorySlotContents(0, terminal);
        ((ItemNetworkQuantumTerminal) terminal.getItem())
            .onItemUseFirst(terminal, anchorOwner, anchorWorld, X, Y, Z, ForgeDirection.SOUTH.ordinal(), .5F, .5F, .5F);
        require(
            ctx,
            ItemNetworkQuantumTerminal.isBound(terminal),
            "The normal terminal callback binds the active controller in its real dimension");
        TileEntityNetworkQuantumNode center = QuantumNodePart.find(host);
        FakePlayer remoteOwner = actor(remoteWorld);
        remoteOwner.inventory.setInventorySlotContents(0, terminal);
        ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, center, remoteOwner);
        generation = center.getAnchorGeneration();
        require(
            ctx,
            center.hasAnchor() && center.getAnchorDim() == anchorDimension.id && !generation.isEmpty(),
            "The saved center has the original controller dimension and binding generation");
        ItemStack bus = AEApi.instance()
            .definitions()
            .parts()
            .storageBus()
            .maybeStack(1)
            .get();
        require(
            ctx,
            host.addPart(bus, FACE, remoteOwner) == FACE && host.getPart(FACE) instanceof PartStorageBus,
            "The actual native storage bus mounted toward the remote chest");
        endpoint = readEndpoint(ctx);
        endpoint.side.getConfigManager()
            .putSetting(Settings.EXTRACTION_MODE, ExtractionMode.STRICT);
        ((IIAEStackInventory) endpoint.side).getAEInventoryByName(StorageName.CONFIG)
            .putAEStackInSlot(0, marker());
    }

    private void reloadRemote(TestContext ctx, String order, Phase next) {
        Endpoint previous = endpoint;
        WorldServer previousWorld = remoteWorld;
        remoteWorld = load(ctx, remoteDimension);
        endpoint = readEndpoint(ctx);
        require(
            ctx,
            remoteWorld != previousWorld && endpoint.host != previous.host
                && endpoint.center != previous.center
                && endpoint.side != previous.side
                && endpoint.chest != previous.chest,
            "Native disk loading created replacement host, center, side and chest objects");
        require(
            ctx,
            filterIntact() && stock() == STOCK && foreignStock() == 1,
            "The saved real storage bus filter and both physical chest stacks were restored");
        timing = new NativeJoinTiming(remoteWorld, order, ctx::event);
        timing.note(
            "disk_host_loaded",
            "anchorDimension=" + anchorDimension.id + " remoteDimension=" + remoteDimension.id);
        bridgeTick = edgeTick = -1;
        advance(ctx, next);
    }

    private Endpoint readEndpoint(TestContext ctx) {
        TileEntity tile = remoteWorld.getTileEntity(X, Y, Z);
        TileEntity chest = remoteWorld.getTileEntity(X + 1, Y, Z);
        require(
            ctx,
            tile instanceof TileCableBus && chest instanceof TileEntityChest,
            "The native host and physical chest are present in the remote fixture");
        TileCableBus host = (TileCableBus) tile;
        TileEntityNetworkQuantumNode center = QuantumNodePart.find(host);
        require(
            ctx,
            center != null && center.getAnchorDim() == anchorDimension.id
                && generation.equals(center.getAnchorGeneration())
                && owner.getId()
                    .toString()
                    .equals(center.getPlacerUUID())
                && host.getPart(FACE) instanceof PartStorageBus,
            "The saved center and side retain their binding, owner and part type");
        return new Endpoint(host, center, (AEBasePart) host.getPart(FACE), (TileEntityChest) chest);
    }

    /** Returns null while settling, an empty string on success, or the observed failure. */
    private String observe(TestContext ctx) {
        IGridNode anchor = activeAnchor();
        IGridNode middle = endpoint.center.getCoreGridNode();
        IGridNode side = endpoint.side.getGridNode();
        if (remoteWorld.getTileEntity(X, Y, Z) != endpoint.host
            || QuantumNodePart.find(endpoint.host) != endpoint.center
            || endpoint.host.getPart(FACE) != endpoint.side
            || !filterIntact())
            throw new IllegalStateException(
                "The reloaded host, center, side instance or filter changed while AE settled");
        if (anchor != null)
            timing.note("anchor_ready", "the original generation is present on the powered native controller");
        timing.observeGrid(endpoint.center, anchor, side);
        if (online(anchor) && bridgeTick < 0) bridgeTick = ctx.tick();
        boolean edge = hasUnknownEdge(middle, side);
        if (edge && edgeTick < 0) {
            edgeTick = ctx.tick();
            timing
                .note("reciprocal_unknown_edge", "one shared native GridConnection is present in both endpoint lists");
        }
        if (online(anchor) && attachmentReady(anchor) && listed(anchor) == STOCK) {
            String label = phase == Phase.OBSERVE_LATE ? "remote_first" : "anchor_first";
            require(
                ctx,
                endpoint.host.getPart(FACE) == endpoint.side && filterIntact(),
                label + " retained the same reloaded side and its original filter after the bridge became live");
            transfer(ctx, anchor, label);
            timing.note("physical_round_trip", "one marker extracted from and returned to the actual remote chest");
            if (edgeTick > bridgeTick + 2)
                return label + " side edge appeared more than two observations after its bridge";
            return "";
        }
        if (ctx.tick() - phaseTick < SETTLE_TICKS) return null;
        String label = phase == Phase.OBSERVE_LATE ? "remote_first" : "anchor_first";
        String observed = label + " bridgeLive="
            + online(anchor)
            + " reciprocalUnknownEdge="
            + edge
            + " sideActive="
            + (side != null && side.isActive())
            + " chestStock="
            + stock()
            + " gridStock="
            + (anchor == null ? -1 : listed(anchor));
        ctx.event("cross_dimension_attachment_stalled", observed);
        return observed;
    }

    private void witnessColdGate(IGridNode first, IGridNode second) {
        if (!anchorDimension.isUnloaded()) return;
        if (first.getMachine() instanceof QuantumNodePart center && second.getMachine() instanceof PartStorageBus)
            witnessColdGate(center, (AEBasePart) second.getMachine());
        else if (second.getMachine() instanceof QuantumNodePart center && first.getMachine() instanceof PartStorageBus)
            witnessColdGate(center, (AEBasePart) first.getMachine());
    }

    private void witnessColdGate(QuantumNodePart center, AEBasePart bus) {
        if (center.getHost() == null || center.getHost() != bus.getHost() || bus.getSide() != FACE) return;
        TileEntity host = center.getHost()
            .getTile();
        if (host != null && host.getWorldObj() != null
            && host.getWorldObj().provider.dimensionId == remoteDimension.id
            && host.xCoord == X
            && host.yCoord == Y
            && host.zCoord == Z) coldGateAttempts++;
    }

    private void transfer(TestContext ctx, IGridNode anchor, String label) {
        IMEMonitor<IAEItemStack> items = items(anchor);
        PlayerSource source = new PlayerSource(actor(anchorWorld), null);
        IAEItemStack foreign = AEItemStack.create(new ItemStack(Items.gold_ingot));
        require(
            ctx,
            stock() == STOCK && foreignStock() == 1 && items.extractItems(foreign, Actionable.SIMULATE, source) == null,
            label + " filtered storage denies extraction of the other physical chest item");
        IAEItemStack extracted = items.extractItems(marker(), Actionable.MODULATE, source);
        require(
            ctx,
            extracted != null && extracted.isSameType(marker())
                && extracted.getStackSize() == 1
                && stock() == STOCK - 1
                && foreignStock() == 1,
            label + " AE extraction physically removes exactly one matching item from the original chest");
        require(
            ctx,
            items.injectItems(extracted, Actionable.MODULATE, source) == null && stock() == STOCK
                && foreignStock() == 1,
            label + " AE insertion physically returns the exact item and restores the chest stock");
    }

    private boolean online(IGridNode anchor) {
        IGridNode core = endpoint.center.getCoreGridNode();
        return anchor != null && endpoint.center.isLinked()
            && endpoint.center.sharedBridgeBranch() != null
            && endpoint.center.sharedBridgeBranch()
                .target() == anchor
            && core != null
            && core.getGrid() == anchor.getGrid();
    }

    private boolean attachmentReady(IGridNode anchor) {
        IGridNode side = endpoint.side.getGridNode();
        return anchor != null && hasUnknownEdge(endpoint.center.getCoreGridNode(), side)
            && side.getGrid() == anchor.getGrid()
            && side.meetsChannelRequirements()
            && side.isActive();
    }

    private static boolean hasUnknownEdge(IGridNode center, IGridNode side) {
        if (edgeCount(center, side) != 1 || edgeCount(side, center) != 1) return false;
        for (IGridConnection edge : center.getConnections()) {
            if (edge.getOtherSide(center) != side) continue;
            for (IGridConnection reverse : side.getConnections()) {
                if (edge == reverse) return !edge.hasDirection() && edge.getDirection(center) == ForgeDirection.UNKNOWN
                    && edge.getDirection(side) == ForgeDirection.UNKNOWN;
            }
        }
        return false;
    }

    private static int edgeCount(IGridNode first, IGridNode second) {
        if (first == null || second == null) return 0;
        int count = 0;
        for (IGridConnection edge : first.getConnections()) if (edge.getOtherSide(first) == second) count++;
        return count;
    }

    private IGridNode activeAnchor() {
        IGridNode anchor = NativeJoinTiming.readyNode(controller);
        return anchor != null && anchor.isActive()
            && !controller.isInvalid()
            && anchorWorld.getTileEntity(X, Y, Z) == controller
            && ItemNetworkQuantumTerminal.isControllerActive((TileController) controller)
            && (generation == null || QuantumControllerRegistry.get(anchorWorld)
                .isStoredCanonical(QuantumControllerRegistry.pack(X, Y, Z), generation)) ? anchor : null;
    }

    private boolean filterIntact() {
        return ((IIAEStackInventory) endpoint.side).getAEInventoryByName(StorageName.CONFIG)
            .getAEStackInSlot(0) instanceof IAEItemStack filter && filter.isSameType(marker())
            && endpoint.side.getConfigManager()
                .getSetting(Settings.EXTRACTION_MODE) == ExtractionMode.STRICT;
    }

    private int stock() {
        int count = 0;
        for (int i = 0; i < endpoint.chest.getSizeInventory(); i++) {
            ItemStack stack = endpoint.chest.getStackInSlot(i);
            if (stack != null && stack.getItem() == Items.iron_ingot) count += stack.stackSize;
        }
        return count;
    }

    private int foreignStock() {
        ItemStack stack = endpoint.chest.getStackInSlot(1);
        return stack != null && stack.getItem() == Items.gold_ingot ? stack.stackSize : 0;
    }

    private static IMEMonitor<IAEItemStack> items(IGridNode anchor) {
        return ((IStorageGrid) anchor.getGrid()
            .getCache(IStorageGrid.class)).getItemInventory();
    }

    private static long listed(IGridNode anchor) {
        IAEItemStack found = items(anchor).getStorageList()
            .findPrecise(marker());
        return found == null ? 0 : found.getStackSize();
    }

    private static IAEItemStack marker() {
        return AEItemStack.create(new ItemStack(Items.iron_ingot));
    }

    private void advance(TestContext ctx, Phase next) {
        phase = next;
        phaseTick = ctx.tick();
    }

    private FakePlayer actor(WorldServer world) {
        FakePlayer player = new FakePlayer(world, owner);
        TestWorldFixtures.ensureActorConnection(player);
        return player;
    }

    private static TileEntity placeAe(TestContext ctx, WorldServer world, int x, IItemDefinition item,
        FakePlayer owner) {
        require(ctx, world.isAirBlock(x, Y, Z), "The owned auxiliary fixture coordinate is vacant");
        return TestWorldFixtures.aeOwnedBlock(
            world,
            x,
            Y,
            Z,
            item.maybeStack(1)
                .get(),
            owner);
    }

    private static WorldServer load(TestContext ctx, NativeAuxiliaryDimension dimension) {
        WorldServer loaded = dimension.load(ctx);
        dimension.holdChunk(ctx, X, Z);
        require(ctx, dimension.heldChunks() == 1, "The private dimension holds only its actual fixture chunk");
        return loaded;
    }

    private static void requireSaved(TestContext ctx, NativeAuxiliaryDimension dimension) {
        require(
            ctx,
            Files.isRegularFile(dimension.directory.resolve("region/r.-1.-1.mca"), LinkOption.NOFOLLOW_LINKS),
            "Forge wrote the owned fixture Anvil region before reloading dimension " + dimension.id);
    }

    private static void requireUnoccupied(MinecraftServer server, TestContext ctx) {
        if (!server.getConfigurationManager().playerEntityList.isEmpty()
            || DimensionManager.getWorld(ctx.world().provider.dimensionId) != ctx.world())
            throw new IllegalStateException("The private Testlab runner changed or has a connected player");
    }

    private static void require(TestContext ctx, boolean condition, String detail) {
        TestWorldFixtures.require(ctx, condition, detail);
    }

    @Override
    public void cleanup(TestContext ctx) {
        TestWorldProbes.watchNativeConnections(null);
        try {
            if (remoteDimension != null) remoteDimension.close();
        } finally {
            if (anchorDimension != null) anchorDimension.close();
        }
        anchorWorld = remoteWorld = null;
        controller = null;
        endpoint = null;
        owner = null;
        timing = null;
    }

    private static final class Endpoint {

        final TileCableBus host;
        final TileEntityNetworkQuantumNode center;
        final AEBasePart side;
        final TileEntityChest chest;

        Endpoint(TileCableBus host, TileEntityNetworkQuantumNode center, AEBasePart side, TileEntityChest chest) {
            this.host = host;
            this.center = center;
            this.side = side;
            this.chest = chest;
        }
    }
}
