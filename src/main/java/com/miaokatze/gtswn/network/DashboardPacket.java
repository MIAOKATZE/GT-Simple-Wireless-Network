// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;

import com.miaokatze.gtswn.common.dashboard.Board;
import com.miaokatze.gtswn.common.dashboard.DashboardRuntime;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

public class DashboardPacket implements IMessage {

    public static final int MOUNT = 1, CLEAR = 2, UPDATE = 3, SHARE = 4, REVOKE = 5, LOCAL = 6, OFFLINE = 7, OPEN = 10,
        DISPLAY = 11, DEMAND = 12, LINK = 13, STATUS = 14, KEEP = 15;
    public int action, dim, x, y, z, w, h, face;
    public UUID id = new UUID(0, 0);
    public String text = "";
    public byte[] data = new byte[0];

    @Override
    public void fromBytes(ByteBuf b) {
        action = 0;
        if (b.readableBytes() < 38 || b.readableBytes() > 30000) return;
        int type = b.readUnsignedByte();
        dim = b.readInt();
        x = b.readInt();
        y = b.readInt();
        z = b.readInt();
        w = b.readUnsignedByte();
        h = b.readUnsignedByte();
        face = b.readUnsignedByte();
        id = new UUID(b.readLong(), b.readLong());
        int length = b.readUnsignedShort();
        if (length > 1024 || length > b.readableBytes() || b.readableBytes() - length > Board.MAX_BYTES) return;
        text = b.toString(b.readerIndex(), length, StandardCharsets.UTF_8);
        b.skipBytes(length);
        data = new byte[b.readableBytes()];
        b.readBytes(data);
        action = type;
    }

    @Override
    public void toBytes(ByteBuf b) {
        b.writeByte(action)
            .writeInt(dim)
            .writeInt(x)
            .writeInt(y)
            .writeInt(z)
            .writeByte(w)
            .writeByte(h)
            .writeByte(face)
            .writeLong(id.getMostSignificantBits())
            .writeLong(id.getLeastSignificantBits());
        byte[] s = text.getBytes(StandardCharsets.UTF_8);
        b.writeShort(s.length)
            .writeBytes(s)
            .writeBytes(data);
    }

    public static final class Request extends DashboardPacket {

        private EntityPlayerMP sender;

        public Request() {}

        public Request(int action, UUID id) {
            this.action = action;
            this.id = id;
        }

        public void send() {
            GTSWNPacketHandler.NETWORK.sendToServer(this);
        }
    }

    public static final class Reply extends DashboardPacket {

        public Reply() {}

        public Reply(int action, UUID id) {
            this.action = action;
            this.id = id;
        }

        public void send(EntityPlayerMP player) {
            GTSWNPacketHandler.NETWORK.sendTo(this, player);
        }
    }

    public static final class Server implements IMessageHandler<Request, IMessage> {

        public static final NetworkPacketQueue.PerPlayer<Request> QUEUE = new NetworkPacketQueue.PerPlayer<>(
            4,
            r -> r.sender,
            r -> DashboardRuntime.handle(r.sender, r));

        @Override
        public IMessage onMessage(Request r, MessageContext ctx) {
            if (r.action >= MOUNT && r.action <= OFFLINE) {
                r.sender = ctx.getServerHandler().playerEntity;
                QUEUE.enqueue(r.sender, r);
            }
            return null;
        }
    }

    public static final class Client implements IMessageHandler<Reply, IMessage> {

        @Override
        public IMessage onMessage(Reply r, MessageContext ctx) {
            if (r.action >= OPEN && r.action <= KEEP) GTSimpleWirelessNetwork.proxy.dashboard(r, ctx.netHandler);
            return null;
        }
    }
}
