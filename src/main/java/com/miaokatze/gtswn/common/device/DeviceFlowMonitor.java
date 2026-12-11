// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.device;

import java.math.BigInteger;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics;
import com.miaokatze.gtswn.common.util.DebugTestGate;

/**
 * Server-thread-only observation of actual controller energy interactions.
 * The twenty-tick window contains changes made while the controller executes, not hatch network traffic.
 * No hatch ownership is inferred: two controllers sharing a hatch retain separate observations.
 */
public final class DeviceFlowMonitor {

    public static final int MAX_TRACKED = 8192;
    private static final int WINDOW = 20;
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private static final BigInteger NEGATIVE_LONG_MAX = LONG_MAX.negate();
    private static final Map<Object, Reading> TRACKED = new IdentityHashMap<>();
    private static volatile boolean hasTracked;
    private static long minExpiryTick = Long.MAX_VALUE;
    private static long now;
    private static Object serverIdentity;
    private static Thread serverThread;
    private static Reading current;

    public static final class Reading {

        private final long[][] values = new long[2][WINDOW];
        /** Allocated only for transactions larger than the ordinary long bucket range. */
        private double[][] oversizedValues;
        private final long[] ticks = new long[WINDOW];
        private long expires;
        private long readOnlyExpires = Long.MIN_VALUE;
        private final double[] totals = new double[2];
        private Object owner;
        boolean fusionInternalBuffer;
        private double selfIn, selfOut, externalIn, externalOut;
        private long observedAt;
        /** Independent of consumeInterval: read-only dashboard consumers never reset another sampler's clock. */
        private final long watchingSince;

        private Reading(long expires) {
            this.expires = expires;
            observedAt = now;
            watchingSince = now;
            java.util.Arrays.fill(ticks, Long.MIN_VALUE);
        }

        private void add(int channel, double amount) {
            add(channel, amount, false);
        }

        private void add(int channel, double amount, boolean oversized) {
            if (amount <= 0) return;
            int slot = (int) Math.floorMod(now, (long) WINDOW);
            if (ticks[slot] != now) {
                ticks[slot] = now;
                for (long[] value : values) value[slot] = 0;
                if (oversizedValues != null) for (double[] value : oversizedValues) value[slot] = 0;
            }
            amount = finiteAmount(amount);
            if (oversizedValues != null && oversizedValues[channel][slot] > 0)
                oversizedValues[channel][slot] = finiteAdd(oversizedValues[channel][slot], amount);
            else if (oversized || amount > (double) Long.MAX_VALUE) {
                if (oversizedValues == null) oversizedValues = new double[2][WINDOW];
                oversizedValues[channel][slot] = finiteAdd(values[channel][slot], amount);
            } else {
                long bucketAmount = amount >= Long.MAX_VALUE ? Long.MAX_VALUE : (long) amount;
                values[channel][slot] = saturatingAdd(values[channel][slot], bucketAmount);
            }
            totals[channel] = finiteAdd(totals[channel], amount);
            if (DebugTestGate.probesActive()) BusinessDiagnostics.flow(owner, channel, amount);
        }

        /** Since-last-sample volume divided by elapsed ticks, retaining periodic bursts in long-term averages. */
        public double[] consumeInterval() {
            long elapsed = now - observedAt;
            double[] rates = new double[2];
            if (elapsed > 0) {
                for (int i = 0; i < rates.length; i++) rates[i] = totals[i] / elapsed;
                java.util.Arrays.fill(totals, 0);
                observedAt = now;
            }
            return rates;
        }

        public boolean warmedUp() {
            return now > observedAt;
        }

        /** A full actual observation window is available, regardless of another consumer's interval resets. */
        public boolean windowReady() {
            return now - watchingSince >= WINDOW && expires >= now;
        }

        /** Non-consuming, fractional twenty-tick rates; preserves oversized wireless values above long range. */
        public double[] snapshotWindow() {
            double[] rates = new double[2];
            for (int i = 0; i < WINDOW; i++) {
                if (ticks[i] <= now && ticks[i] > now - WINDOW) {
                    for (int channel = 0; channel < rates.length; channel++) {
                        double amount = oversizedValues != null && oversizedValues[channel][i] > 0
                            ? oversizedValues[channel][i]
                            : values[channel][i];
                        rates[channel] = finiteAdd(rates[channel], amount / WINDOW);
                    }
                }
            }
            return rates;
        }

        public long average(int channel) {
            long quotient = 0;
            long remainder = 0;
            double oversizedAverage = 0;
            for (int i = 0; i < WINDOW; i++) {
                if (ticks[i] <= now && ticks[i] > now - WINDOW) {
                    if (oversizedValues != null && oversizedValues[channel][i] > 0)
                        oversizedAverage = finiteAdd(oversizedAverage, oversizedValues[channel][i] / WINDOW);
                    else {
                        quotient += values[channel][i] / WINDOW;
                        remainder += values[channel][i] % WINDOW;
                    }
                }
            }
            if (oversizedAverage > 0) {
                double average = finiteAdd(oversizedAverage, quotient + (double) remainder / WINDOW);
                return average >= Long.MAX_VALUE ? Long.MAX_VALUE : (long) average;
            }
            return quotient + remainder / WINDOW;
        }
    }

    private DeviceFlowMonitor() {}

    /** A changed server identity or backwards clock starts a fresh session. TTL cleanup is once per second. */
    public static void tick(Object server, long tick) {
        if (serverIdentity != server || tick < now) {
            TRACKED.clear();
            hasTracked = false;
            minExpiryTick = Long.MAX_VALUE;
            DeviceScanManager.clear();
            current = null;
            serverIdentity = server;
            serverThread = Thread.currentThread();
        }
        now = tick;
        if (tick % 20 == 0 && !TRACKED.isEmpty() && tick > minExpiryTick) {
            long nextMin = Long.MAX_VALUE;
            Iterator<Reading> iterator = TRACKED.values()
                .iterator();
            while (iterator.hasNext()) {
                Reading reading = iterator.next();
                if (reading.expires < tick) {
                    iterator.remove();
                } else if (reading.expires < nextMin) {
                    nextMin = reading.expires;
                }
            }
            minExpiryTick = nextMin;
            hasTracked = !TRACKED.isEmpty();
        }
    }

    /** Only the sampler enrolls machines; interactions never create entries. */
    public static Reading watch(Object controller, long ttlTicks) {
        if (Thread.currentThread() != serverThread) return null;
        long exp = now + ttlTicks;
        Reading reading = TRACKED.get(controller);
        if (reading == null || reading.expires < now) {
            if (reading == null && TRACKED.size() >= MAX_TRACKED) return null;
            reading = new Reading(exp);
            reading.owner = controller;
            if (isFusionComputer(controller)) {
                reading.fusionInternalBuffer = true;
            }
            TRACKED.put(controller, reading);
            hasTracked = true;
            if (exp < minExpiryTick) minExpiryTick = exp;
        } else {
            reading.expires = Math.max(reading.expires, exp);
            if (reading.expires < minExpiryTick) minExpiryTick = reading.expires;
        }
        return reading;
    }

    static long minExpiryTickForTest() {
        return minExpiryTick;
    }

    static int trackedCountForTest() {
        return TRACKED.size();
    }

    static boolean isFusionComputer(Object controller) {
        return controller instanceof gregtech.common.tileentities.machines.multi.MTEFusionComputer
            || controller instanceof goodgenerator.blocks.tileEntity.base.MTELargeFusionComputer;
    }

    public static boolean hasTracked() {
        return hasTracked;
    }

    /** A temporary dashboard observer survives an ordinary terminal removing its own observation. */
    public static Reading watchReadOnly(Object controller, long ttlTicks) {
        Reading reading = watch(controller, ttlTicks);
        if (reading != null) reading.readOnlyExpires = Math.max(reading.readOnlyExpires, now + ttlTicks);
        return reading;
    }

    public static void clear() {
        TRACKED.clear();
        hasTracked = false;
        minExpiryTick = Long.MAX_VALUE;
        current = null;
        serverIdentity = null;
        serverThread = null;
        com.miaokatze.gtswn.network.DeviceTerminalActionQueue.clear();
        DeviceTerminalDataStore.clearActiveTerminals();
        DeviceScanManager.clear();
    }

    public static void forget(Object controller) {
        Reading reading = TRACKED.get(controller);
        if (reading == null || reading.readOnlyExpires < now) {
            TRACKED.remove(controller);
            hasTracked = !TRACKED.isEmpty();
        }
    }

    public static Reading enter(Object controller) {
        if (!hasTracked || Thread.currentThread() != serverThread) return null;
        Reading previous = current;
        Reading next = TRACKED.get(controller);
        current = next != null && next.expires >= now ? next : null;
        return previous;
    }

    public static void leave(Reading previous) {
        if (!hasTracked && current == null && previous == null) return;
        if (Thread.currentThread() != serverThread) return;
        if (current != null && current != previous) {
            // GT205 fusion families explicitly refill their own buffer from input hatches, then consume it.
            // For these verified families the recipe/startup consumption is solely the own-buffer decrease.
            // Other controllers retain both legs; arbitrary equal amounts are never assumed to be transfers.
            if (current.fusionInternalBuffer) current.add(0, current.selfIn);
            else {
                current.add(0, current.selfIn + current.externalIn);
                current.add(1, current.selfOut + current.externalOut);
            }
            current.selfIn = current.selfOut = current.externalIn = current.externalOut = 0;
        }
        current = previous;
    }

    public static boolean active() {
        return hasTracked && current != null && Thread.currentThread() == serverThread;
    }

    public static boolean isWatched(Object owner) {
        if (!hasTracked || Thread.currentThread() != serverThread) return false;
        Reading reading = TRACKED.get(owner);
        return reading != null && reading.expires >= now;
    }

    /** Canonical committed transaction only: negative = actual controller withdrawal, positive = deposit. */
    public static void wirelessTransaction(BigInteger signedAmount, boolean committed) {
        if (!committed || !active() || signedAmount == null) return;
        int sign = signedAmount.signum();
        if (sign == 0) return;
        // Compare the signed boundaries directly: abs() creates a BigInteger for each large withdrawal.
        boolean oversized = sign < 0 ? signedAmount.compareTo(NEGATIVE_LONG_MAX) < 0
            : signedAmount.compareTo(LONG_MAX) > 0;
        current.add(sign < 0 ? 0 : 1, finiteAmount(Math.abs(signedAmount.doubleValue())), oversized);
    }

    /** EU buffer mutations during a monitored controller call: decrease = consumption, increase = production. */
    public static void energyChange(long before, long after) {
        energyChange(null, before, after);
    }

    public static void energyChange(Object storage, long before, long after) {
        if (!active()) return;
        before = Math.max(0, before);
        after = Math.max(0, after);
        if (before == after) return;
        long amount = after > before ? after - before : before - after;
        if (amount < 0) amount = Long.MAX_VALUE;
        if (storage == current.owner) {
            if (after > before) current.selfOut = current.selfOut + amount;
            else current.selfIn = current.selfIn + amount;
        } else {
            if (after > before) current.externalOut = current.externalOut + amount;
            else current.externalIn = current.externalIn + amount;
        }
    }

    static long saturatingAdd(long a, long b) {
        return b > Long.MAX_VALUE - a ? Long.MAX_VALUE : a + b;
    }

    static double finiteAmount(double amount) {
        return Double.isNaN(amount) || amount <= 0 ? 0 : Math.min(amount, Double.MAX_VALUE);
    }

    static double finiteAdd(double a, double b) {
        return a >= Double.MAX_VALUE - b ? Double.MAX_VALUE : a + b;
    }
}
