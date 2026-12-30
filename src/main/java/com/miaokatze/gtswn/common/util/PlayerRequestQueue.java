// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

/** 「Netty 入队 → 主线程 drain」玩家请求队列泛型基类（O2-16，原 SWN-OPT-09 方案 Q1）。 */
public abstract class PlayerRequestQueue<P> {

    private static final int MAX_PENDING = 1024;

    /** 待处理请求队列（仅缓存 payload，主线程 drain 时再校验在线/手持） */
    private final ArrayDeque<P> pending = new ArrayDeque<>();

    /** 同一玩家同时只保留一个待处理请求，避免客户端轮询在服务器卡顿时形成请求洪峰。 */
    private final Set<EntityPlayerMP> pendingPlayers = Collections.newSetFromMap(new IdentityHashMap<>());

    /** 从 payload 取请求玩家（drain 出队后用于解除去重门） */
    protected abstract EntityPlayerMP playerOf(P payload);

    /** 入队成功（已过玩家去重门）后的钩子：性能审计计数等，默认无操作 */
    protected void onEnqueued(P payload) {}

    /**
     * 主线程处理单条请求。
     * <p>
     * 异常处理策略整体由子类定义：终端侧装配异常回发离线快照兜底，EU 侧掉线/格式异常静默丢弃。
     */
    protected abstract void process(P payload);

    public boolean isEmpty() {
        synchronized (pending) {
            return pending.isEmpty();
        }
    }

    /**
     * Netty 线程入队（仅缓存 payload，主线程 drain 时再校验在线/手持）。
     * <p>
     * 准入和去重门在同一锁内更新；满队列拒绝新请求，由客户端下轮查询重试。
     */
    protected void offer(EntityPlayerMP player, P payload) {
        synchronized (pending) {
            if (player == null || payload == null || pending.size() >= MAX_PENDING || pendingPlayers.contains(player))
                return;
            pendingPlayers.add(player);
            pending.addLast(payload);
            onEnqueued(payload);
        }
    }

    /** Forget the departing connection, without removing a replacement player's pending request. */
    public final void discardPlayer(EntityPlayerMP player) {
        synchronized (pending) {
            pending.removeIf(payload -> playerOf(payload) == player);
            pendingPlayers.remove(player);
        }
    }

    protected final void clearPending() {
        synchronized (pending) {
            pending.clear();
            pendingPlayers.clear();
        }
    }

    /** Stops after a fixed number of requests even if Netty keeps replenishing the queue. */
    protected void drainAtMost(int budget) {
        for (int i = 0; i < budget; i++) {
            P payload;
            synchronized (pending) {
                payload = pending.pollFirst();
                if (payload == null) return;
                pendingPlayers.remove(playerOf(payload));
            }
            process(payload);
        }
    }

    /** Main-thread identity check: a retained player reference does not prove the connection is still current. */
    public static boolean isOnline(EntityPlayerMP player) {
        return isCurrentConnection(player, false);
    }

    /** Actions may explicitly retain their historical death policy, but never a closed/replaced connection. */
    public static boolean isCurrentConnection(EntityPlayerMP player, boolean allowDead) {
        MinecraftServer server = MinecraftServer.getServer();
        return player != null && (allowDead || !player.isDead)
            && player.playerNetServerHandler != null
            && player.playerNetServerHandler.netManager.isChannelOpen()
            && server != null
            && server.getConfigurationManager()
                .func_152612_a(player.getCommandSenderName()) == player;
    }

    /** Bounded per-key coalescing FIFO queue with global and per-player pending caps. */
    public static final class Coalescing<A> {

        private final LinkedHashMap<String, A> pending = new LinkedHashMap<>();
        private final Map<UUID, Integer> counts = new HashMap<>();
        private final int maxPending;
        private final int maxPerPlayer;
        private final Function<A, UUID> playerIdOf;

        public Coalescing(int maxPending, int maxPerPlayer, Function<A, UUID> playerIdOf) {
            this.maxPending = maxPending;
            this.maxPerPlayer = maxPerPlayer;
            this.playerIdOf = playerIdOf;
        }

        public synchronized boolean isEmpty() {
            return pending.isEmpty();
        }

        public synchronized void offer(UUID playerId, String key, A action) {
            int count = counts.getOrDefault(playerId, 0);
            if (!pending.containsKey(key)) {
                if (pending.size() >= maxPending || count >= maxPerPlayer) return;
                counts.put(playerId, count + 1);
            }
            pending.put(key, action);
        }

        public synchronized A poll() {
            Iterator<A> it = pending.values()
                .iterator();
            if (!it.hasNext()) return null;
            A action = it.next();
            it.remove();
            UUID id = playerIdOf.apply(action);
            int count = counts.getOrDefault(id, 1) - 1;
            if (count <= 0) counts.remove(id);
            else counts.put(id, count);
            return action;
        }

        public synchronized void removePlayer(UUID playerId) {
            Iterator<A> it = pending.values()
                .iterator();
            while (it.hasNext()) {
                if (playerId.equals(playerIdOf.apply(it.next()))) it.remove();
            }
            counts.remove(playerId);
        }

        public synchronized void clear() {
            pending.clear();
            counts.clear();
        }
    }
}
