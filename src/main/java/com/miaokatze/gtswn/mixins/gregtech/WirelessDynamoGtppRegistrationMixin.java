// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.GTPPMultiBlockBase;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTELargeSemifluidGenerator;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTENuclearReactor;
import tectech.thing.metaTileEntity.hatch.MTEHatchDynamoMulti;

@Mixin(value = GTPPMultiBlockBase.class, remap = false)
public abstract class WirelessDynamoGtppRegistrationMixin {

    @WrapOperation(
        method = "addToMachineList(Lgregtech/api/interfaces/metatileentity/IMetaTileEntity;I)Z",
        at = @At(value = "INVOKE", target = "Ltectech/thing/metaTileEntity/hatch/MTEHatchDynamoMulti;getAmperes()I"),
        require = 1,
        allow = 1)
    private int gtswn$registerDynamoType(MTEHatchDynamoMulti hatch, Operation<Integer> original) {
        if (!(hatch instanceof WirelessLinkDynamoHatch)) return original.call(hatch);
        // These two GT++ controllers have a Dynamo-only position. The others use the native multi-amp branch.
        Object controller = this;
        return controller instanceof MTENuclearReactor || controller instanceof MTELargeSemifluidGenerator ? 4
            : Integer.MAX_VALUE;
    }
}
