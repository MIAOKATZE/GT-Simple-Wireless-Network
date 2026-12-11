// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.covers;

import static gregtech.common.misc.WirelessNetworkManager.addEUToGlobalEnergyMap;

import java.util.UUID;

import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;

import com.google.common.io.ByteArrayDataInput;
import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics;
import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics.Type;
import com.miaokatze.gtswn.common.performance.PerformanceAudit;
import com.miaokatze.gtswn.common.util.CoverMaths;
import com.miaokatze.gtswn.common.util.DebugTestGate;
import com.miaokatze.gtswn.common.util.LaserHatchUtil;
import com.miaokatze.gtswn.config.Config;

import gregtech.api.covers.CoverContext;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.ICoverable;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import io.netty.buffer.ByteBuf;

/** 链路节点（动力）—— 虚空覆盖板 */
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
        this.nextSyncWorldTick = Long.MIN_VALUE;
        resetBackoff();
        super.readDataFromPacket(byteData);
    }

    @Override
    protected NBTBase saveDataToNbt() {
        NBTTagCompound tag = (NBTTagCompound) super.saveDataToNbt();
        if (amperageConfigured) tag.setDouble("amperageDecimal", amperage);
        tag.setDouble("fractionalEU", tickBudget.remainder());
        long persistedElapsed = WirelessCoverBackoff
            .elapsedTicks(currentWorldTick(), nextSyncWorldTick, ticksSinceLastUpload, Config.interactionRateTicks);
        tag.setLong("ticksSinceLastUpload", persistedElapsed);
        return tag;
    }

    @Override
    protected void writeDataToByteBuf(ByteBuf byteBuf) {
        // 顺序必须与 readDataFromPacket 一致
        byteBuf.writeLong(storedEU);
        byteBuf.writeBoolean(configured);
        long syncedElapsed = WirelessCoverBackoff
            .elapsedTicks(currentWorldTick(), nextSyncWorldTick, ticksSinceLastUpload, Config.interactionRateTicks);
        byteBuf.writeLong(syncedElapsed);
        byteBuf.writeBoolean(amperageConfigured);
        byteBuf.writeDouble(amperage);
        byteBuf.writeDouble(tickBudget.remainder());
        super.writeDataToByteBuf(byteBuf);
    }

    @Override
    public void doCoverThings(byte aInputRedstone, long aTimer) {
        if (!this.configured) return;

        ICoverable tileEntity = coveredTile.get();
        if (!(tileEntity instanceof BaseMetaTileEntity bmte)) return;

        // v1.6.19：性能审计——覆盖板 tick 计数 + 本 tick 耗时采样（开关关闭时零开销）
        boolean audit = PerformanceAudit.enabled();
        long auditT0 = 0L;
        if (audit) {
            PerformanceAudit.recordWirelessTick();
            auditT0 = PerformanceAudit.start();
        }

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
        boolean drainedOrCommitted = false;
        if (outputV > 0 && outputA > 0) {
            long currentEU = bmte.getStoredEUuncapped();
            long minStoredEU = laserMte instanceof MetaTileEntity mte ? mte.getMinimumStoredEU() : 0L;
            long availableEU = currentEU > minStoredEU ? currentEU - Math.max(0, minStoredEU) : 0;
            if (availableEU > 0 && this.storedEU < CAPACITY) {
                long budget = tickBudget.peek(outputV, amperageConfigured ? Math.min(amperage, outputA) : outputA);
                budget = Math.min(budget, CoverMaths.multiplySaturated(outputV, outputA));
                long euToTake = Math.min(CAPACITY - this.storedEU, Math.min(availableEU, budget));
                if (budget == 0) {
                    tickBudget.commit();
                    drainedOrCommitted = true;
                }
                if (euToTake > 0 && bmte.decreaseStoredEU(euToTake, true)) {
                    this.storedEU += euToTake;
                    filledThisTick = this.storedEU == CAPACITY;
                    tickBudget.commit();
                    drainedOrCommitted = true;
                }
            }
        }

        // 每基础值 tick(默认 600):把缓冲池累积的 EU 送到电网(计算上行损耗，基于世界时钟截止时间)
        // Every base-value ticks (default 600): upload buffer to network (with uplink loss, world-clock deadline)
        long now = currentWorldTick();
        boolean syncDue;
        if (now != Long.MIN_VALUE) {
            if (nextSyncWorldTick == Long.MIN_VALUE) {
                nextSyncWorldTick = WirelessCoverBackoff
                    .initialSyncDeadline(now, ticksSinceLastUpload, Config.interactionRateTicks);
            }
            syncDue = filledThisTick || now >= nextSyncWorldTick;
            if (syncDue) {
                ticksSinceLastUpload = 0L;
                nextSyncWorldTick = now + Math.max(1, Config.interactionRateTicks);
            }
        } else {
            ticksSinceLastUpload++;
            syncDue = filledThisTick || ticksSinceLastUpload >= Config.interactionRateTicks;
            if (syncDue) {
                ticksSinceLastUpload = 0L;
            }
        }
        if (syncDue) {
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
                        if (audit) PerformanceAudit.recordWirelessUpload();
                    } else {
                        if (DebugTestGate.probesActive()) BusinessDiagnostics.at(
                            bmte,
                            Type.EU_UPLINK,
                            "bufferEU=" + storedEU + ";networkEU=" + actualAdded + ";committed=false");
                    }
                }
            }
        }

        if (drainedOrCommitted) {
            resetBackoff();
        } else {
            advanceBackoff();
        }

        if (audit) {
            // v1.6.19：性能审计——本 tick 覆盖板耗时采样终点
            PerformanceAudit.record(auditT0);
            // v1.6.23：性能审计——覆盖板切片（gt.cover，GT cover API 宿主归属）
            PerformanceAudit.endSlice(PerformanceAudit.SLICE_GT_COVER, auditT0);
        }
    }

    /**
     * 阻止机器向覆盖板所在面输出到真导线,避免双重消耗
     * Block machine from outputting to real cables on this side, preventing double consumption
     */
    @Override
    public boolean letsEnergyOut() {
        return false;
    }

    /**
     * 配置覆盖板:设置 configured=true,缓冲池初始为空
     * Configure cover: set configured=true, buffer starts empty
     */
    public void configure() {
        this.configured = true;
        this.storedEU = 0L;
        resetBackoff();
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
        resetBackoff();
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
    public long getRemainingTicks() {
        return WirelessCoverBackoff
            .remainingTicks(currentWorldTick(), nextSyncWorldTick, ticksSinceLastUpload, Config.interactionRateTicks);
    }

}
