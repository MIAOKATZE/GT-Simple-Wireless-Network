// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.render;

/** Geometry shared by bar drawing and its headless checks; no sampling or GL state. */
public final class NetworkChartMath {

    private NetworkChartMath() {}

    /** Bars always start at actual zero, including when an axis limit was configured. */
    public static double[] includeZero(double[] range) {
        return range == null || range.length < 2 ? null : new double[] { Math.min(0, range[0]), Math.max(0, range[1]) };
    }

    public static double normalize(double value, double[] range) {
        if (!Double.isFinite(value) || range == null || range.length < 2) return Double.NaN;
        double low = range[0], high = range[1];
        if (!Double.isFinite(low) || !Double.isFinite(high)) return Double.NaN;
        if (low == high) return 0.5;
        double span = high - low;
        double numerator = value - low;
        if (Double.isFinite(span) && Double.isFinite(numerator)) {
            double result = numerator / span;
            if (Double.isFinite(result)) return result;
            return Math.copySign(Double.MAX_VALUE, result);
        }
        double scale = Math.max(Math.abs(low), Math.abs(high));
        if (scale == 0.0 || !Double.isFinite(scale)) return 0.5;
        double scaledSpan = high / scale - low / scale;
        if (scaledSpan == 0.0 || !Double.isFinite(scaledSpan)) return 0.5;
        double scaled = (value / scale - low / scale) / scaledSpan;
        return Double.isFinite(scaled) ? scaled : Math.copySign(Double.MAX_VALUE, scaled);
    }

    /** Keep both series visible at the first/last sample, aligned with the line's sample X. */
    public static double[] barBounds(int index, int count, int group, int groups) {
        int safeCount = Math.max(1, count);
        int safeGroups = Math.max(1, groups);
        int safeIndex = Math.max(0, Math.min(safeCount - 1, index));
        int safeGroup = Math.max(0, Math.min(safeGroups - 1, group));
        double center = safeCount == 1 ? .5 : safeIndex / (double) (safeCount - 1);
        double halfWidth = safeCount == 1 ? .4 : .4 / (safeCount - 1);
        double left = Math.max(0, center - halfWidth), right = Math.min(1, center + halfWidth);
        double slot = (right - left) / safeGroups;
        return new double[] { left + slot * (safeGroup + .08), left + slot * (safeGroup + .92) };
    }
}
