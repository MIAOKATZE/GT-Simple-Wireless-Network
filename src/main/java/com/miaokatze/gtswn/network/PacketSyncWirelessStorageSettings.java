// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import io.netty.util.AttributeKey;

public final class PacketSyncWirelessStorageSettings implements IMessage {

    public static final AttributeKey<WirelessStorageSettings> CONNECTION_SETTINGS = new AttributeKey<>(
        "gtswn:wirelessStorageSettings");
    WirelessStorageSettings settings;

    public PacketSyncWirelessStorageSettings() {}

    public PacketSyncWirelessStorageSettings(WirelessStorageSettings settings) {
        this.settings = settings;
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
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        settings = null;
        if (buf.readableBytes() != 5 * Integer.BYTES + 2 * Double.BYTES) return;
        WirelessStorageSettings incoming = new WirelessStorageSettings(
            buf.readInt(),
            buf.readInt(),
            buf.readInt(),
            buf.readInt(),
            buf.readInt(),
            buf.readDouble(),
            buf.readDouble());
        if (incoming.valid()) settings = incoming;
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
