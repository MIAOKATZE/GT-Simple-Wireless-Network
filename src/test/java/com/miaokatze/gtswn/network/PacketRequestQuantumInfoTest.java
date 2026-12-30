// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import static org.junit.Assert.*;

import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

import org.junit.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class PacketRequestQuantumInfoTest {

    @Test
    public void pointedPositionRoundTripsWithNegativeWorldCoordinates() {
        ByteBuf buffer = Unpooled.buffer(), output = Unpooled.buffer();
        try {
            new PacketRequestQuantumInfo(-30000000, 255, 30000000).toBytes(buffer);
            assertEquals(12, buffer.readableBytes());
            PacketRequestQuantumInfo decoded = new PacketRequestQuantumInfo();
            decoded.fromBytes(buffer);
            assertTrue(decoded.valid);
            decoded.toBytes(output);
            assertEquals(-30000000, output.readInt());
            assertEquals(255, output.readInt());
            assertEquals(30000000, output.readInt());
            assertFalse(output.isReadable());
        } finally {
            buffer.release();
            output.release();
        }
    }

    @Test
    public void truncatedAndTrailingFramesAreRejectedWithoutDefaultCoordinateFallback() {
        ByteBuf buffer = Unpooled.buffer();
        try {
            for (int length = 0; length <= 24; length++) {
                if (length == 12 || length == 13) continue;
                buffer.clear()
                    .writeZero(length);
                PacketRequestQuantumInfo decoded = new PacketRequestQuantumInfo();
                decoded.fromBytes(buffer);
                assertFalse("length=" + length, decoded.valid);
                assertEquals(length, buffer.readableBytes());
            }
            PacketRequestQuantumInfo reused = new PacketRequestQuantumInfo(1, 2, 3);
            assertTrue(reused.valid);
            buffer.clear();
            reused.fromBytes(buffer);
            assertFalse(reused.valid);
        } finally {
            buffer.release();
        }
    }

    @Test
    public void wirelessRequestPreservesEachFaceAndRejectsUnknownFaces() {
        ByteBuf buffer = Unpooled.buffer(), output = Unpooled.buffer();
        try {
            for (int face = 0; face < 6; face++) {
                buffer.clear();
                output.clear();
                new PacketRequestQuantumInfo(-101, 64, 200, face).toBytes(buffer);
                assertEquals(13, buffer.readableBytes());
                PacketRequestQuantumInfo decoded = new PacketRequestQuantumInfo();
                decoded.fromBytes(buffer);
                assertTrue(decoded.valid);
                decoded.toBytes(output);
                assertEquals(-101, output.readInt());
                assertEquals(64, output.readInt());
                assertEquals(200, output.readInt());
                assertEquals(face, output.readUnsignedByte());
            }
            for (int face : new int[] { 6, 7, 127, 255 }) {
                buffer.clear()
                    .writeZero(12)
                    .writeByte(face);
                PacketRequestQuantumInfo decoded = new PacketRequestQuantumInfo();
                decoded.fromBytes(buffer);
                assertFalse(decoded.valid);
                assertEquals(13, buffer.readableBytes());
            }
        } finally {
            buffer.release();
            output.release();
        }
    }

    @Test
    public void oldQuantumRequestsTrackTheBlockAndWirelessRequestsAlsoTrackTheFace() {
        Vec3 point = Vec3.createVectorHelper(-2, 65, 9);
        MovingObjectPosition north = new MovingObjectPosition(-2, 65, 9, 2, point);
        MovingObjectPosition west = new MovingObjectPosition(-2, 65, 9, 4, point);
        MovingObjectPosition adjacent = new MovingObjectPosition(-1, 65, 9, 2, point);
        PacketRequestQuantumInfo quantum = new PacketRequestQuantumInfo(-2, 65, 9);
        PacketRequestQuantumInfo wireless = new PacketRequestQuantumInfo(-2, 65, 9, 2);
        assertTrue(quantum.matches(north));
        assertTrue(quantum.matches(west));
        assertTrue(wireless.matches(north));
        assertFalse(wireless.matches(west));
        assertFalse(wireless.matches(adjacent));
        assertFalse(quantum.matches(adjacent));
        assertFalse(wireless.matches(null));
    }
}
