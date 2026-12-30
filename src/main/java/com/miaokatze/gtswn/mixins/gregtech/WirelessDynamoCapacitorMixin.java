// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.miaokatze.gtswn.common.machine.WirelessDynamoControllerAccess;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import gregtech.api.metatileentity.implementations.MTEHatch;
import kekztech.common.tileentities.MTELapotronicSuperCapacitor;
import tectech.thing.metaTileEntity.hatch.MTEHatchDynamoMulti;

@Mixin(value = MTELapotronicSuperCapacitor.class, remap = false)
public abstract class WirelessDynamoCapacitorMixin implements WirelessDynamoControllerAccess {

    @Shadow
    @Final
    private Set<MTEHatchDynamoMulti> mDynamoHatchesTT;
    @Shadow
    private long mMaxEUOut;
    @Unique
    private boolean gtswn$hasRatedWirelessOutput;

    @Inject(method = "checkMachine", at = @At("HEAD"), require = 1)
    private void gtswn$clearRatedOutputs(CallbackInfo ci) {
        gtswn$hasRatedWirelessOutput = false;
    }

    @WrapOperation(
        method = "processOutputHatch",
        at = @At(
            value = "FIELD",
            target = "Lkekztech/common/tileentities/MTELapotronicSuperCapacitor;mMaxEUOut:J",
            opcode = Opcodes.PUTFIELD),
        require = 1,
        allow = 1)
    private void gtswn$rateOutput(MTELapotronicSuperCapacitor controller, long total, Operation<Void> original,
        @Local(argsOnly = true) MTEHatch hatch) {
        if (hatch instanceof WirelessLinkDynamoHatch link) {
            link.observeController(controller);
            gtswn$hasRatedWirelessOutput = true;
        }
        if (gtswn$hasRatedWirelessOutput && (mMaxEUOut < 0 || total < mMaxEUOut)) total = Long.MAX_VALUE;
        original.call(controller, total);
    }

    @Override
    public boolean gtswn$containsWirelessDynamo(WirelessLinkDynamoHatch hatch) {
        return mDynamoHatchesTT.contains(hatch)
            || ((MTELapotronicSuperCapacitor) (Object) this).mDynamoHatches.contains(hatch);
    }
}
