// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.miaokatze.gtswn.common.items.ItemBlockNetworkQuantumNode;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;

import appeng.api.parts.IPartHost;
import appeng.parts.PartPlacement;
import appeng.tile.networking.TileCableBus;

@Mixin(value = PartPlacement.class, remap = false)
public abstract class QuantumNativePartPlacementMixin {

    @Inject(method = "tryPlace", at = @At("HEAD"), cancellable = true)
    private static void gtswn$checkQuantumPlacement(ItemStack stack, EntityPlayer player, World world, int x, int y,
        int z, ForgeDirection side, IPartHost host, CallbackInfoReturnable<Boolean> callback) {
        if (stack != null && stack.getItem() instanceof ItemBlockNetworkQuantumNode
            && (host != null && !(host instanceof TileCableBus)
                || !player.canPlayerEdit(x, y, z, side.ordinal(), stack)))
            callback.setReturnValue(false);
    }

    /** AE has matched the sneak gesture, a normal cable and the aimed-at center here. */
    @Inject(
        method = "swapCable(Lnet/minecraftforge/event/entity/player/PlayerInteractEvent;)V",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/parts/networking/PartCable;getItemStack(Lappeng/api/parts/PartItemStack;)Lnet/minecraft/item/ItemStack;"),
        cancellable = true,
        require = 0)
    private void gtswn$preventQuantumSwap(PlayerInteractEvent event, CallbackInfo callback) {
        if (QuantumNodePart.centerOf(event.world.getTileEntity(event.x, event.y, event.z)) == null) return;
        event.setCanceled(true);
        callback.cancel();
    }
}
