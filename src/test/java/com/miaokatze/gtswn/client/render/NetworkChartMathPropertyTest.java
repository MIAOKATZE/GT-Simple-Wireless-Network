// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

/** Property-based invariants for {@link NetworkChartMath} normalization, zero-inclusion, and bar bounds. */
public class NetworkChartMathPropertyTest {

    @Provide
    Arbitrary<Double> finiteDoubles() {
        return Arbitraries.oneOf(
            Arbitraries.of(
                -Double.MAX_VALUE,
                -1e150,
                -1e12,
                -1.0,
                -Double.MIN_VALUE,
                -0.0,
                0.0,
                Double.MIN_VALUE,
                1.0,
                1e12,
                1e150,
                Double.MAX_VALUE),
            Arbitraries.doubles()
                .between(-1e12, 1e12));
    }

    @Provide
    Arbitrary<Integer> arbitraryInts() {
        return Arbitraries.oneOf(
            Arbitraries.of(Integer.MIN_VALUE, -100, -1, 0, 1, 2, 61, 3600, Integer.MAX_VALUE),
            Arbitraries.integers());
    }

    @Property(tries = 200)
    void normalizeIsAlwaysFiniteForFiniteInputsAndZeroSpan(@ForAll("finiteDoubles") double value,
        @ForAll("finiteDoubles") double low, @ForAll("finiteDoubles") double high) {
        double normalized = NetworkChartMath.normalize(value, new double[] { low, high });
        assertTrue(Double.isFinite(normalized), "normalize must stay finite for finite inputs and range");

        double zeroSpan = NetworkChartMath.normalize(value, new double[] { low, low });
        assertTrue(Double.isFinite(zeroSpan), "normalize on zero-span range must be finite");
        assertEquals(0.5, zeroSpan, 0.0, "zero-span range must normalize deterministically to midpoint");

        assertTrue(Double.isNaN(NetworkChartMath.normalize(value, null)));
        assertTrue(Double.isNaN(NetworkChartMath.normalize(value, new double[0])));
        assertTrue(Double.isNaN(NetworkChartMath.normalize(value, new double[] { low })));
    }

    @Property(tries = 200)
    void includeZeroHandlesShortRangesAndAlwaysContainsZero(@ForAll("finiteDoubles") double low,
        @ForAll("finiteDoubles") double high) {
        assertNull(NetworkChartMath.includeZero(null));
        assertNull(NetworkChartMath.includeZero(new double[0]));
        assertNull(NetworkChartMath.includeZero(new double[] { low }));

        double[] withZero = NetworkChartMath.includeZero(new double[] { low, high });
        assertNotNull(withZero);
        assertEquals(2, withZero.length);
        assertTrue(withZero[0] <= 0.0, "includeZero lower bound must be <= 0");
        assertTrue(withZero[1] >= 0.0, "includeZero upper bound must be >= 0");
    }

    @Property(tries = 200)
    void barBoundsNeverInvertsOrProducesNonFiniteForArbitraryIntInputs(@ForAll("arbitraryInts") int index,
        @ForAll("arbitraryInts") int count, @ForAll("arbitraryInts") int group, @ForAll("arbitraryInts") int groups,
        @ForAll @IntRange(min = 1, max = 200) int validCount, @ForAll @IntRange(min = 1, max = 8) int validGroups) {
        double[] any = NetworkChartMath.barBounds(index, count, group, groups);
        assertNotNull(any);
        assertEquals(2, any.length);
        assertTrue(Double.isFinite(any[0]) && Double.isFinite(any[1]), "barBounds must always be finite");
        assertTrue(any[0] >= 0.0 && any[1] <= 1.0, "barBounds must stay within [0, 1]");
        assertTrue(any[0] <= any[1], "barBounds must never invert (left <= right)");

        int validIndex = Math.floorMod(index, validCount);
        int validGroup = Math.floorMod(group, validGroups);
        double[] valid = NetworkChartMath.barBounds(validIndex, validCount, validGroup, validGroups);
        assertTrue(
            valid[0] >= 0.0 && valid[0] < valid[1] && valid[1] <= 1.0,
            "valid barBounds must have positive width");
    }
}
