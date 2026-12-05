// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.Arrays;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;

import appeng.api.AEApi;
import crazypants.enderio.machine.capbank.BlockItemCapBank;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.TierEU;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.util.GTRecipe;

final class WirelessStorageRecipes {

    private static final FluidStack[] NO_FLUID = {};

    private WirelessStorageRecipes() {}

    static void test(TestContext ctx) {
        MTEBasicMachine machine = (MTEBasicMachine) TestWorldFixtures
            .machine(
                ctx.world(),
                -21,
                75,
                -20,
                ItemList.Machine_LV_Assembler.get(1),
                TestWorldFixtures.owner(ctx.runId()))
            .getMetaTileEntity();
        for (int type : WirelessStorageFixtures.TYPES) {
            for (int mode = 0; mode <= 1; mode++) {
                int charge = 1823 + 221 * mode + type;
                ItemStack source = WirelessStorageFixtures.original(type, charge);
                source.getTagCompound()
                    .setString("GTSWNTestForeignOwner", "original-holder");
                GTRecipe recipe = find(terminal(mode, 1), source);
                TestWorldFixtures.require(
                    ctx,
                    recipe != null && recipe.mDuration == 600
                        && recipe.mEUt == TierEU.RECIPE_LV
                        && matches(recipe, type, charge)
                        && !recipe.mCanBeBuffered,
                    "LV assembler lookup type=" + type
                        + " mode="
                        + mode
                        + " returns exactly "
                        + charge
                        + " native units in an unbuffered 600-tick recipe");
                ItemStack output = recipe.mOutputs[0];
                TestWorldFixtures.require(
                    ctx,
                    !output.hasTagCompound() || !output.getTagCompound()
                        .hasKey("GTSWNTestForeignOwner"),
                    "Foreign input NBT is absent from the result");
                machine.mInventory[machine.getInputSlot() + mode] = source;
                machine.mInventory[machine.getInputSlot() + 1 - mode] = terminal(mode, 1);
                int accepted = machine.checkRecipe();
                TestWorldFixtures.require(
                    ctx,
                    accepted == 2 && WirelessStorageFixtures.itemEnergy(machine.mOutputItems[0]) == charge
                        && source.stackSize == 0,
                    "Real LV assembler consumed the designated source and selected its charge");
                Arrays.fill(machine.mOutputItems, null);
            }
            parallel(ctx, type);
            if (type >= 2) {
                ItemStack loaded = WirelessStorageFixtures.original(type, 47);
                NBTTagList slots = new NBTTagList();
                NBTTagCompound occupied = new ItemStack(Items.redstone).writeToNBT(new NBTTagCompound());
                occupied.setByte("Slot", (byte) 3);
                slots.appendTag(occupied);
                loaded.getTagCompound()
                    .setTag("Items", slots);
                ItemStack tap = terminal(0, 1);
                TestWorldFixtures.require(
                    ctx,
                    find(tap, loaded) == null && tap.stackSize == 1 && loaded.stackSize == 1,
                    "An occupied native charging slot rejects both ingredients intact, type=" + type);
                loaded.getTagCompound()
                    .removeTag("Items");
                TestWorldFixtures.require(
                    ctx,
                    matches(find(tap, loaded), type, 47),
                    "Emptying the original slots permits conversion");
            }
        }
        for (ItemStack other : new ItemStack[] { AEApi.instance()
            .definitions()
            .blocks()
            .energyCellCreative()
            .maybeStack(1)
            .get(), BlockItemCapBank.createItemStackWithPower(1, 0), BlockItemCapBank.createItemStackWithPower(0, 0) })
            TestWorldFixtures.require(
                ctx,
                find(terminal(0, 1), other) == null,
                "Original out-of-scope tier has no link recipe: " + other);
    }

    private static void parallel(TestContext ctx, int type) {
        for (int reverse = 0; reverse <= 1; reverse++) {
            ItemStack charged = WirelessStorageFixtures.original(type, 455);
            ItemStack empty = WirelessStorageFixtures.original(type, 0);
            ItemStack[] inputs = { terminal(reverse, 2), reverse == 0 ? charged : empty,
                reverse == 0 ? empty : charged };
            GTRecipe first = find(inputs);
            int selected = first == null ? -1 : (int) WirelessStorageFixtures.itemEnergy(first.mOutputs[0]);
            TestWorldFixtures.require(
                ctx,
                (selected == 0 || selected == 455) && first.maxParallelCalculatedByInputs(2, NO_FLUID, inputs) == 1,
                "Different source energy limits a mixed two-source batch to exactly one");
            SingleRecipeCheck.Builder lock = SingleRecipeCheck.builder(RecipeMaps.assemblerRecipes)
                .setRecipe(first)
                .setBefore(inputs, NO_FLUID);
            first.consumeInput(1, NO_FLUID, inputs);
            SingleRecipeCheck locked = lock.setAfter(inputs, NO_FLUID)
                .build();
            ItemStack leftover = selected == 0 ? charged : empty;
            TestWorldFixtures.require(
                ctx,
                inputs[0].stackSize == 1 && leftover.stackSize == 1
                    && locked.checkRecipeInputs(false, 1, new ItemStack[] { inputs[0], leftover }, NO_FLUID) == 0
                    && matches(find(inputs[0], leftover), type, 455 - selected),
                "Actual deducted NBT, remaining source and locked input cost agree in slot order " + reverse);
            ItemStack repeated = WirelessStorageFixtures.original(type, selected);
            repeated.stackSize = 2;
            ItemStack[] same = { terminal(reverse, 2), repeated };
            TestWorldFixtures.require(
                ctx,
                locked.checkRecipeInputs(true, 2, same, NO_FLUID) == 2 && repeated.stackSize == 0
                    && same[0].stackSize == 0,
                "GT recipe lock consumes two equivalent sources and two terminals");
        }
    }

    static ItemStack terminal(int mode, int count) {
        return GTSWNItemList.Wireless_Energy_Tap.getWithDamage(count, mode);
    }

    static GTRecipe find(ItemStack... inputs) {
        return RecipeMaps.assemblerRecipes.findRecipeQuery()
            .items(inputs)
            .voltage(TierEU.LV)
            .find();
    }

    private static boolean matches(GTRecipe recipe, int type, int energy) {
        return recipe != null && recipe.mOutputs.length == 1
            && recipe.mOutputs[0] != null
            && recipe.mOutputs[0].stackSize == 1
            && recipe.mOutputs[0].isItemEqual(WirelessStorageFixtures.wireless(type))
            && WirelessStorageFixtures.itemEnergy(recipe.mOutputs[0]) == energy;
    }
}
