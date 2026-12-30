// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;

import appeng.api.parts.IPartHost;
import appeng.api.parts.SelectedPart;
import appeng.util.LookDirection;
import appeng.util.Platform;

/** Server-side checks shared by AE2 and IC2 tools on a host containing a quantum center. */
public final class QuantumNodeWrench {

    /** IC2 uses ten durability units for a successful non-lossless removal. */
    public static final int IC2_REMOVAL_COST = 10;

    /** Implemented by the optional IC2 wrench mixin using the tool's native durability or EU methods. */
    public interface Ic2Tool {

        boolean canTakeDamage(ItemStack stack, int amount);

        void damage(ItemStack stack, int amount, EntityPlayer player);
    }

    private QuantumNodeWrench() {}

    public static boolean canRemove(EntityPlayer player, World world, int x, int y, int z, IPartHost host,
        SelectedPart selected, ItemStack held) {
        if (player.worldObj != world || !player.isEntityAlive()
            || held == null
            || !world.blockExists(x, y, z)
            || host.getTile() != world.getTileEntity(x, y, z)
            || !world.canMineBlock(player, x, y, z)) return false;
        float eyeY = (float) (player.posY + player.getEyeHeight());
        if (player.isSneaking()) eyeY -= 0.08F;
        LookDirection look = Platform.getPlayerRay(player, eyeY);
        MovingObjectPosition hit = world.rayTraceBlocks(look.getA(), look.getB(), false);
        return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
            && hit.blockX == x
            && hit.blockY == y
            && hit.blockZ == z
            && player.canPlayerEdit(x, y, z, hit.sideHit, held)
            && matchesSelection(selected, host.selectPart(hit.hitVec.addVector(-x, -y, -z)));
    }

    static boolean matchesSelection(SelectedPart requested, SelectedPart actual) {
        return requested != null && actual != null
            && (actual.part != null || actual.facade != null)
            && requested.side == actual.side
            && requested.part == actual.part
            && requested.facade == actual.facade;
    }
}
