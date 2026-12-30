// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.mm;

import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.quantum.QuantumNodeCablePart;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;

import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;

/** MM accounts for side parts normally. QuantumCopy restores the free core and its binding. */
public final class AEPartCopy {

    private AEPartCopy() {}

    public static IPart transferablePart(IPartHost host, ForgeDirection side) {
        return filterTransferablePart(host.getPart(side), side);
    }

    public static IPart filterTransferablePart(IPart part, ForgeDirection side) {
        return side == ForgeDirection.UNKNOWN
            && (part instanceof QuantumNodePart || part instanceof QuantumNodeCablePart) ? null : part;
    }
}
