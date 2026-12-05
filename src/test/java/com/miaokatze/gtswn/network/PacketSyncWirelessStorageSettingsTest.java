// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class PacketSyncWirelessStorageSettingsTest {

    @Test
    public void intervalsStayIndependentOnTheWire() {
        WirelessStorageSettings server = new WirelessStorageSettings(1600, 7, 11, 17, 23, 2, 3.6);
        PacketSyncWirelessStorageSettings packet = new PacketSyncWirelessStorageSettings(server);
        ByteBuf buffer = Unpooled.buffer();
        try {
            packet.toBytes(buffer);
            assertEquals(36, buffer.readableBytes());
            PacketSyncWirelessStorageSettings received = new PacketSyncWirelessStorageSettings();
            received.fromBytes(buffer.duplicate());
            assertEquals(1600, received.settings.dynamoIntervalTicks);
            assertEquals(7, received.settings.intervalTicks(WirelessStorageKind.ENERGY_CELL));
            assertEquals(11, received.settings.intervalTicks(WirelessStorageKind.CAPACITOR_BANK));
            assertEquals(17, received.settings.intervalTicks(WirelessStorageKind.VIBRANT_CAPACITOR_BANK));
            assertEquals(23, received.settings.intervalTicks(WirelessStorageKind.DENSE_ENERGY_CELL));
            assertEquals(2, received.settings.aePerEu, 0);
            assertEquals(3.6, received.settings.rfPerEu, 0);
            received.fromBytes(buffer.slice(0, 35));
            assertNull(received.settings);
            buffer.setInt(8, 0);
            received.fromBytes(buffer.duplicate());
            assertNull(received.settings);
        } finally {
            buffer.release();
        }
    }
}
