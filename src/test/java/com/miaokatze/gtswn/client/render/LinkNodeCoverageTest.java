// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.render;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

public class LinkNodeCoverageTest {

    private final LinkNodeCoverage coverage = new LinkNodeCoverage();

    @Test
    public void thinWallsOnlyMissWhenClearOfThePaddedCenters() {
        assertFalse(coverage.mayCover(-3, -.1, 3, -.1, 3, .1, -3, .1));
        assertTrue(coverage.mayCover(-3, -.4375, 3, -.4375, 3, -.4374, -3, -.4374));
        assertTrue(coverage.mayCover(-.5625, -1, -.5625, 1, -.5626, 1, -.5626, -1));
        assertTrue(coverage.mayCover(.5, .5, .5, .5, .5, .5, .5, .5));
        // The diagonal touches the corner of the margin square at (.5625, .4375).
        assertTrue(coverage.mayCover(.125, 0, .25, 0, 1, .75, 1, .875));
        assertFalse(coverage.mayCover(.25, 0, .375, 0, 1, .625, 1, .75));
        assertFalse(coverage.mayCover(-2, -1.75, -2, -1.625, 3, 3.375, 3, 3.25));
    }

    @Test
    public void largeOrInvalidProjectionsAreAlwaysKept() {
        assertTrue(coverage.mayCover(0, 0, 9, 0, 9, .1, 0, .1));
        assertTrue(coverage.mayCover(0, 0, .1, 0, .1, 9, 0, 9));
        for (double x : new double[] { Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, 1e20 }) {
            assertTrue(coverage.mayCover(x, 0, x, .1, x, .2, x, .3));
        }
    }

    @Test
    public void anyConvexCombinationNearAPixelCenterSurvivesEitherWinding() {
        Random random = new Random(0xC07E);
        for (int i = 0; i < 10000; i++) {
            // Opposite corners straddle the origin on each diagonal. Dyadic fractions keep contacts exact.
            double ax = signed(random), ay = signed(random), bx = signed(random), by = signed(random);
            double u = (1 + random.nextInt(16)) / 8D, v = (1 + random.nextInt(16)) / 8D;
            double cx = -u * ax, cy = -u * ay, dx = -v * bx, dy = -v * by;
            double s = random.nextInt(9) / 8D, t = random.nextInt(9) / 8D;
            double px = (1 - t) * ((1 - s) * ax + s * bx) + t * ((1 - s) * dx + s * cx);
            double py = (1 - t) * ((1 - s) * ay + s * by) + t * ((1 - s) * dy + s * cy);
            double x = random.nextInt(2048) - 1024 + .5 + (random.nextInt(3) - 1) / 16D - px;
            double y = random.nextInt(2048) - 1024 + .5 + (random.nextInt(3) - 1) / 16D - py;
            assertTrue(coverage.mayCover(x + ax, y + ay, x + bx, y + by, x + cx, y + cy, x + dx, y + dy));
            assertTrue(coverage.mayCover(x + ax, y + ay, x + dx, y + dy, x + cx, y + cy, x + bx, y + by));
        }
    }

    private static double signed(Random random) {
        return (random.nextInt(65) - 32) / 32D;
    }
}
