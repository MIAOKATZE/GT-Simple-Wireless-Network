// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.block;

import net.minecraft.block.Block;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.dashboard.DashboardRuntime;
import com.miaokatze.gtswn.common.dashboard.DashboardTile;
import com.miaokatze.gtswn.common.tile.screen.ScreenStructureUtil;

public final class BlockIndustrialDashboard extends AbstractNetworkInfoPanelBlock {

    public BlockIndustrialDashboard() {
        super(
            "IndustrialDashboard_GTswn",
            "gtswn:industrial_dashboard/screen_connected_15",
            "gtswn:industrial_dashboard/back",
            "gtswn:industrial_dashboard/side");
    }

    @Override
    protected int facing(int meta) {
        return meta >= 0 && meta < 6 ? meta : 3;
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new DashboardTile();
    }

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        if (world.isRemote || !(placer instanceof EntityPlayer)) return;
        int face = placer.rotationPitch > 60 ? 1
            : placer.rotationPitch < -60 ? 0 : ScreenStructureUtil.getHorizontalFacingFromEntity(placer);
        world.setBlockMetadataWithNotify(x, y, z, face, 3);
        DashboardTile tile = (DashboardTile) world.getTileEntity(x, y, z);
        tile.owner = placer.getUniqueID();
        tile.markDirty();
        DashboardRuntime.changed(tile, true);
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block old, int meta) {
        if (!world.isRemote && world.getTileEntity(x, y, z) instanceof DashboardTile tile) tile.transferMount(meta);
        super.breakBlock(world, x, y, z, old, meta);
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float u, float v,
        float w) {
        if (player.isSneaking() && player.getHeldItem() != null) return false;
        if (player instanceof EntityPlayerMP && world.getTileEntity(x, y, z) instanceof DashboardTile tile)
            DashboardRuntime.open((EntityPlayerMP) player, tile);
        return true;
    }
}
