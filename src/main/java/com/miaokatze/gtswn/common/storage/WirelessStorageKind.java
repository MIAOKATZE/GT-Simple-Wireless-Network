// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.storage;

import com.miaokatze.gtswn.config.Config;

import appeng.api.config.PowerUnits;
import gregtech.api.GregTechAPI;

public enum WirelessStorageKind {

    ENERGY_CELL,
    CAPACITOR_BANK,
    VIBRANT_CAPACITOR_BANK,
    DENSE_ENERGY_CELL;

    public boolean isAe() {
        return this == ENERGY_CELL || this == DENSE_ENERGY_CELL;
    }

    public int intervalTicks() {
        int ticks = switch (this) {
            case ENERGY_CELL -> Config.wirelessLinkEnergyCellSyncIntervalTicks;
            case DENSE_ENERGY_CELL -> Config.wirelessLinkDenseEnergyCellSyncIntervalTicks;
            case CAPACITOR_BANK -> Config.wirelessLinkCapacitorBankSyncIntervalTicks;
            case VIBRANT_CAPACITOR_BANK -> Config.wirelessLinkVibrantCapacitorBankSyncIntervalTicks;
        };
        return Math.max(1, ticks);
    }

    public double unitsPerEu() {
        return isAe() ? PowerUnits.EU.convertTo(PowerUnits.AE, 1) : GregTechAPI.mEUtoRF / 100.0;
    }
}
