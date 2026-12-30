// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import static org.junit.Assert.*;

import java.util.UUID;

import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.NetworkManager;

import org.junit.Test;

import com.miaokatze.gtswn.common.util.LinkLossRates;
import com.miaokatze.gtswn.main.ClientProxy;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;

public class PacketDeviceLinkActionTest {

    @Test
    public void explicitDesiredStateAndExactIdentityRoundTrip() {
        for (boolean desired : new boolean[] { false, true }) {
            PacketDeviceLinkAction original = new PacketDeviceLinkAction(
                UUID.randomUUID(),
                "-1:12:64:3",
                123,
                7,
                desired);
            ByteBuf buffer = Unpooled.buffer();
            original.toBytes(buffer);
            PacketDeviceLinkAction decoded = new PacketDeviceLinkAction();
            decoded.fromBytes(buffer);
            assertTrue(decoded.valid);
            assertEquals(desired, decoded.desiredState);
            assertEquals(original.terminalId, decoded.terminalId);
            assertEquals(original.key, decoded.key);
            assertEquals(123, decoded.meta);
            assertEquals(7, decoded.requestId);
        }
    }

    @Test
    public void truncatedAndNonBooleanPayloadsNeverBecomeActions() {
        PacketDeviceLinkAction request = new PacketDeviceLinkAction(UUID.randomUUID(), "0:1:64:3", 1, 7, true);
        ByteBuf full = Unpooled.buffer();
        request.toBytes(full);
        for (int length = 0; length < full.readableBytes(); length++) {
            PacketDeviceLinkAction decoded = new PacketDeviceLinkAction();
            decoded.fromBytes(full.copy(0, length));
            assertFalse(decoded.valid);
        }
        full.setByte(full.writerIndex() - 1, 2);
        PacketDeviceLinkAction decoded = new PacketDeviceLinkAction();
        decoded.fromBytes(full);
        assertFalse(decoded.valid);
    }

    @Test
    public void autoSettingsRejectUnexpectedActionsOrTrailingBytes() {
        for (byte[] bytes : new byte[][] { {}, { 0 }, { 2, 0 }, { 0, 2 }, { 1, 1, 0 } }) {
            PacketTerminalLinkSettings decoded = new PacketTerminalLinkSettings();
            decoded.fromBytes(Unpooled.wrappedBuffer(bytes));
            assertFalse(decoded.valid);
        }
        PacketTerminalLinkSettings decoded = new PacketTerminalLinkSettings();
        decoded.fromBytes(Unpooled.wrappedBuffer(new byte[] { 1, 1 }));
        assertTrue(decoded.valid);
        assertTrue(decoded.update);
        assertTrue(decoded.enabled);
    }

    @Test
    public void lossSyncPreservesFourIndependentRatiosAndRejectsMalformedPayloads() {
        ByteBuf wire = Unpooled.buffer();
        new PacketSyncLinkLossRates(new LinkLossRates(0.175f, 0.325f, 0.0625f, 1.75f)).toBytes(wire);
        assertEquals(16, wire.readableBytes());
        PacketSyncLinkLossRates decoded = new PacketSyncLinkLossRates();
        decoded.fromBytes(wire.copy());
        assertEquals(0.175f, decoded.rates.uplink, 0);
        assertEquals(0.325f, decoded.rates.downlink, 0);
        assertEquals(0.0625f, decoded.rates.secondaryUplink, 0);
        assertEquals(1.75f, decoded.rates.secondaryDownlink, 0);
        for (ByteBuf invalid : new ByteBuf[] { wire.copy(0, 15), wire.copy()
            .writeByte(0),
            wire.copy()
                .setFloat(0, Float.NaN),
            wire.copy()
                .setFloat(4, 11),
            wire.copy()
                .setFloat(8, 1.1f),
            wire.copy()
                .setFloat(12, -0.1f) }) {
            decoded.fromBytes(invalid);
            assertNull(decoded.rates);
        }
        ByteBuf settings = Unpooled.buffer();
        new PacketSyncTerminalLinkSettings(true).toBytes(settings);
        assertEquals(1, settings.readableBytes());
        PacketSyncTerminalLinkSettings existing = new PacketSyncTerminalLinkSettings();
        existing.fromBytes(settings);
        assertTrue(existing.valid && existing.enabled);
    }

    @Test
    public void lateLossSnapshotStaysOnItsSourceConnectionAndDimensionChangesKeepTheSameRates() {
        ClientProxy client = new ClientProxy();
        NetworkManager first = new NetworkManager(true), second = new NetworkManager(true);
        EmbeddedChannel channelA = new EmbeddedChannel(first), channelB = new EmbeddedChannel(second);
        try {
            NetHandlerPlayClient oldServer = new NetHandlerPlayClient(null, null, first);
            NetHandlerPlayClient newServer = new NetHandlerPlayClient(null, null, second);
            LinkLossRates oldRates = new LinkLossRates(0.02f, 0.03f, 0.04f, 0.05f);
            LinkLossRates newRates = new LinkLossRates(0.15f, 0.25f, 0.35f, 0.45f);
            client.receiveLinkLossRates(oldRates, oldServer);
            assertNull(
                channelB.attr(PacketSyncLinkLossRates.CONNECTION_RATES)
                    .get());
            client.receiveLinkLossRates(newRates, newServer);
            client.receiveLinkLossRates(oldRates, oldServer);
            NetHandlerPlayClient anotherDimension = new NetHandlerPlayClient(null, null, second);
            assertSame(
                newRates,
                anotherDimension.getNetworkManager()
                    .channel()
                    .attr(PacketSyncLinkLossRates.CONNECTION_RATES)
                    .get());
        } finally {
            channelA.finish();
            channelB.finish();
        }
    }
}
