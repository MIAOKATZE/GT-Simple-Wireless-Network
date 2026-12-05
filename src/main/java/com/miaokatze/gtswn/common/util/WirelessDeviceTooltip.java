// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import java.util.Collections;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.register.WirelessStorageBlocks;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Plain native item descriptions also identify the portion replaced by the corresponding Core page. */
public final class WirelessDeviceTooltip {

    private WirelessDeviceTooltip() {}

    public static String[] description(String id, boolean quick) {
        String family = switch (id) {
            case "ENERGY_CELL", "DENSE_ENERGY_CELL" -> "cell";
            case "CAPACITOR_BANK", "VIBRANT_CAPACITOR_BANK" -> "bank";
            case "Wireless_Link_Dynamo_Hatch" -> "hatch";
            case "GTswn_Cover_Energy_Wireless" -> "energy_node";
            case "GTswn_Cover_Dynamo_Wireless" -> "power_node";
            default -> throw new IllegalArgumentException("Unknown wireless item: " + id);
        };
        return StatCollector
            .translateToLocalFormatted(
                "gtswn.tooltip.wireless." + family + ".fallback." + (quick ? "quick" : "common"),
                LinkLossTooltip.cycle(id, quick),
                LinkLossTooltip.loss(id))
            .split("\\|");
    }

    @SideOnly(Side.CLIENT)
    public static void add(ItemStack stack, String id, List<String> lines) {
        boolean quick = NativeTooltipPage.forItem(stack)
            .twoTiers()
            .tier() == NativeTooltipPage.Tier.QUICK;
        Collections.addAll(lines, description(id, quick));
    }

    @SideOnly(Side.CLIENT)
    public static void addStorage(ItemStack stack, List<String> lines) {
        WirelessStorageKind kind = WirelessStorageBlocks.kind(stack);
        if (kind != null) add(stack, kind.name(), lines);
    }
}
