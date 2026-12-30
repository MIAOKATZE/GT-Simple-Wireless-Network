// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.dashboard;

import static com.miaokatze.gtswn.common.tile.screen.ScreenStructureUtil.*;
import static com.miaokatze.gtswn.network.DashboardPacket.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import com.miaokatze.gtswn.common.monitoring.MonitoringProfiles;
import com.miaokatze.gtswn.common.monitoring.web.PlayerPages;
import com.miaokatze.gtswn.common.monitoring.web.ReadonlyWebService;
import com.miaokatze.gtswn.common.util.PlayerRequestQueue;
import com.miaokatze.gtswn.config.Config;

/** Server thread only. Unbound blocks never enter the refresh set. */
public final class DashboardRuntime {

    private static final Set<DashboardTile> walls = new LinkedHashSet<>();
    private static final Map<UUID, Channel> pages = new HashMap<>();
    private static final Map<UUID, Channel> pending = new HashMap<>();
    private static long generation, ticks;

    private DashboardRuntime() {}

    static final class Channel {

        final UUID owner, id;
        byte[] saved;
        long receipt, next, lastFull, demandTick;
        int dimension;
        final Map<UUID, byte[]> viewers = new HashMap<>();
        byte[] previous, lastPersisted;
        Board live, cachedBoard;

        void update(byte[] data) {
            receipt = ticks;
            if (!Arrays.equals(data, saved)) {
                saved = data;
                live = cachedBoard = null;
            }
        }

        Channel(UUID owner, UUID id, byte[] saved) {
            this.owner = owner;
            this.id = id;
            this.saved = saved;
            receipt = ticks;
        }
    }

    public static void changed(DashboardTile tile, boolean present) {
        if (tile.getWorldObj() == null || tile.getWorldObj().isRemote) return;
        generation++;
        if (!present && tile.channel != null) pending.remove(tile.channel.id);
        if (present && tile.channel != null) walls.add(tile);
        else walls.remove(tile);
    }

    public static void clear() {
        walls.clear();
        pages.clear();
        pending.clear();
        PlayerPages.clear();
        Server.QUEUE.clear();
        generation++;
        ticks = 0;
    }

    public static void open(EntityPlayerMP player, DashboardTile tile) {
        WallShape<DashboardTile> shape = tile.shape(generation);
        Reply r = new Reply(OPEN, new UUID(0, 0));
        r.x = tile.xCoord;
        r.y = tile.yCoord;
        r.z = tile.zCoord;
        r.dim = player.dimension;
        if (shape != null) {
            r.w = shape.width();
            r.h = shape.height();
            for (DashboardTile member : shape.members) if (member.channel != null) {
                r.id = member.channel.id;
                break;
            }
        }
        r.text = !player.getUniqueID()
            .equals(tile.owner) ? "locked" : shape == null ? "invalid" : "choose";
        r.send(player);
    }

    private static void status(EntityPlayerMP player, String text) {
        Reply reply = new Reply(STATUS, player.getUniqueID());
        reply.text = text;
        reply.send(player);
    }

    public static void handle(EntityPlayerMP player, Request request) {
        if (!PlayerRequestQueue.isOnline(player)) return;
        UUID owner = player.getUniqueID();
        World world = player.worldObj;
        if (request.action == OFFLINE) {
            if (request.dim == player.dimension) MonitoringProfiles.get(world)
                .dashboardOfflineSetting(owner, player.dimension, request.w == 1);
            return;
        }
        if (request.action == UPDATE) {
            Channel c = pending.get(request.id);
            if (c == null || !owner.equals(c.owner) || player.dimension != c.dimension) return;
            pending.remove(request.id);
            if (request.data.length == 0) {
                c.receipt = ticks;
                return;
            }
            if (validate(owner, request)) c.update(request.data);
            return;
        }
        if (request.action == REVOKE) {
            pages.remove(owner);
            PlayerPages.revoke(owner);
            if (pages.isEmpty()) ReadonlyWebService.stopLocal();
            status(player, "revoked");
            return;
        }
        if (request.action == CLEAR || request.action == MOUNT) {
            if (request.dim != player.dimension
                || player.getDistanceSq(request.x + .5, request.y + .5, request.z + .5) > 64
                || !world.blockExists(request.x, request.y, request.z)
                || !(world.getTileEntity(request.x, request.y, request.z) instanceof DashboardTile tile)
                || !owner.equals(tile.owner)) return;
            WallShape<DashboardTile> shape = tile.shape(generation);
            if (shape == null) {
                status(player, "invalid");
                return;
            }
            if (request.action == MOUNT && !validate(owner, request)) {
                status(player, "large");
                return;
            }
            for (DashboardTile member : shape.members) if (member.channel != null) {
                walls.remove(member);
                pending.remove(member.channel.id);
                member.channel = null;
                member.markDirty();
            }
            if (request.action == MOUNT) {
                tile.channel = new Channel(owner, request.id, request.data);
                walls.add(tile);
                tile.markDirty();
            }
            generation++;
            status(player, request.action == MOUNT ? "mounted" : "cleared");
            return;
        }
        if (!validate(owner, request)) {
            status(player, "large");
            return;
        }
        MinecraftServer server = MinecraftServer.getServer();
        boolean local = request.action == LOCAL;
        if (local && (server.isDedicatedServer() || !player.getCommandSenderName()
            .equals(server.getServerOwner()))) {
            status(player, "localOnly");
            return;
        }
        try {
            String origin = local ? ReadonlyWebService.localOrigin() : PlayerPages.origin(Config.dashboardPublicOrigin);
            if (!local && !Config.monitorWebEnabled) throw new IllegalArgumentException();
            if (!ReadonlyWebService.isRunning()) throw new IllegalArgumentException();
            Channel c = new Channel(owner, request.id, request.data);
            c.dimension = player.dimension;
            Reply r = new Reply(LINK, c.id);
            r.text = PlayerPages.open(owner, origin, Config.monitorWebMaxDashboards);
            pages.put(owner, c);
            r.send(player);
        } catch (java.io.IOException | IllegalArgumentException e) {
            status(player, "disabled");
        }
    }

    private static boolean validate(UUID owner, Request request) {
        Board validated = Board.decode(request.data, true);
        if (validated == null) return false;
        if (validated.cards.stream()
            .noneMatch(card -> "WIRELESS".equals(card.kind) || "HISTORY".equals(card.kind))) return true;
        UUID account = com.miaokatze.gtswn.common.panel.NetworkInfoDataStore.resolveAccountReadOnly(owner);
        for (Board.Card card : validated.cards) if ("WIRELESS".equals(card.kind) || "HISTORY".equals(card.kind))
            card.key = account == null ? "" : account.toString();
        try {
            request.data = validated.encode(true);
            return true;
        } catch (IllegalArgumentException large) {
            return false;
        }
    }

    public static void tick() {
        if (++ticks % 5 != 0 || walls.isEmpty() && pages.isEmpty()) return;
        pending.values()
            .removeIf(c -> ticks - c.demandTick >= 40);
        if (ticks % 40 != 0 && (walls.isEmpty() || walls.iterator()
            .next().channel.next > ticks)) return;
        MinecraftServer server = MinecraftServer.getServer();
        Map<UUID, EntityPlayerMP> online = new HashMap<>();
        for (Object o : server.getConfigurationManager().playerEntityList)
            if (o instanceof EntityPlayerMP p) online.put(p.getUniqueID(), p);
        // Spread up to 128 nearby displays across eight slices instead of one large encoding burst.
        int budget = Math.min(16, (walls.size() + 7) / 8);
        if (ticks % 40 == 0) for (Channel c : pages.values()) {
            if (!PlayerPages.active(c.owner)) continue;
            World world = DimensionManager.getWorld(c.dimension);
            if (world == null) continue;
            Board board = refresh(c, world, online.get(c.owner), true);
            if (board != null) PlayerPages.publish(c.owner, board);
        }
        if (online.isEmpty()) return;
        Iterator<DashboardTile> it = walls.iterator();
        List<DashboardTile> rotated = new ArrayList<>();
        while (it.hasNext() && budget > 0) {
            DashboardTile tile = it.next();
            World world = tile.getWorldObj();
            if (tile.isInvalid() || tile.channel == null
                || DimensionManager.getWorld(world.provider.dimensionId) != world) {
                it.remove();
                continue;
            }
            if (tile.channel.next > ticks) break;
            it.remove();
            rotated.add(tile);
            tile.channel.next = ticks + 40;
            budget--;
            if (world.playerEntities.isEmpty()) continue;
            // A 64 x 64 wall has a maximum half diagonal below 46 blocks.
            if (world.getClosestPlayer(tile.xCoord + .5, tile.yCoord + .5, tile.zCoord + .5, 142) == null) continue;
            WallShape<DashboardTile> s = tile.shape(generation);
            if (s == null) continue;
            Channel c = tile.channel;
            if (tile.conflict) continue;
            int f = tile.getBlockMetadata();
            int x = tile.xCoord + s.left * RIGHT_X[f], y = tile.yCoord + s.top * DOWN_Y[f],
                z = tile.zCoord + s.left * RIGHT_Z[f] + s.top * DOWN_Z[f];
            double cx = x + .5 + (s.width() - 1) * RIGHT_X[f] * .5, cy = y + .5 + (s.height() - 1) * DOWN_Y[f] * .5,
                cz = z + .5 + ((s.width() - 1) * RIGHT_Z[f] + (s.height() - 1) * DOWN_Z[f]) * .5;
            List<EntityPlayerMP> viewers = new ArrayList<>();
            for (Object o : world.playerEntities)
                if (o instanceof EntityPlayerMP p && p.getDistanceSq(cx, cy, cz) <= 96 * 96) viewers.add(p);
            c.viewers.keySet()
                .removeIf(id -> !viewers.contains(online.get(id)));
            if (viewers.isEmpty()) continue;
            c.dimension = world.provider.dimensionId;
            Board prior = c.live == null ? c.cachedBoard : c.live;
            Board board = refresh(c, world, online.get(c.owner), false);
            if (board == null) continue;
            if (c.lastPersisted != c.saved) {
                tile.markDirty();
                c.lastPersisted = c.saved;
            }
            if (prior != board || c.previous == null) {
                byte[] frame;
                try {
                    frame = board.encode(false);
                } catch (IllegalArgumentException oversized) {
                    continue;
                }
                if (!Arrays.equals(frame, c.previous)) c.previous = frame;
            }

            boolean refreshFrame = ticks - c.lastFull >= 200;
            if (refreshFrame) c.lastFull = ticks;
            for (EntityPlayerMP p : viewers) {
                boolean same = c.viewers.put(p.getUniqueID(), c.previous) == c.previous;
                Reply r = new Reply(same && !refreshFrame ? KEEP : DISPLAY, c.id);
                r.dim = c.dimension;
                r.x = x;
                r.y = y;
                r.z = z;
                r.face = f;
                r.w = s.width();
                r.h = s.height();
                if (r.action == DISPLAY) r.data = c.previous;
                r.send(p);
            }
        }
        walls.addAll(rotated);
    }

    private static Board refresh(Channel c, World world, EntityPlayerMP owner, boolean web) {
        if (owner != null && owner.dimension == c.dimension) {
            c.demandTick = ticks;
            pending.put(c.id, c);
            Reply demand = new Reply(DEMAND, c.id);
            demand.dim = c.dimension;
            demand.send(owner);
        }
        boolean cached = owner == null || owner.dimension != c.dimension || ticks - c.receipt > 100;
        if (!cached && c.live != null) return c.live;
        MonitoringProfiles profiles = cached ? MonitoringProfiles.getIfPresent(world) : null;
        if (cached && c.cachedBoard != null
            && (profiles == null || !profiles.dashboardOffline(c.owner, c.dimension, c.cachedBoard.offline)))
            return c.cachedBoard;
        Board board = Board.decode(c.saved, true);
        if (board == null) return null;
        if (!cached) {
            c.live = board;
            c.cachedBoard = null;
        } else {
            c.live = null;
            for (Board.Card card : board.cards) card.cached = true;
            if (profiles == null ? board.offline : profiles.dashboardOffline(c.owner, c.dimension, board.offline)) {
                c.cachedBoard = null;
                OfflineReadings.refresh(world, c.owner, board, web);
            } else c.cachedBoard = board;
        }
        return board;
    }
}
