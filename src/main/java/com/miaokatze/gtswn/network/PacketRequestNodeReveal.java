// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import net.minecraft.entity.player.EntityPlayerMP;

import com.miaokatze.gtswn.common.performance.PerformanceAudit;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** 客户端→服务端 请求包：手持 {@code WirelessEnergyTap} 蓄力显形请求（discriminator = 11）。 */
public class PacketRequestNodeReveal implements IMessage {

    /** Forge 反射无参构造（反序列化时必需） */
    public PacketRequestNodeReveal() {}

    @Override
    public void fromBytes(ByteBuf buf) {
        // 无字段（服务端取 ctx 玩家）
    }

    @Override
    public void toBytes(ByteBuf buf) {
        // 无字段
    }

    /** 服务端处理：仅入队，不在 Netty 线程装配。 */
    public static class Handler implements IMessageHandler<PacketRequestNodeReveal, IMessage> {

        @Override
        public IMessage onMessage(PacketRequestNodeReveal msg, MessageContext ctx) {
            // 性能审计——C→S 包计数（discriminator 11）
            if (PerformanceAudit.enabled()) PerformanceAudit.recordPacketReceived(11);
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player != null) {
                NodeRevealRequestQueue.enqueue(player);
            }
            return null;
        }
    }
}
