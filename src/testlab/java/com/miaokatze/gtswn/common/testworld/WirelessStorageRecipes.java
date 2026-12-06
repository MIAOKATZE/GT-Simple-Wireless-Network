// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.require;
import static com.miaokatze.gtswn.common.testworld.WirelessAnchorRecipeChecks.blue;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageFixtures.original;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageFixtures.wireless;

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
    private static final String[] KEYS = { "wireless_link_energy_cell", "wireless_link_dense_energy_cell",
        "wireless_link_capacitor_bank", "wireless_link_vibrant_capacitor_bank" };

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
        WirelessAnchorRecipeChecks.materials(ctx, machine);
        for (int type : WirelessStorageFixtures.TYPES) {
            checkQuantity(ctx, machine, type);
            checkCharge(ctx, machine, type);
            parallel(ctx, type);
            if (type == 0 || type == 3) namedAnchorLock(ctx, type);
            if (type >= 2) occupiedBank(ctx, machine, type);
        }
        for (ItemStack other : new ItemStack[] { AEApi.instance()
            .definitions()
            .blocks()
            .energyCellCreative()
            .maybeStack(1)
            .get(), BlockItemCapBank.createItemStackWithPower(1, 0), BlockItemCapBank.createItemStackWithPower(0, 0) })
            TestWorldFixtures.require(
                ctx,
                WirelessAnchorRecipeChecks.matches(blue(32), other)
                    .isEmpty(),
                "Original out-of-scope tier has no link recipe: " + other);
    }

    private static int cost(int type) {
        return type == 0 || type == 2 ? 8 : 32;
    }

    private static void checkQuantity(TestContext ctx, MTEBasicMachine machine, int type) {
        String key = KEYS[type];
        int cost = cost(type);
        ItemStack empty = original(type, 0);
        GTRecipe nominal = WirelessAnchorRecipeChecks.unique(ctx, key, wireless(type), 600, blue(cost), empty);
        require(
            ctx,
            nominal.mInputs.length == 2 && nominal.mInputs[0].isItemEqual(blue(1))
                && nominal.mInputs[0].stackSize == cost
                && nominal.mInputs[1].isItemEqual(empty)
                && nominal.mInputs[1].stackSize == 1
                && !nominal.mCanBeBuffered,
            key + " binds " + cost + " blue anchors and one exact original");
        WirelessAnchorRecipeChecks.fullStockAndRecord(ctx, key, nominal);
        WirelessAnchorRecipeChecks.rejectOldTerminal(ctx, key, empty);
        WirelessAnchorRecipeChecks
            .rejectOnMachine(ctx, machine, key + " legacy terminal", GTSWNItemList.Wireless_Energy_Tap.get(1), empty);
        ItemStack[] shortInputs = { blue(1), empty, blue(cost - 2) };
        require(
            ctx,
            WirelessAnchorRecipeChecks.matches(shortInputs)
                .isEmpty(),
            key + " has zero native matches one anchor short");
        WirelessAnchorRecipeChecks.rejectOnMachine(ctx, machine, key + " one anchor short across slots", shortInputs);
    }

    private static void checkCharge(TestContext ctx, MTEBasicMachine machine, int type) {
        String key = KEYS[type];
        int cost = cost(type);
        for (int order = 0; order < 2; order++) {
            int charge = 1823 + 221 * order + type;
            ItemStack source = original(type, charge);
            source.getTagCompound()
                .setString("GTSWNTestForeignOwner", "original-holder");
            ItemStack first = blue(order == 0 ? 1 : cost - 3).setStackDisplayName("North");
            ItemStack second = order == 0 ? blue(cost + 1) : blue(6).setStackDisplayName("South");
            int remaining = first.stackSize + second.stackSize - cost;
            ItemStack[] staged = order == 0 ? new ItemStack[] { first, source, second }
                : new ItemStack[] { source, second, first };
            GTRecipe recipe = WirelessAnchorRecipeChecks
                .unique(ctx, key + " charged stock " + order, wireless(type), 600, staged);
            require(
                ctx,
                matches(recipe, type, charge) && !recipe.mCanBeBuffered,
                key + " binds the selected " + charge + " units");
            ItemStack actual = WirelessAnchorRecipeChecks.runMachine(ctx, machine, key, wireless(type), staged);
            require(
                ctx,
                first.stackSize + second.stackSize == remaining && source.stackSize == 0
                    && WirelessStorageFixtures.itemEnergy(actual) == charge
                    && (!actual.hasTagCompound() || !actual.getTagCompound()
                        .hasKey("GTSWNTestForeignOwner")),
                key + " consumed "
                    + cost
                    + " anchors from named/ordinary or differently named slots and transferred exactly "
                    + charge
                    + " units without foreign NBT");
        }
    }

    private static void occupiedBank(TestContext ctx, MTEBasicMachine machine, int type) {
        String key = KEYS[type];
        int cost = cost(type);
        ItemStack loaded = original(type, 47);
        NBTTagCompound occupied = new ItemStack(Items.redstone).writeToNBT(new NBTTagCompound());
        occupied.setByte("Slot", (byte) 3);
        NBTTagList slots = new NBTTagList();
        slots.appendTag(occupied);
        loaded.getTagCompound()
            .setTag("Items", slots);
        ItemStack anchors = blue(2 * cost);
        require(
            ctx,
            WirelessAnchorRecipeChecks.matches(anchors, loaded)
                .isEmpty(),
            key + " rejects a nonempty native charging slot");
        WirelessAnchorRecipeChecks.rejectOnMachine(ctx, machine, key + " occupied", anchors, loaded);
        ItemStack cleared = original(type, 53);
        ItemStack actual = WirelessAnchorRecipeChecks
            .runMachine(ctx, machine, key + " occupied and clear", wireless(type), loaded, anchors, cleared);
        require(
            ctx,
            WirelessStorageFixtures.itemEnergy(actual) == 53 && cleared.stackSize == 0
                && loaded.stackSize == 1
                && loaded.getTagCompound()
                    .getTagList("Items", 10)
                    .tagCount() == 1
                && anchors.stackSize == cost,
            key + " selected the empty-slot bank and preserved the occupied bank, its inventory, and the other anchors");
        loaded.getTagCompound()
            .removeTag("Items");
        require(
            ctx,
            matches(find(anchors, loaded), type, 47),
            key + " converts the original 47 RF bank after clearing its slots");
    }

    private static void parallel(TestContext ctx, int type) {
        int cost = cost(type);
        for (int reverse = 0; reverse <= 1; reverse++) {
            ItemStack charged = original(type, 455), empty = original(type, 0);
            ItemStack firstAnchors = blue(cost - 1), lastAnchors = blue(cost + 1);
            ItemStack[] inputs = { firstAnchors, reverse == 0 ? charged : empty, lastAnchors,
                reverse == 0 ? empty : charged };
            GTRecipe first = find(inputs);
            int selected = first == null ? -1 : (int) WirelessStorageFixtures.itemEnergy(first.mOutputs[0]);
            require(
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
            require(
                ctx,
                firstAnchors.stackSize + lastAnchors.stackSize == cost && leftover.stackSize == 1
                    && empty.stackSize + charged.stackSize == 1
                    && locked.checkRecipeInputs(false, 1, inputs, NO_FLUID) == 0
                    && matches(find(inputs), type, 455 - selected),
                "Actual deducted NBT, remaining source and locked input cost agree in slot order " + reverse);
            ItemStack repeated = original(type, selected);
            repeated.stackSize = 2;
            ItemStack[] same = { blue(cost - 1), repeated, blue(cost + 1) };
            require(
                ctx,
                first.maxParallelCalculatedByInputs(2, NO_FLUID, same) == 2
                    && locked.checkRecipeInputs(true, 2, same, NO_FLUID) == 2
                    && repeated.stackSize == 0
                    && same[0].stackSize == 0
                    && same[2].stackSize == 0,
                KEYS[type] + " native recipe lock consumes two equivalent originals and " + (2 * cost) + " anchors");
            ItemStack two = original(type, selected);
            two.stackSize = 2;
            ItemStack[] oneShort = { blue(cost - 1), two, blue(cost) };
            require(
                ctx,
                (int) first.maxParallelCalculatedByInputs(2, NO_FLUID, oneShort) == 1
                    && locked.checkRecipeInputs(true, 2, oneShort, NO_FLUID) == 1
                    && two.stackSize == 1
                    && oneShort[0].stackSize + oneShort[2].stackSize == cost - 1,
                KEYS[type]
                    + " one anchor short of a second operation consumes a single batch both by parallel count and lock");
        }
    }

    private static void namedAnchorLock(TestContext ctx, int type) {
        int cost = cost(type);
        ItemStack charged = original(type, 755);
        ItemStack[] mixed = { blue(1).setStackDisplayName("West"), charged, blue(cost - 3),
            blue(2).setStackDisplayName("East") };
        ItemStack[] repeated = new ItemStack[mixed.length];
        for (int i = 0; i < mixed.length; i++) {
            repeated[i] = mixed[i].copy();
            repeated[i].stackSize *= 2;
        }
        GTRecipe recipe = WirelessAnchorRecipeChecks
            .unique(ctx, KEYS[type] + " mixed-name cost", wireless(type), 600, mixed);
        require(ctx, matches(recipe, type, 755), KEYS[type] + " binds the charged original beside three anchor slots");
        SingleRecipeCheck.Builder lock = SingleRecipeCheck.builder(RecipeMaps.assemblerRecipes)
            .setRecipe(recipe)
            .setBefore(mixed, NO_FLUID);
        recipe.consumeInput(1, NO_FLUID, mixed);
        SingleRecipeCheck locked = lock.setAfter(mixed, NO_FLUID)
            .build();
        SingleRecipeCheck reloaded = SingleRecipeCheck.tryLoad(RecipeMaps.assemblerRecipes, locked.writeToNBT());
        require(
            ctx,
            reloaded != null,
            KEYS[type] + " native GT lock restored the charged recipe and its mixed anchor costs from NBT");
        require(
            ctx,
            mixed[0].stackSize == 0 && mixed[1].stackSize == 0 && mixed[2].stackSize == 0 && mixed[3].stackSize == 0,
            KEYS[type] + " took the exact mixed-name total of " + cost + " and one original");
        ItemStack sameCharge = repeated[1];
        repeated[1] = original(type, 756);
        require(
            ctx,
            reloaded.checkRecipeInputs(false, 1, repeated, NO_FLUID) == 0,
            KEYS[type] + " lock rejects an original differing only by one energy unit while every anchor matches");
        repeated[1] = sameCharge;
        require(
            ctx,
            recipe.maxParallelCalculatedByInputs(2, NO_FLUID, repeated) == 2
                && reloaded.checkRecipeInputs(true, 2, repeated, NO_FLUID) == 2
                && repeated[0].stackSize == 0
                && repeated[1].stackSize == 0
                && repeated[2].stackSize == 0
                && repeated[3].stackSize == 0,
            KEYS[type] + " lock replay consumed two 755-unit originals and exactly "
                + (2 * cost)
                + " mixed-name anchors");
    }

    static GTRecipe conversion(int type, ItemStack source) {
        GTRecipe recipe = find(blue(cost(type)), source);
        if (recipe == null) throw new IllegalStateException(
            "No LV assembler conversion for " + source + " using " + cost(type) + " blue anchors");
        return recipe;
    }

    private static GTRecipe find(ItemStack... inputs) {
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
