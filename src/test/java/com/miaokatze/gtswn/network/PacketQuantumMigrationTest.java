// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class PacketQuantumMigrationTest {

    @Test
    public void everyIntentRoundTripsWithSessionAndNegativeCoordinates() {
        ByteBuf buffer = Unpooled.buffer();
        try {
            for (int action = 0; action <= 3; action++) {
                buffer.clear();
                new PacketQuantumMigration(action, 12345678901L, -300, 80, 42).toBytes(buffer);
                assertEquals(21, buffer.readableBytes());
                PacketQuantumMigration decoded = new PacketQuantumMigration();
                decoded.fromBytes(buffer);
                assertEquals(action, decoded.action);
                assertEquals(12345678901L, decoded.session);
                assertEquals(-300, decoded.x);
                assertEquals(80, decoded.y);
                assertEquals(42, decoded.z);
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    public void truncatedTrailingAndUnknownIntentOrSessionAreRejected() {
        ByteBuf buffer = Unpooled.buffer();
        try {
            for (int length = 0; length <= 22; length++) {
                if (length == 21) continue;
                buffer.clear()
                    .writeZero(length);
                PacketQuantumMigration decoded = new PacketQuantumMigration();
                decoded.fromBytes(buffer);
                assertEquals(-1, decoded.action);
            }
            for (long[] invalid : new long[][] { { -1, 1 }, { 4, 1 }, { 0, 0 }, { 0, -1 } }) {
                buffer.clear();
                new PacketQuantumMigration((int) invalid[0], invalid[1], 0, 0, 0).toBytes(buffer);
                PacketQuantumMigration decoded = new PacketQuantumMigration();
                decoded.fromBytes(buffer);
                assertEquals(-1, decoded.action);
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    public void stalledServerRetainsOneShotCompleteAfterHeartbeatBurst() {
        PacketQuantumMigration.Inbox inbox = new PacketQuantumMigration.Inbox();
        inbox.add(request(PacketQuantumMigration.BEGIN, 5));
        for (int index = 0; index < 300; index++) inbox.add(request(PacketQuantumMigration.HOLD, 5));
        PacketQuantumMigration.Request complete = request(PacketQuantumMigration.COMPLETE, 5);
        inbox.add(complete);
        inbox.add(request(PacketQuantumMigration.HOLD, 5));
        assertEquals(PacketQuantumMigration.BEGIN, inbox.poll().message.action);
        int heartbeats = 0;
        PacketQuantumMigration.Request next;
        while ((next = inbox.poll()) != null && next.message.action == PacketQuantumMigration.HOLD) heartbeats++;
        assertSame(complete, next);
        assertEquals(1, heartbeats);
        assertEquals(PacketQuantumMigration.HOLD, inbox.poll().message.action);
        assertNull(inbox.poll());
    }

    @Test
    public void shortPressesCancelledBeforeDrainCannotCrowdOutTheNextAttempt() {
        PacketQuantumMigration.Inbox inbox = new PacketQuantumMigration.Inbox();
        for (int session = 1; session <= 32; session++) {
            inbox.add(request(PacketQuantumMigration.BEGIN, session));
            inbox.add(request(PacketQuantumMigration.HOLD, session));
            inbox.add(request(PacketQuantumMigration.CANCEL, session));
        }
        inbox.add(request(PacketQuantumMigration.BEGIN, 33));
        inbox.add(request(PacketQuantumMigration.HOLD, 33));
        inbox.add(request(PacketQuantumMigration.COMPLETE, 33));
        long barrier = inbox.pollCancellation().message.session;
        assertEquals(32, barrier);
        PacketQuantumMigration.Request next;
        int surviving = 0;
        int[] expected = { PacketQuantumMigration.BEGIN, PacketQuantumMigration.HOLD, PacketQuantumMigration.COMPLETE };
        while ((next = inbox.poll()) != null) {
            if (next.message.session > barrier) assertEquals(expected[surviving++], next.message.action);
        }
        assertEquals(expected.length, surviving);
    }

    @Test
    public void heartbeatCoalescingCannotHideAnotherTargetOrSession() {
        PacketQuantumMigration.Inbox inbox = new PacketQuantumMigration.Inbox();
        inbox.add(request(PacketQuantumMigration.HOLD, 5));
        for (int axis = 0; axis < 3; axis++) {
            PacketQuantumMigration.Request changed = request(PacketQuantumMigration.HOLD, 5);
            changed.message.x = axis == 0 ? 1 : 0;
            changed.message.y = axis == 1 ? 1 : 0;
            changed.message.z = axis == 2 ? 1 : 0;
            inbox.add(changed);
            inbox.add(request(PacketQuantumMigration.HOLD, 5));
        }
        inbox.add(request(PacketQuantumMigration.HOLD, 6));
        for (int i = 0; i < 7; i++) assertEquals(5, inbox.poll().message.session);
        assertEquals(6, inbox.poll().message.session);
        assertNull(inbox.poll());
    }

    @Test
    public void cancellationBypassesFullQueueAndRetainsHighestSessionBarrier() {
        PacketQuantumMigration.Inbox inbox = new PacketQuantumMigration.Inbox();
        for (int index = 0; index < 64; index++) inbox.add(request(PacketQuantumMigration.COMPLETE, 5));
        PacketQuantumMigration.Request cancel = request(PacketQuantumMigration.CANCEL, 5);
        inbox.add(cancel);
        inbox.add(request(PacketQuantumMigration.CANCEL, 4));
        assertSame(cancel, inbox.pollCancellation());
        assertNull(inbox.pollCancellation());
        for (int index = 0; index < 64; index++)
            assertEquals(PacketQuantumMigration.COMPLETE, inbox.poll().message.action);
        assertNull(inbox.poll());
        inbox.add(request(PacketQuantumMigration.BEGIN, 6));
        inbox.add(request(PacketQuantumMigration.CANCEL, 6));
        inbox.add(request(PacketQuantumMigration.CANCEL, 7));
        assertEquals(7, inbox.pollCancellation().message.session);
        assertEquals(PacketQuantumMigration.BEGIN, inbox.poll().message.action);
    }

    @Test
    public void resultAcknowledgesExactSessionAndRejectsMalformedFrames() {
        ByteBuf buffer = Unpooled.buffer();
        try {
            for (int result = 0; result <= 2; result++) {
                buffer.clear();
                new PacketQuantumMigrationResult(777, result).toBytes(buffer);
                assertEquals(9, buffer.readableBytes());
                PacketQuantumMigrationResult decoded = new PacketQuantumMigrationResult();
                decoded.fromBytes(buffer);
                assertEquals(777, decoded.session);
                assertEquals(result, decoded.result);
            }
            for (int length = 0; length <= 10; length++) {
                if (length == 9) continue;
                buffer.clear()
                    .writeZero(length);
                PacketQuantumMigrationResult decoded = new PacketQuantumMigrationResult();
                decoded.fromBytes(buffer);
                assertEquals(-1, decoded.result);
            }
            buffer.clear();
            new PacketQuantumMigrationResult(777, 3).toBytes(buffer);
            PacketQuantumMigrationResult decoded = new PacketQuantumMigrationResult();
            decoded.fromBytes(buffer);
            assertEquals(-1, decoded.result);
        } finally {
            buffer.release();
        }
    }

    private static PacketQuantumMigration.Request request(int action, long session) {
        return new PacketQuantumMigration.Request(null, new PacketQuantumMigration(action, session, 0, 0, 0));
    }
}
