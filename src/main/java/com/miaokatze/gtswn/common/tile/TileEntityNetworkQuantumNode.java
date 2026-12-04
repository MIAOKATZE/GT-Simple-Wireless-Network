// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.tile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.StatCollector;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics;
import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics.Type;
import com.miaokatze.gtswn.common.performance.PerformanceAudit;
import com.miaokatze.gtswn.common.quantum.AnchorKey;
import com.miaokatze.gtswn.common.quantum.AnchorReachability;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionMembership;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionSecurity;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumLegacyNodeMigration;
import com.miaokatze.gtswn.common.quantum.QuantumMigrationJournal;
import com.miaokatze.gtswn.common.quantum.QuantumNetworkColor;
import com.miaokatze.gtswn.common.quantum.QuantumNetworkColorSync;
import com.miaokatze.gtswn.common.quantum.QuantumNetworkStatsCache;
import com.miaokatze.gtswn.common.quantum.QuantumNodeBridgeRelay;
import com.miaokatze.gtswn.common.quantum.QuantumNodeCablePart;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.quantum.QuantumNodePartMigration;
import com.miaokatze.gtswn.common.quantum.QuantumNodePartRules;
import com.miaokatze.gtswn.common.quantum.QuantumNodeTypes;
import com.miaokatze.gtswn.common.quantum.QuantumOverloadCountdown;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityFailure;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;
import com.miaokatze.gtswn.common.quantum.QuantumSharedColdAdmission;
import com.miaokatze.gtswn.common.quantum.QuantumSharedConflict;
import com.miaokatze.gtswn.common.quantum.QuantumTileLifecycle;
import com.miaokatze.gtswn.common.util.DebugTestGate;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.gtswn.mixins.ae2.GridPivotAccessor;
import com.miaokatze.gtswn.register.BlockRegistrar;

import appeng.api.AEApi;
import appeng.api.config.PowerMultiplier;
import appeng.api.exceptions.ExistingConnectionException;
import appeng.api.exceptions.FailedConnection;
import appeng.api.exceptions.SecurityConnectionException;
import appeng.api.implementations.parts.IPartCable;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.events.MENetworkBootingStatusChange;
import appeng.api.networking.events.MENetworkCellArrayUpdate;
import appeng.api.networking.events.MENetworkChannelsChanged;
import appeng.api.networking.events.MENetworkControllerChange;
import appeng.api.networking.events.MENetworkCraftingCpuChange;
import appeng.api.networking.events.MENetworkEventSubscribe;
import appeng.api.networking.events.MENetworkPostCacheConstruction;
import appeng.api.networking.events.MENetworkPowerIdleChange;
import appeng.api.networking.events.MENetworkPowerStatusChange;
import appeng.api.networking.events.MENetworkPowerStorage;
import appeng.api.networking.events.MENetworkSecurityChange;
import appeng.api.networking.events.MENetworkStorageEvent;
import appeng.api.parts.IFacadeContainer;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.parts.LayerFlags;
import appeng.api.parts.SelectedPart;
import appeng.api.util.AECableType;
import appeng.api.util.AEColor;
import appeng.api.util.DimensionalCoord;
import appeng.core.worlddata.WorldData;
import appeng.hooks.TickHandler;
import appeng.me.GridAccessException;
import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.parts.CableBusContainer;
import appeng.parts.networking.PartQuartzFiber;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.util.Platform;
import ic2.api.tile.IWrenchable;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

/**
 * ME 网络量子节点 TileEntity（T4：AE 网络桥接核心，规划 plan_20260722152445.md §3/§5.2/§9）。
 * <p>
 * 本质是一条「无频道上限的 ME 线缆」：持有 {@link AENetworkProxy}（DENSE_CAPACITY = 32 频道容量，
 * AE2 单连接上限，即规划定的最高形态），通过 {@code AEApi.createGridConnection} 向锚点控制器的
 * GridNode 建立一条无方向的桥接连接（已核实：GridConnection 构造不校验方向位/邻接，仅查自重、
 * 安全、重复——见 appeng/core/Api.java:109 与 appeng/me/GridConnection.java:204-246），把相邻设备
 * 以普通 AE 邻接连接（每连接 ≤32 频道）接入锚点所属 ME 网络。
 * <p>
 * 生命周期严格仿本项目 {@link TileEntityNetworkInfoPanel}：proxy 懒加载构造、
 * validate/invalidate/onChunkUnload/updateEntity 接入 proxy 生命周期、NBT 键名 "proxy" 一致。
 * 桥接连接为运行时字段不持久化，每 20 tick 执行一次连接维护，并通过确定性相位错开
 * 区块重载后的首轮重连；失败时指数退避且受单 tick 全局预算限制，消除批量重连风暴。
 * 连接存活则跳过，否则按自然加载状态和 D7（锚点破坏离线）规则尝试重建；
 * 本节点不主动申请 ForgeChunkManager Ticket，节点与锚点持续工作依赖服务器或其他模组提供的区块加载；
 * invalidate/onChunkUnload 先显式 destroy 桥接连接再走 proxy 生命周期，防止网格残留幽灵节点。
 * <p>
 * v1.8.5：原生接收 AE2 部件——TE 组合模式实现 {@link IPartHost}，持有
 * {@link CableBusContainer}（仿 TileCableBus）。量子节点自身占据中心线缆位，支持普通线缆
 * 的侧部件；中心虚拟部件复用宿主 proxy，容器与六面真实部件保持原生生命周期。
 */
public class TileEntityNetworkQuantumNode extends TileEntity implements IGridProxyable, IPartHost, IWrenchable {

    static {
        // O2-B08：向 quantum 侧注册节点类——grid.getMachines 需具体 Class（无法纯接口化），
        // 注册表回调替代 quantum→tile 直接类引用；本类经 BlockRegistrar.registerTileEntity
        // （preInit）加载，早于任何网格枚举
        QuantumNodeTypes.register(QuantumNodePart.class);
    }

    // ==================== NBT 键名 ====================

    /** NBT 键名：锚点控制器维度 */
    private static final String NBT_ANCHOR_DIM = "anchorDim";

    /** NBT 键名：锚点控制器坐标 */
    private static final String NBT_ANCHOR_X = "anchorX";
    private static final String NBT_ANCHOR_Y = "anchorY";
    private static final String NBT_ANCHOR_Z = "anchorZ";

    /** 连接维护间隔（tick）：20t = 1 秒，与量子化事件处理器巡检同节奏 */
    private static final long MAINTENANCE_INTERVAL_TICKS = 20L;

    /** 失败重连退避上限（tick）：10 秒 */
    private static final int MAX_RECONNECT_BACKOFF_TICKS = 200;

    /** 单 tick 全局建连预算，避免区块批量重载时触发 AE2 重路由风暴 */
    private static final int MAX_CONNECTS_PER_TICK = 2;
    private static int connectsThisTick = 0;
    private static int coldMemberProofsThisTick;
    private static long connectBudgetTick = Long.MIN_VALUE;
    /** Only native centers waiting for an available connection slot. Accessed on the server thread. */
    private static final Set<TileEntityNetworkQuantumNode> DEFERRED_BRIDGES = new LinkedHashSet<>();
    /** Deferred relay reviews leave the existing connection and optional cold-start queues independent. */
    private static final Set<TileEntityNetworkQuantumNode> DEFERRED_COLD_MEMBER_PROOFS = new LinkedHashSet<>();
    /** Optional saved starts use the slots left at END. Ordinary maintenance never waits for these. */
    private static final Set<TileEntityNetworkQuantumNode> FIRST_COLD_JOINS = new LinkedHashSet<>();
    private static TileEntityNetworkQuantumNode servicingBridge;
    private static boolean servicingColdMemberProof;

    /** 本类异常日志的冷却窗口（JVM 单调纳秒，30 秒）：抑制刷屏同时保留「仍在复发」信号。 */
    private static final long LOG_COOLDOWN_NANOS = 30_000_000_000L;

    /** 上次输出时刻（{@link System#nanoTime} 原点，0 表示尚未输出过 ⇒ 首次必然输出）。 */
    private static long lastLoggedNanos = 0L;

    /** 同步 NBT 键名：桥接在线状态（仅 description packet 用，不持久化） */
    private static final String NBT_SYNC_LINKED = "linked";

    /** 同步 NBT 键名：服务端真实节点连接方向位掩码（v1.6.24 新增，仅 description packet 用，不持久化） */
    private static final String NBT_SYNC_SIDES = "sides";

    /** v1.8.5：部件容器持久化子标签键名（与现有 anchorDim/proxy 等键零冲突；空容器不写该键） */
    private static final String NBT_PART_CONTAINER = "partContainer";

    /** v1.8.5：部件客户端同步键名（容器流字节，仅 description packet 用，不持久化） */
    private static final String NBT_SYNC_CB_PARTS = "cbParts";

    // ==================== 锚点字段（T3 已有，NBT 持久化） ====================

    /** 锚点控制器维度 ID（未设置时为 Integer.MIN_VALUE，见 {@link #hasAnchor()}） */
    private int anchorDim = Integer.MIN_VALUE;

    /** 锚点控制器坐标 */
    private int anchorX;
    private int anchorY;
    private int anchorZ;
    private String anchorGeneration = "";
    private QuantumControllerRegistry normalizedAnchorRegistry;
    private long normalizedAnchorRevision = Long.MIN_VALUE;
    private boolean normalizedAnchorValid;

    // Informational placement identity; AE proxy playerID remains the security authority.
    private String placerUUID = "";
    private String placerName = "";

    // ==================== AE2 网络代理（仿 TileEntityNetworkInfoPanel 生命周期） ====================

    /** AE2 网络代理，懒加载，首次调用 getProxy() 时初始化 */
    private AENetworkProxy gridProxy = null;

    /** 标记 proxy 是否已就绪（onReady 已调用） */
    private boolean aeProxyReady = false;

    /** 区块加载时 worldObj 可能尚未设置，暂存 proxy NBT 父标签，待世界可用后再恢复 */
    private NBTTagCompound pendingProxyNBT = null;
    private QuantumNodePart nativePart;
    private TileEntity nativeHost;
    private PendingNativeSide[] pendingNativeSides;
    private int pendingNativeSideMask;
    private NBTTagCompound legacyLoadData;
    private LegacyMigration legacyMigration = LegacyMigration.PENDING;

    private enum LegacyMigration {
        PENDING,
        QUEUED,
        RESTORED,
        PRESERVED
    }

    private boolean legacyMigrationInProgress;
    private boolean legacyRemovalProcessed;

    // ==================== AE2 部件容器（v1.8.5，仿 TileCableBus.cb） ====================

    /**
     * AE2 部件容器（v1.8.5）。
     * <p>
     * 非 final：{@link #clearContainer()} 需整容器换新（仿 TileCableBus.clearContainer
     * setCableBus(new CableBusContainer(this)) 与 fmp/CableBusPart.clearContainer）。
     * 客户端实例经 description packet 的 "cbParts" 流字节填充；服务端实例为权威。
     */
    private CableBusContainer partContainer;

    private QuantumNodeCablePart cablePart;

    /** Durable until the loaded server tick can return old conflicting cable/fiber resources. */
    private final List<ItemStack> recoveredPartDrops = new ArrayList<>();

    private boolean partMigrationPending = true;

    /** Per-face repair schedules are runtime facts, never cached native authorization decisions. */
    private PartConnectionRetry[] partConnectionRetries;
    private int partConnectionCursor;

    private AdjacentConnectionRetry[] adjacentConnectionRetries;
    private long lastAdjacentMaintenanceTick = -1L;
    private int adjacentConnectionCursor;

    private static final String NBT_RECOVERED_PART_DROPS = "recoveredPartDrops";

    // ==================== 桥接运行时状态（不持久化） ====================

    /** 当前桥接连接（运行时缓存；AE2 的连接本就是运行时对象，重启后靠维护循环重建） */
    private IGridConnection connection = null;
    private IGridConnection anchorConnection;
    private IGridNode bridgeRelayNode;
    private IGridNode bridgeTargetNode;
    private QuantumSharedBridgeHub.Branch sharedBranch;
    private long coldReceipt;
    private boolean persistedColdBinding, coldPending;
    private IGrid pendingColdGrid;
    private boolean nativeHostUnloading;
    /** An explicit first binding may precede the native host's addToWorld callback. */
    private boolean firstNativeJoinPending;
    private boolean firstColdMaintenancePending;

    /** 建连成功时的锚点快照：锚点被改指（setAnchor 再次调用）后旧连接不再有效，需销毁重建 */
    private int connectedAnchorDim = Integer.MIN_VALUE;
    private int connectedAnchorX;
    private int connectedAnchorY;
    private int connectedAnchorZ;

    /** 当前离线原因（运行时缓存，供状态查询与右键提示；在线时为 NONE） */
    private OfflineReason offlineReason = OfflineReason.NO_ANCHOR;
    private QuantumSecurityFailure securityFailure = QuantumSecurityFailure.NONE;
    /** Scratch verdict; neighbor discovery must not erase the last failed bridge attempt's diagnosis. */
    private QuantumSecurityFailure checkedSecurityFailure = QuantumSecurityFailure.NONE;

    /** 上次连接维护的世界 tick；-1 = 尚未维护（首次到达时设置确定性错峰相位） */
    private long lastMaintenanceTick = -1L;

    /** 失败重连退避间隔（tick）；成功建连后恢复为基础维护间隔 */
    private int reconnectBackoff = (int) MAINTENANCE_INTERVAL_TICKS;

    /** 客户端渲染用在线状态缓存（由 onDataPacket 维护；服务端勿用，服务端以 isLinked() 为权威） */
    private boolean clientLinked = false;

    /** 服务端上次已同步的在线状态（每 tick 比对，变化才 markBlockForUpdate 发包） */
    private boolean lastSyncedLinked = false;

    /** 客户端渲染用已连接方向位掩码（v1.6.24：仅 onDataPacket 维护；服务端勿用，服务端以真实连接为准） */
    private int clientConnectedSides = 0;

    /** 服务端上次已同步的方向掩码（v1.6.24：每维护窗口比对，变化才 markBlockForUpdate 发包） */
    private int lastSyncedSides = 0;

    /** 该节点上次 max usedChannels（-1 = 未初始化；v1.6.8 新增，用于 95% 预警跟踪本节点频道增长） */
    private int lastNodeUsedChannels = -1;

    /** 锚点坐标键常驻实例（checkNetworkOverload 复用，锚点改指时按四字段比对重建；不持久化） */
    private AnchorKey anchorKey = null;

    // ==================== 离线原因枚举 ====================

    /**
     * 节点离线原因（规划 §9 风险行对应：无锚点/跨维度 D6/锚点不可达 D7/无权限/网络未就绪）。
     */
    public enum OfflineReason {
        /** 在线（非离线） */
        NONE,
        /** 无锚点（未经量子终端放置，或锚点数据缺失） */
        NO_ANCHOR,
        /** 锚点不可达（锚点区块未加载，或锚点位置已不是 ME 控制器） */
        ANCHOR_UNREACHABLE,
        /** 无权限（网络有安全终端且放置者无权限，createGridConnection 抛 SecurityConnectionException） */
        NO_PERMISSION,
        /** 网络未就绪（锚点控制器 proxy 未 ready / GridNode 未创建 / 其他建连失败，瞬时可重试） */
        NETWORK_NOT_READY,
        /** 锚点控制器未处于量子化状态（v1.6.1 问题 5：取消量子化后桥接应断开并停连） */
        ANCHOR_NOT_QUANTIZED
    }

    // ==================== 锚点写入（量子终端放置节点时调用） ====================

    /**
     * 设置锚点控制器坐标（量子终端放置节点时写入）。
     *
     * @param dim 锚点控制器所在维度 ID
     * @param x   锚点控制器 X 坐标
     * @param y   锚点控制器 Y 坐标
     * @param z   锚点控制器 Z 坐标
     */
    private int colorIndex;
    private boolean colorTracked;
    private long lastAppliedMigration;

    public void attachNativePart(QuantumNodePart part, TileEntity host) {
        if (nativeHost != host || nativePart != part) clearPendingNativeSides();
        nativePart = part;
        nativeHost = host;
        gridProxy = part.getProxy();
        refreshNativeLocation();
    }

    private void refreshNativeLocation() {
        if (nativeHost == null || nativeHost.getWorldObj() == null) return;
        worldObj = nativeHost.getWorldObj();
        xCoord = nativeHost.xCoord;
        yCoord = nativeHost.yCoord;
        zCoord = nativeHost.zCoord;
    }

    @Override
    public World getWorldObj() {
        refreshNativeLocation();
        return worldObj;
    }

    @Override
    public boolean isInvalid() {
        if (nativeHost == null) return super.isInvalid();
        return nativeHost.isInvalid() || !(nativeHost instanceof IPartHost host)
            || host.getPart(ForgeDirection.UNKNOWN) != nativePart;
    }

    @Override
    public void markDirty() {
        if (nativeHost == null) super.markDirty();
        else if (nativeHost.getWorldObj() != null) nativeHost.markDirty();
    }

    /** Prepare the durable actor and binding before AE initializes this part's only GridNode. */
    public void nativePartReady() {
        refreshNativeLocation();
        if (worldObj == null || worldObj.isRemote) return;
        nativeHostLoaded();
        if (hasAnchor()) {
            applyPendingMigrations(QuantumMigrationJournal.get(worldObj));
            normalizeCanonicalAnchor();
            if (!colorTracked) {
                QuantumNetworkColorSync.track(this);
                colorTracked = true;
            }
            if (pendingProxyNBT != null) gridProxy.readFromNBT(pendingProxyNBT);
        }
        flushRecoveredPartDrops();
    }

    public void nativePartBound(boolean connectExistingSides) {
        aeProxyReady = true;
        lastMaintenanceTick = -1L;
        pendingProxyNBT = null;
        if (persistedColdBinding && worldObj != null && !worldObj.isRemote)
            setSharedColdPending(QuantumSharedColdAdmission.waitForAnchor(this));
        if (connectExistingSides) connectExistingNativeSides();
        boolean explicitFirstJoin = firstNativeJoinPending;
        firstNativeJoinPending = false;
        if (!hasAnchor() || !canMaintainNativePart()) return;
        if (explicitFirstJoin) {
            TileEntity target = QuantumSharedColdAdmission
                .loadedTile(DimensionManager.getWorld(anchorDim), anchorX, anchorY, anchorZ);
            if (target instanceof TileController && !target.isInvalid()) enqueueDeferredBridge();
        } else {
            firstColdMaintenancePending = persistedColdBinding;
        }
    }

    private void connectExistingNativeSides() {
        if (!(nativeHost instanceof TileCableBus bus) || bus.getPart(ForgeDirection.UNKNOWN) != nativePart) return;
        IGridNode core = getCoreGridNode();
        if (core == null) return;
        // AE attaches side nodes during host insertion and load. A late-bound center has already missed that pass.
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            IPart part = bus.getPart(side);
            IGridNode inner = part == null ? null : part.getGridNode();
            if (inner == null || inner == core || findDirectConnection(core, inner) != null) continue;
            try {
                connectPartNodes(core, inner);
            } catch (SecurityConnectionException denied) {
                rememberNativeSideConnection(bus.getCableBus(), side, core, inner);
            } catch (FailedConnection ignored) {
                // Keep the part installed if AE refuses the edge, as on native container load.
            }
        }
    }

    private static final class PendingNativeSide {

        final IPart part;
        final IGridNode inner;

        PendingNativeSide(IPart part, IGridNode inner) {
            this.part = part;
            this.inner = inner;
        }
    }

    /** The native container kept this part installed after its internal connection was denied. */
    public void rememberNativeSideConnection(CableBusContainer container, ForgeDirection side, IGridNode center,
        IGridNode inner) {
        if (side == null || side == ForgeDirection.UNKNOWN
            || !canMaintainNativePart()
            || sideRecoveryContainer() != container
            || center == null
            || inner == null
            || center == inner
            || center != getCoreGridNode()) return;
        IPart part = container.getPart(side);
        if (part == null || part.getGridNode() != inner) return;
        if (pendingNativeSides == null)
            pendingNativeSides = new PendingNativeSide[ForgeDirection.VALID_DIRECTIONS.length];
        int face = side.ordinal();
        pendingNativeSides[face] = new PendingNativeSide(part, inner);
        pendingNativeSideMask |= 1 << face;
    }

    public boolean hasPendingNativeSides() {
        return pendingNativeSideMask != 0;
    }

    public void forgetPendingNativeSide(ForgeDirection side) {
        if (pendingNativeSides == null || side == null || side == ForgeDirection.UNKNOWN) return;
        int face = side.ordinal();
        pendingNativeSides[face] = null;
        pendingNativeSideMask &= ~(1 << face);
        if (pendingNativeSideMask == 0) pendingNativeSides = null;
    }

    private void clearPendingNativeSides() {
        pendingNativeSides = null;
        pendingNativeSideMask = 0;
    }

    private CableBusContainer sideRecoveryContainer() {
        if (nativeHost instanceof TileCableBus bus) return bus.getCableBus();
        return hasRestoredLegacyParts() ? partContainer : null;
    }

    protected void restorePendingNativeSides(IGridNode center) {
        if (pendingNativeSideMask == 0) return;
        CableBusContainer container = sideRecoveryContainer();
        if (container == null) return;
        int remaining = pendingNativeSideMask;
        while (remaining != 0 && canMaintainNativePart() && isLinked() && getCoreGridNode() == center) {
            int face = Integer.numberOfTrailingZeros(remaining);
            remaining &= ~(1 << face);
            PendingNativeSide saved = pendingNativeSides == null ? null : pendingNativeSides[face];
            if (saved == null) continue;
            ForgeDirection side = ForgeDirection.getOrientation(face);
            forgetPendingNativeSide(side);
            if (container != sideRecoveryContainer() || container.getPart(side) != saved.part
                || saved.part.getGridNode() != saved.inner
                || findDirectConnection(center, saved.inner) != null) continue;
            try {
                connectPartNodes(center, saved.inner);
            } catch (SecurityConnectionException denied) {
                // A later authorized uplink can retry this face again. There is no periodic side repair.
                if (container.getPart(side) == saved.part)
                    rememberNativeSideConnection(container, side, center, saved.inner);
            } catch (FailedConnection ignored) {
                // Native placement, removal, and other connection failures retain their normal behavior.
            }
        }
    }

    public QuantumSharedBridgeHub.Branch nativePartRemoved() {
        refreshNativeLocation();
        clearPendingNativeSides();
        firstNativeJoinPending = false;
        if (worldObj != null && worldObj.isRemote) {
            GTSimpleWirelessNetwork.proxy.handleRemoveQuantumNodeVisual(worldObj, this);
            return null;
        }
        cancelDeferredBridge();
        setSharedColdPending(false);
        if (worldObj == null) return null;
        NBTTagCompound saved = new NBTTagCompound();
        gridProxy.writeToNBT(saved);
        if (saved.hasKey("part", 10)) pendingProxyNBT = saved;
        QuantumNetworkColorSync.untrack(this);
        colorTracked = false;
        aeProxyReady = false;
        lastMaintenanceTick = -1L;
        QuantumSharedBridgeHub.Branch branch = sharedBranch;
        boolean prepared = false;
        try {
            prepared = branch != null && branch.prepareNativeCenterRemoval();
            return prepared ? branch : null;
        } finally {
            if (!prepared) destroyBridgeConnection();
        }
    }

    public void nativePartRemovalComplete(QuantumSharedBridgeHub.Branch branch) {
        if (branch == null) return;
        branch.finishNativeCenterRemoval();
        if (sharedBranch == branch) destroyBridgeConnection();
    }

    public boolean ownsNativeRetiringCenter(IGridNode center) {
        return nativePart != null && QuantumNodePart.centerOf(nativeHost) == nativePart && getCoreGridNode() == center;
    }

    public void maintainNativePart() {
        refreshNativeLocation();
        if (!canMaintainNativePart() || DEFERRED_BRIDGES.contains(this) || DEFERRED_COLD_MEMBER_PROOFS.contains(this))
            return;
        maintainWireless(worldObj.getTotalWorldTime(), PerformanceAudit.start());
    }

    private boolean canMaintainNativePart() {
        return aeProxyReady && !nativeHostUnloading && worldObj != null && !worldObj.isRemote && !isInvalid();
    }

    /** A policy change already withdrew the old edge. The new edge still goes through normal authorization. */
    public void retryAfterNativeSecurityChange() {
        if (nativePart != null && aeProxyReady && !nativeHostUnloading && hasAnchor() && !isInvalid() && !isLinked())
            enqueueDeferredBridge();
    }

    public appeng.api.util.DimensionalCoord sharedHubLoadedCarrierLocation(IGridNode center, World excluded) {
        TileEntity host = nativeHost;
        if (!aeProxyReady || nativeHostUnloading
            || nativePart == null
            || host == null
            || host.isInvalid()
            || QuantumNodePart.centerOf(host) != nativePart
            || center != getCoreGridNode()) return null;
        World world = host.getWorldObj();
        if (!(world instanceof net.minecraft.world.WorldServer) || world == excluded
            || world.isRemote
            || QuantumTileLifecycle.isWorldUnloading(world)
            || DimensionManager.getWorld(world.provider.dimensionId) != world) return null;
        net.minecraft.world.gen.ChunkProviderServer provider = ((net.minecraft.world.WorldServer) world).theChunkProviderServer;
        if (provider == null) return null;
        net.minecraft.world.chunk.Chunk chunk = (net.minecraft.world.chunk.Chunk) provider.loadedChunkHashMap
            .getValueByKey(net.minecraft.world.ChunkCoordIntPair.chunkXZ2Int(host.xCoord >> 4, host.zCoord >> 4));
        if (chunk == null || !chunk.isChunkLoaded
            || chunk.chunkTileEntityMap
                .get(new net.minecraft.world.ChunkPosition(host.xCoord & 15, host.yCoord, host.zCoord & 15)) != host)
            return null;
        return new appeng.api.util.DimensionalCoord(host);
    }

    public void nativeHostLoaded() {
        nativeHostUnloading = false;
    }

    /** Chunk HEAD runs before vanilla invalidates nearby interfaces and the native multipart host. */
    public void nativeHostUnloading() {
        nativeHostUnloading = true;
        clearPendingNativeSides();
        cancelDeferredBridge();
        if (sharedBranch == null) detachOwnedRelayForUnload();
    }

    public void detachUnloadingAnchor(TileEntity controller) {
        if (bridgeTargetNode != null && bridgeTargetNode.getMachine() == controller) detachOwnedRelayForUnload();
    }

    private void detachOwnedRelayForUnload() {
        if (sharedBranch != null) {
            destroyBridgeConnection();
            return;
        }
        if (bridgeRelayNode == null) return;
        // AE regrids the component which loses the pivot. Keep the controller network while removing our own link.
        if (bridgeTargetNode instanceof GridNode target && anchorConnection != null
            && QuantumConnectionMembership.contains(target, anchorConnection)
            && QuantumConnectionMembership.contains(bridgeRelayNode, anchorConnection)
            && target.getGrid() == bridgeRelayNode.getGrid()
            && target.getGrid() instanceof GridPivotAccessor grid) {
            grid.gtswn$setPivot(target);
            anchorConnection.destroy();
        }
        destroyBridgeConnection();
    }

    public static void retryDeferredBridges() {
        if (DEFERRED_BRIDGES.isEmpty() && FIRST_COLD_JOINS.isEmpty() && DEFERRED_COLD_MEMBER_PROOFS.isEmpty()) return;
        int available = remainingConnectionBudget();
        int slots = Math.min(DEFERRED_BRIDGES.size(), available);
        retryDeferred(DEFERRED_BRIDGES, slots);
        int coldSlots = DEFERRED_BRIDGES.isEmpty() ? available - slots : 0;
        for (int i = 0; i < coldSlots && !FIRST_COLD_JOINS.isEmpty(); i++) {
            Iterator<TileEntityNetworkQuantumNode> waiting = FIRST_COLD_JOINS.iterator();
            TileEntityNetworkQuantumNode node = waiting.next();
            waiting.remove();
            if (node.hasLoadedDeferredHost() && node.canMaintainNativePart()
                && node.persistedColdBinding
                && node.connection == null
                && !QuantumTileLifecycle.isWorldUnloading(node.worldObj)) node.tryConnect(true);
        }
        FIRST_COLD_JOINS.clear();
        if (!DEFERRED_COLD_MEMBER_PROOFS.isEmpty()) {
            int proofSlots = Math.min(remainingConnectionBudget(), MAX_CONNECTS_PER_TICK - coldMemberProofsThisTick);
            retryDeferred(DEFERRED_COLD_MEMBER_PROOFS, Math.min(DEFERRED_COLD_MEMBER_PROOFS.size(), proofSlots));
        }
    }

    private static void retryDeferred(Set<TileEntityNetworkQuantumNode> queue, int slots) {
        for (int i = 0; i < slots && !queue.isEmpty(); i++) {
            Iterator<TileEntityNetworkQuantumNode> waiting = queue.iterator();
            TileEntityNetworkQuantumNode node = waiting.next();
            waiting.remove();
            if (!node.hasLoadedDeferredHost()) continue;
            servicingBridge = node;
            servicingColdMemberProof = queue == DEFERRED_COLD_MEMBER_PROOFS;
            try {
                node.maintainNativePart();
            } finally {
                servicingBridge = null;
                servicingColdMemberProof = false;
            }
        }
    }

    private boolean hasLoadedDeferredHost() {
        // A detached dimension can still hold its original chunk and host objects.
        return worldObj != null && DimensionManager.getWorld(worldObj.provider.dimensionId) == worldObj
            && worldObj.blockExists(xCoord, yCoord, zCoord)
            && worldObj.getTileEntity(xCoord, yCoord, zCoord) == nativeHost;
    }

    public static void clearDeferredBridges() {
        QuantumSharedBridgeHub.clearRuntime();
        DEFERRED_BRIDGES.clear();
        DEFERRED_COLD_MEMBER_PROOFS.clear();
        FIRST_COLD_JOINS.clear();
        servicingBridge = null;
        servicingColdMemberProof = false;
        connectBudgetTick = Long.MIN_VALUE;
        connectsThisTick = 0;
        coldMemberProofsThisTick = 0;
    }

    public static void discardDeferredBridges(World world) {
        DEFERRED_BRIDGES.removeIf(node -> node.worldObj == world);
        DEFERRED_COLD_MEMBER_PROOFS.removeIf(node -> node.worldObj == world);
        FIRST_COLD_JOINS.removeIf(node -> node.worldObj == world);
    }

    public boolean readNativePartVisual(int color, boolean linked, int sides) {
        refreshNativeLocation();
        int normalized = QuantumNetworkColor.normalize(color);
        int mask = sides & 63;
        boolean changed = colorIndex != normalized || clientLinked != linked || clientConnectedSides != mask;
        colorIndex = normalized;
        clientLinked = linked;
        clientConnectedSides = mask;
        return changed;
    }

    public int getColorIndex() {
        return colorIndex;
    }

    public void setColorIndex(int index) {
        index = QuantumNetworkColor.normalize(index);
        if (colorIndex == index) return;
        colorIndex = index;
        if (legacyLoadData != null) legacyLoadData.setInteger("color", colorIndex);
        markDirty();
        if (worldObj != null) worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
    }

    public void setAnchor(int dim, int x, int y, int z) {
        WorldServer world = DimensionManager.getWorld(dim);
        QuantumControllerRegistry.CanonicalAnchor anchor = world == null ? null
            : QuantumControllerRegistry.get(world)
                .canonicalAnchor(QuantumControllerRegistry.pack(x, y, z));
        setAnchor(dim, x, y, z, anchor == null ? "" : anchor.generation);
    }

    public String getAnchorGeneration() {
        return anchorGeneration;
    }

    public void setAnchor(int dim, int x, int y, int z, String generation) {
        firstNativeJoinPending = nativePart != null && !aeProxyReady && !hasAnchor();
        coldReceipt = 0;
        persistedColdBinding = false;
        setSharedColdPending(false);
        // Explicit bindings start after historical migrations of reused controller coordinates.
        updateMigrationCursor(
            worldObj != null && !worldObj.isRemote ? QuantumMigrationJournal.get(worldObj)
                .currentSequence() : 0L);
        replaceAnchor(dim, x, y, z, generation == null ? "" : generation);
        normalizeCanonicalAnchor();
        if (nativePart != null && !placerUUID.isEmpty()) nativePart.activateBoundGrid();
    }

    private void replaceAnchor(int dim, int x, int y, int z, String generation) {
        replaceAnchor(dim, x, y, z, generation, false);
    }

    private void replaceAnchor(int dim, int x, int y, int z, String generation, boolean resolvedMove) {
        cancelDeferredBridge();
        normalizedAnchorRegistry = null;
        if (anchorDim != dim || anchorX != x || anchorY != y || anchorZ != z || !anchorGeneration.equals(generation))
            coldReceipt = 0;
        if (!resolvedMove || sharedBranch == null || !sharedBranch.move(new AnchorKey(dim, x, y, z), generation))
            destroyBridgeConnection();
        QuantumNetworkColorSync.untrack(this);
        colorTracked = false;
        this.anchorDim = dim;
        this.anchorX = x;
        this.anchorY = y;
        this.anchorZ = z;
        this.anchorGeneration = generation;
        if (legacyLoadData != null) writeAnchorState(legacyLoadData);
        com.miaokatze.gtswn.common.quantum.QuantumSecurityScopeIndex.anchorChanged(this);
        if (DebugTestGate.probesActive())
            BusinessDiagnostics.at(this, Type.QUANTUM_NODE_ANCHOR, "anchor=" + dim + ":" + x + ":" + y + ":" + z);
        if (nativePart == null || aeProxyReady) {
            QuantumNetworkColorSync.track(this);
            colorTracked = worldObj != null && !worldObj.isRemote;
        }
        // 标记 TE 数据已修改，确保锚点写入随区块保存落盘
        markDirty();
    }

    /** Apply explicit moves without replacing ownership or the part container. */
    public void applyPendingMigrations(QuantumMigrationJournal journal) {
        if (!hasAnchor() || lastAppliedMigration >= journal.currentSequence()) return;
        QuantumMigrationJournal.Resolution result = journal
            .resolve(new AnchorKey(anchorDim, anchorX, anchorY, anchorZ), lastAppliedMigration, anchorGeneration);
        if (result.anchor.getDimension() != anchorDim || result.anchor.getX() != anchorX
            || result.anchor.getY() != anchorY
            || result.anchor.getZ() != anchorZ
            || !result.generation.equals(anchorGeneration)) {
            replaceAnchor(
                result.anchor.getDimension(),
                result.anchor.getX(),
                result.anchor.getY(),
                result.anchor.getZ(),
                result.generation,
                result.generation.equals(anchorGeneration));
            lastMaintenanceTick = -1L;
            reconnectBackoff = (int) MAINTENANCE_INTERVAL_TICKS;
        }
        updateMigrationCursor(result.sequence);
        markDirty();
    }

    private void updateMigrationCursor(long sequence) {
        lastAppliedMigration = sequence;
        if (legacyLoadData != null) legacyLoadData.setLong("lastAppliedMigration", sequence);
    }

    private boolean normalizeCanonicalAnchor() {
        WorldServer world = DimensionManager.getWorld(anchorDim);
        if (world == null) {
            normalizedAnchorRegistry = null;
            return true; // Existing unreachable-dimension handling remains authoritative.
        }
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
        long revision = registry.getRevision();
        if (normalizedAnchorRegistry == registry && normalizedAnchorRevision == revision) return normalizedAnchorValid;
        QuantumControllerRegistry.CanonicalAnchor anchor = registry
            .resolveAnchor(QuantumControllerRegistry.pack(anchorX, anchorY, anchorZ), anchorGeneration);
        if (anchor == null) {
            normalizedAnchorRegistry = registry;
            normalizedAnchorRevision = revision;
            normalizedAnchorValid = false;
            return false;
        }
        if (anchor.position != QuantumControllerRegistry.pack(anchorX, anchorY, anchorZ)
            || !anchor.generation.equals(anchorGeneration)) {
            replaceAnchor(
                anchorDim,
                QuantumControllerRegistry.unpackX(anchor.position),
                QuantumControllerRegistry.unpackY(anchor.position),
                QuantumControllerRegistry.unpackZ(anchor.position),
                anchor.generation,
                anchor.generation.equals(anchorGeneration));
        }
        normalizedAnchorRegistry = registry;
        normalizedAnchorRevision = registry.getRevision();
        normalizedAnchorValid = true;
        return true;
    }

    /**
     * 记录放置者身份（量子终端放置节点时调用）。
     * <p>
     * 对应 AE2 标准放置路径 {@code AEBaseItemBlock} 中的
     * {@code ((IGridProxyable) tile).getProxy().setOwner(player)}：本节点由终端经
     * {@code world.setBlock} 放置、绕过了 ItemBlock 放置路径，必须手动补上 owner，
     * 否则节点 GridNode 的 playerID 恒为默认值 -1——在带安全终端的网络上
     * {@code Platform.securityCheck} 会因 -1 无任何权限而恒抛 SecurityConnectionException，
     * 连合法网络主人自己的网络也桥接不上。设置后：放置者有权限则正常桥接，
     * 放置者无权限（≠ 网络 owner）则按规划 §9 风险行捕获安全异常并置离线（NO_PERMISSION）。
     * owner 在 proxy 节点创建时被冲刷进 GridNode.playerID 并随 "proxy" NBT 持久化。
     */
    public void setPlacer(EntityPlayer player) {
        if (player == null || worldObj == null || worldObj.isRemote) {
            return;
        }
        if (!player.getUniqueID()
            .toString()
            .equals(placerUUID)) coldReceipt = 0;
        getProxy().setOwner(player);
        placerUUID = player.getUniqueID()
            .toString();
        placerName = player.getCommandSenderName();
        if (legacyLoadData != null) writePlacerState(legacyLoadData);
        markDirty();
        if (nativePart != null) nativePart.activateBoundGrid();
    }

    public String getPlacerUUID() {
        return placerUUID;
    }

    public String getPlacerName() {
        return placerName;
    }

    /** Native AE ID is retained for old saves whose placement metadata is absent. */
    public int getNativeOwnerID() {
        if (pendingProxyNBT != null) {
            NBTTagCompound proxy = pendingProxyNBT.getCompoundTag(nativePart == null ? "proxy" : "part");
            return proxy.hasKey("p") ? proxy.getInteger("p") : -1;
        }
        IGridNode node = gridProxy == null ? null : gridProxy.getNode();
        return node == null ? -1 : node.getPlayerID();
    }

    /** Recheck the durable native node actor, never the current terminal holder's descriptive owner. */
    public boolean isNativeConnectionAuthorized(IGridNode first, IGridNode second) {
        if (!hasAnchor()) return false;
        checkedSecurityFailure = QuantumConnectionSecurity.bridgeFailure(
            DimensionManager.getWorld(anchorDim),
            anchorX,
            anchorY,
            anchorZ,
            first,
            second,
            this::getNativeOwnerID);
        return checkedSecurityFailure == QuantumSecurityFailure.NONE;
    }

    public long sharedColdReceipt() {
        return coldReceipt;
    }

    public boolean reserveSharedColdAttempt() {
        return reserveConnectionAttempt();
    }

    public static boolean hasSharedColdConnectionBudget() {
        return hasConnectionBudget();
    }

    public boolean canCheckSharedColdMembers() {
        // Bound complete relay reviews without spending slots needed for real AE connections.
        if (coldMemberProofsThisTick < MAX_CONNECTS_PER_TICK
            && (servicingColdMemberProof && this == servicingBridge || DEFERRED_COLD_MEMBER_PROOFS.isEmpty()))
            return true;
        DEFERRED_COLD_MEMBER_PROOFS.add(this);
        return false;
    }

    public static void recordSharedColdMemberProof() {
        coldMemberProofsThisTick++;
    }

    public boolean sharedColdPending() {
        return coldPending;
    }

    public void sharedColdGridChanged() {
        if (!coldPending) return;
        IGridNode center = getCoreGridNode();
        syncSharedColdGrid(center == null ? null : center.getGrid());
    }

    private void syncSharedColdGrid(IGrid next) {
        if (pendingColdGrid == next) return;
        IGrid old = pendingColdGrid;
        pendingColdGrid = next;
        QuantumSharedConflict.moveColdPending(old, next);
    }

    private void setSharedColdPending(boolean pending) {
        if (coldPending == pending) return;
        coldPending = pending;
        if (pending) sharedColdGridChanged();
        else syncSharedColdGrid(null);
    }

    public void sharedColdWithdraw(boolean revoked) {
        sharedBridgeWithdraw(revoked ? QuantumSecurityFailure.BUILD_REQUIRED : QuantumSecurityFailure.NONE);
        setSharedColdPending(true);
    }

    private void rememberSharedColdAdmission(IGridNode center, IGridNode target) {
        long receipt = QuantumSharedColdAdmission.onlineReceipt(this, center, target);
        if (receipt != 0 && receipt != coldReceipt) {
            coldReceipt = receipt;
            markDirty();
        }
    }

    private boolean maintainSharedCold() {
        if (nativePart == null || !persistedColdBinding) return false;
        if (sharedBranch != null && sharedBranch.live() && isLinked()) return false;
        if (hasAnchor() && QuantumSharedColdAdmission.staleGeneration(this)) {
            destroyBridgeConnection();
            if (coldReceipt != 0) {
                coldReceipt = 0;
                markDirty();
            }
            setSharedColdPending(false);
            return true;
        }
        if (!QuantumSharedColdAdmission.waitForAnchor(this)) {
            // Allow the exact active original anchor's normal per-actor bridge attempt to close this wait.
            return false;
        }
        if (sharedBranch != null && !sharedBranch.live()) destroyBridgeConnection();
        if (sharedBranch != null) {
            sharedBranch.dropUplink();
            return true;
        }
        setSharedColdPending(true);
        QuantumSharedColdAdmission.Anchor anchor = QuantumSharedColdAdmission.dormantAnchor(this);
        if (anchor == null) return true;
        try {
            QuantumSharedBridgeHub.Branch branch = QuantumSharedBridgeHub.joinDormant(this, getCoreGridNode(), anchor);
            if (branch != null) {
                sharedBranch = branch;
                connection = branch.edge();
                setSharedColdPending(false);
            }
        } catch (FailedConnection ignored) {
            // A native rejection leaves the independent local grid pending without touching neighboring branches.
        }
        return true;
    }

    public QuantumSharedBridgeHub.Branch sharedBridgeBranch() {
        return sharedBranch;
    }

    public QuantumSecurityFailure sharedBridgeAuthorization(IGridNode center, IGridNode peer) {
        return isNativeConnectionAuthorized(center, peer) ? QuantumSecurityFailure.NONE : checkedSecurityFailure;
    }

    public void sharedBridgeRecordDenial(QuantumSecurityFailure failure) {
        checkedSecurityFailure = failure;
    }

    public void sharedBridgeWithdraw(QuantumSecurityFailure failure) {
        destroyBridgeConnection();
        securityFailure = failure;
        if (failure == QuantumSecurityFailure.BUILD_REQUIRED || failure == QuantumSecurityFailure.ACTOR_UNKNOWN) {
            if (coldReceipt != 0) {
                coldReceipt = 0;
                markDirty();
            }
        }
        if (failure != QuantumSecurityFailure.NONE) failReconnect(OfflineReason.NO_PERMISSION);
    }

    public boolean ownsBridgeRelay(IGridNode candidate) {
        return candidate != null && bridgeRelayNode == candidate;
    }

    public void bridgeSecurityBreak(IGridNode relay) {
        if (!ownsBridgeRelay(relay)) return;
        destroyBridgeConnection();
        securityFailure = checkedSecurityFailure;
        offlineReason = OfflineReason.NO_PERMISSION;
    }

    public int getBridgeUsedChannels() {
        return isLinked() ? connection.getUsedChannels() : 0;
    }

    /** 是否已设置锚点（放置时未写入锚点的节点视为无锚，桥接保持离线） */
    public boolean hasAnchor() {
        return this.anchorDim != Integer.MIN_VALUE;
    }

    /** 锚点控制器维度 ID */
    public int getAnchorDim() {
        return this.anchorDim;
    }

    /** 锚点控制器 X 坐标 */
    public int getAnchorX() {
        return this.anchorX;
    }

    /** 锚点控制器 Y 坐标 */
    public int getAnchorY() {
        return this.anchorY;
    }

    /** 锚点控制器 Z 坐标 */
    public int getAnchorZ() {
        return this.anchorZ;
    }

    // ==================== 状态查询（供 T5 统计与方块右键状态显示） ====================

    /**
     * 桥接连接是否存活（节点已接入锚点所属 ME 网络）。
     * <p>
     * 判活依据：连接被任一端销毁后会同时从两端 GridNode.connections 移除
     * （GridConnection.destroy() → sideA/sideB.removeConnection；
     * 锚点控制器失效时其 GridNode.destroy() 会连带销毁全部连接），
     * 故「本节点连接列表仍含该连接」是最稳的存活判据（IGridConnection 接口本身无 isValid 类方法）。
     */
    public boolean isLinked() {
        if (worldObj == null || worldObj.isRemote || this.connection == null || this.gridProxy == null) {
            return false;
        }
        IGridNode node = this.gridProxy.getNode();
        if (node == null || !QuantumConnectionMembership.contains(node, this.connection)) return false;
        if (sharedBranch != null) return sharedBranch.linked();
        // A pre-existing direct native edge may be adopted without allocating a relay.
        if (bridgeRelayNode == null) return true;
        return anchorConnection != null && bridgeTargetNode != null
            && QuantumConnectionMembership.contains(bridgeRelayNode, connection)
            && QuantumConnectionMembership.contains(bridgeRelayNode, anchorConnection)
            && QuantumConnectionMembership.contains(bridgeTargetNode, anchorConnection)
            && node.getGrid() == bridgeRelayNode.getGrid()
            && node.getGrid() == bridgeTargetNode.getGrid();
    }

    /** 当前离线原因（在线时为 {@link OfflineReason#NONE}），供 T5 统计使用 */
    public OfflineReason getOfflineReason() {
        return this.offlineReason;
    }

    /** 客户端渲染用在线状态（仅客户端有意义；服务端请用 {@link #isLinked()}） */
    public boolean isLinkedClient() {
        return this.clientLinked;
    }

    /**
     * 客户端渲染用已连接方向位掩码（v1.6.24：仅客户端有意义；服务端请以真实连接为准）。
     * <p>
     * 供 ISBRH 渲染器 {@code RenderNetworkQuantumNode} 消费：只对置位方向画连接臂。
     */
    public int getConnectedSidesMask() {
        return this.clientConnectedSides;
    }

    /** 服务端每 tick 比对在线状态，变化即 markBlockForUpdate 推送 S35（驱动客户端材质切换） */
    private void syncLinkedStateIfChanged(boolean now) {
        if (now != this.lastSyncedLinked) {
            this.lastSyncedLinked = now;
            // v1.6.19：性能审计——在线状态同步包计数（每变化一次即发包一次）
            PerformanceAudit.recordQuantumSyncPacket();
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        }
    }

    /**
     * 服务端连接臂的方向由 AE 的有向连边和宿主上已装的侧件共同决定。
     * 首个区块包可早于网格就绪，原生宿主此时已有侧件。无线桥使用 UNKNOWN，不占方向位。
     */
    public int computeConnectedSidesMask() {
        World world = getWorldObj();
        if (world == null || world.isRemote || this.gridProxy == null) {
            return 0;
        }
        IGridNode node = this.gridProxy.getNode();
        if (node == null && nativeHost == null) return 0;
        int mask = 0;
        if (node != null) {
            for (IGridConnection c : node.getConnections()) {
                ForgeDirection d = c.getDirection(node);
                if (d != null && d != ForgeDirection.UNKNOWN) {
                    mask |= 1 << d.ordinal();
                }
            }
        }
        IPartHost host = nativeHost instanceof IPartHost partHost ? partHost : getPartContainer();
        for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) {
            if (host.getPart(d) != null) {
                mask |= 1 << d.ordinal();
            }
        }
        return mask;
    }

    /** 旧方块的维护窗口发现方向变化后，推送连接臂的渲染数据。 */
    private void syncSidesIfChanged(int mask) {
        if (mask != this.lastSyncedSides) {
            this.lastSyncedSides = mask;
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        }
    }

    /**
     * 当前状态对应的 lang 键（在线返回在线提示键，离线返回原因提示键）。
     * <p>
     * 键位映射（尽量复用已有键）：
     * NONE → gtswn.chat.quantum.node_online（新增）；
     * NO_PERMISSION → gtswn.chat.quantum.node_actor_no_permission（节点连接身份，不是查看者）；
     * ANCHOR_NOT_QUANTIZED → gtswn.chat.quantum.node_offline_not_quantized（v1.6.1 新增，lang 由任务 B 补）；
     * 其余（无锚点/锚点不可达/网络未就绪）→ gtswn.chat.quantum.node_offline（已有）。
     * <p>
     * v1.6.10：移除 CROSS_DIMENSION 离线原因（已支持跨维度桥接），node_offline_crossdim 键同步删除。
     */
    public String getOfflineReasonKey() {
        switch (this.offlineReason) {
            case NONE:
                return "gtswn.chat.quantum.node_online";
            case NO_PERMISSION:
                return securityFailure == QuantumSecurityFailure.NONE
                    || securityFailure == QuantumSecurityFailure.BUILD_REQUIRED
                        ? "gtswn.chat.quantum.node_actor_no_permission"
                        : securityFailure.key();
            case ANCHOR_NOT_QUANTIZED:
                return "gtswn.chat.quantum.node_offline_not_quantized";
            case NO_ANCHOR:
                return "gtswn.chat.quantum.need_bind";
            case ANCHOR_UNREACHABLE:
                return "gtswn.chat.quantum.anchor_unloaded";
            case NETWORK_NOT_READY:
                return "gtswn.chat.quantum.network_not_ready";
            default:
                return "gtswn.chat.quantum.node_offline";
        }
    }

    // ==================== IGridProxyable 接口实现（仿 TileEntityNetworkInfoPanel） ====================

    @Override
    public AENetworkProxy getProxy() {
        if (gridProxy == null && worldObj != null && !worldObj.isRemote) {
            // 构造参数照抄信息屏样板：(IGridProxyable, nbtName="proxy", 视觉物品=null, inWorld=true)
            gridProxy = new AENetworkProxy(this, "proxy", null, true);
            // v1.6.4 任务2：注入视觉代表物品，否则 AE2 网络工具设备枚举（ContainerNetworkStatus）
            // 因 getMachineRepresentation()==null 跳过本节点
            gridProxy.setVisualRepresentation(new ItemStack(BlockRegistrar.networkQuantumNode, 1, 0));
            // DENSE_CAPACITY = 32 频道容量（AE2 单连接上限，即规划定的「无频道上限」最高形态），
            // 与控制器 proxy 的 DENSE_CAPACITY 对齐，桥接连接即可满载 32 频道
            gridProxy.setFlags(GridFlags.DENSE_CAPACITY);
            // 全方向可邻接：相邻设备/线缆可普通邻接接入本节点
            gridProxy.setValidSides(EnumSet.allOf(ForgeDirection.class));
            // D5 → v1.6.1 问题 7：闲置功耗改读配置（默认 10 AE/t；v1.6.0 硬编码 16）
            // AE multiplies registered idle draw during extraction; preserve the configured actual cost.
            gridProxy.setIdlePowerUsage(PowerMultiplier.CONFIG.divide(Config.quantumNodeIdlePowerUsage));
        }
        return gridProxy;
    }

    @Override
    public DimensionalCoord getLocation() {
        return new DimensionalCoord(worldObj, xCoord, yCoord, zCoord);
    }

    @Override
    public void gridChanged() {
        // AE2 网络连接变化回调，不做复杂操作
    }

    @Override
    public IGridNode getGridNode(ForgeDirection dir) {
        if (worldObj == null || worldObj.isRemote) {
            return null;
        }
        IGridNode exposed = legacyContainer().getGridNode(dir == null ? ForgeDirection.UNKNOWN : dir);
        // v1.6.19：量子节点之间互不连接——相邻为量子节点时该方向不暴露节点，
        // AE2 FindConnections 在两侧都会跳过该方向的建连尝试
        if (dir != null && dir != ForgeDirection.UNKNOWN
            && worldObj.blockExists(xCoord + dir.offsetX, yCoord + dir.offsetY, zCoord + dir.offsetZ)) {
            TileEntity neighbor = worldObj
                .getTileEntity(xCoord + dir.offsetX, yCoord + dir.offsetY, zCoord + dir.offsetZ);
            if (neighbor instanceof TileEntityNetworkQuantumNode) {
                return null;
            }
            if (Config.quantumSafetyEnabled && exposed != null && neighbor instanceof IGridHost) {
                IGridNode other = ((IGridHost) neighbor).getGridNode(dir.getOpposite());
                // Do not offer an unauthorized host to a native neighbor's discovery pass:
                // AE2 otherwise schedules securityBreak on that innocent discovering machine.
                if (other != null && !isNativeConnectionAuthorized(exposed, other)) return null;
            }
        }
        return exposed;
    }

    /** The virtual cable shares the one proxy already owned by this block. */
    public IGridNode getCoreGridNode() {
        AENetworkProxy proxy = getProxy();
        return proxy == null ? null : proxy.getNode();
    }

    public void setCableValidSides(EnumSet<ForgeDirection> sides) {
        AENetworkProxy proxy = getProxy();
        if (proxy != null) proxy.setValidSides(sides);
    }

    public IPartCable getCablePart() {
        if (cablePart == null) cablePart = new QuantumNodeCablePart(this);
        return cablePart;
    }

    /** Called immediately when the bound controller structure ceases to be quantum. */
    public void disconnectFromDequantizedAnchor() {
        if (sharedBranch == null) destroyBridgeConnection();
        else sharedBranch.dropUplink();
        offlineReason = OfflineReason.ANCHOR_NOT_QUANTIZED;
        reconnectBackoff = (int) MAINTENANCE_INTERVAL_TICKS;
        if (worldObj != null && !worldObj.isRemote) {
            lastMaintenanceTick = worldObj.getTotalWorldTime();
            syncLinkedStateIfChanged(false);
        }
    }

    /** Loaded tiles only; this invalidation must also reach nodes in other dimensions. */
    public static void disconnectAnchoredNodes(int dimension, Set<Long> members) {
        QuantumNetworkColorSync.disconnectNodes(dimension, members);
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection dir) {
        // 渲染用类型（规划 §1 已核实：该方法只影响相邻线缆渲染，不参与连接逻辑）；
        // 与桥接对端 TileController 一致返回 DENSE（其为 DENSE_CAPACITY 密集节点），
        // 相邻线缆按密集线缆样式渲染，直观表达 32 频道容量
        return AECableType.DENSE;
    }

    @Override
    public void securityBreak() {
        // AE2 安全系统回调，不做破坏
    }

    @Override
    public boolean wrenchCanSetFacing(EntityPlayer player, int side) {
        return false;
    }

    @Override
    public short getFacing() {
        return (short) ForgeDirection.UNKNOWN.ordinal();
    }

    @Override
    public void setFacing(short side) {}

    @Override
    public boolean wrenchCanRemove(EntityPlayer player) {
        return player != null && worldObj != null
            && worldObj.canMineBlock(player, xCoord, yCoord, zCoord)
            && player.canPlayerEdit(xCoord, yCoord, zCoord, -1, player.getHeldItem());
    }

    @Override
    public float getWrenchDropRate() {
        return 1.0F;
    }

    @Override
    public ItemStack getWrenchDrop(EntityPlayer player) {
        return null;
    }

    // ==================== IPartHost 实现（v1.8.5，宿主面自实现 + 其余委托容器） ====================

    /** 是否装有 AE2 部件/外观（双端可查：服务端为权威容器，客户端经 cbParts 流同步） */
    public boolean hasParts() {
        if (partContainer == null) return false;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (partContainer.getPart(side) != null || partContainer.getFacadeContainer()
                .getFacade(side) != null) {
                return true;
            }
        }
        IPart center = partContainer.getPart(ForgeDirection.UNKNOWN);
        return center != null && !(center instanceof QuantumNodeCablePart);
    }

    /** 部件容器公开入口（方块碰撞/射线与 ISBRH 渲染消费，仿 TileCableBus.getCableBus） */
    public CableBusContainer getPartContainer() {
        return nativeHost instanceof TileCableBus bus ? bus.getCableBus() : legacyContainer();
    }

    /** Old block hosts own a multipart container. Native centers already have their TileCableBus. */
    private CableBusContainer legacyContainer() {
        if (partContainer == null) partContainer = new CableBusContainer(this);
        return partContainer;
    }

    /** 接管原生 bus 的活容器；不拆部件、不重建库存或 GridNode。 */
    public void adoptPartContainer(CableBusContainer container) {
        if (hasParts()) {
            throw new IllegalStateException("Quantum node already has parts");
        }
        // Ownership must already be visible while modern AE2 setHost refreshes each part.
        this.partContainer = container;
        this.partMigrationPending = true;
        try {
            container.setHost(this);
            // AE2 <=1050 does not refresh part tile references in setHost.
            for (ForgeDirection side : ForgeDirection.values()) {
                IPart part = container.getPart(side);
                if (part != null) {
                    part.setPartHostInfo(side, container, this);
                }
            }
        } finally {
            // setHost 的部件回调可能抛异常，仍保留容器所有权供调用方回滚。
            this.partContainer = container;
        }
    }

    /** Save proxy security/owner data before replacement can invalidate its live GridNode. */
    public NBTTagCompound snapshotProxyForReplacement() {
        if (pendingProxyNBT != null) return pendingProxyNBT;
        if (gridProxy == null) return null;
        NBTTagCompound tag = new NBTTagCompound();
        gridProxy.writeToNBT(tag);
        return tag.hasKey("proxy") ? tag : null;
    }

    /** The normal first-tick proxy initialization restores the saved node data after rollback. */
    public void restoreProxyAfterReplacement(NBTTagCompound tag) {
        if (tag != null) this.pendingProxyNBT = tag;
    }

    /** Transfer the still-detached, verified side attachments to the already-restored old block. */
    public void restoreVerifiedLegacyParts(CableBusContainer verified, NBTTagList pending) {
        if (legacyLoadData == null) return; // The old host already owns its live parts and pending drops.
        if (legacyRemovalProcessed || hasParts() || verified.isInWorld())
            throw new IllegalStateException("Cannot restore legacy quantum attachments to an occupied host");
        List<ItemStack> pendingDrops = new ArrayList<>();
        for (int i = 0; i < pending.tagCount(); i++) {
            ItemStack drop = ItemStack.loadItemStackFromNBT(pending.getCompoundTagAt(i));
            if (drop == null) throw new IllegalStateException("Invalid recovered legacy part");
            pendingDrops.add(drop);
        }
        verified.removePart(ForgeDirection.UNKNOWN, true);
        CableBusContainer previous = partContainer;
        partContainer = verified;
        try {
            verified.setHost(this);
        } catch (RuntimeException | LinkageError failure) {
            partContainer = previous;
            throw failure;
        }
        recoveredPartDrops.clear();
        recoveredPartDrops.addAll(pendingDrops);
    }

    public boolean hasRestoredLegacyParts() {
        return legacyMigration == LegacyMigration.RESTORED;
    }

    @Override
    public TileEntity getTile() {
        return this;
    }

    // getLocation() 由上方 IGridProxyable 实现兼任（同签名 DimensionalCoord getLocation()）

    @Override
    public void markForUpdate() {
        if (worldObj != null) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        }
    }

    @Override
    public void markForSave() {
        markDirty();
    }

    @Override
    public boolean isBlocked(ForgeDirection side) {
        // 本节点非 FMP 宿主，无微方块遮挡概念
        return false;
    }

    @Override
    public void partChanged() {
        notifyNeighbors();
    }

    @Override
    public void notifyNeighbors() {
        // 仿 TileCableBus.notifyNeighbors：isLoading 防护避免 addToWorld 批量装载期间的通知风暴
        if (worldObj != null && worldObj.blockExists(xCoord, yCoord, zCoord) && !CableBusContainer.isLoading()) {
            Platform.notifyBlocksOfNeighbors(worldObj, xCoord, yCoord, zCoord);
        }
    }

    @Override
    public void cleanup() {
        // 关键防护：必须保持 no-op。AE2 wrenchLogic 拆掉最后一个部件时会调 host.cleanup()
        // （PartPlacement.java:165-167），TileCableBus 原版实现是 setBlock(AIR)——那会连量子节点
        // 本体一起删掉。拆部件不等于拆核心；普通挖掘/扳手拆核心由方块移除路径负责。
    }

    @Override
    public IFacadeContainer getFacadeContainer() {
        return legacyContainer().getFacadeContainer();
    }

    @Override
    public IPart getPart(ForgeDirection side) {
        IPart part = legacyContainer().getPart(side);
        return side == ForgeDirection.UNKNOWN && part == null ? getCablePart() : part;
    }

    @Override
    public void removePart(ForgeDirection side, boolean suppressUpdate) {
        if (side == ForgeDirection.UNKNOWN && getPart(side) instanceof QuantumNodeCablePart) return;
        // 纯委托：part.removeFromWorld → 部件 GridNode.destroy 连带销毁其全部连接（含与宿主
        // proxy 节点的直连），零记账；容器内部再补 update/mark/partChanged
        legacyContainer().removePart(side, suppressUpdate);
    }

    @Override
    public SelectedPart selectPart(Vec3 pos) {
        return legacyContainer().selectPart(pos);
    }

    @Override
    public boolean isEmpty() {
        return !hasParts();
    }

    @Override
    public Set<LayerFlags> getLayerFlags() {
        return legacyContainer().getLayerFlags();
    }

    @Override
    public boolean hasRedstone(ForgeDirection side) {
        return legacyContainer().hasRedstone(side);
    }

    @Override
    public boolean isInWorld() {
        return worldObj != null && !isInvalid();
    }

    @Override
    public AEColor getColor() {
        return legacyContainer().getColor();
    }

    @Override
    public void clearContainer() {
        // 换新容器（仿 TileCableBus/fmp：旧容器连同部件整体丢弃）
        this.partContainer = new CableBusContainer(this);
    }

    @Override
    public boolean canAddPart(ItemStack is, ForgeDirection side) {
        if (legacyPartsFrozen() || is == null || QuantumNodePartRules.conflicts(is)) return false;
        return legacyContainer().canAddPart(is, side);
    }

    @Override
    public ForgeDirection addPart(ItemStack is, ForgeDirection side, EntityPlayer player) {
        if (!canAddPart(is, side)) return null;
        // 原生容器将侧部件连接到复用宿主 proxy 的中心线缆。
        ForgeDirection placed = legacyContainer().addPart(is, side, player);
        if (placed == null || placed == ForgeDirection.UNKNOWN) {
            return placed;
        }
        // 部件节点 ↔ 宿主 proxy 节点直连（与容器 :230-245 中心↔侧面建连逐行等价）；
        // appeng.me.GridConnection 公开构造器，与 tryConnect 桥接同一套安全/自重/重复校验
        if (worldObj != null && !worldObj.isRemote) {
            IPart part = legacyContainer().getPart(placed);
            if (part != null) {
                IGridNode proxyNode = getProxy().getNode();
                IGridNode partNode = part.getGridNode();
                if (proxyNode != null && partNode != null && findDirectConnection(proxyNode, partNode) == null) {
                    try {
                        connectPartNodes(proxyNode, partNode);
                    } catch (FailedConnection e) {
                        // 建连失败回滚（仿容器 :237-243）：拆掉装入的部件，防止其游离在宿主网络之外
                        legacyContainer().removePart(placed, false);
                        return null;
                    }
                }
            }
        }
        return placed;
    }

    /**
     * 补齐 proxy↔部件连接，包括原位接管已经在世界中的裸部件容器。
     * 原生中心在装入或重载时连线；这里对账未建立的连接：
     * 已存在的边保持原生生命周期；缺边修复共享桥接预算，失败按面指数退避。
     */
    private void rewirePartConnections() {
        if (worldObj == null || worldObj.isRemote || !hasParts()) {
            return;
        }
        IGridNode proxyNode = getProxy().getNode();
        if (proxyNode == null) {
            return;
        }
        long now = worldObj.getTotalWorldTime();
        if (partConnectionRetries == null) partConnectionRetries = new PartConnectionRetry[6];
        int firstSide = partConnectionCursor;
        partConnectionCursor = (partConnectionCursor + 1) % 6;
        for (int offset = 0; offset < 6; offset++) {
            ForgeDirection side = ForgeDirection.VALID_DIRECTIONS[(firstSide + offset) % 6];
            int index = side.ordinal();
            IPart part = legacyContainer().getPart(side);
            if (part == null) {
                partConnectionRetries[index] = null;
                continue;
            }
            PartConnectionRetry retry = partConnectionRetries[index];
            if (retry == null || retry.part != part || retry.core != proxyNode) {
                retry = new PartConnectionRetry(part, proxyNode);
                partConnectionRetries[index] = retry;
            }
            if (now < retry.nextAttempt) continue;
            if (retry.node != null && findDirectConnection(proxyNode, retry.node) != null) {
                retry.connected(now);
                continue;
            }
            if (!reserveConnectionAttempt()) continue;
            IGridNode partNode = part.getGridNode();
            retry.node = partNode;
            if (partNode == null) {
                retry.failed(now);
                continue;
            }
            if (findDirectConnection(proxyNode, partNode) != null) {
                retry.connected(now);
                continue;
            }
            try {
                connectPartNodes(proxyNode, partNode);
                retry.connected(now);
            } catch (FailedConnection e) {
                // A denied face must not repeatedly create/check native grids every tick.
                retry.failed(now);
            }
        }
    }

    protected void connectPartNodes(IGridNode core, IGridNode part) throws FailedConnection {
        new GridConnection(core, part, ForgeDirection.UNKNOWN);
    }

    /**
     * Native discovery can be denied while the saved anchor/security network is still loading. Neither
     * endpoint is required to emit another block update after becoming ready. Retry only these six
     * physical faces, independently of the remote bridge's retry window; never refresh an entire grid.
     */
    private void repairAdjacentConnections() {
        long now = worldObj.getTotalWorldTime();
        if (lastAdjacentMaintenanceTick >= 0 && now >= lastAdjacentMaintenanceTick
            && now - lastAdjacentMaintenanceTick < MAINTENANCE_INTERVAL_TICKS) return;
        lastAdjacentMaintenanceTick = now;
        IGridNode core = getCoreGridNode();
        if (core == null || core.getWorld() != worldObj
            || !core.getGridBlock()
                .isWorldAccessible())
            return;
        if (adjacentConnectionRetries == null) adjacentConnectionRetries = new AdjacentConnectionRetry[6];
        int first = adjacentConnectionCursor;
        adjacentConnectionCursor = (first + 1) % 6;
        for (int offset = 0; offset < 6; offset++) {
            ForgeDirection side = ForgeDirection.VALID_DIRECTIONS[(first + offset) % 6];
            int x = xCoord + side.offsetX, y = yCoord + side.offsetY, z = zCoord + side.offsetZ;
            TileEntity neighbor = worldObj.blockExists(x, y, z) ? worldObj.getTileEntity(x, y, z) : null;
            if (!(neighbor instanceof IGridHost) || neighbor instanceof TileEntityNetworkQuantumNode
                || neighbor.isInvalid()
                || neighbor.getWorldObj() != worldObj) {
                removeStaleAdjacentConnections(core, side, null);
                adjacentConnectionRetries[side.ordinal()] = null;
                continue;
            }
            AdjacentConnectionRetry retry = adjacentConnectionRetries[side.ordinal()];
            if (retry == null || retry.tile != neighbor || retry.core != core) {
                retry = new AdjacentConnectionRetry(neighbor, core);
                adjacentConnectionRetries[side.ordinal()] = retry;
            }
            if (now < retry.nextAttempt) continue;
            IGridNode peer = ((IGridHost) neighbor).getGridNode(side.getOpposite());
            // A host surviving an integrated-server restart must not lend a node from the old World.
            if (peer == null || peer == core || peer.getWorld() != worldObj) {
                removeStaleAdjacentConnections(core, side, null);
                retry.failed(now);
                continue;
            }
            if (retry.node != peer) {
                retry.node = peer;
                retry.backoff = (int) MAINTENANCE_INTERVAL_TICKS;
            }
            // Match GridNode.canConnect on both ends. In particular, a side part/facade may occupy
            // this face, and a colored cable may reject this node even though both are IGridHosts.
            if (!core.getGridBlock()
                .getConnectableSides()
                .contains(side)
                || !peer.getGridBlock()
                    .getConnectableSides()
                    .contains(side.getOpposite())
                || !core.getGridBlock()
                    .getGridColor()
                    .matches(
                        peer.getGridBlock()
                            .getGridColor())) {
                removeStaleAdjacentConnections(core, side, null);
                retry.failed(now);
                continue;
            }
            if (removeStaleAdjacentConnections(core, side, peer) != null) {
                retry.connected(now);
                continue;
            }
            if (!hasConnectionBudget()) continue;
            if (!isNativeConnectionAuthorized(core, peer)) {
                retry.failed(now);
                continue;
            }
            // Authorization may query lazy native hosts. Recheck the loaded tile before mutation.
            if (!worldObj.blockExists(x, y, z) || worldObj.getTileEntity(x, y, z) != neighbor
                || neighbor.isInvalid()
                || peer.getWorld() != worldObj) {
                retry.failed(now);
                continue;
            }
            if (!reserveConnectionAttempt()) continue;
            try {
                connectAdjacentNodes(core, peer, side);
                retry.connected(now);
            } catch (FailedConnection e) {
                // Calling the constructor directly preserves native security without enqueuing
                // FindConnections' destructive MachineSecurityBreak for a transient refusal.
                retry.failed(now);
            }
        }
    }

    protected void connectAdjacentNodes(IGridNode core, IGridNode peer, ForgeDirection side) throws FailedConnection {
        new GridConnection(core, peer, side);
    }

    private static IGridConnection removeStaleAdjacentConnections(IGridNode core, ForgeDirection side, IGridNode peer) {
        List<IGridConnection> stale = null;
        IGridConnection existing = null;
        for (IGridConnection edge : core.getConnections()) {
            if (edge.getDirection(core) != side) continue;
            boolean current = peer != null && edge.getOtherSide(core) == peer
                && QuantumConnectionMembership.contains(peer, edge);
            if (current) existing = edge;
            if (!current) {
                if (stale == null) stale = new ArrayList<>();
                stale.add(edge);
            }
        }
        if (stale != null) for (IGridConnection edge : stale) {
            if (QuantumConnectionMembership.contains(core, edge)) edge.destroy();
        }
        return existing;
    }

    private static final class AdjacentConnectionRetry {

        final TileEntity tile;
        final IGridNode core;
        IGridNode node;
        long nextAttempt;
        int backoff = (int) MAINTENANCE_INTERVAL_TICKS;

        AdjacentConnectionRetry(TileEntity tile, IGridNode core) {
            this.tile = tile;
            this.core = core;
        }

        void failed(long now) {
            nextAttempt = now + backoff;
            backoff = Math.min(MAX_RECONNECT_BACKOFF_TICKS, backoff * 2);
        }

        void connected(long now) {
            nextAttempt = now + MAINTENANCE_INTERVAL_TICKS;
            backoff = (int) MAINTENANCE_INTERVAL_TICKS;
        }
    }

    private static final class PartConnectionRetry {

        final IPart part;
        final IGridNode core;
        IGridNode node;
        long nextAttempt;
        int backoff = (int) MAINTENANCE_INTERVAL_TICKS;

        PartConnectionRetry(IPart part, IGridNode core) {
            this.part = part;
            this.core = core;
        }

        void failed(long now) {
            nextAttempt = now + backoff;
            backoff = Math.min(MAX_RECONNECT_BACKOFF_TICKS, backoff * 2);
        }

        void connected(long now) {
            nextAttempt = now + MAINTENANCE_INTERVAL_TICKS;
            backoff = (int) MAINTENANCE_INTERVAL_TICKS;
        }
    }

    private static int remainingConnectionBudget() {
        long serverTick = MinecraftServer.getServer()
            .getTickCounter();
        if (serverTick != connectBudgetTick) {
            connectBudgetTick = serverTick;
            connectsThisTick = 0;
            coldMemberProofsThisTick = 0;
        }
        return MAX_CONNECTS_PER_TICK - connectsThisTick;
    }

    private static boolean hasConnectionBudget() {
        if (remainingConnectionBudget() == 0) {
            if (DebugTestGate.probesActive()) BusinessDiagnostics.coldConnectionBudget(false);
            PerformanceAudit.recordConnectBudgetDeferred();
            return false;
        }
        return true;
    }

    private static boolean reserveConnectionAttempt() {
        if (!hasConnectionBudget()) return false;
        connectsThisTick++;
        if (DebugTestGate.probesActive()) BusinessDiagnostics.coldConnectionBudget(true);
        return true;
    }

    private void migrateLivePartConflicts() {
        if (!partMigrationPending) return;
        for (ForgeDirection side : ForgeDirection.values()) {
            IPart part = legacyContainer().getPart(side);
            if (part == null || part instanceof QuantumNodeCablePart) continue;
            if (side == ForgeDirection.UNKNOWN || part instanceof PartQuartzFiber) {
                QuantumNodePartMigration.collectDrops(part, recoveredPartDrops);
                legacyContainer().removePart(side, false);
                markDirty();
            }
        }
        partMigrationPending = false;
    }

    private void flushRecoveredPartDrops() {
        if (recoveredPartDrops.isEmpty()) return;
        Platform.spawnDrops(worldObj, xCoord, yCoord, zCoord, recoveredPartDrops);
        recoveredPartDrops.clear();
        markDirty();
    }

    /** Includes pending migration resources when destruction precedes the first server tick. */
    public void collectRecoveredPartDrops(List<ItemStack> drops) {
        if (legacyLoadData != null && !hasRestoredLegacyParts() && !legacyRemovalProcessed) {
            legacyRemovalProcessed = true;
            QuantumNodePartMigration.collectLegacyDrops(legacyLoadData.getCompoundTag(NBT_PART_CONTAINER), drops);
        }
        for (ItemStack stack : recoveredPartDrops) drops.add(stack.copy());
        recoveredPartDrops.clear();
    }

    // ==================== AE2 网络节点生命周期（仿 TileEntityNetworkInfoPanel） ====================

    @Override
    public void validate() {
        super.validate();
        if (gridProxy != null) {
            gridProxy.validate();
        }
    }

    @Override
    public void invalidate() {
        clearPendingNativeSides();
        QuantumNetworkColorSync.untrack(this);
        colorTracked = false;
        // 先隔离远端网络，再销毁本地部件，避免部件拆除反复扰动远端网格。
        destroyBridgeConnection();
        if (partContainer != null) partContainer.removeFromWorld();
        super.invalidate();
        if (gridProxy != null) {
            gridProxy.invalidate();
        }
        // 防御性重置：同一 TE 实例被 re-validate 时可重新走 onReady 重建节点
        this.aeProxyReady = false;
    }

    @Override
    public void onChunkUnload() {
        clearPendingNativeSides();
        QuantumNetworkColorSync.untrack(this);
        colorTracked = false;
        // 同 invalidate：先隔离远端，再拆部件，最后走 proxy 生命周期。
        destroyBridgeConnection();
        if (partContainer != null) partContainer.removeFromWorld();
        super.onChunkUnload();
        if (gridProxy != null) {
            gridProxy.onChunkUnload();
        }
        this.aeProxyReady = false;
    }

    @Override
    public void updateEntity() {
        super.updateEntity();
        if (worldObj == null || worldObj.isRemote) {
            return;
        }
        if (queueLegacyMigration()) return;
        boolean restored = hasRestoredLegacyParts();
        if (!restored) {
            if (legacyLoadData == null) migrateLivePartConflicts();
            flushRecoveredPartDrops();
        }
        // v1.6.2 修复：无锚点节点（未经量子终端放置，如创造模式直接放置的空白节点）无效——
        // 不初始化 AE proxy（不创建 GridNode、不耗电、不接受邻居连接），恒离线 NO_ANCHOR。
        // 空白节点一旦经终端放置写入锚点（setAnchor），本判定自动解除，proxy 走正常就绪流程。
        if (!hasAnchor()) {
            this.offlineReason = OfflineReason.NO_ANCHOR;
            syncLinkedStateIfChanged(false);
            return;
        }
        // v1.6.19：性能审计——本节点单 tick 耗时采样起点（开关关闭时零开销）
        long auditT0 = PerformanceAudit.start();
        // ===== proxy 就绪流程（照样板：暂存 NBT 重放 → onReady 一次性调用） =====
        if (!colorTracked) {
            QuantumNetworkColorSync.track(this);
            colorTracked = true;
        }
        if (worldObj.getTotalWorldTime() % 20 == 0 && DimensionManager.getWorld(anchorDim) != null) {
            setColorIndex(QuantumNetworkColor.resolve(anchorDim, anchorX, anchorY, anchorZ));
        }
        if (pendingProxyNBT != null) {
            getProxy().readFromNBT(pendingProxyNBT);
            pendingProxyNBT = null;
        }
        CableBusContainer container = legacyContainer();
        boolean proxyWasReady = aeProxyReady;
        if (!aeProxyReady) {
            // The first AE discovery must already exclude faces occupied by the restored parts.
            if (restored) container.updateConnections();
            getProxy().onReady();
            aeProxyReady = true;
        }
        // v1.8.5：部件容器入世（仿 TileCableBus.onReady→cb.addToWorld）：为每个部件
        // setPartHostInfo + addToWorld（创建部件 GridNode）；幂等（inWorld 时早退）。
        // 空白节点（无锚点）在上方早退，部件保持惰性——锚点写入后自动激活。
        boolean partsReady = container.isInWorld();
        if (!partsReady) container.addToWorld();
        if (!partsReady || !proxyWasReady) container.updateConnections();
        // Restored parts use native placement and the one-shot discovery after an authorized uplink.
        if (!restored) {
            rewirePartConnections();
            repairAdjacentConnections();
        }
        maintainWireless(worldObj.getTotalWorldTime(), auditT0);
    }

    private void maintainWireless(long tick, long auditT0) {
        boolean linkedNow = isLinked();
        syncLinkedStateIfChanged(linkedNow);
        if (this.lastMaintenanceTick < 0L) {
            int phase = 1 + (int) (Math.abs(xCoord * 31L + yCoord * 7L + zCoord * 13L) % MAINTENANCE_INTERVAL_TICKS);
            this.lastMaintenanceTick = tick - MAINTENANCE_INTERVAL_TICKS + phase;
        }
        boolean firstColdMaintenance = firstColdMaintenancePending;
        firstColdMaintenancePending = false;
        if (this != servicingBridge && tick - this.lastMaintenanceTick < this.reconnectBackoff) {
            // Try once after AE's first callback, even if the anchor loaded after this center.
            if (firstColdMaintenance && FIRST_COLD_JOINS.size() < MAX_CONNECTS_PER_TICK
                && DimensionManager.getWorld(anchorDim) != null) FIRST_COLD_JOINS.add(this);
            // v1.6.19：性能审计——非维护窗口 tick 也结算本 tick 耗时（isLinked 判活等）
            PerformanceAudit.record(auditT0);
            return;
        }
        if (!FIRST_COLD_JOINS.isEmpty()) FIRST_COLD_JOINS.remove(this);
        this.lastMaintenanceTick = tick;
        // Explicit migrations push loaded nodes immediately; unloaded nodes replay on their ordinary maintenance.
        applyPendingMigrations(QuantumMigrationJournal.get(worldObj));
        if (maintainSharedCold()) {
            PerformanceAudit.record(auditT0);
            return;
        }
        if (!normalizeCanonicalAnchor()) {
            if (sharedBranch == null) destroyBridgeConnection();
            else sharedBranch.dropUplink();
            failReconnect(OfflineReason.ANCHOR_NOT_QUANTIZED);
            syncLinkedStateIfChanged(false);
            PerformanceAudit.record(auditT0);
            return;
        }
        maintainConnection();
        PerformanceAudit.record(auditT0);
    }

    private boolean queueLegacyMigration() {
        if (legacyMigration == LegacyMigration.QUEUED || legacyMigration == LegacyMigration.PRESERVED) return true;
        if (hasRestoredLegacyParts()) return false;
        if (!isLegacyHost(worldObj)) return legacyLoadData != null;
        legacyMigration = LegacyMigration.QUEUED;
        // AE runs this once before the world's tile updates.
        TickHandler.INSTANCE.addCallable(worldObj, world -> {
            if (legacyMigration == LegacyMigration.QUEUED) {
                if (isLegacyHost(world)) migrateLegacyBlock();
                else legacyMigration = LegacyMigration.PENDING;
            }
            return null;
        });
        return true;
    }

    private boolean isLegacyHost(World world) {
        return !isInvalid() && world == worldObj
            && BlockRegistrar.networkQuantumNode != null
            && world.blockExists(xCoord, yCoord, zCoord)
            && world.getBlock(xCoord, yCoord, zCoord) == BlockRegistrar.networkQuantumNode
            && world.getTileEntity(xCoord, yCoord, zCoord) == this;
    }

    private void migrateLegacyBlock() {
        try {
            NBTTagCompound saved = legacyLoadData;
            if (saved == null) {
                saved = new NBTTagCompound();
                writeToNBT(saved);
            }
            QuantumLegacyNodeMigration.Result result = QuantumLegacyNodeMigration.migrate(this, saved);
            if (result == QuantumLegacyNodeMigration.Result.RESTORED_LEGACY) {
                legacyMigration = LegacyMigration.RESTORED;
                markForSave();
                markForUpdate();
            } else {
                legacyMigration = LegacyMigration.PRESERVED;
                if (result == QuantumLegacyNodeMigration.Result.HOST_CHANGED) {
                    GTSimpleWirelessNetwork.LOG.warn(
                        "Legacy quantum node changed during preparation in dimension {} at {},{},{}",
                        worldObj.provider.dimensionId,
                        xCoord,
                        yCoord,
                        zCoord);
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            if (!hasRestoredLegacyParts()) legacyMigration = LegacyMigration.PRESERVED;
            offlineReason = OfflineReason.NETWORK_NOT_READY;
            GTSimpleWirelessNetwork.LOG.warn(
                "Legacy quantum node migration failed in dimension {} at {},{},{}",
                worldObj.provider.dimensionId,
                xCoord,
                yCoord,
                zCoord,
                failure);
        }
    }

    /** Suppress old-host drops only for the transaction's own block replacement. */
    public boolean replaceLegacyBlockForMigration(Block replacement) {
        legacyMigrationInProgress = true;
        try {
            return worldObj.setBlock(xCoord, yCoord, zCoord, replacement, 0, 2);
        } finally {
            legacyMigrationInProgress = false;
        }
    }

    public boolean isLegacyMigrationInProgress() {
        return legacyMigrationInProgress;
    }

    public boolean canRemoveLegacyCore() {
        return legacyLoadData == null || !legacyLoadData.hasKey(NBT_PART_CONTAINER);
    }

    public boolean legacyPartsFrozen() {
        return legacyLoadData != null && !hasRestoredLegacyParts();
    }

    // ==================== 桥接逻辑（仅服务端） ====================

    /**
     * 连接维护主循环（每 20 tick 一次）。
     * <ol>
     * <li>连接存活、锚点未改指且锚点仍量子化 → 跳过；</li>
     * <li>连接在但锚点已改指 / 锚点已取消量子化（v1.6.1 问题 5）→ 销毁旧连接后重建（重建时按规则离线）；</li>
     * <li>无连接 → 按 D6/D7 规则尝试建连，失败记录离线原因待下轮重试。</li>
     * <li>节点与锚点区块由外部区块加载器自然加载；区块加载后本循环负责自动恢复连接。</li>
     * </ol>
     */
    private void maintainConnection() {
        // v1.6.19：性能审计——连接维护计数
        PerformanceAudit.recordQuantumMaintenance();
        // Native directional edges and side-part changes already request a host update.
        // Only the legacy block needs to detect changes between these native callbacks.
        if (nativePart == null) syncSidesIfChanged(computeConnectedSidesMask());
        if (sharedBranch != null) {
            if (!sharedBranch.live()) {
                destroyBridgeConnection();
            } else if (isLinked() && isAnchorStillQuantized()) {
                IGridNode target = sharedBranch.target();
                if (target == null) {
                    sharedBranch.dropUplink();
                    tryConnect();
                    return;
                }
                QuantumSecurityFailure authorization = sharedBridgeAuthorization(getCoreGridNode(), target);
                if (authorization == QuantumSecurityFailure.NONE) {
                    if (coldReceipt == 0 && getCoreGridNode() instanceof GridNode
                        && ((GridNode) getCoreGridNode()).getLastSecurityKey() != -1)
                        rememberSharedColdAdmission(getCoreGridNode(), target);
                    offlineReason = OfflineReason.NONE;
                    securityFailure = QuantumSecurityFailure.NONE;
                    reconnectBackoff = (int) MAINTENANCE_INTERVAL_TICKS;
                    checkNetworkOverload();
                } else if (authorization == QuantumSecurityFailure.BUILD_REQUIRED
                    || authorization == QuantumSecurityFailure.ACTOR_UNKNOWN) sharedBridgeWithdraw(authorization);
                else {
                    sharedBranch.dropUplink();
                    securityFailure = authorization;
                    failReconnect(OfflineReason.NO_PERMISSION);
                }
                return;
            } else if (!isAnchorStillQuantized()) {
                sharedBranch.dropUplink();
            }
            tryConnect();
            return;
        }
        IGridConnection checkedConnection = null;
        IGridNode checkedCore = null, checkedPeer = null;
        IGrid checkedCoreGrid = null, checkedPeerGrid = null;
        int checkedDim = 0, checkedX = 0, checkedY = 0, checkedZ = 0;
        String checkedGeneration = "";
        WorldServer checkedAnchorWorld = null;
        if (connection != null && isLinked() && !hasUnchangedBridgeOverride()) {
            checkedDim = anchorDim;
            checkedX = anchorX;
            checkedY = anchorY;
            checkedZ = anchorZ;
            checkedGeneration = getAnchorGeneration();
            checkedAnchorWorld = DimensionManager.getWorld(checkedDim);
            checkedConnection = connection;
            checkedCore = getCoreGridNode();
            checkedPeer = checkedConnection.getOtherSide(checkedCore);
            checkedCoreGrid = checkedCore == null ? null : checkedCore.getGrid();
            checkedPeerGrid = checkedPeer == null ? null : checkedPeer.getGrid();
            if (!isNativeConnectionAuthorized(checkedCore, checkedPeer)) {
                QuantumSecurityFailure denied = checkedSecurityFailure;
                destroyBridgeConnection();
                securityFailure = denied;
                failReconnect(OfflineReason.NO_PERMISSION);
                return;
            }
        }
        // v1.6.8：网络过载检查（仅桥接存活时执行，避免离线节点重复触发）
        if (this.connection != null && isLinked()) {
            checkNetworkOverload();
            // 检查后如果爆炸已触发，connection 会被同步销毁，直接返回
            if (this.connection == null || !isLinked()) {
                return;
            }
        }
        // ===== 原有逻辑保持不变 =====
        if (this.connection != null) {
            // Reuse only this callback's earlier check, after ruling out overload/lifecycle/retarget changes.
            boolean unchangedAuthorization = checkedConnection == connection && checkedCore != null
                && checkedPeer != null
                && checkedCore == getCoreGridNode()
                && checkedPeer == connection.getOtherSide(checkedCore)
                && checkedCoreGrid == checkedCore.getGrid()
                && checkedPeerGrid == checkedPeer.getGrid()
                && checkedDim == anchorDim
                && checkedX == anchorX
                && checkedY == anchorY
                && checkedZ == anchorZ
                && checkedGeneration.equals(getAnchorGeneration())
                && checkedAnchorWorld == DimensionManager.getWorld(anchorDim);
            if (isLinked() && isAnchorSnapshotMatched()
                && isAnchorStillQuantized()
                && (hasUnchangedBridgeOverride() || unchangedAuthorization
                    || isNativeConnectionAuthorized(getCoreGridNode(), connection.getOtherSide(getCoreGridNode())))) {
                return;
            }
            // 连接已死（对端销毁/本节点重建）或锚点改指或锚点已取消量子化：清理后走重建
            destroyBridgeConnection();
        }
        tryConnect();
    }

    private boolean hasUnchangedBridgeOverride() {
        if (bridgeTargetNode == null || !isAnchorSnapshotMatched() || !isAnchorStillQuantized()) return false;
        WorldServer anchorWorld = DimensionManager.getWorld(anchorDim);
        if (anchorWorld == null || !anchorWorld.blockExists(anchorX, anchorY, anchorZ)) return false;
        TileEntity controller = anchorWorld.getTileEntity(anchorX, anchorY, anchorZ);
        return controller instanceof TileController && !controller.isInvalid()
            && bridgeTargetNode.getMachine() == controller
            && QuantumConnectionSecurity.hasUnchangedOverride(connection, anchorConnection);
    }

    // ==================== v1.6.8：网络过载爆炸 + 95% 预警 ====================

    /**
     * v1.6.8：网络过载检查。
     * <p>
     * 每 20t 在 maintainConnection 顶部执行：
     * <ol>
     * <li>获取锚点控制器 grid</li>
     * <li>计算 totalChannels（floodControllers + computeTotalChannels）</li>
     * <li>计算全局 usedChannels（经 QuantumNetworkStatsCache 100t 主线程统计快照取，
     * 快照内部按全网量子节点连接 max 求和内联自算）</li>
     * <li>used > total → 启动 3 分钟爆炸倒计时并公告；剩余 2/1 分钟、10 秒处各再公告一次；
     * 期间频道恢复即取消倒计时并公告；到期仍超限才 explodeControllers（整个控制器结构 TNT 级爆炸）</li>
     * <li>used >= 95% * total 且本节点频道增长 → warnPlacer（向放置者发聊天警告）</li>
     * </ol>
     */
    private void checkNetworkOverload() {
        // v1.6.19：性能审计——过载检查计数
        PerformanceAudit.recordQuantumOverloadCheck();
        // AE2 Channels=false already removes the native channel limit. Skip this
        // mod's independent budget, warning, and overflow explosion checks too.
        if (QuantumControllerRegistry.isChannelsInfinite()) {
            return;
        }
        // v1.6.10：取锚点维度 world（跨维度桥接时 worldObj 是节点维度，锚点控制器在 anchorWorld）
        WorldServer anchorWorld = DimensionManager.getWorld(this.anchorDim);
        if (anchorWorld == null) {
            return;
        }
        // An outstanding maintenance callback must not load the controller's retiring chunk.
        TileEntity anchorTE = QuantumSharedColdAdmission
            .loadedTile(anchorWorld, this.anchorX, this.anchorY, this.anchorZ);
        if (!(anchorTE instanceof TileController) || anchorTE.isInvalid()) {
            return;
        }
        // 2. 经接口获取 grid（编译坑规避：源表达式静态类型为 TileEntity）
        AENetworkProxy anchorProxy = ((IGridProxyable) anchorTE).getProxy();
        if (anchorProxy == null || !anchorProxy.isReady()) {
            return;
        }
        final IGrid grid;
        try {
            grid = anchorProxy.getGrid();
        } catch (GridAccessException e) {
            return;
        }
        // v1.6.20：复用节点常驻 AnchorKey（锚点改指/首次使用时按四字段重建），
        // 避免每 20t 每次检查向统计缓存与倒计时各分配一个新键
        AnchorKey key = this.anchorKey;
        if (key == null || key.getDimension() != this.anchorDim
            || key.getX() != this.anchorX
            || key.getY() != this.anchorY
            || key.getZ() != this.anchorZ) {
            key = this.anchorKey = new AnchorKey(this.anchorDim, this.anchorX, this.anchorY, this.anchorZ);
        }
        // 3-4. 复用同一锚点的 100 tick 主线程统计快照，避免每个节点重复洪泛和遍历全网节点。
        QuantumNetworkStatsCache.Snapshot stats = QuantumNetworkStatsCache.getOrCompute(key, anchorWorld, grid);
        if (stats == null) {
            return;
        }
        int total = stats.totalChannels;
        int used = stats.usedChannels;
        // 5. 计算本节点 max usedChannels
        IGridNode myNode = getProxy().getNode();
        if (myNode == null) {
            return;
        }
        int nodeUsed = 0;
        // v1.6.23：性能审计——AE2 网格查询切片计时（getConnections/getUsedChannels）
        long aeT0 = PerformanceAudit.startSlice();
        try {
            for (IGridConnection c : myNode.getConnections()) {
                nodeUsed = Math.max(nodeUsed, c.getUsedChannels());
            }
        } finally {
            PerformanceAudit.endSlice(PerformanceAudit.SLICE_AE2_GRID_QUERY, aeT0);
        }
        // 6. 超限倒计时判定（v1.6.19：不再立即爆炸，先 3 分钟倒计时，期间恢复即取消）
        QuantumOverloadCountdown.Result countdown = QuantumOverloadCountdown
            .check(key, anchorWorld.getTotalWorldTime(), used > total);
        switch (countdown) {
            case EXPLODE:
                explodeControllers(stats.getStructure());
                return;
            case STARTED:
                messagePlacer(
                    "gtswn.chat.quantum.overload_warning",
                    StatCollector.translateToLocal("gtswn.chat.quantum.duration.3min"));
                break;
            case ANNOUNCE_2MIN:
                messagePlacer(
                    "gtswn.chat.quantum.overload_warning",
                    StatCollector.translateToLocal("gtswn.chat.quantum.duration.2min"));
                break;
            case ANNOUNCE_1MIN:
                messagePlacer(
                    "gtswn.chat.quantum.overload_warning",
                    StatCollector.translateToLocal("gtswn.chat.quantum.duration.1min"));
                break;
            case ANNOUNCE_10S:
                messagePlacer(
                    "gtswn.chat.quantum.overload_warning",
                    StatCollector.translateToLocal("gtswn.chat.quantum.duration.10s"));
                break;
            case CANCELLED:
                messagePlacer("gtswn.chat.quantum.overload_cancelled");
                break;
            default:
                break;
        }
        // 7. 95% 预警判定（本节点频道增长 + 全局达 95% + 未过载）
        if (nodeUsed > this.lastNodeUsedChannels && used * 100 >= total * 95 && used < total) {
            warnPlacer(used, total);
        }
        // 8. 更新本节点上次值
        this.lastNodeUsedChannels = nodeUsed;
    }

    /**
     * v1.6.8：网络过载爆炸——销毁整个控制器结构 + TNT 级爆炸。
     * <p>
     * v1.6.19 起仅在超限倒计时到期仍超限时触发（不再立即爆炸）。
     * 先 setBlockToAir 全部控制器（同步销毁所有量子节点连接，去重后续节点爆炸检测），
     * 再在锚点位置 createExplosion 制造 TNT 级爆炸效果（威力 4.0，破坏方块+伤害实体）。
     *
     * @param structure floodControllers 返回的整结构坐标集
     */
    private void explodeControllers(Set<Long> structure) {
        // v1.6.10：取锚点维度 world（跨维度桥接时爆炸须发生在锚点维度，而非节点维度）
        WorldServer anchorWorld = DimensionManager.getWorld(this.anchorDim);
        if (anchorWorld == null) {
            return;
        }
        // 1. 销毁所有控制器方块（setBlockToAir 触发 TileController.invalidate → GridNode.destroy
        // → 所有量子节点 connection 同步销毁，后续节点 isLinked() 返回 false 跳过爆炸）
        for (long packed : structure) {
            int cx = QuantumControllerRegistry.unpackX(packed);
            int cy = QuantumControllerRegistry.unpackY(packed);
            int cz = QuantumControllerRegistry.unpackZ(packed);
            anchorWorld.setBlockToAir(cx, cy, cz);
        }
        // 2. 锚点位置 TNT 级爆炸（威力 4.0，smoking=true 破坏周围方块）
        anchorWorld.createExplosion(null, this.anchorX + 0.5D, this.anchorY + 0.5D, this.anchorZ + 0.5D, 4.0F, true);
    }

    /**
     * v1.6.8：95% 预警——向本节点放置者发送聊天警告（委托给 {@link #messagePlacer}）。
     *
     * @param used  当前已用频道
     * @param total 总频道上限
     */
    private void warnPlacer(int used, int total) {
        messagePlacer("gtswn.chat.quantum.warning_95", used, total);
    }

    /**
     * v1.6.19：向本节点放置者发送聊天消息。
     * <p>
     * 通过 GridNode.getPlayerID() 反查在线玩家（WorldData.instance().playerData().getPlayerFromID）。
     * 玩家离线时返回 null，消息静默跳过（符合"仅放置者"语义）。
     * args 为空时用 {@link StatCollector#translateToLocal}，非空时用
     * {@link StatCollector#translateToLocalFormatted}。
     *
     * @param key  语言键
     * @param args 格式化参数（可为空）
     */
    private void messagePlacer(String key, Object... args) {
        IGridNode myNode = getProxy().getNode();
        if (myNode == null) {
            return;
        }
        int playerID = myNode.getPlayerID();
        if (playerID < 0) {
            return;
        }
        EntityPlayer placer = WorldData.instance()
            .playerData()
            .getPlayerFromID(playerID);
        if (placer == null) {
            return;
        }
        String msg = args.length == 0 ? StatCollector.translateToLocal(key)
            : StatCollector.translateToLocalFormatted(key, args);
        placer.addChatMessage(new ChatComponentText(msg));
    }

    /** 锚点控制器当前是否仍处于量子化状态（v1.6.10 跨维度：取锚点维度 world 查询注册表） */
    private boolean isAnchorStillQuantized() {
        WorldServer anchorWorld = DimensionManager.getWorld(this.anchorDim);
        if (anchorWorld == null) {
            return false;
        }
        return QuantumControllerRegistry.get(anchorWorld)
            .isQuantized(this.anchorX, this.anchorY, this.anchorZ);
    }

    /** 记录失败原因并指数增加重连退避窗口。 */
    private void failReconnect(OfflineReason reason) {
        this.offlineReason = reason;
        this.reconnectBackoff = Math.min(this.reconnectBackoff * 2, MAX_RECONNECT_BACKOFF_TICKS);
        if (DebugTestGate.probesActive())
            BusinessDiagnostics.at(this, Type.QUANTUM_NODE_REJECT, "reason=" + reason.name());
    }

    /** 尝试向锚点控制器建立桥接连接，失败时记录离线原因 */
    private void tryConnect() {
        tryConnect(false);
    }

    private void tryConnect(boolean firstColdJoin) {
        QuantumSecurityFailure previousDenial = checkedSecurityFailure;
        if (!firstColdJoin) {
            checkedSecurityFailure = QuantumSecurityFailure.NONE;
            PerformanceAudit.recordQuantumTryConnect();
        }
        // 无锚点：未经量子终端放置的节点（如创造模式直接放置）恒离线
        if (!hasAnchor()) {
            if (!firstColdJoin) failReconnect(OfflineReason.NO_ANCHOR);
            return;
        }
        WorldServer anchorWorld = DimensionManager.getWorld(this.anchorDim);
        if (anchorWorld == null) {
            if (!firstColdJoin) failReconnect(OfflineReason.ANCHOR_UNREACHABLE);
            return;
        }
        TileEntity coldAnchor = null;
        if (firstColdJoin) {
            // Ordinary maintenance applies pending binding changes before trying the anchor.
            if (lastAppliedMigration < QuantumMigrationJournal.get(worldObj)
                .currentSequence()) return;
            coldAnchor = QuantumSharedColdAdmission.loadedTile(anchorWorld, anchorX, anchorY, anchorZ);
            if (coldAnchor == null || !QuantumControllerRegistry.get(anchorWorld)
                .isStoredCanonical(QuantumControllerRegistry.pack(anchorX, anchorY, anchorZ), anchorGeneration)) return;
        }
        // AnchorReachability is also used by terminal assembly. Its chunk check never requests a load.
        AnchorReachability.Result reach = AnchorReachability
            .resolve(anchorWorld, this.anchorX, this.anchorY, this.anchorZ, true, true);
        OfflineReason unreachable = switch (reach.status) {
            case NOT_QUANTIZED -> OfflineReason.ANCHOR_NOT_QUANTIZED;
            case CHUNK_UNLOADED, NOT_CONTROLLER -> OfflineReason.ANCHOR_UNREACHABLE;
            case PROXY_NOT_READY -> OfflineReason.NETWORK_NOT_READY;
            case OK -> OfflineReason.NONE;
        };
        if (unreachable != OfflineReason.NONE) {
            if (!firstColdJoin) failReconnect(unreachable);
            return;
        }
        if (firstColdJoin && (coldAnchor != reach.anchorTE || !QuantumControllerRegistry.get(anchorWorld)
            .ownsController(reach.anchorTE))) return;
        // Keep the TileEntity source type to avoid resolving optional interfaces on TileController.
        AENetworkProxy anchorProxy = ((IGridProxyable) reach.anchorTE).getProxy();
        IGridNode anchorNode = anchorProxy.getNode();
        if (anchorNode == null || anchorNode.getWorld() != anchorWorld || anchorNode.getMachine() != reach.anchorTE) {
            if (!firstColdJoin) failReconnect(OfflineReason.NETWORK_NOT_READY);
            return;
        }
        IGridNode myNode = getProxy().getNode();
        if (myNode == null || myNode.getWorld() != worldObj || myNode.getMachine() != nativeMachine()) {
            if (!firstColdJoin) failReconnect(OfflineReason.NETWORK_NOT_READY);
            return;
        }
        long nowTick = worldObj.getTotalWorldTime();
        if (firstColdJoin) {
            // Authorization itself is bounded during a cold start. Its successful bridge uses the same slot.
            if (myNode.getGrid() == null || anchorNode.getGrid() == null || !reserveConnectionAttempt()) return;
            checkedSecurityFailure = QuantumSecurityFailure.NONE;
            PerformanceAudit.recordQuantumTryConnect();
        } else if ((nativePart != null && this != servicingBridge && !DEFERRED_BRIDGES.isEmpty())
            || !hasConnectionBudget()) {
                deferBridgeAttempt(nowTick);
                return;
            }
        boolean authorized = isNativeConnectionAuthorized(myNode, anchorNode);
        if (firstColdJoin) {
            // An early refusal can clear by the normal phased callback, so keep its original retry window.
            if (authorized && connectShared(myNode, anchorNode, true)) lastMaintenanceTick = nowTick;
            else checkedSecurityFailure = previousDenial;
            return;
        }
        if (!authorized) {
            QuantumSecurityFailure denial = checkedSecurityFailure;
            if (sharedBranch != null
                && (denial == QuantumSecurityFailure.BUILD_REQUIRED || denial == QuantumSecurityFailure.ACTOR_UNKNOWN))
                sharedBridgeWithdraw(denial);
            securityFailure = denial;
            failReconnect(OfflineReason.NO_PERMISSION);
            return;
        }
        if (!reserveConnectionAttempt()) {
            deferBridgeAttempt(nowTick);
            return;
        }
        if (nativePart != null) {
            connectShared(myNode, anchorNode, false);
            return;
        }
        boolean connected = false;
        try {
            // 已核实：createGridConnection 不校验方向位/邻接，仅查自重/安全/重复
            // （appeng/core/Api.java:109 → GridConnection.java:204-246）
            // v1.6.23：性能审计——AE2 建连切片计时（AE2 全网重路由成本归入 ae2.connect）
            long aeT0 = PerformanceAudit.startSlice();
            try {
                this.connection = findDirectConnection(myNode, anchorNode);
                if (this.connection == null) {
                    QuantumNodeBridgeRelay relay = new QuantumNodeBridgeRelay(
                        this,
                        new DimensionalCoord(reach.anchorTE));
                    bridgeRelayNode = AEApi.instance()
                        .createGridNode(relay);
                    relay.attach(bridgeRelayNode);
                    bridgeRelayNode.setPlayerID(myNode.getPlayerID());
                    bridgeRelayNode.updateState();
                    bridgeTargetNode = anchorNode;
                    // Joining the controller first ensures the native security check uses the
                    // node's actor on either side of a reloaded security-provider network.
                    anchorConnection = AEApi.instance()
                        .createGridConnection(bridgeRelayNode, anchorNode);
                    this.connection = AEApi.instance()
                        .createGridConnection(myNode, bridgeRelayNode);
                }
            } finally {
                PerformanceAudit.endSlice(PerformanceAudit.SLICE_AE2_CONNECT, aeT0);
            }
            snapshotAnchor();
            this.offlineReason = OfflineReason.NONE;
            this.securityFailure = QuantumSecurityFailure.NONE;
            this.reconnectBackoff = (int) MAINTENANCE_INTERVAL_TICKS;
            // v1.6.19：性能审计——建连成功计数
            PerformanceAudit.recordQuantumBridgeSuccess();
            connected = true;
        } catch (SecurityConnectionException e) {
            securityFailure = checkedSecurityFailure;
            // §9 风险行：网络有安全终端且放置者无权限（放置者 ≠ 网络 owner）
            failReconnect(OfflineReason.NO_PERMISSION);
        } catch (ExistingConnectionException e) {
            // 两节点间已存在直连（如玩家另拉了线缆/石英纤维以外的部件直接贴上）：
            // 桥接冗余但目标已达成——收养既有直连视为在线，保证 isLinked() 语义正确
            long aeT0 = PerformanceAudit.startSlice();
            try {
                this.connection = findDirectConnection(myNode, anchorNode);
            } finally {
                PerformanceAudit.endSlice(PerformanceAudit.SLICE_AE2_CONNECT, aeT0);
            }
            if (this.connection != null) {
                snapshotAnchor();
                this.offlineReason = OfflineReason.NONE;
                this.securityFailure = QuantumSecurityFailure.NONE;
                this.reconnectBackoff = (int) MAINTENANCE_INTERVAL_TICKS;
                // v1.6.19：性能审计——收养既有直连成功计数
                PerformanceAudit.recordQuantumBridgeSuccess();
                connected = true;
            } else {
                failReconnect(OfflineReason.NETWORK_NOT_READY);
            }
        } catch (FailedConnection e) {
            // 其余建连失败（FailedConnection 剩余子类如 NullNodeConnectionException）：瞬时处理，下轮重试
            failReconnect(OfflineReason.NETWORK_NOT_READY);
        } finally {
            if (!connected) destroyBridgeConnection();
        }
        if (connected) {
            if (nativePart != null || hasRestoredLegacyParts()) rediscoverNativeNeighbors(myNode, connection);
            if (DebugTestGate.probesActive()) BusinessDiagnostics.at(this, Type.QUANTUM_NODE_CONNECT, "");
        }
    }

    private boolean connectShared(IGridNode center, IGridNode target, boolean firstColdJoin) {
        long audit = PerformanceAudit.startSlice();
        try {
            // Existing physical edges remain vanilla connections. The owned branch is a different exact edge.
            sharedBranch = QuantumSharedBridgeHub.join(this, center, target);
            connection = sharedBranch.edge();
            persistedColdBinding = true;
            setSharedColdPending(false);
            if (coldReceipt == 0 && center instanceof GridNode && ((GridNode) center).getLastSecurityKey() != -1)
                rememberSharedColdAdmission(center, target);
            snapshotAnchor();
            offlineReason = OfflineReason.NONE;
            securityFailure = QuantumSecurityFailure.NONE;
            reconnectBackoff = (int) MAINTENANCE_INTERVAL_TICKS;
            PerformanceAudit.recordQuantumBridgeSuccess();
            rediscoverNativeNeighbors(center, connection);
            if (DebugTestGate.probesActive()) BusinessDiagnostics.at(this, Type.QUANTUM_NODE_CONNECT, "");
            return true;
        } catch (SecurityConnectionException failure) {
            if (!firstColdJoin) {
                securityFailure = checkedSecurityFailure == QuantumSecurityFailure.NONE
                    ? QuantumSecurityFailure.TOPOLOGY_DISCONNECTED
                    : checkedSecurityFailure;
                failReconnect(OfflineReason.NO_PERMISSION);
            }
        } catch (FailedConnection failure) {
            if (!firstColdJoin) failReconnect(OfflineReason.NETWORK_NOT_READY);
        } finally {
            PerformanceAudit.endSlice(PerformanceAudit.SLICE_AE2_CONNECT, audit);
        }
        return false;
    }

    private void deferBridgeAttempt(long nowTick) {
        if (nativePart != null) enqueueDeferredBridge();
        else lastMaintenanceTick = nowTick - reconnectBackoff + 1;
    }

    private void enqueueDeferredBridge() {
        FIRST_COLD_JOINS.remove(this);
        DEFERRED_COLD_MEMBER_PROOFS.remove(this);
        if (worldObj != null && !QuantumTileLifecycle.isWorldUnloading(worldObj)) DEFERRED_BRIDGES.add(this);
    }

    private void cancelDeferredBridge() {
        firstColdMaintenancePending = false;
        DEFERRED_BRIDGES.remove(this);
        DEFERRED_COLD_MEMBER_PROOFS.remove(this);
        FIRST_COLD_JOINS.remove(this);
    }

    private void rediscoverNativeNeighbors(IGridNode center, IGridConnection bridge) {
        // During chunk load the secured anchor can be unavailable to AE's first discovery pass.
        // After authorization and the grid merge, let AE retry once with its normal side and security rules.
        queueNativeConnectionRecovery(center, bridge, true);
    }

    public void restoreSidesAfterSharedUplink(IGridNode center, IGridConnection bridge) {
        if (hasPendingNativeSides()) queueNativeConnectionRecovery(center, bridge, false);
    }

    private void queueNativeConnectionRecovery(IGridNode center, IGridConnection bridge, boolean discoverNeighbors) {
        World scheduledWorld = worldObj;
        if (scheduledWorld == null || QuantumTileLifecycle.isWorldUnloading(scheduledWorld)) return;
        TickHandler.INSTANCE.addCallable(scheduledWorld, world -> {
            if (canRecoverNativeConnections(world, center, bridge)) {
                restorePendingNativeSides(center);
                if (discoverNeighbors && canRecoverNativeConnections(world, center, bridge)) center.updateState();
            }
            return null;
        });
    }

    private boolean canRecoverNativeConnections(World world, IGridNode center, IGridConnection bridge) {
        return world == worldObj && connection == bridge
            && canMaintainNativePart()
            && center == getCoreGridNode()
            && isLinked()
            && (hasRestoredLegacyParts() ? isLegacyHost(world)
                : world.blockExists(xCoord, yCoord, zCoord)
                    && world.getTileEntity(xCoord, yCoord, zCoord) == nativeHost);
    }

    private IGridHost nativeMachine() {
        return nativePart == null ? this : nativePart;
    }

    /**
     * 显式销毁桥接连接（invalidate/onChunkUnload/锚点改指时调用）。
     * 对端可能已经销毁连接；仅仍存在于任一端连接集合的边需要执行原生 destroy。
     * 活连接销毁异常保留引用并向上传递，避免把未拆完的连接误记为已移除。
     */
    private void destroyBridgeConnection() {
        if (sharedBranch != null) {
            if (!sharedBranch.leave()) return;
            sharedBranch = null;
            connection = null;
            PerformanceAudit.recordBridgeDestroyed();
            if (DebugTestGate.probesActive())
                BusinessDiagnostics.at(this, Type.QUANTUM_NODE_DISCONNECT, "connection=shared_branch_released");
        }
        if (bridgeRelayNode != null) {
            // Let native relay teardown choose retained-peer pivots before splitting the bridge.
            // Manually destroying the local edge first can regrid the remote machines and rebuild
            // their native caches when the old pivot is local.
            boolean bridgeWasLive = connection != null
                && (QuantumConnectionMembership.contains(connection.a(), connection)
                    || QuantumConnectionMembership.contains(connection.b(), connection));
            long aeT0 = PerformanceAudit.startSlice();
            try {
                bridgeRelayNode.destroy();
            } finally {
                PerformanceAudit.endSlice(PerformanceAudit.SLICE_AE2_CONNECT, aeT0);
            }
            bridgeRelayNode = null;
            if (bridgeWasLive && !QuantumConnectionMembership.contains(connection.a(), connection)
                && !QuantumConnectionMembership.contains(connection.b(), connection))
                PerformanceAudit.recordBridgeDestroyed();
        }
        // Keep the guarded edge cleanup for legacy direct bridges and partially detached endpoints.
        if (this.connection != null) {
            IGridNode a = this.connection.a();
            IGridNode b = this.connection.b();
            if ((a != null && QuantumConnectionMembership.contains(a, this.connection))
                || (b != null && QuantumConnectionMembership.contains(b, this.connection))) {
                PerformanceAudit.recordBridgeDestroyed();
                long aeT0 = PerformanceAudit.startSlice();
                try {
                    this.connection.destroy();
                } finally {
                    PerformanceAudit.endSlice(PerformanceAudit.SLICE_AE2_CONNECT, aeT0);
                }
            }
            this.connection = null;
            if (DebugTestGate.probesActive())
                BusinessDiagnostics.at(this, Type.QUANTUM_NODE_DISCONNECT, "connection=released");
        }
        if (anchorConnection != null) {
            if (QuantumConnectionMembership.contains(anchorConnection.a(), anchorConnection)
                || QuantumConnectionMembership.contains(anchorConnection.b(), anchorConnection))
                anchorConnection.destroy();
            anchorConnection = null;
        }
        bridgeTargetNode = null;
        clearAnchorSnapshot();
    }

    /** 查找两节点间的既有直连（用于收养 ExistingConnectionException 场景）；无则返回 null */
    private static IGridConnection findDirectConnection(IGridNode a, IGridNode b) {
        for (IGridConnection c : a.getConnections()) {
            if (c.getOtherSide(a) == b) {
                return c;
            }
        }
        return null;
    }

    /** 建连成功时快照当前锚点（供改指检测） */
    private void snapshotAnchor() {
        this.connectedAnchorDim = this.anchorDim;
        this.connectedAnchorX = this.anchorX;
        this.connectedAnchorY = this.anchorY;
        this.connectedAnchorZ = this.anchorZ;
    }

    /** 当前锚点与建连时快照一致 */
    private boolean isAnchorSnapshotMatched() {
        return this.connectedAnchorDim == this.anchorDim && this.connectedAnchorX == this.anchorX
            && this.connectedAnchorY == this.anchorY
            && this.connectedAnchorZ == this.anchorZ;
    }

    /** 清除锚点快照（连接销毁后置于「未连接」状态） */
    private void clearAnchorSnapshot() {
        this.connectedAnchorDim = Integer.MIN_VALUE;
    }

    // ==================== AE2 网格事件监视（v1.6.23） ====================
    // 机制（已对 AE2U rv3 参考源码核实）：NetworkEventBus.readClass 在节点入网时
    // （GridNode.add → 首个该类机器入网即全局注册一次）扫描本类 @MENetworkEventSubscribe
    // 单参方法，postEvent 按事件类型精确查表并对网格内本类全部机器回调——
    // 因此每个要计数的事件类各需一个单参方法，且回调只发生在本类节点所在的网格。
    // 只计数不耗时；绝不 cancel 事件、绝不抛异常（EventMethod.invoke 对异常包装上抛，
    // 会破坏 AE2 事件总线）。

    /** AE2 频道全局重算事件（建连/拆连/线缆变化触发，与卡顿尖峰相关性最高） */
    @MENetworkEventSubscribe
    public void onAe2ChannelsChanged(MENetworkChannelsChanged event) {
        PerformanceAudit.recordAe2Event("channels");
    }

    /** AE2 控制器结构变更事件（量子化/取消量子化/拆装控制器） */
    @MENetworkEventSubscribe
    public void onAe2ControllerChange(MENetworkControllerChange event) {
        PerformanceAudit.recordAe2Event("controller");
    }

    /** AE2 网络供电状态变化 */
    @MENetworkEventSubscribe
    public void onAe2PowerStatusChange(MENetworkPowerStatusChange event) {
        PerformanceAudit.recordAe2Event("powerStatus");
    }

    /** AE2 网络空闲功耗变化 */
    @MENetworkEventSubscribe
    public void onAe2PowerIdleChange(MENetworkPowerIdleChange event) {
        PerformanceAudit.recordAe2Event("powerIdle");
    }

    /** AE2 能量存储单元变化 */
    @MENetworkEventSubscribe
    public void onAe2PowerStorage(MENetworkPowerStorage event) {
        PerformanceAudit.recordAe2Event("powerStorage");
    }

    /** AE2 存储网格事件（配方/物品变动） */
    @MENetworkEventSubscribe
    public void onAe2StorageEvent(MENetworkStorageEvent event) {
        PerformanceAudit.recordAe2Event("storage");
    }

    /** AE2 安全权限变化（安全终端改动） */
    @MENetworkEventSubscribe
    public void onAe2SecurityChange(MENetworkSecurityChange event) {
        PerformanceAudit.recordAe2Event("security");
    }

    /** AE2 合成 CPU 变化 */
    @MENetworkEventSubscribe
    public void onAe2CraftingCpuChange(MENetworkCraftingCpuChange event) {
        PerformanceAudit.recordAe2Event("craftingCpu");
    }

    /** AE2 存储元件阵列更新 */
    @MENetworkEventSubscribe
    public void onAe2CellArrayUpdate(MENetworkCellArrayUpdate event) {
        PerformanceAudit.recordAe2Event("cellArray");
    }

    /** AE2 网格启动状态变化（节点上线/下线联动） */
    @MENetworkEventSubscribe
    public void onAe2BootingStatusChange(MENetworkBootingStatusChange event) {
        PerformanceAudit.recordAe2Event("booting");
    }

    /** AE2 网格创建完成事件（Grid 构造后首个事件，代表含本类节点的网格实例重建/新建） */
    @MENetworkEventSubscribe
    public void onAe2GridCreated(MENetworkPostCacheConstruction event) {
        PerformanceAudit.recordAe2Event("gridCreated");
    }

    // ==================== NBT 持久化（锚点字段保留现有代码；proxy 键名 "proxy" 与样板一致） ====================

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        legacyLoadData = (NBTTagCompound) tag.copy();
        legacyMigration = LegacyMigration.PENDING;
        readBindingState(tag);
        clientLinked = tag.getBoolean(NBT_SYNC_LINKED);
        pendingProxyNBT = deferredProxy(tag, "proxy");
    }

    public void readNativePartNBT(NBTTagCompound tag) {
        readBindingState(tag);
        pendingProxyNBT = deferredProxy(tag, "part");
    }

    private void readBindingState(NBTTagCompound tag) {
        firstNativeJoinPending = false;
        if (aeProxyReady && worldObj != null && !worldObj.isRemote) cancelDeferredBridge();
        normalizedAnchorRegistry = null;
        lastAppliedMigration = tag.getLong("lastAppliedMigration");
        anchorGeneration = tag.getString("anchorGeneration");
        coldReceipt = tag.getLong("qh");
        persistedColdBinding = !anchorGeneration.isEmpty();
        placerUUID = tag.getString("placerUUID");
        placerName = tag.getString("placerName");
        recoveredPartDrops.clear();
        NBTTagList recovered = tag.getTagList(NBT_RECOVERED_PART_DROPS, 10);
        for (int i = 0; i < recovered.tagCount(); i++) {
            ItemStack stack = ItemStack.loadItemStackFromNBT(recovered.getCompoundTagAt(i));
            if (stack != null) recoveredPartDrops.add(stack);
        }
        this.colorIndex = QuantumNetworkColor.normalize(tag.getInteger("color"));
        this.anchorDim = tag.hasKey(NBT_ANCHOR_DIM) ? tag.getInteger(NBT_ANCHOR_DIM) : Integer.MIN_VALUE;
        this.anchorX = tag.getInteger(NBT_ANCHOR_X);
        this.anchorY = tag.getInteger(NBT_ANCHOR_Y);
        this.anchorZ = tag.getInteger(NBT_ANCHOR_Z);
        com.miaokatze.gtswn.common.quantum.QuantumSecurityScopeIndex.anchorChanged(this);
    }

    private static NBTTagCompound deferredProxy(NBTTagCompound tag, String key) {
        if (!tag.hasKey(key, 10)) return null;
        NBTTagCompound pending = new NBTTagCompound();
        pending.setTag(
            key,
            tag.getCompoundTag(key)
                .copy());
        return pending;
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        if (nativePart != null) {
            writeNativePartNBT(tag);
            return;
        }
        boolean restored = hasRestoredLegacyParts();
        if (legacyLoadData != null) {
            for (Object key : legacyLoadData.func_150296_c()) {
                String name = (String) key;
                if (restored && (NBT_PART_CONTAINER.equals(name) || NBT_RECOVERED_PART_DROPS.equals(name))) continue;
                NBTBase value = legacyLoadData.getTag(name);
                if (value != null) tag.setTag(name, value.copy());
            }
            if (legacyRemovalProcessed) tag.removeTag(NBT_RECOVERED_PART_DROPS);
        }
        super.writeToNBT(tag);
        if (legacyLoadData != null && !restored) return;
        tag.removeTag(NBT_PART_CONTAINER);
        writeBindingState(tag);
        tag.setBoolean(NBT_SYNC_LINKED, isLinked());
        writeProxyState(tag, "proxy");
        if (hasParts()) {
            NBTTagCompound cbTag = new NBTTagCompound();
            legacyContainer().writeToNBT(cbTag);
            tag.setTag(NBT_PART_CONTAINER, cbTag);
        }
    }

    public void writeNativePartNBT(NBTTagCompound tag) {
        writeBindingState(tag);
        writeProxyState(tag, "part");
    }

    private void writeBindingState(NBTTagCompound tag) {
        tag.setLong("lastAppliedMigration", lastAppliedMigration);
        if (coldReceipt != 0) tag.setLong("qh", coldReceipt);
        else tag.removeTag("qh");
        writeAnchorState(tag);
        writePlacerState(tag);
        tag.removeTag(NBT_RECOVERED_PART_DROPS);
        if (!recoveredPartDrops.isEmpty()) {
            NBTTagList recovered = new NBTTagList();
            for (ItemStack stack : recoveredPartDrops) {
                recovered.appendTag(stack.writeToNBT(new NBTTagCompound()));
            }
            tag.setTag(NBT_RECOVERED_PART_DROPS, recovered);
        }
        tag.setInteger("color", colorIndex);
    }

    private void writeAnchorState(NBTTagCompound tag) {
        tag.setString("anchorGeneration", anchorGeneration);
        if (hasAnchor()) {
            tag.setInteger(NBT_ANCHOR_DIM, this.anchorDim);
            tag.setInteger(NBT_ANCHOR_X, this.anchorX);
            tag.setInteger(NBT_ANCHOR_Y, this.anchorY);
            tag.setInteger(NBT_ANCHOR_Z, this.anchorZ);
        } else {
            tag.removeTag(NBT_ANCHOR_DIM);
            tag.removeTag(NBT_ANCHOR_X);
            tag.removeTag(NBT_ANCHOR_Y);
            tag.removeTag(NBT_ANCHOR_Z);
        }
    }

    private void writePlacerState(NBTTagCompound tag) {
        tag.setString("placerUUID", placerUUID);
        tag.setString("placerName", placerName);
    }

    private void writeProxyState(NBTTagCompound tag, String key) {
        if (pendingProxyNBT != null && pendingProxyNBT.hasKey(key, 10)) {
            tag.setTag(
                key,
                pendingProxyNBT.getCompoundTag(key)
                    .copy());
        } else if (gridProxy != null) {
            gridProxy.writeToNBT(tag);
        }
    }

    // ==================== 在线状态同步（v1.6.4 任务4：驱动客户端状态材质渲染） ====================
    // 独立小 NBT，不带 readFromNBT/writeToNBT 的 "proxy" GridNode 持久化数据

    @Override
    public Packet getDescriptionPacket() {
        // ①chunk 初次同步（S21/S26 携带）②服务端 markBlockForUpdate 触发的 S35 单点更新
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("color", colorIndex);
        tag.setBoolean(NBT_SYNC_LINKED, isLinked());
        // v1.6.24：追加同步服务端真实连接方向掩码（客户端按位移位重建方向并只对置位方向画臂）
        tag.setInteger(NBT_SYNC_SIDES, computeConnectedSidesMask());
        // v1.8.5：追加同步部件容器流字节（镜像 AEBaseTile.getDescriptionPacket 的
        // writeToStream→setByteArray 机制；空容器不写键，与 linked/sides 零冲突）
        if (hasParts()) {
            ByteBuf stream = Unpooled.buffer();
            try {
                legacyContainer().writeToStream(stream);
                byte[] bytes = new byte[stream.readableBytes()];
                stream.readBytes(bytes);
                tag.setByteArray(NBT_SYNC_CB_PARTS, bytes);
            } catch (IOException e) {
                long now = System.nanoTime();
                if (lastLoggedNanos == 0L || now - lastLoggedNanos >= LOG_COOLDOWN_NANOS) {
                    lastLoggedNanos = now;
                    GTSimpleWirelessNetwork.LOG.warn("[量子节点] 部件容器流序列化失败 @ ({},{},{})", xCoord, yCoord, zCoord, e);
                }
            }
        }
        return new S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 1, tag);
    }

    @Override
    public void onDataPacket(NetworkManager net, S35PacketUpdateTileEntity pkt) {
        // v1.6.13 任务1：防御 pkt 为空或读取失败
        if (pkt == null) {
            GTSimpleWirelessNetwork.LOG.warn("[量子节点] onDataPacket 收到 null 包");
            return;
        }
        NBTTagCompound tag = pkt.func_148857_g();
        if (tag == null) {
            GTSimpleWirelessNetwork.LOG.warn("[量子节点] onDataPacket 读取 NBT 失败");
            return;
        }
        this.colorIndex = QuantumNetworkColor.normalize(tag.getInteger("color"));
        this.clientLinked = tag.getBoolean(NBT_SYNC_LINKED);
        // v1.6.24：追加读取连接方向掩码（键缺失时 getInteger 默认 0，天然安全）
        this.clientConnectedSides = tag.getInteger(NBT_SYNC_SIDES);
        // v1.8.5：对称读回部件容器流（镜像 TileCableBus.readFromStream_TileCableBus；
        // 容器内部按流差异增删部件——客户端容器不建网格节点，仅渲染/选框用）
        if (tag.hasKey(NBT_SYNC_CB_PARTS)) {
            try {
                legacyContainer().readFromStream(Unpooled.wrappedBuffer(tag.getByteArray(NBT_SYNC_CB_PARTS)));
            } catch (IOException e) {
                GTSimpleWirelessNetwork.LOG.warn("[量子节点] 部件容器流反序列化失败 @ ({},{},{})", xCoord, yCoord, zCoord, e);
            }
        } else {
            // No stream means no real parts/facades; discard the previous client snapshot.
            clearContainer();
        }
        // 1.7.10 客户端收 S35 不自动重渲染：markBlockForUpdate → RenderGlobal 标脏，下帧按新图标重绘
        if (worldObj != null) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        }
    }
}
