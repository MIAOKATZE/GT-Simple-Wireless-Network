// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.enderio.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.LongRange;

import com.miaokatze.gtswn.common.storage.WirelessStoragePlacement;

/**
 * Wave 6A property-based proofs for {@link WirelessCapBankTile#mergeNextRefill(long, long)} /
 * {@link WirelessStoragePlacement#mergeNextRefill(long, long)} network-merge deadline algebra.
 */
class WirelessCapBankMergePropertyTest {

    @Property(tries = 200)
    void mergeNextRefillIsCommutativeAssociativeAndIgnoresUninitializedSentinel(
        @ForAll @LongRange(min = -1L, max = 1_000_000L) long a, @ForAll @LongRange(min = -1L, max = 1_000_000L) long b,
        @ForAll @LongRange(min = -1L, max = 1_000_000L) long c) {
        assertEquals(
            WirelessStoragePlacement.mergeNextRefill(a, b),
            WirelessStoragePlacement.mergeNextRefill(b, a),
            "mergeNextRefill must be commutative");

        assertEquals(
            WirelessStoragePlacement.mergeNextRefill(WirelessStoragePlacement.mergeNextRefill(a, b), c),
            WirelessStoragePlacement.mergeNextRefill(a, WirelessStoragePlacement.mergeNextRefill(b, c)),
            "mergeNextRefill must be associative");

        if (a >= 0L) {
            assertEquals(a, WirelessStoragePlacement.mergeNextRefill(-1L, a));
            assertEquals(a, WirelessStoragePlacement.mergeNextRefill(a, -1L));
        }
        if (a >= 0L && b >= 0L) {
            long merged = WirelessStoragePlacement.mergeNextRefill(a, b);
            assertEquals(Math.min(a, b), merged);
            assertTrue(merged >= 0L);
        }
    }

    @Property(tries = 200)
    void mergeNextRefillNeverProducesNegativeWhenAnyMemberIsInitialized(
        @ForAll @LongRange(min = 0L, max = Long.MAX_VALUE / 2) long validDeadline) {
        assertEquals(validDeadline, WirelessStoragePlacement.mergeNextRefill(-1L, validDeadline));
        assertEquals(validDeadline, WirelessStoragePlacement.mergeNextRefill(validDeadline, -1L));
        assertEquals(-1L, WirelessStoragePlacement.mergeNextRefill(-1L, -1L));
    }
}
