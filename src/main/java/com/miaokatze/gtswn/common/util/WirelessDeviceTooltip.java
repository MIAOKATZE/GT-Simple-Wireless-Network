// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import java.util.Collections;
import java.util.List;

import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.register.WirelessStorageBlocks;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Bind wireless items to their registered pages. */
public final class WirelessDeviceTooltip {

    private WirelessDeviceTooltip() {}

    @SideOnly(Side.CLIENT)
    public static void add(ItemStack stack, String id, List<String> lines) {
        NativeTooltipPage page = AuthoredTooltips.page(stack, id, Collections.emptyList());
        page.appendTo(stack, lines);
    }

    @SideOnly(Side.CLIENT)
    public static void addStorage(ItemStack stack, List<String> lines) {
        WirelessStorageKind kind = WirelessStorageBlocks.kind(stack);
        if (kind != null) add(stack, kind.name(), lines);
    }
}
