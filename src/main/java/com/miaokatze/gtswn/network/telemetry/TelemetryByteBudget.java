// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network.telemetry;

/** Deterministic token bucket; rates are application-encoded bytes per second (20 server ticks). */
public final class TelemetryByteBudget {

    private final long rate, capacity;
    private long tokens, lastTick, remainder;

    public TelemetryByteBudget(long rate, long capacity) {
        if (rate <= 0 || capacity <= 0) throw new IllegalArgumentException("Positive budget required");
        this.rate = rate;
        this.capacity = capacity;
        tokens = capacity;
    }

    public boolean available(int bytes, long tick) {
        if (tick < lastTick) {
            tokens = capacity;
            remainder = 0;
            lastTick = tick;
            return bytes >= 0 && bytes <= tokens;
        }
        long clampedElapsed;
        if (lastTick <= Long.MAX_VALUE - 1200L && tick >= lastTick + 1200L) {
            clampedElapsed = 1200L;
        } else {
            clampedElapsed = tick - lastTick;
        }
        // Decompose rate = 20 * q + r so clampedElapsed * r + remainder <= 1200 * 19 + 19 = 22819 (overflow-free).
        long q = rate / 20L;
        long r = rate % 20L;
        long sub = clampedElapsed * r + remainder;
        long wholeFromSub = sub / 20L;
        long deficit = capacity - tokens;
        if (clampedElapsed > 0L && deficit > 0L) {
            long maxQ = deficit / clampedElapsed;
            if (q > maxQ) {
                tokens = capacity;
            } else {
                long added = clampedElapsed * q;
                long room = deficit - added;
                tokens += added + Math.min(room, wholeFromSub);
            }
        }
        remainder = sub % 20L;
        lastTick = tick;
        return bytes >= 0 && bytes <= tokens;
    }

    public void consume(int bytes) {
        if (bytes < 0 || bytes > tokens) throw new IllegalArgumentException("Unadmitted bytes");
        tokens -= bytes;
    }

    public long remaining() {
        return tokens;
    }
}
