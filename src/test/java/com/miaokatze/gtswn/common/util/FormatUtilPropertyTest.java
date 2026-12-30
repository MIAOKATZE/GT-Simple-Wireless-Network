// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.regex.Pattern;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.IntRange;

/** Property-based invariants for {@link FormatUtil#formatNormalDouble(double, int)}. */
public class FormatUtilPropertyTest {

    private static final Pattern VALID_GROUPED_NUMBER = Pattern.compile("^-?\\d{1,3}(,\\d{3})*(\\.\\d+)?$");

    @Provide
    Arbitrary<Double> anyDoublesIncludingSpecials() {
        return Arbitraries.oneOf(
            Arbitraries.of(
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                -Double.MAX_VALUE,
                Double.MAX_VALUE,
                -1e15,
                -1234.56,
                -0.5,
                -0.005,
                -0.0049,
                -0.00001,
                -Double.MIN_VALUE,
                -0.0,
                0.0,
                Double.MIN_VALUE,
                0.00001,
                0.005,
                1234.56,
                1e15),
            Arbitraries.doubles()
                .between(-1e15, 1e15));
    }

    @Property(tries = 200)
    void formatNormalDoubleNeverProducesNonFiniteWordsOrNegativeZero(
        @ForAll("anyDoublesIncludingSpecials") double value, @ForAll @IntRange(min = 0, max = 6) int decimals) {
        String out = FormatUtil.formatNormalDouble(value, decimals);
        assertFalse(out.contains("NaN"), "output must never contain NaN: " + out);
        assertFalse(out.contains("Inf"), "output must never contain Infinity: " + out);
        assertFalse(out.contains("In,"), "output must never comma-split Infinity: " + out);
        assertTrue(
            VALID_GROUPED_NUMBER.matcher(out)
                .matches(),
            "output must be a valid grouped number: " + out);
        if (out.startsWith("-")) {
            assertTrue(
                out.chars()
                    .anyMatch(c -> c >= '1' && c <= '9'),
                "negative output must never represent zero: " + out);
        }
    }

    @Property(tries = 200)
    void formatNormalDoubleAvoidsNegativeZeroForTinyNegativeValues(@ForAll @IntRange(min = 0, max = 6) int decimals,
        @ForAll @DoubleRange(min = 0.0, max = 0.49) double fractionOfHalfUlp) {
        double scale = Math.pow(10.0, decimals);
        double tinyNegative = -(fractionOfHalfUlp / scale);
        String out = FormatUtil.formatNormalDouble(tinyNegative, decimals);
        assertFalse(out.startsWith("-"), "tiny negative rounding to zero must not emit '-': " + out);
        String expectedZero = decimals == 0 ? "0" : "0." + new String(new char[decimals]).replace('\0', '0');
        assertEquals(expectedZero, out);
    }

    @Property(tries = 200)
    void formatNormalDoubleIsDeterministicAndMatchesExactDecimalWidth(
        @ForAll @DoubleRange(min = -1e15, max = 1e15) double value, @ForAll @IntRange(min = 0, max = 6) int decimals) {
        String first = FormatUtil.formatNormalDouble(value, decimals);
        String second = FormatUtil.formatNormalDouble(value, decimals);
        assertEquals(first, second, "formatNormalDouble must be deterministic");
        if (decimals == 0) {
            assertFalse(first.contains("."), "decimals=0 must not include decimal point: " + first);
        } else {
            int dot = first.indexOf('.');
            assertTrue(dot > 0, "decimals>0 must include decimal point: " + first);
            assertEquals(decimals, first.length() - dot - 1, "decimal width must match requested decimals: " + first);
        }
    }
}
