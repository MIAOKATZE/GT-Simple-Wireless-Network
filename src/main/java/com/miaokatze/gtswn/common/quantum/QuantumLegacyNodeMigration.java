// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import appeng.api.AEApi;
import appeng.api.config.Settings;
import appeng.api.config.StorageFilter;
import appeng.api.parts.IFacadePart;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartItem;
import appeng.api.parts.PartItemStack;
import appeng.parts.CableBusContainer;
import appeng.tile.networking.TileCableBus;

/** Upgrade a loaded legacy tile only after AE can reconstruct its complete native host. */
public final class QuantumLegacyNodeMigration {

    private static final String[] BINDING_FIELDS = { "anchorDim", "anchorX", "anchorY", "anchorZ", "anchorGeneration",
        "lastAppliedMigration", "placerUUID", "placerName", "color" };

    private static final ThreadLocal<StagedParts> STAGED_PARTS = new ThreadLocal<>();

    private QuantumLegacyNodeMigration() {}

    private static final class ConvertedPart {

        final NBTTagCompound definition;
        final NBTTagCompound state;

        ConvertedPart(NBTTagCompound definition, NBTTagCompound state) {
            this.definition = definition;
            this.state = state;
        }
    }

    private static final class StagedParts {

        final CableBusContainer container;
        final NBTTagCompound original;
        final ConvertedPart[] converted;

        StagedParts(CableBusContainer container, NBTTagCompound original, ConvertedPart[] converted) {
            this.container = container;
            this.original = original;
            this.converted = converted;
        }
    }

    public enum Result {
        INSTALLED,
        RESTORED_LEGACY,
        HOST_CHANGED
    }

    public static Result migrate(TileEntityNetworkQuantumNode source, NBTTagCompound legacy) {
        Block multipart = AEApi.instance()
            .definitions()
            .blocks()
            .multiPart()
            .maybeBlock()
            .get();
        return migrate(source, legacy, multipart, QuantumNodePart.identityStack());
    }

    static Result migrate(TileEntityNetworkQuantumNode source, NBTTagCompound legacy, Block multipart,
        ItemStack identity) {
        World world = source.getWorldObj();
        int x = source.xCoord;
        int y = source.yCoord;
        int z = source.zCoord;
        Block original = world.getBlock(x, y, z);
        int metadata = world.getBlockMetadata(x, y, z);
        TileEntity created = multipart.createTileEntity(world, 0);
        if (!(created instanceof TileCableBus staged)) throw new IllegalStateException("Missing AE cable bus factory");

        // AE loads the center last. Load a detached native host so no part starts ticking or publishes drops.
        NBTTagCompound data = buildNativeData(legacy, identity);
        staged.setWorldObj(null);
        staged.xCoord = x;
        staged.yCoord = y;
        staged.zCoord = z;
        CableBusContainer prepared = staged.getCableBus();
        loadVerifiedParts(data, prepared);
        if (source.isInvalid() || source.getWorldObj() != world
            || !world.blockExists(x, y, z)
            || world.getTileEntity(x, y, z) != source
            || world.getBlock(x, y, z) != original
            || world.getBlockMetadata(x, y, z) != metadata) return Result.HOST_CHANGED;

        NBTTagCompound proxyState = source.snapshotProxyForReplacement();
        class Installation implements QuantumBusReplacement.Placement {

            private TileCableBus placeholder;
            private boolean restored;

            private boolean hasOriginalBlock() {
                return world.blockExists(x, y, z) && world.getBlock(x, y, z) == original
                    && world.getBlockMetadata(x, y, z) == metadata;
            }

            private boolean hasReplacementBlock() {
                return world.blockExists(x, y, z) && world.getBlock(x, y, z) == multipart
                    && world.getBlockMetadata(x, y, z) == 0;
            }

            private boolean hasOriginalTile() {
                return hasOriginalBlock() && source.getWorldObj() == world
                    && !source.isInvalid()
                    && world.getTileEntity(x, y, z) == source;
            }

            @Override
            public boolean install() {
                if (!hasOriginalTile()) return false;
                boolean placed;
                try {
                    placed = source.replaceLegacyBlockForMigration(multipart);
                } finally {
                    // setBlock can fail after the chunk has already installed the empty AE placeholder.
                    if (hasReplacementBlock() && world.getTileEntity(x, y, z) instanceof TileCableBus bus
                        && bus != staged
                        && bus.getCableBus()
                            .isEmpty()
                        && !bus.getCableBus()
                            .isInWorld()) {
                        placeholder = bus;
                    }
                }
                if (!placed || placeholder == null) return false;
                world.setTileEntity(x, y, z, staged);
                return hasReplacementBlock() && world.getTileEntity(x, y, z) == staged && !staged.isInvalid();
            }

            @Override
            public void restore() {
                if (hasOriginalTile()) {
                    restored = true;
                    return;
                }
                if (!hasReplacementBlock()) throw new IllegalStateException("Legacy host changed during installation");
                TileEntity tile = world.getTileEntity(x, y, z);
                if (tile == staged) {
                    // Once AE has activated this host, its container is authoritative and cannot be rolled back as a
                    // copy.
                    if (prepared.isInWorld())
                        throw new IllegalStateException("The replacement AE cable bus is already active");
                    staged.clearContainer();
                } else if (placeholder == null || tile != placeholder
                    || !placeholder.getCableBus()
                        .isEmpty()) {
                            throw new IllegalStateException("AE cable bus ownership changed during installation");
                        }
                if (!world.setBlock(x, y, z, original, metadata, 2) || !hasOriginalBlock())
                    throw new IllegalStateException("Cannot restore legacy quantum node block");
                if (!(world.getTileEntity(x, y, z) instanceof TileEntityNetworkQuantumNode originalTile)
                    || originalTile != source
                        && (originalTile.legacyPartsFrozen() || originalTile.hasAnchor() || originalTile.hasParts()))
                    throw new IllegalStateException("Legacy host ownership changed during restoration");
                if (source.isInvalid()) source.validate();
                source.restoreProxyAfterReplacement(proxyState);
                // Vanilla invalidation leaves the old ticking entry until the next entity update.
                world.loadedTileEntityList.remove(source);
                world.setTileEntity(x, y, z, source);
                if (!hasOriginalTile()) throw new IllegalStateException("Cannot restore legacy quantum node tile");
                restored = true;
            }
        }
        Installation installation = new Installation();
        RuntimeException installFailure = null;
        boolean installed = false;
        try {
            installed = QuantumBusReplacement.installPrepared(installation);
        } catch (RuntimeException e) {
            if (!installation.restored || e.getSuppressed().length != 0) throw e;
            installFailure = e;
        }
        if (!installed) {
            if (!installation.restored || !installation.hasOriginalTile()) {
                if (installFailure != null) throw installFailure;
                throw new IllegalStateException("Could not verify the restored legacy quantum node");
            }
            source.restoreVerifiedLegacyParts(
                prepared,
                data.getCompoundTag("extra:6")
                    .getTagList("recoveredPartDrops", 10));
            GTSimpleWirelessNetwork.LOG.warn(
                "Restored legacy quantum node after AE cable bus installation failed in dimension {} at {},{},{}",
                world.provider.dimensionId,
                x,
                y,
                z,
                installFailure);
            return Result.RESTORED_LEGACY;
        }
        try {
            staged.markForSave();
            staged.markForUpdate();
            staged.notifyNeighbors();
        } catch (RuntimeException failure) {
            GTSimpleWirelessNetwork.LOG
                .warn("Installed migrated quantum node at {},{},{} but update failed", x, y, z, failure);
        }
        return Result.INSTALLED;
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

    static void loadVerifiedParts(NBTTagCompound data, CableBusContainer container) {
        StagedParts previous = STAGED_PARTS.get();
        ConvertedPart[] converted = new ConvertedPart[ForgeDirection.values().length];
        STAGED_PARTS.set(new StagedParts(container, data, converted));
        try {
            // AE gives deprecated parts permission to mutate their input. Keep the verification input intact.
            container.readFromNBT((NBTTagCompound) data.copy());
        } finally {
            if (previous == null) STAGED_PARTS.remove();
            else STAGED_PARTS.set(previous);
        }
        verifyRestoredParts(data, container, converted);
    }

    /** Records the exact definition and state that AE is about to install on the staged face. */
    public static void recordNativeConversion(CableBusContainer container, ForgeDirection side,
        NBTTagCompound definition, NBTTagCompound state) {
        StagedParts staging = STAGED_PARTS.get();
        if (staging == null || staging.container != container) return;
        String partKey = "def:" + side.ordinal();
        String stateKey = "extra:" + side.ordinal();
        if (side == ForgeDirection.UNKNOWN || definition == null || staging.converted[side.ordinal()] != null)
            throw invalid(partKey);

        ItemStack original = requireStack(staging.original.getCompoundTag(partKey), partKey);
        ItemStack replacement = requireStack(definition, partKey);
        if (!(replacement.getItem() instanceof IPartItem) || replacement.stackSize != original.stackSize
            || !ItemStack.areItemStackTagsEqual(original, replacement)) throw invalid(partKey);
        if (state == null) throw invalid(stateKey);

        NBTTagCompound oldState = staging.original.getCompoundTag(stateKey);
        verifyConvertedStructuredState(oldState, state, stateKey);
        staging.converted[side.ordinal()] = new ConvertedPart(
            (NBTTagCompound) definition.copy(),
            (NBTTagCompound) state.copy());
    }

    private static void verifyConvertedStructuredState(NBTTagCompound before, NBTTagCompound after, String path) {
        // Proxy compounds, filters and inventories must cross the conversion without a data or type change.
        for (Object key : before.func_150296_c()) {
            String name = (String) key;
            NBTBase value = before.getTag(name);
            if ((value.getId() >= 7 && value.getId() != 8) || "part".equals(name)
                || "outer".equals(name)
                || "proxy".equals(name)
                || "priority".equals(name)
                || Settings.STORAGE_FILTER.name()
                    .equals(name)) {
                if (!value.equals(after.getTag(name))) throw invalid(path + "/" + name);
            }
        }
        for (Object key : after.func_150296_c()) {
            String name = (String) key;
            NBTBase value = after.getTag(name);
            if (value.getId() >= 7 && value.getId() != 8 && !before.hasKey(name)) throw invalid(path + "/" + name);
        }
    }

    static void verifyRestoredParts(NBTTagCompound data, CableBusContainer container) {
        verifyRestoredParts(data, container, null);
    }

    private static void verifyRestoredParts(NBTTagCompound data, CableBusContainer container,
        ConvertedPart[] converted) {
        for (ForgeDirection side : ForgeDirection.values()) {
            String partKey = "def:" + side.ordinal();
            IPart part = container.getPart(side);
            ItemStack installed = part == null ? null : part.getItemStack(PartItemStack.World);
            String stateKey = "extra:" + side.ordinal();
            ConvertedPart conversion = converted == null ? null : converted[side.ordinal()];
            if (conversion == null) {
                verifyStack(data, partKey, installed);
            } else if (!ItemStack.areItemStacksEqual(requireStack(conversion.definition, partKey), installed)) {
                throw invalid(partKey);
            }
            if (part != null) {
                NBTTagCompound state = conversion == null ? data.getCompoundTag(stateKey) : conversion.state;
                verifyPartState(state, stateKey, part);
            }
            if (side == ForgeDirection.UNKNOWN) {
                if (!(part instanceof QuantumNodePart)) throw invalid(partKey);
            } else {
                IFacadePart facade = container.getFacadeContainer()
                    .getFacade(side);
                verifyStack(data, "facade:" + side.ordinal(), facade == null ? null : facade.getItemStack());
            }
        }
    }

    private static void verifyPartState(NBTTagCompound expected, String extra, IPart part) {
        NBTTagCompound restored = new NBTTagCompound();
        part.writeToNBT(restored);
        for (Object key : expected.func_150296_c()) {
            String name = (String) key;
            NBTBase value = expected.getTag(name);
            NBTBase saved = restored.getTag(name);
            if (!value.equals(saved) && !isStorageFilterAlias(name, value, saved)) throw invalid(extra + "/" + name);
        }
    }

    private static boolean isStorageFilterAlias(String field, NBTBase before, NBTBase after) {
        return Settings.STORAGE_FILTER.name()
            .equals(field) && before instanceof NBTTagString oldValue
            && "EXTACTABLE_ONLY".equals(oldValue.func_150285_a_())
            && after instanceof NBTTagString newValue
            && StorageFilter.EXTRACTABLE_ONLY.name()
                .equals(newValue.func_150285_a_());
    }

    private static boolean isNativeProxy(NBTTagCompound proxy) {
        return proxy.hasKey("p", 3) && proxy.hasKey("k", 4) && proxy.hasKey("g", 4);
    }

    private static void verifyStack(NBTTagCompound data, String key, ItemStack restored) {
        ItemStack expected = data.hasKey(key) ? requireStack(data.getCompoundTag(key), key) : null;
        if (!ItemStack.areItemStacksEqual(expected, restored)) throw invalid(key);
    }
}
