// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.recipe;

import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Wireless_Energy_Tap;

import java.util.IdentityHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.register.WirelessStorageBlocks;

import appeng.api.AEApi;
import appeng.api.implementations.items.IAEItemPowerStorage;
import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.TierEU;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;

public final class WirelessStorageRecipes {

    private static final Map<GTRecipe, WirelessStorageKind> TEMPLATES = new IdentityHashMap<>();

    private WirelessStorageRecipes() {}

    static void register() {
        ItemStack cell = AEApi.instance()
            .definitions()
            .blocks()
            .energyCell()
            .maybeStack(1)
            .orNull();
        if (cell != null) register(cell, new ItemStack(WirelessStorageBlocks.energyCell));
        ItemStack dense = AEApi.instance()
            .definitions()
            .blocks()
            .energyCellDense()
            .maybeStack(1)
            .orNull();
        if (dense != null && WirelessStorageBlocks.denseEnergyCell != null)
            register(dense, new ItemStack(WirelessStorageBlocks.denseEnergyCell));
        if (WirelessStorageBlocks.capacitorBank == null) return;
        Block nativeBank = GameRegistry.findBlock("EnderIO", "blockCapBank");
        if (nativeBank == null) return;
        for (int meta = 2; meta <= 3; meta++) {
            register(new ItemStack(nativeBank, 1, meta), new ItemStack(WirelessStorageBlocks.capacitorBank, 1, meta));
        }
    }

    private static void register(ItemStack source, ItemStack output) {
        WirelessStorageKind kind = WirelessStorageBlocks.kind(output);
        GTValues.RA.stdBuilder()
            .itemInputs(Wireless_Energy_Tap.getWildcard(1), source)
            .itemOutputs(output)
            .duration(600)
            .eut(TierEU.RECIPE_LV)
            .noBuffer()
            .addTo(RecipeMaps.assemblerRecipes)
            .forEach(recipe -> TEMPLATES.put(recipe, kind));
    }

    public static WirelessStorageKind kind(GTRecipe recipe) {
        return TEMPLATES.get(recipe);
    }

    /** Bind the actual inputs before GT computes parallelism, consumes items or records a recipe lock. */
    public static GTRecipe bindInputs(GTRecipe template, ItemStack[] items, WirelessStorageKind kind) {
        ItemStack terminal = null, source = null;
        for (ItemStack stack : items) {
            if (stack == null || stack.stackSize <= 0) continue;
            if (terminal == null && stack.getItem() == Wireless_Energy_Tap.getItem()) terminal = stack;
            if (source == null && stack.getItem() == template.mInputs[1].getItem()
                && stack.getItemDamage() == template.mInputs[1].getItemDamage()
                && (kind.isAe() || hasEmptyChargeSlots(stack))) source = stack;
            if (terminal != null && source != null) break;
        }
        if (source == null || terminal == null) return null;
        GTRecipe result = template.copy();
        result.isNBTSensitive = true;
        result.mCanBeBuffered = false;
        result.mInputs[0] = one(terminal);
        result.mInputs[1] = one(source);
        if (kind.isAe()) {
            IAEItemPowerStorage cell = (IAEItemPowerStorage) source.getItem();
            double max = cell.getAEMaxPower(source);
            double stored = Math.min(max, cell.getAECurrentPower(source));
            if (Double.isFinite(stored) && stored > 0) {
                NBTTagCompound charge = new NBTTagCompound();
                charge.setDouble("internalCurrentPower", stored);
                charge.setDouble("internalMaxPower", max);
                result.mOutputs[0].setTagCompound(charge);
            }
        } else {
            BankCharge.copy(source, result.mOutputs[0]);
        }
        return result;
    }

    private static ItemStack one(ItemStack stack) {
        ItemStack result = stack.copy();
        result.stackSize = 1;
        return result;
    }

    private static boolean hasEmptyChargeSlots(ItemStack bank) {
        if (!bank.hasTagCompound()) return true;
        NBTTagList slots = bank.getTagCompound()
            .getTagList("Items", 10);
        for (int i = 0; i < slots.tagCount(); i++) {
            ItemStack stored = ItemStack.loadItemStackFromNBT(slots.getCompoundTagAt(i));
            if (stored != null && stored.stackSize > 0) return false;
        }
        return true;
    }

    /** Ender IO classes are resolved only when its registered recipes run. */
    private static final class BankCharge {

        static void copy(ItemStack source, ItemStack target) {
            crazypants.enderio.machine.capbank.CapBankType type = crazypants.enderio.machine.capbank.CapBankType
                .getTypeFromMeta(source.getItemDamage());
            int stored = crazypants.enderio.power.PowerHandlerUtil.getStoredEnergyForItem(source);
            crazypants.enderio.power.PowerHandlerUtil
                .setStoredEnergyForItem(target, Math.max(0, Math.min(stored, type.getMaxEnergyStored())));
            type.writeTypeToNBT(target.getTagCompound());
        }
    }
}
