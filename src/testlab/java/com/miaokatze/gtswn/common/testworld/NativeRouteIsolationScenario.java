// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerEventHandler;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.parts.IPartHost;
import appeng.api.storage.ICellInventoryHandler;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.AEColor;
import appeng.parts.networking.PartCable;
import appeng.tile.AEBaseTile;
import appeng.tile.networking.TileController;
import appeng.util.item.AEItemStack;
import appeng.util.item.AEItemStackType;

/** A real cross-chunk cable reroute, intentional partition and repair among three independent networks. */
final class NativeRouteIsolationScenario implements TestScenario {

    static final String ID = "quantum.native_route_isolation";
    private static final int Y = TestWorldFixtures.Y;
    private static final int ROUTE_Z = 20;
    private static final int BACKUP_Z = 22;
    private static final int[][] PRIMARY = { { -1, ROUTE_Z }, { 0, ROUTE_Z }, { 1, ROUTE_Z }, { 2, ROUTE_Z } };
    private static final int[][] BACKUP = { { -2, 21 }, { -2, BACKUP_Z }, { -1, BACKUP_Z }, { 0, BACKUP_Z },
        { 1, BACKUP_Z }, { 2, BACKUP_Z }, { 3, BACKUP_Z }, { 3, 21 } };
    private static final Block[] MARKERS = { Blocks.stone, Blocks.cobblestone, Blocks.dirt };

    private final List<OwnedFixture> fixtures = new ArrayList<>();
    private Network a, b, ordinary;
    private IGrid originalA, originalB, originalOrdinary;
    private IMEMonitor<IAEItemStack> originalAMonitor, originalBMonitor, ordinaryMonitor;
    private long changedAt;
    private int stage;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Three independent networks retain their own stock through a cross-chunk cable cut and repair";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 1000;
    }

    @Override
    public void start(TestContext ctx) {
        WorldServer world = ctx.world();
        TestWorldFixtures.requireTestWorld(world);
        a = quantum(ctx, "owner", ROUTE_Z, 3);
        b = quantum(ctx, "member", 4, -1);
        NativeSecurityStationSupport.RecordingActor actor = NativeSecurityStationSupport.actor(ctx, "outsider");
        power(ctx, actor, 5, 4);
        ordinary = new Network(actor, null, null, drive(ctx, actor, 4, 4));
        // The leaf stays powered and its real storage is accessible even while both paths to A are open.
        power(ctx, a.actor, 4, ROUTE_Z);
        stage = 0;
        changedAt = ctx.tick();
    }

    @Override
    public void tick(TestContext ctx) {
        NativeSecurityStationSupport.power(a.controller);
        NativeSecurityStationSupport.power(b.controller);
        if (stage == 0) {
            if (!ItemNetworkQuantumTerminal.isControllerActive((TileController) a.controller)
                || !ItemNetworkQuantumTerminal.isControllerActive((TileController) b.controller)) return;
            bind(ctx, a);
            bind(ctx, b);
            advance(ctx);
            return;
        }

        IGridNode aCenter = a.center.getCoreGridNode();
        IGridNode bCenter = b.center.getCoreGridNode();
        IGridNode aAnchor = node(a.controller);
        IGridNode bAnchor = node(b.controller);
        IGridNode leaf = node(a.drive);
        IGridNode bDrive = node(b.drive);
        IGridNode cDrive = node(ordinary.drive);
        if (!active(aAnchor) || !active(bAnchor)
            || !active(leaf)
            || !active(bDrive)
            || !active(cDrive)
            || aCenter == null
            || bCenter == null
            || !a.center.isLinked()
            || !b.center.isLinked()) return;

        IGrid aGrid = aAnchor.getGrid();
        IGrid bGrid = bAnchor.getGrid();
        IGrid cGrid = cDrive.getGrid();
        if (stage == 1) {
            if (aCenter.getGrid() != aGrid || bCenter.getGrid() != bGrid || bDrive.getGrid() != bGrid) return;
            for (int[] coordinate : PRIMARY) cable(ctx, coordinate[0], coordinate[1]);
            for (int[] coordinate : BACKUP) cable(ctx, coordinate[0], coordinate[1]);
            advance(ctx);
            return;
        }
        if (ctx.tick() - changedAt < 10) return;

        boolean mainPath = connectedRoute(ctx.world(), aCenter, leaf, PRIMARY);
        boolean reservePath = connectedRoute(ctx.world(), aCenter, leaf, BACKUP);
        IMEMonitor<IAEItemStack> aItems = monitor(aGrid);
        IMEMonitor<IAEItemStack> bItems = monitor(bGrid);
        IMEMonitor<IAEItemStack> cItems = monitor(cGrid);
        switch (stage) {
            case 2:
                if (!mainPath || !reservePath || leaf.getGrid() != aGrid) return;
                require(
                    ctx,
                    aCenter.getGrid() == aGrid && bCenter.getGrid() == bGrid && bDrive.getGrid() == bGrid,
                    "Both real anchored quantum centers remain on their own controller grids");
                require(
                    ctx,
                    (PRIMARY[0][0] >> 4) != (PRIMARY[1][0] >> 4) && (BACKUP[2][0] >> 4) != (BACKUP[3][0] >> 4),
                    "Two independent physical routes have actual reciprocal AE edges across different chunks");
                require(
                    ctx,
                    aGrid != bGrid && aGrid != cGrid
                        && bGrid != cGrid
                        && aItems != bItems
                        && aItems != cItems
                        && bItems != cItems,
                    "Two native quantum roots and one ordinary wired root possess three independent storage monitors");
                require(
                    ctx,
                    cGrid.getMachines(QuantumNodePart.class)
                        .size() == 0,
                    "The third powered network contains only ordinary wired storage");
                originalA = aGrid;
                originalB = bGrid;
                originalOrdinary = cGrid;
                originalAMonitor = aItems;
                originalBMonitor = bItems;
                ordinaryMonitor = cItems;
                inject(ctx, a, aItems, MARKERS[0], 13);
                inject(ctx, b, bItems, MARKERS[1], 29);
                inject(ctx, ordinary, cItems, MARKERS[2], 41);
                verifyThree(ctx, aItems, bItems, cItems, 13);
                cut(ctx, 0, ROUTE_Z);
                advance(ctx);
                break;
            case 3:
                if (!reservePath || leaf.getGrid() != aGrid) return;
                require(
                    ctx,
                    !mainPath && aGrid == originalA && aItems == originalAMonitor,
                    "Physical removal of the primary cross-chunk cable selects the reserve without replacing A's native grid");
                unchangedOthers(ctx, bGrid, cGrid, bItems, cItems);
                verifyThree(ctx, aItems, bItems, cItems, 13);
                extract(ctx, a, aItems, MARKERS[0], 3);
                inject(ctx, a, aItems, MARKERS[0], 2);
                verifyThree(ctx, aItems, bItems, cItems, 12);
                cut(ctx, 0, BACKUP_Z);
                advance(ctx);
                break;
            case 4:
                if (leaf.getGrid() == aGrid) return;
                require(
                    ctx,
                    !mainPath && !reservePath && leaf.getGrid() != bGrid && leaf.getGrid() != cGrid,
                    "Both physically severed routes leave A's powered storage on a fourth, independent native grid");
                unchangedOthers(ctx, bGrid, cGrid, bItems, cItems);
                IMEMonitor<IAEItemStack> isolated = monitor(leaf.getGrid());
                verifyThree(ctx, aItems, bItems, cItems, 0);
                account(ctx, isolated, 12, 0, 0);
                extract(ctx, a, isolated, MARKERS[0], 4);
                inject(ctx, a, isolated, MARKERS[0], 1);
                account(ctx, isolated, 9, 0, 0);
                accountPhysicalCell(ctx, a, 9, 0, 0);
                // Prove the independent networks are still operational while A is partitioned.
                extract(ctx, b, bItems, MARKERS[1], 2);
                inject(ctx, b, bItems, MARKERS[1], 2);
                extract(ctx, ordinary, cItems, MARKERS[2], 3);
                inject(ctx, ordinary, cItems, MARKERS[2], 3);
                verifyThree(ctx, aItems, bItems, cItems, 0);
                cable(ctx, 0, ROUTE_Z);
                advance(ctx);
                break;
            case 5:
                if (!mainPath || leaf.getGrid() != aGrid) return;
                require(
                    ctx,
                    !reservePath && aGrid != bGrid && aGrid != cGrid,
                    "The reinstalled primary cable restores the physical cross-chunk route with its reserve still cut");
                unchangedOthers(ctx, bGrid, cGrid, bItems, cItems);
                verifyThree(ctx, aItems, bItems, cItems, 9);
                inject(ctx, a, aItems, MARKERS[0], 7);
                extract(ctx, a, aItems, MARKERS[0], 2);
                verifyThree(ctx, aItems, bItems, cItems, 14);
                cable(ctx, 0, BACKUP_Z);
                advance(ctx);
                break;
            case 6:
                if (!mainPath || !reservePath || leaf.getGrid() != aGrid) return;
                unchangedOthers(ctx, bGrid, cGrid, bItems, cItems);
                verifyThree(ctx, aItems, bItems, cItems, 14);
                accountPhysicalCell(ctx, a, 14, 0, 0);
                accountPhysicalCell(ctx, b, 0, 29, 0);
                accountPhysicalCell(ctx, ordinary, 0, 0, 41);
                require(
                    ctx,
                    aGrid != bGrid && aGrid != cGrid && bGrid != cGrid,
                    "Both repaired physical routes preserve all three network boundaries");
                ctx.pass(
                    "Two quantum networks and one ordinary net preserved their real materials through cross-chunk reroute, partition, and repair");
                break;
            default:
                throw new IllegalStateException("Unexpected native route phase");
        }
    }

    private Network quantum(TestContext ctx, String alias, int z, int driveX) {
        WorldServer world = ctx.world();
        NativeSecurityStationSupport.RecordingActor actor = NativeSecurityStationSupport.actor(ctx, alias);
        power(ctx, actor, -25, z);
        TileEntity controller = placeOwnedBlock(
            ctx,
            actor,
            -24,
            z,
            AEApi.instance()
                .definitions()
                .blocks()
                .controller()
                .maybeStack(1)
                .get(),
            true);
        OwnedFixture partHost = reserve(ctx, -2, Y, z, multipartBlock(), false);
        TileEntityNetworkQuantumNode center;
        try {
            center = TestWorldFixtures.placeQuantumNode(world, -2, Y, z);
        } finally {
            partHost.capture(world);
        }
        center.setPlacer(actor);
        return new Network(actor, controller, center, drive(ctx, actor, driveX, z));
    }

    private TileEntity drive(TestContext ctx, NativeSecurityStationSupport.RecordingActor actor, int x, int z) {
        TileEntity tile = placeOwnedBlock(
            ctx,
            actor,
            x,
            z,
            AEApi.instance()
                .definitions()
                .blocks()
                .drive()
                .maybeStack(1)
                .get(),
            false);
        ((IInventory) tile).setInventorySlotContents(
            0,
            AEApi.instance()
                .definitions()
                .items()
                .cell1k()
                .maybeStack(1)
                .get());
        return tile;
    }

    private void power(TestContext ctx, NativeSecurityStationSupport.RecordingActor actor, int x, int z) {
        placeOwnedBlock(
            ctx,
            actor,
            x,
            z,
            AEApi.instance()
                .definitions()
                .blocks()
                .energyCellCreative()
                .maybeStack(1)
                .get(),
            false);
    }

    private TileEntity placeOwnedBlock(TestContext ctx, NativeSecurityStationSupport.RecordingActor actor, int x, int z,
        ItemStack stack, boolean anchor) {
        OwnedFixture fixture = reserve(ctx, x, Y, z, Block.getBlockFromItem(stack.getItem()), anchor);
        try {
            return TestWorldFixtures.aeOwnedBlock(ctx.world(), x, Y, z, stack, actor);
        } finally {
            fixture.capture(ctx.world());
        }
    }

    private OwnedFixture reserve(TestContext ctx, int x, int y, int z, Block block, boolean anchor) {
        WorldServer world = ctx.world();
        require(
            ctx,
            world.isAirBlock(x, y, z) && world.getTileEntity(x, y, z) == null,
            "The exact fixture coordinate is empty before placement");
        if (anchor) {
            require(
                ctx,
                !QuantumControllerRegistry.get(world)
                    .isQuantized(x, y, z),
                "The fixture cannot overwrite any prior quantum controller registration");
        }
        OwnedFixture fixture = new OwnedFixture(x, y, z, block, anchor);
        fixtures.add(fixture);
        return fixture;
    }

    private static Block multipartBlock() {
        return AEApi.instance()
            .definitions()
            .blocks()
            .multiPart()
            .maybeBlock()
            .get();
    }

    private static void bind(TestContext ctx, Network network) {
        TileEntity controller = network.controller;
        ItemStack terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        network.actor.setPosition(controller.xCoord + .5, Y, controller.zCoord + 2.5);
        network.actor.inventory.setInventorySlotContents(0, terminal);
        ((ItemNetworkQuantumTerminal) terminal.getItem()).onItemUseFirst(
            terminal,
            network.actor,
            ctx.world(),
            controller.xCoord,
            Y,
            controller.zCoord,
            ForgeDirection.SOUTH.ordinal(),
            .5F,
            .5F,
            .5F);
        require(
            ctx,
            ItemNetworkQuantumTerminal.isBound(terminal),
            "A real terminal anchors its own independent quantum network");
        network.center.setAnchor(ctx.world().provider.dimensionId, controller.xCoord, Y, controller.zCoord);
    }

    private void cable(TestContext ctx, int x, int z) {
        WorldServer world = ctx.world();
        if (world.isAirBlock(x, Y - 1, z)) {
            OwnedFixture support = reserve(ctx, x, Y - 1, z, Blocks.stone, false);
            try {
                TestWorldFixtures.place(world, x, Y - 1, z, Blocks.stone, 0);
            } finally {
                support.capture(world);
            }
        }
        OwnedFixture fixture = reserve(ctx, x, Y, z, multipartBlock(), false);
        ItemStack glass = AEApi.instance()
            .definitions()
            .parts()
            .cableGlass()
            .stack(AEColor.Transparent, 1);
        a.actor.setPosition(x + .5, Y, z + 1.5);
        a.actor.inventory.setInventorySlotContents(0, glass);
        try {
            a.actor.theItemInWorldManager.activateBlockOrUseItem(a.actor, world, glass, x, Y - 1, z, 1, .5F, .5F, .5F);
        } finally {
            fixture.capture(world);
        }
        require(
            ctx,
            glass.stackSize == 0 && fixture.acquired && cablePart(world, x, z) != null,
            "An ordinary AE glass cable is physically placed and consumes its item at " + x + "/" + z);
        TestWorldProbes.addPosition(x, Y, z);
    }

    private void cut(TestContext ctx, int x, int z) {
        WorldServer world = ctx.world();
        for (OwnedFixture fixture : fixtures) {
            if (fixture.x != x || fixture.y != Y || fixture.z != z || !fixture.matches(world)) continue;
            require(
                ctx,
                cablePart(world, x, z) != null && fixture.remove(world),
                "A real AE cable block is physically removed at " + x + "/" + z);
            return;
        }
        throw new IllegalStateException("The cable to cut does not belong to this fixture at " + x + "/" + z);
    }

    private static IGridNode cableNode(WorldServer world, int x, int z) {
        PartCable part = cablePart(world, x, z);
        return part == null ? null : part.getGridNode();
    }

    private static PartCable cablePart(WorldServer world, int x, int z) {
        TileEntity host = world.getTileEntity(x, Y, z);
        if (!(host instanceof IPartHost)) return null;
        Object part = ((IPartHost) host).getPart(ForgeDirection.UNKNOWN);
        return part instanceof PartCable ? (PartCable) part : null;
    }

    private static boolean connectedRoute(WorldServer world, IGridNode center, IGridNode leaf, int[][] route) {
        IGridNode previous = center;
        for (int[] coordinate : route) {
            IGridNode next = cableNode(world, coordinate[0], coordinate[1]);
            if (!reciprocal(previous, next)) return false;
            previous = next;
        }
        return reciprocal(previous, leaf);
    }

    private static boolean reciprocal(IGridNode first, IGridNode second) {
        if (first == null || second == null) return false;
        for (IGridConnection edge : first.getConnections()) {
            if (edge.getOtherSide(first) == second && second.getConnections()
                .contains(edge)) return true;
        }
        return false;
    }

    private void unchangedOthers(TestContext ctx, IGrid bGrid, IGrid cGrid, IMEMonitor<IAEItemStack> bItems,
        IMEMonitor<IAEItemStack> cItems) {
        require(
            ctx,
            bGrid == originalB && bItems == originalBMonitor && cGrid == originalOrdinary && cItems == ordinaryMonitor,
            "Every A cable change preserves both independent B and ordinary native grid identities");
    }

    private static void verifyThree(TestContext ctx, IMEMonitor<IAEItemStack> aItems, IMEMonitor<IAEItemStack> bItems,
        IMEMonitor<IAEItemStack> cItems, int aAmount) {
        account(ctx, aItems, aAmount, 0, 0);
        account(ctx, bItems, 0, 29, 0);
        account(ctx, cItems, 0, 0, 41);
    }

    private static void account(TestContext ctx, IMEMonitor<IAEItemStack> monitor, int stone, int cobble, int dirt) {
        IItemList<IAEItemStack> inventory = monitor.getStorageList();
        account(ctx, inventory, "Native storage monitor", stone, cobble, dirt);
    }

    private static void accountPhysicalCell(TestContext ctx, Network network, int stone, int cobble, int dirt) {
        ItemStack disk = ((IInventory) network.drive).getStackInSlot(0);
        Object handler = AEApi.instance()
            .registries()
            .cell()
            .getCellInventory(disk, null, AEItemStackType.ITEM_STACK_TYPE);
        require(ctx, handler instanceof ICellInventoryHandler, "The original physical ME storage cell remains present");
        @SuppressWarnings("unchecked")
        ICellInventoryHandler<IAEItemStack> cell = (ICellInventoryHandler<IAEItemStack>) handler;
        account(
            ctx,
            cell.getCellInv()
                .getAvailableItems(
                    AEApi.instance()
                        .storage()
                        .createItemList()),
            "Original physical ME cell",
            stone,
            cobble,
            dirt);
    }

    private static void account(TestContext ctx, IItemList<IAEItemStack> inventory, String source, int stone,
        int cobble, int dirt) {
        require(
            ctx,
            amount(inventory, MARKERS[0]) == stone && amount(inventory, MARKERS[1]) == cobble
                && amount(inventory, MARKERS[2]) == dirt,
            source + " has exact isolated stone/cobble/dirt " + stone + "/" + cobble + "/" + dirt);
    }

    private static long amount(IItemList<IAEItemStack> inventory, Block marker) {
        IAEItemStack found = inventory.findPrecise(stack(marker, 1));
        return found == null ? 0 : found.getStackSize();
    }

    private static void inject(TestContext ctx, Network network, IMEMonitor<IAEItemStack> storage, Block marker,
        int amount) {
        require(
            ctx,
            storage.injectItems(stack(marker, amount), Actionable.MODULATE, new PlayerSource(network.actor, null))
                == null,
            "The actual storage accepts the full transfer of " + amount + " " + marker.getUnlocalizedName());
    }

    private static void extract(TestContext ctx, Network network, IMEMonitor<IAEItemStack> storage, Block marker,
        int amount) {
        IAEItemStack extracted = storage
            .extractItems(stack(marker, amount), Actionable.MODULATE, new PlayerSource(network.actor, null));
        require(
            ctx,
            extracted != null && extracted.getStackSize() == amount && extracted.isSameType(stack(marker, 1)),
            "The actual storage returns the exact " + amount + " " + marker.getUnlocalizedName());
    }

    private static IAEItemStack stack(Block item, int amount) {
        return AEItemStack.create(new ItemStack(item, amount));
    }

    private static IGridNode node(TileEntity tile) {
        return ((IGridHost) tile).getGridNode(ForgeDirection.UNKNOWN);
    }

    private static boolean active(IGridNode node) {
        return node != null && node.getGrid() != null && node.isActive();
    }

    private static IMEMonitor<IAEItemStack> monitor(IGrid grid) {
        return ((IStorageGrid) grid.getCache(IStorageGrid.class)).getItemInventory();
    }

    private void advance(TestContext ctx) {
        changedAt = ctx.tick();
        stage++;
    }

    private static void require(TestContext ctx, boolean condition, String message) {
        TestWorldFixtures.require(ctx, condition, message);
    }

    @Override
    public void cleanup(TestContext ctx) {
        WorldServer world = ctx.world();
        TestWorldFixtures.requireTestWorld(world);
        RuntimeException failure = null;
        int removed = 0;
        try {
            // Later placements are removed first, including cables reinstalled after the deliberate cuts.
            for (int index = fixtures.size() - 1; index >= 0; index--) {
                OwnedFixture fixture = fixtures.get(index);
                if (!fixture.acquired || fixture.removed) continue;
                try {
                    if (!fixture.matches(world) || !fixture.remove(world)) {
                        throw new IllegalStateException(
                            "Fixture ownership or removal changed at " + fixture.coordinates());
                    }
                    removed++;
                } catch (RuntimeException problem) {
                    if (failure == null) failure = problem;
                    else failure.addSuppressed(problem);
                }
            }
            ctx.event(
                "native_route_cleanup",
                "status=" + (failure == null ? "PASS" : "FAIL")
                    + " removed="
                    + removed
                    + " reserved="
                    + fixtures.size());
            if (failure != null) throw failure;
        } finally {
            for (Network network : new Network[] { a, b, ordinary }) {
                if (network != null) network.actor.inventory.setInventorySlotContents(0, null);
            }
            fixtures.clear();
            a = null;
            b = null;
            ordinary = null;
            originalA = null;
            originalB = null;
            originalOrdinary = null;
            originalAMonitor = null;
            originalBMonitor = null;
            ordinaryMonitor = null;
        }
    }

    private static final class OwnedFixture {

        private final int x, y, z;
        private final Block block;
        private final boolean anchor;
        private int metadata;
        private TileEntity tile;
        private Object part;
        private boolean acquired, removed;

        private OwnedFixture(int x, int y, int z, Block block, boolean anchor) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.block = block;
            this.anchor = anchor;
        }

        private void capture(WorldServer world) {
            if (world.getBlock(x, y, z) != block) return;
            metadata = world.getBlockMetadata(x, y, z);
            tile = world.getTileEntity(x, y, z);
            if (tile instanceof IPartHost) part = ((IPartHost) tile).getPart(ForgeDirection.UNKNOWN);
            acquired = true;
        }

        private boolean matches(WorldServer world) {
            if (!acquired || removed || world.getBlock(x, y, z) != block) return false;
            TileEntity current = world.getTileEntity(x, y, z);
            if (current instanceof IPartHost) {
                IPartHost host = (IPartHost) current;
                if (host.getPart(ForgeDirection.UNKNOWN) != part || !host.getFacadeContainer()
                    .isEmpty()) return false;
                // A side attachment created by something else would not belong to this fixture.
                for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS)
                    if (host.getPart(side) != null) return false;
                return part != null || current == tile;
            }
            return current == tile && (tile != null || world.getBlockMetadata(x, y, z) == metadata);
        }

        private boolean remove(WorldServer world) {
            TileEntity current = world.getTileEntity(x, y, z);
            if (current instanceof AEBaseTile) ((AEBaseTile) current).disableDrops();
            if (!world.setBlockToAir(x, y, z) || !world.isAirBlock(x, y, z)) return false;
            removed = true;
            if (anchor && QuantumControllerRegistry.get(world)
                .isQuantized(x, y, z)) {
                QuantumControllerEventHandler.cancelStructure(world, QuantumControllerRegistry.pack(x, y, z));
            }
            return !anchor || !QuantumControllerRegistry.get(world)
                .isQuantized(x, y, z);
        }

        private String coordinates() {
            return x + "/" + y + "/" + z;
        }
    }

    private static final class Network {

        private final NativeSecurityStationSupport.RecordingActor actor;
        private final TileEntity controller;
        private final TileEntityNetworkQuantumNode center;
        private final TileEntity drive;

        private Network(NativeSecurityStationSupport.RecordingActor actor, TileEntity controller,
            TileEntityNetworkQuantumNode center, TileEntity drive) {
            this.actor = actor;
            this.controller = controller;
            this.center = center;
            this.drive = drive;
        }
    }
}
