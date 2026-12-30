// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine;

import static org.junit.Assert.assertEquals;

import java.math.BigInteger;

import org.junit.Test;

import com.miaokatze.gtswn.common.util.CoverMaths;

public class WirelessDynamoBufferTest {

    private static final long CAPACITY = Long.MAX_VALUE;
    private static final BigInteger FULL_NET = new BigInteger("8301034833169298226");

    private static final class Fixture extends WirelessDynamoBuffer {

        long eu;
        int attempts;
        boolean ledgerAvailable = true;
        BigInteger balance = BigInteger.ZERO;

        @Override
        long stored() {
            return eu;
        }

        @Override
        void store(long value) {
            eu = value;
        }

        @Override
        boolean credit(long gross) {
            attempts++;
            long net = CoverMaths.afterUplinkLoss(gross, 0.10f);
            if (!ledgerAvailable || net == 0) return false;
            balance = balance.add(BigInteger.valueOf(net));
            return true;
        }
    }

    @Test
    public void crossingTheLongBoundaryCreditsOneFullBufferAndKeepsTheActualRemainder() {
        for (boolean whole : new boolean[] { false, true }) {
            Fixture f = new Fixture();
            f.eu = CAPACITY - 100;
            assertEquals(350, f.receive(350, whole, 1600));
            assertEquals(FULL_NET, f.balance);
            assertEquals(250, f.eu);
            f.periodic(1600);
            assertEquals(1, f.attempts);
            assertEquals(250, f.eu);
            f.periodic(3200);
            assertEquals(FULL_NET.add(BigInteger.valueOf(225)), f.balance);
            assertEquals(0, f.eu);
        }
    }

    @Test
    public void failedAtomicCrossingLeavesTheWholePacketWithTheSender() {
        Fixture f = new Fixture();
        f.eu = CAPACITY - 100;
        f.ledgerAvailable = false;
        assertEquals(0L, f.receive(350, true, 3));
        assertEquals(CAPACITY - 100, f.eu);
        assertEquals(0L, f.receive(350, true, 4));
        assertEquals(100L, f.receive(350, false, 5));
        assertEquals(CAPACITY, f.eu);
        assertEquals(0L, f.receive(20, false, 6));
        assertEquals(1, f.attempts);
        f.ledgerAvailable = true;
        f.periodic(1600);
        assertEquals(FULL_NET, f.balance);
        assertEquals(0, f.eu);
        assertEquals(250, f.receive(250, true, 1601));
    }

    @Test
    public void anExactFitCanStillBeAcceptedWhenItsUploadFails() {
        Fixture f = new Fixture();
        f.eu = CAPACITY - 20;
        f.ledgerAvailable = false;
        assertEquals(20, f.receive(20, true, 2));
        assertEquals(CAPACITY, f.eu);
        assertEquals(1, f.attempts);
        f.restored(2);
        f.periodic(2);
        assertEquals(1, f.attempts);
    }

    @Test
    public void absoluteWritesRestoresAndZeroInputDoNotDoubleBookTheStoredValue() {
        Fixture f = new Fixture();
        f.setAbsolute(35, 10);
        f.setAbsolute(-1, 10);
        assertEquals(0L, f.receive(-1, false, 10));
        assertEquals(0L, f.receive(0, true, 10));
        assertEquals(35, f.eu);
        f.setAbsolute(CAPACITY, 11);
        f.periodic(11);
        assertEquals(FULL_NET, f.balance);
        assertEquals(0, f.eu);
        f.periodic(12);
        assertEquals(1, f.attempts);

        Fixture loaded = new Fixture();
        loaded.eu = CAPACITY;
        loaded.restored(1);
        loaded.restored(1);
        assertEquals(FULL_NET, loaded.balance);
        assertEquals(1, loaded.attempts);
    }

    @Test
    public void aSecondFullBufferArrivingBeforeTheFirstTileTickIsAlsoSettled() {
        Fixture loaded = new Fixture();
        loaded.eu = CAPACITY;
        assertEquals(CAPACITY, loaded.receive(CAPACITY, true, 4));
        assertEquals(FULL_NET.multiply(BigInteger.valueOf(2)), loaded.balance);
        assertEquals(0, loaded.eu);
        loaded.restored(4);
        assertEquals(2, loaded.attempts);
    }

    @Test
    public void destructionBooksNewSameTickEnergyOnceEvenWhenThePeriodAlreadyRan() {
        Fixture f = new Fixture();
        f.setAbsolute(100, 1600);
        f.periodic(1600);
        f.receive(30, true, 1600);
        f.settle(1600);
        f.settle(1600);
        assertEquals(BigInteger.valueOf(117L), f.balance);
        assertEquals(0L, f.eu);
        assertEquals(2, f.attempts);
    }

    @Test
    public void aZeroNetPeriodicSettlementKeepsItsGrossUntilMoreEnergyArrives() {
        Fixture f = new Fixture();
        f.setAbsolute(1, 1);
        f.periodic(1600);
        assertEquals(1L, f.eu);
        assertEquals(BigInteger.ZERO, f.balance);
        f.receive(9, true, 1600);
        f.settle(1600);
        assertEquals(BigInteger.valueOf(9), f.balance);
        assertEquals(0L, f.eu);
    }
}
