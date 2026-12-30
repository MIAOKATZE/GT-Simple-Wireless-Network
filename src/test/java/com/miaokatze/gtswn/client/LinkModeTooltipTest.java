// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import static org.junit.Assert.assertEquals;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.miaokatze.gtswn.common.items.WirelessEnergyTap;

public class LinkModeTooltipTest {

    @Test
    public void wheelAndManualOutputStacksUseTheOutputPage() {
        ItemStack tap = new ItemStack(new WirelessEnergyTap());
        assertEquals("Wireless_Energy_Tap", WirelessEnergyTap.tooltipPageId(tap));
        tap.stackTagCompound = new NBTTagCompound();
        tap.stackTagCompound.setBoolean("OutputMode", true);
        tap.setItemDamage(1);
        assertEquals("Wireless_Energy_Tap:output", WirelessEnergyTap.tooltipPageId(tap));
        tap.stackTagCompound.setBoolean("OutputMode", false);
        assertEquals("Wireless_Energy_Tap", WirelessEnergyTap.tooltipPageId(tap));
    }
}
