// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.minecraft;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;

@Mixin(MinecraftServer.class)
public abstract class DedicatedServerStopCatchUpMixin {

    @Shadow
    private boolean serverRunning;

    // A console stop changes serverRunning inside a tick. Finish that tick and leave the backlog unprocessed.
    @WrapWithCondition(
        method = "run()V",
        slice = @Slice(
            from = @At(value = "INVOKE", target = "Lnet/minecraft/world/WorldServer;areAllPlayersAsleep()Z"),
            to = @At(
                value = "INVOKE",
                target = "Lcpw/mods/fml/common/FMLCommonHandler;handleServerStopping()V",
                remap = false)),
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;tick()V", ordinal = 1),
        require = 1,
        allow = 1)
    private boolean gtswn$allowCatchUpTick(MinecraftServer server) {
        return this.serverRunning || !(server instanceof DedicatedServer);
    }
}
