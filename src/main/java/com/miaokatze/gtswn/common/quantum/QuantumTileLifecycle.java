// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.networking.IGridHost;
import appeng.api.parts.IPartHost;
import appeng.tile.networking.TileController;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** Real removal and chunk unloading have deliberately separate registration lifecycles. */
public final class QuantumTileLifecycle {

    /** Mixin-implemented per-TE validation state to prevent duplicate onChunkLoad + validate triggers. */
    public interface LifecycleTrackable {

        boolean gtswn$isLifecycleValidated();

        void gtswn$setLifecycleValidated(boolean validated);
    }

    private static final class ChunkPresence {

        long revision = Long.MIN_VALUE;
        final LongOpenHashSet nearChunks = new LongOpenHashSet();
    }

    private static final Set<World> UNLOADING = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<TileEntity> UNLOADED_TILES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<TileEntity> REINSERTED_TILES = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<World, ChunkPresence> NEAR_CONTROLLER_CHUNKS = new WeakHashMap<>();

    private QuantumTileLifecycle() {}

    public static void worldUnloading(World world) {
        UNLOADING.add(world);
        NEAR_CONTROLLER_CHUNKS.remove(world);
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
        return !UNLOADING.isEmpty() && UNLOADING.contains(world);
    }

    private static boolean hasControllerNearChunk(World world, QuantumControllerRegistry registry, int x, int z) {
        if (registry.isEmpty()) return false;
        ChunkPresence presence = NEAR_CONTROLLER_CHUNKS.get(world);
        long rev = registry.getRevision();
        if (presence == null) {
            presence = new ChunkPresence();
            NEAR_CONTROLLER_CHUNKS.put(world, presence);
        }
        if (presence.revision != rev) {
            presence.nearChunks.clear();
            for (long packed : registry.getAll()) {
                int cx = QuantumControllerRegistry.unpackX(packed) >> 4;
                int cz = QuantumControllerRegistry.unpackZ(packed) >> 4;
                presence.nearChunks.add(QuantumControllerRegistry.packChunkKey(cx, cz));
                presence.nearChunks.add(QuantumControllerRegistry.packChunkKey(cx - 1, cz));
                presence.nearChunks.add(QuantumControllerRegistry.packChunkKey(cx + 1, cz));
                presence.nearChunks.add(QuantumControllerRegistry.packChunkKey(cx, cz - 1));
                presence.nearChunks.add(QuantumControllerRegistry.packChunkKey(cx, cz + 1));
            }
            presence.revision = rev;
        }
        return presence.nearChunks.contains(QuantumControllerRegistry.packChunkKey(x >> 4, z >> 4));
    }

    public static void removed(TileEntity tile) {
        if (tile instanceof LifecycleTrackable) {
            ((LifecycleTrackable) tile).gtswn$setLifecycleValidated(false);
        }
        boolean isController = tile instanceof TileController;
        if (isController) {
            QuantumPolicyEpoch.controllerChanged(tile);
        }
        World world = tile.getWorldObj();
        if (world == null || world.isRemote) return;
        boolean isIncorporated = tile instanceof QuantumIncorporationIdentity
            && !((QuantumIncorporationIdentity) tile).gtswn$getIncorporationIdentity()
                .isEmpty();
        boolean isRelevantHost = isController || isIncorporated
            || tile instanceof TileEntityNetworkQuantumNode
            || tile instanceof IPartHost
            || tile instanceof IGridHost;
        if (!isRelevantHost) {
            QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
            if (!hasControllerNearChunk(world, registry, tile.xCoord, tile.zCoord)) return;
            if ((!UNLOADING.isEmpty() && UNLOADING.contains(world))
                || (!REINSERTED_TILES.isEmpty() && REINSERTED_TILES.contains(tile))) return;
            QuantumControllerEventHandler.markDirtyWithNeighbors(world, tile.xCoord, tile.yCoord, tile.zCoord);
            return;
        }
        if ((!UNLOADING.isEmpty() && UNLOADING.contains(world))
            || (!UNLOADED_TILES.isEmpty() && UNLOADED_TILES.contains(tile))
            || (!REINSERTED_TILES.isEmpty() && REINSERTED_TILES.contains(tile))) return;
        if (isIncorporated) {
            QuantumIncorporationRegistry.get(world)
                .removed(world, tile);
        }
        if (isController && QuantumControllerRegistry.get(world)
            .ownsController(tile)) {
            QuantumControllerEventHandler
                .cancelStructure(world, QuantumControllerRegistry.pack(tile.xCoord, tile.yCoord, tile.zCoord));
        }
        QuantumControllerEventHandler.markDirtyWithNeighbors(world, tile.xCoord, tile.yCoord, tile.zCoord);
    }

    public static void unloaded(TileEntity tile) {
        if (tile instanceof LifecycleTrackable) {
            ((LifecycleTrackable) tile).gtswn$setLifecycleValidated(false);
        }
        boolean isController = tile instanceof TileController;
        if (isController) {
            QuantumPolicyEpoch.controllerChanged(tile);
        }
        World world = tile.getWorldObj();
        if (world == null || world.isRemote) return;
        if (tile instanceof IPartHost) {
            QuantumNodePart center = QuantumNodePart.centerOf(tile);
            if (center != null) center.quantumNode()
                .nativeHostUnloading();
        }
        boolean isIncorporated = tile instanceof QuantumIncorporationIdentity
            && !((QuantumIncorporationIdentity) tile).gtswn$getIncorporationIdentity()
                .isEmpty();
        if (!isController && !isIncorporated) return;
        if (!UNLOADED_TILES.add(tile)) return;
        try {
            if (isIncorporated) {
                QuantumIncorporationRegistry.get(world)
                    .unloadTile(tile);
            }
            if (isController) {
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
        return !UNLOADED_TILES.isEmpty() && UNLOADED_TILES.contains(tile);
    }

    /** A chunk or a single vertical cube may announce a tile after validate() has already run. */
    public static void loaded(TileEntity tile) {
        if (tile instanceof LifecycleTrackable trackable) {
            if (trackable.gtswn$isLifecycleValidated()) return;
            if (tile.getWorldObj() != null) trackable.gtswn$setLifecycleValidated(true);
        }
        validated(tile);
    }

    public static void validated(TileEntity tile) {
        boolean isController = tile instanceof TileController;
        if (isController) {
            QuantumPolicyEpoch.controllerChanged(tile);
        }
        boolean isIncorporated = tile instanceof QuantumIncorporationIdentity
            && !((QuantumIncorporationIdentity) tile).gtswn$getIncorporationIdentity()
                .isEmpty();
        boolean isPartHost = tile instanceof IPartHost;
        boolean isRelevantHost = isController || isIncorporated
            || isPartHost
            || tile instanceof TileEntityNetworkQuantumNode
            || tile instanceof IGridHost;
        if (!isRelevantHost) {
            if (!REINSERTED_TILES.isEmpty()) REINSERTED_TILES.remove(tile);
            World world = tile.getWorldObj();
            if (world == null || world.isRemote) return;
            QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
            if (!hasControllerNearChunk(world, registry, tile.xCoord, tile.zCoord)) return;
            QuantumControllerEventHandler.markDirtyWithNeighbors(world, tile.xCoord, tile.yCoord, tile.zCoord);
            return;
        }
        if (!UNLOADED_TILES.isEmpty()) UNLOADED_TILES.remove(tile);
        if (!REINSERTED_TILES.isEmpty()) REINSERTED_TILES.remove(tile);
        if (isPartHost) {
            QuantumNodePart center = QuantumNodePart.centerOf(tile);
            if (center != null) center.quantumNode()
                .nativeHostLoaded();
        }
        World world = tile.getWorldObj();
        if (world != null && !world.isRemote) {
            if (isIncorporated) {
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
