// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.machine;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.miaokatze.gtswn.common.gui.EnergyReadoutFormat;
import com.miaokatze.gtswn.common.gui.GtswnMuiTheme;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.machine.base.MTEMonitor;
import com.miaokatze.gtswn.common.machine.widgets.ScientificTextFieldWidget;
import com.miaokatze.gtswn.common.monitoring.NativeEUHistory;
import com.miaokatze.gtswn.common.monitoring.NativeWirelessEUSnapshot;
import com.miaokatze.gtswn.common.monitoring.WirelessAccountVersions;
import com.miaokatze.gtswn.common.panel.NetworkInfoDataStore;
import com.miaokatze.gtswn.common.util.DeviceTooltip;
import com.miaokatze.gtswn.common.util.EUDataSet;
import com.miaokatze.gtswn.common.util.FormatUtil;
import com.miaokatze.gtswn.common.util.GTTierUtil;
import com.miaokatze.gtswn.common.util.SaturatingLong;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoCard;

import codegt.mui2.v7.modules.V8ControlSurfaces;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.metatileentity.IMetricsExporter;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.modularui2.GTGuis;

/** 无线能量监视器 (LV) */
@IMetaTileEntity.SkipGenerateDescription
public class MTEWirelessEnergyMonitor extends MTEMonitor implements IMetricsExporter {

    // EU/t 计算相关
    private long lastCheckTick = 0;
    private double euPerTick = 0.0;
    private double realtimeEuPerTick = 0.0;

    // 红石检测独立时间戳（与 UI 更新解耦，2 ticks 一次 = 0.1s，保证红石快速响应）
    private long lastRedstoneCheckTick = 0;
    /** 红石检测间隔（ticks），2 ticks = 0.1 秒 */
    private static final long REDSTONE_CHECK_INTERVAL = 2L;

    // 智能 EU/t 计算相关（与 HUD 保持一致）
    // 测量历史管理（容量 61、FIFO 老化、NBT 序列化）已迁移至 EUDataSet（T4 公共工具类提取）
    private final EUDataSet dataSet = new EUDataSet();
    private final NativeEUHistory nativeHistory = new NativeEUHistory();
    private boolean nativeHistoryAvailable;
    private long lastObservedNativeClock = Long.MIN_VALUE;

    // UI 同步字段
    // 初始值使用本地化文本（带 § 颜色代码），避免机器刚放置、onPostTick 未执行时打开 GUI 显示无颜色文本
    private String cachedModeText = StatCollector.translateToLocal("gtswn.ui.mode.normal");
    private String cachedEUText = StatCollector.translateToLocalFormatted("gtswn.ui.wireless.energy", "0");
    private String cachedStatusText = StatCollector.translateToLocal("gtswn.ui.network.status.nochange");
    private String cachedRealtimeStatusText = StatCollector
        .translateToLocal("gtswn.ui.network.realtime_status.nochange");
    private String cachedRedstoneModeText = StatCollector.translateToLocalFormatted(
        "gtswn.ui.redstone.mode",
        StatCollector.translateToLocal("gtswn.ui.redstone.mode.off"));
    private String cachedRedstoneOutputText = StatCollector.translateToLocal("gtswn.ui.redstone.output.off");
    private String cachedModeDescText = StatCollector.translateToLocal("gtswn.ui.redstone.desc.off");

    // 红石控制相关
    private int redstoneMode = 0; // 0=关闭, 1=正向, 2=反向, 3=正向区间, 4=反向区间
    /** 锚定参数模式：0=电网电量（BigInteger），1=电网状态数值（EU/t，double→long 截断），2=实时 EU/t */
    private int anchorMode = 0;
    private BigInteger param1Value = BigInteger.ZERO; // 参数1数值
    private BigInteger param2Value = BigInteger.ZERO; // 参数2数值
    private boolean redstoneOutput = false; // 红石输出状态

    // v2.1.96: world-clock deadline for long-unload redstone reload delay (600 ticks = 30s)
    // 不需要持久化：重载时由 gap 检测重新设置
    private long redstoneReloadUntilTick = Long.MIN_VALUE;
    private long lastSteppedWorldTick = Long.MIN_VALUE;
    private UUID lastEvaluatedAccount;
    private long lastEvaluatedVersion = Long.MIN_VALUE;
    private boolean redstoneSettingsDirty = true;
    private boolean hasEvaluatedRedstone = false;
    private boolean textCacheDirty = true;

    // 构造函数：用于注册
    public MTEWirelessEnergyMonitor(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional, new String[0]);
    }

    // 拷贝构造函数
    public MTEWirelessEnergyMonitor(String aName, String[] aDescription) {
        super(aName, aDescription);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEWirelessEnergyMonitor(mName, mDescriptionArray);
    }

    @Override
    public String[] getDescription() {
        // Item descriptions have no live world context; do not present the registration instance as a running machine.
        List<String> lines = new ArrayList<>();
        DeviceTooltip.state(lines);
        DeviceTooltip.add(lines, "gtswn.tooltip.wireless_monitor.item_state");
        DeviceTooltip.description(
            lines,
            "gtswn.desc.wireless_monitor.line1",
            "gtswn.desc.wireless_monitor.line2",
            "gtswn.desc.wireless_monitor.line4",
            "gtswn.desc.wireless_monitor.line5",
            "gtswn.desc.wireless_monitor.line6",
            "gtswn.desc.wireless_monitor.line7");
        DeviceTooltip.controls(
            lines,
            "gtswn.tooltip.wireless_monitor.usage.gui",
            "gtswn.tooltip.wireless_monitor.usage.configure");
        DeviceTooltip.finish(lines);
        return lines.toArray(new String[0]);
    }

    @Override
    public boolean allowPullStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return false; // 监视器不允许抽出物品
    }

    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return false; // 监视器不允许放入物品
    }

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick(aBaseMetaTileEntity);
        if (aBaseMetaTileEntity.isServerSide()) {
            WirelessEnergyMonitorScheduler.register(this);
        }
    }

    @Override
    public void onRemoval() {
        WirelessEnergyMonitorScheduler.unregister(this);
        super.onRemoval();
    }

    @Override
    public void onUnload() {
        WirelessEnergyMonitorScheduler.unregister(this);
        super.onUnload();
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        super.onPostTick(aBaseMetaTileEntity, aTick);

        if (aBaseMetaTileEntity.isServerSide()) {
            WirelessEnergyMonitorScheduler.register(this);
            stepServer(aBaseMetaTileEntity);
            if (aTick >= 20L
                && aBaseMetaTileEntity instanceof gregtech.api.metatileentity.BaseMetaTileEntity bmte
                && bmte.getWorld() != null
                && bmte.getWorld().loadedTileEntityList != null) {
                bmte.tryDisableTicking();
            }
        }
    }

    void stepServer(IGregTechTileEntity aBaseMetaTileEntity) {
        if (aBaseMetaTileEntity == null || !aBaseMetaTileEntity.isServerSide()
            || aBaseMetaTileEntity.getWorld() == null) return;
        long worldTick = aBaseMetaTileEntity.getWorld()
            .getTotalWorldTime();
        if (lastSteppedWorldTick == worldTick) return;
        lastSteppedWorldTick = worldTick;

        observeNativeClock(worldTick);
        if (redstoneReloadUntilTick != Long.MIN_VALUE && worldTick >= redstoneReloadUntilTick) {
            redstoneReloadUntilTick = Long.MIN_VALUE;
            textCacheDirty = true;
        }
        boolean inReloadDelay = redstoneReloadUntilTick != Long.MIN_VALUE;
        boolean uiDue = dataSet.isEmpty() || worldTick < lastCheckTick || worldTick - lastCheckTick >= 100L;
        boolean redstoneDue = !inReloadDelay && (redstoneMode != 0 || redstoneOutput)
            && (redstoneSettingsDirty || (anchorMode == 0
                ? (dataSet.isEmpty() || worldTick - lastRedstoneCheckTick >= REDSTONE_CHECK_INTERVAL)
                : uiDue));
        if (!uiDue && !redstoneDue) {
            return;
        }

        // O(1) version-gated fast path for idle balance-anchored redstone checks.
        if (!uiDue && redstoneDue
            && anchorMode == 0
            && !redstoneSettingsDirty
            && hasEvaluatedRedstone
            && ownerUUID != null
            && (redstoneMode == 1 || redstoneMode == 2 || param1Value.compareTo(param2Value) >= 0)) {
            UUID currentAccount = NetworkInfoDataStore.resolveAccountReadOnly(ownerUUID);
            if (currentAccount != null && currentAccount.equals(lastEvaluatedAccount)
                && WirelessAccountVersions.version(currentAccount) == lastEvaluatedVersion) {
                lastRedstoneCheckTick = worldTick;
                return;
            }
        }

        NativeWirelessEUSnapshot tickSnapshot = redstoneDue && anchorMode == 0
            ? NativeWirelessEUSnapshot.readForControl(aBaseMetaTileEntity.getWorld(), ownerUUID)
            : nativeSnapshot();
        boolean sourceReady = bindNativeHistory(tickSnapshot, false);

        if (lastCheckTick > 0) {
            long gap = worldTick - lastCheckTick;
            if (gap > 200L && sourceReady) {
                dataSet.clear();
                redstoneReloadUntilTick = worldTick + 600L;
                inReloadDelay = true;
                redstoneDue = false;
                textCacheDirty = true;
            }
        }

        if (redstoneDue) {
            updateRedstoneOutput(tickSnapshot, sourceReady);
            lastRedstoneCheckTick = worldTick;
        }

        if (uiDue) {
            updateSmartEUT(worldTick, tickSnapshot, sourceReady);
            textCacheDirty = true;
        }
    }

    /**
     * 允许通用红石输出
     */
    @Override
    public boolean allowGeneralRedstoneOutput() {
        return true;
    }

    /** 红石模式判定纯函数（O2-11：getGeneralRS / updateRedstoneOutput / loadNBTData */
    static boolean computeRedstoneOutput(int mode, BigInteger currentEU, BigInteger param1, BigInteger param2,
        boolean currentOutput) {
        switch (mode) {
            case 1: // 正向：电量 > 参数1 时输出
                return currentEU.compareTo(param1) > 0;
            case 2: // 反向：电量 < 参数1 时输出
                return currentEU.compareTo(param1) < 0;
            case 3: // 正向区间：>参数1 开启，&lt;参数2 取消（滞后状态机）
                // 未输出时看开启阈值（参数1），已输出时看保持条件（>= 参数2）
                return currentOutput ? currentEU.compareTo(param2) >= 0 : currentEU.compareTo(param1) > 0;
            case 4: // 反向区间：&lt;参数2 开启，&gt;参数1 取消（滞后状态机）
                // 未输出时看开启阈值（参数2），已输出时看保持条件（<= 参数1）
                return currentOutput ? currentEU.compareTo(param1) <= 0 : currentEU.compareTo(param2) < 0;
            case 0: // 关闭
            default:
                return false;
        }
    }

    /**
     * 获取通用红石信号强度
     */
    @Override
    public byte getGeneralRS(ForgeDirection side) {
        if (!emitsRedstoneSignal()) {
            return 0;
        }

        // 根据当前锚定值和参数判断是否输出信号（anchorMode 决定数据源；
        // getAnchorValue 三个分支均返回非 null，原 null 守卫为死码已删）
        BigInteger currentEU = getAnchorValue();
        if (currentEU == null) return redstoneOutput ? (byte) 15 : (byte) 0;

        boolean shouldOutput = computeRedstoneOutput(redstoneMode, currentEU, param1Value, param2Value, redstoneOutput);

        // 如果应该输出，返回15强度；否则返回0
        return shouldOutput ? (byte) 15 : (byte) 0;
    }

    // 更新红石输出状态（复用本 tick 已绑定的快照，避免重复查账与 bindNativeHistory）
    private void updateRedstoneOutput(NativeWirelessEUSnapshot tickSnapshot, boolean bound) {
        if (redstoneMode == 0) {
            redstoneSettingsDirty = false;
            if (redstoneOutput) applyRedstoneOutput(false);
            return;
        }
        // 锚定值：anchorMode=0 时为电网电量，anchorMode=1 时为 EU/t（long 截断）
        BigInteger currentEU = resolveAnchorValue(tickSnapshot, bound);
        if (currentEU == null) return; // Unavailable data must not invent a threshold crossing.
        boolean newOutput = computeRedstoneOutput(redstoneMode, currentEU, param1Value, param2Value, redstoneOutput);
        if (anchorMode == 0 && tickSnapshot != null) {
            lastEvaluatedAccount = tickSnapshot.account;
            lastEvaluatedVersion = WirelessAccountVersions.version(tickSnapshot.account);
            hasEvaluatedRedstone = true;
        }
        redstoneSettingsDirty = false;
        if (newOutput != redstoneOutput) {
            applyRedstoneOutput(newOutput);
        }
    }

    private void applyRedstoneOutput(boolean newOutput) {
        redstoneOutput = newOutput;
        textCacheDirty = true;
        if (getBaseMetaTileEntity() != null) {
            getBaseMetaTileEntity().markDirty();
            byte signalStrength = newOutput ? (byte) 15 : (byte) 0;
            for (int i = 0; i < 6; i++) {
                getBaseMetaTileEntity().setOutputRedstoneSignal(ForgeDirection.getOrientation(i), signalStrength);
            }
            IGregTechTileEntity baseMeta = getBaseMetaTileEntity();
            if (baseMeta.getWorld() != null && !baseMeta.getWorld().isRemote) {
                baseMeta.getWorld()
                    .notifyBlocksOfNeighborChange(
                        baseMeta.getXCoord(),
                        baseMeta.getYCoord(),
                        baseMeta.getZCoord(),
                        baseMeta.getWorld()
                            .getBlock(baseMeta.getXCoord(), baseMeta.getYCoord(), baseMeta.getZCoord()));
            }
        }
    }

    private void updateSmartEUT(long currentTick, NativeWirelessEUSnapshot observation, boolean bound) {
        if (observation == null) {
            nativeHistoryAvailable = false;
            return;
        }
        if (!bound) return;
        dataSet.add(observation.amount, currentTick);
        if (dataSet.size() < 2) {
            euPerTick = 0.0;
            realtimeEuPerTick = 0.0;
        } else {
            euPerTick = dataSet.calculateEUT();
            realtimeEuPerTick = dataSet.calculateRecentEUT();
        }
        lastCheckTick = currentTick;
    }

    private void ensureTextCacheFresh() {
        if (!textCacheDirty) return;
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || !base.isServerSide() || base.getWorld() == null) return;
        textCacheDirty = false;
        long worldTick = base.getWorld()
            .getTotalWorldTime();
        NativeWirelessEUSnapshot observation = nativeSnapshot();
        boolean bound = bindNativeHistory(observation, false);
        boolean inReloadDelay = redstoneReloadUntilTick != Long.MIN_VALUE && worldTick < redstoneReloadUntilTick;
        if (inReloadDelay) {
            cachedStatusText = StatCollector.translateToLocal("gtswn.ui.network.status.reload");
            cachedRealtimeStatusText = StatCollector.translateToLocal("gtswn.ui.network.realtime_status.reload");
        } else if (observation == null) {
            cachedStatusText = "...";
            cachedRealtimeStatusText = "...";
        } else if (!bound) {
            cachedStatusText = "History archive limit";
            cachedRealtimeStatusText = "...";
        } else {
            cachedStatusText = formatEUTStatus();
            cachedRealtimeStatusText = nativeHistoryAvailable ? formatRealtimeEUTStatus() : "...";
        }
        cachedModeText = getModeTextForDisplayMode(displayMode);
        cachedEUText = getWirelessEUText(observation);
        cachedRedstoneModeText = getRedstoneModeText();
        cachedRedstoneOutputText = redstoneOutput ? translate("gtswn.ui.redstone.output.on")
            : translate("gtswn.ui.redstone.output.off");
        cachedModeDescText = getModeDescText();
    }

    /** 根据数据集计算 EU/t 并格式化显示文本。 */
    private String formatEUTStatus() {
        // 数据不足（仅 0 或 1 个采样点），无法计算斜率
        if (dataSet.size() < 2) {
            euPerTick = 0.0;
            return StatCollector.translateToLocal("gtswn.ui.network.status.nochange");
        }

        // 由 EUDataSet 计算 EU/t 斜率（BigDecimal 精确除法）
        double eut = dataSet.calculateEUT();
        euPerTick = eut;

        // 绝对无变化（首末两点 EU 完全相等）
        if (eut == 0.0) {
            // 长期静默：静默模式持续 ≥ 300s（数据集压缩为 2 个数据点）
            if (dataSet.isLongTermSilent()) {
                return StatCollector.translateToLocal("gtswn.ui.network.status.longtermsilent");
            }
            return StatCollector.translateToLocal("gtswn.ui.network.status.silent");
        }

        double absEut = Math.abs(eut);

        // 小于 1 EU/t：变化过小，近似无变化
        if (absEut < 1.0) {
            return StatCollector.translateToLocal("gtswn.ui.network.status.lessthan1");
        }

        // 正常显示：数值 + GT 电压等级
        // 上升：gtswn.ui.network.status.up = "§b电网状态: §a↑ +%s §bEU/t (§f%s§b)"
        // 下降：gtswn.ui.network.status.down = "§b电网状态: §c↓ -%s §bEU/t (§f%s§b)"
        // displayMode: 0=常规, 1=科学, 2=千位
        String euPerTickStr;
        switch (displayMode) {
            case 1:
                euPerTickStr = FormatUtil.formatScientificDouble(absEut);
                break;
            case 2:
                euPerTickStr = FormatUtil.formatMetricDouble(absEut, 2);
                break;
            case 0:
            default:
                euPerTickStr = FormatUtil.formatNormalDouble(absEut);
                break;
        }
        String gtPowerText = GTTierUtil.formatGTPower(eut);
        if (eut > 0) {
            return String
                .format(StatCollector.translateToLocal("gtswn.ui.network.status.up"), euPerTickStr, gtPowerText);
        } else {
            return String
                .format(StatCollector.translateToLocal("gtswn.ui.network.status.down"), euPerTickStr, gtPowerText);
        }
    }

    private String formatRealtimeEUTStatus() {
        if (dataSet.size() < 2) {
            realtimeEuPerTick = 0.0;
            return StatCollector.translateToLocal("gtswn.ui.network.realtime_status.nochange");
        }

        double eut = dataSet.calculateRecentEUT();
        realtimeEuPerTick = eut;
        if (eut == 0.0) {
            return StatCollector.translateToLocal("gtswn.ui.network.realtime_status.silent");
        }

        double absEut = Math.abs(eut);
        if (absEut < 1.0) {
            return StatCollector.translateToLocal("gtswn.ui.network.realtime_status.lessthan1");
        }

        // displayMode: 0=常规, 1=科学, 2=千位
        String euPerTickStr;
        switch (displayMode) {
            case 1:
                euPerTickStr = FormatUtil.formatScientificDouble(absEut);
                break;
            case 2:
                euPerTickStr = FormatUtil.formatMetricDouble(absEut, 2);
                break;
            case 0:
            default:
                euPerTickStr = FormatUtil.formatNormalDouble(absEut);
                break;
        }
        String gtPowerText = GTTierUtil.formatGTPower(eut);
        String key = eut > 0 ? "gtswn.ui.network.realtime_status.up" : "gtswn.ui.network.realtime_status.down";
        return String.format(StatCollector.translateToLocal(key), euPerTickStr, gtPowerText);
    }

    // 获取无线电网能量
    private NativeWirelessEUSnapshot nativeSnapshot() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        return base == null ? null : NativeWirelessEUSnapshot.read(base.getWorld(), ownerUUID);
    }

    private void observeNativeClock(long tick) {
        // A normal restart preserves the persisted realm/account; only a proven clock rollback resets rates.
        if (tick < lastObservedNativeClock || tick < lastCheckTick || tick < lastRedstoneCheckTick) {
            nativeHistoryAvailable = nativeHistory.breakClockContinuity(dataSet);
            euPerTick = realtimeEuPerTick = 0;
            lastCheckTick = lastRedstoneCheckTick = tick;
            redstoneReloadUntilTick = Long.MIN_VALUE;
            redstoneSettingsDirty = true;
            textCacheDirty = true;
            IGregTechTileEntity base = getBaseMetaTileEntity();
            if (base != null) base.markDirty();
        }
        lastObservedNativeClock = tick;
    }

    private boolean bindNativeHistory(NativeWirelessEUSnapshot observation) {
        return bindNativeHistory(observation, true);
    }

    private boolean bindNativeHistory(NativeWirelessEUSnapshot observation, boolean checkClock) {
        nativeHistoryAvailable = false;
        if (observation == null) return false;
        String before = nativeHistory.source();
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.getWorld() == null || base.getWorld().isRemote) return false;
        if (checkClock) {
            observeNativeClock(
                base.getWorld()
                    .getTotalWorldTime());
        }
        UUID realm = com.miaokatze.gtswn.common.monitoring.MonitoringProfiles.get(base.getWorld())
            .epoch();
        if (!nativeHistory.bindDurable(realm, observation.account, dataSet)) return false;
        nativeHistoryAvailable = true;
        if (!before.equals(nativeHistory.source())) {
            // This is unavailable slope, not a change to redstone settings/output or its cadence.
            euPerTick = realtimeEuPerTick = 0;
            base.markDirty();
        }
        return true;
    }

    private BigInteger getWirelessEU() {
        NativeWirelessEUSnapshot observation = nativeSnapshot();
        return observation == null ? null : observation.amount;
    }

    /** 获取当前锚定比较值（统一为 BigInteger 形式） */
    private BigInteger getAnchorValue() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        // Balance-anchored redstone is control, not telemetry: see native writes later in this same tick.
        NativeWirelessEUSnapshot observation = anchorMode == 0
            ? base == null ? null : NativeWirelessEUSnapshot.readForControl(base.getWorld(), ownerUUID)
            : nativeSnapshot();
        if (observation == null) return null;
        return resolveAnchorValue(observation, bindNativeHistory(observation));
    }

    private BigInteger resolveAnchorValue(NativeWirelessEUSnapshot observation, boolean bound) {
        if (observation == null) return null;
        if (anchorMode != 0 && (!bound || dataSet.size() < 2)) return null;
        if (anchorMode == 1) {
            // v1.2.1 修复：使用 Math.round 替代 (long) 强转，避免小数截断丢失
            return BigInteger.valueOf(Math.round(euPerTick));
        }
        if (anchorMode == 2) {
            return BigInteger.valueOf(Math.round(realtimeEuPerTick));
        }
        return observation.amount;
    }

    // 格式化能量文本
    private String getWirelessEUText() {
        return getWirelessEUText(nativeSnapshot());
    }

    private String getWirelessEUText(NativeWirelessEUSnapshot observation) {
        BigInteger eu = observation == null ? null : observation.amount;
        if (eu == null) return "...";
        switch (displayMode) {
            case 1:
                return translate("gtswn.ui.wireless.energy.scientific", FormatUtil.formatScientific(eu));
            case 2:
                return translate("gtswn.ui.wireless.energy", FormatUtil.formatMetric(eu, 2));
            case 0:
            default:
                return translate("gtswn.ui.wireless.energy", FormatUtil.formatNormal(eu));
        }
    }

    // 通过实现 IGregTechDeviceInformation（已由 MetaTileEntity 间接继承）+ IMetricsExporter，
    // 让 GT 传感器套件右键本机器后能生成传感器卡，将信息显示到 NC2 工业信息屏。
    // 方案A：isGivingInformation() + getInfoData() → 普通传感器卡，同维度监测
    // 方案B：reportMetrics() → CoverMetricsTransmitter + 高级传感器卡，跨维度监测

    /**
     * 启用 GT 传感器套件识别（方案A入口）
     * BehaviourSensorKit.onItemUseFirst 会检查此方法返回 true 才生成传感器卡
     */
    @Override
    public boolean isGivingInformation() {
        return true;
    }

    /**
     * 返回显示在 NC2 工业信息屏上的信息字符串数组（最多8条）
     * 玩家用 GT 传感器套件右键本机器后，传感器卡会通过 ItemSensorCard.update() 调用此方法
     * 只传递电网容量和电网状态（用户需求）
     */
    @Override
    public String[] getInfoData() {
        ensureTextCacheFresh();
        return new String[] {
            // 标题行：机器名称（蓝色）
            EnumChatFormatting.BLUE + getLocalName() + EnumChatFormatting.RESET,
            // 电网容量（复用 UI 的格式化文本，含"能量: xxx EU"）
            StatCollector.translateToLocalFormatted("gtswn.info.energy", getWirelessEUText()),
            StatCollector.translateToLocalFormatted("gtswn.info.average_status", cachedStatusText),
            StatCollector.translateToLocalFormatted("gtswn.info.realtime_status", cachedRealtimeStatusText) };
    }

    /**
     * 返回跨维度监测的 metrics 列表（方案B入口）
     * CoverMetricsTransmitter.doCoverThings 会优先调用此方法（而非 getInfoData）
     * 配合高级传感器卡实现跨维度信息传输
     */
    @Override
    public List<String> reportMetrics() {
        return Arrays.asList(getInfoData());
    }

    // 上述格式化与电压等级相关方法已迁移至 FormatUtil 与 GTTierUtil（T4 公共工具类提取）

    // 右键打开 GUI - 由 MTEMonitor 基类的 onRightclick 处理

    /** 启用 ModularUI 2 */
    @Override
    protected boolean useMui2() {
        return true;
    }

    /**
     * 是否发出红石信号
     */
    public boolean emitsRedstoneSignal() {
        return redstoneOutput && redstoneMode > 0;
    }

    /**
     * 根据红石输出状态切换贴图
     */
    @Override
    public ITexture[] getTexture(IGregTechTileEntity baseMetaTileEntity, ForgeDirection side,
        ForgeDirection facingDirection, int colorIndex, boolean active, boolean redstoneLevel) {

        // 获取基础机器外壳贴图（LV 级别）
        ITexture baseTexture = Textures.BlockIcons.MACHINE_CASINGS[1][colorIndex + 1];

        // 只有正面（facingDirection）叠加自定义贴图
        if (side == facingDirection) {
            // 选择 ON 或 OFF 贴图
            gregtech.api.interfaces.IIconContainer icon = redstoneLevel
                ? com.miaokatze.gtswn.register.TextureManager.TEX_WIRELESS_MONITOR_ON
                : com.miaokatze.gtswn.register.TextureManager.TEX_WIRELESS_MONITOR_OFF;

            // 返回两层贴图：基础外壳 + 自定义图标
            return new ITexture[] { baseTexture, gregtech.api.render.TextureFactory.of(icon) };
        }

        // 其他面只返回基础外壳
        return new ITexture[] { baseTexture };
    }

    /** 构建 ModularUI 2 主面板 */
    @Override
    public ModularPanel buildUI(PosGuiData guiData, PanelSyncManager syncManager, UISettings uiSettings) {
        ensureTextCacheFresh();
        // === 同步值注册（先注册，再构建 UI 以便引用） ===

        // 显示模式（客户端可写，允许玩家点击按钮切换）
        IntSyncValue displayModeSync = new IntSyncValue(this::getDisplayMode, this::setDisplayMode).allowC2S();
        syncManager.syncValue("displayMode", displayModeSync);

        // 红石模式（客户端可写，允许玩家点击按钮循环切换）
        IntSyncValue redstoneModeSync = new IntSyncValue(this::getRedstoneMode, this::setRedstoneMode).allowC2S();
        syncManager.syncValue("redstoneMode", redstoneModeSync);

        // 锚定参数模式（客户端可写，允许玩家点击按钮切换电网电量/电网状态）
        IntSyncValue anchorModeSync = new IntSyncValue(this::getAnchorMode, this::setAnchorMode).allowC2S();
        syncManager.syncValue("anchorMode", anchorModeSync);

        // 参数1数值（LongSyncValue + 输入框，超 long 边界在 setter 中截断）
        LongSyncValue param1Sync = new LongSyncValue(this::getParam1Value, this::setParam1Value).allowC2S();
        syncManager.syncValue("param1Value", param1Sync);

        // 参数2数值（红石模式 0/1/2 下不禁用，保持可编辑）
        LongSyncValue param2Sync = new LongSyncValue(this::getParam2Value, this::setParam2Value).allowC2S();
        syncManager.syncValue("param2Value", param2Sync);

        // 6 个动态文本（服务端 onPostTick 更新，单向同步到客户端）
        StringSyncValue modeTextSync = new StringSyncValue(this::getCachedModeText, this::setCachedModeText);
        syncManager.syncValue("cachedModeText", modeTextSync);

        StringSyncValue euTextSync = new StringSyncValue(this::getCachedEUText, this::setCachedEUText);
        syncManager.syncValue("cachedEUText", euTextSync);

        StringSyncValue statusTextSync = new StringSyncValue(this::getCachedStatusText, this::setCachedStatusText);
        syncManager.syncValue("cachedStatusText", statusTextSync);

        StringSyncValue realtimeStatusTextSync = new StringSyncValue(
            this::getCachedRealtimeStatusText,
            this::setCachedRealtimeStatusText);
        syncManager.syncValue("cachedRealtimeStatusText", realtimeStatusTextSync);

        StringSyncValue redstoneModeTextSync = new StringSyncValue(
            this::getCachedRedstoneModeText,
            this::setCachedRedstoneModeText);
        syncManager.syncValue("cachedRedstoneModeText", redstoneModeTextSync);

        StringSyncValue redstoneOutputTextSync = new StringSyncValue(
            this::getCachedRedstoneOutputText,
            this::setCachedRedstoneOutputText);
        syncManager.syncValue("cachedRedstoneOutputText", redstoneOutputTextSync);

        StringSyncValue modeDescTextSync = new StringSyncValue(
            this::getCachedModeDescText,
            this::setCachedModeDescText);
        syncManager.syncValue("cachedModeDescText", modeDescTextSync);

        ModularPanel panel = GTGuis.mteTemplatePanelBuilder(this, guiData, syncManager, uiSettings)
            .setWidth(414)
            .setHeight(214)
            .doesBindPlayerInventory(false)
            .doesAddGregTechLogo(false)
            .doesAddTitle(false)
            .build();
        GtswnV9.style(panel);
        GtswnMuiTheme.fit(panel, 24, 0);

        MiaoCard body = GtswnV9.card("wireless_monitor.title", () -> translate("gtswn.ui.title"), 414, 214);
        panel.child(body);
        body.child(
            GtswnV9
                .button(
                    "wireless_monitor.control.1",
                    () -> currentReading(cachedModeText),
                    () -> displayModeSync.setValue((displayModeSync.getIntValue() + 1) % 3))
                .pos(279, 4)
                .size(123, 17)
                .addTooltipLine(translate("gtswn.ui.tooltip.toggle.mode")));

        ParentWidget<?> readings = GtswnV9.band("wireless_monitor.readings", 12, 24, 390, 89);
        body.child(readings);
        addReading(readings, 0, "gtswn.ui.v9.energy", "EU", () -> cachedEUText, anchorModeSync);
        addReading(readings, 1, "gtswn.ui.v9.average", "EU/t", () -> cachedStatusText, anchorModeSync);
        addReading(readings, 2, "gtswn.ui.v9.instant", "EU/t", () -> cachedRealtimeStatusText, anchorModeSync);

        ParentWidget<?> rules = GtswnV9.band("wireless_monitor.rules", 12, 116, 390, 72);
        body.child(rules);
        rules.child(
            GtswnV9.label("wireless_monitor.redstone", () -> GtswnV9.plain(cachedRedstoneModeText), 7, 2, 272, 17));
        rules.child(
            GtswnV9
                .button(
                    "wireless_monitor.control.5",
                    () -> translate("gtswn.ui.v9.redstone.next"),
                    () -> redstoneModeSync.setValue((redstoneModeSync.getIntValue() + 1) % 5))
                .pos(281, 2)
                .size(103, 17)
                .addTooltipLine(translate("gtswn.ui.tooltip.toggle.redstone")));
        rules.child(GtswnV9.label("wireless_monitor.rule", () -> GtswnV9.plain(cachedModeDescText), 7, 20, 376, 12));
        addThreshold(rules, 1, 33, 6, param1Sync);
        addThreshold(rules, 2, 51, 10, param2Sync);
        body.child(
            GtswnV9.status("wireless_monitor.output", () -> GtswnV9.plain(cachedRedstoneOutputText))
                .pos(12, 192)
                .size(390, 17));
        return panel;
    }

    private void addReading(ParentWidget<?> readings, int row, String key, String unit, Supplier<String> reading,
        IntSyncValue anchorMode) {
        int y = 2 + row * 29;
        readings.child(GtswnV9.label("wireless_monitor.source." + row, () -> translate(key), 7, y, 91, 28));
        readings.child(
            GtswnV9
                .readout(
                    "wireless_monitor.reading." + row,
                    () -> EnergyReadoutFormat.numeric(displayNumber(reading.get(), unit), unit, 183, 28),
                    unit,
                    () -> currentReading(reading.get()),
                    183,
                    28,
                    true)
                .pos(100, y));
        readings.child(
            GtswnV9
                .button(
                    "wireless_monitor.control." + (row + 2),
                    () -> translate(
                        row == anchorMode.getIntValue() ? "gtswn.ui.v9.anchor.active" : "gtswn.ui.v9.anchor.use"),
                    () -> anchorMode.setValue(row))
                .selectedIf(() -> row == anchorMode.getIntValue())
                .pos(288, y + 4)
                .size(96, 20)
                .addTooltipLine(translate("gtswn.ui.tooltip.toggle.anchor")));
    }

    private static String currentReading(String text) {
        String plain = GtswnV9.plain(text);
        if ("...".equals(plain)) return StatCollector.translateToLocal("gtswn.ui.v9.wait");
        int separator = plain.indexOf(':');
        if (separator < 0) separator = plain.indexOf('：');
        return separator < 0 ? plain
            : plain.substring(separator + 1)
                .trim();
    }

    private static String displayNumber(String text, String unit) {
        String reading = currentReading(text);
        int unitStart = reading.indexOf(" " + unit);
        return unitStart < 0 ? "" : reading.substring(0, unitStart);
    }

    private void addThreshold(ParentWidget<?> rules, int index, int y, int firstControl, LongSyncValue value) {
        String fieldName = "param" + index;
        rules.child(
            GtswnV9.label(
                "wireless_monitor." + fieldName + ".label",
                () -> GtswnV9.plain(translate("gtswn.ui." + fieldName, "")),
                7,
                y,
                71,
                16));
        TextFieldWidget field = new ScientificTextFieldWidget().displayMode(() -> displayMode)
            .formatAsInteger(true)
            .numbersLong(() -> Long.MIN_VALUE, () -> Long.MAX_VALUE);
        rules.child(
            V8ControlSurfaces.skinInput(GtswnV9.SKIN, field)
                .name("wireless_monitor." + fieldName)
                .pos(80, y)
                .size(179, 16)
                .value(value));
        thresholdButton(rules, firstControl, fieldName, "minus", "-", 263, y, () -> {
            long current = value.getLongValue();
            long step = thresholdStep(current);
            value.setValue(current == step ? current - Math.max(1, step / 10) : safeAddStep(current, -step));
        });
        thresholdButton(
            rules,
            firstControl + 1,
            fieldName,
            "plus",
            "+",
            294,
            y,
            () -> value.setValue(safeAddStep(value.getLongValue(), thresholdStep(value.getLongValue()))));
        thresholdButton(
            rules,
            firstControl + 2,
            fieldName,
            "mul10",
            "×10",
            325,
            y,
            () -> value.setValue(safeMul10(value.getLongValue())));
        thresholdButton(
            rules,
            firstControl + 3,
            fieldName,
            "div10",
            "÷10",
            356,
            y,
            () -> value.setValue(value.getLongValue() / 10));
    }

    private static long thresholdStep(long current) {
        long magnitude = Math.abs(current);
        return magnitude > 0 ? (long) Math.pow(10, (int) Math.log10(magnitude)) : 1;
    }

    private void thresholdButton(ParentWidget<?> rules, int id, String field, String tooltip, String mark, int x, int y,
        Runnable action) {
        rules.child(
            GtswnV9.button("wireless_monitor.control." + id, () -> mark, action)
                .pos(x, y)
                .size(28, 16)
                .addTooltipLine(translate("gtswn.ui.tooltip." + field + "." + tooltip)));
    }

    // === UI 同步用的 getter/setter ===

    /**
     * 获取显示模式（用于 IntSyncValue 同步）
     */
    public int getDisplayMode() {
        return displayMode;
    }

    /**
     * 设置显示模式（用于 IntSyncValue 同步）
     */
    public void setDisplayMode(int mode) {
        // 钳制到 [0,2]，避免异常同步值破坏显示
        this.displayMode = Math.max(0, Math.min(2, mode));
        // 立即更新缓存文本，实现实时 UI 响应（无需等 5 秒 onPostTick）
        cachedModeText = getModeTextForDisplayMode(this.displayMode);
        cachedEUText = getWirelessEUText();
        // 服务端重算 EU/t 状态文本格式（常规/科学/千位），通过 StringSyncValue S2C 同步给客户端
        // 客户端不重算：dataSet 数据仅在服务端，客户端重算会返回"无变化"覆盖真实状态导致闪烁
        if (getBaseMetaTileEntity() != null && getBaseMetaTileEntity().isServerSide()) {
            cachedStatusText = formatEUTStatus();
            cachedRealtimeStatusText = formatRealtimeEUTStatus();
            getBaseMetaTileEntity().markDirty();
        }
    }

    /**
     * 获取红石模式（用于 IntSyncValue 同步）
     */
    public int getRedstoneMode() {
        return redstoneMode;
    }

    /**
     * 设置红石模式（用于 IntSyncValue 同步）
     */
    public void setRedstoneMode(int mode) {
        this.redstoneMode = mode;
        redstoneSettingsDirty = true;
        textCacheDirty = true;
        // 立即更新缓存文本，实现实时 UI 响应（无需等 30 秒 onPostTick）
        cachedRedstoneModeText = getRedstoneModeText();
        cachedModeDescText = getModeDescText();
        if (getBaseMetaTileEntity() != null) {
            getBaseMetaTileEntity().markDirty();
        }
    }

    /**
     * 获取锚定参数模式（用于 IntSyncValue 同步）
     * 0=电网电量，1=电网状态(EU/t)
     */
    public int getAnchorMode() {
        return anchorMode;
    }

    /**
     * 设置锚定参数模式（用于 IntSyncValue 同步）
     */
    public void setAnchorMode(int mode) {
        this.anchorMode = Math.max(0, Math.min(2, mode));
        redstoneSettingsDirty = true;
        textCacheDirty = true;
        if (getBaseMetaTileEntity() != null) {
            getBaseMetaTileEntity().markDirty();
        }
    }

    /**
     * 获取参数1数值（用于 LongSyncValue 同步）
     * <p>
     * BigInteger 转 long：超过 Long.MAX_VALUE 时截断为 Long.MAX_VALUE，支持负数。
     */
    public long getParam1Value() {
        // v1.2.1 修复：同时截断上下界，避免 BigInteger 超出 long 范围时 longValue() 返回错误值
        // 原代码仅截断上界，BigInteger 小于 Long.MIN_VALUE 时 longValue() 会返回低 64 位的错误值
        // 支持负数：截断到 [Long.MIN_VALUE, Long.MAX_VALUE]
        BigInteger truncated = param1Value.max(BigInteger.valueOf(Long.MIN_VALUE))
            .min(BigInteger.valueOf(Long.MAX_VALUE));
        return truncated.longValue();
    }

    /**
     * 设置参数1数值（用于 LongSyncValue 同步）
     * <p>
     * long 转 BigInteger：直接转换。
     */
    public void setParam1Value(long val) {
        // 支持负数：不再截断为 0
        this.param1Value = BigInteger.valueOf(val);
        redstoneSettingsDirty = true;
        textCacheDirty = true;
        if (getBaseMetaTileEntity() != null) {
            getBaseMetaTileEntity().markDirty();
        }
    }

    /**
     * 获取参数2数值（用于 LongSyncValue 同步）
     * <p>
     * BigInteger 转 long：超过 Long.MAX_VALUE 时截断为 Long.MAX_VALUE，支持负数。
     */
    public long getParam2Value() {
        // v1.2.1 修复：同时截断上下界，避免 BigInteger 超出 long 范围时 longValue() 返回错误值
        // 原代码仅截断上界，BigInteger 小于 Long.MIN_VALUE 时 longValue() 会返回低 64 位的错误值
        // 支持负数：截断到 [Long.MIN_VALUE, Long.MAX_VALUE]
        BigInteger truncated = param2Value.max(BigInteger.valueOf(Long.MIN_VALUE))
            .min(BigInteger.valueOf(Long.MAX_VALUE));
        return truncated.longValue();
    }

    /**
     * 设置参数2数值（用于 LongSyncValue 同步）
     * <p>
     * long 转 BigInteger：直接转换。
     */
    public void setParam2Value(long val) {
        // 支持负数：不再截断为 0
        this.param2Value = BigInteger.valueOf(val);
        redstoneSettingsDirty = true;
        textCacheDirty = true;
        if (getBaseMetaTileEntity() != null) {
            getBaseMetaTileEntity().markDirty();
        }
    }

    /**
     * 获取模式文本（用于 StringSyncValue 同步）
     */
    public String getCachedModeText() {
        ensureTextCacheFresh();
        return cachedModeText;
    }

    /**
     * 设置模式文本（用于 StringSyncValue 同步）
     */
    public void setCachedModeText(String text) {
        this.cachedModeText = text;
    }

    /**
     * 获取能量文本（用于 StringSyncValue 同步）
     */
    public String getCachedEUText() {
        ensureTextCacheFresh();
        return cachedEUText;
    }

    /**
     * 设置能量文本（用于 StringSyncValue 同步）
     */
    public void setCachedEUText(String text) {
        this.cachedEUText = text;
    }

    /**
     * 获取状态文本（用于 StringSyncValue 同步）
     */
    public String getCachedStatusText() {
        ensureTextCacheFresh();
        return cachedStatusText;
    }

    /**
     * 设置状态文本（用于 StringSyncValue 同步）
     */
    public void setCachedStatusText(String text) {
        this.cachedStatusText = text;
    }

    public String getCachedRealtimeStatusText() {
        ensureTextCacheFresh();
        return cachedRealtimeStatusText;
    }

    public void setCachedRealtimeStatusText(String text) {
        this.cachedRealtimeStatusText = text;
    }

    /**
     * 获取红石模式文本（用于 StringSyncValue 同步）
     */
    public String getCachedRedstoneModeText() {
        ensureTextCacheFresh();
        return cachedRedstoneModeText;
    }

    /**
     * 设置红石模式文本（用于 StringSyncValue 同步）
     */
    public void setCachedRedstoneModeText(String text) {
        this.cachedRedstoneModeText = text;
    }

    /**
     * 获取红石输出文本（用于 StringSyncValue 同步）
     */
    public String getCachedRedstoneOutputText() {
        ensureTextCacheFresh();
        return cachedRedstoneOutputText;
    }

    /**
     * 设置红石输出文本（用于 StringSyncValue 同步）
     */
    public void setCachedRedstoneOutputText(String text) {
        this.cachedRedstoneOutputText = text;
    }

    /**
     * 获取模式说明文本（用于 StringSyncValue 同步）
     */
    public String getCachedModeDescText() {
        ensureTextCacheFresh();
        return cachedModeDescText;
    }

    /**
     * 设置模式说明文本（用于 StringSyncValue 同步）
     */
    public void setCachedModeDescText(String text) {
        this.cachedModeDescText = text;
    }

    // 获取红石模式文本
    private String getRedstoneModeText() {
        String modeKey;
        switch (redstoneMode) {
            case 0:
                modeKey = "gtswn.ui.redstone.mode.off";
                break;
            case 1:
                modeKey = "gtswn.ui.redstone.mode.high";
                break;
            case 2:
                modeKey = "gtswn.ui.redstone.mode.low";
                break;
            case 3:
                modeKey = "gtswn.ui.redstone.mode.high.lag";
                break;
            case 4:
                modeKey = "gtswn.ui.redstone.mode.low.lag";
                break;
            default:
                modeKey = "gtswn.ui.redstone.mode.unknown";
        }
        return translate("gtswn.ui.redstone.mode", translate(modeKey));
    }

    /**
     * 获取红石模式说明文本
     */
    private String getModeDescText() {
        switch (redstoneMode) {
            case 0:
                return translate("gtswn.ui.redstone.desc.off");
            case 1:
                return translate("gtswn.ui.redstone.desc.high");
            case 2:
                return translate("gtswn.ui.redstone.desc.low");
            case 3:
                return translate("gtswn.ui.redstone.desc.high.lag");
            case 4:
                return translate("gtswn.ui.redstone.desc.low.lag");
            default:
                return translate("gtswn.ui.redstone.desc.unknown");
        }
    }

    /** 根据 displayMode 返回模式显示文本（0=常规，1=科学，2=千位） */
    private String getModeTextForDisplayMode(int mode) {
        switch (mode) {
            case 1:
                return translate("gtswn.ui.mode.scientific");
            case 2:
                return translate("gtswn.ui.mode.metric");
            case 0:
            default:
                return translate("gtswn.ui.mode.normal");
        }
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setInteger("displayMode", displayMode);
        if (ownerUUID != null) {
            aNBT.setString("ownerUUID", ownerUUID.toString());
        }
        // 保存 EU/t 计算状态（用于红石功能）
        aNBT.setDouble("euPerTick", euPerTick);
        aNBT.setDouble("realtimeEuPerTick", realtimeEuPerTick);
        // v1.2.4：重新持久化测量历史（用于短时卸载直接续传）
        // 短时卸载（≤10秒）保留旧样本立即恢复变化率；长时卸载（>10秒）由 onPostTick 的 gap 检测清空
        // 由 EUDataSet 统一序列化（兼容旧 measurementHistory 格式）
        dataSet.saveToNBT(aNBT, "measurementHistory");
        nativeHistory.write(aNBT);

        // v1.2.1 修复：移除 lastWirelessEU 死代码
        // 原因：loadNBTData 从不读取 lastWirelessEU，写入只是浪费 NBT 空间和性能
        // 退出重进后会重新从 WirelessNetworkManager 获取，无需持久化

        // 保存红石控制状态
        aNBT.setInteger("redstoneMode", redstoneMode);
        // 保存红石检测时间戳（用于跨加载持续 0.1s 响应）
        aNBT.setLong("lastRedstoneCheckTick", lastRedstoneCheckTick);
        // 保存 UI/EUt 检测时间戳（v1.2.4：用于 onPostTick 的 gap 检测，判断长时/短时卸载）
        aNBT.setLong("lastCheckTick", lastCheckTick);
        // 保存锚定参数模式（0=电网电量，1=电网状态）
        aNBT.setInteger("anchorMode", anchorMode);
        aNBT.setString("param1Value", param1Value.toString());
        aNBT.setString("param2Value", param2Value.toString());
        aNBT.setBoolean("redstoneOutput", redstoneOutput);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        displayMode = aNBT.getInteger("displayMode");
        if (aNBT.hasKey("ownerUUID")) {
            try {
                ownerUUID = UUID.fromString(aNBT.getString("ownerUUID"));
            } catch (Exception e) {
                ownerUUID = null;
            }
        }
        // 加载 EU/t 计算状态（用于红石功能）
        euPerTick = aNBT.getDouble("euPerTick");
        realtimeEuPerTick = aNBT.getDouble("realtimeEuPerTick");
        // 注：unchangedCount 已废弃（300s 窗口均值算法不再使用），不再读取
        // v1.2.4：恢复测量历史（用于短时卸载直接续传）
        // 兼容性：v1.2.3 存档无此键时 loadFromNBT 内部 hasKey 检查跳过；
        // v1.2.2 之前存档有此键，正常恢复；EUDataSet 已处理 count>CAPACITY 情况
        dataSet.loadFromNBT(aNBT, "measurementHistory");
        nativeHistory.read(aNBT);
        // 注意：lastWirelessEU 不需要保存，因为退出重进后会重新从 WirelessNetworkManager 获取

        // 加载红石控制状态
        redstoneMode = aNBT.getInteger("redstoneMode");
        // 加载红石检测时间戳（用于跨加载持续 0.1s 响应）
        lastRedstoneCheckTick = aNBT.getLong("lastRedstoneCheckTick");
        // 加载 UI/EUt 检测时间戳（v1.2.4：用于 onPostTick 的 gap 检测，判断长时/短时卸载）
        // 旧存档无此键时 getLong 返回 0，首次 onPostTick 立即触发，兼容性 OK
        lastCheckTick = aNBT.getLong("lastCheckTick");
        // 加载锚定参数模式（0=电网电量，1=电网状态）
        anchorMode = aNBT.getInteger("anchorMode");
        anchorMode = Math.max(0, Math.min(2, anchorMode));
        if (aNBT.hasKey("param1Value")) {
            param1Value = new BigInteger(aNBT.getString("param1Value"));
        }
        if (aNBT.hasKey("param2Value")) {
            param2Value = new BigInteger(aNBT.getString("param2Value"));
        }
        // 加载保存的红石输出状态
        boolean savedRedstoneOutput = aNBT.getBoolean("redstoneOutput");

        // 重新计算当前的红石输出状态（基于加载的参数和当前锚定值）
        // v1.2.1 修复：模式3/4 改为与 updateRedstoneOutput 一致的滞后逻辑（加载时 redstoneOutput 默认 false，即"未输出"状态）
        // O2-11：收敛到 computeRedstoneOutput 纯函数，滞后模式传 false（未输出状态判定，现状语义；
        // 滞后带重载闪断的行为修正 O2-12 另行独立 commit）
        BigInteger currentEU = getAnchorValue();
        if (currentEU != null && redstoneMode > 0) {
            // 根据红石模式和参数重新判断是否应该输出
            redstoneOutput = computeRedstoneOutput(redstoneMode, currentEU, param1Value, param2Value, false);
        } else {
            // 如果无法获取电网能量，使用保存的状态
            redstoneOutput = savedRedstoneOutput;
        }
        redstoneSettingsDirty = true;
        hasEvaluatedRedstone = false;
        lastEvaluatedVersion = Long.MIN_VALUE;
        textCacheDirty = true;

        // 通知方块更新（刷新贴图）
        if (getBaseMetaTileEntity() != null) {
            getBaseMetaTileEntity().issueTextureUpdate();
        }
    }

    /** ×10 按钮饱和乘法（SWN-BUG-04）：值超出 {@code ±Long.MAX_VALUE/10} 时钳制到对应边界。 */
    private static long safeMul10(long value) {
        if (value > Long.MAX_VALUE / 10L) {
            return Long.MAX_VALUE;
        }
        if (value < Long.MIN_VALUE / 10L) {
            return Long.MIN_VALUE;
        }
        return value * 10L;
    }

    /**
     * + 按钮饱和加法（SWN-BUG-04）：相加溢出时钳制到 long 边界，防止回绕。
     */
    private static long safeAddStep(long value, long step) {
        return SaturatingLong.add(value, step);
    }
}
