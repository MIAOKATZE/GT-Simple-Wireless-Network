// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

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
