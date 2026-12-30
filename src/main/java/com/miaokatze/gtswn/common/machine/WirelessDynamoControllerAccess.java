// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.machine;

/** A controller that caches this hatch's working voltage, current, or running cost at formation. */
public interface WirelessDynamoControllerAccess {

    boolean gtswn$containsWirelessDynamo(WirelessLinkDynamoHatch hatch);
}
