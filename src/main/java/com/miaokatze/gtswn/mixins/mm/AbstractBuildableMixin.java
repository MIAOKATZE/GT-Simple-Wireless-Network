// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.mm;

import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationRegistry;
import com.recursive_pineapple.matter_manipulator.common.building.PendingMove;

@Pseudo
@Mixin(targets = "com.recursive_pineapple.matter_manipulator.common.building.AbstractBuildable", remap = false)
public abstract class AbstractBuildableMixin {

    // Both move paths check each end here before MM can clear an occupied destination.
    @ModifyReturnValue(method = "isEditable", at = @At("RETURN"))
    private boolean gtswn$canMove(boolean allowed, World world, int x, int y, int z, boolean placing) {
        if (!allowed || !((Object) this instanceof PendingMove move)) return allowed;
        return QuantumIncorporationRegistry.beforeMove(world, x, y, z) == null
            || QuantumIncorporationRegistry.get(world)
                .canRemoveEntry(world, x, y, z, move.player);
    }
}
