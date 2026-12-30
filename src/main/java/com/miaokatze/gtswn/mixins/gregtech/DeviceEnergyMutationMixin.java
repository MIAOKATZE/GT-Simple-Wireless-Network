// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.miaokatze.gtswn.common.covers.GTswnCoverWirelessBase;
import com.miaokatze.gtswn.common.device.DeviceFlowMonitor;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

@Mixin(value = MetaTileEntity.class, remap = false)
public abstract class DeviceEnergyMutationMixin {

    @Shadow
    public abstract long getEUVar();

    @Shadow
    public abstract IGregTechTileEntity getBaseMetaTileEntity();

    @Inject(method = "setEUVar", at = @At("HEAD"), require = 1)
    private void gtswn$electricChange(long energy, CallbackInfo ci) {
        long prev = getEUVar();
        if (DeviceFlowMonitor.active()) DeviceFlowMonitor.energyChange(this, prev, energy);
        if (prev != energy) {
            IGregTechTileEntity base = getBaseMetaTileEntity();
            if (base instanceof GTswnCoverWirelessBase.CoverMaskHost host) {
                byte mask = host.gtswn$wirelessCoverMask();
                if (mask != 0 && base instanceof BaseMetaTileEntity bmte && bmte.isServerSide()) {
                    GTswnCoverWirelessBase.wakeCoversOnHost(bmte, mask);
                }
            }
        }
    }

}
