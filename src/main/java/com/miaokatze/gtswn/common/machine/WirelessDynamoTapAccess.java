// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine;

/** The transformer's tap element and final cross-hatch check must agree on the same winding tier. */
public interface WirelessDynamoTapAccess {

    byte gtswn$wirelessTapTier(int inputTier);
}
