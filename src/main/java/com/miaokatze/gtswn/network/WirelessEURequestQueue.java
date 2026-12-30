// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.items.PortableWirelessNetworkMonitor;
import com.miaokatze.gtswn.common.util.PlayerRequestQueue;

import baubles.api.BaublesApi;

/** 无线 EU 查询请求的待处理队列（v1.6.19）。 */
public final class WirelessEURequestQueue extends PlayerRequestQueue<WirelessEURequestQueue.Request> {

    private static final WirelessEURequestQueue INSTANCE = new WirelessEURequestQueue();

    private WirelessEURequestQueue() {}

    /** Netty 线程入队（仅缓存玩家引用与拥有者 UUID，主线程 drain 时再查询回包） */
    public static void enqueue(EntityPlayerMP player, String ownerUUID) {
        enqueue(player, ownerUUID, 0);
    }

    public static void enqueue(EntityPlayerMP player, String ownerUUID, long requestToken) {
        if (ownerUUID != null) {
            INSTANCE.offer(player, new Request(player, ownerUUID, requestToken));
        }
    }

    /** 主线程每 tick 最多处理 64 条查询。 */
    public static void drain() {
        INSTANCE.drainAtMost(64);
    }

    public static void onLogout(EntityPlayerMP player) {
        INSTANCE.discardPlayer(player);
    }

    public static void clear() {
        INSTANCE.clearPending();
    }

    @Override
    protected EntityPlayerMP playerOf(Request request) {
        return request.player;
    }

    /** 主线程处理单条：校验在线与持有（B2-03）后查询回包；掉线/格式异常静默丢弃 */
    @Override
    protected void process(Request request) {
        try {
            if (!isOnline(request.player)) {
                return;
            }
            UUID ownerId = UUID.fromString(request.ownerUUID);
            // B2-03 持有校验：仅当请求玩家实际持有绑定到该 UUID 的便携监测终端时才查询回发，
            // 封死「仅凭枚举他人 UUID 即可读取其无线电网余额」的信息泄露面；
            // 不持有（含终端已转移/丢弃）时静默丢弃，客户端下轮轮询重试
            if (!holdsMonitorFor(request.player, request.ownerUUID, ownerId)) {
                com.miaokatze.gtswn.network.telemetry.TelemetryTransport
                    .cancel(request.player, "wireless-eu:" + request.ownerUUID);
                if (com.miaokatze.gtswn.network.telemetry.MonitorCapabilities
                    .serverSupports(request.player, com.miaokatze.gtswn.network.telemetry.MonitorCapabilities.PORTABLE))
                    GTSWNPacketHandler.NETWORK
                        .sendTo(new PacketResponseWirelessEU("$gtswn:denied", request.requestToken), request.player);
                return;
            }
            com.miaokatze.gtswn.common.monitoring.NativeWirelessEUSnapshot sample = com.miaokatze.gtswn.common.monitoring.NativeWirelessEUSnapshot
                .read(request.player.worldObj, ownerId);
            if (sample == null) return;
            boolean qualified = com.miaokatze.gtswn.network.telemetry.MonitorCapabilities
                .serverSupports(request.player, com.miaokatze.gtswn.network.telemetry.MonitorCapabilities.EU_SOURCE);
            String payload = qualified ? com.miaokatze.gtswn.common.monitoring.WirelessEUPayload.encode(sample)
                : sample.amount.toString();
            if (payload == null) return;
            PacketResponseWirelessEU response = new PacketResponseWirelessEU(payload, request.requestToken);
            if (qualified) com.miaokatze.gtswn.network.telemetry.TelemetryTransport.offer(
                request.player,
                "wireless-eu:" + request.ownerUUID,
                response,
                () -> holdsMonitorFor(request.player, request.ownerUUID, ownerId) && sample.account
                    .equals(com.miaokatze.gtswn.common.panel.NetworkInfoDataStore.resolveAccount(ownerId)),
                null);
            else GTSWNPacketHandler.NETWORK.sendTo(response, request.player);
        } catch (RuntimeException ignored) {
            // 玩家掉线/格式异常：静默丢弃，客户端下轮轮询
        }
    }

    /** 持有校验（B2-03）：扫描玩家主手 → Baubles 饰品栏 → 主背包（0-35），槽位口径与客户端 */
    private static boolean holdsMonitorFor(EntityPlayerMP player, String ownerUUID, UUID ownerId) {
        if (ownerUUID == null || ownerUUID.isEmpty()) {
            return false;
        }
        if (matchesMonitor(player, player.getHeldItem(), ownerUUID, ownerId)) {
            return true;
        }
        // --- 饰品栏扫描（Baubles 不存在时安全降级，与客户端 scanMonitorInInventory 同款 try/NoClassDefFoundError） ---
        try {
            IInventory baubles = BaublesApi.getBaubles(player);
            if (baubles != null) {
                for (int i = 0; i < baubles.getSizeInventory(); i++) {
                    if (matchesMonitor(player, baubles.getStackInSlot(i), ownerUUID, ownerId)) {
                        return true;
                    }
                }
            }
        } catch (NoClassDefFoundError ignored) {
            // Baubles 未安装，跳过饰品栏扫描
        }
        // --- 主背包扫描（0-35） ---
        for (int i = 0; i < player.inventory.mainInventory.length; i++) {
            if (matchesMonitor(player, player.inventory.mainInventory[i], ownerUUID, ownerId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 检查单个槽位：是绑定到指定 UUID 的便携监测终端则命中（NBT 键名引用物品侧 public 常量）。
     */
    private static boolean matchesMonitor(EntityPlayerMP player, ItemStack stack, String ownerUUID, UUID ownerId) {
        if (stack == null || stack.stackTagCompound == null) {
            return false;
        }
        if (!(stack.getItem() instanceof PortableWirelessNetworkMonitor)) {
            return false;
        }
        return stack.stackTagCompound.hasKey(PortableWirelessNetworkMonitor.NBT_OWNER_UUID)
            && ownerUUID.equals(stack.stackTagCompound.getString(PortableWirelessNetworkMonitor.NBT_OWNER_UUID))
            && com.miaokatze.gtswn.common.monitoring.MonitoringProfiles.get(player.worldObj)
                .canReadPortableEU(
                    player.getUniqueID(),
                    stack,
                    com.miaokatze.gtswn.common.panel.NetworkInfoDataStore.resolveAccount(ownerId));
    }

    static final class Request {

        private final EntityPlayerMP player;
        private final String ownerUUID;
        private final long requestToken;

        private Request(EntityPlayerMP player, String ownerUUID, long requestToken) {
            this.player = player;
            this.ownerUUID = ownerUUID;
            this.requestToken = requestToken;
        }
    }
}
