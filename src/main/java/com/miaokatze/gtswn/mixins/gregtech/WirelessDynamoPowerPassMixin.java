// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import java.util.ArrayList;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.miaokatze.gtswn.common.machine.WirelessDynamoControllerAccess;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.common.util.CoverMaths;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;
import tectech.thing.metaTileEntity.hatch.MTEHatchDynamoMulti;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;

@Mixin(value = TTMultiblockBase.class, remap = false)
public abstract class WirelessDynamoPowerPassMixin implements WirelessDynamoControllerAccess {

    @Shadow
    protected ArrayList<MTEHatchDynamoMulti> eDynamoMulti;
    @Shadow
    protected long maxEUoutputMin;
    @Shadow
    protected long eMaxAmpereGen;

    @WrapOperation(
        method = "setupEnergyHatchesVariables_EM",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/metatileentity/implementations/MTEHatchDynamo;maxEUOutput()J",
            ordinal = 4),
        require = 1,
        allow = 1)
    private long gtswn$rateOrdinaryOutput(MTEHatchDynamo hatch, Operation<Long> original,
        @Share("ratedWireless") LocalBooleanRef hasWireless) {
        long voltage = original.call(hatch);
        if (!(hatch instanceof WirelessLinkDynamoHatch link)) return voltage;
        hasWireless.set(true);
        link.observeController((TTMultiblockBase) (Object) this);
        // TT counts one amp in the ordinary list. Use the same voltage ratio as the native multi-amp list.
        long baseVoltage = maxEUoutputMin > 0 ? (voltage / maxEUoutputMin) * maxEUoutputMin : voltage;
        return CoverMaths.multiplySaturated(baseVoltage, link.getWorkingAmperage());
    }

    @WrapOperation(
        method = "setupEnergyHatchesVariables_EM",
        at = @At(
            value = "INVOKE",
            target = "Ltectech/thing/metaTileEntity/hatch/MTEHatchDynamoMulti;maxEUOutput()J",
            ordinal = 4),
        require = 1,
        allow = 1)
    private long gtswn$rateMultiOutput(MTEHatchDynamoMulti hatch, Operation<Long> original,
        @Share("ratedWireless") LocalBooleanRef hasWireless) {
        if (hatch instanceof WirelessLinkDynamoHatch link) {
            hasWireless.set(true);
            link.observeController((TTMultiblockBase) (Object) this);
        }
        return original.call(hatch);
    }

    @WrapOperation(
        method = "setupEnergyHatchesVariables_EM",
        at = {
            @At(
                value = "FIELD",
                target = "Ltectech/thing/metaTileEntity/multi/base/TTMultiblockBase;eMaxAmpereGen:J",
                opcode = Opcodes.PUTFIELD,
                ordinal = 1),
            @At(
                value = "FIELD",
                target = "Ltectech/thing/metaTileEntity/multi/base/TTMultiblockBase;eMaxAmpereGen:J",
                opcode = Opcodes.PUTFIELD,
                ordinal = 2) },
        require = 2,
        allow = 2)
    private void gtswn$combinedOutputRating(TTMultiblockBase controller, long total, Operation<Void> original,
        @Share("ratedWireless") LocalBooleanRef hasWireless) {
        if (hasWireless.get() && (eMaxAmpereGen < 0 || total < eMaxAmpereGen)) total = Long.MAX_VALUE;
        original.call(controller, total);
    }

    @Override
    public boolean gtswn$containsWirelessDynamo(WirelessLinkDynamoHatch hatch) {
        return eDynamoMulti.contains(hatch) || ((TTMultiblockBase) (Object) this).mDynamoHatches.contains(hatch);
    }

    // These reads follow TT's original per-hatch overvoltage branch. The original loop subtracts only the room it used.
    @Redirect(
        method = "addEnergyOutput_EM",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/metatileentity/implementations/MTEHatchDynamo;maxEUStore()J"),
        require = 2,
        allow = 2)
    private long gtswn$ordinaryPacketRoom(MTEHatchDynamo hatch, @Local(argsOnly = true, ordinal = 0) long packetVoltage,
        @Share("wirelessOutput") LocalBooleanRef hasWireless) {
        long capacity = hatch.maxEUStore();
        return hatch instanceof WirelessLinkDynamoHatch link
            ? gtswn$effectivePacketCapacity(link, capacity, packetVoltage, hasWireless)
            : capacity;
    }

    @Redirect(
        method = "addEnergyOutput_EM",
        at = @At(value = "INVOKE", target = "Ltectech/thing/metaTileEntity/hatch/MTEHatchDynamoMulti;maxEUStore()J"),
        require = 2,
        allow = 2)
    private long gtswn$multiPacketRoom(MTEHatchDynamoMulti hatch,
        @Local(argsOnly = true, ordinal = 0) long packetVoltage, @Share("wirelessOutput") LocalBooleanRef hasWireless) {
        long capacity = hatch.maxEUStore();
        return hatch instanceof WirelessLinkDynamoHatch link
            ? gtswn$effectivePacketCapacity(link, capacity, packetVoltage, hasWireless)
            : capacity;
    }

    @Unique
    private static long gtswn$effectivePacketCapacity(WirelessLinkDynamoHatch link, long capacity, long packetVoltage,
        LocalBooleanRef hasWireless) {
        hasWireless.set(true);
        long stored = link.getBaseMetaTileEntity()
            .getStoredEU();
        if (packetVoltage < 0 || packetVoltage > link.maxEUOutput()) return stored;
        long allowed = CoverMaths.multiplySaturated(packetVoltage, link.getWorkingAmperage());
        return stored + Math.min(allowed, capacity - stored);
    }

    @Redirect(
        method = "addEnergyOutput_EM",
        at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(JJ)J"),
        require = 1,
        allow = 1)
    private long gtswn$retainRemainder(long total, long capacity, @Local(name = "euVar") long remaining,
        @Share("wirelessOutput") LocalBooleanRef hasWireless) {
        if (hasWireless.get() && remaining > 0 && total < 0) return capacity;
        return Math.min(total, capacity);
    }

    @Redirect(
        method = "powerPass",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;decreaseStoredEnergyUnits(JZ)Z",
            ordinal = 0),
        require = 1,
        allow = 1)
    private boolean gtswn$ordinaryPacketFits(IGregTechTileEntity controller, long cost, boolean ignoreShortage,
        @Local MTEHatchDynamo hatch, @Local(name = "euToInject") long packet) {
        return gtswn$fits(hatch, packet) && controller.decreaseStoredEnergyUnits(cost, ignoreShortage);
    }

    @Redirect(
        method = "powerPass",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;decreaseStoredEnergyUnits(JZ)Z",
            ordinal = 1),
        require = 1,
        allow = 1)
    private boolean gtswn$multiPacketFits(IGregTechTileEntity controller, long cost, boolean ignoreShortage,
        @Local MTEHatchDynamoMulti hatch, @Local(name = "euToInject") long packet) {
        return gtswn$fits(hatch, packet) && controller.decreaseStoredEnergyUnits(cost, ignoreShortage);
    }

    @Unique
    private static boolean gtswn$fits(MTEHatchDynamo hatch, long packet) {
        return !(hatch instanceof WirelessLinkDynamoHatch) || packet <= Long.MAX_VALUE - hatch.getEUVar();
    }
}
