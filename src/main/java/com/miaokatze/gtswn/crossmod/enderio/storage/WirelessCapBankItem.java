// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.enderio.storage;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.storage.WirelessStoragePlacement;
import com.miaokatze.gtswn.register.CreativeTabManager;

import crazypants.enderio.machine.capbank.BlockItemCapBank;

public final class WirelessCapBankItem extends BlockItemCapBank implements WirelessStoragePlacement.Item {

    public WirelessCapBankItem(Block block) {
        super(block);
        setCreativeTab(CreativeTabManager.CREATIVE_TAB);
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        return WirelessCapBankType.fromMeta(stack.getItemDamage())
            .getUnlocalizedName();
    }

    @Override
    public int getMetadata(int damage) {
        return WirelessCapBankType.fromMeta(damage).meta;
    }

    @Override
    public int receiveEnergy(ItemStack stack, int maxReceive, boolean simulate) {
        return 0;
    }

    @Override
    public int getEnergyStored(ItemStack stack) {
        return Math.max(0, Math.min(super.getEnergyStored(stack), getMaxEnergyStored(stack)));
    }

    @Override
    public int getMaxEnergyStored(ItemStack stack) {
        return WirelessCapBankType.fromMeta(stack.getItemDamage())
            .getMaxEnergyStored();
    }

    @Override
    public int extractEnergy(ItemStack stack, int maxExtract, boolean simulate) {
        int meta = stack.getItemDamage();
        return (meta == 2 || meta == 3) && maxExtract > 0 ? super.extractEnergy(stack, maxExtract, simulate) : 0;
    }
}
