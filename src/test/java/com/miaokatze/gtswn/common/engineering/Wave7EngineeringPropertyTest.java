// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.engineering;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.miaokatze.gtswn.common.device.KeyFormat;
import com.miaokatze.gtswn.common.engineering.EngineeringSnapshot.Power;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

/**
 * Wave 7 Lane B2 property-based proofs for pure-Java engineering primitives:
 * <ul>
 * <li>{@link KeyFormat#parse(String)} and {@link EngineeringBoundPowerCollector#parse(String)} roundtrip, defensive
 * cloning, and malformed/overlong key rejection</li>
 * <li>{@link EngineeringSnapshot.Power} exact-range associativity/commutativity, non-negative monotonic accumulation,
 * non-finite sanitization, and overflow saturation</li>
 * <li>{@link EngineeringGrid} cell-to-block partition consistency and bounds validation</li>
 * </ul>
 */
class Wave7EngineeringPropertyTest {

    @Provide
    Arbitrary<String> malformedKeys() {
        Arbitrary<String> wrongArity = Arbitraries.of(
            "",
            "0",
            "0:1",
            "0:1:2",
            "0:1:2:3:4",
            ":::",
            "0:1:2:",
            ":1:2:3");
        Arbitrary<String> nonNumeric = Arbitraries.of(
            "a:1:2:3",
            "0:b:2:3",
            "0:1:c:3",
            "0:1:2:d",
            "0:1.5:2:3",
            "0: 1:2:3",
            "0:1:2:3 ");
        Arbitrary<String> intOverflow = Arbitraries.of(
            "2147483648:0:0:0",
            "0:-2147483649:0:0",
            "0:0:999999999999:0",
            "0:0:0:-999999999999");
        Arbitrary<String> randomNonKey = Arbitraries.strings()
            .alpha()
            .ofMinLength(1)
            .ofMaxLength(48);
        return Arbitraries.oneOf(wrongArity, nonNumeric, intOverflow, randomNonKey);
    }

    @Provide
    Arbitrary<List<Power>> nonNegativePowerSequences() {
        Arbitrary<Double> component = Arbitraries.oneOf(
            Arbitraries.doubles()
                .between(0.0, 1e12),
            Arbitraries.doubles()
                .between(1e100, Double.MAX_VALUE / 2.0),
            Arbitraries.of(0.0, Double.MAX_VALUE / 2.0, Double.MAX_VALUE));
        return Combinators.combine(component, component, component, component)
            .as(Power::new)
            .list()
            .ofMinSize(1)
            .ofMaxSize(32);
    }

    @Property(tries = 200)
    void keyFormatRoundtripAndDefensiveCloneConsistency(@ForAll int dim, @ForAll int x, @ForAll int y, @ForAll int z) {
        String key = dim + ":" + x + ":" + y + ":" + z;
        int[] expected = new int[] { dim, x, y, z };

        int[] parsed = KeyFormat.parse(key);
        assertNotNull(parsed, "Valid dim:x:y:z key must parse");
        assertArrayEquals(expected, parsed);

        int[] collectorParsed = EngineeringBoundPowerCollector.parse(key);
        assertNotNull(collectorParsed, "Valid dim:x:y:z key within 64 chars must parse");
        assertArrayEquals(expected, collectorParsed);

        // Mutating the returned array must never corrupt the internal cache.
        parsed[0] = dim ^ 0x5A5A5A5A;
        parsed[1] = x ^ 0x3C3C3C3C;
        int[] reParsed = KeyFormat.parse(key);
        assertNotNull(reParsed);
        assertArrayEquals(expected, reParsed, "KeyFormat.parse must return a defensive clone");
    }

    @Property(tries = 200)
    void malformedAndOverlongKeysSafelyReturnNull(@ForAll("malformedKeys") String badKey,
        @ForAll @IntRange(min = 65, max = 128) int padLen) {
        assertNull(KeyFormat.parse(null));
        assertNull(EngineeringBoundPowerCollector.parse(null));

        assertNull(assertDoesNotThrow(() -> KeyFormat.parse(badKey)), "Malformed key must return null: " + badKey);
        assertNull(
            assertDoesNotThrow(() -> EngineeringBoundPowerCollector.parse(badKey)),
            "Malformed key must return null in collector parser: " + badKey);

        // Keys exceeding 64 chars (even with leading zeros) must be rejected by EngineeringBoundPowerCollector.parse.
        StringBuilder padded = new StringBuilder(padLen + 10);
        for (int i = 0; i < padLen; i++) padded.append('0');
        padded.append(":1:2:3");
        assertNull(
            assertDoesNotThrow(() -> EngineeringBoundPowerCollector.parse(padded.toString())),
            "Overlong key (>64 chars) must be rejected");
    }

    @Property(tries = 200)
    void powerAdditionCommutativeAssociativeAndInvertibleInExactRange(
        @ForAll @LongRange(min = 0L, max = 1_000_000_000_000L) long a1,
        @ForAll @LongRange(min = 0L, max = 1_000_000_000_000L) long a2,
        @ForAll @LongRange(min = 0L, max = 1_000_000_000_000L) long b1,
        @ForAll @LongRange(min = 0L, max = 1_000_000_000_000L) long b2,
        @ForAll @LongRange(min = 0L, max = 1_000_000_000_000L) long c1,
        @ForAll @LongRange(min = 0L, max = 1_000_000_000_000L) long c2) {
        Power a = new Power(a1, a2, a1, a2);
        Power b = new Power(b1, b2, b1, b2);
        Power c = new Power(c1, c2, c1, c2);

        // Additive identity
        assertPowerEquals(a, a.plus(Power.ZERO));
        assertPowerEquals(a, Power.ZERO.plus(a));

        // Commutativity
        assertPowerEquals(a.plus(b), b.plus(a));

        // Associativity (exact in IEEE-754 double since 3e12 << 2^53)
        assertPowerEquals(a.plus(b).plus(c), a.plus(b.plus(c)));

        // Subtraction inverse
        assertPowerEquals(a, a.plus(b).minus(b));
    }

    @Property(tries = 200)
    void powerNonNegativeAccumulationNeverProducesNaNInfinityOrNegativeWrap(
        @ForAll("nonNegativePowerSequences") List<Power> samples) {
        Power acc = Power.ZERO;
        for (Power sample : samples) {
            Power next = acc.plus(sample);
            assertFiniteNonNegative(next.instIn);
            assertFiniteNonNegative(next.instOut);
            assertFiniteNonNegative(next.avgIn);
            assertFiniteNonNegative(next.avgOut);

            assertTrue(next.instIn >= acc.instIn, "instIn must be monotonically non-decreasing");
            assertTrue(next.instOut >= acc.instOut, "instOut must be monotonically non-decreasing");
            assertTrue(next.avgIn >= acc.avgIn, "avgIn must be monotonically non-decreasing");
            assertTrue(next.avgOut >= acc.avgOut, "avgOut must be monotonically non-decreasing");
            acc = next;
        }
    }

    @Property(tries = 200)
    void powerConstructorSanitizesNonFiniteAndSaturatesOnOverflow(
        @ForAll @DoubleRange(min = 0.0, max = 1e12) double normalVal,
        @ForAll @DoubleRange(min = 0.6, max = 1.0) double overflowFactor) {
        Power sanitized = new Power(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, normalVal);
        assertEquals(0.0, sanitized.instIn);
        assertEquals(0.0, sanitized.instOut);
        assertEquals(0.0, sanitized.avgIn);
        assertEquals(normalVal, sanitized.avgOut);

        double huge = Double.MAX_VALUE * overflowFactor;
        Power posOverflow = new Power(huge, huge, huge, huge).plus(new Power(huge, huge, huge, huge));
        assertEquals(Double.MAX_VALUE, posOverflow.instIn);
        assertEquals(Double.MAX_VALUE, posOverflow.instOut);
        assertEquals(Double.MAX_VALUE, posOverflow.avgIn);
        assertEquals(Double.MAX_VALUE, posOverflow.avgOut);

        Power negOverflow = new Power(-huge, -huge, -huge, -huge).plus(new Power(-huge, -huge, -huge, -huge));
        assertEquals(-Double.MAX_VALUE, negOverflow.instIn);
        assertEquals(-Double.MAX_VALUE, negOverflow.instOut);
        assertEquals(-Double.MAX_VALUE, negOverflow.avgIn);
        assertEquals(-Double.MAX_VALUE, negOverflow.avgOut);
    }

    @Property(tries = 200)
    void engineeringGridCellPartitionsBlockRangeConsistently(
        @ForAll @IntRange(min = -10_000_000, max = 10_000_000) int block, @ForAll boolean gt, @ForAll boolean axis,
        @ForAll @IntRange(min = -1000, max = 1000) int cellX, @ForAll @IntRange(min = -1000, max = 1000) int cellZ,
        @ForAll @IntRange(min = 1, max = 16) int width, @ForAll @IntRange(min = 1, max = 16) int height) {
        int cell = EngineeringGrid.cellOfBlock(block, gt, axis);
        int min = EngineeringGrid.minBlock(cell, gt, axis);
        int maxEx = EngineeringGrid.maxBlockExclusive(cell, gt, axis);

        assertTrue(min <= block && block < maxEx, "Block must fall inside its own cell [min, maxExclusive)");
        assertEquals(cell, EngineeringGrid.cellOfBlock(min, gt, axis));
        assertEquals(cell, EngineeringGrid.cellOfBlock(maxEx - 1, gt, axis));
        assertEquals(cell + 1, EngineeringGrid.cellOfBlock(maxEx, gt, axis));

        // Inverted bounds must always be rejected
        assertFalse(EngineeringGrid.valid(cellX + 1, cellZ, cellX, cellZ, gt));
        assertFalse(EngineeringGrid.valid(cellX, cellZ + 1, cellX, cellZ, gt));

        // Area cap invariant
        boolean valid = EngineeringGrid.valid(cellX, cellZ, cellX + width - 1, cellZ + height - 1, gt);
        assertEquals(width * height <= EngineeringGrid.MAX_CELLS, valid);
    }

    private static void assertPowerEquals(Power expected, Power actual) {
        assertEquals(expected.instIn, actual.instIn);
        assertEquals(expected.instOut, actual.instOut);
        assertEquals(expected.avgIn, actual.avgIn);
        assertEquals(expected.avgOut, actual.avgOut);
    }

    private static void assertFiniteNonNegative(double value) {
        assertTrue(Double.isFinite(value), "Accumulated power must remain finite, got: " + value);
        assertFalse(Double.isNaN(value), "Accumulated power must never be NaN");
        assertTrue(value >= 0.0, "Non-negative power accumulation must never wrap negative, got: " + value);
    }
}
