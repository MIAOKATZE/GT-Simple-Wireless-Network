// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.gregtech;

import java.util.Map;
import java.util.UUID;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.team.TeamService;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import gregtech.common.misc.spaceprojects.SpaceProjectManager;

/** Observe each actual write, including /sp and /gt. Recursion and duplicate joins are owned by GT. */
@Mixin(value = SpaceProjectManager.class, remap = false)
public abstract class WirelessTeamMixin {

    @WrapOperation(
        method = "putInTeam",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
        require = 1)
    private static Object gtswn$membership(Map<?, ?> teams, Object player, Object root, Operation<Object> put) {
        Object previous = put.call(teams, player, root);
        if (Thread.currentThread() == GTSimpleWirelessNetwork.teamServerThread && !root.equals(previous)) {
            com.miaokatze.gtswn.common.resonance.ResonanceRelief.membershipChanged();
            TeamService.nativeChanged((UUID) player, previous == null ? (UUID) player : (UUID) previous);
        }
        return previous;
    }
}
