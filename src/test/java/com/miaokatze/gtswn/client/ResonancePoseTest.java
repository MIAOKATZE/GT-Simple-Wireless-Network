// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ResonancePoseTest {

    @Test
    public void movingCubesKeepClearanceAndStayInsideTheTwentyFourBlockField() {
        ResonancePose pose = new ResonancePose();
        for (int step = 0; step <= 100; step++) {
            float[] f = pose.frame(step * .376, step * .01);
            for (int i = 0; i < f.length; i += 12) {
                double radius = length(f[i + 3], f[i + 7], f[i + 11]);
                double half = length(f[i], f[i + 1], f[i + 2]);
                assertTrue(half > .02);
                assertTrue((radius + Math.sqrt(3) * half) * ResonancePose.SCALE <= 12);
                for (int j = i + 4; j < i + 12; j += 4) assertEquals(half, length(f[j], f[j + 1], f[j + 2]), 1e-6);
                for (int j = 0; j < i; j += 12) {
                    double x = f[i + 3] - f[j + 3], y = f[i + 7] - f[j + 7], z = f[i + 11] - f[j + 11];
                    double spacing = x * x + y * y + z * z;
                    double width = support(f, i, x, y, z) + support(f, j, x, y, z);
                    assertTrue(spacing > width);
                }
            }
        }
    }

    @Test
    public void stableLoopStillOrbitsAndChangingRecipeDoesNotResetItsClock() {
        ResonancePose pose = new ResonancePose();
        float[] start = pose.frame(1.875, 1)
            .clone();
        float[] next = pose.frame(2.875, 1);
        assertTrue(length(next[3] - start[3], next[7] - start[7], next[11] - start[11]) > .1);
        pose.frame(4.5, 0);
        assertArrayEquals(start, pose.frame(1.875, 1), 0);
    }

    private static double support(float[] frame, int i, double x, double y, double z) {
        double total = 0;
        for (int j = i; j < i + 12; j += 4) total += Math.abs(x * frame[j] + y * frame[j + 1] + z * frame[j + 2]);
        return total;
    }

    private static double length(double x, double y, double z) {
        return Math.sqrt(x * x + y * y + z * z);
    }
}
