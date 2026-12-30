// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.NetworkManager;

import org.junit.Test;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;
import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.main.ClientProxy;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;

public class PacketSyncWirelessStorageSettingsTest {

    @Test
    public void intervalsStayIndependentOnTheWire() {
        WirelessStorageSettings server = new WirelessStorageSettings(1600, 7, 11, 17, 23, 2, 3.6, 139);
        ByteBuf legacy = Unpooled.buffer();
        ByteBuf current = Unpooled.buffer();
        try {
            new PacketSyncWirelessStorageSettings(server, false).toBytes(legacy);
            new PacketSyncWirelessStorageSettings(server).toBytes(current);
            assertEquals(36, legacy.readableBytes());
            assertEquals(40, current.readableBytes());
            assertEquals(legacy, current.slice(0, 36));
            PacketSyncWirelessStorageSettings received = new PacketSyncWirelessStorageSettings();
            received.fromBytes(legacy.duplicate());
            assertEquals(1600, received.settings.dynamoIntervalTicks);
            assertEquals(0, received.settings.nodeIntervalTicks);
            received.fromBytes(current.duplicate());
            assertEquals(1600, received.settings.dynamoIntervalTicks);
            assertEquals(139, received.settings.nodeIntervalTicks);
            assertEquals(7, received.settings.intervalTicks(WirelessStorageKind.ENERGY_CELL));
            assertEquals(11, received.settings.intervalTicks(WirelessStorageKind.CAPACITOR_BANK));
            assertEquals(17, received.settings.intervalTicks(WirelessStorageKind.VIBRANT_CAPACITOR_BANK));
            assertEquals(23, received.settings.intervalTicks(WirelessStorageKind.DENSE_ENERGY_CELL));
            assertEquals(2, received.settings.aePerEu, 0);
            assertEquals(3.6, received.settings.rfPerEu, 0);
            received.fromBytes(current.slice(0, 35));
            assertNull(received.settings);
            received.fromBytes(current.slice(0, 39));
            assertNull(received.settings);
            current.setInt(36, 0);
            received.fromBytes(current.duplicate());
            assertNull(received.settings);
            legacy.setInt(8, 0);
            received.fromBytes(legacy.duplicate());
            assertNull(received.settings);
        } finally {
            current.release();
            legacy.release();
        }
    }

    @Test
    public void periodsFollowTheNetworkConnectionAcrossDimensionChangesAndReconnects() {
        ClientProxy client = new ClientProxy();
        NetworkManager oldNetwork = new NetworkManager(true), newNetwork = new NetworkManager(true);
        EmbeddedChannel oldChannel = new EmbeddedChannel(oldNetwork), newChannel = new EmbeddedChannel(newNetwork);
        try {
            NetHandlerPlayClient oldServer = new NetHandlerPlayClient(null, null, oldNetwork);
            NetHandlerPlayClient newServer = new NetHandlerPlayClient(null, null, newNetwork);
            WirelessStorageSettings oldSettings = new WirelessStorageSettings(17, 13, 9, 5, 1, 2, 4, 42);
            WirelessStorageSettings newSettings = new WirelessStorageSettings(18, 14, 10, 6, 2, 2, 4, 43);
            client.receiveWirelessStorageSettings(oldSettings, oldServer);
            assertNull(
                newChannel.attr(PacketSyncWirelessStorageSettings.CONNECTION_SETTINGS)
                    .get());
            client.receiveWirelessStorageSettings(newSettings, newServer);
            client.receiveWirelessStorageSettings(oldSettings, oldServer);
            NetHandlerPlayClient sameConnection = new NetHandlerPlayClient(null, null, newNetwork);
            assertSame(
                newSettings,
                sameConnection.getNetworkManager()
                    .channel()
                    .attr(PacketSyncWirelessStorageSettings.CONNECTION_SETTINGS)
                    .get());
        } finally {
            oldChannel.finish();
            newChannel.finish();
        }
    }
}
