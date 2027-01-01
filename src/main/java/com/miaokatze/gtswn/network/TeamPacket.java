// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;

import com.miaokatze.gtswn.common.team.TeamAction;
import com.miaokatze.gtswn.common.team.TeamOp;
import com.miaokatze.gtswn.common.team.TeamService;
import com.miaokatze.gtswn.common.team.TeamView;
import com.miaokatze.gtswn.common.util.PlayerRequestQueue;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** Explicit snapshots only. Neither opening nor browsing subscribes to a per-tick feed. */
public final class TeamPacket {

    private TeamPacket() {}

    private static void id(ByteBuf b, UUID id) {
        b.writeBoolean(id != null);
        if (id != null) b.writeLong(id.getMostSignificantBits())
            .writeLong(id.getLeastSignificantBits());
    }

    private static UUID id(ByteBuf b) {
        return b.readBoolean() ? new UUID(b.readLong(), b.readLong()) : null;
    }

    private static void text(ByteBuf b, String value) {
        byte[] bytes = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 128) throw new IllegalArgumentException("team text");
        b.writeByte(bytes.length)
            .writeBytes(bytes);
    }

    private static String text(ByteBuf b) {
        int n = b.readUnsignedByte();
        if (n > 128 || n > b.readableBytes()) throw new IllegalArgumentException("team text");
        byte[] bytes = new byte[n];
        b.readBytes(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void icon(ByteBuf b, int[] pixels) {
        b.writeBoolean(pixels != null);
        if (pixels != null) {
            if (pixels.length != 256) throw new IllegalArgumentException("team icon");
            for (int pixel : pixels) b.writeInt(pixel);
        }
    }

    private static int[] icon(ByteBuf b) {
        if (!b.readBoolean()) return null;
        int[] pixels = new int[256];
        for (int i = 0; i < pixels.length; i++) pixels[i] = b.readInt();
        return pixels;
    }

    private static int color(ByteBuf b) {
        int value = b.readInt();
        if (!TeamView.validColor(value)) throw new IllegalArgumentException("team color");
        return value;
    }

    public static final class Request implements IMessage {

        private EntityPlayerMP sender;
        public TeamAction action;
        private int ticket;

        public Request() {}

        public Request(int ticket, TeamAction action) {
            this.ticket = ticket;
            this.action = action;
        }

        @Override
        public void toBytes(ByteBuf b) {
            b.writeInt(ticket)
                .writeByte(action.op.ordinal());
            id(b, action.root);
            b.writeLong(action.revision);
            id(b, action.target);
            text(b, action.name);
            icon(b, action.icon);
            if (action.op == TeamOp.CREATE || action.op == TeamOp.RENAME) {
                b.writeBoolean(action.color != null);
                if (action.color != null) b.writeInt(action.color);
            }
        }

        @Override
        public void fromBytes(ByteBuf b) {
            action = null;
            if (b.readableBytes() < 17 || b.readableBytes() > 1206) return;
            try {
                ticket = b.readInt();
                int key = b.readUnsignedByte();
                if (key >= TeamOp.values().length) return;
                TeamOp op = TeamOp.values()[key];
                UUID root = id(b);
                long revision = b.readLong();
                UUID target = id(b);
                String name = text(b);
                int[] pixels = icon(b);
                Integer rgb = (op == TeamOp.CREATE || op == TeamOp.RENAME) && b.readBoolean() ? color(b) : null;
                if (b.isReadable() || (pixels != null && op != TeamOp.ICON && op != TeamOp.CREATE)) return;
                action = new TeamAction(op, root, revision, target, name, pixels, rgb);
            } catch (IndexOutOfBoundsException | IllegalArgumentException ignored) {
                // Invalid requests never reach the world thread.
            }
        }

        private void handle() {
            if (PlayerRequestQueue.isOnline(sender)) {
                TeamView view = TeamService.handle(sender, action);
                GTSWNPacketHandler.NETWORK.sendTo(new Reply(ticket, view), sender);
            }
        }
    }

    public static final class Server implements IMessageHandler<Request, IMessage> {

        public static final NetworkPacketQueue.PerPlayer<Request> QUEUE = new NetworkPacketQueue.PerPlayer<>(
            4,
            r -> r.sender,
            Request::handle);

        @Override
        public IMessage onMessage(Request request, MessageContext ctx) {
            if (ctx.side.isServer() && request.action != null) {
                request.sender = ctx.getServerHandler().playerEntity;
                QUEUE.enqueue(request.sender, request);
            }
            return null;
        }
    }

    public static final class Reply implements IMessage {

        public int ticket;
        public TeamView view;

        public Reply() {}

        public Reply(int ticket, TeamView view) {
            this.ticket = ticket;
            this.view = view;
        }

        private static void writePeople(ByteBuf b, List<TeamView.Person> people) {
            b.writeShort(people.size());
            for (TeamView.Person p : people) {
                id(b, p.id);
                text(b, p.name);
                b.writeBoolean(p.online)
                    .writeBoolean(p.admin)
                    .writeBoolean(p.invited);
            }
        }

        private static void readPeople(ByteBuf b, List<TeamView.Person> people) {
            int count = b.readUnsignedShort();
            if (count > 4096) throw new IllegalArgumentException("team list");
            for (int i = 0; i < count; i++)
                people.add(new TeamView.Person(id(b), text(b), b.readBoolean(), b.readBoolean(), b.readBoolean()));
        }

        @Override
        public void toBytes(ByteBuf b) {
            b.writeInt(ticket);
            id(b, view.self);
            id(b, view.root);
            id(b, view.captain);
            b.writeLong(view.revision)
                .writeBoolean(view.acknowledged)
                .writeBoolean(view.broken)
                .writeBoolean(view.listed);
            text(b, view.name);
            b.writeInt(view.color);
            text(b, view.feedback);
            icon(b, view.icon);
            writePeople(b, view.members);
            writePeople(b, view.players);
            writePeople(b, view.requests);
            b.writeShort(view.grids.size());
            for (TeamView.Grid g : view.grids) {
                id(b, g.root);
                text(b, g.name);
                text(b, g.captain);
                b.writeInt(g.count)
                    .writeInt(g.online)
                    .writeBoolean(g.invited)
                    .writeBoolean(g.applied);
                icon(b, g.icon);
                id(b, g.captainId);
                b.writeInt(g.color);
            }
        }

        @Override
        public void fromBytes(ByteBuf b) {
            view = null;
            if (b.readableBytes() > 2_000_000) return;
            try {
                TeamView v = new TeamView();
                ticket = b.readInt();
                v.self = id(b);
                v.root = id(b);
                v.captain = id(b);
                v.revision = b.readLong();
                v.acknowledged = b.readBoolean();
                v.broken = b.readBoolean();
                v.listed = b.readBoolean();
                v.name = text(b);
                v.color = color(b);
                v.feedback = text(b);
                v.icon = icon(b);
                readPeople(b, v.members);
                readPeople(b, v.players);
                readPeople(b, v.requests);
                int count = b.readUnsignedShort();
                if (count > 1024) return;
                for (int i = 0; i < count; i++) v.grids.add(
                    new TeamView.Grid(
                        id(b),
                        text(b),
                        text(b),
                        b.readInt(),
                        b.readInt(),
                        b.readBoolean(),
                        b.readBoolean(),
                        icon(b),
                        id(b),
                        color(b)));
                if (!b.isReadable() && v.self != null) view = v;
            } catch (IndexOutOfBoundsException | IllegalArgumentException ignored) {
                // Discard incomplete snapshots.
            }
        }
    }

    public static final class Client implements IMessageHandler<Reply, IMessage> {

        @Override
        public IMessage onMessage(Reply reply, MessageContext ctx) {
            if (ctx.side.isClient() && reply.view != null) GTSimpleWirelessNetwork.proxy.team(reply, ctx.netHandler);
            return null;
        }
    }
}
