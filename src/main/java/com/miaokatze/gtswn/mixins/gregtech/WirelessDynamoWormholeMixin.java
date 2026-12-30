// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.common.util.CoverMaths;

import gregtech.common.tileentities.machines.multi.MTEWormholeGenerator;
import tectech.thing.metaTileEntity.hatch.MTEHatchDynamoMulti;

@Mixin(value = MTEWormholeGenerator.class, remap = false)
public abstract class WirelessDynamoWormholeMixin {

    @ModifyVariable(method = "transferPower", at = @At("STORE"), name = "maxReceive", require = 1, allow = 1)
    private long gtswn$wirelessReceiveWindow(long nativeLimit,
        @Local(name = "outputHatch") MTEHatchDynamoMulti output) {
        if (!(output instanceof WirelessLinkDynamoHatch link)) return nativeLimit;
        return CoverMaths
            .multiplySaturated(CoverMaths.multiplySaturated(link.maxEUOutput(), link.getWorkingAmperage()), 20L);
    }

    @WrapOperation(
        method = "getInfoData",
        at = @At(value = "FIELD", target = "Ltectech/thing/metaTileEntity/hatch/MTEHatchDynamoMulti;mTier:B"),
        require = 2,
        allow = 2)
    private byte gtswn$receivedVoltageTier(MTEHatchDynamoMulti hatch, Operation<Byte> original) {
        return hatch instanceof WirelessLinkDynamoHatch link ? (byte) link.getWorkingVoltageTier()
            : original.call(hatch);
    }
}
