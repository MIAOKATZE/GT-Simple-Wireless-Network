// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.register.CreativeTabManager;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.render.TextureFactory;
import gregtech.api.util.GTUtility;
import gregtech.common.blocks.BlockCasingsAbstract;
import gregtech.common.blocks.ItemCasings;
import gregtech.common.blocks.MaterialCasings;

public final class ResonanceBlocks extends BlockCasingsAbstract {

    private static final String[] FACES = { "frame", "shell", "coil", "pulse" };
    private static final int PAGE = 123;
    static ResonanceBlocks block;
    static final ITexture OFF = TextureFactory.of(Textures.BlockIcons.custom("gtswn", "resonance/controller_overlay"));
    static final ITexture ON = TextureFactory
        .of(Textures.BlockIcons.custom("gtswn", "resonance/controller_overlay_active"));
    private IIcon[] icons;

    private ResonanceBlocks() {
        super(ItemCasings.class, "gtswn.resonance_casing", MaterialCasings.INSTANCE, FACES.length);
    }

    public static void install() {
        GTUtility.addTexturePage((byte) PAGE);
        block = new ResonanceBlocks();
        GTSWNItemList[] parts = { GTSWNItemList.Resonance_Frame, GTSWNItemList.Resonance_Shell,
            GTSWNItemList.Resonance_Coil, GTSWNItemList.Resonance_Pulse };
        for (int i = 0; i < parts.length; i++) {
            ItemStack stack = new ItemStack(block, 1, i);
            parts[i].set(stack);
            CreativeTabManager.addItemToTab(stack);
        }
    }

    @Override
    public int getTextureIndex(int meta) {
        return (PAGE << 7) + meta;
    }

    @Override
    public int colorMultiplier(IBlockAccess world, int x, int y, int z) {
        return 0xffffff;
    }

    @Override
    public int getRenderType() {
        return 0;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerBlockIcons(IIconRegister registry) {
        icons = new IIcon[FACES.length];
        for (int i = 0; i < icons.length; i++) icons[i] = registry.registerIcon("gtswn:resonance/" + FACES[i]);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIcon(int side, int meta) {
        return icons[meta & 3];
    }
}
