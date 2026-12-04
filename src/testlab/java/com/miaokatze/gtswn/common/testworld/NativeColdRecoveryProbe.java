// SPDX-License-Identifier: AGPL-3.0-only

package com.miaokatze.gtswn.common.testworld;

import net.minecraft.tileentity.TileEntity;

import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.networking.IGridNode;

/** Counts only the synchronous calls driven by the cold recovery fixture. */
public final class NativeColdRecoveryProbe implements AutoCloseable {

    private static NativeColdRecoveryProbe active;
    private final int tick;
    private TileEntityNetworkQuantumNode candidate;
    int requests, candidateChecks, memberChecks, permissionReads, constructions, reserved, deferred;

    NativeColdRecoveryProbe(int tick) {
        if (active != null) throw new IllegalStateException("Overlapping cold recovery fixture");
        this.tick = tick;
        active = this;
    }

    void observe(TileEntityNetworkQuantumNode next, Runnable operation) {
        candidate = next;
        requests++;
        try {
            operation.run();
        } finally {
            candidate = null;
        }
    }

    public static void check(TileEntity owner) {
        NativeColdRecoveryProbe probe = active;
        if (probe == null || probe.candidate == null) return;
        if (probe.candidate == owner) probe.candidateChecks++;
        else probe.memberChecks++;
    }

    public static void permissionRead() {
        NativeColdRecoveryProbe probe = active;
        if (probe != null && probe.candidate != null) probe.permissionReads++;
    }

    public static void budget(boolean allowed) {
        NativeColdRecoveryProbe probe = active;
        if (probe == null || probe.candidate == null) return;
        if (allowed) probe.reserved++;
        else probe.deferred++;
    }

    public static void construction(IGridNode first, IGridNode second) {
        NativeColdRecoveryProbe probe = active;
        if (probe == null || probe.candidate == null) return;
        IGridNode center = probe.candidate.getCoreGridNode();
        if ((first == center && QuantumSharedBridgeHub.isRelay(second))
            || (second == center && QuantumSharedBridgeHub.isRelay(first))) probe.constructions++;
    }

    void report(TestContext ctx, String arm, int members, int joined) {
        ctx.event(
            "native_cold_recovery_counts",
            "arm=" + arm
                + " serverTick="
                + tick
                + " B="
                + members
                + " R="
                + requests
                + " candidateChecks="
                + candidateChecks
                + " existingMemberChecks="
                + memberChecks
                + " permissionReads="
                + permissionReads
                + " nativeConstructions="
                + constructions
                + " reserved="
                + reserved
                + " deferred="
                + deferred
                + " joined="
                + joined);
    }

    @Override
    public void close() {
        active = null;
    }
}
