// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.gui;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

import com.miaokatze.gtswn.common.util.FormatUtil;

import codegt.mui2.v7.modules.ReadoutMagnitude;
import codegt.mui2.v7.modules.VfdSegmentDisplay;

/** Keeps the native counting style when its complete reading fits the monitor's glass. */
public final class EnergyReadoutFormat {

    private static final MathContext THREE_DIGITS = new MathContext(3, RoundingMode.HALF_UP);
    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

    private EnergyReadoutFormat() {}

    public static String numeric(String supplied, String unit, int width, int height) {
        if (supplied.isEmpty() || VfdSegmentDisplay.fitsMiniValue(supplied, unit, width, height)) return supplied;

        String digits = supplied.replace(",", "")
            .replace('−', '-');
        int metricGroup = "KMGTP".indexOf(digits.charAt(digits.length() - 1)) + 1;
        String sign = digits.startsWith("+") ? "+" : "";
        try {
            BigDecimal magnitude = new BigDecimal(metricGroup == 0 ? digits : digits.substring(0, digits.length() - 1));
            if (metricGroup != 0) {
                String metric = sign + magnitude.stripTrailingZeros()
                    .toPlainString() + digits.charAt(digits.length() - 1);
                if (VfdSegmentDisplay.fitsMiniValue(metric, unit, width, height)) return metric;
            }
            BigDecimal unscaled = magnitude.movePointRight(metricGroup * 3)
                .stripTrailingZeros();
            if (metricGroup == 0 && digits.indexOf('E') < 0
                && unscaled.abs()
                    .compareTo(THOUSAND) >= 0) {
                String compact = sign + ReadoutMagnitude.compact(unscaled.toBigInteger());
                if (VfdSegmentDisplay.fitsMiniValue(compact, unit, width, height)) return compact;
            }
            return sign + scientific(unscaled);
        } catch (NumberFormatException failure) {
            // The native caption still carries the source text if no numeric glyphs can be derived from it.
            return supplied;
        }
    }

    /** Uses the player's counting mode until its reading needs a shorter mantissa. */
    public static String network(String nativeValue, BigInteger stored, int mode, int width, int height) {
        if (nativeValue.isEmpty()) return "";
        if (mode != 1 && Double.isFinite(stored.doubleValue())) {
            if (VfdSegmentDisplay.fitsMiniValue(nativeValue, "EU", width, height)) return nativeValue;
            String shorter = mode == 0 ? ReadoutMagnitude.compact(stored) : FormatUtil.formatMetric(stored, 0);
            if (VfdSegmentDisplay.fitsMiniValue(shorter, "EU", width, height)) return shorter;
        }
        return ReadoutMagnitude.scientific(stored);
    }

    private static String scientific(BigDecimal value) {
        if (value.signum() == 0) return "0";
        BigDecimal rounded = value.round(THREE_DIGITS);
        int exponent = rounded.precision() - rounded.scale() - 1;
        return rounded.movePointLeft(exponent)
            .setScale(2, RoundingMode.UNNECESSARY)
            .toPlainString() + "E"
            + exponent;
    }
}
