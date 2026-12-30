// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ic2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.quantum.QuantumNodeWrench;

import appeng.api.parts.IPartHost;
import appeng.api.parts.SelectedPart;
import appeng.parts.PartPlacement;

/** Both metal and electric IC2 wrenches share this use path. */
@Pseudo
@Mixin(targets = "ic2.core.item.tool.ItemToolWrench", remap = false)
public abstract class QuantumNodeIc2WrenchMixin implements QuantumNodeWrench.Ic2Tool {

    @Inject(method = "onItemUseFirst", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtswn$removeQuantumHostPart(ItemStack stack, EntityPlayer player, World world, int x, int y, int z,
        int side, float hitX, float hitY, float hitZ, CallbackInfoReturnable<Boolean> result) {
        if (world.isRemote) return;
        QuantumNodePart center = QuantumNodePart.centerOf(world.getTileEntity(x, y, z));
        if (center == null) return;
        IPartHost host = center.getHost();
        SelectedPart selected = host.selectPart(Vec3.createVectorHelper(hitX, hitY, hitZ));
        result.setReturnValue(PartPlacement.wrenchLogic(player, world, x, y, z, host, selected));
    }
}
