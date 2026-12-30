// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.tile.screen;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MathHelper;
import net.minecraft.world.IBlockAccess;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanel;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanelExtender;

/** 信息屏多方块结构的朝向/边缘判定工具（O2-01 第一步 = E 线 E1，合并第一轮 SWN-OPT-05）。 */
public final class ScreenStructureUtil {

    private ScreenStructureUtil() {}

    /** 放置时按放置者水平朝向取屏幕朝向 */
    public static int getHorizontalFacingFromEntity(EntityLivingBase entity) {
        int direction = MathHelper.floor_double(entity.rotationYaw * 4.0F / 360.0F + 0.5D) & 3;
        switch (direction) {
            case 0:
                return 2;
            case 1:
                return 5;
            case 2:
                return 3;
            case 3:
                return 4;
            default:
                return 3;
        }
    }

    /** 元数据越界（旧档/异常来源）兜底到南面 3 */
    public static int normalizeFacing(int meta) {
        if (meta >= 2 && meta <= 5) {
            return meta;
        }
        return 3;
    }

    // Texture UV basis. Vanilla uses X/Z on both horizontal faces.
    public static final int[] RIGHT_X = { 1, 1, -1, 1, 0, 0 }, RIGHT_Z = { 0, 0, 0, 0, 1, -1 };
    public static final int[] DOWN_Y = { 0, 0, -1, -1, -1, -1 }, DOWN_Z = { 1, 1, 0, 0, 0, 0 };
    private static final int[] CORNERS = { 5, 9, 6, 10 };

    public static boolean validMask(int mask) {
        for (int i = 0; i < 4; i++) if ((mask & (16 << i)) != 0 && (mask & CORNERS[i]) != 0) return false;
        return true;
    }

    public static int getEdgeMask(IBlockAccess world, int x, int y, int z, int facing) {
        boolean industrial = world
            .getBlock(x, y, z) instanceof com.miaokatze.gtswn.common.block.BlockIndustrialDashboard;
        int mask = 0;
        for (int i = 0; i < 8; i++) {
            if (i >= 4 && (mask & CORNERS[i - 4]) != 0) continue;
            int u = i < 2 ? 0 : (i & 1) * 2 - 1;
            int v = i < 2 ? i * 2 - 1 : i < 4 ? 0 : i < 6 ? -1 : 1;
            int a = x + u * RIGHT_X[facing], b = y + v * DOWN_Y[facing],
                c = z + u * RIGHT_Z[facing] + v * DOWN_Z[facing];
            boolean matches = industrial
                ? world.getBlock(a, b, c) == world.getBlock(x, y, z) && world.getBlockMetadata(a, b, c) == facing
                : isCompatibleScreenPart(world, a, b, c, facing);
            if (!matches) mask |= 1 << i;
        }
        return mask;
    }

    /** 判定目标坐标是否为同朝向的屏幕部件（主屏或拓展屏） */
    public static boolean isCompatibleScreenPart(IBlockAccess world, int x, int y, int z, int facing) {
        TileEntity tile = world.getTileEntity(x, y, z);
        return (tile instanceof TileEntityNetworkInfoPanel || tile instanceof TileEntityNetworkInfoPanelExtender)
            && normalizeFacing(tile.getBlockMetadata()) == facing;
    }

    /** 面编号取对面（屏幕面 ↔ 背面） */
    public static int opposite(int side) {
        switch (side) {
            case 2:
                return 3;
            case 3:
                return 2;
            case 4:
                return 5;
            case 5:
                return 4;
            case 0:
                return 1;
            case 1:
                return 0;
            default:
                return side;
        }
    }
}
