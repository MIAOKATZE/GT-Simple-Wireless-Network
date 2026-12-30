// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import java.util.ArrayList;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import appeng.tile.networking.TileEnergyCell;
import appeng.util.SettingsFrom;

final class WirelessEnergyCellDrops {

    private WirelessEnergyCellDrops() {}

    static ArrayList<ItemStack> retainCharge(Block block, TileEntity source, ArrayList<ItemStack> drops) {
        if (source instanceof TileEnergyCell cell) {
            Item item = Item.getItemFromBlock(block);
            for (ItemStack drop : drops) {
                if (drop.getItem() == item) drop.setTagCompound(cell.downloadSettings(SettingsFrom.DISMANTLE_ITEM));
            }
        }
        return drops;
    }

    static void harvest(World world, int x, int y, int z, Runnable nativeHarvest) {
        TileEntity original = world.getTileEntity(x, y, z);
        nativeHarvest.run();
        if (original != null && world.getTileEntity(x, y, z) == original) world.setBlockToAir(x, y, z);
    }
}
