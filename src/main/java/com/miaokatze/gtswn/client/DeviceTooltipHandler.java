// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client;

import java.util.Collections;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.util.AuthoredTooltips;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Supplies registered wireless machines at the GT description slot. */
@SideOnly(Side.CLIENT)
public class DeviceTooltipHandler {

    public static void register() {
        for (GTSWNItemList entry : GTSWNItemList.values()) {
            if (entry.hasBeenSet() && entry.getItem() instanceof gregtech.common.blocks.ItemMachines)
                com.miaokatze.miaokatzecore.api.tooltip.MachineTooltipPages.register(
                    entry.getItem(),
                    entry.getMeta(),
                    (stack, meta) -> AuthoredTooltips.page(stack, entry.name(), Collections.emptyList()));
        }
    }
}
