// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.networking.IGridNode;
import appeng.me.helpers.IGridProxyable;
import appeng.parts.AEBasePart;
import appeng.parts.CableBusContainer;
import appeng.tile.networking.TileCableBus;

public final class QuantumSidePartProxyPersistence {

    private QuantumSidePartProxyPersistence() {}

    /** Retain the proxy's own deferred identity until its GridNode has a chance to consume it. */
    public static void writeDeferred(IGridProxyable machine, IGridNode node, String name, NBTTagCompound pending,
        NBTTagCompound destination) {
        if (node != null || pending == null
            || !pending.hasKey(name, 10)
            || destination.hasKey(name)
            || !(machine instanceof AEBasePart part)
            || !(part.getHost() instanceof CableBusContainer container)) return;
        ForgeDirection side = part.getSide();
        if (side == null || side == ForgeDirection.UNKNOWN || container.getPart(side) != part) return;
        if (container.getTile() instanceof TileCableBus) {
            if (!(container.getPart(ForgeDirection.UNKNOWN) instanceof QuantumNodePart)) return;
        } else if (!(container.getTile() instanceof TileEntityNetworkQuantumNode legacy)
            || !legacy.hasRestoredLegacyParts()
            || legacy.getPartContainer() != container) return;
        destination.setTag(
            name,
            pending.getCompoundTag(name)
                .copy());
    }
}
