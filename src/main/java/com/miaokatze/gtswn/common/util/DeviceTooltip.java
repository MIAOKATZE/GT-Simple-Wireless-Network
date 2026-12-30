// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import java.util.List;

import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

/** Shared device tooltip sections and the GTSR-style, common-side-safe brand footer. */
public final class DeviceTooltip {

    private DeviceTooltip() {}

    public static void append(net.minecraft.item.ItemStack stack, List<String> lines, String id, List<String> state) {
        AuthoredTooltips.page(stack, id, state)
            .appendTo(stack, lines);
    }

    public static void state(List<String> lines) {
        lines.add(StatCollector.translateToLocal("gtswn.tooltip.section.state"));
    }

    public static void description(List<String> lines, String... keys) {
        section(lines, "description", keys);
    }

    public static void controls(List<String> lines, String... keys) {
        section(lines, "controls", keys);
    }

    private static void section(List<String> lines, String section, String... keys) {
        lines.add("");
        lines.add(StatCollector.translateToLocal("gtswn.tooltip.section." + section));
        add(lines, keys);
    }

    public static void add(List<String> lines, String... keys) {
        for (String key : keys) java.util.Collections.addAll(lines, gregtech.api.util.GTSplit.splitLocalized(key));
    }

    public static void finish(List<String> lines) {
        lines.add("");
        lines.add(addedByLine());
    }

    /** Matches GTSRUtils.getAddedByLine's segmented EnumChatFormatting style. */
    public static String addedByLine() {
        return EnumChatFormatting.WHITE + StatCollector.translateToLocal("gtswn.tooltip.added_by")
            + " "
            + EnumChatFormatting.AQUA
            + "GT"
            + EnumChatFormatting.GREEN
            + "-"
            + EnumChatFormatting.GOLD
            + "Simple"
            + EnumChatFormatting.RED
            + "-"
            + EnumChatFormatting.BLUE
            + "Wireless"
            + EnumChatFormatting.LIGHT_PURPLE
            + "-"
            + EnumChatFormatting.AQUA
            + "Network"
            + EnumChatFormatting.RESET;
    }
}
