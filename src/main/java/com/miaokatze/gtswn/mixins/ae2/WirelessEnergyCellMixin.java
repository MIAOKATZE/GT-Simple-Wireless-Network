// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.miaokatze.gtswn.crossmod.ae2.storage.WirelessEnergyCell;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.tile.networking.TileEnergyCell;

@Mixin(value = TileEnergyCell.class, remap = false)
public abstract class WirelessEnergyCellMixin {

    @Inject(method = "injectAEPower(DLappeng/api/config/Actionable;)D", at = @At("HEAD"), cancellable = true)
    private void gtswn$checkDeposit(double amount, Actionable mode, CallbackInfoReturnable<Double> cir) {
        if ((Object) this instanceof WirelessEnergyCell cell && !cell.consumeWirelessDeposit(amount, mode)) {
            cir.setReturnValue(amount);
        }
    }

    @Inject(
        method = "extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D",
        at = @At("HEAD"),
        cancellable = true)
    private void gtswn$checkExtraction(double amount, Actionable mode, PowerMultiplier multiplier,
        CallbackInfoReturnable<Double> cir) {
        // The native positive extraction path would add power if passed a negative amount.
        if ((Object) this instanceof WirelessEnergyCell && !(amount > 0)) cir.setReturnValue(0.0);
    }

    @Inject(
        method = "extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D",
        at = @At("RETURN"))
    private void gtswn$saveExtraction(double amount, Actionable mode, PowerMultiplier multiplier,
        CallbackInfoReturnable<Double> cir) {
        if ((Object) this instanceof WirelessEnergyCell wirelessCell && mode == Actionable.MODULATE
            && cir.getReturnValueD() > 0) {
            TileEnergyCell cell = (TileEnergyCell) (Object) this;
            if (cell.getWorldObj() != null && !cell.getWorldObj().isRemote) {
                cell.markDirty();
                wirelessCell.wirelessState()
                    .wake();
            }
        }
    }
}
