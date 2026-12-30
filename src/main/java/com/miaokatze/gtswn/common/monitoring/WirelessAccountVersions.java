// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.monitoring;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.miaokatze.gtswn.common.panel.NetworkInfoDataStore;

/**
 * Per-account mutation version counter for wireless EU balances.
 * Incremented by {@code DeviceWirelessTransactionMixin} on committed wireless EU transactions
 * ({@code addEUToGlobalEnergyMap} and {@code setUserEU}) so idle balance-anchored monitors can
 * skip redundant {@code readForControl()} and redstone threshold evaluations in O(1).
 */
public final class WirelessAccountVersions {

    private static final ConcurrentHashMap<UUID, AtomicLong> VERSIONS = new ConcurrentHashMap<>();

    private WirelessAccountVersions() {}

    /** Increments the version for both the raw owner and its resolved team account (if distinct). */
    public static void bump(UUID owner) {
        if (owner == null) return;
        bumpAccount(owner);
        UUID resolved = NetworkInfoDataStore.resolveAccountReadOnly(owner);
        if (resolved != null && !resolved.equals(owner)) {
            bumpAccount(resolved);
        }
    }

    /** Pure-Java account version increment (safe for unit/property tests without GT runtime). */
    public static long bumpAccount(UUID account) {
        if (account == null) return 0L;
        return VERSIONS.computeIfAbsent(account, k -> new AtomicLong())
            .incrementAndGet();
    }

    /** Returns the current mutation version for an account, or {@code 0L} if unseen. */
    public static long version(UUID account) {
        if (account == null) return 0L;
        AtomicLong counter = VERSIONS.get(account);
        return counter == null ? 0L : counter.get();
    }

    /** Clears all tracked account versions on server stop. */
    public static void clear() {
        VERSIONS.clear();
    }
}
