// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import net.minecraft.util.IIcon;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public interface WirelessEnergyCellFace {

    String TOP_TEXTURE = "gtswn:wireless_link_dynamo_front";

    @SideOnly(Side.CLIENT)
    IIcon topOverlay();
}
