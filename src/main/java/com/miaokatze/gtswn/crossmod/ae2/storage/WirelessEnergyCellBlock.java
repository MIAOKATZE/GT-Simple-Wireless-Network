// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.util.IIcon;

import com.miaokatze.gtswn.register.CreativeTabManager;

import appeng.block.AEBaseItemBlock;
import appeng.block.networking.BlockEnergyCell;
import appeng.client.render.blocks.RenderBlockEnergyCube;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public final class WirelessEnergyCellBlock extends BlockEnergyCell implements WirelessEnergyCellFace {

    @SideOnly(Side.CLIENT)
    private IIcon topOverlay;

    public WirelessEnergyCellBlock() {
        setTileEntity(WirelessEnergyCellTile.class);
        setBlockName("gtswn.wireless_link_energy_cell");
        setBlockTextureName("appliedenergistics2:BlockEnergyCell0");
        setCreativeTab(CreativeTabManager.CREATIVE_TAB);
    }

    @Override
    public Class<? extends AEBaseItemBlock> getItemBlockClass() {
        return WirelessEnergyCellItem.class;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerBlockIcons(IIconRegister icons) {
        super.registerBlockIcons(icons);
        topOverlay = icons.registerIcon(TOP_TEXTURE);
    }

    @SideOnly(Side.CLIENT)
    @Override
    public IIcon topOverlay() {
        return topOverlay;
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected RenderBlockEnergyCube getRenderer() {
        return new WirelessEnergyCellRenderer();
    }
}
