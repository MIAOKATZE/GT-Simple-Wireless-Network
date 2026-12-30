// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import java.nio.charset.StandardCharsets;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.performance.PerformanceAudit;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

public class PacketUpdateNetworkInfoPanelConfig implements IMessage {

    /** 常规 EU 图表配置（对应 TileEntity.applyChartConfig） */
    public static final int ACTION_CHART_CONFIG = -1;
    /** AE 图表配置（对应 TileEntity.applyAEChartConfig） */
    public static final int ACTION_AE_CHART_CONFIG = -2;

    // === AE 实时监控配置 action 常量（v1.5.8）===
    public static final int ACTION_AE_MONITOR_FONT_SIZE_MINUS = 30;
    public static final int ACTION_AE_MONITOR_FONT_SIZE_PLUS = 31;
    public static final int ACTION_AE_MONITOR_BOLD_TOGGLE = 32;
    public static final int ACTION_AE_MONITOR_RENDER_MODE_TOGGLE = 33;
    public static final int ACTION_AE_MONITOR_ICON_SIZE_MINUS = 34;
    public static final int ACTION_AE_MONITOR_ICON_SIZE_PLUS = 35;

    private static final int MIN_PAYLOAD_BYTES = 16;
    private static final int MAX_CHART_CONFIG_BYTES = 4096;
    private static final int MAX_PAYLOAD_BYTES = MIN_PAYLOAD_BYTES + 2 + MAX_CHART_CONFIG_BYTES;

    private int x;
    private int y;
    private int z;
    private int action;
    private String chartConfig = "";
    private boolean valid = true;

    public PacketUpdateNetworkInfoPanelConfig() {}

    public PacketUpdateNetworkInfoPanelConfig(int x, int y, int z, int action) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.action = action;
    }

    public PacketUpdateNetworkInfoPanelConfig(int x, int y, int z, String chartConfig) {
        this(x, y, z, chartConfig, false);
    }

    public PacketUpdateNetworkInfoPanelConfig(int x, int y, int z, String chartConfig, boolean aeConfig) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.action = aeConfig ? ACTION_AE_CHART_CONFIG : ACTION_CHART_CONFIG;
        this.chartConfig = chartConfig == null ? "" : chartConfig;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        valid = false;
        chartConfig = "";
        try {
            int readable = buf.readableBytes();
            if (readable < MIN_PAYLOAD_BYTES || readable > MAX_PAYLOAD_BYTES) {
                return;
            }
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            action = buf.readInt();
            if (buf.isReadable()) {
                chartConfig = readBoundedUtf8(buf, MAX_CHART_CONFIG_BYTES);
            }
            if (buf.isReadable()) {
                chartConfig = "";
                return;
            }
            valid = true;
        } catch (RuntimeException malformed) {
            valid = false;
            chartConfig = "";
        }
    }

    private static String readBoundedUtf8(ByteBuf buf, int maxBytes) {
        int byteLen = ByteBufUtils.readVarInt(buf, 2);
        if (byteLen < 0 || byteLen > maxBytes || byteLen > buf.readableBytes()) {
            throw new IllegalArgumentException("Invalid chartConfig UTF-8 byte length: " + byteLen);
        }
        if (byteLen == 0) {
            return "";
        }
        byte[] bytes = new byte[byteLen];
        buf.readBytes(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeInt(action);
        ByteBufUtils.writeUTF8String(buf, chartConfig == null ? "" : chartConfig);
    }

    public static class Handler implements IMessageHandler<PacketUpdateNetworkInfoPanelConfig, IMessage> {

        @Override
        public IMessage onMessage(PacketUpdateNetworkInfoPanelConfig message, MessageContext ctx) {
            if (!ctx.side.isServer() || !message.valid) {
                return null;
            }
            // v1.6.19：性能审计——C→S 包计数（discriminator 2）
            if (PerformanceAudit.enabled()) PerformanceAudit.recordPacketReceived(2);
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) {
                return null;
            }
            // B07（吸收 B2-01）：Netty 线程只做 8 格距离快筛 + 入队，世界态修改由
            // PanelActionQueue 在主线程 drain 复验（在线/距离/TE 类型）后执行
            World world = player.worldObj;
            if (world == null || player.getDistanceSq(message.x + 0.5D, message.y + 0.5D, message.z + 0.5D) > 64D) {
                return null;
            }
            PanelActionQueue
                .enqueueConfig(player, message.x, message.y, message.z, message.action, message.chartConfig);
            return null;
        }
    }
}
