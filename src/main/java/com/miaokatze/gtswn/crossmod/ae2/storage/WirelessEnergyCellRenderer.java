// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.client.IItemRenderer.ItemRenderType;

import appeng.block.networking.BlockEnergyCell;
import appeng.client.render.blocks.RenderBlockEnergyCube;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
final class WirelessEnergyCellRenderer extends RenderBlockEnergyCube {

    private static final double OVERLAY_OFFSET = 1.0 / 1024;

    @Override
    public boolean renderInWorld(BlockEnergyCell cell, IBlockAccess world, int x, int y, int z, RenderBlocks renderer) {
        boolean rendered = super.renderInWorld(cell, world, x, y, z, renderer);
        if (renderer.renderAllFaces || cell.shouldSideBeRendered(world, x, y + 1, z, 1)) {
            Tessellator tess = Tessellator.instance;
            tess.setBrightness(cell.getMixedBrightnessForBlock(world, x, y + 1, z));
            tess.setColorOpaque_I(0xFFFFFF);
            drawOverlay(cell, renderer, x, y, z);
            return true;
        }
        return rendered;
    }

    @Override
    public void renderInventory(BlockEnergyCell cell, ItemStack stack, RenderBlocks renderer, ItemRenderType type,
        Object[] data) {
        super.renderInventory(cell, stack, renderer, type, data);
        Tessellator tess = Tessellator.instance;
        tess.startDrawingQuads();
        tess.setNormal(0, 1, 0);
        tess.setColorOpaque_I(0xFFFFFF);
        drawOverlay(cell, renderer, 0, 0, 0);
        tess.draw();
    }

    private static void drawOverlay(BlockEnergyCell cell, RenderBlocks renderer, int x, int y, int z) {
        IIcon overlay = ((WirelessEnergyCellFace) cell).topOverlay();
        boolean ao = renderer.enableAO;
        renderer.enableAO = false;
        try {
            renderer.renderFaceYPos(cell, x, y + OVERLAY_OFFSET, z, overlay);
        } finally {
            renderer.enableAO = ao;
        }
    }
}
