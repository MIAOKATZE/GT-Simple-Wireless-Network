// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.items;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.block.BlockNetworkInfoPanelExtender;
import com.miaokatze.gtswn.common.util.DeviceTooltip;

public class ItemBlockNetworkInfoPanel extends ItemBlock {

    public ItemBlockNetworkInfoPanel(Block block) {
        super(block);
        // v1.5.15：允许堆叠到 64，修复无法常规堆叠的问题。
        // - 创造栏/合成产物（无 NBT）可正常堆叠
        // - 拓展屏破坏掉落物（无 NBT）可与合成/创造产物堆叠
        // - 主屏破坏掉落物（无 NBT，数据保留在 WorldSavedData 中）可与合成/创造产物堆叠
        setMaxStackSize(64);
    }

    /** 物品 tooltip 显示。 */
    @Override
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
        if (field_150939_a instanceof com.miaokatze.gtswn.common.block.BlockIndustrialDashboard) {
            DeviceTooltip.append(stack, lines, "Industrial_Dashboard", java.util.Collections.emptyList());
            return;
        }
        boolean extender = field_150939_a instanceof BlockNetworkInfoPanelExtender;
        java.util.List<String> stateLines = new java.util.ArrayList<>();
        DeviceTooltip.add(stateLines, "gtswn.tooltip.panel.item_state");
        DeviceTooltip.append(stack, lines, extender ? "Network_Info_Panel_Extender" : "Network_Info_Panel", stateLines);
    }
}
