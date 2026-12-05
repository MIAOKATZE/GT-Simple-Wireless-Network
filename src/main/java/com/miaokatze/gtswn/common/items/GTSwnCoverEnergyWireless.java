// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.items;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.util.WirelessDeviceTooltip;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * GTswn 无线能量覆盖板物品（输入模式）
 */
public class GTSwnCoverEnergyWireless extends Item {

    public GTSwnCoverEnergyWireless() {
        super();
        setUnlocalizedName("GTswn_Cover_Energy_Wireless");
        setTextureName("gtswn:covers/wireless_connector_input");
        setMaxStackSize(64);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        WirelessDeviceTooltip.add(stack, GTSWNItemList.GTswn_Cover_Energy_Wireless.name(), lines);
    }
}
