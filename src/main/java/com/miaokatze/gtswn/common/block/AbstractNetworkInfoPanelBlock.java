// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.block;

import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import com.miaokatze.gtswn.common.tile.screen.ScreenStructureUtil;
import com.miaokatze.gtswn.register.CreativeTabManager;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Shared screen/back/side/connected icon and base block configuration for network info panels and extenders. */
abstract class AbstractNetworkInfoPanelBlock extends BlockContainer {

    private final String screenTexture;
    private final String backTexture;
    private final String sideTexture;
    private IIcon screenIcon;
    private final IIcon[] connectedScreenIcons = new IIcon[256];
    private IIcon backIcon;
    private IIcon sideIcon;

    protected AbstractNetworkInfoPanelBlock(String blockName, String screenTexture, String backTexture,
        String sideTexture) {
        super(Material.iron);
        this.screenTexture = screenTexture;
        this.backTexture = backTexture;
        this.sideTexture = sideTexture;
        setBlockName(blockName);
        setBlockTextureName(screenTexture);
        setHardness(2.0F);
        setResistance(10.0F);
        setCreativeTab(CreativeTabManager.CREATIVE_TAB);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerBlockIcons(IIconRegister register) {
        screenIcon = register.registerIcon(screenTexture);
        for (int i = 0; i < connectedScreenIcons.length; i++) {
            if (ScreenStructureUtil.validMask(i)) connectedScreenIcons[i] = register
                .registerIcon(screenTexture.substring(0, screenTexture.lastIndexOf('/') + 1) + "screen_connected_" + i);
        }
        backIcon = register.registerIcon(backTexture);
        sideIcon = register.registerIcon(sideTexture);
    }

    protected int facing(int meta) {
        return ScreenStructureUtil.normalizeFacing(meta);
    }

    @Override
    public IIcon getIcon(int side, int meta) {
        return icon(side, facing(meta == 0 ? 3 : meta));
    }

    private IIcon icon(int side, int facing) {
        if (side == facing) return screenIcon;
        if (side == ScreenStructureUtil.opposite(facing)) return backIcon;
        return sideIcon;
    }

    @Override
    public IIcon getIcon(IBlockAccess world, int x, int y, int z, int side) {
        int facing = facing(world.getBlockMetadata(x, y, z));
        if (side == facing) return connectedScreenIcons[ScreenStructureUtil.getEdgeMask(world, x, y, z, facing)];
        return icon(side, facing);
    }
}
