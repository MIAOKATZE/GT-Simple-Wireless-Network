// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.miaokatze.gtswn.common.machine.WirelessDynamoControllerAccess;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import gregtech.api.enums.VoltageIndex;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.storage.MTEPowerSubStation;

@Mixin(value = MTEPowerSubStation.class, remap = false)
public abstract class WirelessDynamoSubstationMixin implements WirelessDynamoControllerAccess {

    @WrapOperation(
        method = "checkMachine",
        at = {
            @At(value = "FIELD", target = "Lgregtech/api/metatileentity/implementations/MTEHatch;mTier:B", ordinal = 0),
            @At(
                value = "FIELD",
                target = "Lgregtech/api/metatileentity/implementations/MTEHatch;mTier:B",
                ordinal = 1) },
        require = 2,
        allow = 2)
    private byte gtswn$cellLimitedDynamoTier(MTEHatch hatch, Operation<Byte> original, @Local(name = "tier") int tier) {
        return hatch instanceof WirelessLinkDynamoHatch ? (byte) Math.min(tier, VoltageIndex.MAX)
            : original.call(hatch);
    }

    @WrapOperation(
        method = "checkMachine",
        at = @At(
            value = "FIELD",
            target = "Lgregtech/api/metatileentity/implementations/MTEHatch;mTier:B",
            ordinal = 2),
        require = 1,
        allow = 1)
    private byte gtswn$runningCostTier(MTEHatch hatch, Operation<Byte> original) {
        if (!(hatch instanceof WirelessLinkDynamoHatch link)) return original.call(hatch);
        link.observeController((MTEPowerSubStation) (Object) this);
        return (byte) link.getWorkingVoltageTier();
    }

    @Override
    public boolean gtswn$containsWirelessDynamo(WirelessLinkDynamoHatch hatch) {
        return ((MTEPowerSubStation) (Object) this).mAllDynamoHatches.contains(hatch);
    }
}
