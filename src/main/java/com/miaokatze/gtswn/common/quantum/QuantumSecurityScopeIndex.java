// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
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
    private List<AnchorKey> anchorSnapshot = Collections.emptyList();
    private final Map<IGridNode, ControllerMember> controllers = new IdentityHashMap<>();
    private List<ControllerMember> controllerSnapshot = Collections.emptyList();
    private final Map<TileEntityNetworkQuantumNode, Set<IGridNode>> owners = new IdentityHashMap<>();
    private int boundQuantumNodes;

    public static QuantumSecurityScopeIndex withMember(QuantumSecurityScopeIndex index, IGridNode node) {
        IGridHost host = node.getMachine();
        boolean controller = (Object) host instanceof TileController;
        TileEntityNetworkQuantumNode owner = QuantumNodeTypes.owner(host);
        AnchorKey billingAnchor = owner == null ? QuantumIncorporationRegistry.billingAnchor(host) : null;
        if (!controller && owner == null && billingAnchor == null) return index;

        if (index == null) index = new QuantumSecurityScopeIndex();
        if (controller && !index.controllers.containsKey(node)) {
            index.controllers.put(node, new ControllerMember(node));
            index.controllerSnapshot = null;
        }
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
        if (controllers.remove(node) != null) controllerSnapshot = null;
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
            if (count == 1) {
                anchors.remove(previous);
                anchorSnapshot = null;
            } else anchors.put(previous, count - 1);
        }
        if (next == null) nodes.remove(node);
        else {
            nodes.put(node, next);
            if (anchors.merge(next, 1, Integer::sum) == 1) anchorSnapshot = null;
        }
    }

    List<AnchorKey> anchors() {
        if (anchorSnapshot == null) {
            anchorSnapshot = anchors.isEmpty() ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(anchors.keySet()));
        }
        return anchorSnapshot;
    }

    public boolean hasQuantumMembers() {
        return !owners.isEmpty();
    }

    public boolean hasBoundQuantumMembers() {
        return boundQuantumNodes > 0;
    }

    List<ControllerMember> controllers() {
        if (controllerSnapshot == null) {
            controllerSnapshot = controllers.isEmpty() ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(controllers.values()));
        }
        return controllerSnapshot;
    }

    /** Only the lookup key is reusable. The caller checks the current tile and its grid on every visit. */
    static final class ControllerMember {

        final IGridNode node;
        private Long position;

        private ControllerMember(IGridNode node) {
            this.node = node;
        }

        Long positionKey(long packed) {
            if (position == null || position.longValue() != packed) position = Long.valueOf(packed);
            return position;
        }
    }

    private static AnchorKey anchor(TileEntityNetworkQuantumNode owner) {
        return owner.hasAnchor()
            ? new AnchorKey(owner.getAnchorDim(), owner.getAnchorX(), owner.getAnchorY(), owner.getAnchorZ())
            : null;
    }
}
