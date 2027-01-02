// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import com.miaokatze.gtswn.config.Config;

/** Ratios used by a single server, in the same units as the EU accounting helpers. */
public final class LinkLossRates {

    public final float uplink, downlink, secondaryUplink, secondaryDownlink;

    public LinkLossRates(float uplink, float downlink, float secondaryUplink, float secondaryDownlink) {
        this.uplink = uplink;
        this.downlink = downlink;
        this.secondaryUplink = secondaryUplink;
        this.secondaryDownlink = secondaryDownlink;
    }

    private static volatile LinkLossRates fixed;

    public LinkLossRates reduced(int normal, int secondary) {
        float a = (100 - Math.max(0, Math.min(100, normal))) / 100f;
        float b = (100 - Math.max(0, Math.min(100, secondary))) / 100f;
        return new LinkLossRates(uplink * a, downlink * a, secondaryUplink * b, secondaryDownlink * b);
    }

    public static LinkLossRates configured() {
        LinkLossRates current = fixed;
        if (current != null && current.uplink == Config.uplinkLossEU
            && current.downlink == Config.downlinkLossEU
            && current.secondaryUplink == Config.secondaryUplinkLossEU
            && current.secondaryDownlink == Config.secondaryDownlinkLossEU) return current;
        return fixed = new LinkLossRates(
            Config.uplinkLossEU,
            Config.downlinkLossEU,
            Config.secondaryUplinkLossEU,
            Config.secondaryDownlinkLossEU);
    }

    public boolean valid() {
        return uplink >= 0 && uplink <= 1
            && downlink >= 0
            && downlink <= 10
            && secondaryUplink >= 0
            && secondaryUplink <= 1
            && secondaryDownlink >= 0
            && secondaryDownlink <= 10;
    }
}
