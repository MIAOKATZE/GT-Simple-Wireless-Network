// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.util.PlayerRequestQueue;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Alt 拆机标记待处理队列（v1.8.22 起；v1.8.23 入队来源改为客户端持续标记包，照
 * {@link NodeRevealRequestQueue} 的「Netty 入队 → 主线程 drain」模式）：包 14 的
 * Map 写入与时间基准读取全部归位服务端主线程。
 * <p>
 * 设计取舍（与 NodeRevealRequestQueue 一致）：
 * <ul>
 * <li><b>自宿主 drain</b>：本类自带 @SubscribeEvent ServerTickEvent(END) 监听
 * （1.7.10 该事件挂 FML 总线），{@code CommonProxy.preInit} 与既有队列同址注册一次</li>
 * <li><b>主线程 Map</b>：{@link #MARKED} 只由主线程 drain 写 / {@link #isMarked} 读
 * （消费方覆盖板拆机事件处理器亦在服务端主线程），无并发竞争面</li>
 * <li><b>TTL 20t</b>：值 = overworld {@code getTotalWorldTime()} + 20。客户端按住
 * Alt+扳手期间每 5t 持续发包（v1.8.23 起为持续标记，取代 v1.8.22 的按下沿单发），
 * 标记最迟在拆除动作前 5t 已入表，END phase drain 写入与即时破坏无同 tick 竞态；
 * 20t 后自动失效，玩家松开 Alt 约 1 秒后再挖即回到普通路径，不会把一次按键错误地
 * 放大成长期状态</li>
 * <li><b>在线复验</b>：drain 时 playerNetServerHandler 为空（已断线）的条目直接丢弃</li>
 * </ul>
 * 空 Map 常态零开销：无标记时 drain 仅一次空队列 poll + 空遍历。
 */
public final class LinkNodeDismantleMarkerQueue {

    /** 待处理请求队列（仅缓存玩家引用，主线程 drain 时再复验在线） */
    private static final MarkerQueue PENDING = new MarkerQueue();

    /** 已标记玩家 UUID → 原连接及过期时刻（overworld 总 tick + 20）；仅服务端主线程读写 */
    private static final Map<UUID, Mark> MARKED = new HashMap<>();

    /** 标记 TTL（tick）：覆盖一次左键挖掘周期，超出自动失效 */
    private static final long MARK_TTL_TICKS = 20L;

    private LinkNodeDismantleMarkerQueue() {}

    /**
     * 注册自宿主 tick 监听（CommonProxy.preInit 与 {@code NodeRevealRequestQueue.register()}
     * 同址调用一次）。
     */
    public static void register() {
        FMLCommonHandler.instance()
            .bus()
            .register(new LinkNodeDismantleMarkerQueue());
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue
            .registerEndHook("LinkNodeDismantleMarkerQueue", LinkNodeDismantleMarkerQueue::drain);
    }

    /** Netty 线程入队：包 14 Alt 拆机标记（只带玩家引用，Map 写入留给主线程） */
    public static void enqueue(EntityPlayerMP player) {
        PENDING.enqueue(player);
    }

    /**
     * 主线程读：该玩家当前是否持有有效 Alt 拆机标记。
     * 读时惰性剪过期（双保险；drain 每 tick 也剪，正常情况此处恒干净）。
     */
    public static boolean isMarked(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        Mark mark = MARKED.get(playerId);
        if (mark == null) {
            return false;
        }
        if (nowTicks() >= mark.deadline || !PlayerRequestQueue.isOnline(mark.player)) {
            pruneExpired();
            return false;
        }
        return true;
    }

    /** ServerTickEvent END phase 主线程排空（由 ServerTickTaskQueue 统一调度）：先剪过期，再写新标记 */
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        drain();
    }

    public static void clearServerState() {
        PENDING.clear();
        MARKED.clear();
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.player instanceof EntityPlayerMP) PENDING.discardPlayer((EntityPlayerMP) event.player);
        Mark mark = MARKED.get(event.player.getUniqueID());
        if (mark != null && mark.player == event.player) MARKED.remove(event.player.getUniqueID());
    }

    /** One no-payload Alt-held refresh per connection; keep later players ahead of a sender's next refresh. */
    private static void drain() {
        pruneExpired();
        PENDING.drain();
    }

    private static final class Mark {

        final EntityPlayerMP player;
        final long deadline;

        Mark(EntityPlayerMP player, long deadline) {
            this.player = player;
            this.deadline = deadline;
        }
    }

    private static final class MarkerQueue extends PlayerRequestQueue<EntityPlayerMP> {

        void enqueue(EntityPlayerMP player) {
            offer(player, player);
        }

        void clear() {
            clearPending();
        }

        @Override
        protected EntityPlayerMP playerOf(EntityPlayerMP player) {
            return player;
        }

        void drain() {
            drainAtMost(64);
        }

        @Override
        protected void process(EntityPlayerMP player) {
            if (isOnline(player)) MARKED.put(player.getUniqueID(), new Mark(player, nowTicks() + MARK_TTL_TICKS));
        }
    }

    /** 当前时间基准：overworld 总 tick（服务端权威；世界未就绪时 0 保证只增不减的保守语义） */
    private static long nowTicks() {
        MinecraftServer server = MinecraftServer.getServer();
        World overworld = (server != null) ? server.worldServerForDimension(0) : null;
        return (overworld != null) ? overworld.getTotalWorldTime() : 0L;
    }

    /** 剪除已过期标记（仅主线程调用；空 Map 早退） */
    private static void pruneExpired() {
        if (MARKED.isEmpty()) {
            return;
        }
        long now = nowTicks();
        Iterator<Map.Entry<UUID, Mark>> it = MARKED.entrySet()
            .iterator();
        while (it.hasNext()) {
            Mark mark = it.next()
                .getValue();
            if (now >= mark.deadline || !PlayerRequestQueue.isOnline(mark.player)) {
                it.remove();
            }
        }
    }
}
