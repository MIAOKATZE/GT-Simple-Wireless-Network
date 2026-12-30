// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.register;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.crossmod.ae2.storage.WirelessEnergyCellIntegration;
import com.miaokatze.gtswn.crossmod.enderio.storage.WirelessCapBankIntegration;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public final class WirelessStorageBlocks {

    public static Block energyCell;
    public static Block denseEnergyCell;
    public static Block capacitorBank;

    private WirelessStorageBlocks() {}

    static void register() {
        energyCell = WirelessEnergyCellIntegration.register();
        catalog(GTSWNItemList.Wireless_Link_Energy_Cell, new ItemStack(energyCell));
        denseEnergyCell = WirelessEnergyCellIntegration.registerDense();
        if (denseEnergyCell != null)
            catalog(GTSWNItemList.Wireless_Link_Dense_Energy_Cell, new ItemStack(denseEnergyCell));
        if (Loader.isModLoaded("EnderIO")) {
            capacitorBank = WirelessCapBankIntegration.register();
            catalog(GTSWNItemList.Wireless_Link_Capacitor_Bank, new ItemStack(capacitorBank, 1, 2));
            catalog(GTSWNItemList.Wireless_Link_Vibrant_Capacitor_Bank, new ItemStack(capacitorBank, 1, 3));
        }
    }

    private static void catalog(GTSWNItemList entry, ItemStack stack) {
        entry.set(stack);
        CreativeTabManager.addItemToTab(stack);
    }

    @SideOnly(Side.CLIENT)
    public static void registerClient() {
        WirelessEnergyCellIntegration.registerClient();
        if (capacitorBank != null) WirelessCapBankIntegration.registerClient();
    }

    public static WirelessStorageKind kind(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return null;
        if (energyCell != null && stack.getItem() == Item.getItemFromBlock(energyCell))
            return WirelessStorageKind.ENERGY_CELL;
        if (denseEnergyCell != null && stack.getItem() == Item.getItemFromBlock(denseEnergyCell))
            return WirelessStorageKind.DENSE_ENERGY_CELL;
        if (capacitorBank == null || stack.getItem() != Item.getItemFromBlock(capacitorBank)) return null;
        return switch (stack.getItemDamage()) {
            case 2 -> WirelessStorageKind.CAPACITOR_BANK;
            case 3 -> WirelessStorageKind.VIBRANT_CAPACITOR_BANK;
            default -> null;
        };
    }
}
