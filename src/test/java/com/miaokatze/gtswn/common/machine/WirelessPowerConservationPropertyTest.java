// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.FloatRange;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

import com.miaokatze.gtswn.common.storage.WirelessStoragePower;

/**
 * D3 property-based invariants for {@link WirelessDynamoBuffer} and {@link WirelessStoragePower}.
 */
public class WirelessPowerConservationPropertyTest {

    private static final class LedgerBuffer extends WirelessDynamoBuffer {

        long eu;
        boolean ledgerAvailable = true;
        int creditCalls;
        BigInteger uploadedGross = BigInteger.ZERO;

        LedgerBuffer(long initialEu) {
            this.eu = initialEu;
        }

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
            creditCalls++;
            if (!ledgerAvailable || gross <= 0L) {
                return false;
            }
            uploadedGross = uploadedGross.add(BigInteger.valueOf(gross));
            return true;
        }
    }

    enum OpKind {
        RECEIVE,
        PERIODIC,
        SETTLE,
        RESTORED,
        TOGGLE_LEDGER
    }

    static final class BufferStep {

        final OpKind kind;
        final long amount;
        final boolean requireWholeOffer;
        final long tick;

        BufferStep(OpKind kind, long amount, boolean requireWholeOffer, long tick) {
            this.kind = kind;
            this.amount = amount;
            this.requireWholeOffer = requireWholeOffer;
            this.tick = tick;
        }
    }

    @Provide
    Arbitrary<List<BufferStep>> bufferSteps() {
        Arbitrary<OpKind> kinds = Arbitraries.of(OpKind.values());
        Arbitrary<Long> amounts = Arbitraries.oneOf(
            Arbitraries.longs()
                .between(-10L, 0L),
            Arbitraries.longs()
                .between(1L, 1_000_000L),
            Arbitraries.longs()
                .between(Long.MAX_VALUE - 1_000L, Long.MAX_VALUE));
        Arbitrary<Boolean> whole = Arbitraries.of(true, false);
        Arbitrary<Long> ticks = Arbitraries.longs()
            .between(0L, 20L);
        Arbitrary<BufferStep> step = kinds
            .flatMap(k -> amounts.flatMap(a -> whole.flatMap(w -> ticks.map(t -> new BufferStep(k, a, w, t)))));
        return step.list()
            .ofMinSize(1)
            .ofMaxSize(32);
    }

    @Property(tries = 200)
    void dynamoBufferConservesEnergyWithoutNegativeOrOverflowWrap(
        @ForAll @LongRange(min = 0L, max = Long.MAX_VALUE) long initialStored,
        @ForAll("bufferSteps") List<BufferStep> steps) {
        LedgerBuffer buffer = new LedgerBuffer(initialStored);
        BigInteger totalAccepted = BigInteger.ZERO;

        for (BufferStep step : steps) {
            switch (step.kind) {
                case RECEIVE: {
                    long accepted = buffer.receive(step.amount, step.requireWholeOffer, step.tick);
                    assertTrue(accepted >= 0L, "accepted EU must never be negative");
                    if (step.amount <= 0L) {
                        assertEquals(0L, accepted, "non-positive offer must accept 0");
                    } else {
                        assertTrue(accepted <= step.amount, "accepted EU must not exceed offer");
                    }
                    totalAccepted = totalAccepted.add(BigInteger.valueOf(accepted));
                    break;
                }
                case PERIODIC:
                    buffer.periodic(step.tick);
                    break;
                case SETTLE:
                    buffer.settle(step.tick);
                    break;
                case RESTORED:
                    buffer.restored(step.tick);
                    break;
                case TOGGLE_LEDGER:
                    buffer.ledgerAvailable = !buffer.ledgerAvailable;
                    break;
            }
            assertTrue(buffer.stored() >= 0L, "buffer stored EU must never be negative");
            BigInteger lhs = BigInteger.valueOf(buffer.stored())
                .add(buffer.uploadedGross);
            BigInteger rhs = BigInteger.valueOf(initialStored)
                .add(totalAccepted);
            assertEquals(rhs, lhs, "energy conservation violated: stored + uploaded != initial + accepted");
        }
    }

    @Property(tries = 200)
    void zeroAndNegativeOffersAreIdempotent(@ForAll @LongRange(min = 0L, max = Long.MAX_VALUE) long initialStored,
        @ForAll @LongRange(min = Long.MIN_VALUE, max = 0L) long nonPositiveOffer, @ForAll boolean requireWholeOffer,
        @ForAll @LongRange(min = 0L, max = 10_000L) long tick) {
        LedgerBuffer buffer = new LedgerBuffer(initialStored);
        long accepted = buffer.receive(nonPositiveOffer, requireWholeOffer, tick);
        assertEquals(0L, accepted);
        assertEquals(initialStored, buffer.stored());
        assertEquals(BigInteger.ZERO, buffer.uploadedGross);
        assertEquals(0, buffer.creditCalls);
    }

    @Property(tries = 200)
    void partialWriteConservesRoomWhenLedgerBlocked(
        @ForAll @LongRange(min = Long.MAX_VALUE - 1_000_000L, max = Long.MAX_VALUE) long initialStored,
        @ForAll @LongRange(min = 1L, max = 2_000_000L) long offer,
        @ForAll @LongRange(min = 0L, max = 10_000L) long tick) {
        LedgerBuffer buffer = new LedgerBuffer(initialStored);
        buffer.ledgerAvailable = false;
        long room = Long.MAX_VALUE - initialStored;

        long accepted = buffer.receive(offer, false, tick);
        long expectedAccepted = Math.min(offer, room);
        assertEquals(expectedAccepted, accepted);
        assertEquals(initialStored + expectedAccepted, buffer.stored());
        assertTrue(buffer.stored() >= 0L);
        assertEquals(BigInteger.ZERO, buffer.uploadedGross);
    }

    @Property(tries = 200)
    void storageCostIsNonNegativeMonotonicAndCeilingExact(
        @ForAll @LongRange(min = 1L, max = 1_000_000_000L) long amountA,
        @ForAll @LongRange(min = 1L, max = 1_000_000_000L) long delta,
        @ForAll @DoubleRange(min = 0.1, max = 1000.0) double unitsPerEu,
        @ForAll @FloatRange(min = 0.0f, max = 10.0f) float loss) {
        BigDecimal decA = BigDecimal.valueOf(amountA);
        BigDecimal decB = decA.add(BigDecimal.valueOf(delta));

        BigInteger costA = WirelessStoragePower.cost(decA, unitsPerEu, loss);
        BigInteger costB = WirelessStoragePower.cost(decB, unitsPerEu, loss);

        assertTrue(costA.signum() > 0, "positive demand with valid ratio/loss must have positive EU cost");
        assertTrue(costB.compareTo(costA) >= 0, "cost must be monotonic with demand");

        BigDecimal ratio = BigDecimal.valueOf(unitsPerEu);
        BigDecimal factor = BigDecimal.ONE.add(new BigDecimal(Float.toString(loss)));
        BigDecimal requiredA = decA.multiply(factor);
        BigDecimal paidA = new BigDecimal(costA).multiply(ratio);
        assertTrue(paidA.compareTo(requiredA) >= 0, "ceiling cost must never undercharge");

        BigDecimal paidMinusOne = new BigDecimal(costA.subtract(BigInteger.ONE)).multiply(ratio);
        assertTrue(paidMinusOne.compareTo(requiredA) < 0, "ceiling cost must be tight within 1 EU");
    }

    @Property(tries = 200)
    void storageCostRejectsInvalidInputs(@ForAll @IntRange(min = -100, max = 0) int nonPositiveAmount,
        @ForAll @DoubleRange(min = -10.0, max = 0.0) double nonPositiveRatio) {
        assertEquals(BigInteger.ZERO, WirelessStoragePower.cost(null, 1.0, 0.1f));
        assertEquals(BigInteger.ZERO, WirelessStoragePower.cost(BigDecimal.valueOf(nonPositiveAmount), 1.0, 0.1f));
        assertEquals(BigInteger.ZERO, WirelessStoragePower.cost(BigDecimal.TEN, nonPositiveRatio, 0.1f));
        assertEquals(BigInteger.ZERO, WirelessStoragePower.cost(BigDecimal.TEN, Double.NaN, 0.1f));
        assertEquals(BigInteger.ZERO, WirelessStoragePower.cost(BigDecimal.TEN, 1.0, -0.01f));
        assertEquals(BigInteger.ZERO, WirelessStoragePower.cost(BigDecimal.TEN, 1.0, 10.01f));
        assertFalse(WirelessStoragePower.refill(null, null, BigDecimal.TEN, () -> BigDecimal.ZERO, () -> {}));
    }
}
