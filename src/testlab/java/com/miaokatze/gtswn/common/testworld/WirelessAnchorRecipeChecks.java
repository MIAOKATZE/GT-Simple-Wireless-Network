// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.require;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;

import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.TierEU;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;

/** Inputs, results and counts come from the same GT assembler lookup used by the machine. */
final class WirelessAnchorRecipeChecks {

    private WirelessAnchorRecipeChecks() {}

    static ItemStack blue(int amount) {
        return GTSWNItemList.Wireless_Link_Anchor.get(amount);
    }

    static List<GTRecipe> matches(ItemStack... inputs) {
        return RecipeMaps.assemblerRecipes.findRecipeQuery()
            .items(inputs)
            .voltage(TierEU.LV)
            .findAll()
            .collect(Collectors.toList());
    }

    static GTRecipe unique(TestContext ctx, String sample, ItemStack expected, int ticks, ItemStack... staged) {
        List<GTRecipe> hits = matches(staged);
        require(ctx, hits.size() == 1, sample + " has exactly one LV assembler completion; native hits=" + hits.size());
        GTRecipe recipe = hits.get(0);
        require(
            ctx,
            recipe.mOutputs.length == 1 && recipe.mOutputs[0] != null
                && recipe.mOutputs[0].isItemEqual(expected)
                && recipe.mOutputs[0].stackSize == expected.stackSize
                && recipe.mEUt == 30
                && recipe.mDuration == ticks
                && recipe.mFluidInputs.length == 0,
            sample + " outputs the expected count/variant with 30 EU/t, " + ticks + " ticks and no fluid input");
        return recipe;
    }

    static void rejectOldTerminal(TestContext ctx, String sample, ItemStack base) {
        for (int mode = 0; mode <= 1; mode++) {
            ItemStack terminal = GTSWNItemList.Wireless_Energy_Tap.getWithDamage(1, mode);
            require(
                ctx,
                matches(terminal, base).isEmpty() && base.stackSize == 1 && terminal.stackSize == 1,
                sample + " rejects legacy terminal mode " + mode + " without consuming either stack");
        }
    }

    static void dynamoLookup(TestContext ctx) {
        ItemStack base = ItemList.Hatch_Energy_LV.get(1);
        unique(ctx, "dynamo", GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1), 600, blue(16), base);
        require(ctx, matches(blue(15), base).isEmpty(), "Dynamo rejects 15 blue anchors");
        rejectOldTerminal(ctx, "Dynamo", base);
    }

    static void materials(TestContext ctx, MTEBasicMachine machine) {
        require(
            ctx,
            machine.getRecipeMap() == RecipeMaps.assemblerRecipes,
            "Registered LV assembler uses the native assembler map");
        ItemStack anchor = blue(1);
        require(
            ctx,
            anchor.getItemDamage() == 0 && "gtswn:WirelessLinkAnchor_GTswn".equals(
                GameRegistry.findUniqueIdentifierFor(anchor.getItem())
                    .toString()),
            "Blue anchor uses its registered item and metadata zero");
        plainRecipe(
            ctx,
            machine,
            "wireless_link_anchor",
            blue(1),
            200,
            GTSWNItemList.Quantum_Incorporation_Anchor.get(1),
            GTSWNItemList.Network_Teleport_Anchor.get(1),
            ItemList.Field_Generator_LV.get(1));
        plainRecipe(
            ctx,
            machine,
            "wireless_link_dynamo",
            GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1),
            600,
            blue(16),
            ItemList.Hatch_Energy_LV.get(1));
        dynamoLookup(ctx);
        rejectOnMachine(ctx, machine, "Dynamo one short", blue(15), ItemList.Hatch_Energy_LV.get(1));
        rejectOnMachine(
            ctx,
            machine,
            "Legacy dynamo",
            GTSWNItemList.Wireless_Energy_Tap.get(1),
            ItemList.Hatch_Energy_LV.get(1));
        ItemStack first = blue(7), second = blue(12), hatch = ItemList.Hatch_Energy_LV.get(1);
        runMachine(
            ctx,
            machine,
            "Split dynamo anchors",
            GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1),
            first,
            hatch,
            second);
        require(
            ctx,
            first.stackSize + second.stackSize == 3 && hatch.stackSize == 0,
            "Two slots supplied exactly 16 anchors to one LV energy hatch");
        for (boolean purple : new boolean[] { true, false }) {
            ItemStack expected = (purple ? GTSWNItemList.Quantum_Incorporation_Anchor
                : GTSWNItemList.Network_Teleport_Anchor).get(16);
            plainRecipe(
                ctx,
                machine,
                purple ? "legacy_quantum_anchor" : "legacy_teleport_anchor",
                expected,
                200,
                ItemList.Circuit_Board_Coated_Basic.get(1),
                ItemList.Emitter_LV.get(1),
                ItemList.Sensor_LV.get(1),
                GTOreDictUnificator.get(OrePrefixes.plate, purple ? Materials.Steel : Materials.PulsatingIron, 2),
                new ItemStack(Items.ender_pearl),
                GTOreDictUnificator.get(OrePrefixes.wireFine, Materials.Copper, 4));
        }
    }

    private static void plainRecipe(TestContext ctx, MTEBasicMachine machine, String key, ItemStack output, int ticks,
        ItemStack... inputs) {
        GTRecipe nominal = unique(ctx, key, output, ticks, inputs);
        ItemStack[] stocked = fullStockAndRecord(ctx, key, nominal);
        int[] before = Arrays.stream(stocked)
            .mapToInt(item -> item.stackSize)
            .toArray();
        if ("wireless_link_anchor".equals(key)) {
            for (int i = 0; i < inputs.length; i++) {
                ItemStack[] missing = inputs.clone();
                missing[i] = null;
                require(ctx, matches(missing).isEmpty(), key + " missing ingredient " + i + " produced no recipe");
            }
        }
        runMachine(ctx, machine, key, output, stocked);
        for (int i = 0; i < inputs.length; i++) require(
            ctx,
            stocked[i].stackSize == before[i] - inputs[i].stackSize,
            key + " deducted exactly " + inputs[i].stackSize + " from slot " + i);
    }

    static ItemStack runMachine(TestContext ctx, MTEBasicMachine machine, String sample, ItemStack output,
        ItemStack... inputs) {
        int code = start(machine, inputs);
        ItemStack actual = machine.mOutputItems[0];
        require(
            ctx,
            code == 2 && actual != null && actual.isItemEqual(output) && actual.stackSize == output.stackSize,
            sample + " real LV assembler started and returned the exact output, result=" + code);
        return actual;
    }

    static void rejectOnMachine(TestContext ctx, MTEBasicMachine machine, String sample, ItemStack... inputs) {
        int[] amounts = Arrays.stream(inputs)
            .mapToInt(stack -> stack.stackSize)
            .toArray();
        int code = start(machine, inputs);
        require(
            ctx,
            code == 0 && machine.mOutputItems[0] == null,
            sample + " was rejected by the real LV assembler, result=" + code);
        for (int i = 0; i < inputs.length; i++) {
            require(ctx, inputs[i].stackSize == amounts[i], sample + " retained the complete input in slot " + i);
        }
    }

    private static int start(MTEBasicMachine machine, ItemStack[] inputs) {
        Arrays.fill(machine.mInventory, machine.getInputSlot(), machine.getInputSlot() + machine.mInputSlotCount, null);
        Arrays.fill(machine.mOutputItems, null);
        for (int i = 0; i < inputs.length; i++) machine.mInventory[machine.getInputSlot() + i] = inputs[i];
        return machine.checkRecipe();
    }

    static ItemStack[] fullStockAndRecord(TestContext ctx, String key, GTRecipe recipe) {
        ItemStack[] stocked = new ItemStack[recipe.mInputs.length];
        JsonArray counts = new JsonArray();
        for (int i = 0; i < stocked.length; i++) {
            stocked[i] = recipe.mInputs[i].copy();
            stocked[i].stackSize = Math.max(stocked[i].stackSize, stocked[i].getMaxStackSize());
            counts.add(new JsonPrimitive(stocked[i].stackSize));
        }
        unique(ctx, key + " full stock", recipe.mOutputs[0], recipe.mDuration, stocked);
        JsonObject row = new JsonObject();
        row.addProperty("key", key);
        row.addProperty("recipeMap", RecipeMaps.assemblerRecipes.unlocalizedName);
        row.add("machine", stack(ItemList.Machine_LV_Assembler.get(1)));
        row.addProperty("durationTicks", recipe.mDuration);
        row.addProperty("euPerTick", recipe.mEUt);
        row.addProperty("nativeMatches", 1);
        row.addProperty("stockedNativeMatches", 1);
        row.add("stockedInputCounts", counts);
        JsonArray inputs = new JsonArray();
        for (ItemStack input : recipe.mInputs) inputs.add(stack(input));
        row.add("inputs", inputs);
        row.add("output", stack(recipe.mOutputs[0]));
        ctx.event("wireless_assembler_recipe", row.toString());
        return stocked;
    }

    private static JsonObject stack(ItemStack item) {
        JsonObject value = new JsonObject();
        value.addProperty(
            "registry",
            GameRegistry.findUniqueIdentifierFor(item.getItem())
                .toString());
        value.addProperty("metadata", item.getItemDamage());
        value.addProperty("count", item.stackSize);
        value.addProperty("name", item.getDisplayName());
        value.addProperty("translationKey", item.getUnlocalizedName());
        return value;
    }
}
