// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.miaokatze.gtswn.common.machine.WirelessDynamoTapAccess;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import bartworks.common.tileentities.multis.MTEManualTrafo;
import gregtech.api.metatileentity.implementations.MTETieredMachineBlock;

@Mixin(targets = "bartworks.common.tileentities.multis.MTEManualTrafo$1", remap = false)
public abstract class WirelessDynamoTransformerTapMixin {

    @WrapOperation(
        method = "check(Lbartworks/common/tileentities/multis/MTEManualTrafo;Lnet/minecraft/world/World;III)Z",
        at = @At(
            value = "FIELD",
            target = "Lgregtech/api/metatileentity/implementations/MTETieredMachineBlock;mTier:B"),
        require = 1,
        allow = 1)
    private byte gtswn$matchWindingTier(MTETieredMachineBlock hatch, Operation<Byte> original,
        @Local(argsOnly = true) MTEManualTrafo controller, @Local(name = "intier") int inputTier) {
        return hatch instanceof WirelessLinkDynamoHatch
            ? ((WirelessDynamoTapAccess) controller).gtswn$wirelessTapTier(inputTier)
            : original.call(hatch);
    }
}
