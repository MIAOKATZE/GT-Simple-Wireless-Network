// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import org.junit.Test;

import com.miaokatze.gtswn.network.PacketSyncQuantumIncorporationState.Position;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class QuantumIncorporationDeltaTest {

    private static PacketSyncQuantumIncorporationState snapshot(Position... positions) {
        return new PacketSyncQuantumIncorporationState(-1, -2, 3, Arrays.asList(positions));
    }

    @Test
    public void highAndLowPositionsWithEqualLowBitsRemainIndependentAcrossFullAndDeltaFrames() {
        ByteBuf buf = Unpooled.buffer();
        try {
            Position low = new Position(0xffff, new UUID(1, 2), 3);
            Position high = new Position((3583 << 8) | 255, new UUID(3, 4), 15);
            snapshot(low).toBytes(buf);
            assertEquals(16 + 19, buf.readableBytes());
            assertEquals(1, buf.getInt(12));
            buf.clear();
            snapshot(low, high).toBytes(buf);
            PacketSyncQuantumIncorporationState full = new PacketSyncQuantumIncorporationState();
            full.fromBytes(buf);
            assertTrue(full.isValid());
            assertEquals(
                high.local,
                full.getPositions()
                    .get(1).local);
            assertEquals(
                high.color,
                full.getPositions()
                    .get(1).color);

            buf.clear();
            new PacketQuantumIncorporationDelta(full, snapshot(low), 1, 2).toBytes(buf);
            PacketQuantumIncorporationDelta update = new PacketQuantumIncorporationDelta();
            update.fromBytes(buf);
            assertTrue(update.valid);
            assertEquals(high.local, update.upserts.get(0).local);
            assertEquals(high.identityMost, update.upserts.get(0).identityMost);
            PacketSyncQuantumIncorporationState joined = update.apply(snapshot(low));
            assertEquals(
                2,
                joined.getPositions()
                    .size());

            buf.clear();
            new PacketQuantumIncorporationDelta(snapshot(low), joined, 2, 3).toBytes(buf);
            update.fromBytes(buf);
            assertTrue(update.valid);
            assertEquals(Collections.singletonList(high.local), update.removals);
            PacketSyncQuantumIncorporationState result = update.apply(joined);
            assertEquals(
                1,
                result.getPositions()
                    .size());
            assertEquals(
                low.local,
                result.getPositions()
                    .get(0).local);
            buf.setMedium(38, 1 << 20);
            buf.readerIndex(0);
            update.fromBytes(buf);
            assertFalse(update.valid);

            buf.clear();
            snapshot(high).toBytes(buf);
            buf.setMedium(16, 1 << 20);
            full.fromBytes(buf);
            assertFalse(full.isValid());
        } finally {
            buf.release();
        }
    }

    @Test
    public void acknowledgedDeltaAddsUpdatesRemovesAndClears() {
        Position old = new Position(1, new UUID(1, 2)), kept = new Position(2, new UUID(3, 4));
        Position changed = new Position(2, new UUID(5, 6)), added = new Position(3, new UUID(7, 8));
        PacketSyncQuantumIncorporationState base = snapshot(old, kept), target = snapshot(changed, added);
        PacketQuantumIncorporationDelta delta = new PacketQuantumIncorporationDelta(target, base, 7, 8);
        assertEquals(Collections.singletonList(1), delta.removals);
        assertEquals(2, delta.upserts.size());
        ByteBuf buffer = Unpooled.buffer();
        try {
            delta.toBytes(buffer);
            PacketQuantumIncorporationDelta decoded = new PacketQuantumIncorporationDelta();
            decoded.fromBytes(buffer);
            assertTrue(decoded.valid);
            PacketSyncQuantumIncorporationState applied = decoded.apply(base);
            assertEquals(
                2,
                applied.getPositions()
                    .size());
            assertTrue(
                applied.getPositions()
                    .stream()
                    .anyMatch(p -> p.local == 2 && p.identityMost == 5));
            PacketQuantumIncorporationDelta empty = new PacketQuantumIncorporationDelta(snapshot(), applied, 8, 9);
            assertTrue(
                empty.apply(applied)
                    .getPositions()
                    .isEmpty());
        } finally {
            buffer.release();
        }
    }

    @Test
    public void resetWorksWithoutBaselineAndDeltaDoesNot() {
        PacketSyncQuantumIncorporationState value = snapshot(new Position(6, UUID.randomUUID()));
        PacketQuantumIncorporationDelta reset = new PacketQuantumIncorporationDelta(value, null, 0, 1);
        assertTrue(reset.full);
        assertEquals(
            1,
            reset.apply(null)
                .getPositions()
                .size());
        PacketQuantumIncorporationDelta delta = new PacketQuantumIncorporationDelta(value, value, 1, 2);
        assertNull(delta.apply(null));
    }

    @Test
    public void duplicatePositionsAndTruncationAreRejected() {
        Position same = new Position(1, UUID.randomUUID());
        PacketQuantumIncorporationDelta packet = new PacketQuantumIncorporationDelta(snapshot(same, same), null, 0, 1);
        ByteBuf buffer = Unpooled.buffer();
        try {
            packet.toBytes(buffer);
            PacketQuantumIncorporationDelta decoded = new PacketQuantumIncorporationDelta();
            decoded.fromBytes(buffer);
            assertFalse(decoded.valid);
            buffer.clear();
            packet.toBytes(buffer);
            buffer.writerIndex(buffer.writerIndex() - 1);
            decoded.fromBytes(buffer);
            assertFalse(decoded.valid);
        } finally {
            buffer.release();
        }
    }
}
