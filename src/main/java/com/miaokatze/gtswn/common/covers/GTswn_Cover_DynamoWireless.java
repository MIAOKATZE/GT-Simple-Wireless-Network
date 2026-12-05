// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.covers;

import static gregtech.common.misc.WirelessNetworkManager.addEUToGlobalEnergyMap;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentText;

import com.google.common.io.ByteArrayDataInput;
import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics;
import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics.Type;
import com.miaokatze.gtswn.common.performance.PerformanceAudit;
import com.miaokatze.gtswn.common.util.CoverMaths;
import com.miaokatze.gtswn.common.util.DebugTestGate;
import com.miaokatze.gtswn.common.util.LaserHatchUtil;
import com.miaokatze.gtswn.common.util.SaturatingLong;
import com.miaokatze.gtswn.config.Config;

import gregtech.api.covers.CoverContext;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.ICoverable;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import io.netty.buffer.ByteBuf;

/**
 * 链路节点（动力）—— 虚空覆盖板
 * <p>
 * 本质为一个"虚拟导线":每 tick 读取机器的输出电压/安培,按 V×A 从机器取电存入内部缓冲池(电容量 = 2^63-1)。
 * 每基础值 tick(默认 600,Config.interactionRateTicks)将缓冲池累积的 EU 送到无线电网(计算上行损耗)。
 * 卸载时将剩余电量发回网络(计算上行损耗)。
 * <p>
 * 通过 letsEnergyOut()=false 阻止机器向覆盖板所在面输出到真导线,避免双重消耗。
 * <p>
 * Link Node (Dynamo) — a void cover acting as a virtual cable.
 * Reads machine output V/A per tick, drains V×A EU into internal buffer (capacity = 2^63-1).
 * Uploads buffer to wireless network every base-value ticks (default 600, Config.interactionRateTicks,
 * with uplink loss).
 * Returns remaining buffer to network on removal (with uplink loss).
 */
public class GTswn_Cover_DynamoWireless extends GTswnCoverWirelessBase {

    /** 电容量上限 = 太·终极电池容量 = 2^63-1 / Capacity = Long.MAX_VALUE (MAX Battery) */
    private static final long CAPACITY = Long.MAX_VALUE;

    private double amperage = CoverMaths.MIN_AMPERAGE;
    private boolean amperageConfigured;
    private final CoverMaths.TickBudget tickBudget = new CoverMaths.TickBudget();

    private long ticksSinceLastUpload = 0L; // 距上次上传网络的tick计数 / Ticks since last network upload

    public GTswn_Cover_DynamoWireless(CoverContext context) {
        super(context);
    }

    /** 动力无线节点：显形协议 type = {@link WirelessNodeRegistry#TYPE_DYNAMO}（1） */
    @Override
    public byte nodeTypeId() {
        return WirelessNodeRegistry.TYPE_DYNAMO;
    }

    @Override
    protected void readDataFromNbt(NBTBase nbt) {
        super.readDataFromNbt(nbt);
        if (nbt instanceof NBTTagCompound tag) {
            amperageConfigured = tag.hasKey("amperageDecimal");
            amperage = CoverMaths.restoredAmperage(tag.getDouble("amperageDecimal"));
            tickBudget.restore(tag.getDouble("fractionalEU"));
            // storedEU / configured 已由基类字段持有，这里直接读写（NBT 顺序无关）
            if (tag.hasKey("storedEU")) this.storedEU = tag.getLong("storedEU");
            if (tag.hasKey("configured")) this.configured = tag.getBoolean("configured");
            if (tag.hasKey("ticksSinceLastUpload")) this.ticksSinceLastUpload = tag.getLong("ticksSinceLastUpload");
        }
    }

    @Override
    protected void readDataFromPacket(ByteArrayDataInput byteData) {
        // 顺序必须与 writeDataToByteBuf 一致：storedEU, configured, ticksSinceLastUpload
        storedEU = byteData.readLong();
        configured = byteData.readBoolean();
        ticksSinceLastUpload = byteData.readLong();
        amperageConfigured = byteData.readBoolean();
        amperage = CoverMaths.restoredAmperage(byteData.readDouble());
        tickBudget.restore(byteData.readDouble());
        super.readDataFromPacket(byteData);
    }

    @Override
    protected NBTBase saveDataToNbt() {
        NBTTagCompound tag = (NBTTagCompound) super.saveDataToNbt();
        if (amperageConfigured) tag.setDouble("amperageDecimal", amperage);
        tag.setDouble("fractionalEU", tickBudget.remainder());
        tag.setLong("storedEU", storedEU);
        tag.setBoolean("configured", configured);
        tag.setLong("ticksSinceLastUpload", ticksSinceLastUpload);
        return tag;
    }

    @Override
    protected void writeDataToByteBuf(ByteBuf byteBuf) {
        // 顺序必须与 readDataFromPacket 一致
        byteBuf.writeLong(storedEU);
        byteBuf.writeBoolean(configured);
        byteBuf.writeLong(ticksSinceLastUpload);
        byteBuf.writeBoolean(amperageConfigured);
        byteBuf.writeDouble(amperage);
        byteBuf.writeDouble(tickBudget.remainder());
        super.writeDataToByteBuf(byteBuf);
    }

    @Override
    public void doCoverThings(byte aInputRedstone, long aTimer) {
        if (!this.configured) return;

        // v1.6.19：性能审计——覆盖板 tick 计数 + 本 tick 耗时采样（开关关闭时零开销）
        PerformanceAudit.recordWirelessTick();
        long auditT0 = PerformanceAudit.start();

        ICoverable tileEntity = coveredTile.get();
        if (!(tileEntity instanceof BaseMetaTileEntity bmte)) return;

        // 每 tick:读取机器输出,按 V×A 从机器取电存入缓冲池
        // Per tick: read machine output, drain V×A EU into buffer
        // 只对会输出能量的机器取电(getOutputVoltage > 0),避免误取非输出机器
        // Only drain from output-capable machines (getOutputVoltage > 0)
        // 激光仓：getOutputVoltage 被 isEnetOutput=false 门控为 0，直读仓专属 V/A 取电
        // Laser hatch: getOutputVoltage gated to 0 by isEnetOutput=false, read hatch-specific V/A directly
        IMetaTileEntity laserMte = bmte.getMetaTileEntity();
        boolean laserHatch = LaserHatchUtil.isLaserHatch(laserMte);
        long outputV = laserHatch ? LaserHatchUtil.getLaserVoltage(laserMte) : bmte.getOutputVoltage();
        long outputA = laserHatch ? LaserHatchUtil.getLaserAmperage(laserMte) : bmte.getOutputAmperage();
        boolean filledThisTick = false;
        if (outputV > 0 && outputA > 0) {
            long currentEU = bmte.getStoredEUuncapped();
            long minStoredEU = 0L;
            if (bmte.getMetaTileEntity() instanceof MetaTileEntity mte) {
                minStoredEU = mte.getMinimumStoredEU();
            }
            long availableEU = currentEU > minStoredEU ? currentEU - Math.max(0, minStoredEU) : 0;
            if (availableEU > 0 && this.storedEU < CAPACITY) {
                long budget = tickBudget.peek(outputV, amperageConfigured ? Math.min(amperage, outputA) : outputA);
                budget = Math.min(budget, CoverMaths.multiplySaturated(outputV, outputA));
                long euToTake = Math.min(CAPACITY - this.storedEU, Math.min(availableEU, budget));
                if (budget == 0) tickBudget.commit();
                if (euToTake > 0 && bmte.decreaseStoredEU(euToTake, true)) {
                    // B2-06：饱和累加防回绕（复刻 MTEWirelessEnergyMonitor.safeAddStep 同式）——
                    // 名义电容对齐：理论上 ~90 天连续满输出会溢出 long
                    this.storedEU = safeAdd(this.storedEU, euToTake);
                    filledThisTick = this.storedEU == CAPACITY;
                    tickBudget.commit();
                }
            }
        }

        // 每基础值 tick(默认 600):把缓冲池累积的 EU 送到电网(计算上行损耗)
        // Every base-value ticks (default 600): upload buffer to network (with uplink loss)
        ticksSinceLastUpload++;
        if (filledThisTick || ticksSinceLastUpload >= Config.interactionRateTicks) {
            ticksSinceLastUpload = 0L;
            if (this.storedEU > 0) {
                UUID owner = getOwner(bmte);
                if (owner != null) {
                    long actualAdded = CoverMaths.afterUplinkLoss(this.storedEU, Config.uplinkLossEU);
                    if (actualAdded > 0 && addEUToGlobalEnergyMap(owner, actualAdded)) {
                        if (DebugTestGate.probesActive()) BusinessDiagnostics.at(
                            bmte,
                            Type.EU_UPLINK,
                            "bufferEU=" + storedEU + ";networkEU=" + actualAdded + ";committed=true");
                        this.storedEU = 0;
                        // The generator may have stopped since the previous save; persist the debit
                        // even when no machine-energy mutation dirtied the chunk this tick.
                        bmte.markDirty();
                        // v1.6.19：性能审计——上行上传成功计数
                        PerformanceAudit.recordWirelessUpload();
                    } else {
                        if (DebugTestGate.probesActive()) BusinessDiagnostics.at(
                            bmte,
                            Type.EU_UPLINK,
                            "bufferEU=" + storedEU + ";networkEU=" + actualAdded + ";committed=false");
                    }
                }
            }
        }
        // v1.6.19：性能审计——本 tick 覆盖板耗时采样终点
        PerformanceAudit.record(auditT0);
        // v1.6.23：性能审计——覆盖板切片（gt.cover，GT cover API 宿主归属）
        PerformanceAudit.endSlice(PerformanceAudit.SLICE_GT_COVER, auditT0);
    }

    /**
     * 阻止机器向覆盖板所在面输出到真导线,避免双重消耗
     * Block machine from outputting to real cables on this side, preventing double consumption
     */
    @Override
    public boolean letsEnergyOut() {
        return false;
    }

    @Override
    public boolean onCoverRightClick(EntityPlayer aPlayer, float aX, float aY, float aZ) {
        aPlayer.addChatMessage(
            new ChatComponentText(net.minecraft.util.StatCollector.translateToLocal("gtswn.chat.cover.dynamo_config")));
        if (this.configured) {
            aPlayer.addChatMessage(
                new ChatComponentText(
                    net.minecraft.util.StatCollector.translateToLocal("gtswn.chat.cover.capacity") + CAPACITY + " EU"));
            aPlayer.addChatMessage(
                new ChatComponentText(
                    net.minecraft.util.StatCollector.translateToLocal("gtswn.chat.cover.stored_eu") + this.storedEU
                        + " EU"));
            aPlayer.addChatMessage(
                new ChatComponentText(
                    net.minecraft.util.StatCollector.translateToLocal("gtswn.chat.cover.next_upload")
                        + (Config.interactionRateTicks - ticksSinceLastUpload)
                        + " ticks"));
        } else {
            aPlayer.addChatMessage(
                new ChatComponentText(
                    net.minecraft.util.StatCollector.translateToLocal("gtswn.chat.cover.not_configured")));
        }
        return true;
    }

    /**
     * 配置覆盖板:设置 configured=true,缓冲池初始为空
     * Configure cover: set configured=true, buffer starts empty
     */
    public void configure() {
        this.configured = true;
        this.storedEU = 0L;
    }

    /**
     * 缓冲池饱和加法（B2-06）：相加溢出时钳制到 long 上界，防止回绕。
     * 与 {@code MTEWirelessEnergyMonitor.safeAddStep}（SWN-BUG-04）同式。
     */
    private static long safeAdd(long value, long step) {
        return SaturatingLong.add(value, step);
    }

    private long hostAmperage() {
        if (!(getTile() instanceof BaseMetaTileEntity bmte)) return 0;
        IMetaTileEntity mte = bmte.getMetaTileEntity();
        return LaserHatchUtil.isLaserHatch(mte) ? LaserHatchUtil.getLaserAmperage(mte) : bmte.getOutputAmperage();
    }

    @Override
    public double getAmperage() {
        return amperageConfigured ? amperage : Math.max(CoverMaths.MIN_AMPERAGE, hostAmperage());
    }

    @Override
    public void setAmperage(double value) {
        if (!configured || !CoverMaths.validAmperage(value)) return;
        amperage = value;
        amperageConfigured = true;
        if (getTile() != null) getTile().markDirty();
    }

    @Override
    protected long getDisplayVoltage() {
        if (!(getTile() instanceof BaseMetaTileEntity bmte)) return 0;
        IMetaTileEntity mte = bmte.getMetaTileEntity();
        return LaserHatchUtil.isLaserHatch(mte) ? LaserHatchUtil.getLaserVoltage(mte) : bmte.getOutputVoltage();
    }

    @Override
    protected long getDisplayCapacity() {
        return CAPACITY;
    }

    @Override
    protected long getRemainingTicks() {
        return Math.max(0, Config.interactionRateTicks - ticksSinceLastUpload);
    }

}
