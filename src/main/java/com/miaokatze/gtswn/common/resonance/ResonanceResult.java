// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One evaluation shared by all three instruments, the controller and the loss preview. */
public final class ResonanceResult {

    public boolean valid, canStart;
    public String blockReason;
    public int R, S, ceiling, normalCap, secondaryCap, reserve, backupQuality;
    public int[] z;
    public boolean[] pair;
    public final boolean[] progress = new boolean[3];
    public final Blend[] blend = new Blend[3];
    public final int[] quality = new int[3];
    public final int[] score = new int[3];
    public double tier;
    public double[] raw, band;

    public final Sampling sampling = new Sampling();
    public int resolution, fitLimit;
    public double imbalance, drive, mass;
    public double[] rates, goals;
    public final double[] dist = new double[5], resid = new double[5];
    /** Points [x, y, material ID, region], nozzle centres [x, y, rx, ry, origin x, origin y]. */
    public double[][] points, centers;
    public final int[] counts = new int[5];
    public int[][] byType;

    public final Scope scope = new Scope();
    public double imp, baseV;
    public int[] dials;
    public int phaseLimit;

    public final Run[] runs = new Run[4];
    public Run worst, limiting, fallback;
    public double[] cap, actual, lanes, load;
    public double required, delivered, bandwidth, coherence, reserveRate;
    public int lineLimit, spareLimit, reserveCeiling, delay, upstream;
    public boolean netOK, reserveOK;
    public String netReason;

    public static final class Blend {

        public int n;
        public int[] active, effective, suppressor;
        public boolean progress;
        public boolean[] suppressed;
        public double tier, bonus;
        public double[] share, bond, excess, rated, stacked;
        public final double[] v = new double[3];
        public double[][] attrs;
        public final List<String> notes = new ArrayList<>();
        final Map<String, Double> extra = new HashMap<>();
        final Map<Integer, Map<String, Double>> shifts = new HashMap<>();

        double effect(String key) {
            return extra.getOrDefault(key, 0.0);
        }
    }

    public static final class Sampling {

        public int modes;
        public double[] shapes;
        public double overlap, base;
        public boolean wide;
    }

    public static final class Scope {

        public double ref, phi, volt, harm, dc, bridge, gain, jitter;
        public int limit;
    }

    public static final class Bound {

        public String port;
        public double rate;
    }

    public static final class Run {

        public final Bound bound = new Bound();
        public int[] via;
        public double[] used, offered, tx, moved, lag, cap, lanes;
        public double over, cost, worstRatio;
        public int fault, empty;
        public boolean ok;
        public String reason;
    }
}
