// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.math.BigInteger;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

import com.miaokatze.gtswn.common.gui.EnergyReadoutFormat;

import codegt.mui2.v7.modules.DualAxisHistoryChart.AxisSpec;
import codegt.mui2.v7.modules.ReadoutMagnitude;

/**
 * Wave 1 property-based invariants for {@link PortableMonitorHistory} axis scaling and {@link EnergyReadoutFormat}
 * deterministic formatting (anchored to 555c955, 540329f, 8b2d2f9, 91fcf0b).
 */
public class PortableMonitorReadoutAndHistoryPropertyTest {

    private static final Method AXIS_METHOD = resolveAxisMethod();

    private static Method resolveAxisMethod() {
        try {
            Method method = PortableMonitorHistory.class
                .getDeclaredMethod("axis", String.class, String.class, double[].class, Double.class, Double.class);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static AxisSpec invokeAxis(double[] values, Double lower, Double upper) throws Exception {
        return (AxisSpec) AXIS_METHOD.invoke(null, "energy", "EU", values, lower, upper);
    }

    @Provide
    Arbitrary<double[]> doubleSeries() {
        Arbitrary<Double> point = Arbitraries.oneOf(
            Arbitraries.of(
                0.0,
                -0.0,
                1.0,
                -1.0,
                1e-9,
                -1e-9,
                1e12,
                -1e12,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                Double.MAX_VALUE,
                -Double.MAX_VALUE),
            Arbitraries.doubles()
                .between(-1e15, 1e15));
        return point.list()
            .ofMinSize(0)
            .ofMaxSize(24)
            .map(list -> {
                double[] out = new double[list.size()];
                for (int i = 0; i < list.size(); i++) out[i] = list.get(i);
                return out;
            });
    }

    @Provide
    Arbitrary<Double> finiteBounds() {
        return Arbitraries.oneOf(
            Arbitraries.of(-1e15, -1000.0, -1.0, 0.0, 1.0, 1000.0, 1e15),
            Arbitraries.doubles()
                .between(-1e12, 1e12));
    }

    @Provide
    Arbitrary<Long> extremeLongs() {
        return Arbitraries.oneOf(
            Arbitraries.of(
                Long.MIN_VALUE,
                Long.MIN_VALUE + 1,
                -1_000_000_000_000L,
                -1000L,
                -1L,
                0L,
                1L,
                999L,
                1000L,
                1_000_000L,
                1_000_000_000_000L,
                Long.MAX_VALUE - 1,
                Long.MAX_VALUE),
            Arbitraries.longs());
    }

    @Provide
    Arbitrary<BigInteger> extremeBigIntegers() {
        return Arbitraries.oneOf(
            Arbitraries.of(
                BigInteger.ZERO,
                BigInteger.ONE,
                BigInteger.ONE.negate(),
                BigInteger.valueOf(Long.MIN_VALUE),
                BigInteger.valueOf(Long.MAX_VALUE),
                BigInteger.TEN.pow(18),
                BigInteger.TEN.pow(50),
                BigInteger.TEN.pow(350),
                BigInteger.TEN.pow(350)
                    .negate()),
            Arbitraries.bigIntegers()
                .between(
                    BigInteger.TEN.pow(40)
                        .negate(),
                    BigInteger.TEN.pow(40)));
    }

    @Provide
    Arbitrary<String> metricSuffixes() {
        return Arbitraries.of("", "K", "M", "G", "T", "P");
    }

    @Property(tries = 200)
    void portableMonitorHistoryAxisScalingHandlesEmptyZeroNegativeNaNInfAndSinglePoint(
        @ForAll("doubleSeries") double[] values) throws Exception {
        boolean hasFinite = false;
        double minFinite = Double.POSITIVE_INFINITY;
        double maxFinite = Double.NEGATIVE_INFINITY;
        for (double v : values) {
            if (Double.isFinite(v)) {
                hasFinite = true;
                minFinite = Math.min(minFinite, v);
                maxFinite = Math.max(maxFinite, v);
            }
        }

        AxisSpec spec = invokeAxis(values, null, null);
        if (!hasFinite) {
            assertNull(spec, "empty or all-non-finite series must return null AxisSpec");
            return;
        }
        if (spec != null) {
            assertTrue(Double.isFinite(spec.min), "axis min must be finite");
            assertTrue(Double.isFinite(spec.max), "axis max must be finite");
            assertTrue(spec.min < spec.max, "axis bounds must never be inverted or zero-span (div-by-zero)");
            double span = spec.max - spec.min;
            assertTrue(Double.isFinite(span) && span > 0.0, "axis span must be positive and finite");
            assertTrue(spec.min <= minFinite, "auto axis min must cover smallest finite sample");
            assertTrue(spec.max >= maxFinite, "auto axis max must cover largest finite sample");
        }
    }

    @Property(tries = 200)
    void portableMonitorHistoryHalfBoundedOverridesNeverInvertOrDivideByZero(@ForAll("doubleSeries") double[] values,
        @ForAll("finiteBounds") double overrideBound, @ForAll boolean overrideLower) throws Exception {
        Double lower = overrideLower ? overrideBound : null;
        Double upper = overrideLower ? null : overrideBound;
        AxisSpec spec = invokeAxis(values, lower, upper);
        boolean hasFinite = false;
        for (double v : values) {
            if (Double.isFinite(v)) {
                hasFinite = true;
                break;
            }
        }
        if (!hasFinite) {
            assertNull(spec);
            return;
        }
        if (spec != null) {
            assertTrue(Double.isFinite(spec.min) && Double.isFinite(spec.max), "bounds must be finite");
            assertTrue(spec.min < spec.max, "half-bounded override must never invert or collapse to zero span");
            double span = spec.max - spec.min;
            assertTrue(Double.isFinite(span) && span > 0.0, "span must be strictly positive and finite");
        }
    }

    @Property(tries = 200)
    void portableMonitorHistoryBothBoundedOverridesNeverInvertOrCollapse(@ForAll("doubleSeries") double[] values,
        @ForAll("finiteBounds") double lower, @ForAll("finiteBounds") double upper) throws Exception {
        AxisSpec spec = invokeAxis(values, lower, upper);
        boolean hasFinite = false;
        for (double v : values) {
            if (Double.isFinite(v)) {
                hasFinite = true;
                break;
            }
        }
        if (!hasFinite) {
            assertNull(spec, "empty or non-finite series must return null AxisSpec");
            return;
        }
        if (spec != null) {
            assertTrue(Double.isFinite(spec.min) && Double.isFinite(spec.max), "bounds must be finite");
            assertTrue(spec.min < spec.max, "both-bounded override must strictly satisfy min < max");
            double span = spec.max - spec.min;
            assertTrue(Double.isFinite(span) && span > 0.0, "span must be strictly positive and finite");
        }
    }

    @Property(tries = 200)
    void portableMonitorHistoryInvertedOrEqualFiniteBoundsNormalizeSafely(@ForAll("finiteBounds") double boundA,
        @ForAll("finiteBounds") double boundB) throws Exception {
        double high = Math.max(boundA, boundB);
        double low = Math.min(boundA, boundB);
        double[] series = new double[] { 0.0, 10.0 };

        AxisSpec inverted = invokeAxis(series, high, low);
        if (Double.isFinite(high - low)) {
            assertNotNull(inverted, "finite inverted/equal bounds must normalize to a valid AxisSpec");
            assertTrue(Double.isFinite(inverted.min) && Double.isFinite(inverted.max));
            assertTrue(inverted.min < inverted.max, "normalized bounds must satisfy min < max");
            assertTrue(Double.isFinite(inverted.max - inverted.min) && inverted.max - inverted.min > 0.0);
        }

        AxisSpec equal = invokeAxis(series, boundA, boundA);
        assertNotNull(equal, "equal finite bounds must expand to a valid AxisSpec");
        assertTrue(equal.min < equal.max, "equal finite bounds must expand so min < max");
        assertTrue(Double.isFinite(equal.max - equal.min) && equal.max - equal.min > 0.0);
    }

    @Property(tries = 200)
    void energyReadoutFormatNumericIsDeterministicAndPreservesSignAndFallback(@ForAll("extremeLongs") long value,
        @ForAll boolean plusPrefix, @ForAll boolean withCommas, @ForAll("metricSuffixes") String suffix,
        @ForAll @IntRange(min = 1, max = 300) int width, @ForAll @IntRange(min = 1, max = 80) int height) {
        assertEquals("", EnergyReadoutFormat.numeric("", "EU", width, height));
        assertEquals("OFFLINE", EnergyReadoutFormat.numeric("OFFLINE", "EU", width, height));

        String raw = withCommas ? String.format(java.util.Locale.ROOT, "%,d", value) : Long.toString(value);
        if (plusPrefix && value >= 0) raw = "+" + raw;
        String supplied = raw + suffix;

        String first = EnergyReadoutFormat.numeric(supplied, "EU", width, height);
        String second = EnergyReadoutFormat.numeric(supplied, "EU", width, height);
        assertEquals(first, second, "EnergyReadoutFormat.numeric must be deterministic");
        assertNotNull(first);
        assertFalse(first.isEmpty(), "non-empty numeric input must produce non-empty readout");
        if (supplied.startsWith("+")) {
            assertTrue(first.startsWith("+"), "leading '+' sign must be preserved");
        }
    }

    @Property(tries = 200)
    void energyReadoutFormatNetworkIsDeterministicAcrossBigIntegerExtremes(
        @ForAll("extremeBigIntegers") BigInteger stored, @ForAll @IntRange(min = 0, max = 2) int mode,
        @ForAll @IntRange(min = 1, max = 300) int width, @ForAll @IntRange(min = 1, max = 80) int height) {
        assertEquals("", EnergyReadoutFormat.network("", stored, mode, width, height));

        String nativeValue = stored.toString();
        String first = EnergyReadoutFormat.network(nativeValue, stored, mode, width, height);
        String second = EnergyReadoutFormat.network(nativeValue, stored, mode, width, height);
        assertEquals(first, second, "EnergyReadoutFormat.network must be deterministic");
        assertNotNull(first);
        assertFalse(first.isEmpty(), "non-empty network readout must produce non-empty output");

        if (mode == 1 || !Double.isFinite(stored.doubleValue())) {
            assertEquals(
                ReadoutMagnitude.scientific(stored),
                first,
                "mode 1 or double-overflowing BigInteger must fall back to ReadoutMagnitude.scientific");
        }
    }
}
