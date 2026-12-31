// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.me.cache.CraftingGridCache;

/** Event-driven source updates; carried terminals pull only after their source epoch changes. */
public final class QuantumNetworkColorSync {

    private static final Map<AnchorKey, Set<TileEntityNetworkQuantumNode>> NODES = new HashMap<>();

    @FunctionalInterface
    private interface CraftingBatch extends AutoCloseable {

        @Override
        void close();
    }

    /** Read the existing loaded-device index, never world tiles or offline chunk NBT. */
    static Map<Long, Integer> bindingVotes(int dimension, Set<Long> members) {
        Map<Long, Integer> votes = new HashMap<>();
        for (long position : members) {
            Set<TileEntityNetworkQuantumNode> nodes = NODES.get(
                new AnchorKey(
                    dimension,
                    QuantumControllerRegistry.unpackX(position),
                    QuantumControllerRegistry.unpackY(position),
                    QuantumControllerRegistry.unpackZ(position)));
            if (nodes != null) {
                int count = 0;
                for (TileEntityNetworkQuantumNode node : nodes) if (!node.isInvalid()) count++;
                if (count > 0) votes.put(position, count);
            }
        }
        return votes;
    }

    public static void track(TileEntityNetworkQuantumNode node) {
        World world = node.getWorldObj();
        if (world == null || world.isRemote || !node.hasAnchor() || QuantumTileLifecycle.isWorldUnloading(world))
            return;
        untrack(node);
        AnchorKey key = new AnchorKey(node.getAnchorDim(), node.getAnchorX(), node.getAnchorY(), node.getAnchorZ());
        NODES.computeIfAbsent(key, ignored -> new HashSet<>())
            .add(node);
        if (DimensionManager.getWorld(node.getAnchorDim()) != null) {
            node.setColorIndex(
                QuantumNetworkColor
                    .resolve(node.getAnchorDim(), node.getAnchorX(), node.getAnchorY(), node.getAnchorZ()));
        }
    }

    static void worldUnloading(World world) {
        NODES.values()
            .removeIf(nodes -> {
                nodes.removeIf(node -> node.getWorldObj() == world);
                return nodes.isEmpty();
            });
    }

    public static void untrack(TileEntityNetworkQuantumNode node) {
        AnchorKey key = new AnchorKey(node.getAnchorDim(), node.getAnchorX(), node.getAnchorY(), node.getAnchorZ());
        Set<TileEntityNetworkQuantumNode> sources = NODES.get(key);
        if (sources != null) {
            sources.remove(node);
            if (sources.isEmpty()) NODES.remove(key);
        }
    }

    /** Snapshot before rebinding: replaceAnchor mutates the same source index. */
    public static void migrateNodes(QuantumMigrationJournal journal, int dimension, Set<Long> members) {
        for (TileEntityNetworkQuantumNode node : boundNodes(dimension, members)) {
            if (!node.isInvalid()) QuantumNetworkMigration.finishStep(
                "quantum node at " + node.xCoord + "," + node.yCoord + "," + node.zCoord,
                () -> node.applyPendingMigrations(journal));
        }
    }

    public static void disconnectNodes(int dimension, Set<Long> members) {
        if (members == null || members.isEmpty()) return;
        for (TileEntityNetworkQuantumNode node : boundNodes(dimension, members)) {
            if (!node.isInvalid()) node.disconnectFromDequantizedAnchor();
        }
    }

    /** Wake loaded nodes bound to any of the given controller positions after a local safety policy change. */
    public static void wakeNodes(int dimension, Set<Long> members) {
        if (NODES.isEmpty() || members == null || members.isEmpty()) return;
        for (TileEntityNetworkQuantumNode node : boundNodes(dimension, members)) {
            if (!node.isInvalid()) node.wakeForSecurityChange();
        }
    }

    /** Wake loaded nodes anchored to any controller on the given grid after a native AE2 security change. */
    public static void wakeNodesForGrid(appeng.api.networking.IGrid grid) {
        if (NODES.isEmpty() || grid == null) return;
        for (Class<? extends appeng.api.networking.IGridHost> type : grid.getMachinesClasses()) {
            if (!appeng.tile.networking.TileController.class.isAssignableFrom(type)) continue;
            for (appeng.api.networking.IGridNode candidate : grid.getMachines(type)) {
                if (!(candidate.getMachine() instanceof TileEntity te) || te.isInvalid()) continue;
                controllerLoaded(te);
            }
        }
    }

    public static void controllerLoaded(TileEntity controller) {
        World world = controller.getWorldObj();
        if (NODES.isEmpty() || world == null || world.isRemote) return;
        Set<TileEntityNetworkQuantumNode> nodes = NODES
            .get(new AnchorKey(world.provider.dimensionId, controller.xCoord, controller.yCoord, controller.zCoord));
        if (nodes == null || nodes.isEmpty()) return;
        for (TileEntityNetworkQuantumNode node : new ArrayList<>(nodes)) {
            if (!node.isInvalid()) node.wakeForSecurityChange();
        }
    }

    static void controllerUnloading(TileEntity controller) {
        QuantumSharedBridgeHub.controllerUnloading(controller);
        AnchorKey key = new AnchorKey(
            controller.getWorldObj().provider.dimensionId,
            controller.xCoord,
            controller.yCoord,
            controller.zCoord);
        Set<TileEntityNetworkQuantumNode> bound = NODES.get(key);
        if (bound == null || bound.isEmpty()) return;
        if (bound.size() == 1) {
            bound.iterator()
                .next()
                .detachUnloadingAnchor(controller);
            return;
        }
        // AE already batches pattern rebuilds within each split. Finish this controller's splits as one batch.
        CraftingGridCache.pauseRebuilds();
        try (CraftingBatch batch = CraftingGridCache::unpauseRebuilds) {
            for (TileEntityNetworkQuantumNode node : new ArrayList<>(bound)) node.detachUnloadingAnchor(controller);
        }
    }

    private static Set<TileEntityNetworkQuantumNode> boundNodes(int dimension, Set<Long> members) {
        Set<TileEntityNetworkQuantumNode> affected = new HashSet<>();
        for (long position : members) {
            Set<TileEntityNetworkQuantumNode> indexed = NODES.get(
                new AnchorKey(
                    dimension,
                    QuantumControllerRegistry.unpackX(position),
                    QuantumControllerRegistry.unpackY(position),
                    QuantumControllerRegistry.unpackZ(position)));
            if (indexed != null) affected.addAll(indexed);
        }
        return affected;
    }

    public static void changed(int dimension, Set<Long> members, int index) {
        for (long position : members) {
            AnchorKey key = new AnchorKey(
                dimension,
                QuantumControllerRegistry.unpackX(position),
                QuantumControllerRegistry.unpackY(position),
                QuantumControllerRegistry.unpackZ(position));
            Set<TileEntityNetworkQuantumNode> sources = NODES.get(key);
            if (sources != null)
                for (TileEntityNetworkQuantumNode node : new ArrayList<>(sources)) node.setColorIndex(index);
        }
        for (WorldServer world : DimensionManager.getWorlds()) QuantumIncorporationRegistry.get(world)
            .recolor(world, dimension, members, index);
    }

}
