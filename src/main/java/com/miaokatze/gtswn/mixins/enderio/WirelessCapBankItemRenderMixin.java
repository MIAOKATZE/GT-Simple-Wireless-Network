// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.enderio;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.enderio.core.client.render.CubeRenderer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.miaokatze.gtswn.crossmod.enderio.storage.WirelessCapBankBlock;
import com.miaokatze.gtswn.crossmod.enderio.storage.WirelessCapBankItem;

import crazypants.enderio.machine.capbank.render.CapBankRenderer;

@Mixin(value = CapBankRenderer.class, remap = false)
public abstract class WirelessCapBankItemRenderMixin {

    @WrapOperation(
        method = "renderItem",
        at = @At(
            value = "INVOKE",
            target = "Lcom/enderio/core/client/render/CubeRenderer;render(Lnet/minecraft/block/Block;I)V"),
        require = 1,
        allow = 1)
    private void gtswn$renderOwnBlock(CubeRenderer renderer, Block nativeBlock, int meta, Operation<Void> original,
        @Local(argsOnly = true) ItemStack stack) {
        if (stack.getItem() instanceof WirelessCapBankItem) {
            ((WirelessCapBankBlock) Block.getBlockFromItem(stack.getItem())).renderItemShell(renderer, stack);
        } else {
            original.call(renderer, nativeBlock, meta);
        }
    }
}
