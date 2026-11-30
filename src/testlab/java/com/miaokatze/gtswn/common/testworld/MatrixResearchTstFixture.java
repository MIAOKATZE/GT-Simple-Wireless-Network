// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static com.miaokatze.gtswn.common.testworld.MatrixResearchManufactureScenario.coverPower;
import static com.miaokatze.gtswn.common.testworld.MatrixResearchManufactureScenario.outputAmount;
import static com.miaokatze.gtswn.common.testworld.MatrixResearchManufactureScenario.require;
import static com.miaokatze.gtswn.common.testworld.MatrixResearchManufactureScenario.sameItem;

import java.util.UUID;

import net.minecraft.item.ItemStack;

import com.gtnewhorizon.structurelib.alignment.constructable.IConstructable;

import cpw.mods.fml.common.Loader;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.VoidingMode;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEExtendedPowerMultiBlockBase;
import gregtech.api.metatileentity.implementations.MTEHatchDataAccess;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;

/** Optional TST 0.8.5 consumer fixture with no production dependency. */
final class MatrixResearchTstFixture {

    private static final String TST = "TwistSpaceTechnology";
    private static final String BASE = "com.Nxer.TwistSpaceTechnology.";
    private static final String CONTROLLER_CLASS = BASE + "common.machine.TST_IntegratedAssemblyMatrix";
    private static final int CONTROLLER_ID = 19079;
    // The shell extends 50 blocks behind the north-facing controller, inside this test's fixture footprint.
    private static final int X = 20, Y = 70, Z = -25;

    private final BaseMetaTileEntity tile;
    private final MTEExtendedPowerMultiBlockBase<?> controller;
    private final MTEHatchOutputBus output;
    private final ItemStack expected;
    private boolean progress;

    private MatrixResearchTstFixture(BaseMetaTileEntity tile, MTEExtendedPowerMultiBlockBase<?> controller,
        MTEHatchOutputBus output, ItemStack expected) {
        this.tile = tile;
        this.controller = controller;
        this.output = output;
        this.expected = expected;
    }

    static boolean loaded() {
        return Loader.isModLoaded(TST);
    }

    static RecipeMap<?> recipeMap() throws ReflectiveOperationException {
        return (RecipeMap<?>) Class.forName(BASE + "common.recipeMap.GTCMRecipe")
            .getField("AssemblyLineWithoutResearchRecipeMap")
            .get(null);
    }

    static MatrixResearchTstFixture start(TestContext ctx, UUID owner, RecipeAssemblyLine nativeRecipe, ItemStack stick)
        throws ReflectiveOperationException {
        var mod = Loader.instance()
            .getIndexedModList()
            .get(TST);
        require(
            ctx,
            mod != null && "0.8.5".equals(mod.getVersion()),
            "The optional consumer is the expected TST 0.8.5");
        var template = GregTechAPI.METATILEENTITIES[CONTROLLER_ID];
        require(
            ctx,
            template != null && template.getClass()
                .getName()
                .equals(CONTROLLER_CLASS),
            "TST registers a real Integrated Assembly Matrix controller");
        BaseMetaTileEntity tile = TestWorldFixtures.machine(ctx.world(), X, Y, Z, template.getStackForm(1), owner);
        tile.disableWorking();
        MTEExtendedPowerMultiBlockBase<?> controller = (MTEExtendedPowerMultiBlockBase<?>) tile.getMetaTileEntity();
        ((IConstructable) controller).construct(ItemList.Tool_DataStick.get(1), false);
        controller.setVoidingMode(VoidingMode.VOID_NONE);
        MTEHatchDataAccess data = (MTEHatchDataAccess) hatch(
            ctx,
            owner,
            controller,
            -3,
            0,
            ItemList.Hatch_DataAccess_EV.get(1)).getMetaTileEntity();
        hatch(ctx, owner, controller, -2, 0, ItemList.Hatch_Nanite.get(1));
        MTEHatchInputBus input = (MTEHatchInputBus) hatch(
            ctx,
            owner,
            controller,
            -1,
            0,
            ItemList.Hatch_Input_Bus_LuV.get(1)).getMetaTileEntity();
        BaseMetaTileEntity outputTile = hatch(ctx, owner, controller, 1, 0, ItemList.Hatch_Output_Bus_LV.get(1));
        outputTile.disableWorking();
        MTEHatchOutputBus output = (MTEHatchOutputBus) outputTile.getMetaTileEntity();
        MTEHatchInput first = (MTEHatchInput) hatch(ctx, owner, controller, 2, 0, ItemList.Hatch_Input_LuV.get(1))
            .getMetaTileEntity();
        MTEHatchInput second = (MTEHatchInput) hatch(ctx, owner, controller, 3, 0, ItemList.Hatch_Input_LuV.get(1))
            .getMetaTileEntity();
        hatch(ctx, owner, controller, -3, -1, ItemList.Hatch_Output_LV.get(1));
        coverPower(hatch(ctx, owner, controller, 3, -1, ItemList.Hatch_Energy_UHV.get(1)));
        require(
            ctx,
            controller.checkStructure(true, tile) && controller.mMachine,
            "TST's real Integrated Assembly Matrix forms");
        data.inventoryHandler.setStackInSlot(0, stick.copy());
        require(
            ctx,
            data.getClass() == MTEHatchDataAccess.class && data.getAssemblyLineRecipes()
                .contains(nativeRecipe),
            "TST's ordinary EV hatch reads the same scanner-generated native research stick");

        RecipeMap<?> map = controller.getRecipeMap();
        require(ctx, map == recipeMap(), "The formed TST controller uses the inspected TST-derived recipe map");
        GTRecipe derived = map.getAllRecipes()
            .stream()
            .filter(
                candidate -> candidate.mOutputs.length == 1 && sameItem(candidate.mOutputs[0], nativeRecipe.mOutput))
            .filter(
                candidate -> candidate.mInputs.length == nativeRecipe.mInputs.length
                    && candidate.mFluidInputs.length == nativeRecipe.mFluidInputs.length)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("TST cannot find a representative matrix output recipe"));
        require(
            ctx,
            derived.mFluidInputs.length == 2,
            "The representative TST recipe uses the two physical input fluids");
        for (int i = 0; i < derived.mInputs.length; i++) {
            // The converter may express a circuit as the pack's virtual wildcard rather than a physical circuit.
            ItemStack ingredient = sameItem(derived.mInputs[i], nativeRecipe.mInputs[i]) ? derived.mInputs[i]
                : nativeRecipe.mInputs[i];
            input.setInventorySlotContents(i, ingredient.copy());
        }
        first.setFillableStack(derived.mFluidInputs[0].copy());
        second.setFillableStack(derived.mFluidInputs[1].copy());
        tile.enableWorking();
        return new MatrixResearchTstFixture(tile, controller, output, nativeRecipe.mOutput.copy());
    }

    private static BaseMetaTileEntity hatch(TestContext ctx, UUID owner, MTEExtendedPowerMultiBlockBase<?> controller,
        int a, int b, ItemStack stack) {
        int[] offset = new int[3];
        controller.getExtendedFacing()
            .getWorldOffset(new int[] { a, b, 0 }, offset);
        return TestWorldFixtures.machine(ctx.world(), X + offset[0], Y + offset[1], Z + offset[2], stack, owner);
    }

    boolean finished(TestContext ctx) {
        progress |= controller.mProgresstime > 0 && controller.lEUt < 0;
        int amount = outputAmount(output, expected);
        if (amount == 0) return false;
        require(
            ctx,
            progress && amount == expected.stackSize,
            "TST consumes the inputs and returns the researched matrix output");
        ctx.event("tst_product", expected.getDisplayName() + " x" + amount);
        tile.disableWorking();
        return true;
    }
}
