// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.quantum.QuantumNodeWrench;

import appeng.api.parts.IPartHost;
import appeng.api.parts.SelectedPart;
import appeng.parts.PartPlacement;
import appeng.util.Platform;

/** Keep AE's native per-part removal and BreakEvent, with the quantum host's server-side checks. */
@Mixin(value = PartPlacement.class, remap = false)
public abstract class QuantumNodeWrenchMixin {

    @WrapMethod(method = "wrenchLogic")
    private static boolean gtswn$validateQuantumWrench(EntityPlayer player, World world, int x, int y, int z,
        IPartHost host, SelectedPart selected, Operation<Boolean> original) {
        if (world.isRemote || host == null || !(host.getPart(ForgeDirection.UNKNOWN) instanceof QuantumNodePart)) {
            return original.call(player, world, x, y, z, host, selected);
        }
        ItemStack held = player.getHeldItem();
        if (!QuantumNodeWrench.canRemove(player, world, x, y, z, host, selected, held)) return false;

        QuantumNodeWrench.Ic2Tool ic2 = held.getItem() instanceof QuantumNodeWrench.Ic2Tool
            ? (QuantumNodeWrench.Ic2Tool) held.getItem()
            : null;
        if (ic2 != null) {
            if (!ic2.canTakeDamage(held, QuantumNodeWrench.IC2_REMOVAL_COST)) return false;
        } else if (!player.isSneaking() || !Platform.isWrench(player, held, x, y, z)) {
            return false;
        }
        if (!original.call(player, world, x, y, z, host, selected)) return false;
        if (ic2 != null) ic2.damage(held, QuantumNodeWrench.IC2_REMOVAL_COST, player);
        return true;
    }
}
