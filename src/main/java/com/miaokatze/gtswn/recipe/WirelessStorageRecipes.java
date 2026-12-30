// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.recipe;

import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Wireless_Link_Anchor;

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
import gregtech.api.util.GTUtility;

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
        if (cell != null) register(cell, new ItemStack(WirelessStorageBlocks.energyCell), 8);
        ItemStack dense = AEApi.instance()
            .definitions()
            .blocks()
            .energyCellDense()
            .maybeStack(1)
            .orNull();
        if (dense != null && WirelessStorageBlocks.denseEnergyCell != null)
            register(dense, new ItemStack(WirelessStorageBlocks.denseEnergyCell), 32);
        if (WirelessStorageBlocks.capacitorBank == null) return;
        Block nativeBank = GameRegistry.findBlock("EnderIO", "blockCapBank");
        if (nativeBank == null) return;
        for (int meta = 2; meta <= 3; meta++) {
            register(
                new ItemStack(nativeBank, 1, meta),
                new ItemStack(WirelessStorageBlocks.capacitorBank, 1, meta),
                meta == 2 ? 8 : 32);
        }
    }

    private static void register(ItemStack source, ItemStack output, int anchorCount) {
        WirelessStorageKind kind = WirelessStorageBlocks.kind(output);
        GTValues.RA.stdBuilder()
            .itemInputs(Wireless_Link_Anchor.get(anchorCount), source)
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
        boolean hasAnchor = false;
        ItemStack source = null;
        for (ItemStack stack : items) {
            if (stack == null || stack.stackSize <= 0) continue;
            if (stack.isItemEqual(template.mInputs[0])) hasAnchor = true;
            if (source == null && stack.isItemEqual(template.mInputs[1]) && (kind.isAe() || hasEmptyChargeSlots(stack)))
                source = stack;
            if (hasAnchor && source != null) break;
        }
        if (source == null || !hasAnchor) return null;
        GTRecipe result = new SourceBoundRecipe(template, source);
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

    private static final class SourceBoundRecipe extends GTRecipe {

        private SourceBoundRecipe(GTRecipe template, ItemStack source) {
            super(
                false,
                new ItemStack[] { template.getRepresentativeInput(0), GTUtility.copyAmount(1, source) },
                new ItemStack[] { template.getOutput(0) },
                template.mSpecialItems,
                template.mInputChances,
                template.mOutputChances,
                template.mFluidInputChances,
                template.mFluidOutputChances,
                template.mFluidInputs,
                template.mFluidOutputs,
                template.mDuration,
                template.mEUt,
                template.mSpecialValue);
            isNBTSensitive = true;
            mCanBeBuffered = false;
        }

        @Override
        protected RecipeItemInput[] buildItemInputCache() {
            // GT consults the same two matchers for parallel counts and for the actual deduction.
            return new RecipeItemInput[] { new RecipeItemInput(mInputs[0], false),
                new RecipeItemInput(mInputs[1], true) };
        }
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
