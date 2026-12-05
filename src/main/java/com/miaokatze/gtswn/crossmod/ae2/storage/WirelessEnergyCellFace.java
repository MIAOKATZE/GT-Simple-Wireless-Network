// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import net.minecraft.util.IIcon;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public interface WirelessEnergyCellFace {

    String TOP_TEXTURE = "gtswn:wireless_link_dynamo_front";

    @SideOnly(Side.CLIENT)
    IIcon topOverlay();
}
