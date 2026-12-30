// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.storage;

import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

/** The server's refill periods and conversion rates for this connection. */
public final class WirelessStorageSettings {

    public final int dynamoIntervalTicks, cellIntervalTicks, bankIntervalTicks, vibrantIntervalTicks,
        denseCellIntervalTicks, nodeIntervalTicks;
    public final double aePerEu, rfPerEu;

    public WirelessStorageSettings(int dynamo, int cell, int bank, int vibrant, int denseCell, double aePerEu,
        double rfPerEu) {
        this(dynamo, cell, bank, vibrant, denseCell, aePerEu, rfPerEu, 0);
    }

    public WirelessStorageSettings(int dynamo, int cell, int bank, int vibrant, int denseCell, double aePerEu,
        double rfPerEu, int node) {
        this.dynamoIntervalTicks = dynamo;
        this.cellIntervalTicks = cell;
        this.bankIntervalTicks = bank;
        this.vibrantIntervalTicks = vibrant;
        this.denseCellIntervalTicks = denseCell;
        this.nodeIntervalTicks = node;
        this.aePerEu = aePerEu;
        this.rfPerEu = rfPerEu;
    }

    public static WirelessStorageSettings configured() {
        return new WirelessStorageSettings(
            Math.max(1, Config.wirelessLinkDynamoSyncIntervalTicks),
            WirelessStorageKind.ENERGY_CELL.intervalTicks(),
            WirelessStorageKind.CAPACITOR_BANK.intervalTicks(),
            WirelessStorageKind.VIBRANT_CAPACITOR_BANK.intervalTicks(),
            WirelessStorageKind.DENSE_ENERGY_CELL.intervalTicks(),
            WirelessStorageKind.ENERGY_CELL.unitsPerEu(),
            WirelessStorageKind.CAPACITOR_BANK.unitsPerEu(),
            Math.max(1, Config.interactionRateTicks));
    }

    public static WirelessStorageSettings client() {
        return GTSimpleWirelessNetwork.proxy == null ? configured()
            : GTSimpleWirelessNetwork.proxy.displayedWirelessStorageSettings();
    }

    public int intervalTicks(WirelessStorageKind kind) {
        return switch (kind) {
            case ENERGY_CELL -> cellIntervalTicks;
            case DENSE_ENERGY_CELL -> denseCellIntervalTicks;
            case CAPACITOR_BANK -> bankIntervalTicks;
            case VIBRANT_CAPACITOR_BANK -> vibrantIntervalTicks;
        };
    }

    public boolean valid() {
        return dynamoIntervalTicks > 0 && cellIntervalTicks > 0
            && bankIntervalTicks > 0
            && vibrantIntervalTicks > 0
            && denseCellIntervalTicks > 0
            && nodeIntervalTicks >= 0
            && Double.isFinite(aePerEu)
            && aePerEu >= 0
            && Double.isFinite(rfPerEu)
            && rfPerEu >= 0;
    }
}
