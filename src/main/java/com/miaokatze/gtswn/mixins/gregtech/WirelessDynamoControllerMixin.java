// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalLongRef;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.common.util.CoverMaths;
import com.miaokatze.gtswn.common.util.SaturatingLong;

import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class WirelessDynamoControllerMixin {

    @WrapOperation(
        method = "addDynamoToMachineList",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/metatileentity/implementations/MTEHatchDynamo;maxAmperesOut()J"),
        require = 1,
        allow = 1)
    private long gtswn$ordinarySlotAmperage(MTEHatchDynamo dynamo, Operation<Long> original) {
        return dynamo instanceof WirelessLinkDynamoHatch ? 4L : original.call(dynamo);
    }

    @WrapOperation(
        method = "addEnergyOutputMultipleDynamos",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/metatileentity/implementations/MTEHatchDynamo;maxAmperesOut()J"),
        require = 1,
        allow = 1)
    private long gtswn$ordinaryCapacity(MTEHatchDynamo dynamo, Operation<Long> original,
        @Local(name = "aVoltage") long voltage, @Share("hasLink") LocalBooleanRef hasLink,
        @Share("capacity") LocalLongRef capacity) {
        return gtswn$recordCapacity(dynamo, original.call(dynamo), voltage, hasLink, capacity);
    }

    @WrapOperation(
        method = "addEnergyOutputMultipleDynamos",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/metatileentity/implementations/MTEHatch;maxAmperesOut()J",
            ordinal = 0),
        require = 1,
        allow = 1)
    private long gtswn$exoticCapacity(MTEHatch dynamo, Operation<Long> original, @Local(name = "aVoltage") long voltage,
        @Share("hasLink") LocalBooleanRef hasLink, @Share("capacity") LocalLongRef capacity) {
        return gtswn$recordCapacity(dynamo, original.call(dynamo), voltage, hasLink, capacity);
    }

    @Unique
    private static long gtswn$recordCapacity(MTEHatch hatch, long amperage, long voltage, LocalBooleanRef hasLink,
        LocalLongRef capacity) {
        if (hatch instanceof WirelessLinkDynamoHatch) hasLink.set(true);
        capacity.set(SaturatingLong.add(capacity.get(), CoverMaths.multiplySaturated(voltage, amperage)));
        return amperage;
    }

    // The first two reads accumulate ordinary/exotic capacity. Only the third read performs the overload check.
    @ModifyVariable(
        method = "addEnergyOutputMultipleDynamos",
        at = @At(value = "LOAD", ordinal = 2),
        name = "totalOutput",
        require = 1,
        allow = 1)
    private long gtswn$checkedCapacity(long original, @Share("hasLink") LocalBooleanRef hasLink,
        @Share("capacity") LocalLongRef capacity) {
        return hasLink.get() ? capacity.get() : original;
    }

    @WrapOperation(
        method = "addEnergyOutputMultipleDynamos",
        slice = @Slice(
            from = @At(
                value = "INVOKE",
                target = "Lgregtech/api/metatileentity/implementations/MTEMultiBlockBase;explodeMultiblock()V")),
        at = @At(value = "INVOKE", target = "Lgregtech/api/metatileentity/implementations/MTEHatch;maxEUOutput()J"),
        require = 2,
        allow = 2)
    private long gtswn$distribute(MTEHatch dynamo, Operation<Long> original, @Local(argsOnly = true) long offered,
        @Local(name = "leftToInject") LocalLongRef left, @Share("hasLink") LocalBooleanRef hasLink,
        @Share("distributed") LocalLongRef distributed, @Share("wirelessAccepted") LocalBooleanRef wirelessAccepted) {
        // Both loops reuse the name aDynamo. Use the actual call receiver, which always belongs to this iteration.
        long voltage = original.call(dynamo);
        if (!hasLink.get()) return voltage;
        long booked = distributed.get();
        long remaining = offered > booked ? offered - booked : 0L;
        if (dynamo instanceof WirelessLinkDynamoHatch hatch) {
            long accepted = hatch.acceptGeneratedEU(
                Math.min(remaining, CoverMaths.multiplySaturated(voltage, hatch.getWorkingAmperage())));
            if (accepted > 0) {
                distributed.set(booked + accepted);
                wirelessAccepted.set(true);
            }
            // The offer was handled in one batch. GT must not write its full packets or its remainder again.
            left.set(0L);
        } else {
            // GT 2.9.0's native injected counter is an int. A previous ordinary hatch may already have wrapped it.
            left.set(remaining);
        }
        return voltage;
    }

    @ModifyExpressionValue(
        method = "addEnergyOutputMultipleDynamos",
        at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(JJ)J"),
        require = 2,
        allow = 2)
    private long gtswn$countNativeFullPackets(long amperage, @Local(name = "aVoltage") long voltage,
        @Share("hasLink") LocalBooleanRef hasLink, @Share("distributed") LocalLongRef distributed) {
        if (hasLink.get() && amperage > 0) {
            distributed.set(SaturatingLong.add(distributed.get(), CoverMaths.multiplySaturated(amperage, voltage)));
        }
        return amperage;
    }

    @ModifyArg(
        method = "addEnergyOutputMultipleDynamos",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;increaseStoredEnergyUnits(JZ)Z",
            ordinal = 1),
        index = 0,
        require = 1,
        allow = 1)
    private long gtswn$countOrdinaryNativeRemainder(long amount, @Share("hasLink") LocalBooleanRef hasLink,
        @Share("distributed") LocalLongRef distributed) {
        // GT charges an ordinary dynamo's allocation even if that dynamo rejects a packet.
        if (hasLink.get()) distributed.set(SaturatingLong.add(distributed.get(), amount));
        return amount;
    }

    @ModifyArg(
        method = "addEnergyOutputMultipleDynamos",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;increaseStoredEnergyUnits(JZ)Z",
            ordinal = 3),
        index = 0,
        require = 1,
        allow = 1)
    private long gtswn$countExoticNativeRemainder(long amount, @Share("hasLink") LocalBooleanRef hasLink,
        @Share("distributed") LocalLongRef distributed) {
        // GT charges an ordinary dynamo's allocation even if that dynamo rejects a packet.
        if (hasLink.get()) distributed.set(SaturatingLong.add(distributed.get(), amount));
        return amount;
    }

    @Inject(method = "addEnergyOutputMultipleDynamos", at = @At("RETURN"), cancellable = true, require = 1)
    private void gtswn$acceptedWirelessEnergy(long offered, boolean allowMixed, CallbackInfoReturnable<Boolean> cir,
        @Share("wirelessAccepted") LocalBooleanRef wirelessAccepted) {
        if (wirelessAccepted.get()) cir.setReturnValue(true);
    }
}
