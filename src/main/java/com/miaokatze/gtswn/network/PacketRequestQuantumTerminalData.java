// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import net.minecraft.entity.player.EntityPlayerMP;

import com.miaokatze.gtswn.common.performance.PerformanceAudit;
import com.miaokatze.gtswn.common.quantum.QuantumTerminalRequestQueue;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** 客户端→服务端 请求包：请求刷新 ME 网络量子终端的显示数据（discriminator = 5）。 */
public class PacketRequestQuantumTerminalData implements IMessage {

    /** Forge 反射无参构造（反序列化时必需） */
    public PacketRequestQuantumTerminalData() {}

    @Override
    public void fromBytes(ByteBuf buf) {
        // 无字段（规划 §6：服务端取 ctx 玩家手持）
    }

    @Override
    public void toBytes(ByteBuf buf) {
        // 无字段
    }

    /** 服务端处理：仅入队，不在 Netty 线程装配。 */
    public static class Handler implements IMessageHandler<PacketRequestQuantumTerminalData, IMessage> {

        @Override
        public IMessage onMessage(PacketRequestQuantumTerminalData msg, MessageContext ctx) {
            // v1.6.19：性能审计——C→S 包计数（discriminator 5）
            if (PerformanceAudit.enabled()) PerformanceAudit.recordPacketReceived(5);
            // 1.7.10 API：经 ctx.getServerHandler().playerEntity 取得请求方玩家
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            QuantumTerminalRequestQueue.enqueue(player);
            return null;
        }
    }
}
