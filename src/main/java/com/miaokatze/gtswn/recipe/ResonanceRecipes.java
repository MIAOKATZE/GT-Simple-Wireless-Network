// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.recipe;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;

import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTOreDictUnificator;

final class ResonanceRecipes {

    private ResonanceRecipes() {}

    private static ItemStack part(OrePrefixes prefix, Materials material, int amount) {
        return GTOreDictUnificator.get(prefix, material, amount);
    }

    private static void assemble(ItemStack product, int seconds, FluidStack solder, ItemStack... parts) {
        GTValues.RA.stdBuilder()
            .itemInputs(parts)
            .fluidInputs(solder)
            .itemOutputs(product)
            .duration(seconds * 20)
            .eut(30)
            .addTo(RecipeMaps.assemblerRecipes);
    }

    static void register() {
        assemble(
            GTSWNItemList.Resonance_Frame.get(8),
            10,
            Materials.Tin.getMolten(144),
            part(OrePrefixes.plate, Materials.BlackSteel, 4),
            part(OrePrefixes.stickLong, Materials.BlackSteel, 2),
            part(OrePrefixes.screw, Materials.BlackSteel, 8));
        assemble(
            GTSWNItemList.Resonance_Shell.get(8),
            10,
            Materials.Rubber.getMolten(144),
            part(OrePrefixes.plate, Materials.NetherQuartz, 4),
            part(OrePrefixes.plate, Materials.BlackSteel, 2),
            part(OrePrefixes.foil, Materials.BlackSteel, 8),
            part(OrePrefixes.plate, Materials.Obsidian, 2));
        assemble(
            GTSWNItemList.Resonance_Coil.get(4),
            12,
            Materials.Rubber.getMolten(144),
            part(OrePrefixes.wireGt01, Materials.BlackSteel, 8),
            part(OrePrefixes.stick, Materials.SteelMagnetic, 2),
            part(OrePrefixes.ring, Materials.BlackSteel, 4),
            part(OrePrefixes.plate, Materials.RedstoneAlloy, 1));
        assemble(
            GTSWNItemList.Resonance_Pulse.get(4),
            15,
            Materials.SolderingAlloy.getMolten(72),
            part(OrePrefixes.plate, Materials.BlackSteel, 2),
            part(OrePrefixes.plate, Materials.PulsatingIron, 2),
            part(OrePrefixes.plate, Materials.NetherQuartz, 2),
            part(OrePrefixes.wireFine, Materials.Gold, 8),
            new ItemStack(Items.glowstone_dust, 4));
        ItemStack receiver = GameRegistry.findItemStack("Railcraft", "part.circuit", 16);
        if (receiver != null) {
            receiver.setItemDamage(1);
            assemble(
                GTSWNItemList.Resonance_Array.get(1),
                60,
                Materials.SolderingAlloy.getMolten(576),
                ItemList.Hull_LV.get(1),
                ItemList.Sensor_LV.get(8),
                receiver,
                ItemList.Emitter_LV.get(8),
                part(OrePrefixes.plate, Materials.BlackSteel, 4),
                part(OrePrefixes.lens, Materials.Diamond, 2));
        }
    }
}
