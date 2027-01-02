// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import static java.lang.Math.abs;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.Math.round;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

import com.miaokatze.gtswn.common.resonance.ResonanceResult.Blend;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Sampling;

/** The same quasi-random quantiles are reused for all recipes and all five spatial modes. */
final class ResonanceField {

    private static final int POINTS = 512;
    private static final double TAU = 2 * Math.PI;
    private static final double[][][] WAVES = waves();

    private ResonanceField() {}

    private static double radicalInverse(int n, int base) {
        double value = 0, place = 1;
        while (n > 0) {
            place /= base;
            value += n % base * place;
            n /= base;
        }
        return value;
    }

    private static double invert(double hi, DoubleUnaryOperator f) {
        double lo = 0;
        for (int i = 0; i < 40; i++) {
            double mid = (hi + lo) / 2;
            if (f.applyAsDouble(mid) < 0) lo = mid;
            else hi = mid;
        }
        return (lo + hi) / 2;
    }

    // In polar coordinates r²/2 is Gamma(1, 2 or 3; scale 1), independent of the angle.
    private static double[][][] waves() {
        double[][][] waves = new double[5][POINTS][3];
        for (int k = 1; k <= POINTS; k++) {
            double angle = TAU * radicalInverse(k, 3), u = radicalInverse(k, 2), seed = radicalInverse(k, 5);
            double r1 = Math.sqrt(-2 * Math.log(u));
            double r2 = Math.sqrt(2 * invert(30, t -> u - Math.exp(-t) * (1 + t)));
            double r3 = Math.sqrt(2 * invert(30, t -> u - Math.exp(-t) * (1 + t + t * t / 2)));
            double[] radii = { r1, r2, r2, r2, r3 };
            double[] angles = { angle, invert(TAU, t -> t + Math.sin(2 * t) / 2 - angle),
                invert(TAU, t -> t - Math.sin(2 * t) / 2 - angle), angle,
                invert(TAU, t -> t - Math.sin(4 * t) / 4 - angle) };
            for (int m = 0; m < 5; m++) {
                double[] point = waves[m][k - 1];
                point[0] = radii[m] * Math.cos(angles[m]);
                point[1] = radii[m] * Math.sin(angles[m]);
                point[2] = seed;
            }
        }
        return waves;
    }

    private static double[] targets(double[] f, double[] m) {
        double x = ResonanceModel.clip(round(2 * ((f[0] - 50) / 14 + m[0] / 45)) / 2.0, -4, 4);
        double y = ResonanceModel.clip(round(2 * ((f[1] - 50) / 14 + (m[1] - 100) / 16)) / 2.0, -4, 4);
        double c = ResonanceModel.clip(round((50 - f[2]) / 16 + (m[2] - 2) / 2), -3, 3);
        return new double[] { 15 - x + y - c, 19 + x + y - c, 32 + 4 * c, 19 - x - y - c, 15 + x - y - c };
    }

    static void sample(ResonancePlan d, ResonanceResult e) {
        Blend f = e.blend[0];
        e.goals = targets(f.v, e.blend[1].v);
        configure(d, e, f);
        int size = f.share.length;
        e.rates = new double[size];
        e.centers = new double[size][];
        e.byType = new int[size][5];
        for (int k = 0; k < size; k++) {
            Map<String, Double> shift = f.shifts.getOrDefault(k, Collections.emptyMap());
            e.rates[k] = f.share[k] * (1 + (k == 12 ? .18 * f.bond[2] : 0) + shift.getOrDefault("pct", 0.0) / 100);
            e.mass += e.rates[k];
            e.centers[k] = center(k, d, f, e.sampling.wide, shift);
        }
        double[] weights = new double[f.active.length];
        double accumulated = 0;
        for (int j = 0; j < f.active.length; j++) weights[j] = accumulated += e.rates[f.active[j]] / e.mass;
        e.points = new double[e.valid ? POINTS : 0][4];
        for (int index = 0; index < e.points.length; index++) {
            int j = 0;
            while (j < weights.length - 1 && weights[j] <= WAVES[0][index][2]) j++;
            place(e, d, f.active[j], index);
        }
        for (int j = 0; j < f.active.length; j++) {
            int id = f.active[j];
            if (total(e.byType[id]) == 0) transfer(e, d, f, id, weights[j] - e.rates[id] / (2 * e.mass));
        }
        double[] r = e.resid;
        e.raw = new double[3];
        for (int k = 0; k < 5; k++) {
            e.dist[k] = e.counts[k] / 5.12;
            r[k] = e.dist[k] - e.goals[k];
            e.raw[0] += abs(r[k]) / 2;
        }
        e.imbalance = r[0] + r[3] - r[1] - r[4];
        e.drive = r[0] + r[1] - r[3] - r[4];
    }

    private static void configure(ResonancePlan d, ResonanceResult e, Blend f) {
        Sampling s = e.sampling;
        int[] steps = ResonanceModel.fluidResolution;
        int effectiveSteps = 100, fine = 0;
        s.shapes = new double[5];
        for (int k : f.active) s.base += steps[k] * f.share[k];
        for (int k : f.effective) {
            effectiveSteps = min(effectiveSteps, steps[k]);
            if (steps[k] == 100) fine++;
            if (steps[k] >= 81) s.shapes[d.wave[k]] += f.share[k];
        }
        s.wide = fine >= 3;
        Arrays.sort(s.shapes);
        for (int i = 0; i < 2; i++) {
            double t = s.shapes[i];
            s.shapes[i] = s.shapes[4 - i];
            s.shapes[4 - i] = t;
        }
        s.modes = effectiveSteps >= 100 ? 1 : effectiveSteps >= 92 ? 2 : 4;
        s.overlap = f.progress && s.modes > 1 ? min(1, s.shapes[s.modes - 1] * 5) : 0;
        e.resolution = max(1, (int) (s.base + s.overlap * max(0, 100 - max(81, s.base)) + 1e-9));
        e.fitLimit = f.effective.length < 2 ? 0 : min(e.resolution, f.effective.length < 3 ? 90 : 100);
    }

    private static double[] center(int k, ResonancePlan d, Blend f, boolean wide, Map<String, Double> shift) {
        int z = d.z[0];
        double[] a = f.attrs[k] == null ? ResonanceModel.materials[0][k].grain : f.attrs[k];
        double span = 1 - shift.getOrDefault("pull", 0.0);
        double ox = 50 + (a[0] - 50) * .66 * span
            + shift.getOrDefault("x", 0.0)
            + (k == 0 ? 6 * f.bond[0] : 0)
            - 4 * f.bond[3]
            + (z == 2 ? -5 : z == 7 ? 5 : 0);
        double oy = 50 + (a[1] - 50) * .38 * span
            + shift.getOrDefault("y", 0.0)
            + (z == 3 ? 8 : z == 5 ? 5 : z == 8 ? -6 : 0);
        double sx = 9 + (wide && ResonanceModel.fluidResolution[k] == 100 && d.wave[k] == 0 ? 6 : 0)
            + a[2] * .18
            + shift.getOrDefault("sx", 0.0)
            + 2 * f.bond[1]
            + (z == 1 ? 5 : z == 6 ? -3 : z == 8 ? -2 : 0);
        double sy = 8 + a[2] * .20 + shift.getOrDefault("sy", 0.0) + (z == 4 ? 6 : z == 5 ? 3 : z == 6 ? -3 : 0);
        return new double[] { ox + 5 * d.nozzle[k][0], oy + 5 * d.nozzle[k][1], max(2, sx), max(2, sy), ox, oy };
    }

    private static double snap(double n, int resolution) {
        double reflected = 100 - abs((n % 200 + 200) % 200 - 100);
        return round(reflected * resolution / 50) * 50.0 / resolution;
    }

    private static void place(ResonanceResult e, ResonancePlan d, int id, int index) {
        double[] c = e.centers[id], delta = WAVES[d.wave[id]][index], p = e.points[index];
        p[0] = snap(c[0] + c[2] * delta[0], e.resolution);
        p[1] = snap(c[1] + c[3] * delta[1], e.resolution);
        int zone = ResonanceModel.field(p[0], p[1]);
        p[2] = id;
        p[3] = zone;
        e.counts[zone]++;
        e.byType[id][zone]++;
    }

    private static int total(int[] bins) {
        return bins[0] + bins[1] + bins[2] + bins[3] + bins[4];
    }

    // Every trace receives at least one sample. Move the nearest quantile of the most overrepresented donor.
    private static void transfer(ResonanceResult e, ResonancePlan d, Blend f, int id, double target) {
        int donor = -1, chosen = -1;
        double extra = Double.NEGATIVE_INFINITY, nearest = Double.POSITIVE_INFINITY;
        for (int k : f.active) {
            int n = total(e.byType[k]);
            double diff = n - POINTS * e.rates[k] / e.mass;
            if (n > 1 && diff > extra) {
                donor = k;
                extra = diff;
            }
        }
        for (int j = 0; j < POINTS; j++) {
            if (e.points[j][2] != donor) continue;
            double gap = abs(WAVES[0][j][2] - target);
            if (gap < nearest) {
                chosen = j;
                nearest = gap;
            }
        }
        int zone = (int) e.points[chosen][3];
        e.counts[zone]--;
        e.byType[donor][zone]--;
        place(e, d, id, chosen);
    }
}
