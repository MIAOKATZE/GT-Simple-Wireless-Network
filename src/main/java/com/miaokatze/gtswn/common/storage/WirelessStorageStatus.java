// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.storage;

/** Server-side values from the native cell or its capacitor bank network. */
public interface WirelessStorageStatus {

    WirelessStorageKind wirelessKind();

    Number wirelessStored();

    Number wirelessCapacity();

    long wirelessTicksRemaining();
}
