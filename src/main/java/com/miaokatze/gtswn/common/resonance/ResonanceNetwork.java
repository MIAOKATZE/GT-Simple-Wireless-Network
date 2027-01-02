// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import static java.lang.Math.abs;
import static java.lang.Math.max;
import static java.lang.Math.min;

import com.miaokatze.gtswn.common.resonance.ResonanceResult.Blend;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Bound;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Run;

/** Decimal MBps throughout. Compute the main path and the three independent relay failures. */
final class ResonanceNetwork {

    private static final int[] POINTS = { 0, 5, 10, 18, 28, 40, 53, 65, 67, 85, 100 };
    private static final double[] RATES = { .015, .13, 1, 10, 100, 1000, 10000, 100000, 158489.3192461114, 340000,
        640000 };
    private static final String[] PORT = { "A", "B", "C" };
    private static final String[] RELAY = { "M1", "M2", "M3" };
    private static final double[] OUTPUT_SHARE = { .315, .36, .325 };
    private static final double[] RELAY_SHARE = { .34, .30, .36 };

    private ResonanceNetwork() {}

    static double streamRequired(int points) {
        if (points <= 0) return RATES[0];
        for (int i = 1; i < POINTS.length; i++) {
            if (points > POINTS[i]) continue;
            double w = (points - POINTS[i - 1]) / (double) (POINTS[i] - POINTS[i - 1]);
            return RATES[i - 1] * Math.pow(RATES[i] / RATES[i - 1], w);
        }
        return Double.POSITIVE_INFINITY;
    }

    static int streamLimit(double rate) {
        int a = 0, b = 101;
        while (b - a > 1) {
            int mid = (a + b) / 2;
            if (streamRequired(mid) <= rate) a = mid;
            else b = mid;
        }
        return a;
    }

    private static int top(ResonanceResult e, int i) {
        int rank = 0;
        for (int k : e.blend[i].active) rank = max(rank, ResonanceModel.materials[i][k].rank);
        return rank;
    }

    private static double ratio(double capacity, double demand) {
        return demand > 0 ? min(1, capacity / demand) : 1;
    }

    private static int largest(double[] v) {
        int best = v[1] > v[0] ? 1 : 0;
        return v[2] > v[best] ? 2 : best;
    }

    private static int smallest(double[] v) {
        int best = v[1] < v[0] ? 1 : 0;
        return v[2] < v[best] ? 2 : best;
    }

    private static double[] sumBy(int[] routes, double[] amounts) {
        double[] sums = new double[3];
        for (int k = 0; k < 3; k++) sums[routes[k]] += amounts[k];
        return sums;
    }

    static void route(ResonancePlan d, ResonanceResult e) {
        Blend c = e.blend[2];
        int chip = d.z[2];
        e.upstream = max(top(e, 0), top(e, 1));
        int chipTier = top(e, 2);
        double base = ResonanceModel.chipBandwidth[e.upstream];
        for (int k = 0; k < 3; k++) {
            e.load[k] = ResonanceModel.precision(base * e.load[k] / 175, 4)
                .doubleValue();
        }
        e.required = ResonanceModel.sum(e.load);
        double peak = 0;
        for (int k : c.effective) peak = max(peak, c.rated[k]);
        for (int k : c.active) {
            int skew = min(0, 1 + ResonanceModel.materials[2][k].rank - chipTier);
            e.coherence += Math.scalb(c.share[k], skew);
        }
        e.coherence = min(1, e.coherence);
        e.bandwidth = min(c.v[0], 4 * peak) * e.coherence;
        e.reserveRate = ResonanceModel.clip(c.v[2] + c.effect("spare"), 0, 100);
        e.delay = chip == 4 ? 0
            : max(
                0,
                (int) Math.round(c.v[1] + c.effect("delay") + (chip == 1 || chip == 5 ? 1 : 0) - (e.pair[8] ? 3 : 0)));
        e.actual = sumBy(d.r, e.load);
        int heaviest = largest(e.actual);
        double[] outputs = new double[3], relays = new double[3];
        int empty = chip == 2 ? -1 : 0;
        for (int j = 0; j < 3; j++) {
            if (e.actual[j] == 0) empty++;
            double output = c.effect(PORT[j]) + (chip == 1 ? 12 : 0)
                + (e.pair[1] && j == heaviest ? 25 : 0)
                + (chip == 8 && j == 1 && !e.pair[7] ? -7 : 0)
                + (e.pair[7] && j != 1 ? 8 : 0);
            double relay = c.effect(RELAY[j]) + (chip == 7 ? (j == 1 ? -8 : 14) : chip == 8 ? 12 : 0)
                + (e.pair[9] && j == 1 ? 22 : 0);
            outputs[j] = e.bandwidth * OUTPUT_SHARE[j] * max(0, 1 + output / 100);
            relays[j] = e.bandwidth * RELAY_SHARE[j] * max(0, 1 + relay / 100);
        }
        if (chip == 5) relays[smallest(relays)] *= 1.18;
        for (int i = 0; i < 4; i++) {
            Run run = e.runs[i] = new Run();
            run.fault = i - 1;
            run.empty = max(0, empty);
            run.cap = outputs.clone();
            run.lanes = relays.clone();
            simulate(d, e, run);
            bounds(e, run, outputs);
        }
        summarize(e, c.effective.length);
    }

    private static void simulate(ResonancePlan d, ResonanceResult e, Run r) {
        int chip = d.z[2];
        r.via = d.via.clone();
        if (r.fault != -1) {
            r.lanes[r.fault] = 0;
            boolean[] boosted = new boolean[3];
            for (int k = 0; k < 3; k++) {
                if (d.via[k] != r.fault) continue;
                int j = r.via[k] = d.spare[k];
                if (!boosted[j]) r.lanes[j] *= 1 + e.reserveRate / 100;
                boosted[j] = true;
            }
        }
        r.used = sumBy(r.via, e.load);
        double bus = ratio(e.bandwidth, e.required);
        r.moved = new double[3];
        for (int k = 0; k < 3; k++) {
            int j = r.via[k];
            r.moved[k] = e.load[k] * min(bus, ratio(r.lanes[j], r.used[j]));
        }
        r.offered = sumBy(d.r, r.moved);
        if (chip == 3) {
            double[] gaps = new double[3];
            for (int j = 0; j < 3; j++) gaps[j] = r.offered[j] - r.cap[j];
            int target = largest(gaps);
            for (int j = 0; j < 3 && gaps[target] > 0; j++) {
                double loan = min(gaps[target], max(0, -gaps[j]) * .15);
                r.cap[j] -= loan;
                r.cap[target] += loan;
                gaps[target] -= loan;
            }
        }
        double lagPenalty = 0;
        r.tx = new double[3];
        r.lag = new double[3];
        r.worstRatio = 1;
        for (int k = 0; k < 3; k++) {
            int j = r.via[k], port = d.r[k];
            r.tx[k] = r.moved[k] * ratio(r.cap[port], r.offered[port]);
            r.worstRatio = min(r.worstRatio, r.tx[k] / e.load[k]);
            r.lag[k] = chip == 4 ? 0
                : e.delay + .5 * (abs(j - k) + abs(port - j))
                    + (r.used[j] > e.load[k] ? max(0, 2 + e.blend[2].effect("queue")) : 0)
                    + (d.via[k] == r.fault ? 1 : 0);
            lagPenalty += max(0, r.lag[k] - 7);
        }
        r.over = max(0, e.required - ResonanceModel.sum(r.tx));
        r.cost = 100 * r.over / e.required + r.empty * 10 + 1.5 * lagPenalty;
        r.reason = reason(e, r);
        r.ok = r.reason.isEmpty();
    }

    private static String reason(ResonanceResult e, Run r) {
        if (e.required > e.bandwidth) return "总线缺 " + ResonanceModel.bw(e.required - e.bandwidth);
        for (int j = 0; j < 3; j++) {
            if (r.used[j] > r.lanes[j]) return RELAY[j] + " 缺 " + ResonanceModel.bw(r.used[j] - r.lanes[j]);
        }
        for (int j = 0; j < 3; j++) {
            if (r.offered[j] > r.cap[j]) return PORT[j] + " 口缺 " + ResonanceModel.bw(r.offered[j] - r.cap[j]);
        }
        return "";
    }

    private static void bounds(ResonanceResult e, Run r, double[] outputs) {
        Bound b = r.bound;
        b.port = "总线";
        b.rate = e.bandwidth;
        for (int j = 0; j < 3; j++) {
            if (r.used[j] > 0) {
                double rate = e.required * r.lanes[j] / r.used[j];
                if (rate < b.rate) {
                    b.rate = rate;
                    b.port = RELAY[j];
                }
            }
            if (e.actual[j] > 0) {
                double rate = e.required * outputs[j] / e.actual[j];
                if (rate < b.rate) {
                    b.rate = rate;
                    b.port = PORT[j] + " 口";
                }
            }
        }
    }

    private static void summarize(ResonanceResult e, int banks) {
        Run normal = e.runs[0];
        e.cap = normal.cap;
        e.lanes = normal.lanes;
        e.delivered = ResonanceModel.sum(normal.tx);
        e.netOK = normal.ok;
        e.netReason = normal.reason;
        e.worst = e.limiting = e.fallback = e.runs[1];
        e.reserveOK = true;
        for (int i = 1; i < 4; i++) {
            Run fault = e.runs[i];
            if (fault.cost > e.worst.cost) e.worst = fault;
            if (fault.worstRatio < e.limiting.worstRatio) e.limiting = fault;
            if (fault.bound.rate < e.fallback.bound.rate) e.fallback = fault;
            e.reserveOK &= fault.ok;
        }
        double ratio = e.limiting.worstRatio;
        e.reserveCeiling = e.reserveOK ? 100 : min(79, (int) (100 * (ratio * ratio)));
        int cap = banks < 2 ? 0 : banks < 3 ? 90 : 100;
        e.lineLimit = normal.ok ? min(cap, streamLimit(normal.bound.rate)) : 0;
        e.spareLimit = min(e.lineLimit, streamLimit(e.fallback.bound.rate));
    }
}
