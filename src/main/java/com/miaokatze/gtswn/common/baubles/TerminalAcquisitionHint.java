// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.baubles;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.common.util.FakePlayer;

import com.miaokatze.gtswn.network.PacketTerminalBaubleState;

/** Independent one-time discovery for accessories and grid teams, retained by Forge across death. */
public final class TerminalAcquisitionHint {

    private static final String SEEN = "GTSWNTerminalAcquisitionHint";
    private static final String TEAM_SEEN = "GTSWNTeamEntryHint";

    private TerminalAcquisitionHint() {}

    /** Native inventory/worn callbacks cover new items and already owned items without inventory polling. */
    public static void observe(ItemStack stack, Entity entity) {
        if (!(entity instanceof EntityPlayerMP) || entity instanceof FakePlayer) return;
        observe(stack, entity, TerminalBaubles.isBaublesAvailable());
    }

    static void observe(ItemStack stack, Entity entity, boolean baublesAvailable) {
        if (!(entity instanceof EntityPlayerMP player) || entity instanceof FakePlayer) return;
        int category = TerminalBaubles.category(stack);
        if (category < 0 || (!baublesAvailable && category != 1)) return;
        NBTTagCompound root = player.getEntityData();
        NBTTagCompound persisted = root.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        if (category == 1 && !persisted.getBoolean(TEAM_SEEN)
            && PacketTerminalBaubleState.send(player, PacketTerminalBaubleState.TEAM_ENTRY, 0, -1, null)) {
            persisted.setBoolean(TEAM_SEEN, true);
            root.setTag(EntityPlayer.PERSISTED_NBT_TAG, persisted);
        }
        if (!baublesAvailable || persisted.getBoolean(SEEN)) return;
        persisted.setBoolean(SEEN, true);
        root.setTag(EntityPlayer.PERSISTED_NBT_TAG, persisted);
        player.addChatMessage(new ChatComponentTranslation("gtswn.chat.terminal.baubles_hint"));
    }
}
