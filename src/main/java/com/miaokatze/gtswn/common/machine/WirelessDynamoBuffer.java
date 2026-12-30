// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine;

/** Settlement around the GT tile's own long buffer. Only retry a failed full upload on its regular cycle. */
abstract class WirelessDynamoBuffer {

    private long lastAttemptTick = Long.MIN_VALUE;
    private boolean fullUploadBlocked;

    abstract long stored();

    abstract void store(long value);

    abstract boolean credit(long gross);

    long receive(long offered, boolean requireWholeOffer, long worldTick) {
        if (offered <= 0) return 0;
        long current = Math.max(0L, stored());
        long room = Long.MAX_VALUE - current;
        if (offered < room) {
            store(current + offered);
            return offered;
        }
        // A single long offer can cross at most one boundary. Book the full buffer before committing the remainder.
        if (!fullUploadBlocked && upload(Long.MAX_VALUE, worldTick)) {
            long remainder = offered - room;
            store(remainder);
            // A restored, already full tile can receive a whole second buffer before its first tick.
            if (remainder == Long.MAX_VALUE) settle(worldTick);
            return offered;
        }
        if (requireWholeOffer && offered > room) return 0;
        store(Long.MAX_VALUE);
        return room;
    }

    void setAbsolute(long value, long worldTick) {
        if (value < 0) return;
        long previous = stored();
        store(value);
        if (value == 0) fullUploadBlocked = false;
        if (value == Long.MAX_VALUE && previous < value && !fullUploadBlocked) settle(worldTick);
    }

    void restored(long worldTick) {
        long saved = stored();
        if (saved < 0) store(0L);
        if (saved == Long.MAX_VALUE && !fullUploadBlocked && lastAttemptTick != worldTick) settle(worldTick);
    }

    void periodic(long worldTick) {
        if (lastAttemptTick != worldTick) settle(worldTick);
    }

    void settle(long worldTick) {
        long gross = stored();
        if (gross > 0 && upload(gross, worldTick)) store(0L);
    }

    private boolean upload(long gross, long worldTick) {
        lastAttemptTick = worldTick;
        boolean credited = credit(gross);
        if (credited || gross == Long.MAX_VALUE) fullUploadBlocked = !credited;
        return credited;
    }
}
