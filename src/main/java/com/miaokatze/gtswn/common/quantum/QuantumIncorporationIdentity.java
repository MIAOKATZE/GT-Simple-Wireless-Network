// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

/** Persistent per-tile identity supplied by the Minecraft TileEntity mixin. */
public interface QuantumIncorporationIdentity {

    String gtswn$getIncorporationIdentity();

    void gtswn$setIncorporationIdentity(String identity);
}
