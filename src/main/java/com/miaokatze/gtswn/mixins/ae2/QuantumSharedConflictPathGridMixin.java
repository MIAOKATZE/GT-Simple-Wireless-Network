// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.quantum.QuantumSharedConflict;

import appeng.api.networking.IGrid;
import appeng.api.networking.pathing.ControllerState;
import appeng.me.cache.PathGridCache;

@Mixin(value = PathGridCache.class, remap = false)
public abstract class QuantumSharedConflictPathGridMixin implements QuantumSharedConflict.Pending {

    @Shadow
    @Final
    private IGrid myGrid;
    @Shadow
    private boolean recalculateControllerNextTick;

    @Shadow
    public abstract void repath();

    @Override
    public void gtswn$recalculateSharedController() {
        recalculateControllerNextTick = true;
        repath();
    }

    @WrapOperation(
        method = "recalcController()V",
        at = @At(
            value = "FIELD",
            target = "Lappeng/me/cache/PathGridCache;controllerState:Lappeng/api/networking/pathing/ControllerState;",
            opcode = Opcodes.PUTFIELD),
        require = 4,
        allow = 4)
    private void gtswn$keepStandaloneGroupInNativeConflict(PathGridCache cache, ControllerState stock,
        Operation<Void> original) {
        original.call(cache, QuantumSharedConflict.resolve(myGrid, stock));
    }
}
