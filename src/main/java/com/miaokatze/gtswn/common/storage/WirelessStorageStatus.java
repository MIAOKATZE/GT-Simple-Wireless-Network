// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.storage;

/** Server-side values from the native cell or its capacitor bank network. */
public interface WirelessStorageStatus {

    java.util.UUID wirelessOwner();

    WirelessStorageKind wirelessKind();

    Number wirelessStored();

    Number wirelessCapacity();

    long wirelessTicksRemaining();
}
