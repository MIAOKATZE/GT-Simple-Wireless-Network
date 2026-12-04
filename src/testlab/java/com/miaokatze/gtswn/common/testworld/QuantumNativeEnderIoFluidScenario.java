// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.lang.reflect.Method;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidHandler;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerEventHandler;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.AEApi;
import appeng.api.definitions.IBlockDefinition;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.util.AEColor;
import appeng.tile.AEBaseTile;
import appeng.tile.networking.TileController;
import appeng.tile.storage.TileDrive;
import appeng.util.item.AEFluidStack;
import cpw.mods.fml.common.registry.GameRegistry;

/** Two real Ender IO conduits feed native AE2FC interfaces on separate powered networks. */
final class QuantumNativeEnderIoFluidScenario implements TestScenario {

    static final String ID = "quantum.native_enderio_fluid";
    private static final int Y = TestWorldFixtures.Y, Z = 23, QUANTUM_X = -22, WIRED_X = 22, ANCHOR_Z = 10;
    private static final ForgeDirection EAST = ForgeDirection.EAST, WEST = ForgeDirection.WEST;
    private static final int[][] FIXTURES = { { QUANTUM_X + 1, Z }, { WIRED_X + 1, Z }, { QUANTUM_X + 2, Z },
        { WIRED_X + 2, Z }, { QUANTUM_X, Z }, { WIRED_X, Z }, { QUANTUM_X - 1, Z }, { WIRED_X - 1, Z },
        { WIRED_X - 2, Z }, { WIRED_X - 3, Z }, { QUANTUM_X, ANCHOR_Z }, { QUANTUM_X, ANCHOR_Z - 1 } };

    private FakePlayer owner;
    private ConduitApi conduitApi;
    private Item conduitItem, interfaceItem, cellItem;
    private Block tankBlock;
    private TileController anchor, wiredController;
    private TileEntityNetworkQuantumNode center;
    private Lane quantum, wired;
    private boolean ownsFixtures;
    private long seededAt;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Ender IO liquid conduits deliver exact tank contents through AE2FC interfaces on quantum and glass cables";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public void start(TestContext ctx) throws ReflectiveOperationException {
        conduitItem = GameRegistry.findItem("EnderIO", "itemLiquidConduit");
        tankBlock = GameRegistry.findBlock("EnderIO", "blockTank");
        interfaceItem = GameRegistry.findItem("ae2fc", "part_fluid_interface");
        cellItem = GameRegistry.findItem("ae2fc", "fluid_storage1");
        TestWorldFixtures.require(
            ctx,
            conduitItem != null && tankBlock != null && interfaceItem != null && cellItem != null,
            "Native Ender IO tanks and conduits and AE2FC interfaces and fluid cells are registered");
        conduitApi = new ConduitApi();
        for (int[] position : FIXTURES) {
            if (!ctx.world()
                .isAirBlock(position[0], Y, position[1])) {
                ctx.fail("Ender IO fluid fixture position is occupied at " + position[0] + "/" + Y + "/" + position[1]);
                return;
            }
        }
        ownsFixtures = true;
        seededAt = -1;
        owner = NativeSecurityStationSupport.actor(ctx, "owner");
        var blocks = AEApi.instance()
            .definitions()
            .blocks();
        anchor = (TileController) placeAe(ctx, QUANTUM_X, ANCHOR_Z, blocks.controller());
        placeAe(ctx, QUANTUM_X, ANCHOR_Z - 1, blocks.energyCellCreative());
        wiredController = (TileController) placeAe(ctx, WIRED_X - 2, Z, blocks.controller());
        placeAe(ctx, WIRED_X - 3, Z, blocks.energyCellCreative());
    }

    @Override
    public void tick(TestContext ctx) throws ReflectiveOperationException {
        if (ctx.tick() % 5 != 0) return;
        if (center == null) {
            if (ItemNetworkQuantumTerminal.isControllerActive(anchor)
                && ItemNetworkQuantumTerminal.isControllerActive(wiredController)) buildLanes(ctx);
            return;
        }
        IGrid quantumGrid = quantum.activeGrid(anchor);
        IGrid wiredGrid = wired.activeGrid(wiredController);
        if (!center.isLinked() || quantumGrid == null || wiredGrid == null) return;
        if (seededAt < 0) {
            TestWorldFixtures.require(
                ctx,
                quantumGrid != wiredGrid,
                "Both fluid interfaces and their drives are active on separate powered grids");
            TestWorldFixtures.require(
                ctx,
                stored(quantumGrid, quantum.fluid) == 0 && stored(wiredGrid, wired.fluid) == 0,
                "Both ME fluid stores are empty before seeding the Ender IO tanks");
            quantum.seed(ctx);
            wired.seed(ctx);
            seededAt = ctx.tick();
            return;
        }

        long quantumStored = stored(quantumGrid, quantum.fluid);
        long wiredStored = stored(wiredGrid, wired.fluid);
        int quantumRemaining = quantum.tankAmount();
        int wiredRemaining = wired.tankAmount();
        boolean delivered = quantumStored == quantum.fluid.amount && wiredStored == wired.fluid.amount
            && quantumRemaining == 0
            && wiredRemaining == 0;
        if (!delivered && ctx.tick() - seededAt < 240) return;

        reportDelivery(ctx, wired, wiredStored, wiredRemaining);
        reportDelivery(ctx, quantum, quantumStored, quantumRemaining);
        ctx.check(
            quantumGrid != wiredGrid && stored(quantumGrid, wired.fluid) == 0 && stored(wiredGrid, quantum.fluid) == 0,
            "The two grids remained separate and neither received the other tank's fluid");
        ctx.pass(
            "Native Ender IO moved exactly 3700 mB of water through the quantum node and 5100 mB of lava through glass");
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
            "A real quantum terminal bound the powered anchor");
        center = TestWorldFixtures.placeQuantumNode(ctx.world(), QUANTUM_X, Y, Z);
        ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, center, owner);

        var ae = AEApi.instance()
            .definitions();
        TestWorldFixtures.place(
            ctx.world(),
            WIRED_X,
            Y,
            Z,
            ae.blocks()
                .multiPart()
                .maybeBlock()
                .get(),
            0);
        IPartHost glass = (IPartHost) ctx.world()
            .getTileEntity(WIRED_X, Y, Z);
        TestWorldFixtures.require(
            ctx,
            glass.addPart(
                ae.parts()
                    .cableGlass()
                    .stack(AEColor.Transparent, 1),
                ForgeDirection.UNKNOWN,
                owner) == ForgeDirection.UNKNOWN && glass.getPart(ForgeDirection.UNKNOWN) != null,
            "Mounted a native AE glass cable on the reference lane");
        quantum = buildLane(ctx, QUANTUM_X, "quantum", new FluidStack(FluidRegistry.WATER, 3700));
        wired = buildLane(ctx, WIRED_X, "glass", new FluidStack(FluidRegistry.LAVA, 5100));
    }

    private Lane buildLane(TestContext ctx, int x, String label, FluidStack fluid) throws ReflectiveOperationException {
        WorldServer world = ctx.world();
        TileEntity tile = world.getTileEntity(x, Y, Z);
        IPartHost host = (IPartHost) tile;
        TestWorldFixtures.require(
            ctx,
            host.addPart(new ItemStack(interfaceItem), EAST, owner) == EAST,
            label + " lane mounted the native AE2FC fluid interface");
        TileDrive drive = (TileDrive) placeAe(
            ctx,
            x - 1,
            Z,
            AEApi.instance()
                .definitions()
                .blocks()
                .drive());
        drive.setInventorySlotContents(0, new ItemStack(cellItem));
        TestWorldFixtures.place(world, x + 2, Y, Z, tankBlock, 0);
        IFluidHandler tank = (IFluidHandler) world.getTileEntity(x + 2, Y, Z);

        owner.setPosition(x + 1.5, Y, Z + 1.5);
        ItemStack stack = new ItemStack(conduitItem, 1, 2);
        TestWorldFixtures.require(
            ctx,
            conduitItem.onItemUse(stack, owner, world, x + 2, Y, Z, WEST.ordinal(), .5F, .5F, .5F)
                && stack.stackSize == 0,
            label + " lane placed a native Ender Fluid Conduit");
        TestWorldProbes.addPosition(x + 1, Y, Z);
        Object conduit = conduitApi.configure(world.getTileEntity(x + 1, Y, Z));
        return new Lane(label, tile, host.getPart(EAST), drive, tank, conduit, fluid);
    }

    private void reportDelivery(TestContext ctx, Lane lane, long quantity, int remaining)
        throws ReflectiveOperationException {
        boolean sourceConnected = conduitApi.connectsTo(lane.conduit, EAST, lane.tank);
        boolean targetConnected = conduitApi.connectsTo(lane.conduit, WEST, lane.host);
        ctx.check(
            sourceConnected && targetConnected && quantity == lane.fluid.amount && remaining == 0,
            lane.label + " Ender IO delivery of "
                + lane.fluid.getFluid()
                    .getName()
                + ": AE grid="
                + quantity
                + " mB, source tank="
                + remaining
                + " mB, expected="
                + lane.fluid.amount
                + " mB, source connected="
                + sourceConnected
                + ", AE host connected="
                + targetConnected
                + " ("
                + lane.host.getClass()
                    .getName()
                + ")");
    }

    private TileEntity placeAe(TestContext ctx, int x, int z, IBlockDefinition block) {
        return TestWorldFixtures.aeOwnedBlock(
            ctx.world(),
            x,
            Y,
            z,
            block.maybeStack(1)
                .get(),
            owner);
    }

    private static long stored(IGrid grid, FluidStack fluid) {
        IStorageGrid storage = grid.getCache(IStorageGrid.class);
        IAEFluidStack stored = storage.getFluidInventory()
            .getStorageList()
            .findPrecise(AEFluidStack.create(fluid));
        return stored == null ? 0 : stored.getStackSize();
    }

    @Override
    public void cleanup(TestContext ctx) {
        if (!ownsFixtures) return;
        WorldServer world = ctx.world();
        boolean cleared = true;
        for (int[] position : FIXTURES) {
            TileEntity tile = world.getTileEntity(position[0], Y, position[1]);
            if (tile instanceof IPartHost host && (position[0] == QUANTUM_X || position[0] == WIRED_X)
                && position[1] == Z
                && host.getPart(EAST) != null) host.removePart(EAST, true);
            if (tile instanceof AEBaseTile ae) ae.disableDrops();
            world.setBlockToAir(position[0], Y, position[1]);
            cleared &= world.isAirBlock(position[0], Y, position[1]);
        }
        ctx.check(cleared, "All temporary conduit, tank and AE fixture positions are empty");
        var registry = QuantumControllerRegistry.get(world);
        if (registry.isQuantized(QUANTUM_X, Y, ANCHOR_Z)) {
            QuantumControllerEventHandler
                .cancelStructure(world, QuantumControllerRegistry.pack(QUANTUM_X, Y, ANCHOR_Z));
        }
        ctx.check(!registry.isQuantized(QUANTUM_X, Y, ANCHOR_Z), "The temporary quantum anchor is gone");
        if (owner != null) owner.inventory.clearInventory(null, -1);
        anchor = wiredController = null;
        center = null;
        quantum = wired = null;
        owner = null;
        ownsFixtures = false;
    }

    private static final class Lane {

        private final String label;
        private final TileEntity host;
        private final IPart part;
        private final TileDrive drive;
        private final IFluidHandler tank;
        private final Object conduit;
        private final FluidStack fluid;

        Lane(String label, TileEntity host, IPart part, TileDrive drive, IFluidHandler tank, Object conduit,
            FluidStack fluid) {
            this.label = label;
            this.host = host;
            this.part = part;
            this.drive = drive;
            this.tank = tank;
            this.conduit = conduit;
            this.fluid = fluid;
        }

        IGrid activeGrid(TileController controller) {
            IGridNode partNode = part.getGridNode();
            IGridNode driveNode = NativeSecurityStationSupport.node(drive);
            IGridNode controllerNode = NativeSecurityStationSupport.node(controller);
            if (partNode == null || driveNode == null
                || controllerNode == null
                || !partNode.isActive()
                || !driveNode.isActive()) return null;
            IGrid grid = partNode.getGrid();
            return grid == driveNode.getGrid() && grid == controllerNode.getGrid() ? grid : null;
        }

        void seed(TestContext ctx) {
            TestWorldFixtures.require(
                ctx,
                tankAmount() == 0 && tank.fill(WEST, fluid.copy(), true) == fluid.amount
                    && tankAmount() == fluid.amount,
                label + " Ender IO source tank holds exactly " + fluid.amount + " mB");
        }

        int tankAmount() {
            FluidStack contents = tank.getTankInfo(WEST)[0].fluid;
            return contents == null ? 0 : contents.amount;
        }
    }

    /** Keep optional Ender IO classes out of Testlab's compile-time dependencies. */
    private static final class ConduitApi {

        private final Class<?> liquidType;
        private final Method getConduit, setConnectionMode, setExtractionMode, getExternalHandler, connected;
        private final Object input, output, ignoreRedstone;

        ConduitApi() throws ReflectiveOperationException {
            String base = "crazypants.enderio.";
            liquidType = Class.forName(base + "conduit.liquid.ILiquidConduit");
            Class<?> bundle = Class.forName(base + "conduit.IConduitBundle");
            Class<?> liquid = Class.forName(base + "conduit.liquid.AbstractLiquidConduit");
            Class<?> connectionMode = Class.forName(base + "conduit.ConnectionMode");
            Class<?> redstoneMode = Class.forName(base + "machine.RedstoneControlMode");
            getConduit = bundle.getMethod("getConduit", Class.class);
            setConnectionMode = liquid.getMethod("setConnectionMode", ForgeDirection.class, connectionMode);
            setExtractionMode = liquid.getMethod("setExtractionRedstoneMode", redstoneMode, ForgeDirection.class);
            getExternalHandler = liquid.getMethod("getExternalHandler", ForgeDirection.class);
            connected = liquid.getMethod("containsExternalConnection", ForgeDirection.class);
            input = connectionMode.getField("INPUT")
                .get(null);
            output = connectionMode.getField("OUTPUT")
                .get(null);
            ignoreRedstone = redstoneMode.getField("IGNORE")
                .get(null);
        }

        Object configure(TileEntity bundle) throws ReflectiveOperationException {
            Object conduit = getConduit.invoke(bundle, liquidType);
            if (conduit == null) throw new IllegalStateException("The native bundle has no liquid conduit");
            setConnectionMode.invoke(conduit, EAST, input);
            setConnectionMode.invoke(conduit, WEST, output);
            setExtractionMode.invoke(conduit, ignoreRedstone, EAST);
            return conduit;
        }

        boolean connectsTo(Object conduit, ForgeDirection side, Object target) throws ReflectiveOperationException {
            return getExternalHandler.invoke(conduit, side) == target && (boolean) connected.invoke(conduit, side);
        }
    }
}
