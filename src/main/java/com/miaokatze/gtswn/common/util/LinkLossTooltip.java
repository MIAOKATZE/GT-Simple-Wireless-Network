// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import java.math.BigDecimal;

import net.minecraft.util.StatCollector;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.storage.WirelessLinkStatus;
import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.common.storage.WirelessStoragePower;
import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

public final class LinkLossTooltip {

    private LinkLossTooltip() {}

    public static String[] hatchDescription() {
        return new String[] { StatCollector.translateToLocal("gtswn.link_dynamo.tooltip.purpose"), hatchCycle(),
            hatchLoss(), StatCollector.translateToLocal("gtswn.link_dynamo.tooltip.gestures") };
    }

    static String forPage(String id) {
        if (GTSWNItemList.Wireless_Link_Dynamo_Hatch.name()
            .equals(id)) return hatchLoss();
        return tapLoss(id.endsWith(":output"));
    }

    public static String tapLoss(boolean output) {
        LinkLossRates rates = displayed();
        return format(output, rates == null ? null : output ? rates.uplink : rates.downlink);
    }

    private static String hatchLoss() {
        LinkLossRates rates = displayed();
        return format(true, rates == null ? null : rates.secondaryUplink);
    }

    public static String secondaryDownlink() {
        LinkLossRates rates = displayed();
        return format(false, rates == null ? null : rates.secondaryDownlink);
    }

    static String hatchCycle() {
        WirelessStorageSettings settings = WirelessStorageSettings.client();
        if (settings == null) return StatCollector.translateToLocal("gtswn.link_dynamo.tooltip.cycle_pending");
        return StatCollector.translateToLocalFormatted(
            "gtswn.link_dynamo.tooltip.cycle",
            WirelessLinkStatus.seconds(settings.dynamoIntervalTicks));
    }

    static String storageLine(String id, String binding) {
        WirelessStorageKind kind = WirelessStorageKind.valueOf(id);
        WirelessStorageSettings settings = WirelessStorageSettings.client();
        if ("storage-cycle".equals(binding)) {
            if (settings == null) return StatCollector.translateToLocal("gtswn.storage.tooltip.cycle_pending");
            return StatCollector.translateToLocalFormatted(
                "gtswn.storage.tooltip.cycle",
                WirelessLinkStatus.seconds(settings.intervalTicks(kind)));
        }
        LinkLossRates rates = displayed();
        if (settings == null || rates == null)
            return StatCollector.translateToLocal("gtswn.storage.tooltip.cost_pending");
        boolean cell = kind.isAe();
        int amount = cell ? 200 : 360;
        if (settings.unitsPerEu(kind) <= 0)
            return StatCollector.translateToLocal("gtswn.storage.tooltip.no_conversion");
        return StatCollector.translateToLocalFormatted(
            "gtswn.storage.tooltip.cost",
            amount,
            cell ? "AE" : "RF",
            WirelessStoragePower.cost(BigDecimal.valueOf(amount), settings.unitsPerEu(kind), rates.secondaryDownlink));
    }

    private static LinkLossRates displayed() {
        return GTSimpleWirelessNetwork.proxy == null ? LinkLossRates.configured()
            : GTSimpleWirelessNetwork.proxy.displayedLinkLossRates();
    }

    private static String format(boolean uplink, Float rate) {
        String percent = rate == null ? "…" : WirelessLinkStatus.percent(rate);
        return StatCollector.translateToLocalFormatted(
            uplink ? "gtswn.link_dynamo.loss.uplink" : "gtswn.link_dynamo.loss.downlink",
            percent);
    }
}
