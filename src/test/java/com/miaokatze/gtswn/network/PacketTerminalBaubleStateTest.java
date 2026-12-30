// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import static org.junit.Assert.*;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.miaokatze.gtswn.common.baubles.TerminalBaubles;
import com.miaokatze.gtswn.common.items.WirelessEnergyTap;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class PacketTerminalBaubleStateTest {

    @Test
    public void teamHintsCarryOnlyBoundedCountsAndNoStack() {
        int acquired = PacketTerminalBaubleState.TEAM_ENTRY;
        int linked = PacketTerminalBaubleState.TEAM_LINK;
        for (int index = 0; index < 256; index++) {
            assertEquals(index == 0 ? acquired : -1, roundTrip(acquired, index, -1, false));
            assertEquals(index < 10 ? linked : -1, roundTrip(linked, index, -1, false));
        }
        assertEquals(-1, roundTrip(linked, 0, 2, false));
        assertEquals(-1, roundTrip(acquired, 0, -1, true));
    }

    private static int roundTrip(int action, int value, int slot, boolean extraByte) {
        ByteBuf packet = Unpooled.buffer();
        try {
            new PacketTerminalBaubleState(action, value, slot, null).toBytes(packet);
            if (extraByte) packet.writeByte(0);
            PacketTerminalBaubleState decoded = new PacketTerminalBaubleState();
            decoded.fromBytes(packet);
            assertNull(decoded.stack);
            if (decoded.action != -1) {
                assertEquals(value, decoded.selection);
                assertEquals(-1, decoded.heldSlot);
            }
            return decoded.action;
        } finally {
            packet.release();
        }
    }

    @Test
    public void borrowedSessionPayloadPreservesCategoryAndCopiesAuthoritativeStack() {
        ItemStack original = new ItemStack(new WirelessEnergyTap());
        original.stackTagCompound = new NBTTagCompound();
        original.stackTagCompound.setInteger("OutputMode", 1);
        PacketTerminalBaubleState state = new PacketTerminalBaubleState(
            PacketTerminalBaubleState.SESSION,
            1,
            6,
            original);
        assertEquals(6, state.heldSlot);
        assertEquals(1, state.selection);
        assertNotSame(original, state.stack);
        assertEquals(1, TerminalBaubles.category(state.stack));
        original.stackTagCompound.setInteger("OutputMode", 2);
        assertEquals(1, state.stack.stackTagCompound.getInteger("OutputMode"));
    }
}
