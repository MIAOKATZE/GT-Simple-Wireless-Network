// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.quantum.QuantumNetworkData;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** 服务端→客户端 同步包：推送 ME 网络量子终端的网络快照（discriminator = 6）。 */
public class PacketSyncQuantumTerminalData implements IMessage {

    /** 网络快照数据（fromBytes 重建；客户端经 getter 读取） */
    private QuantumNetworkData data;
    private boolean globalSafetyEnabled;
    private boolean canChangeNetworkSafety;
    private long networkSafetyRequestToken;

    /** Forge 反射无参构造（反序列化时必需） */
    public PacketSyncQuantumTerminalData() {}

    public PacketSyncQuantumTerminalData(QuantumNetworkData data) {
        this(data, data.globalSafetyEnabled, data.canChangeNetworkSafety, data.networkSafetyRequestToken);
    }

    /** Player capabilities belong to this response, never to the shared anchor cache. */
    public PacketSyncQuantumTerminalData(QuantumNetworkData data, boolean globalSafetyEnabled,
        boolean canChangeNetworkSafety, long networkSafetyRequestToken) {
        this.data = data;
        this.globalSafetyEnabled = globalSafetyEnabled;
        this.canChangeNetworkSafety = canChangeNetworkSafety;
        this.networkSafetyRequestToken = networkSafetyRequestToken;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(data.online);
        buf.writeInt(data.anchorDim);
        buf.writeInt(data.anchorX);
        buf.writeInt(data.anchorY);
        buf.writeInt(data.anchorZ);
        buf.writeInt(data.totalChannels);
        buf.writeInt(data.usedChannels);
        buf.writeDouble(data.avgPowerUsage);
        buf.writeDouble(data.avgPowerInjection);
        buf.writeDouble(data.storedPower);
        buf.writeDouble(data.maxStoredPower);
        buf.writeDouble(data.itemBytesUsed);
        buf.writeDouble(data.itemBytesTotal);
        buf.writeDouble(data.fluidBytesUsed);
        buf.writeDouble(data.fluidBytesTotal);
        buf.writeDouble(data.essentiaBytesUsed);
        buf.writeDouble(data.essentiaBytesTotal);
        buf.writeBoolean(data.powerInfinite);
        buf.writeInt(data.totalMachines);
        // 设备条目：entryCount + entryCount × { ItemStack, int }
        buf.writeInt(data.entries.size());
        for (QuantumNetworkData.DeviceEntry entry : data.entries) {
            ByteBufUtils.writeItemStack(buf, entry.icon);
            buf.writeInt(entry.count);
        }
        // v1.6.9：末尾追加 quantumNodeCount（保持向后兼容，旧客户端读取时多出 4 字节被丢弃）
        buf.writeInt(data.quantumNodeCount);
        // v1.6.15：末尾追加无限频道标志，旧客户端会忽略多出的 1 字节
        buf.writeBoolean(data.channelsInfinite);
        buf.writeInt(data.incorporationCount);
        buf.writeInt(data.incorporationChannels);
        buf.writeBoolean(globalSafetyEnabled);
        buf.writeBoolean(data.networkSafetyEnabled);
        buf.writeBoolean(canChangeNetworkSafety);
        ByteBufUtils.writeUTF8String(buf, data.networkSafetyIdentity);
        buf.writeLong(networkSafetyRequestToken);
        buf.writeBoolean(data.managementOnly);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        QuantumNetworkData d = new QuantumNetworkData();
        d.online = buf.readBoolean();
        d.anchorDim = buf.readInt();
        d.anchorX = buf.readInt();
        d.anchorY = buf.readInt();
        d.anchorZ = buf.readInt();
        d.totalChannels = buf.readInt();
        d.usedChannels = buf.readInt();
        d.avgPowerUsage = buf.readDouble();
        d.avgPowerInjection = buf.readDouble();
        d.storedPower = buf.readDouble();
        d.maxStoredPower = buf.readDouble();
        d.itemBytesUsed = buf.readDouble();
        d.itemBytesTotal = buf.readDouble();
        d.fluidBytesUsed = buf.readDouble();
        d.fluidBytesTotal = buf.readDouble();
        d.essentiaBytesUsed = buf.readDouble();
        d.essentiaBytesTotal = buf.readDouble();
        d.powerInfinite = buf.readBoolean();
        d.totalMachines = buf.readInt();
        int entryCount = buf.readInt();
        // 防御性上限：异常包体的 entryCount 不应导致内存暴涨（与装配端 MAX_ENTRIES 一致留余量）
        entryCount = Math.min(entryCount, QuantumNetworkData.MAX_ENTRIES);
        for (int i = 0; i < entryCount; i++) {
            ItemStack icon = ByteBufUtils.readItemStack(buf);
            int count = buf.readInt();
            if (icon != null && icon.getItem() != null) {
                d.entries.add(new QuantumNetworkData.DeviceEntry(icon, count));
            }
        }
        // v1.6.9：防御性读取 quantumNodeCount（防新客户端读旧服务端包越界崩溃）
        if (buf.readableBytes() >= 4) {
            d.quantumNodeCount = buf.readInt();
        }
        // v1.6.15：旧服务端没有该字段时保留默认 false
        if (buf.readableBytes() >= 1) {
            d.channelsInfinite = buf.readBoolean();
        }
        if (buf.readableBytes() >= 8) {
            d.incorporationCount = buf.readInt();
            d.incorporationChannels = buf.readInt();
        }
        // Old payloads retain local safety=false and capability=false.
        if (buf.readableBytes() >= 3) {
            d.globalSafetyEnabled = buf.readBoolean();
            d.networkSafetyEnabled = buf.readBoolean();
            d.canChangeNetworkSafety = buf.readBoolean();
            if (buf.isReadable()) d.networkSafetyIdentity = ByteBufUtils.readUTF8String(buf);
            if (buf.readableBytes() >= 8) d.networkSafetyRequestToken = buf.readLong();
            if (buf.isReadable()) d.managementOnly = buf.readBoolean();
        }
        this.data = d;
    }

    /** @return 网络快照数据（客户端读取用） */
    public QuantumNetworkData getData() {
        return data;
    }

    /** 客户端处理：委托给 {@link com.miaokatze.gtswn.main.CommonProxy#handleSyncQuantumTerminalData}。 */
    public static class Handler implements IMessageHandler<PacketSyncQuantumTerminalData, IMessage> {

        @Override
        public IMessage onMessage(PacketSyncQuantumTerminalData msg, MessageContext ctx) {
            // 包注册在 CLIENT，但防御性校验 side 避免异常场景
            if (ctx.side.isServer()) {
                return null;
            }
            // 委托给 @SidedProxy：服务端调用 CommonProxy 空实现，客户端调用 ClientProxy 实际处理
            GTSimpleWirelessNetwork.proxy.handleSyncQuantumTerminalData(msg);
            return null;
        }
    }
}
