// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import cpw.mods.fml.common.registry.GameRegistry;

/** Use GT's live input lists inside the native recipe-processing window, including ME shadow stacks. */
final class ResonanceInputs {

    private ResonanceInputs() {}

    static ItemStack stack(String source) {
        String[] parts = source.split(":");
        if (parts.length != 3) return null;
        Item item = GameRegistry.findItem(parts[0], parts[1]);
        return item == null ? null : new ItemStack(item, 1, Integer.parseInt(parts[2]));
    }

    static String consume(List<ResonanceModel.Requirement> bill, List<FluidStack> fluids, List<ItemStack> items) {
        if (bill.isEmpty()) throw new IllegalArgumentException("Empty batch");
        List<Runnable> changes = new ArrayList<>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ResonanceModel.Requirement need : bill) {
            int missing = need.amount;
            if (need.category == 0) {
                Fluid fluid = FluidRegistry.getFluid(need.source);
                if (fluid != null) for (FluidStack tank : fluids) {
                    if (tank == null || tank.amount <= 0 || tank.getFluid() != fluid || !seen.add(tank)) continue;
                    int take = Math.min(missing, tank.amount);
                    changes.add(() -> tank.amount -= take);
                    missing -= take;
                    if (missing == 0) break;
                }
            } else {
                ItemStack part = stack(need.source);
                if (part != null) for (ItemStack slot : items) {
                    if (slot == null || slot.stackSize <= 0 || !part.isItemEqual(slot) || !seen.add(slot)) continue;
                    int take = Math.min(missing, slot.stackSize);
                    changes.add(() -> slot.stackSize -= take);
                    missing -= take;
                    if (missing == 0) break;
                }
            }
            if (missing > 0) return need.source;
        }
        changes.forEach(Runnable::run);
        return "";
    }
}
