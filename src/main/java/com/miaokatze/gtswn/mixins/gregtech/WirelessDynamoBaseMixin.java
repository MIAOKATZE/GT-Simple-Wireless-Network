// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

@Mixin(value = BaseMetaTileEntity.class, remap = false)
public abstract class WirelessDynamoBaseMixin {

    @Inject(method = "increaseStoredEnergyUnits", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtswn$receivePacket(long offered, boolean ignoreCapacity, CallbackInfoReturnable<Boolean> cir) {
        BaseMetaTileEntity tile = (BaseMetaTileEntity) (Object) this;
        if (tile.getMetaTileEntity() instanceof WirelessLinkDynamoHatch hatch) {
            cir.setReturnValue(tile.canAccessData() && hatch.acceptWholePacket(offered));
        }
    }

    @WrapOperation(
        method = "doExplosion",
        at = @At(value = "INVOKE", target = "Lgregtech/api/metatileentity/MetaTileEntity;isElectric()Z"),
        require = 1,
        allow = 1)
    private boolean gtswn$allowWiredExplosionDischarge(MetaTileEntity mte, Operation<Boolean> original) {
        return !(mte instanceof WirelessLinkDynamoHatch) && original.call(mte);
    }

    // GT's UNKNOWN-side shortcut normally accepts a side-less external pull even on a wireless hatch.
    @Inject(
        method = "outputsEnergyTo(Lnet/minecraftforge/common/util/ForgeDirection;Z)Z",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private void gtswn$disableWiredOutput(ForgeDirection side, boolean wait, CallbackInfoReturnable<Boolean> cir) {
        if (((BaseMetaTileEntity) (Object) this).getMetaTileEntity() instanceof WirelessLinkDynamoHatch) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "drawEnergy", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtswn$disableIc2Pull(double requested, CallbackInfo ci) {
        if (((BaseMetaTileEntity) (Object) this).getMetaTileEntity() instanceof WirelessLinkDynamoHatch) ci.cancel();
    }
}
