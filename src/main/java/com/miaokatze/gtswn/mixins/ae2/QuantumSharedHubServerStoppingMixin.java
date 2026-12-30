// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;

import appeng.core.AppEng;
import appeng.core.worlddata.IWorldData;

@Mixin(value = AppEng.class, remap = false)
public abstract class QuantumSharedHubServerStoppingMixin {

    @WrapOperation(
        method = "serverStopping(Lcpw/mods/fml/common/event/FMLServerStoppingEvent;)V",
        at = @At(value = "INVOKE", target = "Lappeng/core/worlddata/IWorldData;onServerStopping()V"),
        require = 1,
        allow = 1)
    private void gtswn$retireSharedHubsBeforeStorageSave(IWorldData worldData, Operation<Void> original) {
        // Splitting the shared grid can allocate IDs that the final chunk save will write.
        try {
            QuantumSharedBridgeHub.clearRuntime();
        } finally {
            original.call(worldData);
        }
    }
}
