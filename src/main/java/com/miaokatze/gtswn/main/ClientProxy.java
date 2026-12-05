// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.main;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;

import com.cleanroommc.modularui.factory.ClientGUI;
import com.miaokatze.gtswn.client.DeviceTerminalClientCache;
import com.miaokatze.gtswn.client.DeviceTooltipHandler;
import com.miaokatze.gtswn.client.LinkNodeDismantleTriggerHandler;
import com.miaokatze.gtswn.client.LinkNodeVisualHandler;
import com.miaokatze.gtswn.client.QuantumIncorporationClientHandler;
import com.miaokatze.gtswn.client.QuantumIncorporationClientState;
import com.miaokatze.gtswn.client.QuantumNodeHighlightRenderer;
import com.miaokatze.gtswn.client.QuantumTerminalBusSwapHandler;
import com.miaokatze.gtswn.client.QuantumVoxelParticleHandler;
import com.miaokatze.gtswn.client.RevealTriggerHandler;
import com.miaokatze.gtswn.client.TerminalBaubleController;
import com.miaokatze.gtswn.client.WirelessNodeRevealRenderer;
import com.miaokatze.gtswn.client.WirelessTapHighlightRenderer;
import com.miaokatze.gtswn.client.gui.GuiDeviceInfoTerminal;
import com.miaokatze.gtswn.client.gui.GuiNetworkInfoPanel;
import com.miaokatze.gtswn.client.gui.GuiQuantumTerminal;
import com.miaokatze.gtswn.client.render.RenderNetworkInfoPanel;
import com.miaokatze.gtswn.client.render.RenderNetworkQuantumNode;
import com.miaokatze.gtswn.common.block.BlockNetworkQuantumNode;
import com.miaokatze.gtswn.common.command.CommandGTSWNClient;
import com.miaokatze.gtswn.common.hud.HudController;
import com.miaokatze.gtswn.common.hud.WirelessMonitorHUD;
import com.miaokatze.gtswn.common.items.ItemDeviceInfoTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumNetworkData;
import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanel;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.common.util.LinkLossRates;
import com.miaokatze.gtswn.crossmod.nei.NEIGTSWNConfig;
import com.miaokatze.gtswn.network.PacketSyncAEMonitorData;
import com.miaokatze.gtswn.network.PacketSyncDeviceTerminalData;
import com.miaokatze.gtswn.network.PacketSyncLinkLossRates;
import com.miaokatze.gtswn.network.PacketSyncNodeReveal;
import com.miaokatze.gtswn.network.PacketSyncQuantumIncorporationState;
import com.miaokatze.gtswn.network.PacketSyncQuantumTerminalData;
import com.miaokatze.gtswn.network.PacketSyncQuantumTerminalDataLite;
import com.miaokatze.gtswn.network.PacketSyncWirelessStorageSettings;
import com.miaokatze.gtswn.register.WirelessStorageBlocks;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.event.FMLInitializationEvent;

/**
 * 客户端代理类
 * 继承自 CommonProxy，用于处理仅在客户端（Client Side）执行的逻辑。
 * 例如：渲染注册、按键绑定、GUI 打开等。
 */
public class ClientProxy extends CommonProxy {

    @Override
    public void registerDynamoVisual(gregtech.api.interfaces.tileentity.IGregTechTileEntity tile) {
        LinkNodeVisualHandler.INSTANCE.registerDynamo(tile);
    }

    @Override
    public void receiveWirelessStorageSettings(WirelessStorageSettings settings, Object handler) {
        if (handler instanceof NetHandlerPlayClient source && source.getNetworkManager()
            .isChannelOpen()) {
            source.getNetworkManager()
                .channel()
                .attr(PacketSyncWirelessStorageSettings.CONNECTION_SETTINGS)
                .set(settings);
        }
    }

    @Override
    public WirelessStorageSettings displayedWirelessStorageSettings() {
        Minecraft client = Minecraft.getMinecraft();
        NetHandlerPlayClient current = client == null ? null : client.getNetHandler();
        if (current == null) return super.displayedWirelessStorageSettings();
        return current.getNetworkManager()
            .channel()
            .attr(PacketSyncWirelessStorageSettings.CONNECTION_SETTINGS)
            .get();
    }

    @Override
    public void receiveLinkLossRates(LinkLossRates rates, Object sourceHandler) {
        if (sourceHandler instanceof NetHandlerPlayClient source && source.getNetworkManager()
            .isChannelOpen())
            source.getNetworkManager()
                .channel()
                .attr(PacketSyncLinkLossRates.CONNECTION_RATES)
                .set(rates);
    }

    @Override
    public LinkLossRates displayedLinkLossRates() {
        Minecraft client = Minecraft.getMinecraft();
        NetHandlerPlayClient current = client == null ? null : client.getNetHandler();
        if (current == null) return super.displayedLinkLossRates();
        return current.getNetworkManager()
            .channel()
            .attr(PacketSyncLinkLossRates.CONNECTION_RATES)
            .get();
    }

    /**
     * HUD 业务控制器唯一实例（O2-B10：原 WirelessMonitorHUD 的 static 可变态收编为
     * HudState 实例，本字段即「唯一 static 持有点 = ClientProxy 注册处」；
     * 渲染器与 EU 回包路径经构造/本字段共享同一实例）。
     * <p>
     * 【v1.8.18】不在字段初始化器构造：@SidedProxy 实例构造先于 preInit 配置加载，
     * 而 HudState 数据集容量按 {@code Config.hudUpdateInterval} 计算，须等配置就绪。
     * 三个使用点（渲染注册 / EU 回包 / 模式切换）均不早于 {@link #init}。
     */
    private HudController hudController;

    @Override
    public boolean isQuantumIncorporationMode() {
        return QuantumIncorporationClientHandler.isAltDown();
    }

    @Override
    public void handleQuantumIncorporationClick(int x, int y, int z, boolean remove) {
        QuantumIncorporationClientHandler.requestIncorporation(x, y, z, remove);
    }

    @Override
    public void handleQuantumMigrationResult(long session, int result) {
        Minecraft.getMinecraft()
            .func_152344_a(() -> QuantumIncorporationClientHandler.receiveMigrationResult(session, result));
    }

    @Override
    public void handleSyncQuantumIncorporationState(PacketSyncQuantumIncorporationState message) {
        Minecraft minecraft = Minecraft.getMinecraft();
        World receivedWorld = minecraft.theWorld;
        minecraft.func_152344_a(
            () -> {
                if (minecraft.theWorld == receivedWorld) QuantumIncorporationClientState.accept(receivedWorld, message);
            });
    }

    @Override
    public void handleSyncQuantumNodeVisual(World syncedWorld, TileEntityNetworkQuantumNode node) {
        inReceivedWorld(
            world -> { if (world == syncedWorld) QuantumVoxelParticleHandler.INSTANCE.updateNativeNode(world, node); });
    }

    @Override
    public void handleRemoveQuantumNodeVisual(World syncedWorld, TileEntityNetworkQuantumNode node) {
        inReceivedWorld(
            world -> { if (world == syncedWorld) QuantumVoxelParticleHandler.INSTANCE.removeNativeNode(world, node); });
    }

    /**
     * 初始化阶段 (Init)
     * 在此阶段注册客户端特定的事件处理器，如 HUD 渲染器。
     */
    @Override
    public void init(FMLInitializationEvent event) {
        // 调用父类的 init 方法，确保通用逻辑正常执行
        super.init(event);
        WirelessStorageBlocks.registerClient();
        MinecraftForge.EVENT_BUS.register(new DeviceTooltipHandler());

        if (Loader.isModLoaded("NotEnoughItems")) {
            MinecraftForge.EVENT_BUS.register(new NEIGTSWNConfig());
        }

        // 【v1.8.18】preInit 已完成配置加载，此时构造才能让 HUD 数据集容量读到
        // 用户配置的检测间隔（字段初始化器会先于 preInit 执行，只能拿到编译期默认值）
        this.hudController = new HudController();
        com.miaokatze.gtswn.client.HudSessionLifecycle hudLifecycle = new com.miaokatze.gtswn.client.HudSessionLifecycle(
            this.hudController);
        MinecraftForge.EVENT_BUS.register(hudLifecycle);
        FMLCommonHandler.instance()
            .bus()
            .register(hudLifecycle);
        com.miaokatze.gtswn.client.PortableMonitorClientCache.registerKey();
        TerminalBaubleController.register();
        com.miaokatze.gtswn.client.engineering.EngineeringModeController.register();
        com.miaokatze.gtswn.client.engineering.DashboardInformation.register();
        FMLCommonHandler.instance()
            .bus()
            .register(new com.miaokatze.gtswn.client.PortableMonitorClientCache.TickListener());

        ClientCommandHandler.instance.registerCommand(new CommandGTSWNClient());
        if (com.miaokatze.gtswn.common.util.DebugTestGate.isEnabled())
            com.miaokatze.gtswn.common.util.DebugTestGate.harness()
                .clientInit();

        // 注册 HUD 渲染器到 Forge 事件总线（仅在客户端）
        // 注意：RenderGameOverlayEvent 是 Forge 事件，必须注册到 MinecraftForge.EVENT_BUS
        GTSimpleWirelessNetwork.LOG.info("[2/2] 注册客户端 HUD 渲染器...");
        MinecraftForge.EVENT_BUS.register(new WirelessMonitorHUD(this.hudController));
        // 注册无线链路终端辅助线渲染器（DrawBlockHighlightEvent，与 GT 扳手/覆盖板工具相同机制）
        MinecraftForge.EVENT_BUS.register(new WirelessTapHighlightRenderer());
        // v1.6.1 问题 2：注册量子节点放置预览框渲染器（手持已绑定量子终端瞄准可放置位置时画青色预览盒）
        MinecraftForge.EVENT_BUS.register(new QuantumNodeHighlightRenderer());
        // HIGHEST 先于 AE2 部件交互；客户端预览与点击拦截器不注册到专用服务器。
        QuantumTerminalBusSwapHandler terminalBus = new QuantumTerminalBusSwapHandler();
        MinecraftForge.EVENT_BUS.register(terminalBus);
        FMLCommonHandler.instance()
            .bus()
            .register(terminalBus);
        // 节点显形渲染器（RenderWorldLastEvent 穿墙线框 + WorldEvent.Unload 清缓存）：
        // 包 12 显形回包经 handleSyncNodeReveal 切主线程写缓存后由此绘制
        MinecraftForge.EVENT_BUS.register(new WirelessNodeRevealRenderer());
        com.miaokatze.gtswn.client.DeviceEnergyWorldRenderer deviceHeatmap = new com.miaokatze.gtswn.client.DeviceEnergyWorldRenderer();
        MinecraftForge.EVENT_BUS.register(deviceHeatmap);
        FMLCommonHandler.instance()
            .bus()
            .register(deviceHeatmap);
        MinecraftForge.EVENT_BUS.register(com.miaokatze.gtswn.client.DeviceTerminalAnchorRenderer.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(com.miaokatze.gtswn.client.DeviceTerminalAnchorRenderer.INSTANCE);
        // 两个终端共享 Alt+右击空气蓄力，由既有量子手势处理器的 FML Tick 推进。
        MinecraftForge.EVENT_BUS.register(new RevealTriggerHandler());
        QuantumIncorporationClientHandler incorporation = new QuantumIncorporationClientHandler();
        MinecraftForge.EVENT_BUS.register(incorporation);
        MinecraftForge.EVENT_BUS.register(new QuantumIncorporationClientState());
        MinecraftForge.EVENT_BUS.register(QuantumVoxelParticleHandler.INSTANCE);
        MinecraftForge.EVENT_BUS.register(LinkNodeVisualHandler.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(LinkNodeVisualHandler.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(QuantumVoxelParticleHandler.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(incorporation);
        // v1.8.23：Alt+扳手左键拆机持续标记触发器（ClientTickEvent END + Alt 按住 + 手持 GT 扳手
        // → 每 5t 重发 disc 14；v1.8.22 MouseEvent 按下沿版与即时破坏同 tick 竞态失效。
        // 1.7.10 的 TickEvent 挂 FML 总线，不在 Forge 总线）
        FMLCommonHandler.instance()
            .bus()
            .register(new LinkNodeDismantleTriggerHandler());
        ClientRegistry.bindTileEntitySpecialRenderer(TileEntityNetworkInfoPanel.class, new RenderNetworkInfoPanel());

        // v1.6.1 问题 1：注册量子节点 ISBRH（线缆形态：小核心 + 朝 AE 网格宿主的连接臂）。
        // 【双端安全】renderId 先由 register() 申请并注册渲染器，再回写到 Block 类的静态 int 字段，
        // Block.getRenderType 只读该 int，Block 类不引用任何 client 包类，服务端加载安全。
        RenderNetworkQuantumNode.register();
        BlockNetworkQuantumNode.renderId = RenderNetworkQuantumNode.INSTANCE.getRenderId();

        // HUD lifecycle is client-owned; no history is written into terminal NBT on logout.
    }

    /**
     * 【hotfix v1.5.14】客户端处理 EU 响应包：调度到主线程后写入 HUD 缓存。
     * <p>
     * 【线程安全】1.7.10 的 SimpleChannelHandlerWrapper.channelRead0 直接在 Netty 网络线程
     * 调用 onMessage，而 HUD 渲染在客户端主线程读取 static 缓存，两者并发会竞争 static 字段。
     * 故用 {@link Minecraft#func_152344_a(Runnable)}（1.7.10 中 addScheduledTask 的 SRG 名）
     * 把写操作调度到主线程。
     * <p>
     * 【类加载安全】本方法在 ClientProxy 中，ClientProxy 只在客户端被 @SidedProxy 机制加载，
     * 服务端不会加载本类，故可安全引用 {@code Minecraft} 等客户端类。
     */
    @Override
    public void handleResponseEU(String euStr) {
        // Legacy replies carry no request identity and cannot authorize writes into the current HUD.
    }

    @Override
    public void handleResponseEU(String euStr, long requestToken, Object sourceHandler) {
        Minecraft mc = Minecraft.getMinecraft();
        if (hudController == null || !(sourceHandler instanceof net.minecraft.client.network.NetHandlerPlayClient))
            return;
        Object connection = ((net.minecraft.client.network.NetHandlerPlayClient) sourceHandler).getNetworkManager();
        World receivedWorld = mc.theWorld;
        EntityPlayer receivedPlayer = mc.thePlayer;
        com.miaokatze.gtswn.common.hud.HudSession.Snapshot receivedSession = hudController
            .captureSession(receivedWorld, receivedPlayer, connection);
        if (receivedSession == null) return;
        mc.func_152344_a(() -> {
            Object activeConnection = mc.getNetHandler() == null ? null
                : mc.getNetHandler()
                    .getNetworkManager();
            if (mc.theWorld != receivedWorld || mc.thePlayer != receivedPlayer || activeConnection != connection)
                return;
            hudController
                .receiveSyncedEU(euStr, requestToken, receivedSession, mc.theWorld, mc.thePlayer, activeConnection);
        });
    }

    /**
     * 【hotfix v1.5.14】客户端处理 AE 监控数据同步包：定位信息屏 TileEntity，切回主线程后写入 AE 缓存。
     * <p>
     * 【线程安全】SimpleChannelHandlerWrapper 在 Netty 网络线程调用 onMessage，而 GUI/TESR
     * 在客户端主线程读取 TileEntity 字段，故用 {@link Minecraft#func_152344_a(Runnable)}
     * 把写操作调度到主线程，避免并发读到半更新状态。
     * <p>
     * 【类加载安全】本方法在 ClientProxy 中，ClientProxy 只在客户端被 @SidedProxy 机制加载，
     * 服务端不会加载本类，故可安全引用 {@code Minecraft.getMinecraft().theWorld}
     * （theWorld 字段类型为 WorldClient，@SideOnly(Side.CLIENT)）。
     */
    @Override
    public void handleSyncAEMonitorData(PacketSyncAEMonitorData msg) {
        inReceivedWorld(world -> {
            TileEntity tile = world.getTileEntity(msg.getX(), msg.getY(), msg.getZ());
            if (tile instanceof TileEntityNetworkInfoPanel) {
                ((TileEntityNetworkInfoPanel) tile)
                    .receiveAEMonitorData(msg.getChartSamples(), msg.getMonitorLatest(), msg.getMonitorAvg300s());
            }
        });
    }

    /** Network callbacks capture only the session; all world access happens on the client thread. */
    private static void inReceivedWorld(java.util.function.Consumer<World> action) {
        Minecraft minecraft = Minecraft.getMinecraft();
        World receivedWorld = minecraft.theWorld;
        Object receivedConnection = minecraft.getNetHandler();
        minecraft.func_152344_a(() -> {
            if (receivedWorld != null && receivedWorld == minecraft.theWorld
                && receivedConnection == minecraft.getNetHandler()) action.accept(receivedWorld);
        });
    }

    /**
     * 客户端处理量子终端数据同步包：切主线程后写入 GUI 静态缓存。
     * <p>
     * 【线程安全】与 {@link #handleSyncAEMonitorData} 同理：onMessage 运行在 Netty 网络线程，
     * 而 GuiQuantumTerminal 在客户端主线程读取静态缓存，故用
     * {@link Minecraft#func_152344_a(Runnable)} 把写操作调度到主线程。
     * <p>
     * 【类加载安全】本方法在 ClientProxy 中，仅客户端加载，可安全引用 Minecraft 与 GUI 类。
     */
    @Override
    public void handleSyncQuantumTerminalData(PacketSyncQuantumTerminalData msg) {
        final QuantumNetworkData data = msg.getData();
        if (data == null) {
            return;
        }
        // 1.7.10 API：func_152344_a 等价于 1.8+ 的 addScheduledTask，调度到客户端主线程
        inReceivedWorld(world -> GuiQuantumTerminal.receiveData(data));
    }

    /**
     * 客户端处理量子终端短回包（disc 7，O2-17）：切主线程后写入 GUI 静态缓存。
     * <p>
     * 线程安全与类加载安全模式同 {@link #handleSyncQuantumTerminalData}；
     * 短包仅 9 字段有效，receiveData 接口不变（GUI 零改动）。
     */
    @Override
    public void handleSyncQuantumTerminalDataLite(PacketSyncQuantumTerminalDataLite msg) {
        final QuantumNetworkData data = msg.getData();
        if (data == null) {
            return;
        }
        inReceivedWorld(world -> GuiQuantumTerminal.receiveData(data));
    }

    /**
     * 客户端处理设备信息终端数据分页同步包（disc 9，阶段 D2）：切主线程后写
     * {@link DeviceTerminalClientCache}（分页到齐整体替换防撕裂，缓存锚点=终端 UUID
     * 不随 GUI 关闭清空）。
     * <p>
     * 线程安全与类加载安全模式同 {@link #handleSyncQuantumTerminalData}：onMessage 运行
     * 在 Netty 网络线程，用 {@link Minecraft#func_152344_a(Runnable)} 切主线程；本方法
     * 仅客户端加载，可安全引用客户端缓存类。
     */
    @Override
    public void handleSyncDeviceTerminalData(PacketSyncDeviceTerminalData msg) {
        final java.util.UUID terminalId = msg.getTerminalId();
        if (terminalId == null) {
            // 坏包退化的惰性消息：丢弃
            return;
        }
        final long version = msg.getVersion();
        final int pageIndex = msg.getPageIndex();
        final int pageTotal = msg.getPageTotal();
        final java.util.List<com.miaokatze.gtswn.network.PacketSyncDeviceTerminalData.Entry> page = new java.util.ArrayList<>(
            msg.getEntries());
        // 1.7.10 API：func_152344_a 等价于 1.8+ 的 addScheduledTask，调度到客户端主线程
        inReceivedWorld(
            world -> DeviceTerminalClientCache.receivePage(terminalId, version, pageIndex, pageTotal, page));
    }

    /**
     * 客户端处理节点显形同步包（disc 12）：切主线程后写
     * {@link WirelessNodeRevealRenderer} 显形缓存（空列表 = 清缓存语义）。
     * <p>
     * 线程安全与类加载安全模式同 {@link #handleSyncDeviceTerminalData}：onMessage 运行
     * 在 Netty 网络线程，用 {@link Minecraft#func_152344_a(Runnable)} 切主线程；
     * 维度在主线程取客户端当前世界（服务端围绕请求玩家当前位置查询，玩家必在同维），
     * 过期锚点由 {@code acceptReveal} 用客户端墙钟（收包时刻 + durationTicks×50ms）计算。
     */
    @Override
    public void handleSyncNodeReveal(PacketSyncNodeReveal msg) {
        final long serverTotalWorldTime = msg.getServerTotalWorldTime();
        final int durationTicks = msg.getDurationTicks();
        final java.util.List<PacketSyncNodeReveal.RevealedNode> nodes = new java.util.ArrayList<>(msg.getNodes());
        // 1.7.10 API：func_152344_a 等价于 1.8+ 的 addScheduledTask，调度到客户端主线程
        Minecraft.getMinecraft()
            .func_152344_a(() -> {
                final World world = Minecraft.getMinecraft().theWorld;
                if (world == null) {
                    return;
                }
                WirelessNodeRevealRenderer
                    .acceptReveal(world.provider.dimensionId, serverTotalWorldTime, durationTicks, nodes);
            });
    }

    @Override
    public void handleLinkNodeInstalled(com.miaokatze.gtswn.network.PacketLinkNodeInstalled msg) {
        Minecraft minecraft = Minecraft.getMinecraft();
        net.minecraft.world.World receivedWorld = minecraft.theWorld;
        minecraft.func_152344_a(() -> {
            if (receivedWorld != null && receivedWorld == minecraft.theWorld) {
                com.miaokatze.gtswn.client.LinkNodeVisualHandler.INSTANCE.acceptInstallation(msg);
            }
        });
    }

    /**
     * 客户端打开设备信息终端 GUI（阶段 E3：{@code ItemDeviceInfoTerminal.onItemRightClick}
     * 非 Shift 右击空气经 @SidedProxy 委托至此）。
     * <p>
     * 解析手持优先 → 主背包首台的设备信息终端（与服务端
     * {@code DeviceTerminalRequestQueue.findTerminalStack} 同序），<b>只读</b>其 DIT_UUID 与
     * UI 偏好（不生成 UUID——服务端 onItemRightClick 同拍生成并显式 S2FPacketSetSlot 同步；
     * 未同步到时 GUI 先显示「...」占位，逐 tick 只读重解析自动锚定）后本地 displayGuiScreen。
     * 未持有终端（防御）静默不打开。
     */
    @Override
    public void openDeviceInfoTerminalGui() {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer player = mc.thePlayer;
        if (player == null) {
            return;
        }
        ItemStack stack = player.getHeldItem();
        if (!(stack != null && stack.getItem() instanceof ItemDeviceInfoTerminal)) {
            stack = null;
            for (ItemStack candidate : player.inventory.mainInventory) {
                if (candidate != null && candidate.getItem() instanceof ItemDeviceInfoTerminal) {
                    stack = candidate;
                    break;
                }
            }
        }
        if (stack == null) {
            return;
        }
        ClientGUI.open(new GuiDeviceInfoTerminal(ItemDeviceInfoTerminal.readTerminalId(stack), stack));
    }

    @Override
    public void receiveTerminalBaubleState(int action, int selection, int heldSlot, ItemStack stack) {
        Minecraft minecraft = Minecraft.getMinecraft();
        World receivedWorld = minecraft.theWorld;
        EntityPlayer receivedPlayer = minecraft.thePlayer;
        ItemStack receivedStack = stack == null ? null : stack.copy();
        minecraft.func_152344_a(() -> {
            if (receivedWorld != null && receivedWorld == minecraft.theWorld && receivedPlayer == minecraft.thePlayer) {
                TerminalBaubleController.INSTANCE.receive(action, selection, heldSlot, receivedStack);
            }
        });
    }

    @Override
    public void openDeviceInfoTerminalSettingsGui() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.thePlayer != null) com.miaokatze.gtswn.common.gui.DeviceTerminalSettingsGuiFactory
            .requestOpen(minecraft.thePlayer, minecraft.thePlayer.getHeldItem());
    }

    @Override
    public void handleDeviceTeleportQuote(com.miaokatze.gtswn.network.PacketSyncDeviceTeleportQuote message) {
        Minecraft minecraft = Minecraft.getMinecraft();
        World receivedWorld = minecraft.theWorld;
        net.minecraft.entity.player.EntityPlayer receivedPlayer = minecraft.thePlayer;
        minecraft.func_152344_a(() -> {
            if (receivedWorld != null && receivedWorld == minecraft.theWorld && receivedPlayer == minecraft.thePlayer)
                com.miaokatze.gtswn.client.gui.GuiDeviceTeleportConfirmation.open(message);
        });
    }

    @Override
    public boolean isDeviceTerminalVisualizationActive() {
        return com.miaokatze.gtswn.client.DeviceTerminalVisualizationState.isActiveHeld();
    }

    @Override
    public boolean handleDeviceVisualizationRightClick() {
        return com.miaokatze.gtswn.client.DeviceTerminalVisualizationState.handleRightClick();
    }

    @Override
    public void handleSyncDeviceTerminalSettings(com.miaokatze.gtswn.network.PacketSyncDeviceTerminalSettings message) {
        Minecraft minecraft = Minecraft.getMinecraft();
        World receivedWorld = minecraft.theWorld;
        minecraft.func_152344_a(() -> {
            if (receivedWorld != null && receivedWorld == minecraft.theWorld) {
                DeviceTerminalClientCache.handleSettings(
                    message.teleportCost,
                    message.canEdit,
                    message.samplingSeconds,
                    message.teleportAnchors);
            }
        });
    }

    /**
     * HUD 模式切换意图的客户端落地（O2-B10：物品侧经 @SidedProxy 发意图，本方法转
     * {@link HudController#applyHudToggle}；同 tick 执行，与原静态 setter 直调语义一致）。
     */
    @Override
    public void toggleHudMode(int mode, String ownerUUID) {
        this.hudController.applyHudToggle(mode, ownerUUID);
    }

    @Override
    public void handleSyncDeviceTerminalVisualState(
        com.miaokatze.gtswn.network.PacketSyncDeviceTerminalVisualState message) {
        Minecraft minecraft = Minecraft.getMinecraft();
        World receivedWorld = minecraft.theWorld;
        minecraft.func_152344_a(() -> {
            if (receivedWorld != null && receivedWorld == minecraft.theWorld) {
                if (message.hasResult) {
                    com.miaokatze.gtswn.client.DeviceTerminalVisualizationState.handleResult(
                        message.terminalId,
                        message.result,
                        message.targetKey,
                        message.cooldownTicks,
                        message.x,
                        message.y,
                        message.z);
                } else {
                    com.miaokatze.gtswn.client.DeviceTerminalVisualizationState
                        .apply(message.terminalId, message.enabled);
                }
            }
        });
    }

    @Override
    public void openNetworkInfoPanelGui(TileEntityNetworkInfoPanel panel) {
        ClientGUI.open(new GuiNetworkInfoPanel(panel));
    }

    @Override
    public void openPortableMonitorGui(ItemStack stack) {
        ClientGUI.open(new com.miaokatze.gtswn.client.gui.GuiPortableMonitor(stack));
    }

    @Override
    public void handleSyncPortableMonitor(com.miaokatze.gtswn.network.PacketSyncPortableMonitor message) {
        Minecraft minecraft = Minecraft.getMinecraft();
        EntityPlayer receivedPlayer = minecraft.thePlayer;
        World receivedWorld = minecraft.theWorld;
        Object receivedConnection = minecraft.getNetHandler();
        minecraft.func_152344_a(() -> {
            if (receivedPlayer != null && receivedPlayer == minecraft.thePlayer
                && receivedWorld == minecraft.theWorld
                && receivedConnection == minecraft.getNetHandler()) {
                com.miaokatze.gtswn.client.PortableMonitorClientCache.receive(message);
            }
        });
    }

    @Override
    public void handleSyncDeviceTerminalDelta(com.miaokatze.gtswn.network.PacketSyncDeviceTerminalDelta message) {
        Minecraft minecraft = Minecraft.getMinecraft();
        World world = minecraft.theWorld;
        Object connection = minecraft.getNetHandler();
        EntityPlayer player = minecraft.thePlayer;
        minecraft.func_152344_a(() -> {
            if (world != null && world == minecraft.theWorld
                && connection == minecraft.getNetHandler()
                && player == minecraft.thePlayer)
                com.miaokatze.gtswn.client.DeviceTerminalClientCache.receiveDelta(message);
        });
    }

    @Override
    public void handleSyncPanelHistory(com.miaokatze.gtswn.network.PacketSyncPanelHistory message) {
        Minecraft minecraft = Minecraft.getMinecraft();
        World world = minecraft.theWorld;
        Object connection = minecraft.getNetHandler();
        minecraft.func_152344_a(() -> {
            if (world != null && world == minecraft.theWorld && connection == minecraft.getNetHandler())
                com.miaokatze.gtswn.client.PanelHistoryClientCache.receive(message);
        });
    }

    @Override
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        // TerminalGuiFactory creates both sides and the synchronized MUI2 container.
        return null;
    }
}
