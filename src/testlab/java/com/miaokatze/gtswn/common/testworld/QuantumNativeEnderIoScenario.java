// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.lang.reflect.Method;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerEventHandler;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.AEApi;
import appeng.api.definitions.IBlockDefinition;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPartHost;
import appeng.api.storage.ICellInventoryHandler;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.AEColor;
import appeng.parts.misc.PartInterface;
import appeng.parts.networking.PartCable;
import appeng.tile.AEBaseTile;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.tile.storage.TileDrive;
import appeng.util.item.AEItemStackType;
import cpw.mods.fml.common.registry.GameRegistry;

/** An Ender IO conduit moves physical chest stock through each native ME interface into its own ME cell. */
final class QuantumNativeEnderIoScenario implements TestScenario {

    static final String ID = "quantum.native_enderio_item";
    private static final int Y = TestWorldFixtures.Y, Z = 20, QUANTUM_X = -22, WIRED_X = 22, ANCHOR_Z = 10;
    private static final ForgeDirection INTERFACE_FACE = ForgeDirection.EAST;
    private static final ForgeDirection CONDUIT_OUTPUT = INTERFACE_FACE.getOpposite();
    private static final int[][] FIXTURES = { { QUANTUM_X + 1, Z }, { WIRED_X + 1, Z }, { QUANTUM_X + 2, Z },
        { WIRED_X + 2, Z }, { QUANTUM_X, Z }, { WIRED_X, Z }, { QUANTUM_X - 1, Z }, { WIRED_X - 1, Z },
        { WIRED_X - 2, Z }, { WIRED_X - 3, Z }, { QUANTUM_X, ANCHOR_Z }, { QUANTUM_X, ANCHOR_Z - 1 } };

    private FakePlayer owner;
    private ConduitApi conduitApi;
    private Item conduitItem;
    private TileController anchor, wiredController;
    private TileEntityNetworkQuantumNode center;
    private Lane quantum, wired;
    private boolean ownsFixtures;
    private long observingSince = -1;
    private long seededAt = -1;
    private boolean quantumConnected, wiredConnected;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Ender IO item conduits discover native ME interfaces and deliver exact stock through quantum and glass cables";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public void start(TestContext ctx) throws ReflectiveOperationException {
        conduitItem = GameRegistry.findItem("EnderIO", "itemItemConduit");
        TestWorldFixtures.require(ctx, conduitItem != null, "The native Ender IO item conduit is registered");
        conduitApi = new ConduitApi();
        for (int[] position : FIXTURES) {
            if (!ctx.world()
                .isAirBlock(position[0], Y, position[1])) {
                ctx.fail("Ender IO fixture position is occupied at " + position[0] + "/" + Y + "/" + position[1]);
                return;
            }
        }
        ownsFixtures = true;
        observingSince = seededAt = -1;
        owner = NativeSecurityStationSupport.actor(ctx, "owner");
        var ae = AEApi.instance()
            .definitions()
            .blocks();
        anchor = (TileController) place(ctx, QUANTUM_X, ANCHOR_Z, ae.controller());
        place(ctx, QUANTUM_X, ANCHOR_Z - 1, ae.energyCellCreative());
        wiredController = (TileController) place(ctx, WIRED_X - 2, Z, ae.controller());
        place(ctx, WIRED_X - 3, Z, ae.energyCellCreative());
    }

    @Override
    public void tick(TestContext ctx) throws ReflectiveOperationException {
        if (ctx.tick() % 5 != 0) return;
        if (center == null) {
            if (!ItemNetworkQuantumTerminal.isControllerActive(anchor)
                || !ItemNetworkQuantumTerminal.isControllerActive(wiredController)) return;
            buildLanes(ctx);
            return;
        }
        if (seededAt < 0) {
            if (!center.isLinked() || !quantum.activeOn(anchor) || !wired.activeOn(wiredController)) return;
            if (observingSince < 0) {
                TestWorldFixtures.require(
                    ctx,
                    quantum.part.getGridNode()
                        .getGrid()
                        != wired.part.getGridNode()
                            .getGrid(),
                    "The quantum and ordinary glass ME interfaces are active on separate powered grids");
                observingSince = ctx.tick();
            }
            Endpoint quantumEndpoint = inspectInterface(ctx, quantum);
            Endpoint wiredEndpoint = inspectInterface(ctx, wired);
            quantumConnected = quantumEndpoint.ready()
                && conduitApi.inspect(quantum.conduit, INTERFACE_FACE, quantum.chest)
                    .ready();
            wiredConnected = wiredEndpoint.ready() && conduitApi.inspect(wired.conduit, INTERFACE_FACE, wired.chest)
                .ready();
            if ((!quantumConnected || !wiredConnected) && ctx.tick() - observingSince < 100) return;

            ctx.event("enderio_endpoint", "quantum " + quantumEndpoint + ", all endpoints=" + quantumConnected);
            ctx.event("enderio_endpoint", "glass " + wiredEndpoint + ", all endpoints=" + wiredConnected);
            quantum.seed();
            wired.seed();
            seededAt = ctx.tick();
            return;
        }

        IItemList<IAEItemStack> quantumItems = quantum.cellItems();
        IItemList<IAEItemStack> wiredItems = wired.cellItems();
        long quantumStored = amount(quantumItems, quantum.marker);
        long wiredStored = amount(wiredItems, wired.marker);
        int quantumChest = quantum.chestAmount();
        int wiredChest = wired.chestAmount();
        boolean delivered = quantumStored == quantum.quantity && wiredStored == wired.quantity
            && quantumChest == 0
            && wiredChest == 0;
        if (!delivered && ctx.tick() - seededAt < 240) return;

        ctx.check(
            wiredConnected && wiredStored == wired.quantity && wiredChest == 0,
            "Glass cable delivery: physical cell=" + wiredStored
                + ", source chest="
                + wiredChest
                + ", expected cell="
                + wired.quantity
                + ", connected="
                + wiredConnected);
        ctx.check(
            quantumConnected && quantumStored == quantum.quantity && quantumChest == 0,
            "Quantum host delivery: physical cell=" + quantumStored
                + ", source chest="
                + quantumChest
                + ", expected cell="
                + quantum.quantity
                + ", connected="
                + quantumConnected);
        TestWorldFixtures.require(
            ctx,
            amount(quantumItems, wired.marker) == 0 && amount(wiredItems, quantum.marker) == 0,
            "Neither physical ME cell received the other conduit lane's marker");
        ctx.pass("Native Ender IO moved 11 emeralds through the quantum ME interface and 13 diamonds through glass");
    }

    private void buildLanes(TestContext ctx) throws ReflectiveOperationException {
        ItemStack terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        ItemNetworkQuantumTerminal tool = (ItemNetworkQuantumTerminal) terminal.getItem();
        owner.setPosition(QUANTUM_X + .5, Y, ANCHOR_Z + 1.5);
        tool.onItemUseFirst(
            terminal,
            owner,
            ctx.world(),
            QUANTUM_X,
            Y,
            ANCHOR_Z,
            ForgeDirection.UP.ordinal(),
            .5F,
            .5F,
            .5F);
        TestWorldFixtures.require(
            ctx,
            ItemNetworkQuantumTerminal.isBound(terminal),
            "A real quantum terminal bound the independent powered anchor");
        center = TestWorldFixtures.placeQuantumNode(ctx.world(), QUANTUM_X, Y, Z);
        ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, center, owner);

        var definitions = AEApi.instance()
            .definitions();
        TestWorldFixtures.place(
            ctx.world(),
            WIRED_X,
            Y,
            Z,
            definitions.blocks()
                .multiPart()
                .maybeBlock()
                .get(),
            0);
        TileCableBus host = (TileCableBus) ctx.world()
            .getTileEntity(WIRED_X, Y, Z);
        host.addPart(
            definitions.parts()
                .cableGlass()
                .stack(AEColor.Transparent, 1),
            ForgeDirection.UNKNOWN,
            owner);
        TestWorldFixtures.require(
            ctx,
            host.getPart(ForgeDirection.UNKNOWN) instanceof PartCable,
            "The reference fixture has a real ordinary AE glass cable center");

        quantum = buildLane(ctx, QUANTUM_X, Items.emerald, 11);
        wired = buildLane(ctx, WIRED_X, Items.diamond, 13);
    }

    private Lane buildLane(TestContext ctx, int x, Item item, int quantity) throws ReflectiveOperationException {
        WorldServer world = ctx.world();
        var definitions = AEApi.instance()
            .definitions();
        IPartHost host = (IPartHost) world.getTileEntity(x, Y, Z);
        ItemStack partStack = definitions.parts()
            .iface()
            .maybeStack(1)
            .get();
        TestWorldFixtures.require(
            ctx,
            host.addPart(partStack, INTERFACE_FACE, owner) == INTERFACE_FACE,
            "Mounted a native ME interface on the east face at x=" + x);
        PartInterface part = (PartInterface) host.getPart(INTERFACE_FACE);
        TileDrive drive = (TileDrive) place(
            ctx,
            x - 1,
            Z,
            definitions.blocks()
                .drive());
        drive.setInventorySlotContents(
            0,
            definitions.items()
                .cell1k()
                .maybeStack(1)
                .get());

        TestWorldFixtures.place(world, x + 2, Y, Z, Blocks.chest, 2);
        TileEntityChest chest = (TileEntityChest) world.getTileEntity(x + 2, Y, Z);
        owner.setPosition(x + 1.5, Y, Z + 1.5);
        var stack = new ItemStack(conduitItem);
        TestWorldFixtures.require(
            ctx,
            conduitItem.onItemUse(stack, owner, world, x + 2, Y, Z, CONDUIT_OUTPUT.ordinal(), .5F, .5F, .5F)
                && stack.stackSize == 0,
            "Native Ender IO placement consumed one item conduit at x=" + (x + 1));
        TestWorldProbes.addPosition(x + 1, Y, Z);
        Object conduit = conduitApi.itemConduit(world.getTileEntity(x + 1, Y, Z));
        TestWorldFixtures.require(ctx, conduit != null, "The native bundle contains its item conduit at x=" + (x + 1));
        conduitApi.configure(conduit);
        return new Lane(
            x,
            part,
            drive,
            chest,
            conduit,
            AEApi.instance()
                .storage()
                .createItemStack(new ItemStack(item)),
            quantity);
    }

    private Endpoint inspectInterface(TestContext ctx, Lane lane) throws ReflectiveOperationException {
        TileEntity host = ctx.world()
            .getTileEntity(lane.x, Y, Z);
        return conduitApi.inspect(lane.conduit, CONDUIT_OUTPUT, host);
    }

    private TileEntity place(TestContext ctx, int x, int z, IBlockDefinition definition) {
        return TestWorldFixtures.aeOwnedBlock(
            ctx.world(),
            x,
            Y,
            z,
            definition.maybeStack(1)
                .get(),
            owner);
    }

    private static long amount(IItemList<IAEItemStack> items, IAEItemStack marker) {
        IAEItemStack found = items.findPrecise(marker);
        return found == null ? 0 : found.getStackSize();
    }

    @Override
    public void cleanup(TestContext ctx) {
        if (!ownsFixtures) return;
        WorldServer world = ctx.world();
        removeInterface(world, QUANTUM_X);
        removeInterface(world, WIRED_X);
        boolean cleared = true;
        for (int[] position : FIXTURES) {
            TileEntity tile = world.getTileEntity(position[0], Y, position[1]);
            if (tile instanceof AEBaseTile ae) ae.disableDrops();
            if (tile instanceof TileEntityChest chest) chest.setInventorySlotContents(0, null);
            world.setBlockToAir(position[0], Y, position[1]);
            cleared &= world.isAirBlock(position[0], Y, position[1]);
        }
        ctx.check(cleared, "All temporary conduit, chest and AE fixture positions are empty");
        long anchorPosition = QuantumControllerRegistry.pack(QUANTUM_X, Y, ANCHOR_Z);
        if (QuantumControllerRegistry.get(world)
            .isQuantized(QUANTUM_X, Y, ANCHOR_Z)) {
            QuantumControllerEventHandler.cancelStructure(world, anchorPosition);
        }
        ctx.check(
            !QuantumControllerRegistry.get(world)
                .isQuantized(QUANTUM_X, Y, ANCHOR_Z),
            "The temporary quantum anchor is gone");
        if (owner != null) owner.inventory.clearInventory(null, -1);
        anchor = wiredController = null;
        center = null;
        quantum = wired = null;
        owner = null;
        ownsFixtures = false;
    }

    private static void removeInterface(WorldServer world, int x) {
        if (world.getTileEntity(x, Y, Z) instanceof IPartHost host
            && host.getPart(INTERFACE_FACE) instanceof PartInterface) {
            host.removePart(INTERFACE_FACE, true);
        }
    }

    private static final class Endpoint {

        private final String host;
        private final boolean inventory;
        private final boolean eligible;
        private final boolean connected;

        Endpoint(String host, boolean inventory, boolean eligible, boolean connected) {
            this.host = host;
            this.inventory = inventory;
            this.eligible = eligible;
            this.connected = connected;
        }

        boolean ready() {
            return inventory && eligible && connected;
        }

        @Override
        public String toString() {
            return host + ", inventory=" + inventory + ", eligible=" + eligible + ", connected=" + connected;
        }
    }

    private static final class Lane {

        private final int x;
        private final PartInterface part;
        private final TileDrive drive;
        private final TileEntityChest chest;
        private final Object conduit;
        private final IAEItemStack marker;
        private final int quantity;

        Lane(int x, PartInterface part, TileDrive drive, TileEntityChest chest, Object conduit, IAEItemStack marker,
            int quantity) {
            this.x = x;
            this.part = part;
            this.drive = drive;
            this.chest = chest;
            this.conduit = conduit;
            this.marker = marker;
            this.quantity = quantity;
        }

        boolean activeOn(TileController controller) {
            IGridNode endpoint = part.getGridNode();
            IGridNode controllerNode = NativeSecurityStationSupport.node(controller);
            IGridNode driveNode = NativeSecurityStationSupport.node(drive);
            if (endpoint == null || controllerNode == null
                || driveNode == null
                || !endpoint.isActive()
                || !driveNode.isActive()) return false;
            IGrid grid = endpoint.getGrid();
            return grid != null && grid == controllerNode.getGrid() && grid == driveNode.getGrid();
        }

        void seed() {
            chest.setInventorySlotContents(
                0,
                marker.copy()
                    .setStackSize(quantity)
                    .getItemStack());
        }

        int chestAmount() {
            ItemStack stack = chest.getStackInSlot(0);
            return stack == null ? 0 : stack.stackSize;
        }

        @SuppressWarnings("unchecked")
        IItemList<IAEItemStack> cellItems() {
            var handler = AEApi.instance()
                .registries()
                .cell()
                .getCellInventory(drive.getStackInSlot(0), null, AEItemStackType.ITEM_STACK_TYPE);
            if (!(handler instanceof ICellInventoryHandler<?>cell)) {
                throw new IllegalStateException("Physical ME cell unavailable at x=" + drive.xCoord);
            }
            return ((ICellInventoryHandler<IAEItemStack>) cell).getCellInv()
                .getAvailableItems(
                    AEApi.instance()
                        .storage()
                        .createItemList());
        }
    }

    /** Keep Ender IO optional for the Testlab build while invoking its public runtime APIs. */
    private static final class ConduitApi {

        private final Class<?> itemConduitType;
        private final Method getConduit, setConnectionMode, setExtractionMode, getInventory, canConnect, connected;
        private final Object input, output, ignoreRedstone;

        ConduitApi() throws ReflectiveOperationException {
            String base = "crazypants.enderio.";
            itemConduitType = Class.forName(base + "conduit.item.IItemConduit");
            Class<?> bundle = Class.forName(base + "conduit.IConduitBundle");
            Class<?> itemConduit = Class.forName(base + "conduit.item.ItemConduit");
            Class<?> connectionMode = Class.forName(base + "conduit.ConnectionMode");
            Class<?> redstoneMode = Class.forName(base + "machine.RedstoneControlMode");
            getConduit = bundle.getMethod("getConduit", Class.class);
            setConnectionMode = itemConduit.getMethod("setConnectionMode", ForgeDirection.class, connectionMode);
            setExtractionMode = itemConduit.getMethod("setExtractionRedstoneMode", redstoneMode, ForgeDirection.class);
            getInventory = itemConduit.getMethod("getExternalInventory", ForgeDirection.class);
            canConnect = itemConduit.getMethod("canConnectToExternal", ForgeDirection.class, boolean.class);
            connected = itemConduit.getMethod("containsExternalConnection", ForgeDirection.class);
            input = connectionMode.getField("INPUT")
                .get(null);
            output = connectionMode.getField("OUTPUT")
                .get(null);
            ignoreRedstone = redstoneMode.getField("IGNORE")
                .get(null);
        }

        Object itemConduit(TileEntity bundle) throws ReflectiveOperationException {
            return getConduit.getDeclaringClass()
                .isInstance(bundle) ? getConduit.invoke(bundle, itemConduitType) : null;
        }

        void configure(Object conduit) throws ReflectiveOperationException {
            setConnectionMode.invoke(conduit, INTERFACE_FACE, input);
            setConnectionMode.invoke(conduit, CONDUIT_OUTPUT, output);
            setExtractionMode.invoke(conduit, ignoreRedstone, INTERFACE_FACE);
        }

        Endpoint inspect(Object conduit, ForgeDirection side, TileEntity target) throws ReflectiveOperationException {
            return new Endpoint(
                target == null ? "missing"
                    : target.getClass()
                        .getName(),
                target != null && getInventory.invoke(conduit, side) == target,
                (boolean) canConnect.invoke(conduit, side, false),
                (boolean) connected.invoke(conduit, side));
        }
    }
}
