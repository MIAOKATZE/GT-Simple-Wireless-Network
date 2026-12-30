// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.render;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Random;
import java.util.stream.IntStream;

import org.junit.Test;

public class LinkNodeBrightnessTest {

    @Test
    public void bothDirectionsMatchOriginalAtBoundariesAndAfterTimeJumps() {
        IntStream.range(0, 4)
            .parallel()
            .forEach(LinkNodeBrightnessTest::checkTimeline);
    }

    @Test
    public void cachedWallAlphaMatchesEveryStreamedByteAndSkipsUnchangedUploads() {
        int columns = LinkNodeVisuals.WALL_COLUMNS;
        int count = LinkNodeVisuals.CELLS.size();
        assertTrue(count <= columns);
        double[][] lights = new double[2][count];
        for (float opacity : new float[] { .05F, .48F, 1F }) {
            int[] pixels = new int[columns * 2];
            for (int tick = 0; tick <= 400; tick++) {
                LinkNodeVisuals.fillBrightness(tick / 20D, lights);
                if (tick == 0) assertTrue(LinkNodeVisuals.writeWallAlpha(lights, opacity, pixels));
                else LinkNodeVisuals.writeWallAlpha(lights, opacity, pixels);
                assertFalse(LinkNodeVisuals.writeWallAlpha(lights, opacity, pixels));
                for (int direction = 0; direction < 2; direction++) {
                    for (int i = 0; i < count; i++) {
                        double light = original(LinkNodeVisuals.CELLS.get(i), tick / 20D, direction == 0);
                        float a = (float) (opacity * (.25 + light * .6));
                        assertEquals((int) (a * 255) << 24 | 0xffffff, pixels[direction * columns + i]);
                    }
                }
            }
        }
    }

    private static void checkTimeline(int worker) {
        double[][] light = new double[2][LinkNodeVisuals.CELLS.size()];
        Random random = new Random(1798 + worker);
        for (double base : new double[] { Integer.MIN_VALUE * 10D, -10, 0, 10, Integer.MAX_VALUE * 10D }) {
            for (double offset : new double[] { 7, 0, .45, 5, 10, 7 }) {
                double t = base + offset;
                check(light, Math.nextDown(t));
                check(light, t);
                check(light, Math.nextUp(t));
            }
        }
        for (int i = 0; i < 500; i++) {
            double t = random.nextDouble() * 2e6 - 1e6;
            check(light, t);
            check(light, t + .017);
            check(light, t + 10);
            check(light, t);
        }
    }

    private static void check(double[][] light, double seconds) {
        LinkNodeVisuals.fillBrightness(seconds, light);
        for (int i = 0; i < LinkNodeVisuals.CELLS.size(); i++) {
            LinkNodeVisuals.Cell cell = LinkNodeVisuals.CELLS.get(i);
            for (int direction = 0; direction < 2; direction++) {
                double expected = original(cell, seconds, direction == 0);
                double actual = light[direction][i];
                // Java 8's interpreted and compiled Math.sin may differ by one ulp before squaring.
                assertEquals(expected, actual, Math.ulp(expected) * 4);
                assertEquals((float) expected, (float) actual, 0);
                assertEquals(actual, LinkNodeVisuals.brightness(cell, seconds, direction == 0), 0);
            }
        }
    }

    // The original per-cell formula is independent of the renderer's frame and schedule caches.
    private static double original(LinkNodeVisuals.Cell cell, double seconds, boolean energy) {
        double cycle = Math.floor(seconds / 10);
        double p = seconds - cycle * 10;
        if (p < 5) {
            double band = (energy ? 3 - cell.ring : cell.ring) / 3D;
            double arrival = .45 + band * 3.5;
            return Math.max(0, 1 - Math.abs(p - arrival) / .65);
        }
        int seed = ((cell.q + 3) * 7 + cell.r + 3) ^ (int) cycle * 0x9E3779B9;
        double light = 0;
        for (int flash = 0; flash < 2; flash++) {
            int event = seed ^ (flash + 1) * 0x85EBCA6B;
            if (randomUnit(event) >= .6) continue;
            double duration = .75 + randomUnit(event ^ 0xC2B2AE35) * .4;
            double start = randomUnit(event ^ 0x27D4EB2F) * (5 - duration);
            double progress = (p - 5 - start) / duration;
            if (progress > 0 && progress < 1) {
                double envelope = Math.sin(progress * Math.PI);
                light = Math.max(light, envelope * envelope);
            }
        }
        return light;
    }

    private static double randomUnit(int seed) {
        seed ^= seed >>> 16;
        seed *= 0x85EBCA6B;
        seed ^= seed >>> 13;
        seed *= 0xC2B2AE35;
        seed ^= seed >>> 16;
        return (seed >>> 8) / 16777216D;
    }
}
