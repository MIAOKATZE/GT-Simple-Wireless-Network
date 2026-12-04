// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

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
