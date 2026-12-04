// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import net.minecraftforge.event.world.WorldEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;
import com.miaokatze.gtswn.common.quantum.QuantumTileLifecycle;

import appeng.hooks.TickHandler;
import appeng.tile.AEBaseTile;

/** Transfer the shared hub before AE's sweep and discard pending ready callbacks for the retired World. */
@Mixin(value = TickHandler.class, remap = false)
public abstract class QuantumSharedHubWorldUnloadMixin {

    @Inject(method = "unloadWorld(Lnet/minecraftforge/event/world/WorldEvent$Unload;)V", at = @At("HEAD"), require = 1)
    private void gtswn$handoffBeforeNativeWorldSweep(WorldEvent.Unload event, CallbackInfo callback) {
        if (!event.world.isRemote) {
            QuantumSharedBridgeHub.worldUnloading(event.world);
        }
    }

    // AE drains its server-wide tile queue after Forge has retired dimensions for the tick.
    @WrapWithCondition(
        method = "onTick(Lcpw/mods/fml/common/gameevent/TickEvent;)V",
        at = @At(value = "INVOKE", target = "Lappeng/tile/AEBaseTile;onReady()V"),
        require = 1,
        allow = 1)
    private boolean gtswn$readyInLiveWorld(AEBaseTile tile) {
        return !QuantumTileLifecycle.isWorldUnloading(tile.getWorldObj());
    }
}
