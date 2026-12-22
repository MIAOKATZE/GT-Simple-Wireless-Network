// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.main;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.miaokatze.gtswn.Tags;
import com.miaokatze.gtswn.common.util.AnimationQualityHints;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLLoadCompleteEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;

/**
 * 模组主类
 * 负责模组的入口管理、生命周期事件分发以及代理类的初始化。
 */
@Mod(
    modid = GTSimpleWirelessNetwork.MODID,
    version = Tags.VERSION,
    name = "GTSimpleWirelessNetwork",
    acceptedMinecraftVersions = "[1.7.10]",
    // required-before:gregtech 确保 GTSWN 的 preInit 在 GT preInit 之前执行
    // 这是 sAfterGTPreload 方案的前置条件：本 mod 需在 GT PreInit 末尾遍历 sAfterGTPreload 队列之前完成 Runnable 添加
    // 参考 GigaGramFab.java 行 45 的 required-before:gregtech 模式
    // after:betterquesting 是纯排序约束（不要求 BQ 存在）：确保 BQ 的 serverStarting
    // default load（clear + config 重载）先行完成，GTSWN 的任务注入在其后幂等追加
    dependencies = "required-after:miaokatzecore@[1.0.22,);required-before:gregtech;required-after:appliedenergistics2;after:betterquesting;after:Baubles;")
public class GTSimpleWirelessNetwork {

    // 模组唯一标识符 (Mod ID)
    public static final String MODID = "gtswn";

    @Mod.Instance(MODID)
    public static GTSimpleWirelessNetwork instance;

    // 日志记录器，用于输出模组运行信息
    public static final Logger LOG = LogManager.getLogger(MODID);

    // 代理类实例，用于处理客户端和服务端的差异化逻辑
    @SidedProxy(
        clientSide = "com.miaokatze.gtswn.main.ClientProxy",
        serverSide = "com.miaokatze.gtswn.main.CommonProxy")
    public static CommonProxy proxy;

    /**
     * 预初始化阶段 (PreInit)
     * 模组加载的最早阶段，通常用于读取配置、注册方块和物品。
     */
    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        proxy.preInit(event);
    }

    /**
     * 初始化阶段 (Init)
     * 在此阶段进行模组的详细设置，如注册配方、初始化数据结构等。
     */
    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }

    /**
     * 后初始化阶段 (PostInit)
     * 处理与其他模组的交互，确保所有模组都已加载完毕后再进行最终配置。
     */
    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit(event);
    }

    /**
     * 服务器启动阶段
     * 用于注册服务器端命令或处理服务器特有的初始化逻辑。
     */
    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        proxy.serverStarting(event);
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        com.miaokatze.gtswn.common.monitoring.ae.AEGridIdentityData.beginShutdown();
        com.miaokatze.gtswn.common.util.SavedDataUtil.clearAll();
        if (com.miaokatze.gtswn.common.util.DebugTestGate.isEnabled())
            com.miaokatze.gtswn.common.util.DebugTestGate.harness()
                .shutdown();
    }

    @Mod.EventHandler
    public void serverStopped(FMLServerStoppedEvent event) {
        if (com.miaokatze.gtswn.common.util.DebugTestGate.isEnabled())
            com.miaokatze.gtswn.common.util.DebugTestGate.harness()
                .shutdown();
        com.miaokatze.gtswn.common.util.SavedDataUtil.clearAll();
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.clearTasks();
        com.miaokatze.gtswn.common.machine.WirelessEnergyMonitorScheduler.clear();
        com.miaokatze.gtswn.common.monitoring.WirelessAccountVersions.clear();
        com.miaokatze.gtswn.common.monitoring.ae.AEGridIdentityData.endSession();
        com.miaokatze.gtswn.common.monitoring.MonitoringRuntime.stop();
        AnimationQualityHints.clear();
        com.miaokatze.gtswn.network.PanelActionQueue.clear();
        com.miaokatze.gtswn.network.PacketQuantumTerminalSwapBus.clear();
        com.miaokatze.gtswn.network.WirelessEURequestQueue.clear();
        com.miaokatze.gtswn.common.quantum.QuantumTerminalRequestQueue.clear();
        com.miaokatze.gtswn.common.engineering.EngineeringDashboardSessions.clear();
        com.miaokatze.gtswn.network.PacketQuantumMigration.clearServerState();
        com.miaokatze.gtswn.network.PacketQuantumIncorporation.clearServerState();
        com.miaokatze.gtswn.network.PacketRequestQuantumReveal.clearServerState();
        com.miaokatze.gtswn.network.PacketTerminalGesture.clearServerState();
        com.miaokatze.gtswn.network.NodeRevealRequestQueue.clearServerState();
        com.miaokatze.gtswn.network.LinkNodeDismantleMarkerQueue.clearServerState();
        com.miaokatze.gtswn.network.PacketSetQuantumNetworkColor.clearServerState();
        com.miaokatze.gtswn.network.PacketSetQuantumNetworkSafety.clearContexts();
        com.miaokatze.gtswn.network.PacketRenameQuantumTerminal.clearPending();
        com.miaokatze.gtswn.crossmod.mm.CopySummary.clear();
        com.miaokatze.gtswn.network.PacketDeviceTeleportRequest.clearPending();
        com.miaokatze.gtswn.network.DeviceLinkActionQueue.clear();
        com.miaokatze.gtswn.common.quantum.QuantumConnectionSecurity.clearConnections();
        com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode.clearDeferredBridges();
        com.miaokatze.gtswn.common.device.DeviceFlowMonitor.clear();
        com.miaokatze.gtswn.common.baubles.TerminalBaubles.clear();
        com.miaokatze.gtswn.common.device.DeviceTerminalSettings.clear();
        com.miaokatze.gtswn.common.device.DeviceTerminalRequestQueue.clear();
        com.miaokatze.gtswn.common.gui.CoverUiRedirectQueue.clear();
        com.miaokatze.gtswn.network.PacketRequestQuantumInfo.clear();
        com.miaokatze.gtswn.common.quantum.QuantumSecurityFeedback.clear();
        com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyIdentityIndex.clear();
    }

    /**
     * 服务器已启动阶段（v1.5.15 新增）。
     * <p>
     * 所有世界已加载，用于触发网络信息屏历史数据的过期清理。
     */
    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent event) {
        if (proxy != null) {
            try {
                proxy.serverStarted(event);
            } catch (Throwable t) {
                LOG.error("在 serverStarted 阶段调用代理类时发生错误", t);
            }
        }
    }

    /**
     * 模组加载完成阶段
     * 在所有模组都加载完成后调用，适合执行最终的兼容性检查或补救措施。
     */
    @Mod.EventHandler
    public void loadComplete(FMLLoadCompleteEvent event) {
        if (proxy != null) {
            try {
                proxy.loadComplete(event);
            } catch (Throwable t) {
                LOG.error("在 loadComplete 阶段调用代理类时发生错误", t);
            }
        }
    }
}
