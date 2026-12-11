// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.StatCollector;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ExplosionEvent;
import net.minecraftforge.event.world.WorldEvent;

import com.miaokatze.gtswn.common.block.BlockNetworkQuantumNode;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.performance.PerformanceAudit;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.network.WirelessEURequestQueue;

import appeng.api.implementations.items.INetworkToolItem;
import appeng.block.networking.BlockController;
import appeng.block.networking.BlockCreativeEnergyCell;
import appeng.block.networking.BlockEnergyAcceptor;
import appeng.block.networking.BlockEnergyCell;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.parts.networking.PartQuartzFiber;
import appeng.tile.misc.TileSecurity;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.tile.networking.TileCreativeEnergyCell;
import appeng.tile.networking.TileEnergyAcceptor;
import appeng.tile.networking.TileEnergyCell;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * 量子化控制器事件处理器（T2 核心，规划 §1 架构 / §2 D1-B / §8 T2）。
 * <p>
 * 职责总览：
 * <ul>
 * <li>{@link #onPlayerInteract}：全量拦截对已量子化控制器的右键交互（D2-A），
 * 手持量子终端时放行（手势由物品 onItemUseFirst 处理）</li>
 * <li>{@link #onBreakSpeed}：量子化控制器与量子节点挖掘减速至等效硬度 1000（黑曜石×20）</li>
 * <li>{@link #onBlockPlace}：方块放置时即时重算邻接已量子化控制器的连接过滤
 * （1.7.10 无 NeighborNotifyEvent，以 PlaceEvent 覆盖主路径）</li>
 * <li>真实控制器移除只更新该成员；其余控制器及设备绑定保留，默认点按组件惰性校准</li>
 * <li>{@link #onServerTick}：每秒（20t）巡检——连接过滤兜底重算、失效坐标出册、
 * D8 新贴上控制器自动合并量子化</li>
 * </ul>
 * <p>
 * 连接过滤原理（规划 §1 已核实）：连接形成的唯一逻辑闸门是
 * {@code AENetworkProxy.getConnectableSides()}（经 GridNode.updateState 压入 validDirections），
 * {@code setValidSides} 为 public API 且变更后 updateState 会销毁不再合法的既有连接。
 * 注册：CommonProxy.init() 中同时注册到 MinecraftForge.EVENT_BUS（前 4 个事件）
 * 与 FMLCommonHandler bus（tick 事件）。
 */
public class QuantumControllerEventHandler {

    /** 等效挖掘硬度目标值：黑曜石（50）× 20 = 1000 */
    private static final float QUANTUM_EFFECTIVE_HARDNESS = 1000.0F;

    /** 右键拦截聊天提示冷却（tick），防止按住右键/连点刷屏 */
    private static final long BLOCKED_MSG_COOLDOWN_TICKS = 40L;

    /**
     * 冷却表条目保留窗口（tick）：冷却 40t 的 10 倍 = 400t（20s）。
     * <p>
     * SWN-OPT-12：冷却表原本只 put 不 remove，每个右键过量子化控制器的玩家 UUID 常驻
     * HashMap 缓慢无上界增长；每秒巡检顺带清理超窗条目（移除仅使下次提示重新计数，无功能影响）。
     */
    private static final long BLOCKED_MSG_RETAIN_TICKS = BLOCKED_MSG_COOLDOWN_TICKS * 10L;

    /** tick 巡检间隔（tick）：20t = 1 秒 */
    private static final long SWEEP_INTERVAL_TICKS = 20L;

    /** D8 合并事件聊天提示半径（格，平方距离比较） */
    private static final double MERGE_NOTIFY_RADIUS_SQ = 48.0D * 48.0D;

    /** 右键拦截提示冷却表：玩家 UUID → 上次提示的世界 tick */
    private final Map<UUID, Long> lastBlockedMsgTick = new HashMap<>();

    /** Only allocated while a controller placement awaits Forge's final cancellation decision. */
    private ArrayList<PendingPlacement> pendingPlacements;

    /** 上次巡检的世界 tick（-1 = 未巡检过） */
    private long lastSweepTick = -1L;

    /** 上一次处理的服务器实例，用于切换存档时清理运行期缓存。 */
    private MinecraftServer lastCacheServer;

    /** 本类异常日志的冷却窗口（JVM 单调纳秒，30 秒）：抑制刷屏同时保留「仍在复发」信号。 */
    private static final long LOG_COOLDOWN_NANOS = 30_000_000_000L;

    /**
     * 上次输出时刻（{@link System#nanoTime} 原点，0 表示尚未输出过 ⇒ 首次必然输出）。
     * 刻意不用 per-world 的 getTotalWorldTime：跨维度时间轴错位会让冷却判定整条失效。
     * static 系有意取舍：多世界共用一条冷却窗口，某世界持续报错时其余世界的新异常在窗口内被静默。
     */
    private static long lastLoggedNanos = 0L;

    // ==================== 1. 右键交互全量拦截（D2-A） ====================

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onNodeWrenchInteract(PlayerInteractEvent event) {
        // A native AE host selects its hit part itself. Only an unconverted legacy block needs this handler.
        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.world.getBlock(event.x, event.y, event.z);
        if (block instanceof BlockNetworkQuantumNode) ((BlockNetworkQuantumNode) block).handleWrenchInteract(event);
    }

    /**
     * 拦截对已量子化 ME 控制器的右键交互。
     * <p>
     * 仅服务端执行：取消事件阻止方块激活（服务端权威），聊天提示带 2s 冷却防刷屏。
     * 手持量子终端时不拦截——量子化/绑定/取消手势由 {@link ItemNetworkQuantumTerminal#onItemUseFirst} 处理。
     */
    @SubscribeEvent
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        // 仅服务端取消与提示；客户端镜像事件直接忽略，避免提示双发
        if (event.world.isRemote) {
            return;
        }
        TileEntity te = event.world.getTileEntity(event.x, event.y, event.z);
        if (!(te instanceof TileController)) {
            return;
        }
        if (!QuantumControllerRegistry.get(event.world)
            .isQuantized(event.x, event.y, event.z)) {
            return;
        }
        // AE2 网络工具普通右击 → 放行原生网络状态 GUI；Shift+右击仍落入下方拦截，防止拆卸
        ItemStack held = event.entityPlayer.getHeldItem();
        if (held != null && held.getItem() instanceof INetworkToolItem && !event.entityPlayer.isSneaking()) {
            return;
        }
        // 手持量子终端 → 放行（不取消事件，物品 onItemUseFirst 才能收到交互）
        if (held != null && held.getItem() instanceof ItemNetworkQuantumTerminal) {
            return;
        }
        // v1.6.12：手持能源相关方块（能源接收器/能源元件/创造能源元件/致密能源元件）→ 放行放置
        // 与 applyConnectionFilter 连接白名单语义对齐：能放行放置的方块即是放置后控制器会接受连接的方块
        if (isEnergyRelatedItem(held)) {
            return;
        }
        if (held != null && Block.getBlockFromItem(held.getItem()) instanceof appeng.block.misc.BlockSecurity) return;
        if (held != null && Block.getBlockFromItem(held.getItem()) instanceof BlockController) return;
        // 非能源相关物品/空手 → 全量拦截
        event.setCanceled(true);
        // 冷却防刷屏：同一玩家 2 秒内仅提示一次
        // B2-05：写入与清理（onServerTick→pruneBlockedMsgCooldowns，overworld tick 基准）统一时钟域——
        // 用玩家所在世界的 getTotalWorldTime 会在跨维度时与清理基准错位（下界时钟快 1 倍导致冷却缩水到 ~1s），
        // 统一取主世界（dim 0）时钟；主世界玩家语义不变
        long now = MinecraftServer.getServer()
            .worldServerForDimension(0)
            .getTotalWorldTime();
        UUID playerId = event.entityPlayer.getUniqueID();
        Long last = this.lastBlockedMsgTick.get(playerId);
        if (last == null || now - last >= BLOCKED_MSG_COOLDOWN_TICKS) {
            this.lastBlockedMsgTick.put(playerId, now);
            event.entityPlayer
                .addChatMessage(new ChatComponentText(StatCollector.translateToLocal("gtswn.chat.quantum.blocked")));
        }
    }

    /**
     * 判定手持物品是否为「能源相关方块」（v1.6.12 放行放置）。
     * <p>
     * 用于 {@link #onPlayerInteract} 放行玩家贴已量子化控制器表面放置能源相关方块的场景。
     * 与 {@link #applyConnectionFilter} 的连接白名单语义对齐——能放行的方块即是放置后
     * 控制器会接受连接的方块（能源接收器 / 能源元件 / 创造能源元件），避免玩家贴控制器
     * 放置非能源方块造成「放得下却连不上」的视觉不一致。
     * <p>
     * 覆盖：
     * <ul>
     * <li>{@link BlockEnergyAcceptor}（能源接收器）</li>
     * <li>{@link BlockEnergyCell}（能源元件，含致密 BlockDenseEnergyCell——因其继承 BlockEnergyCell，
     * instanceof 一并覆盖）</li>
     * <li>{@link BlockCreativeEnergyCell}（创造能源元件）</li>
     * </ul>
     * 不放行 cable bus（ItemMultiPart）——玩家需在控制器旁的非控制器面先放 cable bus，
     * 再插入石英纤维朝向控制器（此路径不触发 onPlayerInteract，已正常工作）。
     *
     * @param stack 玩家手持物品栈（可能为 null）
     * @return true 表示该物品是能源相关方块，应放行右键放置
     */
    private static boolean isEnergyRelatedItem(ItemStack stack) {
        if (stack == null || stack.getItem() == null) {
            return false;
        }
        Block block = Block.getBlockFromItem(stack.getItem());
        if (block == null) {
            return false;
        }
        // 致密 BlockDenseEnergyCell 继承 BlockEnergyCell，instanceof BlockEnergyCell 一并覆盖
        return block instanceof BlockEnergyAcceptor || block instanceof BlockEnergyCell
            || block instanceof BlockCreativeEnergyCell;
    }

    // ==================== 2. 挖掘减速（等效硬度 1000） ====================

    /**
     * 把已量子化控制器的挖掘速度按「实际硬度 / 1000」缩放，
     * 使挖掘耗时等效于硬度 1000（黑曜石 50 的 20 倍）。
     * <p>
     * 机制：挖掘耗时 ∝ blockHardness / newSpeed，故 newSpeed ×= (hardness/1000) 后等效硬度即 1000。
     * 量子节点保留普通机器硬度，不由本事件修正。本事件双侧触发，此处只读查询无副作用，
     * 客户端查不到量子化状态（WorldSavedData 不同步）时不减速——由服务端权威纠正（挖掘回弹），可接受。
     */
    @SubscribeEvent
    public void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        // 1.7.10 中对空气/无效目标触发时 y = -1，直接跳过
        if (event.y < 0) {
            return;
        }
        World world = event.entityPlayer.worldObj;
        if (world.isRemote) {
            return;
        }
        // 量子节点方块：硬度/抗性已在方块属性中直接表达，不依赖事件修正
        if (event.block instanceof BlockNetworkQuantumNode) {
            return;
        }
        // 非量子节点方块：仅当目标 TE 是「已量子化」的控制器时才减速
        TileEntity te = world.getTileEntity(event.x, event.y, event.z);
        if (!(te instanceof TileController)) {
            return;
        }
        if (!QuantumControllerRegistry.get(world)
            .isQuantized(event.x, event.y, event.z)) {
            return;
        }
        float hardness = event.block.getBlockHardness(world, event.x, event.y, event.z);
        if (hardness <= 0.0F) {
            return;
        }
        event.newSpeed = event.originalSpeed * (hardness / QUANTUM_EFFECTIVE_HARDNESS);
    }

    /**
     * 爆炸免疫：从受影响方块列表中移除已量子化 ME 控制器，使其等效防爆 400000。
     * <p>
     * 仅服务端处理：爆炸事件服务端权威，客户端直接忽略。
     */
    @SubscribeEvent
    public void onExplodeDetonate(ExplosionEvent.Detonate event) {
        if (event.world.isRemote) {
            return;
        }
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(event.world);
        Iterator<ChunkPosition> it = event.getAffectedBlocks()
            .iterator();
        while (it.hasNext()) {
            ChunkPosition pos = it.next();
            if (event.world.getTileEntity(pos.chunkPosX, pos.chunkPosY, pos.chunkPosZ) instanceof TileController
                && registry.isQuantized(pos.chunkPosX, pos.chunkPosY, pos.chunkPosZ)) {
                it.remove();
            }
        }
    }

    // ==================== 3. 邻接变化即时重算连接过滤（D1-B 主路径） ====================

    /**
     * 方块放置事件：放置位置自身或其 6 邻接存在已量子化控制器时，对其重算连接过滤。
     * <p>
     * 1.7.10 无 1.9+ 的 NeighborNotifyEvent，此处以 PlaceEvent 覆盖「贴控制器放线缆/机器」
     * 这一主路径（事件在 setBlock 之后触发，TE 已就绪）；破坏侧由 AE2 节点移除自然断连，
     * 部件级变化（cable bus 内插拔石英纤维等）由每秒巡检兜底重算。
     */
    @SubscribeEvent
    public void onBlockPlace(BlockEvent.PlaceEvent event) {
        if (event.world.isRemote) {
            return;
        }
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(event.world);
        TileEntity placed = event.world.getTileEntity(event.x, event.y, event.z);
        if (placed instanceof TileController && !registry.isQuantized(event.x, event.y, event.z)) {
            Set<Long> candidates = QuantumControllerRegistry.floodControllers(event.world, event.x, event.y, event.z);
            boolean touchesRegistered = false;
            for (long member : candidates) if (registry.isQuantized(member)) touchesRegistered = true;
            if (touchesRegistered) {
                // A paused neighbor suppresses automatic enrollment, never ordinary physical placement.
                if (registry.canExtendStructure(candidates)) {
                    PendingPlacement pending = new PendingPlacement(event, placed);
                    for (long member : candidates) {
                        if (registry.isQuantized(member)) continue;
                        TileEntity candidate = event.world.getTileEntity(
                            QuantumControllerRegistry.unpackX(member),
                            QuantumControllerRegistry.unpackY(member),
                            QuantumControllerRegistry.unpackZ(member));
                        pending.isolated.put(member, candidate);
                        setValidSidesIfChanged(candidate, EnumSet.noneOf(ForgeDirection.class));
                    }
                    if (pendingPlacements == null) pendingPlacements = new ArrayList<>();
                    pendingPlacements.add(pending);
                }
            }
        }
        applyFilterIfQuantized(registry, event.world, event.x, event.y, event.z);
        for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) {
            applyFilterIfQuantized(
                registry,
                event.world,
                event.x + d.offsetX,
                event.y + d.offsetY,
                event.z + d.offsetZ);
        }
    }

    /** Commit after every PlaceEvent listener and vanilla rollback have completed, within this natural tick. */
    void commitPendingPlacements() {
        if (pendingPlacements == null) return;
        ArrayList<PendingPlacement> pending = pendingPlacements;
        pendingPlacements = null;
        for (PendingPlacement placement : pending) {
            BlockEvent.PlaceEvent event = placement.event;
            TileEntity current = event.world.getTileEntity(event.x, event.y, event.z);
            boolean committed = !event.isCanceled() && current == placement.placed
                && !current.isInvalid()
                && mergeNewStructure(
                    QuantumControllerRegistry.get(event.world),
                    event.world,
                    event.x,
                    event.y,
                    event.z);
            if (!committed) {
                QuantumControllerRegistry registry = QuantumControllerRegistry.get(event.world);
                for (Map.Entry<Long, TileEntity> isolated : placement.isolated.entrySet()) {
                    long position = isolated.getKey();
                    int x = QuantumControllerRegistry.unpackX(position),
                        y = QuantumControllerRegistry.unpackY(position),
                        z = QuantumControllerRegistry.unpackZ(position);
                    if (!registry.isQuantized(position) && event.world.blockExists(x, y, z)
                        && event.world.getTileEntity(x, y, z) == isolated.getValue())
                        restoreAllSides(event.world, x, y, z);
                }
            }
        }
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (pendingPlacements == null) return;
        pendingPlacements.removeIf(pending -> pending.event.world == event.world);
        if (pendingPlacements.isEmpty()) pendingPlacements = null;
    }

    private static final class PendingPlacement {

        final BlockEvent.PlaceEvent event;
        final TileEntity placed;
        final Map<Long, TileEntity> isolated = new HashMap<>();

        PendingPlacement(BlockEvent.PlaceEvent event, TileEntity placed) {
            this.event = event;
            this.placed = placed;
        }
    }

    /** 若指定位置是已量子化控制器则重算其连接过滤 */
    private static void applyFilterIfQuantized(QuantumControllerRegistry registry, World world, int x, int y, int z) {
        if (!registry.isQuantized(x, y, z)) {
            return;
        }
        if (world.getTileEntity(x, y, z) instanceof TileController) {
            applyConnectionFilter(world, x, y, z);
        }
    }

    // ==================== 4. 破坏出册清理 ====================

    /** Only an explicit terminal gesture pauses the structure; ordinary edits never perform this operation. */
    public static boolean suspendStructure(World world, long position) {
        if (world == null || world.isRemote) return false;
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
        Set<Long> members = registry.registeredStructure(position);
        if (!registry.suspendStructure(position)) return false;
        for (WorldServer loaded : DimensionManager.getWorlds()) QuantumIncorporationRegistry.get(loaded)
            .controllerSuspended(world.provider.dimensionId, members);
        TileEntityNetworkQuantumNode.disconnectAnchoredNodes(world.provider.dimensionId, members);
        for (long member : members) {
            int x = QuantumControllerRegistry.unpackX(member), y = QuantumControllerRegistry.unpackY(member),
                z = QuantumControllerRegistry.unpackZ(member);
            QuantumOverloadCountdown.check(new AnchorKey(world.provider.dimensionId, x, y, z), 0L, false);
            if (world.blockExists(x, y, z)) restoreAllSides(world, x, y, z);
        }
        QuantumNetworkStatsCache.clear();
        QuantumNetworkData.clearCache();
        return true;
    }

    /** Actual removal edits one coordinate. Surviving controllers and every device binding remain registered. */
    public static void cancelStructure(World world, long brokenPosition) {
        if (world == null || world.isRemote) return;
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
        registry.dequantize(brokenPosition);
        QuantumOverloadCountdown.check(
            new AnchorKey(
                world.provider.dimensionId,
                QuantumControllerRegistry.unpackX(brokenPosition),
                QuantumControllerRegistry.unpackY(brokenPosition),
                QuantumControllerRegistry.unpackZ(brokenPosition)),
            0L,
            false);
        // Native invalidation already destroys edges to the removed tile. Other bridges stay live;
        // devices lazily recalibrate only when their ordinary maintenance observes the new revision.
        QuantumNetworkStatsCache.clear();
        QuantumNetworkData.clearCache();
    }

    // ==================== 5. 每秒巡检（兜底 + D8 自动合并） ====================

    /**
     * ServerTickEvent（END 相）：
     * <ol>
     * <li>每 tick：排空量子终端数据请求队列（v1.6.1 问题 4b，Netty 线程入队 → 主线程装配回包）</li>
     * <li>每 20t：遍历每个已加载世界的注册表，TE 已不是控制器 → 出册（防 NBT 重载/旁路残留）</li>
     * <li>每 20t：仍在册的控制器 → 重算连接过滤（兜底，覆盖邻接通知未触达的路径）</li>
     * <li>每 20t：D8——已量子化控制器 6 邻接出现未入册控制器 → 洪泛其整结构自动入册
     * （防止借新结构开线缆后门），逐块应用过滤并向附近玩家提示合并事件</li>
     * </ol>
     */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            return;
        }
        QuantumSharedBridgeHub.recheckColdSecurity();
        QuantumConnectionSecurity.restoreNativeChecks();
        TileEntityNetworkQuantumNode.retryDeferredBridges();
        if (this.lastCacheServer != server) {
            if (this.lastCacheServer != null) this.pendingPlacements = null;
            this.lastCacheServer = server;
            this.lastSweepTick = -1L;
            QuantumNetworkStatsCache.clear();
            QuantumNetworkData.clearCache();
            QuantumOverloadCountdown.clear();
        }
        commitPendingPlacements();
        // v1.6.1 问题 4b：每 tick 在主线程排空量子终端数据请求队列（独立于下方每秒巡检节奏）
        QuantumTerminalRequestQueue.drain();
        // v1.6.19：每 tick 在主线程排空无线 EU 查询请求队列（WirelessNetworkManager 主线程安全）
        WirelessEURequestQueue.drain();
        // 以 overworld 总 tick 做间隔基准（与 NetworkInfoMonitorScheduler 一致）
        World overworld = server.worldServerForDimension(0);
        if (overworld == null) {
            return;
        }
        long tick = overworld.getTotalWorldTime();
        if (this.lastSweepTick >= 0L && tick - this.lastSweepTick < SWEEP_INTERVAL_TICKS) {
            return;
        }
        this.lastSweepTick = tick;
        // SWN-OPT-12：每秒巡检顺带清理右键拦截提示冷却表的过期条目（防无上界增长）
        pruneBlockedMsgCooldowns(tick);
        // WorldSavedData 是 perWorldStorage 每世界一份，逐世界各自巡检
        for (WorldServer world : server.worldServers) {
            try {
                sweepWorld(world);
            } catch (Throwable t) {
                // 单世界巡检异常不影响其他世界与主循环
                long now = System.nanoTime();
                if (lastLoggedNanos == 0L || now - lastLoggedNanos >= LOG_COOLDOWN_NANOS) {
                    lastLoggedNanos = now;
                    com.miaokatze.gtswn.main.GTSimpleWirelessNetwork.LOG
                        .error("[量子化] 世界 " + world.provider.dimensionId + " 巡检异常", t);
                }
            }
        }
    }

    /** 清理右键拦截提示冷却表中超过保留窗口未再触发的条目（SWN-OPT-12） */
    private void pruneBlockedMsgCooldowns(long now) {
        Iterator<Long> it = this.lastBlockedMsgTick.values()
            .iterator();
        while (it.hasNext()) {
            if (now - it.next()
                .longValue() > BLOCKED_MSG_RETAIN_TICKS) {
                it.remove();
            }
        }
    }

    /** 巡检单个世界：出册失效坐标、重算过滤、D8 合并 */
    private static void sweepWorld(WorldServer world) {
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
        Set<Long> all = registry.getAll();
        if (all.isEmpty()) {
            return;
        }
        // v1.6.19：性能审计——巡检计数
        PerformanceAudit.recordControllerSweep();
        // v1.6.20：允许面集合在循环外建一次复用，避免每控制器每次调用新建 EnumSet
        EnumSet<ForgeDirection> allowed = EnumSet.noneOf(ForgeDirection.class);
        // Reconcile only changed physical members, retaining every surviving quantum controller.
        for (long packed : all) {
            if (registry.isQuantized(packed) && !registry.isCurrentController(world, packed)) {
                if (!registry.refreshController(world, packed)) cancelStructure(world, packed);
            }
        }
        for (long packed : all) {
            int x = QuantumControllerRegistry.unpackX(packed);
            int y = QuantumControllerRegistry.unpackY(packed);
            int z = QuantumControllerRegistry.unpackZ(packed);
            if (!registry.isQuantized(packed) || !world.blockExists(x, y, z)) continue;
            TileEntity te = world.getTileEntity(x, y, z);
            if (!(te instanceof TileController)) continue;
            // 单次 6 向邻接扫描同时完成连接过滤白名单重算与 D8 未入册邻接控制器探测
            allowed.clear();
            boolean hasMerge = false;
            int mergeX = 0, mergeY = 0, mergeZ = 0;
            for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) {
                int nx = x + d.offsetX;
                int ny = y + d.offsetY;
                int nz = z + d.offsetZ;
                if (!world.blockExists(nx, ny, nz)) continue;
                TileEntity neighbor = world.getTileEntity(nx, ny, nz);
                if (neighbor instanceof TileController) {
                    long neighborPacked = QuantumControllerRegistry.pack(nx, ny, nz);
                    if (registry.sameGeneration(packed, neighborPacked)) {
                        allowed.add(d);
                    }
                    if (!hasMerge && !registry.isQuantized(neighborPacked)) {
                        hasMerge = true;
                        mergeX = nx;
                        mergeY = ny;
                        mergeZ = nz;
                    }
                } else if (neighbor instanceof TileEnergyAcceptor
                    || neighbor instanceof TileEnergyCell
                    || neighbor instanceof TileCreativeEnergyCell
                    || neighbor instanceof TileSecurity) {
                        allowed.add(d);
                    } else if (neighbor instanceof TileCableBus
                        && ((TileCableBus) neighbor).getPart(d.getOpposite()) instanceof PartQuartzFiber) {
                            allowed.add(d);
                        }
            }
            setValidSidesIfChanged(te, allowed);
            if (hasMerge) {
                mergeNewStructure(registry, world, mergeX, mergeY, mergeZ);
            }
        }
    }

    /** D8 合并：洪泛新结构入册 + 逐块应用过滤 + 向附近玩家提示 */
    private static boolean mergeNewStructure(QuantumControllerRegistry registry, World world, int x, int y, int z) {
        // v1.6.19：性能审计——D8 合并计数
        PerformanceAudit.recordControllerMerge();
        Set<Long> structure = QuantumControllerRegistry.floodControllers(world, x, y, z);
        // 统计真正新增的块数（洪泛可能覆盖已入册的旧结构块）
        int added = 0;
        boolean touchesRegistered = false;
        for (long packed : structure) {
            if (!registry.isQuantized(packed)) {
                added++;
            } else touchesRegistered = true;
        }
        if (!touchesRegistered) return false;
        if (!registry.quantizeAutomatically(structure, QuantumControllerRegistry.pack(x, y, z))) return false;
        for (long packed : structure) {
            applyConnectionFilter(
                world,
                QuantumControllerRegistry.unpackX(packed),
                QuantumControllerRegistry.unpackY(packed),
                QuantumControllerRegistry.unpackZ(packed));
        }
        if (added > 0) notifyMerged(world, x, y, z, added);
        return true;
    }

    /** 向合并点附近 48 格内的玩家发送合并提示 */
    private static void notifyMerged(World world, int x, int y, int z, int added) {
        String msg = StatCollector.translateToLocalFormatted("gtswn.chat.quantum.merged", added);
        for (Object obj : world.playerEntities) {
            EntityPlayer player = (EntityPlayer) obj;
            if (player.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) <= MERGE_NOTIFY_RADIUS_SQ) {
                player.addChatMessage(new ChatComponentText(msg));
            }
        }
    }

    // ==================== 连接过滤核心（静态工具，供物品/事件共用） ====================

    /**
     * 对已量子化控制器逐面判定并应用连接白名单（自建允许面集合）。
     * 委托给复用集合的重载，语义一致。
     */
    public static void applyConnectionFilter(World world, int x, int y, int z) {
        applyConnectionFilter(world, x, y, z, EnumSet.noneOf(ForgeDirection.class));
    }

    /**
     * 对已量子化控制器逐面判定并应用连接白名单（复用调用方提供的允许面集合）。
     * <p>
     * 放行面 = 相邻为以下之一：
     * <ul>
     * <li>{@link TileController}：同伴控制器（D10 整结构互联）</li>
     * <li>{@link TileEnergyAcceptor}：能量接收器（纯能量交互设备）</li>
     * <li>{@link TileEnergyCell} / {@link TileCreativeEnergyCell}：能源元件（v1.6.1 问题 4a，
     * 量子化控制器需保持与能源元件连接，否则网络断电停机；致密能源元件
     * TileDenseEnergyCell 继承 TileEnergyCell，一并覆盖）</li>
     * <li>{@link TileSecurity}：原生安全终端必须保留同网与频道，否则配对后的安全 latch
     * 会在量子化或重载过滤时将整个网络锁死</li>
     * <li>{@link TileCableBus} 且其<b>朝向本控制器那一面</b>的 Part 是 {@link PartQuartzFiber}
     * （石英纤维通过 outerProxy 按面暴露纯能量节点）</li>
     * </ul>
     * 其余面（线缆/机器/存储等）全部拒绝。setValidSides 变更后 GridNode.updateState
     * 会销毁不再合法的既有连接，且该集合是连接形成的唯一逻辑闸门。
     * <p>
     * 注意：控制器 proxy 未 ready 时调用同样安全——AENetworkProxy.getNode() 创建节点后
     * updateState 会读取最新 validSides。
     * <p>
     * v1.6.20：allowed 由调用方（每秒巡检循环外）持有复用，方法开头 clear() 后填充，
     * 避免每控制器每次调用新建 EnumSet；语义与自建版本逐点等价。
     */
    public static void applyConnectionFilter(World world, int x, int y, int z, EnumSet<ForgeDirection> allowed) {
        if (!world.blockExists(x, y, z)) return;
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof TileController)) {
            return;
        }
        collectConnectionSides(world, x, y, z, null, allowed);
        setValidSidesIfChanged(te, allowed);
    }

    /** The same physical whitelist, evaluated before a prospective controller registration changes any native edge. */
    public static EnumSet<ForgeDirection> connectionSidesAfterQuantization(World world, int x, int y, int z,
        Set<Long> futureMembers) {
        EnumSet<ForgeDirection> allowed = EnumSet.noneOf(ForgeDirection.class);
        collectConnectionSides(world, x, y, z, futureMembers, allowed);
        return allowed;
    }

    private static void collectConnectionSides(World world, int x, int y, int z, Set<Long> futureMembers,
        EnumSet<ForgeDirection> allowed) {
        allowed.clear();
        QuantumControllerRegistry registry = null;
        for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) {
            if (!world.blockExists(x + d.offsetX, y + d.offsetY, z + d.offsetZ)) continue;
            TileEntity neighbor = world.getTileEntity(x + d.offsetX, y + d.offsetY, z + d.offsetZ);
            if (neighbor instanceof TileController) {
                if (futureMembers != null) {
                    if (futureMembers.contains(QuantumControllerRegistry.pack(x, y, z)) && futureMembers
                        .contains(QuantumControllerRegistry.pack(x + d.offsetX, y + d.offsetY, z + d.offsetZ)))
                        allowed.add(d);
                } else {
                    if (registry == null) registry = QuantumControllerRegistry.get(world);
                    if (registry.sameGeneration(
                        QuantumControllerRegistry.pack(x, y, z),
                        QuantumControllerRegistry.pack(x + d.offsetX, y + d.offsetY, z + d.offsetZ))) allowed.add(d);
                }
            } else if (neighbor instanceof TileEnergyAcceptor) {
                allowed.add(d);
            } else if (neighbor instanceof TileEnergyCell || neighbor instanceof TileCreativeEnergyCell) {
                // v1.6.1 问题 4a：量子化控制器需保持与能源元件连接，否则网络断电停机
                // （TileDenseEnergyCell 致密能源元件继承 TileEnergyCell，此处一并放行）
                allowed.add(d);
            } else if (neighbor instanceof TileSecurity) {
                // Keep the native authorization provider connected across quantization and reload.
                // Ordinary machines and cable buses still follow the existing isolation rules below.
                allowed.add(d);
            } else if (neighbor instanceof TileCableBus) {
                // 石英纤维判定：站在控制器视角邻居在方向 d，从 cable bus 视角控制器在 d 的反方向，
                // 附着在该反方向面上的 Part 即朝向本控制器的部件
                if (((TileCableBus) neighbor).getPart(d.getOpposite()) instanceof PartQuartzFiber) {
                    allowed.add(d);
                }
            }
        }
    }

    /**
     * 恢复控制器全方向可连接（取消量子化时逐块调用）。
     * 若结构本身不合法，TileController.onNeighborChange 后续会自行修正 validSides，无需额外处理。
     */
    public static void restoreAllSides(World world, int x, int y, int z) {
        if (!world.blockExists(x, y, z)) return;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileController) {
            setValidSidesIfChanged(te, EnumSet.allOf(ForgeDirection.class));
        }
    }

    /** 只有 AE2 当前有效面集合发生变化时才触发 GridNode.updateState。 */
    private static void setValidSidesIfChanged(TileEntity te, EnumSet<ForgeDirection> desired) {
        AENetworkProxy proxy = ((IGridProxyable) te).getProxy();
        EnumSet<ForgeDirection> current = proxy.getConnectableSides();
        if (current != null && current.equals(desired)) {
            return;
        }
        EnumSet<ForgeDirection> copy = EnumSet.noneOf(ForgeDirection.class);
        copy.addAll(desired);
        proxy.setValidSides(copy);
        // v1.6.19：性能审计——连接过滤实际更新计数
        PerformanceAudit.recordControllerFilterUpdate();
    }
}
