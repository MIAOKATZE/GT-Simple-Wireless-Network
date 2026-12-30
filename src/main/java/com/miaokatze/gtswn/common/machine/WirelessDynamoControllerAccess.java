// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine;

/** A controller that caches this hatch's working voltage, current, or running cost at formation. */
public interface WirelessDynamoControllerAccess {

    boolean gtswn$containsWirelessDynamo(WirelessLinkDynamoHatch hatch);
}
