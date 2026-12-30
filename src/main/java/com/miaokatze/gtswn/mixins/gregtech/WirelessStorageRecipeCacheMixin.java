// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.miaokatze.gtswn.register.WirelessStorageBlocks;

import gregtech.api.recipe.RecipeMapBackend;
import gregtech.api.recipe.maps.AssemblerBackend;
import gregtech.api.util.GTRecipe;

@Mixin(value = RecipeMapBackend.class, remap = false)
public abstract class WirelessStorageRecipeCacheMixin {

    // FindRecipeQuery's explicit map cache is independent of the machine's mCanBeBuffered check.
    @Inject(method = "cache", at = @At("HEAD"), cancellable = true)
    private void gtswn$skipBoundStorage(ItemStack[] items, FluidStack[] fluids, GTRecipe recipe, CallbackInfo ci) {
        if (!recipe.mCanBeBuffered && (Object) this instanceof AssemblerBackend
            && recipe.mOutputs.length > 0
            && WirelessStorageBlocks.kind(recipe.mOutputs[0]) != null) ci.cancel();
    }
}
