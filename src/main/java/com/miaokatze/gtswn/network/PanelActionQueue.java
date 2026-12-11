// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import java.util.concurrent.ArrayBlockingQueue;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanel;
import com.miaokatze.gtswn.common.util.DebugTestGate;
import com.miaokatze.gtswn.common.util.PlayerRequestQueue;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** 面板操作待处理队列（B07 = O2-B07，吸收 B2-01 修复）：包 2/3 的「Netty 入队 → 主线程 drain」。 */
public final class PanelActionQueue {

    /** 待处理操作队列（仅缓存载荷，主线程 drain 时再复验在线/距离/TE 类型） */
    private static final int MAX_PENDING = 1024, TICK_BUDGET = 64;
    private static final ArrayBlockingQueue<PanelAction> PENDING = new ArrayBlockingQueue<>(MAX_PENDING);
    private static final com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue.Trigger DRAIN_TRIGGER = new com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue.Trigger(
        PanelActionQueue::drain,
        () -> !PENDING.isEmpty());

    private PanelActionQueue() {}

    /**
     * 注册自宿主登出监听（排空由 {@link #DRAIN_TRIGGER} 自武装驱动，空闲 tick 零轮询）。
     */
    public static void register() {
        PanelActionQueue listener = new PanelActionQueue();
        FMLCommonHandler.instance()
            .bus()
            .register(listener);
    }

    /** Netty 线程入队：包 2 信息屏配置操作（EU/AE 图表配置行协议与 action 按钮） */
    public static void enqueueConfig(EntityPlayerMP player, int x, int y, int z, int action, String chartConfig) {
        if (player == null) return;
        ConfigAction pending = new ConfigAction(player, x, y, z, action, chartConfig);
        if (PENDING.offer(pending)) {
            pending.trace(false);
            DRAIN_TRIGGER.arm();
        }
    }

    /** Netty 线程入队：包 3 AE 标签页切换与监视列表操作 */
    public static void enqueueAETab(EntityPlayerMP player, int x, int y, int z, byte actionType, int tabIndex,
        NBTTagCompound stackData) {
        if (player == null) return;
        AETabAction pending = new AETabAction(player, x, y, z, actionType, tabIndex, stackData);
        if (PENDING.offer(pending)) {
            pending.trace(false);
            DRAIN_TRIGGER.arm();
        }
    }

    /**
     * 主线程逐条处理：复验在线/维度/距离/TE 类型后应用，每 tick 最多 64 条。
     * <p>
     * 复验失败（掉线/远离/方块已破坏替换）静默丢弃，与旧 Netty 直改路径的 8 格拦截语义一致。
     */
    public static void drain() {
        for (int processed = 0; processed < TICK_BUDGET; processed++) {
            PanelAction action = PENDING.poll();
            if (action == null) break;
            EntityPlayerMP player = action.player;
            if (!PlayerRequestQueue.isOnline(player) || player.dimension != action.dimension) {
                continue;
            }
            World world = player.worldObj;
            if (world == null || player.getDistanceSq(action.x + 0.5D, action.y + 0.5D, action.z + 0.5D) > 64D) {
                continue;
            }
            if (!world.blockExists(action.x, action.y, action.z)) continue;
            TileEntity tile = world.getTileEntity(action.x, action.y, action.z);
            if (!(tile instanceof TileEntityNetworkInfoPanel)) {
                continue;
            }
            try {
                action.apply((TileEntityNetworkInfoPanel) tile);
                action.trace(true);
            } catch (Throwable t) {
                GTSimpleWirelessNetwork.LOG.error("[PanelActionQueue] 面板操作应用异常（丢弃该条，继续后续）", t);
            }
        }
    }

    /** ServerTickEvent END phase 主线程排空（由 ServerTickTaskQueue 统一调度） */
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        drain();
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.player instanceof EntityPlayerMP)) return;
        EntityPlayerMP player = (EntityPlayerMP) event.player;
        PENDING.removeIf(action -> action.player == player);
        WirelessEURequestQueue.onLogout(player);
        com.miaokatze.gtswn.common.quantum.QuantumTerminalRequestQueue.onLogout(player);
    }

    public static void clear() {
        PENDING.clear();
    }

    /** 面板操作载荷：发起玩家 + 目标信息屏坐标，apply 为逐字搬迁的操作逻辑 */
    private abstract static class PanelAction {

        /** 发起玩家（Netty 线程捕获引用，drain 时复验在线） */
        protected final EntityPlayerMP player;
        protected final int dimension;

        /** 目标信息屏坐标 */
        protected final int x;
        protected final int y;
        protected final int z;

        /** Observation-only scenario provenance, captured on enqueue and never used for authorization. */
        private final long probeToken;

        PanelAction(EntityPlayerMP player, int x, int y, int z) {
            this.player = player;
            this.dimension = player.dimension;
            this.x = x;
            this.y = y;
            this.z = z;
            this.probeToken = DebugTestGate.probesActive()
                ? BusinessDiagnostics.queueToken(player == null ? null : player.worldObj, x, y, z)
                : 0L;
        }

        void trace(boolean executed) {
            if (!DebugTestGate.probesActive()) return;
            BusinessDiagnostics.queue(probeToken, player == null ? null : player.worldObj, x, y, z, executed);
        }

        /** 主线程复验通过后对目标信息屏应用操作（自包 2/3 Handler 逐字搬迁） */
        abstract void apply(TileEntityNetworkInfoPanel panel);
    }

    /** 包 2 载荷：{@link PacketUpdateNetworkInfoPanelConfig}（原 Handler.apply 逻辑） */
    private static final class ConfigAction extends PanelAction {

        private final int action;
        private final String chartConfig;

        ConfigAction(EntityPlayerMP player, int x, int y, int z, int action, String chartConfig) {
            super(player, x, y, z);
            this.action = action;
            this.chartConfig = chartConfig;
        }

        @Override
        void apply(TileEntityNetworkInfoPanel panel) {
            if (action == PacketUpdateNetworkInfoPanelConfig.ACTION_CHART_CONFIG) {
                panel.applyChartConfig(chartConfig);
            } else if (action == PacketUpdateNetworkInfoPanelConfig.ACTION_AE_CHART_CONFIG) {
                panel.applyAEChartConfig(chartConfig);
            } else if (action >= 0) {
                panel.applyConfigAction(action);
            }
        }
    }

    /** 包 3 载荷：{@link PacketUpdateAETabState}（原 Handler switch 逻辑） */
    private static final class AETabAction extends PanelAction {

        private final byte actionType;
        private final int tabIndex;
        private final NBTTagCompound stackData;

        AETabAction(EntityPlayerMP player, int x, int y, int z, byte actionType, int tabIndex,
            NBTTagCompound stackData) {
            super(player, x, y, z);
            this.actionType = actionType;
            this.tabIndex = tabIndex;
            this.stackData = stackData;
        }

        @Override
        void apply(TileEntityNetworkInfoPanel panel) {
            switch (actionType) {
                case 0: // 切换标签页
                    panel.setCurrentTab(tabIndex);
                    break;
                case 1: // 走势图绑定物品
                    if (stackData != null) {
                        ItemStack stack = ItemStack.loadItemStackFromNBT(stackData);
                        panel.setChartItem(stack);
                    }
                    break;
                case 2: // 走势图绑定流体
                    if (stackData != null) {
                        FluidStack fluid = FluidStack.loadFluidStackFromNBT(stackData);
                        panel.setChartFluid(fluid);
                    }
                    break;
                case 3: // 监控列表切换物品
                    if (stackData != null) {
                        ItemStack stack = ItemStack.loadItemStackFromNBT(stackData);
                        panel.toggleItemMonitor(stack);
                    }
                    break;
                case 4: // 监控列表切换流体
                    if (stackData != null) {
                        FluidStack fluid = FluidStack.loadFluidStackFromNBT(stackData);
                        panel.toggleFluidMonitor(fluid);
                    }
                    break;
                case 5: // 清除走势图绑定
                    panel.clearAEBinding();
                    break;
                case 6: // 清除 AE 实时监控全部物品与流体
                    panel.clearAllAEMonitors();
                    break;
                default:
                    break;
            }
        }
    }
}
