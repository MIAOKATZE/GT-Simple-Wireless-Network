// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.parts.networking.PartQuartzFiber;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.tile.storage.TileDrive;
import cpw.mods.fml.common.registry.GameRegistry;

/** Isolated native grids share AE power through fiber, including after an endpoint becomes ready later. */
final class QuantumNativeFiberScenario implements TestScenario {

    private static final int X = -24, Z = 20, Y = TestWorldFixtures.Y, AX = 24, AZ = 20;
    private static final ForgeDirection FIBER_FACE = ForgeDirection.EAST;
    private FakePlayer owner;
    private TileController controller;
    private TileEntityNetworkQuantumNode node;
    private TileDrive local, external;
    private IAEItemStack item;
    private IAEFluidStack fluid;
    private TileCableBus host;
    private PartQuartzFiber fiber;
    private int stage;

    @Override
    public String id() {
        return "quantum.native_fiber_isolation";
    }

    @Override
    public String description() {
        return "Native quantum center, AE2 Quartz Fiber and ME drives isolate grids while sharing measured AE power";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public void start(TestContext ctx) {
        stage = 0;
        owner = NativeSecurityStationSupport.actor(ctx, "owner");
        controller = (TileController) place(
            ctx,
            AX,
            AZ,
            AEApi.instance()
                .definitions()
                .blocks()
                .controller()
                .maybeStack(1)
                .get());
        place(
            ctx,
            AX - 1,
            AZ,
            AEApi.instance()
                .definitions()
                .blocks()
                .energyCellCreative()
                .maybeStack(1)
                .get());
        item = AEApi.instance()
            .storage()
            .createItemStack(new ItemStack(Items.emerald, 7));
        fluid = AEApi.instance()
            .storage()
            .createFluidStack(new FluidStack(FluidRegistry.WATER, 1250));
    }

    @Override
    public void tick(TestContext ctx) {
        if (stage == 0) {
            if (!ItemNetworkQuantumTerminal.isControllerActive(controller)) return;
            placeCenterAndFiber(ctx);
            stage = 1;
            return;
        }
        IGridNode center = node.getCoreGridNode();
        IGridNode localDrive = NativeSecurityStationSupport.node(local);
        if (!node.isLinked() || center == null || localDrive == null || !localDrive.isActive()) return;
        if (stage == 1) {
            if (!hasEdge(center, fiber.getGridNode())) return;
            IStorageGrid storage = center.getGrid()
                .getCache(IStorageGrid.class);
            PlayerSource source = new PlayerSource(owner, local);
            TestWorldFixtures.require(
                ctx,
                storage.getItemInventory()
                    .injectItems(item.copy(), Actionable.MODULATE, source) == null,
                "Local ME drive accepted the item marker");
            TestWorldFixtures.require(
                ctx,
                storage.getFluidInventory()
                    .injectItems(fluid.copy(), Actionable.MODULATE, source) == null,
                "Local ME drive accepted the fluid marker");
            TestWorldFixtures.require(
                ctx,
                hasMarkers(center.getGrid()),
                "Local native item and fluid monitor both expose their exact markers");
            external = (TileDrive) place(
                ctx,
                X + 1,
                Z,
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .drive()
                    .maybeStack(1)
                    .get());
            stage = 2;
            return;
        }
        IGridNode farDrive = NativeSecurityStationSupport.node(external);
        if (farDrive == null || farDrive.getGrid() == null) return;
        if (stage == 4) {
            if (!hasEdge(center, farDrive) || !farDrive.isActive()) return;
            TestWorldFixtures.require(
                ctx,
                center.getGrid() == farDrive.getGrid() && hasMarkers(farDrive.getGrid()),
                "Removing fiber exposes the bare cable face and restores normal item/fluid access");
            ctx.pass("Native fiber passes measured AE power but never merges the two grids; direct cable does");
            return;
        }
        IGridNode inside = fiber.getGridNode();
        IGridNode outside = fiber.getExternalFacingNode();
        if (!hasEdge(outside, farDrive) || !farDrive.isActive()) return;
        TestWorldFixtures.require(
            ctx,
            center.getGrid() != farDrive.getGrid() && inside.getGrid() == center.getGrid()
                && outside.getGrid() == farDrive.getGrid()
                && !hasEdge(center, farDrive)
                && !hasEdge(inside, outside),
            "Fiber's two native nodes remain in distinct grids with no bypass connection");
        TestWorldFixtures.require(
            ctx,
            inside.hasFlag(GridFlags.CANNOT_CARRY) && outside.hasFlag(GridFlags.CANNOT_CARRY),
            "Both fiber endpoints disallow carrying channels while the far drive runs on its own grid");
        TestWorldFixtures.require(
            ctx,
            itemAmount(farDrive.getGrid()) == 0 && fluidAmount(farDrive.getGrid()) == 0,
            "Far native item and fluid monitors cannot see the source markers");
        IEnergyGrid farEnergy = farDrive.getGrid()
            .getCache(IEnergyGrid.class);
        double measured = farEnergy.extractAEPower(8, Actionable.MODULATE, PowerMultiplier.ONE);
        TestWorldFixtures.require(
            ctx,
            measured >= 7.999,
            "Far grid consumed " + measured + " AE using only the source behind the fiber");
        if (stage == 2) {
            external = (TileDrive) TestWorldFixtures.reload(ctx.world(), external);
            stage = 3;
        } else {
            host.removePart(FIBER_FACE, false);
            TestWorldFixtures
                .require(ctx, host.getPart(FIBER_FACE) == null, "Native removal clears only the fiber slot");
            stage = 4;
        }
    }

    private void placeCenterAndFiber(TestContext ctx) {
        ItemStack terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        ItemNetworkQuantumTerminal tool = (ItemNetworkQuantumTerminal) terminal.getItem();
        tool.onItemUseFirst(terminal, owner, ctx.world(), AX, Y, AZ, 1, .5f, .5f, .5f);
        TestWorldFixtures
            .require(ctx, ItemNetworkQuantumTerminal.isBound(terminal), "Real terminal bound the powered anchor");
        node = TestWorldFixtures.placeQuantumNode(ctx.world(), X, Y, Z);
        host = (TileCableBus) ctx.world()
            .getTileEntity(X, Y, Z);
        ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, node, owner);
        ItemStack stack = AEApi.instance()
            .definitions()
            .parts()
            .quartzFiber()
            .maybeStack(1)
            .get();
        TestWorldFixtures.require(
            ctx,
            host.addPart(stack, FIBER_FACE, owner) == FIBER_FACE && host.getPart(FIBER_FACE) instanceof PartQuartzFiber,
            "A real native fiber mounts on the quantum host");
        fiber = (PartQuartzFiber) host.getPart(FIBER_FACE);
        local = (TileDrive) place(
            ctx,
            X - 1,
            Z,
            AEApi.instance()
                .definitions()
                .blocks()
                .drive()
                .maybeStack(1)
                .get());
        Item fluidCell = GameRegistry.findItem("ae2fc", "fluid_storage1");
        TestWorldFixtures.require(ctx, fluidCell != null, "The registered GTNH fluid storage cell is available");
        local.setInventorySlotContents(
            0,
            AEApi.instance()
                .definitions()
                .items()
                .cell1k()
                .maybeStack(1)
                .get());
        local.setInventorySlotContents(1, new ItemStack(fluidCell));
    }

    private TileEntity place(TestContext ctx, int x, int z, ItemStack stack) {
        return TestWorldFixtures.aeOwnedBlock(ctx.world(), x, Y, z, stack, owner);
    }

    private boolean hasMarkers(IGrid grid) {
        return itemAmount(grid) == item.getStackSize() && fluidAmount(grid) == fluid.getStackSize();
    }

    private long itemAmount(IGrid grid) {
        IStorageGrid storage = grid.getCache(IStorageGrid.class);
        IAEItemStack stored = storage.getItemInventory()
            .getStorageList()
            .findPrecise(item);
        return stored == null ? 0 : stored.getStackSize();
    }

    private long fluidAmount(IGrid grid) {
        IStorageGrid storage = grid.getCache(IStorageGrid.class);
        IAEFluidStack stored = storage.getFluidInventory()
            .getStorageList()
            .findPrecise(fluid);
        return stored == null ? 0 : stored.getStackSize();
    }

    private static boolean hasEdge(IGridNode first, IGridNode second) {
        if (first == null || second == null) return false;
        for (IGridConnection connection : first.getConnections()) {
            if (connection.getOtherSide(first) == second && second.getConnections()
                .contains(connection)) return true;
        }
        return false;
    }
}
