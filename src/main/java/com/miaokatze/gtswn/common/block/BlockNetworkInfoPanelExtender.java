// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.block;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanel;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanelExtender;
import com.miaokatze.gtswn.common.tile.screen.ScreenStructure;
import com.miaokatze.gtswn.common.tile.screen.ScreenStructureUtil;

public class BlockNetworkInfoPanelExtender extends AbstractNetworkInfoPanelBlock {

    public BlockNetworkInfoPanelExtender() {
        super(
            "NetworkInfoPanelExtender_GTswn",
            "gtswn:network_info_panel/extenderScreen",
            "gtswn:network_info_panel/extenderBack",
            "gtswn:network_info_panel/extenderSide");
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new TileEntityNetworkInfoPanelExtender();
    }

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        int facing = findNeighborFacing(world, x, y, z, ScreenStructureUtil.getHorizontalFacingFromEntity(placer));
        world.setBlockMetadataWithNotify(x, y, z, facing, 2);
        if (!world.isRemote) {
            ScreenStructure.rebuildConnected(world, x, y, z, facing);
        }
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, net.minecraft.block.Block block, int meta) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile instanceof TileEntityNetworkInfoPanelExtender) {
            TileEntityNetworkInfoPanelExtender extender = (TileEntityNetworkInfoPanelExtender) tile;
            extender.detachFromCore();
        }
        super.breakBlock(world, x, y, z, block, meta);
        if (!world.isRemote) {
            ScreenStructure.rebuildConnected(world, x, y, z, meta);
        }
    }

    /**
     * 拓展屏独占的放置朝向继承（E1 首轮不迁 ScreenStructureUtil）：优先沿用相邻屏幕部件朝向，
     * 无邻居时回落放置者朝向。
     */
    private static int findNeighborFacing(World world, int x, int y, int z, int fallback) {
        int[][] offsets = new int[][] { { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 },
            { 0, 0, -1 } };
        for (int[] offset : offsets) {
            if (!world.blockExists(x + offset[0], y + offset[1], z + offset[2])) continue;
            TileEntity tile = world.getTileEntity(x + offset[0], y + offset[1], z + offset[2]);
            if (tile instanceof TileEntityNetworkInfoPanel || tile instanceof TileEntityNetworkInfoPanelExtender) {
                int facing = ScreenStructureUtil.normalizeFacing(tile.getBlockMetadata());
                if (facing >= 2 && facing <= 5) {
                    return facing;
                }
            }
        }
        return fallback;
    }
}
