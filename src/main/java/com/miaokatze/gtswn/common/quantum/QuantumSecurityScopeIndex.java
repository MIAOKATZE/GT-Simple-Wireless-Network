// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.world.World;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.tile.networking.TileController;

/** Per-native-grid source facts, updated at membership boundaries. Never retains a world or permission verdict. */
public final class QuantumSecurityScopeIndex {

    private static final Map<TileEntityNetworkQuantumNode, Map<QuantumSecurityScopeIndex, Boolean>> OWNERS = new WeakHashMap<>();

    private static final WeakPositionIndex<TileEntityNetworkQuantumNode> LOADED_OWNERS = new WeakPositionIndex<>();

    /** Existing live membership index only. Server main-thread iteration must be bounded by its caller. */
    public static Iterable<TileEntityNetworkQuantumNode> loadedOwners() {
        return LOADED_OWNERS.values();
    }

    /** Drop only this world's read index; a replacement world at the same DIM is a different lifecycle. */
    static void worldUnloading(World world) {
        LOADED_OWNERS.removeIf(owner -> owner.getWorldObj() == world);
    }

    private final Map<IGridNode, AnchorKey> nodes = new IdentityHashMap<>();
    private final Map<AnchorKey, Integer> anchors = new HashMap<>();
    private final Set<IGridNode> controllers = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<TileEntityNetworkQuantumNode, Set<IGridNode>> owners = new IdentityHashMap<>();
    private int boundQuantumNodes;

    public static QuantumSecurityScopeIndex withMember(QuantumSecurityScopeIndex index, IGridNode node) {
        IGridHost host = node.getMachine();
        boolean controller = (Object) host instanceof TileController;
        TileEntityNetworkQuantumNode owner = QuantumNodeTypes.owner(host);
        AnchorKey billingAnchor = owner == null ? QuantumIncorporationRegistry.billingAnchor(host) : null;
        if (!controller && owner == null && billingAnchor == null) return index;

        if (index == null) index = new QuantumSecurityScopeIndex();
        if (controller) index.controllers.add(node);
        if (owner != null) {
            index.owners.computeIfAbsent(owner, ignored -> Collections.newSetFromMap(new IdentityHashMap<>(2)))
                .add(node);
            if (owner.getWorldObj() != null && !owner.getWorldObj().isRemote) LOADED_OWNERS
                .put(owner, owner.getWorldObj().provider.dimensionId, owner.xCoord, owner.yCoord, owner.zCoord);
            OWNERS.computeIfAbsent(owner, ignored -> new WeakHashMap<>(2))
                .put(index, Boolean.TRUE);
        }
        index.replace(node, owner == null ? billingAnchor : anchor(owner), owner != null);
        return index;
    }

    public void remove(IGridNode node) {
        controllers.remove(node);
        TileEntityNetworkQuantumNode owner = QuantumNodeTypes.owner(node.getMachine());
        if (owner != null) {
            Set<IGridNode> entries = owners.get(owner);
            if (entries != null && entries.remove(node) && entries.isEmpty()) {
                owners.remove(owner);
                Map<QuantumSecurityScopeIndex, Boolean> indexes = OWNERS.get(owner);
                if (indexes != null) {
                    indexes.remove(this);
                    if (indexes.isEmpty()) {
                        OWNERS.remove(owner);
                        LOADED_OWNERS.remove(owner);
                    }
                }
            }
        }
        replace(node, null, owner != null);
    }

    /** Binding edits also affect an owner's relay, even when its native grid differs from the core grid. */
    public static void anchorChanged(TileEntityNetworkQuantumNode owner) {
        if (owner.getWorldObj() == null || owner.getWorldObj().isRemote) return;
        Map<QuantumSecurityScopeIndex, Boolean> indexes = OWNERS.get(owner);
        if (indexes == null) return;
        for (QuantumSecurityScopeIndex index : new ArrayList<>(indexes.keySet())) {
            Set<IGridNode> entries = index.owners.get(owner);
            if (entries != null) for (IGridNode node : entries) index.replace(node, anchor(owner), true);
        }
        QuantumSecurityTopology.changed();
    }

    private void replace(IGridNode node, AnchorKey next, boolean quantumOwner) {
        AnchorKey previous = nodes.get(node);
        if (previous == null ? next == null : previous.equals(next)) return;
        // Incorporated devices contribute billing anchors even when every quantum center on this grid is unbound.
        if (quantumOwner) {
            if (previous == null) boundQuantumNodes++;
            else if (next == null) boundQuantumNodes--;
        }
        if (previous != null) {
            int count = anchors.get(previous);
            if (count == 1) anchors.remove(previous);
            else anchors.put(previous, count - 1);
        }
        if (next == null) nodes.remove(node);
        else {
            nodes.put(node, next);
            anchors.merge(next, 1, Integer::sum);
        }
    }

    Iterable<AnchorKey> anchors() {
        return new ArrayList<>(anchors.keySet());
    }

    public boolean hasQuantumMembers() {
        return !owners.isEmpty();
    }

    public boolean hasBoundQuantumMembers() {
        return boundQuantumNodes > 0;
    }

    Iterable<IGridNode> controllers() {
        return new ArrayList<>(controllers);
    }

    private static AnchorKey anchor(TileEntityNetworkQuantumNode owner) {
        return owner.hasAnchor()
            ? new AnchorKey(owner.getAnchorDim(), owner.getAnchorX(), owner.getAnchorY(), owner.getAnchorZ())
            : null;
    }
}
