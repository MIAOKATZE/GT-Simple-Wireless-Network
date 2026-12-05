// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;
import tectech.thing.metaTileEntity.hatch.MTEHatchDynamoMulti;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;

/** TT uses an absolute setter and only buys a whole packet when it fits. Its signed addition can overflow at MAX. */
@Mixin(value = TTMultiblockBase.class, remap = false)
public abstract class WirelessDynamoPowerPassMixin {

    @WrapOperation(
        method = "powerPass",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;decreaseStoredEnergyUnits(JZ)Z",
            ordinal = 0),
        require = 1,
        allow = 1)
    private boolean gtswn$ordinaryPacketFits(IGregTechTileEntity controller, long cost, boolean ignoreShortage,
        Operation<Boolean> original, @Local MTEHatchDynamo hatch, @Local(name = "euToInject") long packet) {
        return gtswn$fits(hatch, packet) && original.call(controller, cost, ignoreShortage);
    }

    @WrapOperation(
        method = "powerPass",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;decreaseStoredEnergyUnits(JZ)Z",
            ordinal = 1),
        require = 1,
        allow = 1)
    private boolean gtswn$multiPacketFits(IGregTechTileEntity controller, long cost, boolean ignoreShortage,
        Operation<Boolean> original, @Local MTEHatchDynamoMulti hatch, @Local(name = "euToInject") long packet) {
        return gtswn$fits(hatch, packet) && original.call(controller, cost, ignoreShortage);
    }

    @Unique
    private static boolean gtswn$fits(MTEHatchDynamo hatch, long packet) {
        return !(hatch instanceof WirelessLinkDynamoHatch) || packet <= Long.MAX_VALUE - hatch.getEUVar();
    }
}
