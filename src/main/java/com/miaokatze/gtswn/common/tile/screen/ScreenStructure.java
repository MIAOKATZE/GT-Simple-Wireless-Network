// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.tile.screen;

import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics;
import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics.Type;
import com.miaokatze.gtswn.common.panel.NetworkScreen;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanel;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanelExtender;
import com.miaokatze.gtswn.common.util.DebugTestGate;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** 信息屏多方块结构域（O2-01b = E 线 E2，四域拆分第一步）：BFS 连通重建 + 最大填满子矩形 */
public final class ScreenStructure {

    private final TileEntityNetworkInfoPanel core;

    /** 已识别的最大填满子矩形（null 表示尚未重建） */
    private NetworkScreen screen;

    private boolean screenInitialized = false;

    public ScreenStructure(TileEntityNetworkInfoPanel core) {
        this.core = core;
    }

    public NetworkScreen getScreen() {
        return screen;
    }

    /**
     * NBT/S35 恢复通道：TE 装配（readFromNBT/readSyncData）专用，本域自身不做序列化。
     */
    public void setScreen(NetworkScreen screen) {
        this.screen = screen;
    }

    public boolean isInitialized() {
        return screenInitialized;
    }

    /** A dormant chunk may reuse this tile after neighbors changed; keep bounds until rediscovery completes. */
    public void invalidate() {
        screenInitialized = false;
    }

    public void rebuild() {
        World world = core.getWorldObj();
        // Placement callbacks also run on the client: its authoritative bounds arrive via S35.
        if (world == null || world.isRemote) return;
        screenInitialized = false;
        int facing = core.getBlockMetadata();
        if (facing < 2 || facing > 5) {
            facing = 3;
        }

        LongOpenHashSet visited = new LongOpenHashSet();
        // v1.4.6：新增 screenParts 只记录兼容的屏幕方块（主屏+Extender），用于后续矩形识别与 Extender 遍历
        LongOpenHashSet screenParts = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        queue.enqueue(pack(core.xCoord, core.yCoord, core.zCoord));

        while (!queue.isEmpty()) {
            long packed = queue.dequeueLong();
            if (!visited.add(packed)) {
                continue;
            }
            int px = unpackX(packed), py = unpackY(packed), pz = unpackZ(packed);
            // Outside build height is known air; an unloaded chunk is unknown, not a missing member.
            if (py < 0 || py >= world.getHeight()) continue;
            if (!world.blockExists(px, py, pz)) return;
            TileEntity tile = world.getTileEntity(px, py, pz);
            if (!isCompatibleScreenPart(tile, facing)) {
                continue;
            }
            screenParts.add(packed);
            addPlaneNeighbors(queue, px, py, pz, facing);
        }

        // v1.4.5：改为识别"完全填满的子矩形"，而非整个包围盒
        // v1.4.6：在 screenParts（仅兼容方块）中找出包含 core 位置的最大填满子矩形
        int[] rect = findLargestFilledRect(screenParts, facing, core.xCoord, core.yCoord, core.zCoord);
        NetworkScreen next = new NetworkScreen();
        next.minX = rect[0];
        next.minY = rect[1];
        next.minZ = rect[2];
        next.maxX = rect[3];
        next.maxY = rect[4];
        next.maxZ = rect[5];
        next.coreX = core.xCoord;
        next.coreY = core.yCoord;
        next.coreZ = core.zCoord;
        next.facing = facing;
        screen = next;
        screenInitialized = true;

        // 遍历所有兼容的屏幕方块：子矩形内的 Extender 附着到 core，子矩形外的 Extender 解除附着
        LongIterator partIter = screenParts.iterator();
        while (partIter.hasNext()) {
            long packed = partIter.nextLong();
            int px = unpackX(packed), py = unpackY(packed), pz = unpackZ(packed);
            TileEntity tile = core.getWorldObj()
                .getTileEntity(px, py, pz);
            if (tile instanceof TileEntityNetworkInfoPanelExtender) {
                TileEntityNetworkInfoPanelExtender extender = (TileEntityNetworkInfoPanelExtender) tile;
                // 判断该 Extender 是否落在最终子矩形内
                boolean inRect = px >= next.minX && px <= next.maxX
                    && py >= next.minY
                    && py <= next.maxY
                    && pz >= next.minZ
                    && pz <= next.maxZ;
                if (inRect) {
                    extender.attachToCore(core, next);
                } else if (extender.isAttachedTo(core)) {
                    // 连通但在子矩形外的 Extender，解除附着避免残留 partOfScreen 状态
                    extender.detachFromCore();
                }
            }
            core.getWorldObj()
                .markBlockForUpdate(px, py, pz);
        }
        core.markDirty();
        core.getWorldObj()
            .markBlockForUpdate(core.xCoord, core.yCoord, core.zCoord);
        if (DebugTestGate.probesActive()) BusinessDiagnostics.at(
            core,
            Type.PANEL_REBUILD,
            "min=" + next.minX
                + ":"
                + next.minY
                + ":"
                + next.minZ
                + ";max="
                + next.maxX
                + ":"
                + next.maxY
                + ":"
                + next.maxZ);
    }

    /** 在已连通的屏幕方块集合中，找出包含 core 位置的、完全被填满的最大子矩形。 */
    private static int[] findLargestFilledRect(LongOpenHashSet screenParts, int facing, int coreX, int coreY,
        int coreZ) {
        // 确定投影轴：facing 2/3 时水平轴=X，facing 4/5 时水平轴=Z；垂直轴始终=Y
        boolean xAxis = (facing == 2 || facing == 3);
        int coreH = xAxis ? coreX : coreZ;
        int coreV = coreY;

        // 收集所有已占用方块的 2D 坐标，并求包围范围
        LongOpenHashSet occupied = new LongOpenHashSet(screenParts.size());
        int hMin = coreH, hMax = coreH, vMin = coreV, vMax = coreV;
        LongIterator iter = screenParts.iterator();
        while (iter.hasNext()) {
            long packed = iter.nextLong();
            int h = xAxis ? unpackX(packed) : unpackZ(packed);
            int v = unpackY(packed);
            // 用 (long)h << 32 | (v & 0xFFFFFFFFL) 编码 2D 坐标，避免 Long.signum 问题
            occupied.add(((long) h << 32) | (v & 0xFFFFFFFFL));
            hMin = Math.min(hMin, h);
            hMax = Math.max(hMax, h);
            vMin = Math.min(vMin, v);
            vMax = Math.max(vMax, v);
        }

        int cols = hMax - hMin + 1;
        boolean[] colOk = new boolean[cols];

        int bestArea = 1;
        int bestLeft = coreH, bestRight = coreH, bestTop = coreV, bestBottom = coreV;

        // 枚举行(垂直)区间 [top, bottom]
        for (int top = vMin; top <= vMax; top++) {
            // 每个 top 起始重置列占用状态
            java.util.Arrays.fill(colOk, true);
            for (int bottom = top; bottom <= vMax; bottom++) {
                // 增量更新：bottom 行加入后，列 c 仍为 true 当且仅当 (c, bottom) 被占用
                for (int c = hMin; c <= hMax; c++) {
                    int idx = c - hMin;
                    if (colOk[idx]) {
                        long code = ((long) c << 32) | (bottom & 0xFFFFFFFFL);
                        if (!occupied.contains(code)) {
                            colOk[idx] = false;
                        }
                    }
                }
                // 约束：core 的垂直坐标必须在 [top, bottom] 内
                if (coreV < top || coreV > bottom) {
                    continue;
                }
                // 约束：core 的水平列必须被占用
                if (!colOk[coreH - hMin]) {
                    continue;
                }
                // 从 coreH 向左右扩展连续 true 的最远边界
                int left = coreH;
                while (left - 1 >= hMin && colOk[left - 1 - hMin]) {
                    left--;
                }
                int right = coreH;
                while (right + 1 <= hMax && colOk[right + 1 - hMin]) {
                    right++;
                }
                int area = (bottom - top + 1) * (right - left + 1);
                if (area > bestArea) {
                    bestArea = area;
                    bestLeft = left;
                    bestRight = right;
                    bestTop = top;
                    bestBottom = bottom;
                }
            }
        }

        // 映射回 3D 边界
        if (xAxis) {
            return new int[] { bestLeft, bestTop, coreZ, bestRight, bestBottom, coreZ };
        } else {
            return new int[] { coreX, bestTop, bestLeft, coreX, bestBottom, bestRight };
        }
    }

    /**
     * 渲染包围盒（原 TileEntity.getRenderBoundingBox 覆写体；screen==null 兜底 1×1×1）。
     */
    public AxisAlignedBB renderBounds(int x, int y, int z) {
        if (screen == null) {
            return AxisAlignedBB.getBoundingBox(x, y, z, x + 1.0D, y + 1.0D, z + 1.0D);
        }
        return AxisAlignedBB
            .getBoundingBox(
                screen.minX,
                screen.minY,
                screen.minZ,
                screen.maxX + 1.0D,
                screen.maxY + 1.0D,
                screen.maxZ + 1.0D)
            .expand(0.25D, 0.25D, 0.25D);
    }

    /**
     * 破坏/卸载时遍历屏幕范围解除全部 Extender 附着（原 detachScreen）。
     */
    public void detach() {
        if (screen == null || core.getWorldObj() == null || core.getWorldObj().isRemote) {
            return;
        }
        for (int x = screen.minX; x <= screen.maxX; x++) {
            for (int y = screen.minY; y <= screen.maxY; y++) {
                for (int z = screen.minZ; z <= screen.maxZ; z++) {
                    // Unloaded members reconcile against their loaded core on their next server ticks.
                    if (!core.getWorldObj()
                        .blockExists(x, y, z)) continue;
                    TileEntity tile = core.getWorldObj()
                        .getTileEntity(x, y, z);
                    if (tile instanceof TileEntityNetworkInfoPanelExtender) {
                        TileEntityNetworkInfoPanelExtender extender = (TileEntityNetworkInfoPanelExtender) tile;
                        if (extender.isAttachedTo(core)) extender.detachFromCore();
                    }
                }
            }
        }
    }

    /**
     * BFS 兼容判定：主屏仅接受 core 自身（不跨相邻面板泄漏），Extender 按朝向匹配。
     * 注意与 {@link ScreenStructureUtil#isCompatibleScreenPart}（方块侧贴图边掩码，任意主屏均兼容）
     * 语义有意不同，勿合并。
     */
    private boolean isCompatibleScreenPart(TileEntity tile, int facing) {
        if (tile instanceof TileEntityNetworkInfoPanel) {
            return tile == core && tile.getBlockMetadata() == facing;
        }
        return tile instanceof TileEntityNetworkInfoPanelExtender && tile.getBlockMetadata() == facing;
    }

    private static void addPlaneNeighbors(LongArrayFIFOQueue queue, int x, int y, int z, int facing) {
        queue.enqueue(pack(x, y + 1, z));
        queue.enqueue(pack(x, y - 1, z));
        if (facing == 2 || facing == 3) {
            queue.enqueue(pack(x + 1, y, z));
            queue.enqueue(pack(x - 1, y, z));
        } else {
            queue.enqueue(pack(x, y, z + 1));
            queue.enqueue(pack(x, y, z - 1));
        }
    }

    /** 3 参委托 4 参（v1.5.15 语义） */
    public static void rebuildNearby(World world, int x, int y, int z) {
        // v1.5.15：原 3 参数版本委托给 4 参数版本，保持向后兼容
        rebuildNearby(world, x, y, z, 16);
    }

    /**
     * v1.5.15：可指定扫描范围的重建方法，替代固定 ±16 全空间扫描。
     *
     * @param range 扫描半径（方块数）
     */
    public static void rebuildNearby(World world, int x, int y, int z, int range) {
        if (world == null || world.isRemote) return;
        for (int dx = -range; dx <= range; dx++) {
            for (int dy = -range; dy <= range; dy++) {
                for (int dz = -range; dz <= range; dz++) {
                    // Discovery must not generate/load neighboring chunks merely to look for a core.
                    if (!world.blockExists(x + dx, y + dy, z + dz)) continue;
                    TileEntity tile = world.getTileEntity(x + dx, y + dy, z + dz);
                    if (tile instanceof TileEntityNetworkInfoPanel) {
                        ((TileEntityNetworkInfoPanel) tile).rebuildScreen();
                    }
                }
            }
        }
    }

    /** A changed far-edge extender can be arbitrarily far from its core. Follow loaded, same-facing */
    public static void rebuildConnected(World world, int x, int y, int z, int facing) {
        if (world == null || world.isRemote) return;
        facing = ScreenStructureUtil.normalizeFacing(facing);
        LongOpenHashSet visited = new LongOpenHashSet();
        Set<TileEntityNetworkInfoPanel> cores = new LinkedHashSet<>();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        queue.enqueue(pack(x, y, z));
        addPlaneNeighbors(queue, x, y, z, facing);
        while (!queue.isEmpty()) {
            long packed = queue.dequeueLong();
            int px = unpackX(packed), py = unpackY(packed), pz = unpackZ(packed);
            if (!visited.add(packed) || !world.blockExists(px, py, pz)) continue;
            TileEntity tile = world.getTileEntity(px, py, pz);
            if (!(tile instanceof TileEntityNetworkInfoPanel || tile instanceof TileEntityNetworkInfoPanelExtender)
                || ScreenStructureUtil.normalizeFacing(tile.getBlockMetadata()) != facing) continue;
            if (tile instanceof TileEntityNetworkInfoPanel) {
                cores.add((TileEntityNetworkInfoPanel) tile);
            } else {
                // A loaded far end can be separated from its loaded core by an unloaded middle
                // chunk. Its saved owner still needs a deferred rebuild when that chunk returns.
                TileEntityNetworkInfoPanel owner = ((TileEntityNetworkInfoPanelExtender) tile).getCore();
                if (owner != null) cores.add(owner);
            }
            addPlaneNeighbors(queue, px, py, pz, facing);
        }
        for (TileEntityNetworkInfoPanel panel : cores) panel.rebuildScreen();
    }

    private static long pack(int x, int y, int z) {
        return (((long) x & 0x3FFFFFFL) << 38) | (((long) y & 0xFFFL) << 26) | ((long) z & 0x3FFFFFFL);
    }

    private static int unpackX(long packed) {
        return (int) (packed >> 38);
    }

    private static int unpackY(long packed) {
        return (int) ((packed << 26) >> 52);
    }

    private static int unpackZ(long packed) {
        return (int) ((packed << 38) >> 38);
    }
}
