// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.forge;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.ForgeHooks;

import org.spongepowered.asm.mixin.Mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.miaokatze.gtswn.common.storage.WirelessStoragePlacement;

@Mixin(value = ForgeHooks.class, remap = false)
public abstract class WirelessStoragePlacementMixin {

    @WrapMethod(method = "onPlaceItemIntoWorld")
    private static boolean gtswn$afterPlacementDecision(ItemStack stack, EntityPlayer player, World world, int x, int y,
        int z, int side, float hitX, float hitY, float hitZ, Operation<Boolean> original) {
        if (world.isRemote || !(stack.getItem() instanceof WirelessStoragePlacement.Item)) {
            return original.call(stack, player, world, x, y, z, side, hitX, hitY, hitZ);
        }
        WirelessStoragePlacement placement = WirelessStoragePlacement.begin(world);
        boolean accepted = false;
        try {
            accepted = original.call(stack, player, world, x, y, z, side, hitX, hitY, hitZ);
            return accepted;
        } finally {
            placement.finish(accepted);
        }
    }
}
