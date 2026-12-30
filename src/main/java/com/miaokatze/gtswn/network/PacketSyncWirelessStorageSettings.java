// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import net.minecraft.entity.player.EntityPlayerMP;

import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import io.netty.util.AttributeKey;

public final class PacketSyncWirelessStorageSettings implements IMessage {

    private static final int LEGACY_SIZE = 5 * Integer.BYTES + 2 * Double.BYTES;
    public static final AttributeKey<WirelessStorageSettings> CONNECTION_SETTINGS = new AttributeKey<>(
        "gtswn:wirelessStorageSettings");
    WirelessStorageSettings settings;
    private boolean includeNodeInterval;

    public PacketSyncWirelessStorageSettings() {}

    public PacketSyncWirelessStorageSettings(WirelessStorageSettings settings) {
        this(settings, true);
    }

    PacketSyncWirelessStorageSettings(WirelessStorageSettings settings, boolean includeNodeInterval) {
        this.settings = settings;
        this.includeNodeInterval = includeNodeInterval;
    }

    public static void sendTo(EntityPlayerMP player) {
        WirelessStorageSettings settings = WirelessStorageSettings.configured();
        // The previous client accepts exactly 36 bytes and ignores the extension. Both frames share one channel.
        GTSWNPacketHandler.NETWORK.sendTo(new PacketSyncWirelessStorageSettings(settings, false), player);
        GTSWNPacketHandler.NETWORK.sendTo(new PacketSyncWirelessStorageSettings(settings), player);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(settings.dynamoIntervalTicks);
        buf.writeInt(settings.cellIntervalTicks);
        buf.writeInt(settings.bankIntervalTicks);
        buf.writeInt(settings.vibrantIntervalTicks);
        buf.writeInt(settings.denseCellIntervalTicks);
        buf.writeDouble(settings.aePerEu);
        buf.writeDouble(settings.rfPerEu);
        if (includeNodeInterval) buf.writeInt(settings.nodeIntervalTicks);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        settings = null;
        int size = buf.readableBytes();
        includeNodeInterval = size == LEGACY_SIZE + Integer.BYTES;
        if (size != LEGACY_SIZE && !includeNodeInterval) return;
        WirelessStorageSettings incoming = new WirelessStorageSettings(
            buf.readInt(),
            buf.readInt(),
            buf.readInt(),
            buf.readInt(),
            buf.readInt(),
            buf.readDouble(),
            buf.readDouble(),
            includeNodeInterval ? buf.readInt() : 0);
        if (incoming.valid() && (!includeNodeInterval || incoming.nodeIntervalTicks > 0)) settings = incoming;
    }

    public static final class Handler implements IMessageHandler<PacketSyncWirelessStorageSettings, IMessage> {

        @Override
        public IMessage onMessage(PacketSyncWirelessStorageSettings packet, MessageContext context) {
            if (context.side.isClient() && packet.settings != null)
                GTSimpleWirelessNetwork.proxy.receiveWirelessStorageSettings(packet.settings, context.netHandler);
            return null;
        }
    }
}
