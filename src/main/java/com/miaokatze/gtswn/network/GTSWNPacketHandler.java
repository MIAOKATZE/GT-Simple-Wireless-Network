// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import net.minecraftforge.common.MinecraftForge;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;

/**
 * GTSWN 网络包通道与注册中心。
 * <p>
 * 用于修复「便携无线监测终端在服务器中始终显示 0EU」的 Bug：
 * GlobalEnergy 数据仅存在于服务端，客户端直接调用 {@code WirelessNetworkManager.getUserEU} 恒返 0，
 * 故改为客户端周期性发请求包、服务端查询后回响应包的 C→S→C 模式。
 * <p>
 * discriminator 分配约定：
 * <ul>
 * <li>0 = {@link PacketRequestWirelessEU}（C→S 请求 EU）</li>
 * <li>1 = {@link PacketResponseWirelessEU}（S→C 响应 EU）</li>
 * <li>2 = {@link PacketUpdateNetworkInfoPanelConfig}（C→S 信息屏配置）</li>
 * <li>3 = {@link PacketUpdateAETabState}（C→S AE 标签页+监视列表）</li>
 * <li>4 = {@link PacketSyncAEMonitorData}（S→C AE 监控数据同步）</li>
 * <li>5 = {@link PacketRequestQuantumTerminalData}（C→S 请求量子终端数据）</li>
 * <li>6 = {@link PacketSyncQuantumTerminalData}（S→C 量子终端数据同步，全量 24 字段；
 * O2-17 后不再由包 5 轮询路径发送，保留作协议回退位与 GUI 回扩位）</li>
 * <li>7 = {@link PacketSyncQuantumTerminalDataLite}（S→C 量子终端短回包，仅 GUI 消费的
 * 9 字段固定 30B；O2-17：终端轮询回包 119+~10N→30B，满配 -97.9%）</li>
 * <li>8 = {@link PacketRequestDeviceTerminalData}（C→S 请求设备信息终端数据，无字段；
 * Handler 仅入队 DeviceTerminalRequestQueue，ServerTick END 主线程版本校验分页回发）</li>
 * <li>9 = {@link PacketSyncDeviceTerminalData}（S→C 设备信息终端数据分页同步，
 * 128 条/页 entryTotal 封顶 1024，全防御反序列化，客户端经 @SidedProxy 切主线程写缓存）</li>
 * <li>10 = {@link PacketDeviceTerminalAction}（C→S 设备信息终端 GUI 动作：排序/计数法/
 * 解绑/传送；照 PanelActionQueue 模式 Netty 入队→主线程 drain）</li>
 * <li>11 = {@link PacketRequestNodeReveal}（C→S 手持链路终端节点显形请求，无字段；
 * Handler 仅入队 NodeRevealRequestQueue，ServerTick END 主线程复验手持/存活/冷却后
 * 查询 WirelessNodeRegistry 并按 tap 模式过滤回发）</li>
 * <li>12 = {@link PacketSyncNodeReveal}（S→C 节点显形同步：count 封顶 256 + N×{x,y,z,type} +
 * 服务端本维 world tick + durationTicks=300；空列表语义=客户端清缓存；
 * 客户端经 @SidedProxy 切主线程写 WirelessNodeRevealRenderer 缓存）</li>
 * <li>13 = {@link PacketQuantumTerminalSwapBus}（C→S 量子终端「裸部件 cable-bus 原位替换」：
 * x/y/z/命中面；Netty 入队→本类内聚 ServerTickEvent(END) 主线程 drain，校验+迁移+回滚；
 * 配套客户端拦截处理器由 ClientProxy 注册）</li>
 * <li>14 = {@link PacketAltDismantleMarker}（C→S Alt+扳手左键拆机标记，无字段；
 * Handler 仅入队 LinkNodeDismantleMarkerQueue，ServerTick END 主线程写 20t TTL 标记，
 * 供覆盖板拆机事件处理器在 BlockEvent.BreakEvent 中走静默清除路径）</li>
 * </ul>
 */
public class GTSWNPacketHandler {

    /** 模组网络通道名（与 modid 保持一致便于识别） */
    public static final SimpleNetworkWrapper NETWORK = NetworkRegistry.INSTANCE.newSimpleChannel("gtswn");

    /**
     * 注册所有网络包。需在 {@code CommonProxy.preInit} 阶段调用一次。
     * <p>
     * 注册顺序即 discriminator 编号，勿随意调整已占用编号以免协议失配。
     */
    public static void register() {
        // 0: 客户端→服务端 请求 EU
        NETWORK.registerMessage(PacketRequestWirelessEU.Handler.class, PacketRequestWirelessEU.class, 0, Side.SERVER);
        // 1: 服务端→客户端 响应 EU
        NETWORK.registerMessage(PacketResponseWirelessEU.Handler.class, PacketResponseWirelessEU.class, 1, Side.CLIENT);
        NETWORK.registerMessage(
            PacketUpdateNetworkInfoPanelConfig.Handler.class,
            PacketUpdateNetworkInfoPanelConfig.class,
            2,
            Side.SERVER);
        // 3: 客户端→服务端 AE 标签页切换+监视列表操作
        NETWORK.registerMessage(PacketUpdateAETabState.Handler.class, PacketUpdateAETabState.class, 3, Side.SERVER);
        // 4: 服务端→客户端 AE 监控数据同步
        NETWORK.registerMessage(PacketSyncAEMonitorData.Handler.class, PacketSyncAEMonitorData.class, 4, Side.CLIENT);
        // 5: 客户端→服务端 请求量子终端数据（无字段，服务端取玩家手持校验）
        NETWORK.registerMessage(
            PacketRequestQuantumTerminalData.Handler.class,
            PacketRequestQuantumTerminalData.class,
            5,
            Side.SERVER);
        // 6: 服务端→客户端 量子终端数据同步
        NETWORK.registerMessage(
            PacketSyncQuantumTerminalData.Handler.class,
            PacketSyncQuantumTerminalData.class,
            6,
            Side.CLIENT);
        // 7: 服务端→客户端 量子终端短回包（O2-17：轮询路径专用，仅 9 字段 30B）
        NETWORK.registerMessage(
            PacketSyncQuantumTerminalDataLite.Handler.class,
            PacketSyncQuantumTerminalDataLite.class,
            7,
            Side.CLIENT);
        // 8: 客户端→服务端 请求设备信息终端数据（无字段；Netty 入队→主线程版本校验分页回发）
        NETWORK.registerMessage(
            PacketRequestDeviceTerminalData.Handler.class,
            PacketRequestDeviceTerminalData.class,
            8,
            Side.SERVER);
        // 9: 服务端→客户端 设备信息终端数据分页同步（客户端 Handler 双端类型经 @SidedProxy 委托）
        NETWORK.registerMessage(
            PacketSyncDeviceTerminalData.Handler.class,
            PacketSyncDeviceTerminalData.class,
            9,
            Side.CLIENT);
        // 10: 客户端→服务端 设备信息终端 GUI 动作（Netty 入队→DeviceTerminalActionQueue 主线程 drain）
        NETWORK.registerMessage(
            PacketDeviceTerminalAction.Handler.class,
            PacketDeviceTerminalAction.class,
            10,
            Side.SERVER);
        // 11: 客户端→服务端 手持链路终端节点显形请求（无字段；Netty 入队→NodeRevealRequestQueue 主线程 drain）
        NETWORK.registerMessage(PacketRequestNodeReveal.Handler.class, PacketRequestNodeReveal.class, 11, Side.SERVER);
        // 12: 服务端→客户端 节点显形同步（客户端 Handler 双端类型经 @SidedProxy 委托）
        NETWORK.registerMessage(PacketSyncNodeReveal.Handler.class, PacketSyncNodeReveal.class, 12, Side.CLIENT);
        // 13: 客户端→服务端 量子终端裸部件 bus 原位替换（Netty 入队→本包类内聚主线程 drain）
        NETWORK.registerMessage(
            PacketQuantumTerminalSwapBus.Handler.class,
            PacketQuantumTerminalSwapBus.class,
            13,
            Side.SERVER);
        // 14: 客户端→服务端 Alt+扳手左键拆机标记（无字段；Netty 入队→LinkNodeDismantleMarkerQueue
        // 主线程写 20t TTL 标记，BlockEvent.BreakEvent 消费走链路节点静默清除路径）
        NETWORK
            .registerMessage(PacketAltDismantleMarker.Handler.class, PacketAltDismantleMarker.class, 14, Side.SERVER);
        // 包 13 配套：主线程排水器（双端注册安全，客户端队列恒空）。
        // 右击预览拦截器仅由 ClientProxy 注册，服务端不加载客户端交互类。
        PacketQuantumTerminalSwapBus.register();
        NETWORK.registerMessage(
            PacketQuantumIncorporation.Handler.class,
            PacketQuantumIncorporation.class,
            15,
            Side.SERVER);
        NETWORK.registerMessage(
            PacketRequestQuantumReveal.Handler.class,
            PacketRequestQuantumReveal.class,
            16,
            Side.SERVER);
        NETWORK.registerMessage(
            PacketSyncQuantumIncorporationState.Handler.class,
            PacketSyncQuantumIncorporationState.class,
            17,
            Side.CLIENT);
        NETWORK.registerMessage(
            PacketSetQuantumNetworkColor.Handler.class,
            PacketSetQuantumNetworkColor.class,
            18,
            Side.SERVER);
        NETWORK.registerMessage(PacketLinkNodeInstalled.Handler.class, PacketLinkNodeInstalled.class, 19, Side.CLIENT);
        NETWORK.registerMessage(PacketTerminalGesture.Handler.class, PacketTerminalGesture.class, 20, Side.SERVER);
        NETWORK.registerMessage(
            PacketRequestPortableMonitor.Handler.class,
            PacketRequestPortableMonitor.class,
            21,
            Side.SERVER);
        NETWORK
            .registerMessage(PacketSyncPortableMonitor.Handler.class, PacketSyncPortableMonitor.class, 22, Side.CLIENT);
        NETWORK.registerMessage(
            PacketSyncDeviceTerminalSettings.Handler.class,
            PacketSyncDeviceTerminalSettings.class,
            23,
            Side.CLIENT);
        NETWORK.registerMessage(
            PacketDeviceTerminalVisualAction.Handler.class,
            PacketDeviceTerminalVisualAction.class,
            24,
            Side.SERVER);
        NETWORK.registerMessage(
            PacketSyncDeviceTerminalVisualState.Handler.class,
            PacketSyncDeviceTerminalVisualState.class,
            25,
            Side.CLIENT);
        NETWORK.registerMessage(PacketQuantumMigration.Handler.class, PacketQuantumMigration.class, 26, Side.SERVER);
        NETWORK.registerMessage(
            PacketQuantumMigrationResult.Handler.class,
            PacketQuantumMigrationResult.class,
            27,
            Side.CLIENT);
        NETWORK
            .registerMessage(PacketRequestQuantumInfo.Handler.class, PacketRequestQuantumInfo.class, 28, Side.SERVER);
        PacketRequestQuantumInfo.Drain quantumInfoDrain = new PacketRequestQuantumInfo.Drain();
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "PacketRequestQuantumInfo",
            () -> quantumInfoDrain.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        PacketQuantumMigration.Drain quantumMigrationDrain = new PacketQuantumMigration.Drain();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(quantumMigrationDrain);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "PacketQuantumMigration",
            () -> quantumMigrationDrain.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        PacketTerminalGesture.Drain terminalGestureDrain = new PacketTerminalGesture.Drain();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(terminalGestureDrain);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "PacketTerminalGesture",
            () -> terminalGestureDrain.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        NETWORK.registerMessage(
            PacketSetQuantumNetworkSafety.Handler.class,
            PacketSetQuantumNetworkSafety.class,
            29,
            Side.SERVER);
        PacketSetQuantumNetworkSafety.Drain quantumSafetyDrain = new PacketSetQuantumNetworkSafety.Drain();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(quantumSafetyDrain);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "PacketSetQuantumNetworkSafety",
            () -> quantumSafetyDrain.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        NETWORK.registerMessage(
            PacketRenameQuantumTerminal.Handler.class,
            PacketRenameQuantumTerminal.class,
            30,
            Side.SERVER);
        PacketRenameQuantumTerminal.Drain renameTerminalDrain = new PacketRenameQuantumTerminal.Drain();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(renameTerminalDrain);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "PacketRenameQuantumTerminal",
            () -> renameTerminalDrain.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        NETWORK.registerMessage(
            PacketTerminalBaubleAction.Handler.class,
            PacketTerminalBaubleAction.class,
            31,
            Side.SERVER);
        NETWORK
            .registerMessage(PacketTerminalBaubleState.Handler.class, PacketTerminalBaubleState.class, 32, Side.CLIENT);
        NETWORK.registerMessage(
            PacketEngineeringSubscribe.Handler.class,
            PacketEngineeringSubscribe.class,
            33,
            Side.SERVER);
        NETWORK
            .registerMessage(PacketEngineeringSnapshot.Handler.class, PacketEngineeringSnapshot.class, 34, Side.CLIENT);
        NETWORK.registerMessage(
            PacketEngineeringDeviceAction.Handler.class,
            PacketEngineeringDeviceAction.class,
            35,
            Side.SERVER);
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(new com.miaokatze.gtswn.common.engineering.EngineeringDashboardSessions());
        // Negotiated monitoring extensions. Existing discriminator assignments remain unchanged.
        NETWORK
            .registerMessage(PacketMonitorCapabilities.Handler.class, PacketMonitorCapabilities.class, 36, Side.CLIENT);
        NETWORK.registerMessage(
            PacketRequestPortableHistory.Handler.class,
            PacketRequestPortableHistory.class,
            37,
            Side.SERVER);
        NETWORK
            .registerMessage(PacketSyncPortableHistory.Handler.class, PacketSyncPortableHistory.class, 38, Side.CLIENT);
        NETWORK.registerMessage(
            PacketRequestDeviceTerminalDelta.Handler.class,
            PacketRequestDeviceTerminalDelta.class,
            39,
            Side.SERVER);
        NETWORK.registerMessage(
            PacketSyncDeviceTerminalDelta.Handler.class,
            PacketSyncDeviceTerminalDelta.class,
            40,
            Side.CLIENT);
        NETWORK
            .registerMessage(PacketEngineeringControl.Handler.class, PacketEngineeringControl.class, 41, Side.SERVER);
        NETWORK
            .registerMessage(PacketEngineeringCompact.Handler.class, PacketEngineeringCompact.class, 42, Side.CLIENT);
        NETWORK.registerMessage(
            PacketQuantumIncorporationDelta.Handler.class,
            PacketQuantumIncorporationDelta.class,
            43,
            Side.CLIENT);
        NETWORK.registerMessage(PacketAckPanelHistory.Handler.class, PacketAckPanelHistory.class, 44, Side.SERVER);
        NETWORK.registerMessage(PacketSyncPanelHistory.Handler.class, PacketSyncPanelHistory.class, 45, Side.CLIENT);
        NETWORK.registerMessage(
            C2SPacketMonitorProfileAction.Handler.class,
            C2SPacketMonitorProfileAction.class,
            46,
            Side.SERVER);
        NETWORK
            .registerMessage(S2CPacketMonitorProfiles.Handler.class, S2CPacketMonitorProfiles.class, 47, Side.CLIENT);
        NETWORK.registerMessage(PacketDeviceLinkAction.Handler.class, PacketDeviceLinkAction.class, 48, Side.SERVER);
        NETWORK.registerMessage(
            PacketSyncDeviceLinkResult.Handler.class,
            PacketSyncDeviceLinkResult.class,
            49,
            Side.CLIENT);
        NETWORK.registerMessage(
            PacketTerminalLinkSettings.Handler.class,
            PacketTerminalLinkSettings.class,
            50,
            Side.SERVER);
        NETWORK.registerMessage(
            PacketSyncTerminalLinkSettings.Handler.class,
            PacketSyncTerminalLinkSettings.class,
            51,
            Side.CLIENT);
        NETWORK.registerMessage(
            PacketDeviceTeleportRequest.Handler.class,
            PacketDeviceTeleportRequest.class,
            52,
            Side.SERVER);
        NETWORK.registerMessage(
            PacketSyncDeviceTeleportQuote.Handler.class,
            PacketSyncDeviceTeleportQuote.class,
            53,
            Side.CLIENT);
        NETWORK.registerMessage(PacketSyncLinkLossRates.Handler.class, PacketSyncLinkLossRates.class, 54, Side.CLIENT);
        NETWORK.registerMessage(
            PacketSyncWirelessStorageSettings.Handler.class,
            PacketSyncWirelessStorageSettings.class,
            55,
            Side.CLIENT);
        PacketDeviceTeleportRequest.Drain deviceTeleportDrain = new PacketDeviceTeleportRequest.Drain();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(deviceTeleportDrain);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "PacketDeviceTeleportRequest",
            () -> deviceTeleportDrain.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        C2SPacketMonitorProfileAction.ServerQueue profileActionQueue = new C2SPacketMonitorProfileAction.ServerQueue();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(profileActionQueue);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "C2SPacketMonitorProfileAction",
            () -> profileActionQueue.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        com.miaokatze.gtswn.network.telemetry.MonitorCapabilities
            .configureFeatures(com.miaokatze.gtswn.network.telemetry.MonitorCapabilities.ALL);
        com.miaokatze.gtswn.network.telemetry.MonitorCapabilities monitorCapabilities = new com.miaokatze.gtswn.network.telemetry.MonitorCapabilities();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(monitorCapabilities);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "MonitorCapabilities",
            () -> monitorCapabilities.serverTick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        com.miaokatze.gtswn.network.telemetry.TelemetryTransport telemetryTransport = new com.miaokatze.gtswn.network.telemetry.TelemetryTransport();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(telemetryTransport);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "TelemetryTransport",
            () -> telemetryTransport.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(new com.miaokatze.gtswn.common.monitoring.MonitoringRuntime());
        NetworkPanelBroadcastPort panelBroadcastPort = new NetworkPanelBroadcastPort();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(panelBroadcastPort);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "NetworkPanelBroadcastPort",
            () -> panelBroadcastPort.onServerTick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        PacketSetQuantumNetworkColor.register();
        com.miaokatze.gtswn.common.quantum.QuantumIncorporationVisualSync visualSync = new com.miaokatze.gtswn.common.quantum.QuantumIncorporationVisualSync();
        MinecraftForge.EVENT_BUS.register(visualSync);
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(visualSync);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "QuantumIncorporationVisualSync",
            () -> visualSync.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        PacketQuantumIncorporation.Drain quantumIncorporationDrain = new PacketQuantumIncorporation.Drain();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(quantumIncorporationDrain);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "PacketQuantumIncorporation",
            () -> quantumIncorporationDrain.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        PacketRequestQuantumReveal.Drain quantumRevealDrain = new PacketRequestQuantumReveal.Drain();
        cpw.mods.fml.common.FMLCommonHandler.instance()
            .bus()
            .register(quantumRevealDrain);
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "PacketRequestQuantumReveal",
            () -> quantumRevealDrain.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        com.miaokatze.gtswn.common.quantum.QuantumIncorporationEvents incorporationEvents = new com.miaokatze.gtswn.common.quantum.QuantumIncorporationEvents();
        com.miaokatze.gtswn.common.util.ServerTickTaskQueue.registerEndHook(
            "QuantumIncorporationEvents",
            () -> incorporationEvents.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT));
        MinecraftForge.EVENT_BUS.register(incorporationEvents);
    }
}
