// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** 服务端→客户端 响应包：携带玩家无线电网 EU 余额字符串。 */
public class PacketResponseWirelessEU implements IMessage {

    /** EU 字符串（{@code BigInteger.toString()}，自带符号与十进制） */
    private String euStr;
    long requestToken;

    /** Forge 反射无参构造（反序列化时必需） */
    public PacketResponseWirelessEU() {}

    public PacketResponseWirelessEU(String euStr) {
        this.euStr = euStr;
    }

    public PacketResponseWirelessEU(String euStr, long requestToken) {
        this.euStr = euStr;
        this.requestToken = requestToken;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        // 1.7.10 用 ByteBufUtils.readUTF8String 读写字符串
        euStr = null;
        requestToken = 0;
        try {
            String value = ByteBufUtils.readUTF8String(buf);
            if (buf.readableBytes() != 0 && buf.readableBytes() != 8) return;
            if (buf.isReadable()) {
                requestToken = buf.readLong();
                if (requestToken <= 0) return;
            }
            euStr = value;
        } catch (RuntimeException invalid) {
            euStr = null;
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        ByteBufUtils.writeUTF8String(buf, euStr);
        if (requestToken != 0) buf.writeLong(requestToken);
    }

    /** 客户端处理：委托给 {@link com.miaokatze.gtswn.main.CommonProxy#handleResponseEU}。 */
    public static class Handler implements IMessageHandler<PacketResponseWirelessEU, IMessage> {

        @Override
        public IMessage onMessage(PacketResponseWirelessEU message, MessageContext ctx) {
            // 包注册在 CLIENT，但防御性校验 side 避免异常场景
            if (ctx.side.isServer()) {
                return null;
            }
            // 委托给 @SidedProxy：服务端调用 CommonProxy 空实现，客户端调用 ClientProxy 实际处理
            if (message.euStr != null)
                GTSimpleWirelessNetwork.proxy.handleResponseEU(message.euStr, message.requestToken, ctx.netHandler);
            return null;
        }
    }
}
