// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import com.miaokatze.gtswn.common.engineering.EngineeringSnapshot;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;

/** Negotiated typed rows: link power OR quantum anchor fields, never fixed-zero placeholders. */
public final class EngineeringTypedSnapshot implements IMessage {

    public EngineeringSnapshot snapshot;

    public EngineeringTypedSnapshot() {}

    public EngineeringTypedSnapshot(EngineeringSnapshot snapshot) {
        this.snapshot = snapshot;
    }

    @Override
    public void toBytes(ByteBuf b) {
        PacketEngineeringSnapshot.writeSnapshot(b, snapshot, true);
    }

    @Override
    public void fromBytes(ByteBuf b) {
        snapshot = PacketEngineeringSnapshot.readSnapshot(b, true);
    }
}
