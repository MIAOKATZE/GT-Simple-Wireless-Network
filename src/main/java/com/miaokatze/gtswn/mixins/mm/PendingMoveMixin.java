// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.mm;

import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationRegistry.Entry;
import com.recursive_pineapple.matter_manipulator.common.building.BlockSpec;
import com.recursive_pineapple.matter_manipulator.common.building.PendingMove;
import com.recursive_pineapple.matter_manipulator.common.items.manipulator.Location;

@Pseudo
@Mixin(targets = "com.recursive_pineapple.matter_manipulator.common.building.PendingMove", remap = false)
public abstract class PendingMoveMixin {

    /** Direct and scheduled moves both reach this synchronous swap. Removal invalidates the original tiles. */
    @WrapMethod(method = "moveBlock")
    private static boolean gtswn$moveIncorporations(PendingMove move, World world, Location from, BlockSpec source,
        Location to, BlockSpec target, Operation<Boolean> original) {
        World src = world.provider.dimensionId == from.worldId ? world : from.getWorld();
        World dst = world.provider.dimensionId == to.worldId ? world : to.getWorld();
        Entry outgoing = QuantumIncorporationRegistry.beforeMove(src, from.x, from.y, from.z);
        Entry incoming = QuantumIncorporationRegistry.beforeMove(dst, to.x, to.y, to.z);
        try {
            return original.call(move, world, from, source, to, target);
        } finally {
            // MM's place() has no success receipt. Follow only the matching device, including on partial failure.
            if (outgoing != null)
                QuantumIncorporationRegistry.afterMove(outgoing, src, from.x, from.y, from.z, dst, to.x, to.y, to.z);
            if (incoming != null)
                QuantumIncorporationRegistry.afterMove(incoming, dst, to.x, to.y, to.z, src, from.x, from.y, from.z);
        }
    }
}
