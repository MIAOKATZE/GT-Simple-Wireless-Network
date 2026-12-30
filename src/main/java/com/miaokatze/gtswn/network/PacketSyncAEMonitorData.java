// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.miaokatze.gtswn.common.panel.AEMonitorSample;
import com.miaokatze.gtswn.common.panel.WindowChain;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** 服务端→客户端 同步包：将 AE 走势图样本与实时监控列表最新值推送到客户端信息屏。 */
public class PacketSyncAEMonitorData implements IMessage {

    /**
     * 实时监控 key 数（monitorLatest / monitorAvg300s 合并 key 集）的防御性读取上限（B2-12）。
     * 推导 = 2 × aeMaxMonitoredItems 上限（物品+流体，Config 钳制 1-256）= 2 × 256 = 512。
     */
    private static final int MAX_MONITOR_KEYS = 512;
    public boolean valid;

    /** 目标信息屏坐标 */
    private int x, y, z;

    /** 走势图 key（null 表示无绑定） */
    private String chartKey;

    /** 走势图样本列表 */
    private List<AEMonitorSample> chartSamples;

    /** 实时监控列表各 key 的最新采样值 */
    private Map<String, AEMonitorSample> monitorLatest;

    /** 实时监控列表各 key 的 300s 平均变化率 */
    private Map<String, Double> monitorAvg300s;

    /** Forge 反射无参构造（反序列化时必需） */
    public PacketSyncAEMonitorData() {
        this.chartSamples = new ArrayList<>();
        this.monitorLatest = new HashMap<>();
        this.monitorAvg300s = new HashMap<>();
    }

    public PacketSyncAEMonitorData(int x, int y, int z, String chartKey, List<AEMonitorSample> chartSamples,
        Map<String, AEMonitorSample> monitorLatest, Map<String, Double> monitorAvg300s) {
        this.valid = true;
        this.x = x;
        this.y = y;
        this.z = z;
        this.chartKey = chartKey;
        // 深拷贝，避免外部修改包数据
        this.chartSamples = chartSamples == null ? new ArrayList<>() : new ArrayList<>(chartSamples);
        this.monitorLatest = monitorLatest == null ? new HashMap<>() : new HashMap<>(monitorLatest);
        this.monitorAvg300s = monitorAvg300s == null ? new HashMap<>() : new HashMap<>(monitorAvg300s);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);

        boolean hasChart = chartKey != null;
        buf.writeBoolean(hasChart);
        if (hasChart) {
            ByteBufUtils.writeUTF8String(buf, chartKey);
            buf.writeInt(chartSamples.size());
            for (AEMonitorSample sample : chartSamples) {
                writeSample(buf, sample);
            }
        }

        // O2-20：latest/avg 双 Map 合一上线——同 key 只写一次，flags 标记各段有无
        Set<String> monitorKeys = new HashSet<>();
        monitorKeys.addAll(monitorLatest.keySet());
        monitorKeys.addAll(monitorAvg300s.keySet());
        buf.writeInt(monitorKeys.size());
        for (String key : monitorKeys) {
            ByteBufUtils.writeUTF8String(buf, key);
            AEMonitorSample sample = monitorLatest.get(key);
            Double avg = monitorAvg300s.get(key);
            buf.writeByte((sample != null ? 1 : 0) | (avg != null ? 2 : 0));
            if (sample != null) {
                writeSample(buf, sample);
            }
            if (avg != null) {
                buf.writeDouble(avg);
            }
        }
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        valid = false;
        chartSamples = new ArrayList<>();
        monitorLatest = new HashMap<>();
        monitorAvg300s = new HashMap<>();
        if (buf.readableBytes() < 17 || buf.readableBytes() > 1024 * 1024) return;
        try {
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            if (buf.readBoolean()) {
                chartKey = ByteBufUtils.readUTF8String(buf);
                if (chartKey.length() > 256) return;
                int count = PacketSyncPortableMonitor.count(buf.readInt(), WindowChain.CAPACITY);
                for (int i = 0; i < count; i++) chartSamples.add(readSample(buf));
            } else chartKey = null;
            int count = PacketSyncPortableMonitor.count(buf.readInt(), MAX_MONITOR_KEYS);
            for (int i = 0; i < count; i++) {
                String key = ByteBufUtils.readUTF8String(buf);
                if (key.length() > 256 || monitorLatest.containsKey(key) || monitorAvg300s.containsKey(key)) return;
                int flags = buf.readUnsignedByte();
                if (flags < 1 || flags > 3) return;
                if ((flags & 1) != 0) monitorLatest.put(key, readSample(buf));
                if ((flags & 2) != 0) {
                    double average = buf.readDouble();
                    if (!Double.isFinite(average)) return;
                    monitorAvg300s.put(key, average);
                }
            }
            valid = !buf.isReadable();
        } catch (RuntimeException malformed) {
            chartSamples.clear();
            monitorLatest.clear();
            monitorAvg300s.clear();
        }
    }

    /** 将一个 AEMonitorSample 写入 ByteBuf。 */
    private static void writeSample(ByteBuf buf, AEMonitorSample sample) {
        buf.writeLong(sample.tick);
        buf.writeLong(sample.amount);
        buf.writeDouble(sample.rate);
    }

    /** 从 ByteBuf 读取一个 AEMonitorSample（timeMs 未上线，重建以 0 占位）。 */
    private static AEMonitorSample readSample(ByteBuf buf) {
        long tick = buf.readLong();
        long amount = buf.readLong();
        double rate = buf.readDouble();
        if (!Double.isFinite(rate)) throw new IllegalArgumentException("Non-finite AE sample");
        return new AEMonitorSample(0L, tick, amount, rate);
    }

    /** 客户端处理：委托给 {@link com.miaokatze.gtswn.main.CommonProxy#handleSyncAEMonitorData}。 */
    public static class Handler implements IMessageHandler<PacketSyncAEMonitorData, IMessage> {

        @Override
        public IMessage onMessage(PacketSyncAEMonitorData msg, MessageContext ctx) {
            // 包注册在 CLIENT，但防御性校验 side 避免异常场景
            if (ctx.side.isServer()) {
                return null;
            }
            // 委托给 @SidedProxy：服务端调用 CommonProxy 空实现，客户端调用 ClientProxy 实际处理
            // 这样 Handler 类方法体不引用任何 @SideOnly 客户端类，避免 registerMessage 时的类加载崩溃
            if (msg.valid) GTSimpleWirelessNetwork.proxy.handleSyncAEMonitorData(msg);
            return null;
        }
    }

    // 供 ClientProxy 通过 message 对象访问 private 字段，避免破坏封装性

    /** @return 目标信息屏 X 坐标 */
    public int getX() {
        return x;
    }

    /** @return 目标信息屏 Y 坐标 */
    public int getY() {
        return y;
    }

    /** @return 目标信息屏 Z 坐标 */
    public int getZ() {
        return z;
    }

    /** @return 走势图 key（null 表示无绑定） */
    public String getChartKey() {
        return chartKey;
    }

    /** @return 走势图样本列表 */
    public List<AEMonitorSample> getChartSamples() {
        return chartSamples;
    }

    /** @return 实时监控列表各 key 的最新采样值 */
    public Map<String, AEMonitorSample> getMonitorLatest() {
        return monitorLatest;
    }

    /** @return 实时监控列表各 key 的 300s 平均变化率 */
    public Map<String, Double> getMonitorAvg300s() {
        return monitorAvg300s;
    }
}
