// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.enderio.storage;

/** Flush pending conduit transfers before Ender IO serializes a member or its drop. */
public interface WirelessCapBankNetworkAccess {

    void gtswn$flushWirelessShares();
}
