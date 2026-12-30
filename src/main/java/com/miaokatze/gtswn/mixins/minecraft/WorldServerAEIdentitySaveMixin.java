// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.minecraft;

import net.minecraft.util.IProgressUpdate;
import net.minecraft.world.WorldServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.miaokatze.gtswn.common.monitoring.ae.AEGridIdentityData;

@Mixin(WorldServer.class)
public abstract class WorldServerAEIdentitySaveMixin {

    @Inject(
        method = "saveLevel",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/storage/MapStorage;saveAllData()V", ordinal = 0),
        require = 1)
    private void gtswn$saveAEIdentitiesBeforeChunks(CallbackInfo ci) {
        AEGridIdentityData.beforeWorldSave((WorldServer) (Object) this);
    }

    @Inject(method = "saveAllChunks", at = @At("TAIL"), require = 1)
    private void gtswn$confirmAEIdentityWorldSave(boolean all, IProgressUpdate progress, CallbackInfo ci) {
        AEGridIdentityData.afterWorldSave((WorldServer) (Object) this);
    }
}
