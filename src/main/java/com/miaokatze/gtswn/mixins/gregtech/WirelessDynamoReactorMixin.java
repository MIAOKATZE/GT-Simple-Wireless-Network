// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import gregtech.api.enums.VoltageIndex;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTENuclearReactor;

@Mixin(value = MTENuclearReactor.class, remap = false)
public abstract class WirelessDynamoReactorMixin {

    @WrapOperation(
        method = "checkMachine",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/metatileentity/implementations/MTEHatchDynamo;getTierForStructure()B"),
        require = 2,
        allow = 2)
    private byte gtswn$ordinaryDynamoTier(MTEHatchDynamo hatch, Operation<Byte> original) {
        return hatch instanceof WirelessLinkDynamoHatch ? (byte) VoltageIndex.LuV : original.call(hatch);
    }
}
