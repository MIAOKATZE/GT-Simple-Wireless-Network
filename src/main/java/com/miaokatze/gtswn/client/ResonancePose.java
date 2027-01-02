// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client;

import static java.lang.Math.abs;
import static java.lang.Math.cos;
import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.lang.Math.sin;
import static java.lang.Math.sqrt;

/** Reusable 64-instance frame for both shader and fixed-function rendering. Each column stores an axis and a centre. */
final class ResonancePose {

    static final int COUNT = 64;
    static final int STRIDE = 12;
    static final float SCALE = 6; // Four simulation units span 24 blocks.
    private static final double TAU = Math.PI * 2;
    // Minimum-distance assignment of lattice sites to the three interleaved tracks of the half-twist.
    private static final int[] DESTINATION = { 35, 55, 45, 46, 34, 54, 49, 47, 32, 8, 51, 3, 30, 29, 28, 27, 37, 15, 42,
        44, 12, 56, 48, 0, 33, 53, 50, 2, 31, 7, 5, 26, 38, 16, 41, 43, 36, 58, 18, 20, 11, 57, 1, 22, 9, 6, 4, 25, 39,
        40, 17, 19, 14, 60, 61, 63, 13, 59, 62, 21, 10, 52, 24, 23 };
    private final float[] data = new float[COUNT * STRIDE];
    private final float[] sides = new float[COUNT];
    private final int[] handedness = new int[COUNT];
    private final double[] goal = new double[7];

    ResonancePose() {
        // Fix the quaternion sign once, even if the destination tilts through 180 degrees.
        for (int id = 0; id < COUNT; id++) {
            loop(DESTINATION[id], 0);
            handedness[id] = goal[6] < 0 ? -1 : 1;
        }
    }

    private void loop(int id, double time) {
        int track = id < 21 ? 0 : id < 46 ? 1 : -1;
        int steps = track == 0 ? 21 : track > 0 ? 25 : 18;
        int n = track == 0 ? id : track > 0 ? id - 21 : id - 46;
        double u = TAU * (n + .5) / steps;
        double radius = 1.285 + .004 * sin(3 * u - .19 * time);
        double twist = .5 * u + .41 * sin(u);
        double orb = u - .65 + .013 * sin(.067 * time);
        double b = .58 + .012 * cos(.10 * time), a = .25 + .014 * sin(.11 * time);
        double d = radius + .435 * track * sin(twist);
        double dx = d * cos(orb), dy = .11 * sin(orb * 2) + .435 * track * cos(twist), dz = d * sin(orb);
        double depth = dy * sin(b) + dz * cos(b);
        goal[0] = cos(a) * dx - sin(a) * depth;
        goal[1] = dy * cos(b) - dz * sin(b);
        goal[2] = sin(a) * dx + cos(a) * depth;
        double ca = cos(a / 2), sa = sin(a / 2), cb = cos(b / 2), sb = sin(b / 2);
        double co = cos(orb / 2), so = sin(orb / 2), ct = cos(twist / 2), st = sin(twist / 2);
        double r = sb * ca, v = -sa * cb, s = sa * sb, t = ca * cb;
        double i = so * st, j = -so * ct, k = -co * st, h = co * ct;
        goal[3] = r * h + t * i + v * k - s * j;
        goal[4] = v * h + t * j + s * i - r * k;
        goal[5] = s * h + t * k + r * j - v * i;
        goal[6] = t * h - r * i - v * j - s * k;
    }

    private void orient(int i, double f, double left, double x, double y, double z) {
        double w = left * sqrt(1 - x * x - y * y - z * z) + f * goal[6];
        x = x * left + f * goal[3];
        y = y * left + f * goal[4];
        z = z * left + f * goal[5];
        double scale = 2 / (x * x + y * y + z * z + w * w);
        double xx = scale * x * x, yy = scale * y * y, zz = scale * z * z;
        double xy = scale * x * y, xz = scale * x * z, yz = scale * y * z;
        double xw = scale * x * w, yw = scale * y * w, zw = scale * z * w;
        data[i] = (float) (1 - yy - zz);
        data[i + 1] = (float) (xy + zw);
        data[i + 2] = (float) (xz - yw);
        data[i + 4] = (float) (xy - zw);
        data[i + 5] = (float) (1 - xx - zz);
        data[i + 6] = (float) (yz + xw);
        data[i + 8] = (float) (xz + yw);
        data[i + 9] = (float) (yz - xw);
        data[i + 10] = (float) (1 - xx - yy);
    }

    private double support(int i, double x, double y, double z) {
        return abs(x * data[i] + y * data[i + 1] + z * data[i + 2])
            + abs(x * data[i + 4] + y * data[i + 5] + z * data[i + 6])
            + abs(x * data[i + 8] + y * data[i + 9] + z * data[i + 10]);
    }

    // Restrict both oriented boxes to their own side of the bisector, leaving air between neighbouring crystals.
    private void separate() {
        for (int a = 0; a < COUNT; a++) {
            int i = a * STRIDE;
            for (int b = 0; b < a; b++) {
                int j = b * STRIDE;
                double x = (double) data[i + 3] - data[j + 3];
                double y = (double) data[i + 7] - data[j + 7];
                double z = (double) data[i + 11] - data[j + 11];
                double q = x * x + y * y + z * z;
                double larger = max(sides[a], sides[b]);
                if (q > 4 * larger * larger) continue;
                sides[a] = (float) min(sides[a], .887 * q / support(i, x, y, z));
                sides[b] = (float) min(sides[b], .887 * q / support(j, x, y, z));
            }
        }
        for (int a = 0; a < COUNT; a++) {
            double half = .5 * sides[a];
            for (int j = a * STRIDE; j < (a + 1) * STRIDE; j += 4) {
                data[j] *= half;
                data[j + 1] *= half;
                data[j + 2] *= half;
            }
        }
    }

    private static double tremor(double t, double s) {
        return .57 * sin((6.2 + 1.1 * sin(s)) * t + s) + .30 * sin((9.1 + 1.5 * cos(s)) * t - 2.11 * s)
            + .13 * sin((13.2 + 1.7 * sin(.63 * s)) * t + 3.09 * s);
    }

    private void orbit(double time) {
        double phase = TAU * (time % 16) / 16;
        double tilt = .46 + .065 * sin(phase), heading = .25 + .12 * sin(phase * 2);
        double bank = .36 * sin(phase), cb = cos(bank), sb = sin(bank);
        double nx = -sin(heading) * sin(tilt), ny = cos(tilt), nz = cos(heading) * sin(tilt);
        double c = cos(phase), s = sin(phase);
        for (int i = 0; i < data.length; i += STRIDE) {
            for (int k = 0; k < 4; k++) {
                int j = i + (k == 3 ? 3 : 4 * k), step = k == 3 ? 4 : 1;
                double x = data[j], y = data[j + step], z = data[j + 2 * step];
                double along = (1 - c) * (nx * x + ny * y + nz * z);
                double u = c * x + s * (ny * z - nz * y) + nx * along;
                double v = c * y + s * (nz * x - nx * z) + ny * along;
                data[j] = (float) (cb * u - sb * v);
                data[j + step] = (float) (sb * u + cb * v);
                data[j + 2 * step] = (float) (c * z + s * (nx * y - ny * x) + nz * along);
            }
        }
    }

    private static double lerp(double x, double y, double t) {
        return x + (y - x) * t;
    }

    float[] frame(double seconds, double relief) {
        double shake = 1 / (1 - .62 * relief);
        for (int id = 0; id < COUNT; id++) {
            int i = id * STRIDE;
            double seed = (id + 1) * 2.39996323;
            loop(DESTINATION[id], seconds);
            double sx = .609 * ((id & 3) - 1.5);
            double sy = .609 * ((id >> 4) - 1.5);
            double sz = .609 * (((id >> 2) & 3) - 1.5);
            double dx = sx - goal[0], dy = sy - goal[1], dz = sz - goal[2];
            double spread = .035 * min(1, sqrt(dx * dx + dy * dy + dz * dz) / .60) * shake;
            double x = lerp(sx + spread * tremor(seconds, seed), goal[0], relief);
            double y = lerp(sy + spread * tremor(seconds, seed + 32.2), goal[1], relief);
            double z = lerp(sz + spread * tremor(seconds, seed - 17.4), goal[2], relief);
            data[i + 3] = (float) x;
            data[i + 7] = (float) y;
            data[i + 11] = (float) z;
            orient(
                i,
                relief * handedness[id],
                1 - relief,
                .025 * shake * tremor(seconds, seed - 4.7),
                .024 * shake * tremor(seconds, seed + 9.4),
                .022 * shake * tremor(seconds, seed + 1.2));
            sides[id] = (float) min(lerp(.448, .30, relief), (1.985 - sqrt(x * x + y * y + z * z)) * 2 / sqrt(3));
        }
        separate();
        orbit(seconds);
        return data;
    }
}
