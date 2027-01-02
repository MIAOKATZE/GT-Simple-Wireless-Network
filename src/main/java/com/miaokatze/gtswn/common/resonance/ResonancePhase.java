// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import static java.lang.Math.abs;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.Math.round;

import java.util.Arrays;

import com.miaokatze.gtswn.common.resonance.ResonanceModel.Material;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Blend;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Scope;

final class ResonancePhase {

    private ResonancePhase() {}

    static void measure(ResonanceResult e) {
        Blend m = e.blend[1];
        double[] a = e.blend[0].v, b = m.v, v = m.bond;
        int z = e.z[1];
        Scope s = e.scope;
        int trim = (int) ResonanceModel
            .clip(round(b[0] + 9 * v[1] + m.effect("phi") + (z == 1 ? -12 : z == 4 ? 10 : 0)), -90, 90);
        int gain = (int) round(b[1]), filter = (int) round(b[2]);
        double spread = 0;
        for (int k : m.active) spread += m.share[k] * abs(m.attrs[k][0] - b[0]);
        e.dials = new int[] { trim, gain, filter, 1 << min(3, (int) (spread / 15)) };
        s.ref = round((2.25 + (a[2] - 50) * .009) * 100) / 100.0;
        double adjust = 1 - .045 * m.tier;
        s.phi = (trim + e.imbalance * .65) * adjust * max(0, 1 - m.effect("pPull"));
        e.baseV = 2.25 + .005 * (a[1] - 50)
            - .12 * v[0]
            - .06 * v[2]
            + m.effect("v")
            + (z == 5 ? .16 : z == 6 ? -.16 : 0);
        e.baseV += (s.ref - e.baseV) * min(1, m.effect("vPull"));
        s.volt = s.ref + (gain / 100.0 * e.baseV - s.ref) * adjust;
        s.harm = (.22 + spread * .004 + e.resid[2] * .012) * (1 - .20 * filter) * adjust * max(0, 1 - m.effect("harm"));
        s.dc = ((a[0] - 50) * .005 + .009 * e.drive) * (1 - v[3] * .5)
            * (z == 2 ? .5 : 1)
            * (e.pair[0] ? .5 : 1)
            * adjust
            * max(0, 1 - m.effect("bias"));
        if (z == 3) {
            s.harm /= 2;
            s.phi /= 2;
        }
        if (z == 6) s.harm *= .75;
        if (z == 7) s.harm *= .6;
        if (e.pair[4]) s.harm *= .5;

        // Closed-form RMS over one full period, independent of screen resolution or time base.
        double phase = s.phi * (2 * Math.PI) / 360;
        double dx = s.ref - s.volt * Math.cos(phase), dy = s.volt * Math.sin(phase);
        e.raw[1] = 100 * Math.sqrt(dx * dx + dy * dy + s.harm * s.harm + 2 * s.dc * s.dc) / s.ref;
        e.imp = max(0, 50 + .4 * spread - 12 * v[2] - (z == 1 ? 8 : 0) + m.effect("imp"));
        e.load = new double[] {
            28 + m.effect("I")
                + .45 * (e.dist[0] + e.dist[3])
                + .12 * (e.imp - 50)
                - 4 * v[0]
                + .10 * abs(trim)
                - (z == 4 ? 3 : 0)
                + (e.z[2] == 6 && !e.pair[6] ? 2 : 0),
            30 + m.effect("II")
                + .46 * e.dist[2]
                + .16 * abs(gain - 100)
                - 5 * v[1]
                + (z == 5 ? 2 : 0)
                - (e.z[2] == 6 ? 7 : 0)
                - (e.pair[6] ? 4 : 0),
            28 + m.effect("III")
                + .45 * (e.dist[1] + e.dist[4])
                + (z == 7 ? 1 : 2.8) * filter
                + (e.pair[5] ? -2 : e.z[0] == 6 ? 3 : 0) };
        for (int i = 0; i < 3; i++) {
            e.load[i] = max(1, round(e.load[i] + (z == 3 && !e.pair[3] ? 3 : 0) + (e.z[0] == 3 && !e.pair[2] ? 2 : 0)));
        }
        jitter(e, m, s);
    }

    private static void jitter(ResonanceResult e, Blend m, Scope s) {
        Material[] foil = ResonanceModel.materials[1];
        int arms = 0;
        boolean hasUhv = false;
        for (int k : m.effective) {
            if (foil[k].rank >= 8) arms++;
            if (foil[k].rank == 8) hasUhv = true;
        }
        s.gain = m.v[1];
        s.bridge = arms >= 4 && hasUhv ? min(1, max(0, 1.15 - abs(s.gain - 100))) : 0;
        double power = 0, fraction = 1 - .615 * s.bridge;
        for (int k : m.active) {
            Material g = foil[k];
            boolean effective = Arrays.binarySearch(m.effective, k) >= 0;
            boolean unstable = g.tagId >= 2 && !m.suppressed[k];
            double width = ResonanceModel.spreadByFoil[g.rank]
                * (unstable ? 1.24 : g.tagId == 0 && effective ? .92 : 1);
            power += m.share[k] * (width * width) * (effective && g.rank >= 8 ? fraction * fraction : 1);
        }
        s.jitter = Math.sqrt(power);
        int stable = (int) (100 / (1 + Math.pow(max(0, s.jitter - .68) / 6, 1.35)));
        s.limit = e.phaseLimit = m.effective.length < 2 ? 0 : min(m.effective.length < 3 ? 90 : 100, stable);
    }
}
