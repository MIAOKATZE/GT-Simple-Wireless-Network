// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import java.util.ArrayList;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

import com.miaokatze.gtswn.register.CreativeTabManager;

import appeng.block.AEBaseItemBlock;
import appeng.block.networking.BlockDenseEnergyCell;
import appeng.client.render.blocks.RenderBlockEnergyCube;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public final class WirelessDenseEnergyCellBlock extends BlockDenseEnergyCell implements WirelessEnergyCellFace {

    @SideOnly(Side.CLIENT)
    private IIcon topOverlay;

    public WirelessDenseEnergyCellBlock() {
        setTileEntity(WirelessDenseEnergyCellTile.class);
        setBlockName("gtswn.wireless_link_dense_energy_cell");
        setBlockTextureName("appliedenergistics2:BlockDenseEnergyCell0");
        setCreativeTab(CreativeTabManager.CREATIVE_TAB);
    }

    @Override
    public Class<? extends AEBaseItemBlock> getItemBlockClass() {
        return WirelessEnergyCellItem.class;
    }

    @Override
    public boolean removedByPlayer(World world, EntityPlayer player, int x, int y, int z, boolean willHarvest) {
        return willHarvest || super.removedByPlayer(world, player, x, y, z, false);
    }

    @Override
    public void harvestBlock(World world, EntityPlayer player, int x, int y, int z, int metadata) {
        WirelessEnergyCellDrops.harvest(world, x, y, z, () -> super.harvestBlock(world, player, x, y, z, metadata));
    }

    @Override
    public ArrayList<ItemStack> getDrops(World world, int x, int y, int z, int metadata, int fortune) {
        return WirelessEnergyCellDrops
            .retainCharge(this, world.getTileEntity(x, y, z), super.getDrops(world, x, y, z, metadata, fortune));
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerBlockIcons(IIconRegister icons) {
        super.registerBlockIcons(icons);
        topOverlay = icons.registerIcon(TOP_TEXTURE);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon topOverlay() {
        return topOverlay;
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected RenderBlockEnergyCube getRenderer() {
        return new WirelessEnergyCellRenderer();
    }
}
