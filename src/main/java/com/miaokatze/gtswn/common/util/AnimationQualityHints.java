// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;

import com.miaokatze.gtswn.network.PacketTerminalBaubleState;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Success-only quality guidance, using Forge's death-persistent player NBT. */
public final class AnimationQualityHints {

    private static final DelayedPlayerMessages<List<IChatComponent>> PENDING = new DelayedPlayerMessages<>(4096);
    private static final SelfArmingMainThreadQueue.Trigger DRAIN_TRIGGER = new SelfArmingMainThreadQueue.Trigger(
        AnimationQualityHints::advancePending,
        () -> !PENDING.isEmpty());

    private static int consume(EntityPlayer player, QualityHintCounter.Kind kind) {
        NBTTagCompound data = player.getEntityData();
        NBTTagCompound persisted = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        int remaining = QualityHintCounter.consume(persisted, kind);
        if (remaining >= 0) data.setTag(EntityPlayer.PERSISTED_NBT_TAG, persisted);
        return remaining;
    }

    public static void show(EntityPlayer player, QualityHintCounter.Kind kind) {
        if (player.worldObj.isRemote) return;
        int remaining = consume(player, kind);
        if (remaining >= 0) {
            player.addChatMessage(new ChatComponentTranslation("gtswn.chat.quality_hint." + kind.key, remaining));
        }
    }

    public static void linkSuccess(EntityPlayer player, List<IChatComponent> messages) {
        if (player.worldObj.isRemote) return;
        List<IChatComponent> copy = new ArrayList<>();
        for (IChatComponent message : messages) copy.add(message.createCopy());
        PENDING.schedule(player.getUniqueID(), copy, 40);
        DRAIN_TRIGGER.arm();
    }

    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        advancePending();
    }

    private static void advancePending() {
        PENDING.advance((id, messages) -> {
            MinecraftServer server = MinecraftServer.getServer();
            if (server == null || server.getConfigurationManager() == null) return;
            for (Object online : server.getConfigurationManager().playerEntityList) {
                EntityPlayerMP player = (EntityPlayerMP) online;
                if (!id.equals(player.getUniqueID()) || player.playerNetServerHandler == null
                    || !player.playerNetServerHandler.netManager.isChannelOpen()) continue;
                for (IChatComponent message : messages) player.addChatMessage(message);
                show(player, QualityHintCounter.Kind.LINK);
                int remaining = consume(player, QualityHintCounter.Kind.TEAM_OPEN);
                if (remaining >= 0) {
                    PacketTerminalBaubleState.send(player, PacketTerminalBaubleState.TEAM_LINK, remaining, -1, null);
                }
                return;
            }
        });
    }

    @SubscribeEvent
    public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.cancel(event.player.getUniqueID());
    }

    public static void clear() {
        PENDING.clear();
    }
}
