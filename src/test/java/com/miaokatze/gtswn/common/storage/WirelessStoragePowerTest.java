// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.storage;

import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.junit.Test;

public class WirelessStoragePowerTest {

    @Test
    public void convertsTheWholeDeficitBeforeRounding() {
        assertCost("200", 2, .1f, "110");
        assertCost("360", 3.6, .1f, "110");
        assertCost("5000000", 3.6, .1f, "1527778");
        assertCost("16000000", 2, .1f, "8800000");
        assertCost("25000000", 3.6, .1f, "7638889");
        assertCost("2150000000", 3.6, .1f, "656944445");
        assertCost("0.0001", 2, .1f, "1");
        assertCost("100000000000000000000", 2, .5f, "75000000000000000000");
        assertCost("1", 0, .1f, "0");
        assertCost("1", Double.NaN, .1f, "0");
        assertCost("1", 2, Float.NaN, "0");
        assertCost("0", 2, .1f, "0");
    }

    private static void assertCost(String nativeAmount, double ratio, float loss, String expected) {
        assertEquals(new BigInteger(expected), WirelessStoragePower.cost(new BigDecimal(nativeAmount), ratio, loss));
    }
}
