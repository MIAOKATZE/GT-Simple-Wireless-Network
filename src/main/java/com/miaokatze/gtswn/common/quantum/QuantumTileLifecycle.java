// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.tile.networking.TileController;

/** Real removal and chunk unloading have deliberately separate registration lifecycles. */
public final class QuantumTileLifecycle {

    private static final Set<World> UNLOADING = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<TileEntity> UNLOADED_TILES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<TileEntity> REINSERTED_TILES = Collections.newSetFromMap(new WeakHashMap<>());

    private QuantumTileLifecycle() {}

    public static void worldUnloading(World world) {
        UNLOADING.add(world);
        TileEntityNetworkQuantumNode.discardDeferredBridges(world);
        QuantumNetworkColorSync.worldUnloading(world);
        QuantumSecurityScopeIndex.worldUnloading(world);
        QuantumPolicyEpoch.changed();
        QuantumNetworkSecurityRegistry.get(world)
            .clearPolicyCache();
        QuantumControllerRegistry.get(world)
            .unload();
    }

    public static void worldLoaded(World world) {
        UNLOADING.remove(world);
        QuantumTerminalSyncEpoch.changed();
    }

    public static boolean isWorldUnloading(World world) {
        return UNLOADING.contains(world);
    }

    public static void removed(TileEntity tile) {
        QuantumPolicyEpoch.controllerChanged(tile);
        World world = tile.getWorldObj();
        if (world == null || world.isRemote
            || UNLOADING.contains(world)
            || UNLOADED_TILES.contains(tile)
            || REINSERTED_TILES.contains(tile)) return;
        if (tile instanceof QuantumIncorporationIdentity
            && !((QuantumIncorporationIdentity) tile).gtswn$getIncorporationIdentity()
                .isEmpty()) {
            QuantumIncorporationRegistry.get(world)
                .removed(world, tile);
        }
        if (tile instanceof TileController && QuantumControllerRegistry.get(world)
            .ownsController(tile)) {
            QuantumControllerEventHandler
                .cancelStructure(world, QuantumControllerRegistry.pack(tile.xCoord, tile.yCoord, tile.zCoord));
        }
        QuantumControllerEventHandler.markDirtyWithNeighbors(world, tile.xCoord, tile.yCoord, tile.zCoord);
    }

    public static void unloaded(TileEntity tile) {
        QuantumPolicyEpoch.controllerChanged(tile);
        World world = tile.getWorldObj();
        if (world == null || world.isRemote) return;
        QuantumNodePart center = QuantumNodePart.centerOf(tile);
        if (center != null) center.quantumNode()
            .nativeHostUnloading();
        if (!(tile instanceof TileController) && (!(tile instanceof QuantumIncorporationIdentity)
            || ((QuantumIncorporationIdentity) tile).gtswn$getIncorporationIdentity()
                .isEmpty()))
            return;
        if (!UNLOADED_TILES.add(tile)) return;
        try {
            if (tile instanceof QuantumIncorporationIdentity
                && !((QuantumIncorporationIdentity) tile).gtswn$getIncorporationIdentity()
                    .isEmpty()) {
                QuantumIncorporationRegistry.get(world)
                    .unloadTile(tile);
            }
            if (tile instanceof TileController) {
                QuantumNetworkColorSync.controllerUnloading(tile);
                QuantumControllerRegistry.get(world)
                    .unloadTile(tile);
            }
        } catch (RuntimeException | Error failure) {
            UNLOADED_TILES.remove(tile);
            throw failure;
        }
    }

    static boolean isUnloading(TileEntity tile) {
        return UNLOADED_TILES.contains(tile);
    }

    public static void validated(TileEntity tile) {
        QuantumPolicyEpoch.controllerChanged(tile);
        UNLOADED_TILES.remove(tile);
        REINSERTED_TILES.remove(tile);
        QuantumNodePart center = QuantumNodePart.centerOf(tile);
        if (center != null) center.quantumNode()
            .nativeHostLoaded();
        World world = tile.getWorldObj();
        if (world != null && !world.isRemote) {
            if (tile instanceof QuantumIncorporationIdentity
                && !((QuantumIncorporationIdentity) tile).gtswn$getIncorporationIdentity()
                    .isEmpty()) {
                QuantumIncorporationRegistry.get(world)
                    .wakeTile(tile);
            }
            QuantumControllerEventHandler.markDirtyWithNeighbors(world, tile.xCoord, tile.yCoord, tile.zCoord);
        }
    }

    public static void reinserted(TileEntity tile) {
        REINSERTED_TILES.add(tile);
    }
}
