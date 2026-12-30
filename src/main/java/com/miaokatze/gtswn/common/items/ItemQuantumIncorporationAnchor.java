// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.items;

import java.util.List;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.miaokatze.gtswn.common.util.DeviceTooltip;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Single-use material for incorporating a full AE block into a quantum network. */
public class ItemQuantumIncorporationAnchor extends Item {

    public ItemQuantumIncorporationAnchor() {
        setUnlocalizedName("QuantumIncorporationAnchor_GTswn");
        setTextureName("gtswn:Quantum_Incorporation_Anchor");
        setCreativeTab(CreativeTabs.tabMisc);
        setMaxStackSize(64);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        java.util.List<String> stateLines = new java.util.ArrayList<>();
        stateLines.add(StatCollector.translateToLocalFormatted("gtswn.tooltip.quantum_anchor.count", stack.stackSize));
        DeviceTooltip.append(stack, list, "Quantum_Incorporation_Anchor", stateLines);
    }
}
