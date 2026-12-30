// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

/**
 * Wave 6A property-based proofs for {@link CoverMaths#multiplySaturated(long, long)} and
 * {@link FormatUtil} huge {@link BigInteger} ({@code > Double.MAX_VALUE}) formatting soundness.
 */
class Wave6AMathsAndFormatPropertyTest {

    @Property(tries = 200)
    void coverMathsMultiplySaturatedMatchesExactBigIntegerClamp(
        @ForAll @LongRange(min = -10_000L, max = Long.MAX_VALUE) long first,
        @ForAll @LongRange(min = -10_000L, max = Long.MAX_VALUE) long second) {
        long actual = CoverMaths.multiplySaturated(first, second);
        if (first <= 0L || second <= 0L) {
            assertEquals(0L, actual);
        } else {
            BigInteger exact = BigInteger.valueOf(first)
                .multiply(BigInteger.valueOf(second));
            long expected = exact.min(BigInteger.valueOf(Long.MAX_VALUE))
                .longValue();
            assertEquals(expected, actual);
            assertTrue(actual >= 0L);
        }
    }

    @Property(tries = 200)
    void formatScientificHugeBigIntegerBeyondDoubleMaxIsSound(@ForAll @IntRange(min = 310, max = 600) int exponent,
        @ForAll @IntRange(min = 1, max = 9999) int prefix, @ForAll boolean negative,
        @ForAll @IntRange(min = 0, max = 4) int decimals) {
        BigInteger magnitude = BigInteger.valueOf(prefix)
            .multiply(BigInteger.TEN.pow(exponent));
        BigInteger value = negative ? magnitude.negate() : magnitude;

        String formatted = FormatUtil.formatScientific(value, decimals);
        assertFalse(formatted.contains("Infinity"), "Must not emit Infinity: " + formatted);
        assertFalse(formatted.contains("NaN"), "Must not emit NaN: " + formatted);
        assertTrue(formatted.contains("E"), "Scientific format must contain E: " + formatted);
        if (negative) {
            assertTrue(formatted.startsWith("-"), "Negative huge BigInteger must retain sign: " + formatted);
        } else {
            assertFalse(formatted.startsWith("-"));
        }
        int eIdx = formatted.indexOf('E');
        int parsedExp = Integer.parseInt(formatted.substring(eIdx + 1));
        int prefixDigits = String.valueOf(prefix)
            .length() - 1;
        assertTrue(
            parsedExp == exponent + prefixDigits || parsedExp == exponent + prefixDigits + 1,
            "Exponent must match magnitude: " + formatted);
    }

    @Property(tries = 200)
    void formatMetricHugeBigIntegerBeyondDoubleMaxIsSound(@ForAll @IntRange(min = 310, max = 500) int exponent,
        @ForAll @IntRange(min = 1, max = 999) int prefix, @ForAll boolean negative,
        @ForAll @IntRange(min = 0, max = 3) int decimals) {
        BigInteger magnitude = BigInteger.valueOf(prefix)
            .multiply(BigInteger.TEN.pow(exponent));
        BigInteger value = negative ? magnitude.negate() : magnitude;

        String formatted = FormatUtil.formatMetric(value, decimals);
        assertFalse(formatted.contains("Infinity"), "Must not emit Infinity: " + formatted);
        assertFalse(formatted.contains("NaN"), "Must not emit NaN: " + formatted);
        assertTrue(formatted.endsWith("P"), "Huge metric value must fall back to P suffix: " + formatted);
        if (negative) {
            assertTrue(formatted.startsWith("-"));
        } else {
            assertFalse(formatted.startsWith("-"));
        }
    }

    @Property(tries = 200)
    void formatNormalHandlesArbitrarySignAndCommas(@ForAll @IntRange(min = 0, max = 400) int exponent,
        @ForAll @IntRange(min = 0, max = 99999) int prefix, @ForAll boolean negative) {
        BigInteger magnitude = BigInteger.valueOf(prefix)
            .multiply(BigInteger.TEN.pow(exponent));
        BigInteger value = negative ? magnitude.negate() : magnitude;
        String out = FormatUtil.formatNormal(value);
        assertFalse(out.startsWith("-,"), "Negative sign must never be grouped with comma: " + out);
        assertEquals(value.toString(), out.replace(",", ""));
    }
}
