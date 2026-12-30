// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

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
