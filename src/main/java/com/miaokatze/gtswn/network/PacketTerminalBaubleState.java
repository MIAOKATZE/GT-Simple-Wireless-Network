// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

public final class PacketTerminalBaubleState implements IMessage {

    public static final int OPEN_MONITOR = 0, OPEN_DEVICE = 1, EQUIPPED_HINT = 2, SESSION = 3;
    public static final int OPEN_HUD_SETTINGS = 4;
    public static final int TEAM_ENTRY = 5, TEAM_LINK = 6;
    public int action = -1, selection, heldSlot = -1;
    public ItemStack stack;

    public PacketTerminalBaubleState() {}

    public static boolean send(EntityPlayerMP player, int action, int selection, int held, ItemStack stack) {
        // Fake players and disconnected actors can own inventories without an open FML transport.
        if (player.playerNetServerHandler == null || !player.playerNetServerHandler.netManager.isChannelOpen())
            return false;
        GTSWNPacketHandler.NETWORK.sendTo(new PacketTerminalBaubleState(action, selection, held, stack), player);
        return true;
    }

    public PacketTerminalBaubleState(int action, int selection, int heldSlot, ItemStack stack) {
        this.action = action;
        this.selection = selection;
        this.heldSlot = heldSlot;
        this.stack = stack == null ? null : stack.copy();
    }

    public void toBytes(ByteBuf buffer) {
        buffer.writeByte(action);
        buffer.writeByte(selection);
        buffer.writeByte(heldSlot);
        if (action != TEAM_ENTRY && action != TEAM_LINK) ByteBufUtils.writeItemStack(buffer, stack);
    }

    public void fromBytes(ByteBuf buffer) {
        action = -1;
        stack = null;
        try {
            if (buffer.readableBytes() < 3) return;
            int candidate = buffer.readUnsignedByte(), selected = buffer.readUnsignedByte(), held = buffer.readByte();
            if (candidate > TEAM_LINK || held < -1 || held > 8) return;
            if (candidate == TEAM_ENTRY || candidate == TEAM_LINK) {
                // No item payload. TEAM_LINK carries the remaining hint count instead of a slot.
                if (held != -1 || selected > (candidate == TEAM_LINK ? 9 : 0) || buffer.isReadable()) return;
                selection = selected;
                heldSlot = held;
                action = candidate;
                return;
            }
            if (selected >= 8) return;
            ItemStack received = ByteBufUtils.readItemStack(buffer);
            if ((candidate <= OPEN_DEVICE || candidate == OPEN_HUD_SETTINGS) && received == null) return;
            selection = selected;
            heldSlot = held;
            stack = received;
            action = candidate;
        } catch (RuntimeException ignored) {
            action = -1;
            stack = null;
        }
    }

    public static final class Handler implements IMessageHandler<PacketTerminalBaubleState, IMessage> {

        public IMessage onMessage(PacketTerminalBaubleState message, MessageContext context) {
            if (message.action >= 0) GTSimpleWirelessNetwork.proxy
                .receiveTerminalBaubleState(message.action, message.selection, message.heldSlot, message.stack);
            return null;
        }
    }
}
