// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.storage;

import static gregtech.common.misc.WirelessNetworkManager.addEUToGlobalEnergyMap;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.UUID;
import java.util.function.Supplier;

import com.miaokatze.gtswn.common.resonance.ResonanceRelief;
import com.miaokatze.gtswn.common.util.DecimalEnergyAccounting;

public final class WirelessStoragePower {

    private WirelessStoragePower() {}

    public static BigInteger cost(BigDecimal nativeAmount, double unitsPerEu, float loss) {
        if (nativeAmount == null || nativeAmount.signum() <= 0
            || !Double.isFinite(unitsPerEu)
            || unitsPerEu <= 0
            || !(loss >= 0 && loss <= 10)) return BigInteger.ZERO;
        return DecimalEnergyAccounting
            .deduction(nativeAmount, new BigDecimal(Float.toString(loss)), BigDecimal.valueOf(unitsPerEu));
    }

    /** On the world thread, settle against the same native receiver even if its write stops partway. */
    public static boolean refill(UUID owner, WirelessStorageKind kind, BigDecimal missing, Supplier<BigDecimal> stored,
        Runnable deposit) {
        if (owner == null || missing.signum() <= 0) return false;
        double ratio = kind.unitsPerEu();
        float loss = ResonanceRelief.rates(owner).secondaryDownlink;
        BigInteger price = cost(missing, ratio, loss);
        if (price.signum() == 0) return false;
        BigDecimal before = stored.get();
        if (!addEUToGlobalEnergyMap(owner, price.negate())) return false;
        BigDecimal accepted;
        try {
            deposit.run();
        } finally {
            accepted = stored.get()
                .subtract(before)
                .max(BigDecimal.ZERO)
                .min(missing);
            if (accepted.compareTo(missing) < 0) {
                BigInteger refund = price.subtract(cost(accepted, ratio, loss));
                if (refund.signum() > 0) addEUToGlobalEnergyMap(owner, refund);
            }
        }
        return accepted.signum() > 0;
    }
}
