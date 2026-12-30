// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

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
 * GTswn 无线动力覆盖板物品（输出模式）
 */
public class GTSwnCoverDynamoWireless extends Item {

    public GTSwnCoverDynamoWireless() {
        super();
        setUnlocalizedName("GTswn_Cover_Dynamo_Wireless");
        setTextureName("gtswn:covers/wireless_connector_output");
        setMaxStackSize(64);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        WirelessDeviceTooltip.add(stack, GTSWNItemList.GTswn_Cover_Dynamo_Wireless.name(), lines);
    }
}
