// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import java.util.Set;
import java.util.UUID;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.mixins.ae2.QuantumSharedPlayerMappingAccessor;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.ISecurityProvider;
import appeng.core.worlddata.IWorldPlayerData;
import appeng.core.worlddata.WorldData;
import appeng.me.GridNode;
import appeng.tile.misc.TileSecurity;
import appeng.tile.networking.TileController;

/** Restore established branches while the anchor loads. A visible denial always supersedes the saved binding. */
public final class QuantumSharedColdAdmission {

    private QuantumSharedColdAdmission() {}

    public static final class Anchor {

        final AnchorKey key;
        final IGridNode currentController;

        Anchor(AnchorKey key, IGridNode currentController) {
            this.key = key;
            this.currentController = currentController;
        }
    }

    static final class Sources {

        TileSecurity station;
        boolean safe = true;

        void add(IGridNode node) {
            if (!safe || node == null) return;
            IGridHost machine = node.getMachine();
            if (!(machine instanceof ISecurityProvider)) return;
            if (machine.getClass() != TileSecurity.class) {
                safe = false;
                return;
            }
            TileEntity tile = (TileEntity) (Object) machine;
            if (tile.isInvalid() || node.getGrid() == null
                || loadedTile(tile.getWorldObj(), tile.xCoord, tile.yCoord, tile.zCoord) != tile
                || ((IGridHost) tile).getGridNode(ForgeDirection.UNKNOWN) != node
                || (station != null && station != tile)) {
                safe = false;
                return;
            }
            station = (TileSecurity) tile;
        }

        void add(IGrid grid) {
            if (!safe || grid == null) return;
            for (Class<? extends IGridHost> kind : grid.getMachinesClasses()) {
                if (!ISecurityProvider.class.isAssignableFrom(kind)) continue;
                for (IGridNode node : grid.getMachines(kind)) {
                    if (node.getGrid() != grid) {
                        safe = false;
                        return;
                    }
                    add(node);
                    if (!safe) return;
                }
            }
        }
    }

    public static Anchor dormantAnchor(TileEntityNetworkQuantumNode owner) {
        return storedAnchor(owner, false);
    }

    static Anchor currentAuthority(TileEntityNetworkQuantumNode owner) {
        return storedAnchor(owner, true);
    }

    private static Anchor storedAnchor(TileEntityNetworkQuantumNode owner, boolean alsoActive) {
        if (owner.getAnchorGeneration()
            .isEmpty()) return null;
        World world = DimensionManager.getWorld(owner.getAnchorDim());
        AnchorKey key = key(owner);
        if (world == null) return owner.hasEstablishedBinding() ? new Anchor(key, null) : null;
        if (QuantumTileLifecycle.isWorldUnloading(world)) return null;
        long position = QuantumControllerRegistry.pack(key.getX(), key.getY(), key.getZ());
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
        if (!registry.isStoredCanonical(position, owner.getAnchorGeneration())) return null;
        Chunk chunk = loadedChunk(world, key.getX(), key.getY(), key.getZ());
        if (chunk == null) return new Anchor(key, null);
        if (!alsoActive && !registry.isSuspendedController(position)) return null;
        TileEntity current = rawTile(chunk, key.getX(), key.getY(), key.getZ());
        if (!(current instanceof TileController) || current.isInvalid()
            || current.getWorldObj() != world
            || !registry.ownsController(current)) return null;
        return new Anchor(key, ((IGridHost) current).getGridNode(ForgeDirection.UNKNOWN));
    }

    public static boolean staleGeneration(TileEntityNetworkQuantumNode owner) {
        World world = DimensionManager.getWorld(owner.getAnchorDim());
        if (world == null || QuantumTileLifecycle.isWorldUnloading(world)) return false;
        long coordinate = QuantumControllerRegistry.pack(owner.getAnchorX(), owner.getAnchorY(), owner.getAnchorZ());
        return QuantumControllerRegistry.get(world)
            .hasOtherStoredGeneration(coordinate, owner.getAnchorGeneration());
    }

    public static boolean waitForAnchor(TileEntityNetworkQuantumNode owner) {
        if (!owner.hasAnchor() || owner.getAnchorGeneration()
            .isEmpty()) return false;
        // A dimension may be absent entirely. Its stored generation cannot be deemed current until it mounts.
        return DimensionManager.getWorld(owner.getAnchorDim()) == null || dormantAnchor(owner) != null;
    }

    /** Read only an existing tile from the live server chunk, without creating a chunk or a tile. */
    public static TileEntity loadedTile(World world, int x, int y, int z) {
        Chunk chunk = loadedChunk(world, x, y, z);
        return chunk == null ? null : rawTile(chunk, x, y, z);
    }

    private static Chunk loadedChunk(World world, int x, int y, int z) {
        if (!(world instanceof WorldServer) || QuantumTileLifecycle.isWorldUnloading(world)
            || DimensionManager.getWorld(world.provider.dimensionId) != world) return null;
        ChunkProviderServer provider = ((WorldServer) world).theChunkProviderServer;
        if (provider == null) return null;
        Chunk chunk = (Chunk) provider.loadedChunkHashMap.getValueByKey(ChunkCoordIntPair.chunkXZ2Int(x >> 4, z >> 4));
        // A live column may contain an unloaded cube. Its tile map would load that cube on get().
        return chunk != null && chunk.isChunkLoaded && world.blockExists(x, y, z) ? chunk : null;
    }

    private static TileEntity rawTile(Chunk chunk, int x, int y, int z) {
        return chunk.chunkTileEntityMap.get(new ChunkPosition(x & 15, y, z & 15));
    }

    static Sources sources(IGridNode center, IGridNode relay) {
        Sources result = new Sources();
        if (center != null) {
            result.add(center);
            result.add(center.getGrid());
        }
        if (relay != null) {
            result.add(relay);
            if (center == null || center.getGrid() != relay.getGrid()) result.add(relay.getGrid());
        }
        return result;
    }

    private static boolean sameScope(IGrid grid, AnchorKey expected) {
        if (grid == null) return true;
        if (!(grid instanceof QuantumSecurityTopology.TrackedGrid)) return false;
        QuantumSecurityScopeIndex index = ((QuantumSecurityTopology.TrackedGrid) grid).quantumSecurityScopes();
        if (index == null) return true;
        for (AnchorKey scope : index.anchors()) if (!expected.equals(scope)) return false;
        return true;
    }

    private static boolean compatibleNativeKey(IGridNode node, TileSecurity station) {
        if (node == null) return true;
        if (!(node instanceof GridNode)) return false;
        long key = ((GridNode) node).getLastSecurityKey();
        return key == -1 || (station != null && key == station.getSecurityKey());
    }

    static boolean permitted(TileEntityNetworkQuantumNode owner, IGridNode center, IGridNode relay, Anchor anchor) {
        if (anchor == null || center == null
            || center.getGrid() == null
            || !sameScope(center.getGrid(), anchor.key)
            || (relay != null && !sameScope(relay.getGrid(), anchor.key))) return false;
        Sources endpoints = sources(center, relay);
        Sources authority = sources(anchor.currentController, null);
        if (!endpoints.safe || !authority.safe) return false;
        if (owner.hasEstablishedBinding() && endpoints.station == null) {
            // Native security keys can survive unloading the station. A missing station does not revoke a branch.
            int actor = center.getPlayerID();
            if (actor < 0 || owner.getNativeOwnerID() != actor) return false;
            return authority.station == null || authority.station.getOwner() < 0
                || QuantumConnectionSecurity.permitsProvider(authority.station, actor);
        }
        UUID placer = verifiedPlacer(owner, center);
        if (placer == null || !compatibleNativeKey(center, endpoints.station)
            || !compatibleNativeKey(relay, endpoints.station)) return false;
        // An unsigned old record may use an actual loaded original anchor's current authority.
        boolean freshAuthority = anchor.currentController != null && anchor.currentController.getGrid() != null
            && authority.station == endpoints.station;
        if (endpoints.station == null) {
            if (!freshAuthority || owner.sharedColdReceipt() != 0) return false;
            World world = anchor.currentController.getWorld();
            long position = QuantumControllerRegistry.pack(anchor.key.getX(), anchor.key.getY(), anchor.key.getZ());
            Set<Long> structure = QuantumControllerRegistry.get(world)
                .registeredStructure(position);
            return !structure.isEmpty() && !QuantumNetworkSecurityRegistry.get(world)
                .isSafetyEnabled(world, structure);
        }
        long receipt = signature(owner, center, placer, endpoints.station);
        return receipt != 0 && (freshAuthority || receipt == owner.sharedColdReceipt())
            && (owner.hasEstablishedBinding() && endpoints.station.getOwner() < 0
                || QuantumConnectionSecurity.permitsProvider(endpoints.station, center.getPlayerID()));
    }

    public static long onlineReceipt(TileEntityNetworkQuantumNode owner, IGridNode center, IGridNode anchor) {
        UUID placer = verifiedPlacer(owner, center);
        if (placer == null || anchor == null || center.getGrid() == null || center.getGrid() != anchor.getGrid())
            return 0;
        Sources sources = sources(center, anchor);
        if (!sources.safe || sources.station == null
            || !QuantumConnectionSecurity.permitsProvider(sources.station, center.getPlayerID())) return 0;
        return signature(owner, center, placer, sources.station);
    }

    static boolean explicitlyRevoked(TileEntityNetworkQuantumNode owner, IGridNode center, IGridNode relay) {
        Sources endpoints = sources(center, relay);
        if (endpoints.safe && endpoints.station == null) {
            // The original station can return before the relay has opened its uplink.
            Anchor anchor = currentAuthority(owner);
            if (anchor == null) return false;
            endpoints = sources(anchor.currentController, null);
        }
        return endpoints.safe && endpoints.station != null
            && endpoints.station.getOwner() >= 0
            && center.getPlayerID() >= 0
            && owner.getNativeOwnerID() == center.getPlayerID()
            && !QuantumConnectionSecurity.permitsProvider(endpoints.station, center.getPlayerID());
    }

    private static UUID verifiedPlacer(TileEntityNetworkQuantumNode owner, IGridNode center) {
        if (center == null || center.getPlayerID() < 0
            || owner.getNativeOwnerID() != center.getPlayerID()
            || owner.getPlacerUUID()
                .isEmpty())
            return null;
        IWorldPlayerData players = WorldData.instance()
            .playerData();
        if (!(players instanceof QuantumSharedPlayerMappingAccessor)) return null;
        UUID actual = ((QuantumSharedPlayerMappingAccessor) players).gtswn$sharedPlayerMapping()
            .get(center.getPlayerID())
            .orNull();
        return actual != null && actual.toString()
            .equals(owner.getPlacerUUID()) ? actual : null;
    }

    private static long signature(TileEntityNetworkQuantumNode owner, IGridNode center, UUID placer,
        TileSecurity station) {
        if (owner.sharedHubLoadedCarrierLocation(center, null) == null) return 0;
        long data = mix(0x6f325821d10bl, placer.getMostSignificantBits());
        data = mix(data, placer.getLeastSignificantBits());
        data = mix(data, center.getPlayerID());
        data = mix(data, owner.getWorldObj().provider.dimensionId);
        data = mix(data, QuantumControllerRegistry.pack(owner.xCoord, owner.yCoord, owner.zCoord));
        data = mix(data, owner.getAnchorDim());
        data = mix(data, QuantumControllerRegistry.pack(owner.getAnchorX(), owner.getAnchorY(), owner.getAnchorZ()));
        String generation = owner.getAnchorGeneration();
        for (int i = 0; i < generation.length(); i++) data = mix(data, generation.charAt(i));
        if (station == null) return nonZero(mix(data, 0));
        TileEntity source = station;
        data = mix(data, 1);
        data = mix(data, station.getSecurityKey());
        data = mix(data, source.getWorldObj().provider.dimensionId);
        return nonZero(mix(data, QuantumControllerRegistry.pack(source.xCoord, source.yCoord, source.zCoord)));
    }

    private static long nonZero(long value) {
        return value == 0 ? 1 : value;
    }

    private static long mix(long current, long next) {
        long value = (current ^ next) * 0x9e3779b97f4a7c15L;
        return value ^ value >>> 32;
    }

    static AnchorKey key(TileEntityNetworkQuantumNode owner) {
        return new AnchorKey(owner.getAnchorDim(), owner.getAnchorX(), owner.getAnchorY(), owner.getAnchorZ());
    }
}
