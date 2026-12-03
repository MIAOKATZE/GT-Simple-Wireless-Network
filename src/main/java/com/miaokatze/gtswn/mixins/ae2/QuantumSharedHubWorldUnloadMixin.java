// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import net.minecraftforge.event.world.WorldEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;

import appeng.hooks.TickHandler;

/** Provably precedes native collection of all nodes that report the departing world. */
@Mixin(value = TickHandler.class, remap = false)
public abstract class QuantumSharedHubWorldUnloadMixin {

    @Inject(method = "unloadWorld(Lnet/minecraftforge/event/world/WorldEvent$Unload;)V", at = @At("HEAD"), require = 1)
    private void gtswn$handoffBeforeNativeWorldSweep(WorldEvent.Unload event, CallbackInfo callback) {
        if (!event.world.isRemote) {
            QuantumSharedBridgeHub.worldUnloading(event.world);
        }
    }
}
