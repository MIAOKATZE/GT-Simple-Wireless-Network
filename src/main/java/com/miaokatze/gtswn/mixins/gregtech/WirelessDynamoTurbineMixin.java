// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.machine.WirelessDynamoControllerAccess;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import goodgenerator.blocks.tileEntity.base.MTELargeTurbineBaseLegacy;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.machines.multi.turbines.MTELargeTurbineBase;

@Mixin(value = { MTELargeTurbineBase.class, MTELargeTurbineBaseLegacy.class }, remap = false)
public abstract class WirelessDynamoTurbineMixin implements WirelessDynamoControllerAccess {

    @WrapOperation(
        method = "getMaximumOutput",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/metatileentity/implementations/MTEHatchDynamo;maxEUOutput()J"),
        require = 1,
        allow = 1)
    private long gtswn$observeRatedDynamo(MTEHatchDynamo hatch, Operation<Long> original) {
        if (hatch instanceof WirelessLinkDynamoHatch link) link.observeController((MTEMultiBlockBase) (Object) this);
        return original.call(hatch);
    }

    @Override
    public boolean gtswn$containsWirelessDynamo(WirelessLinkDynamoHatch hatch) {
        return ((MTEMultiBlockBase) (Object) this).mDynamoHatches.contains(hatch);
    }
}
