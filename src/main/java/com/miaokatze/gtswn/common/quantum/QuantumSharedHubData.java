// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.DimensionManager;

import com.miaokatze.gtswn.common.util.SavedDataUtil;

import appeng.api.networking.IGridNode;

/** One native AE node per controller generation, independent of the currently loaded carrier dimension. */
public final class QuantumSharedHubData extends WorldSavedData {

    private static final String NAME = "gtswn_quantum_hubs";
    private NBTTagCompound hubs = new NBTTagCompound();

    public QuantumSharedHubData(String name) {
        super(name);
    }

    public static QuantumSharedHubData get(World world) {
        if (world == null || world.isRemote) return null;
        World storage = DimensionManager.getWorld(0);
        if (storage == null) storage = world;
        if (storage.perWorldStorage == null) return null;
        return SavedDataUtil.loadOrCreate(storage, NAME, QuantumSharedHubData.class, QuantumSharedHubData::new);
    }

    /** Native storage must be attached before updateState or any connection. It never establishes permission. */
    void restore(String generation, IGridNode node) {
        NBTTagCompound saved = hubs.getCompoundTag(generation);
        if (saved.hasKey("g", 4) && saved.getLong("g") >= 0 && saved.hasKey("k", 4) && saved.hasKey("p", 3))
            node.loadFromNBT(generation, hubs);
    }

    void remember(String generation, IGridNode node) {
        NBTTagCompound snapshot = new NBTTagCompound();
        node.saveToNBT(generation, snapshot);
        if (!snapshot.hasKey(generation, 10)) return;
        NBTTagCompound saved = snapshot.getCompoundTag(generation);
        if (saved.equals(hubs.getTag(generation))) return;
        hubs.setTag(generation, saved);
        markDirty();
    }

    void forget(String generation) {
        if (!hubs.hasKey(generation)) return;
        hubs.removeTag(generation);
        markDirty();
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        hubs = (NBTTagCompound) tag.copy();
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        for (Object key : hubs.func_150296_c()) {
            String name = (String) key;
            tag.setTag(
                name,
                hubs.getTag(name)
                    .copy());
        }
    }
}
