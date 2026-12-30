// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.machine;

import net.minecraft.nbt.NBTTagCompound;

import com.github.bsideup.jabel.Desugar;

import gregtech.api.enums.VoltageIndex;

@Desugar
record WirelessDynamoSettings(int tier, int amperage) {

    static final String VOLTAGE_TIER_KEY = "gtswnWorkingVoltageTier";
    private static final String AMPERAGE_KEY = "gtswnWorkingAmperage";

    static boolean accepts(int tier, int amperage) {
        return tier >= VoltageIndex.ULV && tier <= VoltageIndex.MAX && amperage >= 1;
    }

    static int readTier(NBTTagCompound tag) {
        int tier = tag.getInteger(VOLTAGE_TIER_KEY);
        return tag.hasKey(VOLTAGE_TIER_KEY, 3) && tier >= VoltageIndex.ULV && tier <= VoltageIndex.MAX ? tier
            : VoltageIndex.MAX;
    }

    static WirelessDynamoSettings read(NBTTagCompound tag) {
        int amps = tag.hasKey(AMPERAGE_KEY, 3) ? Math.max(1, tag.getInteger(AMPERAGE_KEY)) : Integer.MAX_VALUE;
        return new WirelessDynamoSettings(readTier(tag), amps);
    }

    void write(NBTTagCompound tag, boolean item) {
        if (!item || tier != VoltageIndex.MAX) tag.setInteger(VOLTAGE_TIER_KEY, tier);
        else tag.removeTag(VOLTAGE_TIER_KEY);
        if (!item || amperage != Integer.MAX_VALUE) tag.setInteger(AMPERAGE_KEY, amperage);
        else tag.removeTag(AMPERAGE_KEY);
    }
}
