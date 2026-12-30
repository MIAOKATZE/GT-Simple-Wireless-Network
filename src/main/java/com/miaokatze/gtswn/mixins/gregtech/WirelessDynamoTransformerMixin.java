// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.miaokatze.gtswn.common.machine.WirelessDynamoTapAccess;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import bartworks.common.tileentities.multis.MTEManualTrafo;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;

@Mixin(value = MTEManualTrafo.class, remap = false)
public abstract class WirelessDynamoTransformerMixin implements WirelessDynamoTapAccess {

    @Shadow
    private int mTiers;
    @Shadow
    private boolean upstep;
    @Unique
    private static final int GTSWN_ANY_TIER = -1;
    @Unique
    private static final int GTSWN_INCOMPATIBLE_TAPS = -2;
    @Unique
    private int gtswn$fixedTapTier = GTSWN_ANY_TIER;

    @Inject(method = "checkMachine", at = @At("HEAD"), require = 1)
    private void gtswn$beginWindingCheck(CallbackInfo ci) {
        gtswn$fixedTapTier = GTSWN_ANY_TIER;
    }

    @Override
    public byte gtswn$wirelessTapTier(int inputTier) {
        int tier = inputTier + (upstep ? mTiers : -mTiers);
        if (tier < VoltageIndex.ULV || tier > VoltageIndex.MAX) return VoltageIndex.MAX;
        if (gtswn$fixedTapTier == GTSWN_ANY_TIER) gtswn$fixedTapTier = tier;
        else if (gtswn$fixedTapTier != tier) gtswn$fixedTapTier = GTSWN_INCOMPATIBLE_TAPS;
        return (byte) tier;
    }

    @WrapOperation(
        method = "checkMachine",
        at = @At(
            value = "FIELD",
            target = "Lgregtech/api/metatileentity/implementations/MTEHatchDynamo;mTier:B",
            ordinal = 0),
        require = 1,
        allow = 1)
    private byte gtswn$commonOutputTier(MTEHatchDynamo first, Operation<Byte> original,
        @Share("referenceTier") LocalIntRef reference) {
        int tier = gtswn$fixedTapTier;
        if (tier == GTSWN_ANY_TIER && !(first instanceof WirelessLinkDynamoHatch)) tier = original.call(first);
        reference.set(tier);
        return (byte) tier;
    }

    @WrapOperation(
        method = "checkMachine",
        at = @At(
            value = "FIELD",
            target = "Lgregtech/api/metatileentity/implementations/MTEHatchDynamo;mTier:B",
            ordinal = 1),
        require = 1,
        allow = 1)
    private byte gtswn$matchOutputTier(MTEHatchDynamo hatch, Operation<Byte> original,
        @Share("referenceTier") LocalIntRef reference, @Share("ordinaryTierPlusOne") LocalIntRef ordinaryTier) {
        int expected = reference.get();
        if (expected == GTSWN_INCOMPATIBLE_TAPS) return VoltageIndex.MAX;
        if (hatch instanceof WirelessLinkDynamoHatch) return (byte) expected;
        byte tier = original.call(hatch);
        if (expected != GTSWN_ANY_TIER) return tier;
        // The first output was wireless. Compare real outputs in their original order, including tier zero.
        if (ordinaryTier.get() == 0) ordinaryTier.set(tier + 1);
        return ordinaryTier.get() == tier + 1 ? (byte) GTSWN_ANY_TIER : tier;
    }

    @WrapOperation(
        method = "getOutputTier",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;getOutputVoltage()J"),
        require = 1,
        allow = 1)
    private long gtswn$workingOutputVoltage(IGregTechTileEntity tile, Operation<Long> original) {
        return tile.getMetaTileEntity() instanceof WirelessLinkDynamoHatch hatch ? hatch.maxEUOutput()
            : original.call(tile);
    }
}
