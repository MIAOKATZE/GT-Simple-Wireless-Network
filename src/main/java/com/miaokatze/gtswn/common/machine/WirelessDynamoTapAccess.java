// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.machine;

/** The transformer's tap element and final cross-hatch check must agree on the same winding tier. */
public interface WirelessDynamoTapAccess {

    byte gtswn$wirelessTapTier(int inputTier);
}
