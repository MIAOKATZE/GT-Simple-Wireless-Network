// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.mm;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.crossmod.mm.AEPartCopy;

import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;

/** Keep quantum blocks as blocks when MM checks whether a selection is an AE cable item. */
@Pseudo
@Mixin(targets = "com.recursive_pineapple.matter_manipulator.common.utils.MMUtils", remap = false)
public abstract class MMUtilsMixin {

    @WrapOperation(
        method = "getAECable",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/api/parts/IPartHost;getPart(Lnet/minecraftforge/common/util/ForgeDirection;)Lappeng/api/parts/IPart;"))
    private static IPart gtswn$transferableCable(IPartHost host, ForgeDirection side, Operation<IPart> original) {
        // MM must not bill a free terminal-created core as an ordinary cable.
        return AEPartCopy.filterTransferablePart(original.call(host, side), side);
    }
}
