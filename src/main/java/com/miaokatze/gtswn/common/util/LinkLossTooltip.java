// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import net.minecraft.util.StatCollector;

import com.miaokatze.gtswn.common.api.enums.MetaTileEntityID;
import com.miaokatze.gtswn.common.storage.WirelessLinkStatus;
import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

public final class LinkLossTooltip {

    private LinkLossTooltip() {}

    public static String tapLoss(boolean output) {
        LinkLossRates rates = displayed();
        return output ? format("uplink", rates == null ? null : rates.uplink)
            : format("downlink", rates == null ? null : rates.downlink);
    }

    public static String loss(String id) {
        return switch (id) {
            case "Wireless_Energy_Tap", "GTswn_Cover_Energy_Wireless" -> tapLoss(false);
            case "Wireless_Energy_Tap:output", "GTswn_Cover_Dynamo_Wireless" -> tapLoss(true);
            case "Wireless_Link_Dynamo_Hatch" -> {
                LinkLossRates rates = displayed();
                yield format("secondary_uplink", rates == null ? null : rates.secondaryUplink);
            }
            case "ENERGY_CELL", "DENSE_ENERGY_CELL", "CAPACITOR_BANK", "VIBRANT_CAPACITOR_BANK" -> {
                LinkLossRates rates = displayed();
                yield format("secondary_downlink", rates == null ? null : rates.secondaryDownlink);
            }
            default -> throw new IllegalArgumentException("Unknown wireless item: " + id);
        };
    }

    public static String reliefHint() {
        return StatCollector.translateToLocalFormatted(
            "gtswn.tooltip.wireless.relief",
            Integer.toString(MetaTileEntityID.RESONANCE_ARRAY.ID),
            StatCollector.translateToLocal("gtswn.machine.resonance_array"));
    }

    public static String cycle(String id, boolean quick) {
        WirelessStorageSettings settings = WirelessStorageSettings.client();
        String device;
        int ticks;
        switch (id) {
            case "Wireless_Link_Dynamo_Hatch" -> {
                device = "hatch";
                ticks = settings == null ? 0 : settings.dynamoIntervalTicks;
            }
            case "GTswn_Cover_Energy_Wireless", "GTswn_Cover_Dynamo_Wireless" -> {
                device = id.equals("GTswn_Cover_Energy_Wireless") ? "energy_node" : "power_node";
                ticks = settings == null ? 0 : settings.nodeIntervalTicks;
            }
            default -> {
                WirelessStorageKind kind = WirelessStorageKind.valueOf(id);
                device = "storage";
                ticks = settings == null ? 0 : settings.intervalTicks(kind);
            }
        }
        return StatCollector.translateToLocalFormatted(
            "gtswn.tooltip.wireless." + device + ".cycle." + (quick ? "quick" : "common"),
            ticks > 0 ? Integer.toString(ticks) : "…",
            StatCollector
                .translateToLocal(ticks == 1 ? "gtswn.tooltip.wireless.tick" : "gtswn.tooltip.wireless.ticks"));
    }

    private static LinkLossRates displayed() {
        return GTSimpleWirelessNetwork.proxy == null ? LinkLossRates.configured()
            : GTSimpleWirelessNetwork.proxy.displayedLinkLossRates();
    }

    private static String format(String direction, Float rate) {
        String percent = rate == null ? "…" : WirelessLinkStatus.percent(rate);
        return StatCollector.translateToLocalFormatted("gtswn.link_dynamo.loss." + direction, percent);
    }
}
