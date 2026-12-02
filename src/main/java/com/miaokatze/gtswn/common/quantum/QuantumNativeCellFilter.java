// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import com.miaokatze.gtswn.mixins.ae2.NativeCellInventoryAccessor;
import com.miaokatze.gtswn.mixins.ae2.NativeItemListAccessor;
import com.miaokatze.gtswn.mixins.ae2.NativePrecisePartitionAccessor;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IItemList;
import appeng.me.helpers.IGridProxyable;
import appeng.me.storage.ItemCellInventory;
import appeng.me.storage.ItemCellInventoryHandler;
import appeng.me.storage.MEInventoryHandler;
import appeng.tile.storage.TileChest;
import appeng.tile.storage.TileDrive;
import appeng.util.item.ItemList;
import appeng.util.prioitylist.IPartitionList;
import appeng.util.prioitylist.PrecisePriorityList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

/** An allocation-saving empty-list check confined to the receiving native item cell. */
public final class QuantumNativeCellFilter {

    /** Reads an existing proxy node without the lazy construction in AENetworkProxy.getNode(). */
    public interface NativeProxy {

        IGridNode gtswn$existingCellHostNode();
    }

    private QuantumNativeCellFilter() {}

    /** Returns a proven answer, or null to continue AE's wrapped operation. */
    public static Boolean emptyIfKnown(MEInventoryHandler<?> handler, IPartitionList<?> partition) {
        if (handler.getClass() != ItemCellInventoryHandler.class || partition.getClass() != PrecisePriorityList.class)
            return null;
        Object inventory = ((ItemCellInventoryHandler) handler).getCellInv();
        if (inventory == null || inventory.getClass() != ItemCellInventory.class) return null;
        ISaveProvider owner = ((NativeCellInventoryAccessor) inventory).gtswn$cellSaveProvider();
        if (!isLiveBoundQuantumCellHost(owner)) return null;
        IItemList<?> config = ((NativePrecisePartitionAccessor) partition).gtswn$partitionItems();
        if (!(config instanceof ItemList)) return null;
        ObjectOpenHashSet<IAEItemStack> rows = ((NativeItemListAccessor) (Object) config).gtswn$rawRecords();
        return emptyIfKnown(rows);
    }

    private static boolean isLiveBoundQuantumCellHost(ISaveProvider owner) {
        if (owner == null) return false;
        Class<?> hostType = owner.getClass();
        if (hostType != TileChest.class && hostType != TileDrive.class) return false;
        TileEntity tile = (TileEntity) owner;
        World world = tile.getWorldObj();
        if (world == null || world.isRemote || tile.isInvalid()) return false;
        Object proxy = ((IGridProxyable) owner).getProxy();
        if (!(proxy instanceof NativeProxy)) return false;
        IGridNode node = ((NativeProxy) proxy).gtswn$existingCellHostNode();
        return node != null && node.getMachine() == owner && isBoundQuantumGrid(node.getGrid());
    }

    static boolean isBoundQuantumGrid(IGrid grid) {
        if (!(grid instanceof QuantumSecurityTopology.TrackedGrid)) return false;
        QuantumSecurityScopeIndex index = ((QuantumSecurityTopology.TrackedGrid) grid).quantumSecurityScopes();
        return index != null && index.hasBoundQuantumMembers();
    }

    static Boolean emptyIfKnown(ObjectOpenHashSet<IAEItemStack> rows) {
        int size = rows.size();
        if (size == 0) return Boolean.TRUE;
        if (size == 1) {
            // No nested traversal and no iterator removal. A stale row still takes AE's self-cleaning path.
            ObjectIterator<IAEItemStack> iterator = rows.iterator();
            if (iterator.hasNext() && iterator.next()
                .isMeaningful()) return Boolean.FALSE;
        }
        return null;
    }
}
