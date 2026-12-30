// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.enderio.storage;

/** Flush pending conduit transfers before Ender IO serializes a member or its drop. */
public interface WirelessCapBankNetworkAccess {

    void gtswn$flushWirelessShares();
}
