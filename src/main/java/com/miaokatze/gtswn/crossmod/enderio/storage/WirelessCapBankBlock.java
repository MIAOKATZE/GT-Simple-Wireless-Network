// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.enderio.storage;

import java.util.Arrays;
import java.util.List;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.enderio.core.client.render.BoundingBox;
import com.enderio.core.client.render.CubeRenderer;
import com.miaokatze.gtswn.register.CreativeTabManager;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import crazypants.enderio.machine.IoMode;
import crazypants.enderio.machine.capbank.BlockCapBank;

public final class WirelessCapBankBlock extends BlockCapBank {

    @SideOnly(Side.CLIENT)
    private IIcon top;
    @SideOnly(Side.CLIENT)
    private IIcon outputTop;
    @SideOnly(Side.CLIENT)
    private IIcon lockedTop;

    WirelessCapBankBlock() {
        setBlockName("gtswn." + WirelessCapBankIntegration.REGISTRY_NAME);
        setCreativeTab(CreativeTabManager.CREATIVE_TAB);
        setLightOpacity(255);
    }

    @Override
    public TileEntity createTileEntity(World world, int meta) {
        WirelessCapBankTile tile = new WirelessCapBankTile(meta);
        tile.init();
        return tile;
    }

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        TileEntity tile = world.getTileEntity(x, y, z);
        WirelessCapBankTile bank = tile instanceof WirelessCapBankTile ? (WirelessCapBankTile) tile : null;
        if (!world.isRemote && bank != null && !bank.beginPlacement(placer)) return;
        // Native placement reads the placer's yaw to choose a display face.
        if (placer == null || stack == null) {
            if (bank != null && stack != null && stack.hasTagCompound()) {
                bank.readCommonNBT(stack.getTagCompound());
            }
            if (!world.isRemote) world.markBlockForUpdate(x, y, z);
        } else {
            super.onBlockPlacedBy(world, x, y, z, placer, stack);
        }
        if (!world.isRemote && bank != null) bank.finishPlacement();
    }

    @SideOnly(Side.CLIENT)
    @Override
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public void getSubBlocks(Item item, CreativeTabs tab, List list) {
        list.add(new ItemStack(item, 1, 2));
        list.add(new ItemStack(item, 1, 3));
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void registerBlockIcons(IIconRegister register) {
        super.registerBlockIcons(register);
        top = WirelessCapBankTopSprite.register(register, "capacitorBank");
        outputTop = WirelessCapBankTopSprite.register(register, "capacitorBankOutput");
        lockedTop = WirelessCapBankTopSprite.register(register, "capacitorBankLocked");
    }

    @SideOnly(Side.CLIENT)
    @Override
    public IIcon getIcon(int side, int meta) {
        return side == ForgeDirection.UP.ordinal() ? WirelessCapBankTopSprite.select(top) : super.getIcon(side, meta);
    }

    @SideOnly(Side.CLIENT)
    @Override
    public IIcon getIcon(IBlockAccess world, int x, int y, int z, int side) {
        if (side != ForgeDirection.UP.ordinal()) return super.getIcon(world, x, y, z, side);
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile instanceof WirelessCapBankTile) {
            IoMode mode = ((WirelessCapBankTile) tile).getIoMode(ForgeDirection.UP);
            return topForMode(mode.ordinal());
        }
        return WirelessCapBankTopSprite.select(top);
    }

    @SideOnly(Side.CLIENT)
    private IIcon topForMode(int mode) {
        if (mode == IoMode.PUSH.ordinal() || mode == IoMode.PUSH_PULL.ordinal())
            return WirelessCapBankTopSprite.select(outputTop);
        if (mode == IoMode.DISABLED.ordinal() || mode == IoMode.PULL.ordinal())
            return WirelessCapBankTopSprite.select(lockedTop);
        return WirelessCapBankTopSprite.select(top);
    }

    @SideOnly(Side.CLIENT)
    public IIcon getItemTop(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        int topMode = tag != null && tag.hasKey("hasFaces") ? tag.getShort("face1") : IoMode.NONE.ordinal();
        return topForMode(topMode);
    }

    @SideOnly(Side.CLIENT)
    public void renderItemShell(CubeRenderer renderer, ItemStack stack) {
        // Use EnderCore's native inventory cube, including its Y offset relative to the border and gauge.
        IIcon[] faces = new IIcon[6];
        Arrays.fill(faces, super.getIcon(0, stack.getItemDamage()));
        faces[ForgeDirection.UP.ordinal()] = getItemTop(stack);
        renderer.render(BoundingBox.UNIT_CUBE.translate(0, -0.1F, 0), faces, null, true);
    }
}
