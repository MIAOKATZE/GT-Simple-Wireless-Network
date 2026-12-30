// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/** Exact decimal arithmetic only; each caller owns its input validation, native payment and buffer rules. */
public final class DecimalEnergyAccounting {

    private DecimalEnergyAccounting() {}

    public static BigInteger deduction(BigDecimal amount, BigDecimal loss) {
        return deduction(amount, loss, BigDecimal.ONE);
    }

    public static BigInteger deduction(BigDecimal amount, BigDecimal loss, BigDecimal unitsPerEu) {
        return amount.multiply(BigDecimal.ONE.add(loss))
            .divide(unitsPerEu, 0, RoundingMode.CEILING)
            .toBigIntegerExact();
    }
}
