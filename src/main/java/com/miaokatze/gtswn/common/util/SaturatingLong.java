// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

/** Signed arithmetic shared by cover buffers and monitor UI steps. */
public final class SaturatingLong {

    private SaturatingLong() {}

    public static long add(long value, long step) {
        if (step > 0L && value > Long.MAX_VALUE - step) return Long.MAX_VALUE;
        if (step < 0L && value < Long.MIN_VALUE - step) return Long.MIN_VALUE;
        return value + step;
    }
}
