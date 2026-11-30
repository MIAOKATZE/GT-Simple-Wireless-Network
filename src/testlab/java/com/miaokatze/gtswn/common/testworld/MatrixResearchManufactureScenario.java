// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.Collection;
import java.util.Collections;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;

import gregtech.api.GregTechAPI;
import gregtech.api.covers.CoverRegistry;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.VoidingMode;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchDataAccess;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.util.AssemblyLineUtils;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;
import gregtech.common.tileentities.machines.basic.MTEScanner;
import gregtech.common.tileentities.machines.multi.MTEAssemblyLine;

/** Scans and manufactures an installed matrix recipe through normal GT machine ticks. */
final class MatrixResearchManufactureScenario implements TestScenario {

    static final GTSWNItemList PRODUCT = GTSWNItemList.Matrix_Grouped_Item_Input_ME;
    private static final int X = -4, Y = 69, Z = 12;
    private static final int AUTHORIZATION_CHECK_TICKS = 180;

    private enum Phase {
        SCANNING,
        NO_DATA,
        BLANK_DATA,
        MANUFACTURING,
        TST_MANUFACTURING
    }

    private Phase phase;
    private long phaseTick;
    private RecipeAssemblyLine recipe;
    private BaseMetaTileEntity scannerTile, lineTile;
    private MTEScanner scanner;
    private MTEAssemblyLine line;
    private MTEHatchDataAccess dataHatch;
    private MTEHatchOutputBus outputBus;
    private ItemStack stick;
    private UUID owner;
    private boolean scannerProgress, manufacturingProgress;
    private MatrixResearchTstFixture tst;

    @Override
    public String id() {
        return "matrix_research.native_manufacture";
    }

    @Override
    public String description() {
        return "Real scanner flash, ordinary EV data access and native matrix warehouse manufacture";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 2800;
    }

    @Override
    public void start(TestContext ctx) {
        MatrixResearchStartupProbe.verifyRequired(ctx);
        Collection<RecipeAssemblyLine> indexed = AssemblyLineUtils.findALRecipeByOutput(PRODUCT.get(1));
        require(ctx, indexed.size() == 1, "The target matrix warehouse has one registered native recipe");
        recipe = indexed.iterator()
            .next();
        owner = TestWorldFixtures.owner("matrix-research-manufacture");
        scannerProgress = manufacturingProgress = false;
        lineTile = null;
        line = null;
        tst = null;
        stick = null;
        scannerTile = TestWorldFixtures.machine(ctx.world(), -16, Y, 13, ItemList.ScannerZPM.get(1), owner);
        scanner = (MTEScanner) scannerTile.getMetaTileEntity();
        coverPower(scannerTile);
        ItemStack blank = ItemList.Tool_DataStick.get(1);
        require(
            ctx,
            AssemblyLineUtils.findALRecipeFromDataStick(blank)
                .isEmpty(),
            "Scanner input is a blank data stick");
        scanner.setInventorySlotContents(scanner.getInputSlot(), recipe.mResearchItem.copy());
        scanner.setInventorySlotContents(scanner.getSpecialSlotIndex(), blank);
        scannerTile.enableWorking();
        transition(ctx, Phase.SCANNING);
    }

    @Override
    public void tick(TestContext ctx) throws ReflectiveOperationException {
        switch (phase) {
            case SCANNING -> awaitScanner(ctx);
            case NO_DATA, BLANK_DATA -> checkUnauthorized(ctx);
            case MANUFACTURING -> awaitNativeProduct(ctx);
            case TST_MANUFACTURING -> {
                if (tst.finished(ctx)) ctx.pass("Native scanner flash produced the matrix warehouse on GT and TST");
            }
        }
    }

    private void awaitScanner(TestContext ctx) {
        scannerProgress |= scanner.mProgresstime > 0 && scanner.mEUt > 0;
        ItemStack produced = scanner.getStackInSlot(scanner.getOutputSlot());
        if (produced == null) return;
        require(ctx, scannerProgress, "The physical ZPM scanner consumed power and advanced through real world ticks");
        require(
            ctx,
            scanner.getStackInSlot(scanner.getInputSlot()) == null
                && scanner.getStackInSlot(scanner.getSpecialSlotIndex()) == null,
            "The scanner consumed the supplied research item and blank stick");
        stick = ItemStack.loadItemStackFromNBT(produced.writeToNBT(new NBTTagCompound()));
        require(
            ctx,
            AssemblyLineUtils.findALRecipeFromDataStick(stick)
                .contains(recipe),
            "The actual scanner output survives native NBT serialization and resolves the installed matrix recipe");
        ctx.event(
            "scanner_output",
            stick.writeToNBT(new NBTTagCompound())
                .toString());
        scannerTile.disableWorking();
        buildNativeLine(ctx);
        lineTile.enableWorking();
        transition(ctx, Phase.NO_DATA);
    }

    private void checkUnauthorized(TestContext ctx) {
        if (ctx.tick() - phaseTick < AUTHORIZATION_CHECK_TICKS) return;
        String state = phase == Phase.NO_DATA ? "Missing stick" : "Blank stick";
        require(
            ctx,
            line.getCheckRecipeResult() == CheckRecipeResultRegistry.NO_DATA_STICKS && line.mMaxProgresstime == 0
                && outputAmount(outputBus, recipe.mOutput) == 0
                && retainsIngredients(),
            state + " is rejected by the formed line and leaves all items and fluids in their input hatches; result="
                + line.getCheckRecipeResult()
                    .getID());
        if (phase == Phase.NO_DATA) {
            dataHatch.inventoryHandler.setStackInSlot(0, ItemList.Tool_DataStick.get(1));
            transition(ctx, Phase.BLANK_DATA);
            return;
        }
        dataHatch.inventoryHandler.setStackInSlot(0, stick.copy());
        require(
            ctx,
            dataHatch.getAssemblyLineRecipes()
                .contains(recipe),
            "The ordinary EV hatch authorizes the scanner-generated research");
        transition(ctx, Phase.MANUFACTURING);
    }

    private void awaitNativeProduct(TestContext ctx) throws ReflectiveOperationException {
        manufacturingProgress |= line.mProgresstime > 0 && line.lEUt < 0;
        int amount = outputAmount(outputBus, recipe.mOutput);
        if (amount == 0) return;
        require(
            ctx,
            manufacturingProgress && amount == recipe.mOutput.stackSize,
            "The native line ran and returned one exact recipe output");
        require(
            ctx,
            line.mInputBusses.stream()
                .allMatch(bus -> bus.getStackInSlot(0) == null)
                && line.mInputHatches.stream()
                    .allMatch(hatch -> hatch.getFillableStack() == null || hatch.getFillableStack().amount == 0),
            "The natural native run consumed every seeded item and fluid position");
        ctx.event(
            "native_product",
            recipe.mOutput.writeToNBT(new NBTTagCompound())
                .toString());
        lineTile.disableWorking();
        if (!MatrixResearchTstFixture.loaded()) {
            ctx.pass("Native scanner flash authorized ordinary-hatch manufacture on a formed GT Assembly Line");
            return;
        }
        tst = MatrixResearchTstFixture.start(ctx, owner, recipe, stick);
        transition(ctx, Phase.TST_MANUFACTURING);
    }

    private boolean retainsIngredients() {
        for (int i = 0; i < recipe.mInputs.length; i++) {
            if (!ItemStack.areItemStacksEqual(
                line.mInputBusses.get(i)
                    .getStackInSlot(0),
                recipe.mInputs[i])) return false;
        }
        for (int i = 0; i < recipe.mFluidInputs.length; i++) {
            FluidStack stored = line.mInputHatches.get(i)
                .getFillableStack();
            FluidStack expected = recipe.mFluidInputs[i];
            if (stored == null || !stored.isFluidEqual(expected) || stored.amount != expected.amount) return false;
        }
        return true;
    }

    private void buildNativeLine(TestContext ctx) {
        lineTile = TestWorldFixtures.machine(ctx.world(), X, Y, Z, ItemList.Machine_Multi_Assemblyline.get(1), owner);
        lineTile.disableWorking();
        line = (MTEAssemblyLine) lineTile.getMetaTileEntity();
        line.setVoidingMode(VoidingMode.VOID_NONE);
        int last = recipe.mInputs.length - 1;
        for (int i = 0; i <= last; i++) {
            block(ctx, i, -1, 1, GregTechAPI.sBlockCasings2, 0);
            if (i != 0) block(ctx, i, 0, 0, GregTechAPI.sBlockCasings3, 10);
            block(ctx, i, 0, 1, GregTechAPI.sBlockCasings2, 9);
            block(ctx, i, 0, 2, GregTechAPI.sBlockCasings3, 10);
            block(ctx, i, 1, 0, Blocks.glass, 0);
            block(ctx, i, 1, 1, GregTechAPI.sBlockCasings2, 5);
            block(ctx, i, 1, 2, Blocks.glass, 0);
            block(ctx, i, 2, 0, GregTechAPI.sBlockCasings2, 0);
            block(ctx, i, 2, 2, GregTechAPI.sBlockCasings2, 0);
            machine(ctx, i, 2, 1, ItemList.Hatch_Input_Bus_LuV.get(1), ForgeDirection.DOWN);
        }
        for (int i = 0; i < recipe.mFluidInputs.length; i++)
            machine(ctx, i, 2, 0, ItemList.Hatch_Input_LuV.get(1), ForgeDirection.DOWN);
        BaseMetaTileEntity outputTile = machine(
            ctx,
            last,
            2,
            0,
            ItemList.Hatch_Output_Bus_LV.get(1),
            ForgeDirection.DOWN);
        outputTile.disableWorking();
        outputBus = (MTEHatchOutputBus) outputTile.getMetaTileEntity();
        machine(ctx, 0, 2, 2, ItemList.Hatch_Maintenance.get(1), ForgeDirection.DOWN);
        dataHatch = (MTEHatchDataAccess) machine(
            ctx,
            1,
            0,
            2,
            ItemList.Hatch_DataAccess_EV.get(1),
            ForgeDirection.NORTH).getMetaTileEntity();
        coverPower(machine(ctx, 0, -1, 1, ItemList.Hatch_Energy_UHV.get(1), ForgeDirection.UP));
        line.mWrench = line.mScrewdriver = line.mSoftMallet = line.mHardHammer = line.mSolderingTool = line.mCrowbar = true;
        line.mEfficiency = 10000;
        require(
            ctx,
            line.checkStructure(true, lineTile) && line.mMachine
                && line.mInputBusses.size() == recipe.mInputs.length
                && line.mInputHatches.size() == recipe.mFluidInputs.length
                && line.mDataAccessHatches.equals(Collections.singletonList(dataHatch))
                && dataHatch.getClass() == MTEHatchDataAccess.class,
            "The native structure naturally forms with exact item/fluid positions and one ordinary EV data hatch");
        for (int i = 0; i < recipe.mInputs.length; i++) line.mInputBusses.get(i)
            .setInventorySlotContents(0, recipe.mInputs[i].copy());
        for (int i = 0; i < recipe.mFluidInputs.length; i++) {
            MTEHatchInput hatch = line.mInputHatches.get(i);
            hatch.setFillableStack(recipe.mFluidInputs[i].copy());
        }
    }

    private BaseMetaTileEntity machine(TestContext ctx, int a, int b, int c, ItemStack item, ForgeDirection facing) {
        int[] p = position(a, b, c);
        BaseMetaTileEntity tile = TestWorldFixtures.machine(ctx.world(), p[0], p[1], p[2], item, owner);
        tile.setFrontFacing(facing);
        return tile;
    }

    private void block(TestContext ctx, int a, int b, int c, Block block, int metadata) {
        int[] p = position(a, b, c);
        TestWorldFixtures.place(ctx.world(), p[0], p[1], p[2], block, metadata);
    }

    private int[] position(int a, int b, int c) {
        int[] offset = new int[3];
        line.getExtendedFacing()
            .getWorldOffset(new int[] { a, b, c }, offset);
        return new int[] { X + offset[0], Y + offset[1], Z + offset[2] };
    }

    private void transition(TestContext ctx, Phase next) {
        phase = next;
        phaseTick = ctx.tick();
        ctx.event("phase", next.name());
    }

    static void coverPower(BaseMetaTileEntity tile) {
        tile.attachCover(
            CoverRegistry.buildCover(ItemList.Cover_Wireless_Energy_Debug.get(1), ForgeDirection.UP, tile));
    }

    static int outputAmount(MTEHatchOutputBus output, ItemStack expected) {
        int total = 0;
        for (ItemStack actual : output.getRealInventory()) {
            if (actual != null && sameItem(actual, expected)) total += actual.stackSize;
        }
        return total;
    }

    static boolean sameItem(ItemStack actual, ItemStack expected) {
        return actual.isItemEqual(expected) && ItemStack.areItemStackTagsEqual(actual, expected);
    }

    static void require(TestContext ctx, boolean condition, String message) {
        TestWorldFixtures.require(ctx, condition, message);
    }
}
