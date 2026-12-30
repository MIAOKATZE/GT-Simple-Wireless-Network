// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.monitoring.ae;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import com.miaokatze.gtswn.mixins.ae2.MonitorGridStorageAccessor;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridStorage;
import appeng.api.networking.pathing.IPathingGrid;
import appeng.me.GridStorage;

/** AE-native persistence adapter. AE's IGrid.getId() is session-random and is deliberately unused. */
public final class MonitorIdentityGridCache implements IMonitorIdentityCache {

    static final String TAG = "gtswnMonitorIdentity";
    // Weak storage keys never keep discarded native grids/storage alive. Each storage has one origin,
    // and each cache holds one origin; cable additions do not create an identity/lineage chain.
    private static final Map<IGridStorage, GridIdentityState.Origin> TRANSFERS = new WeakHashMap<>();
    private static final int TRANSFER_LIMIT = 4096;
    private static final Map<IGridNode, WeakReference<MonitorIdentityGridCache>> REMOVALS = new WeakHashMap<>();
    private static long safetyGeneration;
    private long observedGeneration = safetyGeneration;
    private final IGrid grid;
    private final GridIdentityState state = new GridIdentityState();
    private boolean server;
    private WeakReference<World> pendingWorld;
    private AEGridIdentityData persistence;
    private Long nativeStorageId;
    private IGridStorage pendingStorage;

    public MonitorIdentityGridCache(IGrid grid) {
        this.grid = grid;
    }

    /** Server-stop lifecycle only; durable committed identities also live in independent world saved data. */
    public static void clearSession() {
        TRANSFERS.clear();
        REMOVALS.clear();
        safetyGeneration++;
    }

    private void observeGeneration() {
        if (observedGeneration != safetyGeneration) {
            state.invalidate();
            observedGeneration = safetyGeneration;
        }
    }

    @Override
    public UUID monitoringIdentity() {
        return server && observedGeneration == safetyGeneration && (persistence == null || persistence.isAvailable())
            ? state.current(booting())
            : null;
    }

    @Override
    public void onUpdateTick() {
        if (!server) return;
        // Native transfers are synchronous, so no unmatched removal from this grid can cross its update tick.
        // Only evict entries belonging to this grid (or GC'd grids) to avoid clobbering other grids' transfers.
        REMOVALS.entrySet()
            .removeIf(entry -> {
                WeakReference<MonitorIdentityGridCache> ref = entry.getValue();
                MonitorIdentityGridCache owner = ref == null ? null : ref.get();
                return owner == null || owner == this;
            });
        observeGeneration();
        restorePending();
        if (server && (persistence == null || persistence.isAvailable())) {
            state.update(booting());
            commitIdentity();
        }
    }

    private boolean booting() {
        IPathingGrid pathing = grid == null ? null : grid.getCache(IPathingGrid.class);
        return pathing == null || pathing.isNetworkBooting();
    }

    @Override
    public void addNode(IGridNode node, IGridHost host) {
        World world = node == null ? null : node.getWorld();
        if (world != null && !world.isRemote) {
            server = true;
            if (persistence == null && (pendingWorld == null || pendingWorld.get() != world)) {
                pendingWorld = new WeakReference<>(world);
            }
            rememberNativeStorage();
        }
        observeGeneration();
        restorePending();
        WeakReference<MonitorIdentityGridCache> previous = node == null ? null : REMOVALS.remove(node);
        MonitorIdentityGridCache source = previous == null ? null : previous.get();
        if (source != null && source != this) state.join(source.state.transfer());
        state.addNode();
    }

    @Override
    public void removeNode(IGridNode node, IGridHost host) {
        if (!server) {
            state.removeNode();
            return;
        }
        // A bounded weak table also handles nested third-party cache callbacks. Overflow
        // revokes publication globally rather than silently discarding transfer provenance.
        if (REMOVALS.size() >= TRANSFER_LIMIT) {
            REMOVALS.clear();
            safetyGeneration++;
        }
        observeGeneration();
        if (node != null) REMOVALS.put(node, new WeakReference<>(this));
        state.removeNode();
    }

    @Override
    public void onSplit(IGridStorage storage) {
        if (storage != null) {
            GridIdentityState.Origin origin = state.split();
            write(storage, origin);
        }
    }

    @Override
    public void onJoin(IGridStorage storage) {
        if (storage == null) return;
        // Native split transfers use a temporary GridStorage with ID 0 and no grid. Real ID 0 is
        // valid too: only the actual storage adopted by this grid may consult durable provenance.
        if (isNativeStorage(storage)) {
            nativeStorageId = storage.getID();
            pendingStorage = storage;
            restorePending();
            return;
        }
        GridIdentityState.Origin origin = TRANSFERS.get(storage);
        if (origin == null) {
            origin = read(storage.dataObject());
            putTransfer(storage, origin);
        }
        state.join(origin);
    }

    @Override
    public void populateGridStorage(IGridStorage storage) {
        if (isNativeStorage(storage)) {
            nativeStorageId = storage.getID();
            commitIdentity();
        }
        transfer(storage);
    }

    private boolean isNativeStorage(IGridStorage storage) {
        return storage instanceof GridStorage && ((GridStorage) storage).getGrid() == grid && grid != null;
    }

    private void restorePending() {
        if (pendingStorage == null || !server || !resolvePersistence()) return;
        IGridStorage storage = pendingStorage;
        pendingStorage = null;
        GridIdentityState.Origin origin = persistence
            .restore(storage.getID(), storage.dataObject(), TRANSFERS.get(storage));
        putTransfer(storage, origin);
        state.join(origin);
    }

    private void rememberNativeStorage() {
        if (!(grid instanceof MonitorGridStorageAccessor)) return;
        IGridStorage storage = ((MonitorGridStorageAccessor) grid).gtswn$getMonitorStorage();
        if (isNativeStorage(storage) && storage.getID() >= 0) nativeStorageId = storage.getID();
    }

    private void commitIdentity() {
        if (!server || state.current(booting()) == null) return;
        rememberNativeStorage();
        if (nativeStorageId == null || !resolvePersistence()) return;
        if (!persistence.commit(nativeStorageId, state.transfer())) state.invalidate();
    }

    private boolean resolvePersistence() {
        if (persistence != null) return true;
        World world = pendingWorld == null ? null : pendingWorld.get();
        if (world == null) {
            // A cross-dimensional grid can outlive the world of its last node addition.
            IGridNode pivot = grid == null ? null : grid.getPivot();
            if (pivot != null) world = pivot.getWorld();
        }
        if (world == null || world.isRemote) return false;
        persistence = AEGridIdentityData.get(world);
        pendingWorld = null;
        return true;
    }

    private void transfer(IGridStorage storage) {
        if (storage == null) return;
        write(storage, state.transfer());
    }

    private static void putTransfer(IGridStorage storage, GridIdentityState.Origin origin) {
        if (TRANSFERS.size() >= TRANSFER_LIMIT && !TRANSFERS.containsKey(storage)) {
            TRANSFERS.clear();
            safetyGeneration++;
        }
        TRANSFERS.put(storage, origin);
    }

    private void write(IGridStorage storage, GridIdentityState.Origin origin) {
        UUID saved = state.saved();
        putTransfer(storage, origin);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("version", 1);
        if (saved != null) tag.setString("id", saved.toString());
        storage.dataObject()
            .setTag(TAG, tag);
    }

    static GridIdentityState.Origin read(NBTTagCompound data) {
        if (!data.hasKey(TAG)) return new GridIdentityState.Origin(null);
        NBTTagCompound tag = data.getCompoundTag(TAG);
        String text = tag.getString("id");
        UUID id = null;
        try {
            if (tag.getInteger("version") == 1 && text.length() == 36) {
                UUID candidate = UUID.fromString(text);
                if (candidate.toString()
                    .equals(text)) id = candidate;
            }
        } catch (IllegalArgumentException ignored) {}
        GridIdentityState.Origin result = new GridIdentityState.Origin(id);
        result.retired = id == null; // Invalid/pending saved identity cannot inherit another grid's consent.
        return result;
    }
}
