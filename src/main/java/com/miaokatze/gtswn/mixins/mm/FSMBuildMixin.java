// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.mm;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.miaokatze.gtswn.crossmod.mm.CopySummary;
import com.recursive_pineapple.matter_manipulator.common.utils.scheduler.WorkScheduler;

/**
 * Tracks MM 0.1.79+ scheduled FSMBuild batches by real task identity without preempting old tasks in {@code <init>} or
 * misreporting cancellations/early uninitialized returns as completion.
 */
@Pseudo
@Mixin(targets = "com.recursive_pineapple.matter_manipulator.common.building.fsm.FSMBuild", remap = false)
public abstract class FSMBuildMixin {

    @Shadow
    @Final
    public EntityPlayer player;

    @Shadow
    private boolean finished;

    @Unique
    private boolean gtswn$completing;

    @Inject(method = "onScheduled", at = @At("TAIL"))
    private void gtswn$scheduled(WorkScheduler scheduler, CallbackInfo ci) {
        CopySummary.begin(player, this);
    }

    @Inject(method = "completeBuild", at = @At("HEAD"))
    private void gtswn$enterComplete(CallbackInfoReturnable<Boolean> cir) {
        gtswn$completing = true;
    }

    @Inject(method = "completeBuild", at = @At("RETURN"))
    private void gtswn$exitComplete(CallbackInfoReturnable<Boolean> cir) {
        gtswn$completing = false;
    }

    @Inject(method = "finishBuild", at = @At("RETURN"))
    private void gtswn$finished(CallbackInfo ci) {
        boolean completed = gtswn$completing && finished;
        gtswn$completing = false;
        CopySummary.finish(player, this, completed);
    }

    @Inject(method = "onUnscheduled", at = @At("RETURN"))
    private void gtswn$unscheduled(CallbackInfo ci) {
        gtswn$completing = false;
        CopySummary.finish(player, this, false);
    }
}
