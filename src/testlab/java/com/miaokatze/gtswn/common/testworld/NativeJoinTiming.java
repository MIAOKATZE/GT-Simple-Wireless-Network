// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BiConsumer;

import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;

import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub.Branch;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.networking.IGridNode;
import appeng.me.helpers.IGridProxyable;

/** Fixed-position first observations for the native join fixtures. */
final class NativeJoinTiming {

    private final WorldServer world;
    private final String arm;
    private final BiConsumer<String, String> sink;
    private final Set<String> observed = new HashSet<>();
    private final long opened = System.nanoTime();

    NativeJoinTiming(WorldServer world, String arm, BiConsumer<String, String> sink) {
        this.world = world;
        this.arm = arm;
        this.sink = sink;
    }

    void note(String stage, String detail) {
        if (observed.add(stage)) sink.accept(
            "native_join_timing",
            "arm=" + arm
                + "; stage="
                + stage
                + "; "
                + clocks(world)
                + "; elapsedNanos="
                + (System.nanoTime() - opened)
                + "; "
                + detail);
    }

    boolean has(String stage) {
        return observed.contains(stage);
    }

    void observeGrid(TileEntityNetworkQuantumNode node, IGridNode anchor, IGridNode attachment) {
        if (node == null || !node.getProxy()
            .isReady()) return;
        IGridNode core = node.getCoreGridNode();
        if (core == null) return;
        note("bound_host_ready", "sample=ready proxy and actual native center GridNode");
        Branch branch = node.sharedBridgeBranch();
        if (anchor == null || branch == null || branch.target() != anchor || !node.isLinked()) return;
        note("bridge_live", "sample=reciprocal shared member edge and live uplink to the exact controller");
        if (attachment != null && attachment.getGrid() == anchor.getGrid()
            && attachment.meetsChannelRequirements()
            && attachment.isActive())
            note(
                "attachment_active",
                "sample=actual attachment shares the anchor grid and its native channel is active");
    }

    static IGridNode readyNode(TileEntity tile) {
        return tile instanceof IGridProxyable proxyable && !tile.isInvalid()
            && proxyable.getProxy()
                .isReady() ? NativeSecurityStationSupport.node(tile) : null;
    }

    static String clocks(WorldServer world) {
        return "serverTick=" + MinecraftServer.getServer()
            .getTickCounter() + "; worldTick=" + world.getTotalWorldTime() + "; monoNanos=" + System.nanoTime();
    }

    static boolean isJoinProbe(String type) {
        return "QUANTUM_NODE_ANCHOR".equals(type) || "QUANTUM_NODE_CONNECT".equals(type)
            || "QUANTUM_NODE_REJECT".equals(type);
    }
}
