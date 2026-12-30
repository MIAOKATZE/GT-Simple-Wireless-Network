// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;

import com.miaokatze.gtswn.common.performance.PerformanceAudit;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** 客户端→服务端 请求包：请求指定玩家 UUID 的无线电网 EU 余额。 */
public class PacketRequestWirelessEU implements IMessage {

    private static final int MAX_OWNER_CHARS = 64;
    private static final int MAX_OWNER_BYTES = 256;
    private static final int MAX_PAYLOAD_BYTES = 2 + MAX_OWNER_BYTES + 8;

    /** 拥有者 UUID 字符串（来自便携监测终端 NBT 的 OwnerUUID 字段） */
    private String ownerUUID;
    long requestToken;

    /** Forge 反射无参构造（反序列化时必需） */
    public PacketRequestWirelessEU() {}

    public PacketRequestWirelessEU(String ownerUUID) {
        this.ownerUUID = ownerUUID;
    }

    public PacketRequestWirelessEU(String ownerUUID, long requestToken) {
        this.ownerUUID = ownerUUID;
        this.requestToken = requestToken;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        // 1.7.10 用 ByteBufUtils 读写 UTF-8 字符串，先预检字节上限防止任意大分配
        ownerUUID = null;
        requestToken = 0;
        try {
            int readable = buf.readableBytes();
            if (readable < 1 || readable > MAX_PAYLOAD_BYTES) return;
            int ownerBytes = ByteBufUtils.readVarInt(buf, 2);
            if (ownerBytes < 0 || ownerBytes > MAX_OWNER_BYTES || ownerBytes > buf.readableBytes()) return;
            int trailing = buf.readableBytes() - ownerBytes;
            if (trailing != 0 && trailing != 8) return;
            byte[] rawOwner = new byte[ownerBytes];
            buf.readBytes(rawOwner);
            String owner = new String(rawOwner, StandardCharsets.UTF_8);
            if (owner.length() > MAX_OWNER_CHARS) return;
            if (trailing == 8) {
                requestToken = buf.readLong();
                if (requestToken <= 0) {
                    requestToken = 0;
                    return;
                }
            }
            ownerUUID = owner;
        } catch (RuntimeException invalid) {
            ownerUUID = null;
            requestToken = 0;
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        ByteBufUtils.writeUTF8String(buf, ownerUUID);
        if (requestToken != 0) buf.writeLong(requestToken);
    }

    /** 服务端处理：仅入队，不在 Netty 线程直读无线电网。 */
    public static class Handler implements IMessageHandler<PacketRequestWirelessEU, IMessage> {

        @Override
        public IMessage onMessage(PacketRequestWirelessEU message, MessageContext ctx) {
            // v1.6.19：性能审计——C→S 包计数（discriminator 0）
            if (PerformanceAudit.enabled()) PerformanceAudit.recordPacketReceived(0);
            String uuidStr = message.ownerUUID;
            // 空 UUID 静默丢弃，客户端等下个周期重试
            if (uuidStr == null || uuidStr.isEmpty()) {
                return null;
            }

            boolean paged = com.miaokatze.gtswn.network.telemetry.MonitorCapabilities.PAGED_PROBE.equals(uuidStr);
            boolean identity = com.miaokatze.gtswn.network.telemetry.MonitorCapabilities.IDENTITY_PROBE.equals(uuidStr);
            if (paged || identity || com.miaokatze.gtswn.network.telemetry.MonitorCapabilities.PROBE.equals(uuidStr)) {
                com.miaokatze.gtswn.network.telemetry.MonitorCapabilities
                    .enqueue(ctx.getServerHandler().playerEntity, message.requestToken, identity || paged, paged);
                return null;
            }

            // 解析 UUID；非法格式静默丢弃，避免服务端日志被刷屏
            UUID uuid;
            try {
                uuid = UUID.fromString(uuidStr);
            } catch (IllegalArgumentException e) {
                return null;
            }

            // 查询移交主线程：仅入队，由 ServerTickEvent 在主线程 drain 查询并回包
            WirelessEURequestQueue
                .enqueue((EntityPlayerMP) ctx.getServerHandler().playerEntity, uuid.toString(), message.requestToken);
            return null;
        }
    }
}
