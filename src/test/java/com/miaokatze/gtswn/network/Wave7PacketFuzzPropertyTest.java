// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.jqwik.api.constraints.Size;

import cpw.mods.fml.common.network.ByteBufUtils;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

/**
 * Wave 7 Lane B2 property-based fuzz and roundtrip proofs for hardened network packets:
 * <ul>
 * <li>{@link PacketUpdateNetworkInfoPanelConfig}</li>
 * <li>{@link PacketDeviceLinkAction}</li>
 * <li>{@link PacketRequestWirelessEU}</li>
 * <li>{@link PacketSetQuantumNetworkColor}</li>
 * <li>{@link PacketSyncPortableMonitor}</li>
 * <li>{@link PacketSyncPortableHistory}</li>
 * </ul>
 */
class Wave7PacketFuzzPropertyTest {

    private static final int HISTORY_MAGIC = 0x50574831;

    @Provide
    Arbitrary<String> validChartConfigs() {
        return Arbitraries.strings()
            .withCharRange(' ', '~')
            .withChars('\n', '\t', '中', '文', '电')
            .ofMinLength(0)
            .ofMaxLength(512);
    }

    @Property(tries = 200)
    void randomBytesNeverThrowAcrossAllSixPackets(@ForAll @Size(min = 0, max = 512) List<Byte> rawBytes)
        throws Exception {
        byte[] payload = toByteArray(rawBytes);

        PacketUpdateNetworkInfoPanelConfig panelConfig = new PacketUpdateNetworkInfoPanelConfig();
        assertDoesNotThrow(() -> panelConfig.fromBytes(Unpooled.wrappedBuffer(payload)));
        if (!getBoolean(panelConfig, "valid")) {
            assertEquals("", getObject(panelConfig, "chartConfig"));
        }

        PacketDeviceLinkAction linkAction = new PacketDeviceLinkAction();
        assertDoesNotThrow(() -> linkAction.fromBytes(Unpooled.wrappedBuffer(payload)));

        PacketRequestWirelessEU wirelessEu = new PacketRequestWirelessEU();
        assertDoesNotThrow(() -> wirelessEu.fromBytes(Unpooled.wrappedBuffer(payload)));
        if (getObject(wirelessEu, "ownerUUID") == null) {
            assertEquals(0L, wirelessEu.requestToken);
        }

        PacketSetQuantumNetworkColor quantumColor = new PacketSetQuantumNetworkColor();
        assertDoesNotThrow(() -> quantumColor.fromBytes(Unpooled.wrappedBuffer(payload)));
        int expectedColor = payload.length == 1 ? (payload[0] & 0xFF) : -1;
        assertEquals(expectedColor, getInt(quantumColor, "color"));

        PacketSyncPortableMonitor portableMonitor = new PacketSyncPortableMonitor();
        assertDoesNotThrow(() -> portableMonitor.fromBytes(Unpooled.wrappedBuffer(payload)));
        if (!portableMonitor.valid) {
            assertTrue(portableMonitor.panels.isEmpty());
        }

        PacketSyncPortableHistory portableHistory = new PacketSyncPortableHistory();
        assertDoesNotThrow(() -> portableHistory.fromBytes(Unpooled.wrappedBuffer(payload)));
        if (!portableHistory.valid) {
            assertNull(portableHistory.snapshot);
        }
    }

    @Property(tries = 200)
    void adversarialLengthHeadersAndTruncatedMagicStreamsFailClosed(
        @ForAll @IntRange(min = 4097, max = 65535) int hugeLength,
        @ForAll @Size(min = 0, max = 64) List<Byte> tailBytes) throws Exception {
        byte[] tail = toByteArray(tailBytes);

        // 1. PacketUpdateNetworkInfoPanelConfig with huge VarInt string length header
        ByteBuf panelBuf = Unpooled.buffer();
        try {
            panelBuf.writeInt(1);
            panelBuf.writeInt(2);
            panelBuf.writeInt(3);
            panelBuf.writeInt(PacketUpdateNetworkInfoPanelConfig.ACTION_CHART_CONFIG);
            ByteBufUtils.writeVarInt(panelBuf, hugeLength, 3);
            panelBuf.writeBytes(tail);
            PacketUpdateNetworkInfoPanelConfig panelConfig = new PacketUpdateNetworkInfoPanelConfig();
            assertDoesNotThrow(() -> panelConfig.fromBytes(panelBuf));
            assertFalse(getBoolean(panelConfig, "valid"));
            assertEquals("", getObject(panelConfig, "chartConfig"));
        } finally {
            panelBuf.release();
        }

        // 2. PacketDeviceLinkAction with huge VarInt key length header
        ByteBuf linkBuf = Unpooled.buffer();
        try {
            linkBuf.writeLong(1L);
            linkBuf.writeLong(2L);
            ByteBufUtils.writeVarInt(linkBuf, hugeLength, 3);
            linkBuf.writeBytes(tail);
            linkBuf.writeInt(0);
            linkBuf.writeLong(1L);
            linkBuf.writeByte(1);
            PacketDeviceLinkAction linkAction = new PacketDeviceLinkAction();
            assertDoesNotThrow(() -> linkAction.fromBytes(linkBuf));
            assertFalse(linkAction.valid);
        } finally {
            linkBuf.release();
        }

        // 3. PacketRequestWirelessEU with huge VarInt owner length header
        ByteBuf euBuf = Unpooled.buffer();
        try {
            ByteBufUtils.writeVarInt(euBuf, hugeLength, 3);
            euBuf.writeBytes(tail);
            PacketRequestWirelessEU wirelessEu = new PacketRequestWirelessEU();
            assertDoesNotThrow(() -> wirelessEu.fromBytes(euBuf));
            assertNull(getObject(wirelessEu, "ownerUUID"));
            assertEquals(0L, wirelessEu.requestToken);
        } finally {
            euBuf.release();
        }

        // 4. PacketSyncPortableMonitor with valid magic + protocol + huge/truncated body
        ByteBuf monitorBuf = Unpooled.buffer();
        try {
            monitorBuf.writeInt(PacketRequestPortableMonitor.PROTOCOL_MAGIC);
            monitorBuf.writeByte(PacketRequestPortableMonitor.PROTOCOL);
            monitorBuf.writeLong(1L);
            monitorBuf.writeLong(2L);
            monitorBuf.writeInt(1);
            monitorBuf.writeInt(0);
            monitorBuf.writeLong(1L);
            monitorBuf.writeByte(0);
            monitorBuf.writeByte(0xFF); // Exceeds MonitorBindings.MAX_PANELS
            monitorBuf.writeBytes(tail);
            PacketSyncPortableMonitor portableMonitor = new PacketSyncPortableMonitor();
            assertDoesNotThrow(() -> portableMonitor.fromBytes(monitorBuf));
            assertFalse(portableMonitor.valid);
            assertTrue(portableMonitor.panels.isEmpty());
        } finally {
            monitorBuf.release();
        }

        // 5. PacketSyncPortableHistory with valid magic + overlong inner length header
        ByteBuf historyBuf = Unpooled.buffer();
        try {
            historyBuf.writeInt(HISTORY_MAGIC);
            historyBuf.writeInt(Integer.MAX_VALUE - hugeLength);
            historyBuf.writeBytes(tail);
            PacketSyncPortableHistory portableHistory = new PacketSyncPortableHistory();
            assertDoesNotThrow(() -> portableHistory.fromBytes(historyBuf));
            assertFalse(portableHistory.valid);
            assertNull(portableHistory.snapshot);
        } finally {
            historyBuf.release();
        }
    }

    @Property(tries = 200)
    void oversizedPayloadsAboveHardBoundsAreRejectedWithoutThrowing(
        @ForAll @IntRange(min = 1, max = 128) int extraBytes, @ForAll byte fillByte) throws Exception {
        byte[] overPanel = new byte[16 + 2 + 4096 + extraBytes];
        fill(overPanel, fillByte);
        PacketUpdateNetworkInfoPanelConfig panelConfig = new PacketUpdateNetworkInfoPanelConfig();
        assertDoesNotThrow(() -> panelConfig.fromBytes(Unpooled.wrappedBuffer(overPanel)));
        assertFalse(getBoolean(panelConfig, "valid"));

        byte[] overLink = new byte[16 + 2 + 192 + 4 + 8 + 1 + extraBytes];
        fill(overLink, fillByte);
        PacketDeviceLinkAction linkAction = new PacketDeviceLinkAction();
        assertDoesNotThrow(() -> linkAction.fromBytes(Unpooled.wrappedBuffer(overLink)));
        assertFalse(linkAction.valid);

        byte[] overEu = new byte[2 + 256 + 8 + extraBytes];
        fill(overEu, fillByte);
        PacketRequestWirelessEU wirelessEu = new PacketRequestWirelessEU();
        assertDoesNotThrow(() -> wirelessEu.fromBytes(Unpooled.wrappedBuffer(overEu)));
        assertNull(getObject(wirelessEu, "ownerUUID"));
        assertEquals(0L, wirelessEu.requestToken);

        byte[] overColor = new byte[1 + extraBytes];
        fill(overColor, fillByte);
        PacketSetQuantumNetworkColor quantumColor = new PacketSetQuantumNetworkColor();
        assertDoesNotThrow(() -> quantumColor.fromBytes(Unpooled.wrappedBuffer(overColor)));
        assertEquals(-1, getInt(quantumColor, "color"));
    }

    @Property(tries = 200)
    void packetUpdateNetworkInfoPanelConfigRoundtripAndTruncation(@ForAll int x, @ForAll int y, @ForAll int z,
        @ForAll boolean aeConfig, @ForAll("validChartConfigs") String chartConfig,
        @ForAll @IntRange(min = 0, max = 15) int shortTruncateLen) throws Exception {
        PacketUpdateNetworkInfoPanelConfig original = new PacketUpdateNetworkInfoPanelConfig(
            x,
            y,
            z,
            chartConfig,
            aeConfig);
        ByteBuf wire = Unpooled.buffer();
        try {
            original.toBytes(wire);
            byte[] encoded = new byte[wire.readableBytes()];
            wire.getBytes(wire.readerIndex(), encoded);

            PacketUpdateNetworkInfoPanelConfig decoded = new PacketUpdateNetworkInfoPanelConfig();
            decoded.fromBytes(Unpooled.wrappedBuffer(encoded));

            assertTrue(getBoolean(decoded, "valid"));
            assertEquals(x, getInt(decoded, "x"));
            assertEquals(y, getInt(decoded, "y"));
            assertEquals(z, getInt(decoded, "z"));
            int expectedAction = aeConfig ? PacketUpdateNetworkInfoPanelConfig.ACTION_AE_CHART_CONFIG
                : PacketUpdateNetworkInfoPanelConfig.ACTION_CHART_CONFIG;
            assertEquals(expectedAction, getInt(decoded, "action"));
            assertEquals(chartConfig, getObject(decoded, "chartConfig"));

            // Truncation below MIN_PAYLOAD_BYTES (16) must always fail closed
            PacketUpdateNetworkInfoPanelConfig truncated = new PacketUpdateNetworkInfoPanelConfig();
            assertDoesNotThrow(() -> truncated.fromBytes(Unpooled.wrappedBuffer(encoded, 0, shortTruncateLen)));
            assertFalse(getBoolean(truncated, "valid"));

            // Appending trailing garbage must fail closed
            byte[] withTrailing = new byte[encoded.length + 1];
            System.arraycopy(encoded, 0, withTrailing, 0, encoded.length);
            withTrailing[encoded.length] = 0x7F;
            PacketUpdateNetworkInfoPanelConfig trailing = new PacketUpdateNetworkInfoPanelConfig();
            assertDoesNotThrow(() -> trailing.fromBytes(Unpooled.wrappedBuffer(withTrailing)));
            assertFalse(getBoolean(trailing, "valid"));
        } finally {
            wire.release();
        }
    }

    @Property(tries = 200)
    void packetDeviceLinkActionRoundtripAndTruncation(@ForAll long msb, @ForAll long lsb,
        @ForAll @IntRange(min = -1000, max = 1000) int dim, @ForAll @IntRange(min = -100000, max = 100000) int x,
        @ForAll @IntRange(min = 0, max = 255) int y, @ForAll @IntRange(min = -100000, max = 100000) int z,
        @ForAll @IntRange(min = 0, max = 32767) int meta, @ForAll @LongRange(min = 1L, max = Long.MAX_VALUE) long reqId,
        @ForAll boolean desiredState) {
        UUID terminalId = new UUID(msb, lsb);
        String key = dim + ":" + x + ":" + y + ":" + z;
        PacketDeviceLinkAction original = new PacketDeviceLinkAction(terminalId, key, meta, reqId, desiredState);

        ByteBuf wire = Unpooled.buffer();
        try {
            original.toBytes(wire);
            byte[] encoded = new byte[wire.readableBytes()];
            wire.getBytes(wire.readerIndex(), encoded);

            PacketDeviceLinkAction decoded = new PacketDeviceLinkAction();
            decoded.fromBytes(Unpooled.wrappedBuffer(encoded));

            assertTrue(decoded.valid);
            assertEquals(terminalId, decoded.terminalId);
            assertEquals(key, decoded.key);
            assertEquals(meta, decoded.meta);
            assertEquals(reqId, decoded.requestId);
            assertEquals(desiredState, decoded.desiredState);

            // Any strict prefix must fail closed without throwing
            int cut = encoded.length - 1;
            PacketDeviceLinkAction truncated = new PacketDeviceLinkAction();
            assertDoesNotThrow(() -> truncated.fromBytes(Unpooled.wrappedBuffer(encoded, 0, cut)));
            assertFalse(truncated.valid);

            // Any trailing byte must fail closed
            byte[] extended = new byte[encoded.length + 1];
            System.arraycopy(encoded, 0, extended, 0, encoded.length);
            PacketDeviceLinkAction trailing = new PacketDeviceLinkAction();
            assertDoesNotThrow(() -> trailing.fromBytes(Unpooled.wrappedBuffer(extended)));
            assertFalse(trailing.valid);
        } finally {
            wire.release();
        }
    }

    @Property(tries = 200)
    void packetRequestWirelessEURoundtripAndTokenValidation(@ForAll long msb, @ForAll long lsb,
        @ForAll boolean includeToken, @ForAll @LongRange(min = 1L, max = Long.MAX_VALUE) long positiveToken)
        throws Exception {
        String ownerUuid = new UUID(msb, lsb).toString();
        long token = includeToken ? positiveToken : 0L;
        PacketRequestWirelessEU original = includeToken ? new PacketRequestWirelessEU(ownerUuid, token)
            : new PacketRequestWirelessEU(ownerUuid);

        ByteBuf wire = Unpooled.buffer();
        try {
            original.toBytes(wire);
            byte[] encoded = new byte[wire.readableBytes()];
            wire.getBytes(wire.readerIndex(), encoded);

            PacketRequestWirelessEU decoded = new PacketRequestWirelessEU();
            decoded.fromBytes(Unpooled.wrappedBuffer(encoded));

            assertEquals(ownerUuid, getObject(decoded, "ownerUUID"));
            assertEquals(token, decoded.requestToken);

            // Trailing 1..7 bytes must be rejected
            byte[] badTrailing = new byte[encoded.length + 3];
            System.arraycopy(encoded, 0, badTrailing, 0, encoded.length);
            PacketRequestWirelessEU rejected = new PacketRequestWirelessEU();
            assertDoesNotThrow(() -> rejected.fromBytes(Unpooled.wrappedBuffer(badTrailing)));
            assertNull(getObject(rejected, "ownerUUID"));
            assertEquals(0L, rejected.requestToken);

            // Negative or zero trailing token must be rejected
            ByteBuf badTokenBuf = Unpooled.buffer();
            try {
                byte[] ownerBytes = ownerUuid.getBytes(StandardCharsets.UTF_8);
                ByteBufUtils.writeVarInt(badTokenBuf, ownerBytes.length, 2);
                badTokenBuf.writeBytes(ownerBytes);
                badTokenBuf.writeLong(-positiveToken);
                PacketRequestWirelessEU badToken = new PacketRequestWirelessEU();
                assertDoesNotThrow(() -> badToken.fromBytes(badTokenBuf));
                assertNull(getObject(badToken, "ownerUUID"));
                assertEquals(0L, badToken.requestToken);
            } finally {
                badTokenBuf.release();
            }
        } finally {
            wire.release();
        }
    }

    @Property(tries = 200)
    void packetSetQuantumNetworkColorRoundtrip(@ForAll @IntRange(min = 0, max = 255) int color) throws Exception {
        PacketSetQuantumNetworkColor original = new PacketSetQuantumNetworkColor(color);
        ByteBuf wire = Unpooled.buffer();
        try {
            original.toBytes(wire);
            PacketSetQuantumNetworkColor decoded = new PacketSetQuantumNetworkColor();
            decoded.fromBytes(wire);
            assertEquals(color, getInt(decoded, "color"));
        } finally {
            wire.release();
        }
    }

    private static byte[] toByteArray(List<Byte> bytes) {
        byte[] out = new byte[bytes.size()];
        for (int i = 0; i < bytes.size(); i++) out[i] = bytes.get(i);
        return out;
    }

    private static void fill(byte[] array, byte value) {
        for (int i = 0; i < array.length; i++) array[i] = value;
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static boolean getBoolean(Object target, String name) throws Exception {
        return field(target.getClass(), name).getBoolean(target);
    }

    private static int getInt(Object target, String name) throws Exception {
        return field(target.getClass(), name).getInt(target);
    }

    private static Object getObject(Object target, String name) throws Exception {
        return field(target.getClass(), name).get(target);
    }
}
