// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.recipe.WirelessStorageRecipes;

import gregtech.api.recipe.maps.AssemblerBackend;
import gregtech.api.util.GTRecipe;

@Mixin(value = AssemblerBackend.class, remap = false)
public abstract class WirelessStorageAssemblerMixin {

    @Inject(method = "modifyFoundRecipe", at = @At("HEAD"), cancellable = true)
    private void gtswn$bindStorageCharge(GTRecipe recipe, ItemStack[] items, FluidStack[] fluids, ItemStack specialSlot,
        CallbackInfoReturnable<GTRecipe> result) {
        WirelessStorageKind kind = WirelessStorageRecipes.kind(recipe);
        if (kind != null) result.setReturnValue(WirelessStorageRecipes.bindInputs(recipe, items, kind));
    }
}
