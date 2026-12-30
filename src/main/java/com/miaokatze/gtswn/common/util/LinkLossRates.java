// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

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

    public static LinkLossRates configured() {
        return new LinkLossRates(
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
