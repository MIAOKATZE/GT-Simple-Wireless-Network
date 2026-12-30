// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TerminalWheelGeometryTest {

    @Test
    public void allEightIconCentersHitTheirClockwiseSector() {
        for (int index = 0; index < 8; index++) {
            double angle = TerminalWheelGeometry.angle(index);
            assertEquals(index, TerminalWheelGeometry.sector(Math.cos(angle) * 99, Math.sin(angle) * 99, 49, 136));
        }
    }

    @Test
    public void centerAndOutsideNeverActivateAnyTerminal() {
        assertEquals(-1, TerminalWheelGeometry.sector(0, 0, 49, 136));
        assertEquals(-1, TerminalWheelGeometry.sector(0, -48, 49, 136));
        assertEquals(-1, TerminalWheelGeometry.sector(0, -137, 49, 136));
    }

    @Test
    public void visibleGapsAreNotClickableAndAdjacentWedgesStayDistinct() {
        for (int index = 0; index < 8; index++) {
            double border = TerminalWheelGeometry.angle(index) + TerminalWheelGeometry.STEP / 2;
            assertEquals(-1, at(border));
            assertEquals(index, at(border - TerminalWheelGeometry.gapAngle(100) * 2));
            assertEquals((index + 1) % 8, at(border + TerminalWheelGeometry.gapAngle(100) * 2));
        }
    }

    @Test
    public void dividerWidthIsConstantAtInnerMiddleAndOuterRadii() {
        for (int index = 0; index < 8; index++) for (int zone = 0; zone < 4; zone++) {
            for (double radius : new double[] { TerminalWheelGeometry.inner(zone),
                TerminalWheelGeometry.centerRadius(zone), TerminalWheelGeometry.outer(zone) }) {
                double left = TerminalWheelGeometry.end(index, TerminalWheelGeometry.MAIN, radius);
                double right = TerminalWheelGeometry.start((index + 1) % 8, TerminalWheelGeometry.MAIN, radius);
                double distance = Math
                    .hypot(radius * (Math.cos(left) - Math.cos(right)), radius * (Math.sin(left) - Math.sin(right)));
                assertEquals(TerminalWheelGeometry.CONSTANT_GAP, distance, 1e-9);
            }
        }
    }

    @Test
    public void radiusAwareDrawnEdgesMatchHitEdgesForEveryButton() {
        double epsilon = 1e-6;
        for (int index = 0; index < 8; index++) for (int zone = 0; zone < 4; zone++) {
            for (double fraction : new double[] { 0.01, 0.5, 0.99 }) {
                double radius = TerminalWheelGeometry.inner(zone)
                    + fraction * (TerminalWheelGeometry.outer(zone) - TerminalWheelGeometry.inner(zone));
                double start = TerminalWheelGeometry.start(index, zone, radius);
                double end = TerminalWheelGeometry.end(index, zone, radius);
                assertHit(index, zone, radius, start - epsilon, false);
                assertHit(index, zone, radius, start + epsilon, true);
                assertHit(index, zone, radius, end - epsilon, true);
                assertHit(index, zone, radius, end + epsilon, false);
            }
        }
    }

    @Test
    public void keyboardCyclesThroughEveryPresetAndWraps() {
        int index = 0;
        for (int expected = 1; expected <= 8; expected++) {
            index = TerminalWheelGeometry.next(index);
            assertEquals(expected % 8, index);
        }
    }

    @Test
    public void allThirtyTwoButtonCentersHaveExactlyOneHit() {
        for (int index = 0; index < 8; index++) for (int zone = 0; zone < 4; zone++) {
            double angle = TerminalWheelGeometry.centerAngle(index, zone);
            double radius = TerminalWheelGeometry.centerRadius(zone);
            double x = Math.cos(angle) * radius, y = Math.sin(angle) * radius;
            int hits = 0;
            for (int candidate = 0; candidate < 8; candidate++) for (int region = 0; region < 4; region++)
                if (TerminalWheelGeometry.contains(candidate, region, x, y)) {
                    assertEquals(index, candidate);
                    assertEquals(zone, region);
                    hits++;
                }
            assertEquals(1, hits);
        }
    }

    @Test
    public void auxiliaryBandsAreEightPercentWiderWithinOriginalOutline() {
        double thickness = 32 * 1.08 * 136 / 331;
        assertEquals(thickness, TerminalWheelGeometry.outer(3) - TerminalWheelGeometry.inner(3), 0.000001);
        assertEquals(thickness, TerminalWheelGeometry.outer(1) - TerminalWheelGeometry.inner(1), 0.000001);
        assertEquals(136, TerminalWheelGeometry.outer(1), 0);
    }

    @Test
    public void legacyRadialGapsStayEmptyAndOuterButtonsMeetAtClickableDivider() {
        for (int index = 0; index < 8; index++) {
            double angle = TerminalWheelGeometry.angle(index);
            double[] radii = { 0, TerminalWheelGeometry.inner(3) - 0.1,
                (TerminalWheelGeometry.outer(3) + TerminalWheelGeometry.inner(0)) / 2,
                (TerminalWheelGeometry.outer(0) + TerminalWheelGeometry.inner(1)) / 2, 136.1 };
            for (double radius : radii) for (int zone = 0; zone < 4; zone++) assertFalse(
                TerminalWheelGeometry.contains(index, zone, Math.cos(angle) * radius, Math.sin(angle) * radius));
            double radius = TerminalWheelGeometry.centerRadius(1);
            int hits = 0;
            for (int zone : new int[] { 1, 2 })
                if (TerminalWheelGeometry.contains(index, zone, Math.cos(angle) * radius, Math.sin(angle) * radius))
                    hits++;
            assertEquals(1, hits);
            assertTrue(TerminalWheelGeometry.contains(index, 0, Math.cos(angle) * 94, Math.sin(angle) * 94));
        }
    }

    private static int at(double angle) {
        return TerminalWheelGeometry.sector(Math.cos(angle) * 100, Math.sin(angle) * 100, 49, 136);
    }

    private static void assertHit(int index, int zone, double radius, double angle, boolean expected) {
        assertEquals(
            expected,
            TerminalWheelGeometry.contains(index, zone, Math.cos(angle) * radius, Math.sin(angle) * radius));
    }
}
