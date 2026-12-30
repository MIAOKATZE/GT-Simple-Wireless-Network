// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.covers;

/**
 * Pure-Java adaptive backoff and world-clock deadline math for wireless covers.
 *
 * <p>
 * GT5u {@code CoverableTileEntity.tickCoverAtSide} evaluates {@code cover.getTickRate()} on every
 * server tick and runs {@code doCoverThings} whenever {@code tickRate > 0 && tickCounter % tickRate == 0}.
 * Returning {@code 0} when unconfigured skips cover ticks completely while remaining immediately
 * wakeable as soon as {@code configure(...)} sets {@code configured = true}.
 *
 * <p>
 * When configured and idle, stepping {@code 1 -> 2 -> 4 -> 10 -> 20} and capping the returned
 * tick rate to {@code <= remainingTicksUntilSync} guarantees the cover fires on or before
 * {@code nextSyncWorldTick} because every contiguous interval of length {@code k} contains a multiple
 * of {@code k}.
 */
public final class WirelessCoverBackoff {

    public static final int STEP_1 = 1;
    public static final int STEP_2 = 2;
    public static final int STEP_4 = 4;
    public static final int STEP_10 = 10;
    public static final int STEP_20 = 20;

    private static final int[] STEPS = { STEP_1, STEP_2, STEP_4, STEP_10, STEP_20 };

    private WirelessCoverBackoff() {}

    public static int nextStep(int currentStep) {
        if (currentStep <= STEP_1) return STEP_2;
        if (currentStep <= STEP_2) return STEP_4;
        if (currentStep <= STEP_4) return STEP_10;
        return STEP_20;
    }

    /**
     * Computes the GT5u minimum tick rate for a wireless cover.
     *
     * @param configured        whether the cover is configured and active
     * @param backoffStep       current adaptive backoff step (1, 2, 4, 10, or 20)
     * @param nowWorldTick      current {@code world.getTotalWorldTime()}, or {@link Long#MIN_VALUE} if unavailable
     * @param nextSyncWorldTick scheduled world tick for the next refill/upload sync, or {@link Long#MIN_VALUE} if not
     *                          yet initialized
     * @return {@code 0} when unconfigured; otherwise a positive tick rate in {@code [1, 20]} capped so the next
     *         {@code tickCounter % rate == 0} hit cannot overshoot {@code nextSyncWorldTick}
     */
    public static int effectiveTickRate(boolean configured, int backoffStep, long nowWorldTick,
        long nextSyncWorldTick) {
        if (!configured) return 0;
        if (backoffStep <= STEP_1) return STEP_1;
        if (nowWorldTick == Long.MIN_VALUE || nextSyncWorldTick == Long.MIN_VALUE) return STEP_1;
        long remaining = nextSyncWorldTick - nowWorldTick;
        if (remaining <= STEP_1) return STEP_1;
        int capped = STEP_1;
        for (int step : STEPS) {
            if (step > backoffStep || step > remaining) break;
            capped = step;
        }
        return capped;
    }

    /**
     * Initializes the first world-clock sync deadline from a persisted {@code ticksSinceLastSync} counter.
     * Matches 1-tick polling semantics: if {@code elapsedBeforeInit == 0} and {@code interval == 600},
     * the 600th tick starting at {@code nowWorldTick} is {@code nowWorldTick + 599}.
     */
    public static long initialSyncDeadline(long nowWorldTick, long elapsedBeforeInit, int interval) {
        int safeInterval = Math.max(1, interval);
        long clampedElapsed = Math.max(0L, elapsedBeforeInit);
        long remaining = Math.max(1L, safeInterval - clampedElapsed);
        return nowWorldTick + remaining - 1L;
    }

    /**
     * Computes remaining ticks until {@code nextSyncWorldTick} for GUI display and NBT/packet persistence.
     */
    public static long remainingTicks(long nowWorldTick, long nextSyncWorldTick, long fallbackElapsed, int interval) {
        int safeInterval = Math.max(1, interval);
        if (nowWorldTick == Long.MIN_VALUE || nextSyncWorldTick == Long.MIN_VALUE) {
            return Math.max(0L, safeInterval - Math.max(0L, fallbackElapsed));
        }
        return Math.max(0L, nextSyncWorldTick - nowWorldTick);
    }

    /**
     * Computes persisted {@code ticksSinceLastSync} equivalent from the world-clock deadline.
     */
    public static long elapsedTicks(long nowWorldTick, long nextSyncWorldTick, long fallbackElapsed, int interval) {
        int safeInterval = Math.max(1, interval);
        if (nowWorldTick == Long.MIN_VALUE || nextSyncWorldTick == Long.MIN_VALUE) {
            return Math.max(0L, fallbackElapsed);
        }
        long remaining = Math.max(0L, nextSyncWorldTick - nowWorldTick);
        return Math.max(0L, safeInterval - remaining);
    }
}
