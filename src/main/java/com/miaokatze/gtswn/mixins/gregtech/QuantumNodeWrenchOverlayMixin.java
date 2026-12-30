// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import net.minecraftforge.client.event.DrawBlockHighlightEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.miaokatze.gtswn.common.quantum.QuantumNodePart;

import gregtech.client.BlockOverlayRenderer;

/** Keep native wrench compatibility without drawing a rotation grid on the directionless node. */
@Mixin(value = BlockOverlayRenderer.class, remap = false)
public abstract class QuantumNodeWrenchOverlayMixin {

    @Inject(method = "drawGrid", at = @At("HEAD"), cancellable = true, require = 0)
    private static void gtswn$skipNodeWrenchGrid(DrawBlockHighlightEvent event, boolean showCoverConnections,
        boolean isWrench, boolean isSneaking, CallbackInfo callback) {
        if (isWrench && QuantumNodePart
            .find(event.player.worldObj.getTileEntity(event.target.blockX, event.target.blockY, event.target.blockZ))
            != null) {
            // Return before GT cancels the event, so vanilla still draws the selected core or attached part box.
            callback.cancel();
        }
    }
}
