// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.device;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.jqwik.api.constraints.StringLength;

import com.miaokatze.gtswn.common.device.DeviceTerminalDeltaCodec.Encoded;
import com.miaokatze.gtswn.network.PacketSyncDeviceTerminalData.Entry;

/**
 * Wave 6A property-based proofs for {@link DeviceTerminalDeltaCodec}:
 * {@code -0.0D} residual canonicalization, valid surrogate-pair round-trip, malformed surrogate/UTF-8 rejection,
 * and pre-indexed {@code indexBase} equivalence.
 */
class DeviceTerminalDeltaCodecPropertyTest {

    private static Entry makeRow(int id, long instIn, double avgIn, double avgOut, String name, String displayName) {
        return new Entry(
            "0:" + id + ":64:" + id,
            name,
            (byte) 1,
            (byte) 0,
            instIn,
            50L + id,
            avgIn,
            avgOut,
            0,
            id,
            64,
            id,
            "in",
            "out",
            123,
            (byte) 1,
            (byte) 1,
            displayName,
            (byte) 10,
            true,
            (byte) 3,
            (byte) 0);
    }

    @Property(tries = 200)
    void negativeZeroAvgRatesCanonicalizeToPositiveZeroInFullAndDelta(
        @ForAll @IntRange(min = 1, max = 100) int id,
        @ForAll boolean negIn,
        @ForAll boolean negOut) {
        double inVal = negIn ? -0.0D : 0.0D;
        double outVal = negOut ? -0.0D : 0.0D;
        Entry raw = makeRow(id, 100L + id, inVal, outVal, "Machine-" + id, "Alias-" + id);

        Encoded full = DeviceTerminalDeltaCodec.encode(null, Collections.singletonList(raw));
        List<Entry> decoded = DeviceTerminalDeltaCodec.decode(null, false, full.bytes);
        assertEquals(1, decoded.size());
        assertEquals(0L, Double.doubleToRawLongBits(decoded.get(0).avgIn), "avgIn must canonicalize -0.0D to +0.0D");
        assertEquals(0L, Double.doubleToRawLongBits(decoded.get(0).avgOut), "avgOut must canonicalize -0.0D to +0.0D");

        // Subsequent delta with +0.0D must also decode to exact +0.0D
        Entry canonical = makeRow(id, 100L + id, 0.0D, 0.0D, "Machine-" + id, "Alias-" + id);
        Encoded delta = DeviceTerminalDeltaCodec.encode(decoded, Collections.singletonList(canonical));
        List<Entry> decodedDelta = DeviceTerminalDeltaCodec.decode(decoded, delta.delta, delta.bytes);
        assertEquals(0L, Double.doubleToRawLongBits(decodedDelta.get(0).avgIn));
        assertEquals(0L, Double.doubleToRawLongBits(decodedDelta.get(0).avgOut));
    }

    @Property(tries = 200)
    void surrogatePairsRoundTripThroughFullAndDeltaCodec(
        @ForAll @IntRange(min = 1, max = 500) int id,
        @ForAll @StringLength(min = 0, max = 12) String asciiSuffix,
        @ForAll @LongRange(min = 0L, max = 1_000_000L) long instIn) {
        String safeSuffix = asciiSuffix.replaceAll("[^a-zA-Z0-9_-]", "x");
        String withEmoji = "\uD83D\uDD0B\u26A1" + safeSuffix;
        Entry base = makeRow(id, 100L + id, 1.5D, 2.5D, withEmoji, "\uD83D\uDE80" + safeSuffix);
        Entry nextWithIn = makeRow(id, instIn, 1.5D, 3.5D, withEmoji, "\uD83D\uDE80" + safeSuffix);

        Encoded full = DeviceTerminalDeltaCodec.encode(null, Collections.singletonList(base));
        List<Entry> decodedBase = DeviceTerminalDeltaCodec.decode(null, false, full.bytes);
        assertEquals(base.name, decodedBase.get(0).name);
        assertEquals(base.displayName, decodedBase.get(0).displayName);

        Encoded delta = DeviceTerminalDeltaCodec.encode(decodedBase, Collections.singletonList(nextWithIn));
        List<Entry> decodedNext = DeviceTerminalDeltaCodec.decode(decodedBase, delta.delta, delta.bytes);
        assertEquals(nextWithIn.name, decodedNext.get(0).name);
        assertEquals(nextWithIn.displayName, decodedNext.get(0).displayName);
        assertEquals(instIn, decodedNext.get(0).instIn);
    }

    @Property(tries = 200)
    void unpairedSurrogatesAndMalformedUtf8AreRejected(
        @ForAll @IntRange(min = 0xD800, max = 0xDFFF) int loneSurrogate) throws Exception {
        String bad = "prefix" + (char) loneSurrogate + "suffix";
        // Entry normalizes displayName (stripping lone surrogates) so it round-trips cleanly
        Entry sanitizedDisplay = makeRow(1, 100L, 0.0D, 0.0D, "ValidName", bad);
        Encoded ok = DeviceTerminalDeltaCodec.encode(null, Collections.singletonList(sanitizedDisplay));
        List<Entry> decodedOk = DeviceTerminalDeltaCodec.decode(null, false, ok.bytes);
        assertEquals(1, decodedOk.size());
        assertEquals(sanitizedDisplay.displayName, decodedOk.get(0).displayName);

        // Unsanitized lone surrogate in name is rejected by encode
        Entry badName = makeRow(1, 100L, 0.0D, 0.0D, bad, "ValidAlias");
        assertThrows(
            IllegalArgumentException.class,
            () -> DeviceTerminalDeltaCodec.encode(null, Collections.singletonList(badName)));

        // Malformed UTF-8 (e.g. CESU-8 encoded lone surrogate 0xED 0xA0 0x80) in wire dictionary is rejected
        java.io.ByteArrayOutputStream raw = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream out = new java.io.DataOutputStream(raw);
        out.writeByte(3); // schema
        out.writeShort(0); // 0 rows
        out.writeShort(1); // 1 dictionary string
        out.writeShort(3);
        out.write(new byte[] { (byte) 0xED, (byte) 0xA0, (byte) 0x80 });
        assertThrows(
            IllegalArgumentException.class,
            () -> DeviceTerminalDeltaCodec.decode(null, false, raw.toByteArray()));
    }

    @Property(tries = 200)
    void preIndexedBaseMatchesUnindexedDeltaEncode(
        @ForAll @IntRange(min = 1, max = 16) int rowCount,
        @ForAll @IntRange(min = 0, max = 15) int mutatedIndex) {
        List<Entry> base = new ArrayList<>(rowCount);
        List<Entry> target = new ArrayList<>(rowCount);
        int mut = mutatedIndex % rowCount;
        for (int i = 0; i < rowCount; i++) {
            base.add(makeRow(i, 100L + i, i * 1.0D, i * 0.5D, "N" + i, "D" + i));
            target.add(makeRow(i, 100L + i, i == mut ? i + 99.0D : i * 1.0D, i * 0.5D, "N" + i, "D" + i));
        }
        Map<String, Integer> indices = DeviceTerminalDeltaCodec.indexBase(base);
        Encoded a = DeviceTerminalDeltaCodec.encode(base, target);
        Encoded b = DeviceTerminalDeltaCodec.encode(base, indices, target);
        assertEquals(a.delta, b.delta);
        assertArrayEquals(a.bytes, b.bytes);
    }
}
