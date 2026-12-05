// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import java.math.BigDecimal;

import net.minecraft.util.StatCollector;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

public final class LinkLossTooltip {

    private LinkLossTooltip() {}

    public static String[] hatchDescription() {
        return new String[] { StatCollector.translateToLocal("gtswn.link_dynamo.tooltip.purpose"),
            StatCollector.translateToLocal("gtswn.link_dynamo.tooltip.dispatch"), hatchLoss() };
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

    private static LinkLossRates displayed() {
        return GTSimpleWirelessNetwork.proxy == null ? LinkLossRates.configured()
            : GTSimpleWirelessNetwork.proxy.displayedLinkLossRates();
    }

    private static String format(boolean uplink, Float rate) {
        String percent = rate == null ? "…"
            : new BigDecimal(Float.toString(rate)).movePointRight(2)
                .stripTrailingZeros()
                .toPlainString() + "%";
        return StatCollector.translateToLocalFormatted(
            uplink ? "gtswn.link_dynamo.loss.uplink" : "gtswn.link_dynamo.loss.downlink",
            percent);
    }
}
