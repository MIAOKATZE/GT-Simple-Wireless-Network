// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import appeng.api.AEApi;
import appeng.api.parts.IFacadePart;
import appeng.api.parts.IPart;
import appeng.api.parts.PartItemStack;
import appeng.parts.CableBusContainer;
import appeng.tile.networking.TileCableBus;

/** Upgrade a loaded legacy tile only after AE can reconstruct its complete native host. */
public final class QuantumLegacyNodeMigration {

    private static final String[] BINDING_FIELDS = { "anchorDim", "anchorX", "anchorY", "anchorZ", "anchorGeneration",
        "lastAppliedMigration", "placerUUID", "placerName", "color" };

    private QuantumLegacyNodeMigration() {}

    public static boolean migrate(TileEntityNetworkQuantumNode source, NBTTagCompound legacy) {
        World world = source.getWorldObj();
        int x = source.xCoord;
        int y = source.yCoord;
        int z = source.zCoord;
        Block original = world.getBlock(x, y, z);
        int metadata = world.getBlockMetadata(x, y, z);
        Block multipart = AEApi.instance()
            .definitions()
            .blocks()
            .multiPart()
            .maybeBlock()
            .get();
        TileEntity created = multipart.createTileEntity(world, 0);
        if (!(created instanceof TileCableBus staged)) throw new IllegalStateException("Missing AE cable bus factory");

        // AE loads the center last. Load a detached native host so no part starts ticking or publishes drops.
        NBTTagCompound data = buildNativeData(legacy, QuantumNodePart.identityStack());
        staged.setWorldObj(null);
        staged.xCoord = x;
        staged.yCoord = y;
        staged.zCoord = z;
        staged.getCableBus()
            .readFromNBT(data);
        verifyRestoredParts(data, staged.getCableBus());
        if (world.getTileEntity(x, y, z) != source || world.getBlock(x, y, z) != original
            || world.getBlockMetadata(x, y, z) != metadata) return false;

        NBTTagCompound proxyState = source.snapshotProxyForReplacement();
        boolean installed = QuantumBusReplacement.installPrepared(new QuantumBusReplacement.Placement() {

            @Override
            public boolean install() {
                if (!world.setBlock(x, y, z, multipart, 0, 2)
                    || !(world.getTileEntity(x, y, z) instanceof TileCableBus)) return false;
                world.setTileEntity(x, y, z, staged);
                return world.getTileEntity(x, y, z) == staged && world.getBlock(x, y, z) == multipart;
            }

            @Override
            public void restore() {
                // The staged host contains copies. Keep them out of AE's breakBlock drops when restoring the old block.
                try {
                    if (world.getTileEntity(x, y, z) == staged) {
                        try {
                            staged.getCableBus()
                                .removeFromWorld();
                        } finally {
                            staged.clearContainer();
                        }
                    }
                } finally {
                    restoreSource();
                }
            }

            private void restoreSource() {
                if (world.getBlock(x, y, z) != original || world.getBlockMetadata(x, y, z) != metadata) {
                    if (!world.setBlock(x, y, z, original, metadata, 2))
                        throw new IllegalStateException("Cannot restore legacy quantum node block");
                }
                if (world.getTileEntity(x, y, z) != source) {
                    if (source.isInvalid()) source.validate();
                    source.restoreProxyAfterReplacement(proxyState);
                    world.setTileEntity(x, y, z, source);
                    if (world.getTileEntity(x, y, z) != source)
                        throw new IllegalStateException("Cannot restore legacy quantum node tile");
                }
                source.markForSave();
                source.markForUpdate();
            }
        });
        if (!installed) throw new IllegalStateException("AE cable bus installation failed");
        try {
            staged.markForSave();
            staged.markForUpdate();
            staged.notifyNeighbors();
        } catch (RuntimeException failure) {
            GTSimpleWirelessNetwork.LOG
                .warn("Installed migrated quantum node at {},{},{} but update failed", x, y, z, failure);
        }
        return true;
    }

    static NBTTagCompound buildNativeData(NBTTagCompound legacy, ItemStack identity) {
        NBTTagCompound data = legacy.hasKey("partContainer") ? requireCompound(legacy, "partContainer")
            : new NBTTagCompound();
        NBTTagCompound business = new NBTTagCompound();
        for (String key : BINDING_FIELDS) {
            NBTBase value = legacy.getTag(key);
            if (value != null) business.setTag(key, value.copy());
        }
        if (legacy.hasKey("anchorDim")) {
            for (String coordinate : new String[] { "anchorDim", "anchorX", "anchorY", "anchorZ" }) {
                if (!legacy.hasKey(coordinate, 3)) throw invalid(coordinate);
            }
        }
        if (legacy.hasKey("proxy")) {
            NBTTagCompound proxy = requireCompound(legacy, "proxy");
            if (!isNativeProxy(proxy)) throw invalid("proxy");
            business.setTag("part", proxy);
        }
        NBTTagList pending = pendingDrops(legacy);
        QuantumNodePartMigration.prepareNativeParts(data, pending);
        if (pending.tagCount() > 0) business.setTag("recoveredPartDrops", pending);
        data.setTag("def:6", identity.writeToNBT(new NBTTagCompound()));
        data.setTag("extra:6", business);
        data.setInteger("x", legacy.getInteger("x"));
        data.setInteger("y", legacy.getInteger("y"));
        data.setInteger("z", legacy.getInteger("z"));
        return data;
    }

    private static NBTTagList pendingDrops(NBTTagCompound legacy) {
        if (!legacy.hasKey("recoveredPartDrops")) return new NBTTagList();
        if (!(legacy.getTag("recoveredPartDrops") instanceof NBTTagList pending)
            || pending.tagCount() > 0 && pending.func_150303_d() != 10) throw invalid("recoveredPartDrops");
        for (int i = 0; i < pending.tagCount(); i++) requireStack(pending.getCompoundTagAt(i), "recoveredPartDrops");
        return (NBTTagList) pending.copy();
    }

    static NBTTagCompound requireCompound(NBTTagCompound data, String key) {
        if (!data.hasKey(key, 10)) throw invalid(key);
        return (NBTTagCompound) data.getCompoundTag(key)
            .copy();
    }

    static ItemStack requireStack(NBTTagCompound definition, String key) {
        ItemStack result = ItemStack.loadItemStackFromNBT(definition);
        if (result == null || result.stackSize < 1) throw invalid(key);
        return result;
    }

    private static IllegalArgumentException invalid(String key) {
        return new IllegalArgumentException("Cannot restore legacy data at " + key);
    }

    static void verifyRestoredParts(NBTTagCompound data, CableBusContainer container) {
        for (ForgeDirection side : ForgeDirection.values()) {
            String partKey = "def:" + side.ordinal();
            IPart part = container.getPart(side);
            ItemStack installed = part == null ? null : part.getItemStack(PartItemStack.World);
            verifyStack(data, partKey, installed);
            if (part != null) verifyPartState(data, side, part);
            if (side == ForgeDirection.UNKNOWN) {
                if (!(part instanceof QuantumNodePart)) throw invalid(partKey);
            } else {
                IFacadePart facade = container.getFacadeContainer()
                    .getFacade(side);
                verifyStack(data, "facade:" + side.ordinal(), facade == null ? null : facade.getItemStack());
            }
        }
    }

    private static void verifyPartState(NBTTagCompound data, ForgeDirection side, IPart part) {
        String extra = "extra:" + side.ordinal();
        NBTTagCompound expected = data.getCompoundTag(extra);
        NBTTagCompound restored = new NBTTagCompound();
        part.writeToNBT(restored);
        for (Object key : expected.func_150296_c()) {
            String name = (String) key;
            NBTBase value = expected.getTag(name);
            NBTBase saved = restored.getTag(name);
            if (!value.equals(saved)) throw invalid(extra + "/" + name);
        }
    }

    private static boolean isNativeProxy(NBTTagCompound proxy) {
        return proxy.hasKey("p", 3) && proxy.hasKey("k", 4) && proxy.hasKey("g", 4);
    }

    private static void verifyStack(NBTTagCompound data, String key, ItemStack restored) {
        ItemStack expected = data.hasKey(key) ? requireStack(data.getCompoundTag(key), key) : null;
        if (!ItemStack.areItemStacksEqual(expected, restored)) throw invalid(key);
    }
}
