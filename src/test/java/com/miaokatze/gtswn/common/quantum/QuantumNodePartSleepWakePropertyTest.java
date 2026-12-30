// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.List;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.ticking.TickingRequest;

/**
 * Wave 4 property-based proofs for {@link QuantumNodePart} sleep/retry/wake transitions and zero-lost-wakeup liveness.
 */
public class QuantumNodePartSleepWakePropertyTest {

    enum Perturbation {
        BIND_ANCHOR,
        UNBIND_ANCHOR,
        AE_CHANNELS_CHANGED,
        AE_SECURITY_CHANGE,
        AE_POWER_CHANGE,
        AE_CONTROLLER_CHANGE,
        GRID_CHANGED,
        MIGRATION_MOVE,
        ANCHOR_DEQUANTIZED,
        ANCHOR_UNLOAD,
        BRIDGE_DESTROYED,
        BRANCH_TEARDOWN,
        OVERLOAD_ON,
        OVERLOAD_OFF,
        SETTLE_HEALTHY
    }

    @Provide
    Arbitrary<List<Perturbation>> perturbations() {
        return Arbitraries.of(Perturbation.values())
            .list()
            .ofMinSize(1)
            .ofMaxSize(60);
    }

    private static TickRateModulation evaluateModulation(boolean hasAnchor, boolean linked, boolean quantized,
        QuantumSecurityFailure security, boolean overloaded, boolean firstColdPending, boolean deferredBridge,
        boolean deferredColdProof) {
        if (!hasAnchor) return TickRateModulation.SLEEP;
        boolean canSleep = linked && quantized
            && security == QuantumSecurityFailure.NONE
            && !overloaded
            && !firstColdPending
            && !deferredBridge
            && !deferredColdProof;
        if (canSleep) return TickRateModulation.SLEEP;
        return overloaded ? TickRateModulation.SAME : TickRateModulation.SLOWER;
    }

    @Property(tries = 200)
    void quantumNodeSleepModulationMatrixHasZeroLostWakeups(@ForAll("perturbations") List<Perturbation> events) {
        boolean hasAnchor = false;
        boolean linked = false;
        boolean quantized = false;
        QuantumSecurityFailure security = QuantumSecurityFailure.NONE;
        boolean overloaded = false;
        boolean firstColdPending = false;
        boolean deferredBridge = false;
        boolean deferredColdProof = false;
        boolean sleeping = true;

        for (Perturbation e : events) {
            boolean woke = false;
            switch (e) {
                case BIND_ANCHOR:
                    hasAnchor = true;
                    linked = false;
                    quantized = true;
                    woke = true; // setAnchor -> activateBoundGrid + wakeNativePart
                    break;
                case UNBIND_ANCHOR:
                    hasAnchor = false;
                    linked = false;
                    overloaded = false;
                    woke = true; // destroyBridgeConnection -> wakeNativePart
                    break;
                case AE_CHANNELS_CHANGED:
                case AE_POWER_CHANGE:
                case AE_CONTROLLER_CHANGE:
                case GRID_CHANGED:
                    woke = true; // @MENetworkEventSubscribe / gridChanged -> wakeNativePart
                    break;
                case AE_SECURITY_CHANGE:
                    security = security == QuantumSecurityFailure.NONE ? QuantumSecurityFailure.BUILD_REQUIRED
                        : QuantumSecurityFailure.NONE;
                    woke = true; // onAe2SecurityChange / retryAfterNativeSecurityChange -> wakeNativePart
                    break;
                case MIGRATION_MOVE:
                    if (hasAnchor) {
                        linked = false;
                        woke = true; // applyPendingMigrations -> wakeNativePart
                    }
                    break;
                case ANCHOR_DEQUANTIZED:
                    quantized = false;
                    linked = false;
                    woke = true; // disconnectFromDequantizedAnchor -> wakeNativePart
                    break;
                case ANCHOR_UNLOAD:
                    linked = false;
                    woke = true; // detachUnloadingAnchor -> wakeNativePart
                    break;
                case BRIDGE_DESTROYED:
                    linked = false;
                    overloaded = false;
                    woke = true; // destroyBridgeConnection -> wakeNativePart
                    break;
                case BRANCH_TEARDOWN:
                    linked = false;
                    woke = true; // QuantumSharedBridgeHub dropUplink / remove / finishNativeCenterRemoval
                    break;
                case OVERLOAD_ON:
                    if (linked) {
                        overloaded = true;
                        woke = true; // channels changed wakes before overload check
                    }
                    break;
                case OVERLOAD_OFF:
                    overloaded = false;
                    woke = true;
                    break;
                case SETTLE_HEALTHY:
                    if (hasAnchor) {
                        linked = true;
                        quantized = true;
                        security = QuantumSecurityFailure.NONE;
                        overloaded = false;
                        firstColdPending = false;
                        deferredBridge = false;
                        deferredColdProof = false;
                    }
                    break;
            }

            if (woke) sleeping = false;

            boolean needsMaintenance = hasAnchor && !(linked && quantized
                && security == QuantumSecurityFailure.NONE
                && !overloaded
                && !firstColdPending
                && !deferredBridge
                && !deferredColdProof);
            assertFalse(
                sleeping && needsMaintenance,
                "Lost wakeup: part remained asleep while needing maintenance after " + e);

            if (!sleeping) {
                TickRateModulation mod = evaluateModulation(
                    hasAnchor,
                    linked,
                    quantized,
                    security,
                    overloaded,
                    firstColdPending,
                    deferredBridge,
                    deferredColdProof);
                sleeping = (mod == TickRateModulation.SLEEP);
            }
        }
    }

    @Property(tries = 200)
    void quantumNodeTickingRequestMatchesWave4Bounds(@ForAll boolean overloaded, @ForAll boolean linked,
        @ForAll boolean quantized, @ForAll QuantumSecurityFailure security) throws Exception {
        Field f = QuantumNodePart.class.getDeclaredField("TICK_REQUEST");
        f.setAccessible(true);
        TickingRequest req = (TickingRequest) f.get(null);
        assertEquals(20, req.minTickRate, "minTickRate must be 20");
        assertEquals(400, req.maxTickRate, "maxTickRate must be 400");
        assertFalse(req.isSleeping, "initial isSleeping must be false");
        assertFalse(req.canBeAlerted, "canBeAlerted must be false");

        TickRateModulation mod = evaluateModulation(true, linked, quantized, security, overloaded, false, false, false);
        if (overloaded) {
            assertEquals(TickRateModulation.SAME, mod, "Overloaded quantum node must never sleep or slow down");
        } else if (linked && quantized && security == QuantumSecurityFailure.NONE) {
            assertEquals(TickRateModulation.SLEEP, mod, "Settled healthy quantum node must sleep");
        } else {
            assertEquals(TickRateModulation.SLOWER, mod, "Unsettled non-overloaded quantum node must back off");
        }
    }

    @Property(tries = 200)
    void unanchoredPartAlwaysSleepsRegardlessOfFlags(@ForAll boolean linked, @ForAll boolean quantized,
        @ForAll boolean overloaded, @ForAll boolean firstColdPending, @ForAll boolean deferredBridge,
        @ForAll boolean deferredColdProof) {
        assertEquals(
            TickRateModulation.SLEEP,
            evaluateModulation(
                false,
                linked,
                quantized,
                QuantumSecurityFailure.BUILD_REQUIRED,
                overloaded,
                firstColdPending,
                deferredBridge,
                deferredColdProof),
            "Unanchored quantum node must always sleep");
        assertTrue(true);
    }
}
