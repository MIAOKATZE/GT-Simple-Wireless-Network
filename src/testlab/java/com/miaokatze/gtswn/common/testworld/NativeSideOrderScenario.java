// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.lang.reflect.Proxy;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.testworld.NativeSecurityStationSupport.RecordingActor;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.crossmod.mm.MatterManipulatorCopyData;
import com.recursive_pineapple.matter_manipulator.common.building.AEAnalysisResult;
import com.recursive_pineapple.matter_manipulator.common.building.BlockAnalyzer.IBlockApplyContext;
import com.recursive_pineapple.matter_manipulator.common.building.PendingBlock;
import com.recursive_pineapple.matter_manipulator.common.items.manipulator.MMConfig;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.parts.IPart;
import appeng.api.storage.StorageName;
import appeng.api.storage.data.IAEItemStack;
import appeng.me.GridAccessException;
import appeng.me.helpers.IGridProxyable;
import appeng.parts.automation.PartSharedItemBus;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.tile.storage.TileDrive;
import appeng.util.item.AEItemStack;
import cpw.mods.fml.common.Loader;

/** Real channel and I/O witness for adding an AE side part before a blank center's delayed activation. */
final class NativeSideOrderScenario implements TestScenario {

    static final String ID = "quantum.native_side_order";
    private static final int Y = TestWorldFixtures.Y, Z = 24, CONTROLLER_X = -24, SOURCE_X = -26, DRIVE_X = -27;
    private static final int FIRST_X = -17, LATE_X = -11, WARM_X = -7, MARKERS = 4, OBSERVE_TICKS = 160;
    private static final ForgeDirection FACE = ForgeDirection.EAST;

    private TileEntity controller;
    private TileDrive drive;
    private TileCableBus sourceHost;
    private TileEntityNetworkQuantumNode source;
    private RecordingActor owner;
    private ItemStack terminal;
    private Arm first, late, warm;
    private NativeJoinTiming lateTiming, warmTiming;
    private int stage, lateChestBeforeReload;
    private long phaseTick;
    private boolean ownsCoordinates, ownsWarmSupport;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Live quantum centers: bind-before-side, native MM binding with an existing side, and real host NBT reload";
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
        return 800;
    }

    @Override
    public void start(TestContext ctx) {
        if (!Loader.isModLoaded("matter-manipulator")) {
            ctx.skip("The native copy path requires Matter Manipulator");
            return;
        }
        WorldServer world = ctx.world();
        TestWorldFixtures.requireTestWorld(world);
        for (int x : coordinates()) {
            TestWorldFixtures.require(ctx, world.isAirBlock(x, Y, Z), "Probe coordinate is vacant at x=" + x);
        }
        ownsCoordinates = true;
        stage = 0;
        owner = NativeSecurityStationSupport.actor(ctx, "owner");
        NativeSecurityMatrix.assertOrdinaryActors(ctx, ID, owner);
        owner.setPosition(CONTROLLER_X + .5, Y, Z + 2.5);
        terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        owner.inventory.setInventorySlotContents(0, terminal);
        controller = TestWorldFixtures.aeOwnedBlock(
            world,
            CONTROLLER_X,
            Y,
            Z,
            AEApi.instance()
                .definitions()
                .blocks()
                .controller()
                .maybeStack(1)
                .get(),
            owner);
        drive = (TileDrive) TestWorldFixtures.aeOwnedBlock(
            world,
            DRIVE_X,
            Y,
            Z,
            AEApi.instance()
                .definitions()
                .blocks()
                .drive()
                .maybeStack(1)
                .get(),
            owner);
        drive.setInventorySlotContents(
            0,
            AEApi.instance()
                .definitions()
                .items()
                .cell1k()
                .maybeStack(1)
                .get());
        source = TestWorldFixtures.placeQuantumNode(world, SOURCE_X, Y, Z);
        sourceHost = (TileCableBus) world.getTileEntity(SOURCE_X, Y, Z);
        first = new Arm(world, FIRST_X, Items.iron_ingot);
        late = new Arm(world, LATE_X, Items.gold_ingot);
    }

    @Override
    public void tick(TestContext ctx) throws GridAccessException {
        NativeSecurityStationSupport.power(controller);
        if (stage == 0) {
            if (!ItemNetworkQuantumTerminal.isControllerActive((TileController) controller) || !sourceHost.getCableBus()
                .isInWorld()
                || !first.host.getCableBus()
                    .isInWorld()
                || !late.host.getCableBus()
                    .isInWorld())
                return;
            ((ItemNetworkQuantumTerminal) terminal.getItem()).onItemUseFirst(
                terminal,
                owner,
                ctx.world(),
                CONTROLLER_X,
                Y,
                Z,
                ForgeDirection.SOUTH.ordinal(),
                .5F,
                .5F,
                .5F);
            TestWorldFixtures
                .require(ctx, ItemNetworkQuantumTerminal.isBound(terminal), "Native terminal bound the anchor");
            TestWorldFixtures.require(
                ctx,
                first.node.getCoreGridNode() == null && late.node.getCoreGridNode() == null,
                "Both actual hosts are in-world with inactive blank quantum centers");
            bind(ctx, source);
            bind(ctx, first.node);
            installExport(ctx, first);
            installExport(ctx, late);
            TestWorldFixtures.require(
                ctx,
                late.node.getCoreGridNode() == null && late.side.getGridNode() != null,
                "Late arm added its live side part before its center had a grid node");
            stage = 1;
            return;
        }
        IGridNode anchor = NativeJoinTiming.readyNode(controller);
        if (stage == 1) {
            if (anchor == null || !anchor.isActive() || !driveOnGrid(anchor.getGrid())) return;
            supply(ctx, late);
            lateTiming = new NativeJoinTiming(ctx.world(), "loaded_late_bind", ctx::event);
            lateTiming.note("blank_host_ready", "sample=in-world native bus with live side and inactive blank center");
            lateTiming.note("anchor_ready", "sample=active controller and pre-seeded native drive");
            IPart oldSide = late.host.getPart(FACE);
            owner.setPosition(LATE_X + .5, Y, Z + 2.5);
            ((ItemNetworkQuantumTerminal) terminal.getItem()).onItemUseFirst(
                terminal,
                owner,
                ctx.world(),
                LATE_X,
                Y,
                Z,
                ForgeDirection.SOUTH.ordinal(),
                .5F,
                .5F,
                .5F);
            TestWorldFixtures.require(
                ctx,
                QuantumNodePart.find(late.host) == late.node && !late.node.hasAnchor()
                    && late.host.getPart(FACE) == oldSide,
                "A normal terminal click left the already installed blank center and its side intact");
            lateTiming.note("binding_call", "actual native MM apply begins");
            NativeCopy.bind(ctx, first, late, owner);
            TestWorldFixtures.require(
                ctx,
                QuantumNodePart.find(late.host) == late.node && late.node.hasAnchor()
                    && late.node.getAnchorX() == CONTROLLER_X
                    && late.host.getPart(FACE) == oldSide,
                "Native MM apply bound the already installed blank center and kept the original side part");
            lateTiming.note("binding_accepted", "actual native MM apply installed the expected anchor");
            observeArm(lateTiming, late, anchor);
            stage = 2;
            return;
        }
        if (stage <= 3) observeArm(lateTiming, late, anchor);
        if (stage == 2) {
            if (anchor == null || !anchor.isActive()
                || !driveOnGrid(anchor.getGrid())
                || !joined(first, anchor.getGrid())
                || !joined(late, anchor.getGrid())) return;
            ctx.event(
                "physical_drive_ready",
                "The real 1k drive joined the anchor through its own bound native center");
            supply(ctx, first);
            phaseTick = ctx.tick();
            stage = 3;
            return;
        }
        if (stage == 4) {
            if (anchor == null || !anchor.isActive()
                || !driveOnGrid(anchor.getGrid())
                || !joined(late, anchor.getGrid())) return;
            supply(ctx, late);
            phaseTick = ctx.tick();
            stage = 5;
            return;
        }
        if (stage == 6) {
            observeArm(warmTiming, warm, anchor);
            if (!warmTiming.has("physical_transfer") || !warmTiming.has("attachment_active")
                || ctx.tick() - phaseTick < OBSERVE_TICKS) return;
            Snapshot placed = Snapshot.read(warm, anchor.getGrid());
            TestWorldFixtures.require(
                ctx,
                placed.success(MARKERS, 0) && warmTiming.has("bridge_live"),
                "Pre-bound placement has a live bridge and exact passive marker conservation");
            ctx.pass("Native late binding, pre-bound placement and host NBT reload all preserve real item flow");
            return;
        }
        if (ctx.tick() - phaseTick < OBSERVE_TICKS) return;

        IGrid grid = anchor.getGrid();
        Snapshot early = Snapshot.read(first, grid), delayed = Snapshot.read(late, grid);
        ctx.event(stage == 3 ? "before_host_reload" : "after_host_reload", "normal=" + early + "; delayed=" + delayed);
        TestWorldFixtures.require(
            ctx,
            early.success(MARKERS, 0),
            "Bind-before-side has true bidirectional edge, channels, power and conserved real item transfer");
        if (stage == 3) {
            TestWorldFixtures.require(
                ctx,
                delayed.success(MARKERS, 0),
                "Side-before-bind through MM restores the same native edge, channels, power and exact marker conservation");
            lateChestBeforeReload = delayed.chest;
            TileCableBus old = late.host;
            PartSharedItemBus<?> oldSide = late.side;
            late.host = (TileCableBus) TestWorldFixtures.reload(ctx.world(), old);
            late.node = QuantumNodePart.find(late.host);
            IPart restoredSide = late.host.getPart(FACE);
            TestWorldFixtures.require(
                ctx,
                late.host != old && old.isInvalid()
                    && late.node != null
                    && late.node.hasAnchor()
                    && restoredSide instanceof PartSharedItemBus<?>
                    && restoredSide != oldSide,
                "Real host NBT recreated both its bound center and export bus without a second live host");
            late.side = (PartSharedItemBus<?>) restoredSide;
            stage = 4;
            return;
        }
        TestWorldFixtures.require(
            ctx,
            delayed.success(2 * MARKERS, lateChestBeforeReload),
            "The reloaded center and original filter resume marker transfer with one internal edge");
        TestWorldFixtures.require(
            ctx,
            lateTiming.has("bridge_live") && lateTiming.has("attachment_active") && lateTiming.has("physical_transfer"),
            "Late binding has a complete native timing sample");
        startWarmPlacement(ctx, anchor);
        phaseTick = ctx.tick();
        stage = 6;
    }

    private void startWarmPlacement(TestContext ctx, IGridNode anchor) throws GridAccessException {
        TestWorldFixtures.require(
            ctx,
            anchor != null && anchor.isActive() && driveOnGrid(anchor.getGrid()),
            "Warm placement starts with the actual controller and disk already available");
        warm = new Arm(Items.diamond, placeChest(ctx.world(), WARM_X));
        supply(ctx, warm);
        warmTiming = new NativeJoinTiming(ctx.world(), "warm_prebound_placement", ctx::event);
        warmTiming.note("anchor_ready", "sample=active controller and pre-seeded native drive");
        if (ctx.world()
            .isAirBlock(WARM_X, Y - 1, Z)) {
            TestWorldFixtures.place(ctx.world(), WARM_X, Y - 1, Z, Blocks.stone, 0);
            ownsWarmSupport = true;
        }
        int slot = owner.inventory.currentItem;
        owner.setPosition(WARM_X + .5, Y, Z + 2.5);
        owner.setSneaking(false);
        owner.inventory.setInventorySlotContents(slot, terminal);
        TestWorldProbes.addPosition(WARM_X, Y, Z);
        warmTiming.note("placement_call", "native bound-terminal placement begins");
        TestWorldFixtures.require(
            ctx,
            owner.theItemInWorldManager.activateBlockOrUseItem(
                owner,
                ctx.world(),
                terminal,
                WARM_X,
                Y - 1,
                Z,
                ForgeDirection.UP.ordinal(),
                .5F,
                .5F,
                .5F),
            "A real bound terminal accepts placement at the warm coordinate");
        TileEntity tile = ctx.world()
            .getTileEntity(WARM_X, Y, Z);
        warm.node = QuantumNodePart.find(tile);
        TestWorldFixtures.require(
            ctx,
            tile instanceof TileCableBus && warm.node != null
                && warm.node.hasAnchor()
                && warm.node.getAnchorX() == CONTROLLER_X
                && owner.getUniqueID()
                    .toString()
                    .equals(warm.node.getPlacerUUID()),
            "Native placement installed a pre-bound center for the actual actor");
        warmTiming.note("placement_accepted", "actual native center with the expected anchor and actor");
        warm.host = (TileCableBus) tile;
        installExport(ctx, warm);
        observeArm(warmTiming, warm, anchor);
    }

    private static void observeArm(NativeJoinTiming timing, Arm arm, IGridNode anchor) {
        timing.observeGrid(arm.node, anchor, arm.side.getGridNode());
        if (!timing.has("physical_transfer") && markerCount(arm) > 0)
            timing.note("physical_transfer", "sample=first marker observed in the real export destination chest");
    }

    private static TileEntityChest placeChest(WorldServer world, int x) {
        TestWorldFixtures.place(world, x + 1, Y, Z, Blocks.chest, 2);
        return (TileEntityChest) world.getTileEntity(x + 1, Y, Z);
    }

    private static int markerCount(Arm arm) {
        int count = 0;
        for (int slot = 0; slot < arm.chest.getSizeInventory(); slot++) {
            ItemStack stack = arm.chest.getStackInSlot(slot);
            if (stack != null && stack.getItem() == arm.marker) count += stack.stackSize;
        }
        return count;
    }

    private void bind(TestContext ctx, TileEntityNetworkQuantumNode node) {
        ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, node, owner);
        TestWorldFixtures.require(
            ctx,
            node.hasAnchor() && node.getAnchorX() == CONTROLLER_X,
            "The same bound terminal configured native center at x=" + node.xCoord);
    }

    private boolean driveOnGrid(IGrid anchor) {
        IGridNode node = drive.getProxy()
            .getNode();
        return node != null && node.isActive() && node.getGrid() == anchor;
    }

    private void installExport(TestContext ctx, Arm arm) {
        ItemStack item = AEApi.instance()
            .definitions()
            .parts()
            .exportBus()
            .maybeStack(1)
            .get();
        TestWorldFixtures.require(
            ctx,
            arm.host.addPart(item, FACE, owner) == FACE && arm.host.getPart(FACE) instanceof PartSharedItemBus<?>,
            "Actual AE export bus installed on the live host at x=" + arm.node.xCoord);
        arm.side = (PartSharedItemBus<?>) arm.host.getPart(FACE);
        arm.side.getAEInventoryByName(StorageName.CONFIG)
            .putAEStackInSlot(0, AEItemStack.create(new ItemStack(arm.marker)));
    }

    private void supply(TestContext ctx, Arm arm) throws GridAccessException {
        IAEItemStack excess = ((IGridProxyable) controller).getProxy()
            .getStorage()
            .getItemInventory()
            .injectItems(
                AEItemStack.create(new ItemStack(arm.marker, MARKERS)),
                Actionable.MODULATE,
                new MachineSource((IActionHost) controller));
        TestWorldFixtures
            .require(ctx, excess == null, "Actual physical 1k cell accepted all markers for " + arm.marker);
    }

    private static boolean joined(Arm arm, IGrid anchor) {
        IGridNode center = arm.node.getCoreGridNode();
        return arm.node.isLinked() && center != null && center.isActive() && center.getGrid() == anchor;
    }

    private static int reciprocalEdges(IGridNode first, IGridNode second) {
        if (first == null || second == null) return 0;
        int count = 0;
        for (IGridConnection edge : first.getConnections()) {
            if (edge.getOtherSide(first) != second) continue;
            for (IGridConnection reverse : second.getConnections()) {
                if (reverse == edge) count++;
            }
        }
        return count;
    }

    private static int[] coordinates() {
        return new int[] { CONTROLLER_X, SOURCE_X, DRIVE_X, FIRST_X, FIRST_X + 1, LATE_X, LATE_X + 1, WARM_X,
            WARM_X + 1 };
    }

    @Override
    public void cleanup(TestContext ctx) {
        if (!ownsCoordinates) return;
        clearArm(first);
        clearArm(late);
        clearArm(warm);
        if (ownsWarmSupport) ctx.world()
            .setBlockToAir(WARM_X, Y - 1, Z);
        ownsWarmSupport = false;
        if (drive != null) drive.setInventorySlotContents(0, null);
        for (int x : coordinates()) ctx.world()
            .setBlockToAir(x, Y, Z);
        if (owner != null) owner.inventory.clearInventory(null, -1);
        first = late = warm = null;
        lateTiming = warmTiming = null;
        controller = null;
        drive = null;
        sourceHost = null;
        source = null;
        owner = null;
        terminal = null;
        ownsCoordinates = false;
    }

    private static void clearArm(Arm arm) {
        if (arm == null) return;
        for (int slot = 0; slot < arm.chest.getSizeInventory(); slot++) arm.chest.setInventorySlotContents(slot, null);
        if (arm.host != null && arm.side != null) arm.host.removePart(FACE, true);
    }

    private static final class Arm {

        TileEntityNetworkQuantumNode node;
        TileCableBus host;
        final TileEntityChest chest;
        final Item marker;
        PartSharedItemBus<?> side;

        Arm(WorldServer world, int x, Item marker) {
            this(marker, placeChest(world, x));
            node = TestWorldFixtures.placeQuantumNode(world, x, Y, Z);
            host = (TileCableBus) world.getTileEntity(x, Y, Z);
        }

        Arm(Item marker, TileEntityChest chest) {
            this.marker = marker;
            this.chest = chest;
        }
    }

    private static final class Snapshot {

        boolean centerJoined, sameGrid, powered, channel, active;
        int chest, edges;
        long cell;

        static Snapshot read(Arm arm, IGrid anchor) {
            Snapshot report = new Snapshot();
            IGridNode side = arm.side.getGridNode();
            report.centerJoined = joined(arm, anchor);
            report.edges = reciprocalEdges(arm.node.getCoreGridNode(), side);
            report.sameGrid = side != null && side.getGrid() == anchor;
            report.powered = arm.side.getProxy()
                .isPowered();
            report.channel = side != null && side.meetsChannelRequirements();
            report.active = side != null && side.isActive();
            report.chest = markerCount(arm);
            IAEItemStack inCell = ((IStorageGrid) anchor.getCache(IStorageGrid.class)).getItemInventory()
                .getStorageList()
                .findPrecise(AEItemStack.create(new ItemStack(arm.marker)));
            report.cell = inCell == null ? 0 : inCell.getStackSize();
            return report;
        }

        boolean success(int markers, int initialChest) {
            return centerJoined && edges == 1
                && sameGrid
                && powered
                && channel
                && active
                && chest > initialChest
                && chest + cell == markers;
        }

        @Override
        public String toString() {
            return "centerJoined=" + centerJoined
                + ", edges="
                + edges
                + ", sameGrid="
                + sameGrid
                + ", powered="
                + powered
                + ", channel="
                + channel
                + ", active="
                + active
                + ", chest="
                + chest
                + ", cell="
                + cell;
        }
    }

    /** Loaded only after the optional mod is present. Invoke its transformed capture and apply entry points. */
    private static final class NativeCopy {

        static void bind(TestContext ctx, Arm sourceArm, Arm targetArm, RecordingActor owner) {
            WorldServer world = ctx.world();
            TileCableBus source = sourceArm.host, target = targetArm.host;
            var configuration = sourceArm.side.getAEInventoryByName(StorageName.CONFIG);
            configuration.putAEStackInSlot(0, AEItemStack.create(new ItemStack(targetArm.marker)));
            PendingBlock blueprint;
            try {
                blueprint = PendingBlock.fromBlock(world, source.xCoord, source.yCoord, source.zCoord)
                    .analyze(source, PendingBlock.ANALYZE_ALL)
                    .clone();
            } finally {
                configuration.putAEStackInSlot(0, AEItemStack.create(new ItemStack(sourceArm.marker)));
            }
            NBTTagCompound captured = ((MatterManipulatorCopyData) blueprint).gtswn$getCopyData();
            TestWorldFixtures.require(
                ctx,
                captured != null && captured.getBoolean("node")
                    && captured.getInteger("x") == CONTROLLER_X
                    && captured.getInteger("dim") == world.provider.dimensionId,
                "Actual MM analyze and clone retained the donor center's binding");
            TestWorldFixtures.require(
                ctx,
                blueprint.ae instanceof AEAnalysisResult ae && ae.mAEParts != null
                    && ae.mAEParts[FACE.ordinal()] != null
                    && ae.mAEParts[ForgeDirection.UNKNOWN.ordinal()] == null,
                "Normal MM COPY analyzes the matching export bus and excludes the protected quantum center");
            blueprint.x = target.xCoord;
            blueprint.y = target.yCoord;
            blueprint.z = target.zCoord;
            MMConfig config = new MMConfig();
            IBlockApplyContext apply = (IBlockApplyContext) Proxy.newProxyInstance(
                IBlockApplyContext.class.getClassLoader(),
                new Class<?>[] { IBlockApplyContext.class },
                (proxy, method, args) -> switch (method.getName()) {
                case "getRealPlayer" -> owner;
                case "getWorld" -> world;
                case "getConfig" -> config;
                case "getX" -> target.xCoord;
                case "getY" -> target.yCoord;
                case "getZ" -> target.zCoord;
                case "getTileEntity" -> world.getTileEntity(target.xCoord, target.yCoord, target.zCoord);
                case "givePlayerItems" -> {
                TestWorldFixtures.require(
                    ctx,
                    args.length == 1 && args[0] instanceof ItemStack[]drops && drops.length == 0,
                    "Native MM drop capture finished with no items for the matching copy");
                yield null;
                }
                default -> throw new IllegalStateException(
                    "Unexpected MM matching-copy context call " + method.getName());
                });
            // PendingBlock.apply reports ordinary property changes, so verify binding and part identity independently.
            blueprint.apply(apply, world);
        }
    }
}
