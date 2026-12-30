// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** Whole-device desired state. The client sends no node coordinates, owner, counts or terminal mode. */
public final class PacketDeviceLinkAction implements IMessage {

    private static final int MAX_KEY_CHARS = 64;
    private static final int MAX_KEY_BYTES = MAX_KEY_CHARS * 3;
    private static final int MIN_PAYLOAD_BYTES = 30;
    private static final int MAX_PAYLOAD_BYTES = 16 + 2 + MAX_KEY_BYTES + 4 + 8 + 1;

    public boolean valid, desiredState;
    public UUID terminalId;
    public String key;
    public int meta;
    public long requestId;

    public PacketDeviceLinkAction() {}

    public PacketDeviceLinkAction(UUID terminalId, String key, int meta, long requestId, boolean desiredState) {
        this.terminalId = terminalId;
        this.key = key;
        this.meta = meta;
        this.requestId = requestId;
        this.desiredState = desiredState;
        this.valid = true;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(terminalId.getMostSignificantBits());
        buf.writeLong(terminalId.getLeastSignificantBits());
        ByteBufUtils.writeUTF8String(buf, key);
        buf.writeInt(meta);
        buf.writeLong(requestId);
        buf.writeByte(desiredState ? 1 : 0);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        valid = false;
        try {
            int readable = buf.readableBytes();
            if (readable < MIN_PAYLOAD_BYTES || readable > MAX_PAYLOAD_BYTES) return;
            terminalId = new UUID(buf.readLong(), buf.readLong());
            int keyBytes = ByteBufUtils.readVarInt(buf, 2);
            if (keyBytes < 0 || keyBytes > MAX_KEY_BYTES || keyBytes > buf.readableBytes() - 13) return;
            byte[] rawKey = new byte[keyBytes];
            buf.readBytes(rawKey);
            key = new String(rawKey, StandardCharsets.UTF_8);
            meta = buf.readInt();
            requestId = buf.readLong();
            int desired = buf.readUnsignedByte();
            valid = key.length() <= MAX_KEY_CHARS && PacketSyncDeviceTerminalData.KEY_PATTERN.matcher(key)
                .matches() && meta >= 0 && requestId > 0 && desired <= 1 && !buf.isReadable();
            desiredState = desired == 1;
        } catch (RuntimeException malformed) {
            valid = false;
        }
    }

    public static final class Handler implements IMessageHandler<PacketDeviceLinkAction, IMessage> {

        @Override
        public IMessage onMessage(PacketDeviceLinkAction message, MessageContext context) {
            if (context.side.isServer() && message.valid)
                DeviceLinkActionQueue.enqueue(context.getServerHandler().playerEntity, message);
            return null;
        }
    }
}
