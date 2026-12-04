// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.BiConsumer;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.register.BlockRegistrar;

import appeng.api.config.Actionable;
import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.parts.IPart;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.tile.networking.TileCableBus;
import appeng.util.item.AEItemStack;

/** Cold Anvil load of the sealed old endpoint, followed by a separate JVM opening the saved result. */
final class LegacyMigrationScenario implements TestScenario {

    static final String MIGRATE = "quantum.native_legacy_migrate";
    static final String REOPEN = "quantum.native_legacy_reopen";
    private static final String JVM_ID = UUID.randomUUID()
        .toString();
    private static final int X = -24, Y = 65, Z = -24, AX = 24, AZ = 24, BX = 8, BZ = -8;
    private static final int STOCK = 37;
    private static final String[] BINDING = { "anchorDim", "anchorX", "anchorY", "anchorZ", "anchorGeneration",
        "lastAppliedMigration", "placerUUID", "placerName" };
    private final boolean reopen;
    private NBTTagCompound expected;
    private TileEntity firstEndpoint;
    private TileEntity rejected;
    private int rejectedMetadata;
    private TileEntity controller;
    private FakePlayer actor;
    private TileCableBus observed;
    private int activeTicks;

    LegacyMigrationScenario(boolean reopen) {
        this.reopen = reopen;
    }

    @Override
    public String id() {
        return reopen ? REOPEN : MIGRATE;
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public boolean preserveFixturesBeforeRun() {
        return true;
    }

    @Override
    public int timeoutTicks() {
        return 900;
    }

    void beginLoad(WorldServer world) {
        firstEndpoint = null;
        rejected = null;
        controller = null;
        actor = null;
        observed = null;
        activeTicks = 0;
        expected = read(saveRoot().resolve("stage5-legacy-source.dat"));
        check(
            world.provider.dimensionId == expected.getCompoundTag("legacy")
                .getInteger("anchorDim"),
            "The persisted source dimension is the actual Testlab dimension");
        for (int[] location : new int[][] { { X, Z }, { BX, BZ }, { AX, AZ } }) {
            check(
                !world.theChunkProviderServer.chunkExists(location[0] >> 4, location[1] >> 4),
                "A fixture chunk was already loaded before the runner acquired its lease");
        }
    }

    void captureLoadedChunk(WorldServer world, int cx, int cz, BiConsumer<String, String> event) {
        if (cx == (X >> 4) && cz == (Z >> 4)) {
            firstEndpoint = world.getTileEntity(X, Y, Z);
            if (reopen) {
                check(
                    QuantumNodePart.centerOf(firstEndpoint) != null && firstEndpoint instanceof TileCableBus,
                    "Second JVM first disk read must already be the AE host");
            } else {
                check(
                    firstEndpoint instanceof TileEntityNetworkQuantumNode
                        && world.getBlock(X, Y, Z) == BlockRegistrar.networkQuantumNode
                        && expected.getCompoundTag("legacy")
                            .equals(snapshot(firstEndpoint)),
                    "First disk read must expose the exact old host before its first migration tick");
            }
            event.accept(
                "stage5_endpoint_disk_load",
                "JVM=" + JVM_ID
                    + "; xyz=-24,65,-24; tile="
                    + firstEndpoint.getClass()
                        .getSimpleName()
                    + "; mode="
                    + expected.getString("mode")
                    + "; sourceHostRun="
                    + expected.getString("sourceRun")
                    + "; worldTick="
                    + world.getTotalWorldTime());
        } else if (cx == (BX >> 4) && cz == (BZ >> 4)) {
            rejected = world.getTileEntity(BX, Y, BZ);
            rejectedMetadata = world.getBlockMetadata(BX, Y, BZ);
            check(rejected instanceof TileEntityNetworkQuantumNode, "Rejected fixture did not load as a legacy tile");
            check(
                expected.getCompoundTag("rejected")
                    .equals(snapshot(rejected)),
                "Rejected fixture does not match the exact source NBT");
        } else if (cx == (AX >> 4) && cz == (AZ >> 4)) {
            controller = world.getTileEntity(AX, Y, AZ);
            check(controller != null, "The original controller did not load from its source chunk");
            event.accept("stage5_anchor_disk_load", "xyz=24,65,24; worldTick=" + world.getTotalWorldTime());
        }
    }

    @Override
    public void start(TestContext ctx) {
        check(firstEndpoint != null && rejected != null && controller != null, "All source chunk hooks must run");
        check(reopen == Files.isRegularFile(savedReceipt()), "Expected migration receipt only in the second JVM");
        if (reopen) {
            NBTTagCompound receipt = read(savedReceipt());
            check(
                !JVM_ID.equals(receipt.getString("jvm")) && !ctx.runId()
                    .equals(receipt.getString("run"))
                    && expected.getString("sourceRun")
                        .equals(receipt.getString("sourceRun")),
                "Paired receipt identity");
            ctx.event(
                "stage5_jvm_pair",
                "migrationJVM=" + receipt
                    .getString("jvm") + "; migrationRun=" + receipt.getString("run") + "; reopenJVM=" + JVM_ID);
        }
        actor = NativeSecurityStationSupport.actor(ctx, "member");
        check(
            actor.getUniqueID()
                .toString()
                .equals(
                    expected.getCompoundTag("legacy")
                        .getString("placerUUID")),
            "The actor must be the original non-OP placer from source");
        NativeSecurityMatrix.assertOrdinaryActors(ctx, "migrated", actor);
    }

    @Override
    public void tick(TestContext ctx) throws IOException {
        WorldServer world = ctx.world();
        NativeSecurityStationSupport.power(controller);
        checkFailurePreserved(world);
        TileEntity current = world.getTileEntity(X, Y, Z);
        if (!(current instanceof TileCableBus host)) {
            check(
                !reopen && current == firstEndpoint,
                "Expected the first-load legacy tile while migration is pending");
            if (ctx.tick() == 200)
                ctx.fail("Natural migration left the exact legacy tile in place through the deadline");
            return;
        }
        if (observed == null) {
            observed = host;
            check(
                reopen == (host == firstEndpoint),
                "Migration replaces exactly once, reopening retains the loaded host");
            assertHost(host);
            ctx.event(
                "stage5_native_host",
                "Same coordinate has one native center, two live-format side definitions and a facade" + "; worldTick="
                    + world.getTotalWorldTime());
        }
        check(host == observed, "The endpoint host changed again after the first observation");
        QuantumNodePart centerPart = QuantumNodePart.centerOf(host);
        IGridNode center = centerPart.quantumNode()
            .getCoreGridNode();
        IGridNode anchor = NativeSecurityStationSupport.node(controller);
        IGridNode storage = host.getPart(ForgeDirection.UP)
            .getGridNode();
        IGridNode iface = host.getPart(ForgeDirection.DOWN)
            .getGridNode();
        if (!networkReady(centerPart, center, anchor, storage, iface)) {
            activeTicks = 0;
            if (ctx.tick() == 700) ctx.fail(
                "Natural recovery deadline: linked=" + centerPart.quantumNode()
                    .isLinked()
                    + "; center="
                    + center
                    + "; anchor="
                    + anchor
                    + "; storage="
                    + storage
                    + "; interface="
                    + iface);
            return;
        }
        if (++activeTicks < 2) return;

        assertHost(host);
        check(
            centerPart.quantumNode()
                .getNativeOwnerID()
                == expected.getCompoundTag("legacy")
                    .getCompoundTag("proxy")
                    .getInteger("p"),
            "Live center native owner equals the saved original placer ID");
        checkChannels(ctx, center, storage, iface);
        assertProxy(ctx, host, center, anchor);
        transfer(world, anchor);
        check(drops(world, X, Z) == 0, "Migration created no nearby loose items");
        if (!reopen) {
            NBTTagCompound receipt = new NBTTagCompound();
            receipt.setString("jvm", JVM_ID);
            receipt.setString("run", ctx.runId());
            receipt.setString("sourceRun", expected.getString("sourceRun"));
            try (var stream = Files.newOutputStream(savedReceipt(), java.nio.file.StandardOpenOption.CREATE_NEW)) {
                CompressedStreamTools.writeCompressed(receipt, stream);
            }
        }
        try {
            world.saveAllChunks(true, null);
        } catch (net.minecraft.world.MinecraftException failure) {
            throw new IllegalStateException("Could not persist the native stage5 world", failure);
        }
        ctx.event(
            "stage5_saved",
            "worldTick=" + world.getTotalWorldTime() + "; run=" + ctx.runId() + "; jvm=" + JVM_ID);
        ctx.pass(
            "Natural migration/reopen retained binding, native AE parts, permissions, channels, stock and rejected tile");
    }

    private void assertHost(TileCableBus host) {
        check(QuantumNodePart.centerOf(host) != null, "Exactly one native quantum center occupies UNKNOWN");
        NBTTagCompound wanted = expected.getCompoundTag("legacy");
        NBTTagCompound oldParts = wanted.getCompoundTag("partContainer");
        NBTTagCompound saved = snapshot(host);
        NBTTagCompound binding = saved.getCompoundTag("extra:6");
        for (String field : BINDING) {
            check(
                wanted.getTag(field)
                    .equals(binding.getTag(field)),
                "Binding field changed: " + field);
        }
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            String part = "def:" + side.ordinal();
            IPart installed = host.getPart(side);
            check(oldParts.hasKey(part) == (installed != null), "Unexpected side layout at " + side);
            if (installed != null) check(
                oldParts.getTag(part)
                    .equals(saved.getTag(part)),
                "Part stack changed at " + side);
            String facade = "facade:" + side.ordinal();
            if (oldParts.hasKey(facade)) check(
                oldParts.getTag(facade)
                    .equals(saved.getTag(facade)),
                "Facade changed at " + side);
            else check(!saved.hasKey(facade), "Unexpected facade at " + side);
        }
        NBTTagCompound restored = saved.getCompoundTag("extra:1");
        NBTTagCompound original = oldParts.getCompoundTag("extra:1");
        check(restored.getInteger("priority") == original.getInteger("priority"), "Storage bus priority changed");
        check("EXTRACTABLE_ONLY".equals(restored.getString("STORAGE_FILTER")), "Storage filter did not normalize");
        check(
            original.getTag("config")
                .equals(restored.getTag("config")),
            "Storage bus typed filter contents changed");
    }

    private boolean networkReady(QuantumNodePart part, IGridNode center, IGridNode anchor, IGridNode storage,
        IGridNode iface) {
        boolean connected = center != null && anchor != null
            && center.getGrid() != null
            && anchor.getGrid() == center.getGrid()
            && part.quantumNode()
                .isLinked()
            && center.isActive()
            && anchor.isActive()
            && storage != null
            && storage.isActive()
            && iface != null
            && iface.isActive()
            && edge(center, storage) != null
            && edge(center, iface) != null;
        if (!connected) return false;
        ISecurityGrid security = anchor.getGrid()
            .getCache(ISecurityGrid.class);
        return security != null && security.hasPermission(actor, SecurityPermissions.BUILD)
            && security.hasPermission(actor, SecurityPermissions.EXTRACT);
    }

    private static IGridConnection edge(IGridNode lhs, IGridNode rhs) {
        for (IGridConnection connection : lhs.getConnections()) {
            if (connection.getOtherSide(lhs) == rhs && rhs.getConnections()
                .contains(connection) && connection.getOtherSide(rhs) == lhs) return connection;
        }
        return null;
    }

    private static void checkChannels(TestContext ctx, IGridNode center, IGridNode storage, IGridNode iface) {
        int bus = edge(center, storage).getUsedChannels();
        int terminal = edge(center, iface).getUsedChannels();
        check(bus > 0 && terminal > 0, "Both same-host parts have reciprocal edges and allocated channels");
        ctx.event("stage5_channels", "UP storage=" + bus + "; DOWN interface=" + terminal);
    }

    private void assertProxy(TestContext ctx, TileCableBus host, IGridNode center, IGridNode anchor) {
        NBTTagCompound saved = snapshot(host);
        NBTTagCompound source = expected.getCompoundTag("legacy")
            .getCompoundTag("proxy");
        NBTTagCompound oldAnchor = expected.getCompoundTag("anchor")
            .getCompoundTag("proxy");
        NBTTagCompound newCenter = saved.getCompoundTag("extra:6")
            .getCompoundTag("part");
        NBTTagCompound newAnchor = snapshot(controller).getCompoundTag("proxy");
        NBTTagCompound newBus = saved.getCompoundTag("extra:1")
            .getCompoundTag("part");
        NBTTagCompound newIface = saved.getCompoundTag("extra:0")
            .getCompoundTag("part");
        for (NBTTagCompound proxy : new NBTTagCompound[] { newCenter, newAnchor, newBus, newIface }) {
            check(proxy.hasKey("p", 3) && proxy.hasKey("k", 4) && proxy.hasKey("g", 4), "Proxy p/k/g NBT types");
        }
        check(
            newCenter.getInteger("p") == source.getInteger("p")
                && newAnchor.getInteger("p") == oldAnchor.getInteger("p"),
            "Both persisted native owner IDs match the source");
        check(
            newCenter.getLong("k") == source.getLong("k") && newAnchor.getLong("k") == oldAnchor.getLong("k"),
            "Both persisted native security keys match the source");
        check(
            newCenter.getLong("g") == newAnchor.getLong("g") && center.getGrid() == anchor.getGrid(),
            "Both proxy storage IDs describe the same actual live grid");
        ctx.event(
            "stage5_proxy",
            "sourceCenter=" + source
                + "; center="
                + newCenter
                + "; sourceAnchor="
                + oldAnchor
                + "; anchor="
                + newAnchor
                + "; UP="
                + newBus
                + "; DOWN="
                + newIface);
    }

    private void transfer(WorldServer world, IGridNode anchor) {
        TileEntity chestTile = world.getTileEntity(X, Y + 1, Z);
        check(chestTile instanceof TileEntityChest, "Original physical storage target is present");
        TileEntityChest chest = (TileEntityChest) chestTile;
        checkStock(chest, STOCK);
        IMEMonitor<IAEItemStack> items = ((IStorageGrid) anchor.getGrid()
            .getCache(IStorageGrid.class)).getItemInventory();
        PlayerSource player = new PlayerSource(actor, null);
        IAEItemStack foreign = AEItemStack.create(new ItemStack(Items.gold_ingot));
        check(
            items.extractItems(foreign, Actionable.SIMULATE, player) == null,
            "Real filter excludes the gold control");
        IAEItemStack requested = AEItemStack.create(new ItemStack(Blocks.stone));
        IAEItemStack extracted = items.extractItems(requested, Actionable.MODULATE, player);
        try {
            check(
                extracted != null && extracted.isSameType(requested) && extracted.getStackSize() == 1,
                "Native AE extraction returns one real item");
            checkStock(chest, STOCK - 1);
        } finally {
            if (extracted != null) check(
                items.injectItems(extracted, Actionable.MODULATE, player) == null,
                "Native AE injection returns extracted physical item");
        }
        checkStock(chest, STOCK);
    }

    private static void checkStock(TileEntityChest chest, int stone) {
        ItemStack matching = chest.getStackInSlot(0);
        ItemStack foreign = chest.getStackInSlot(1);
        check(
            matching != null && matching.getItem() == new ItemStack(Blocks.stone).getItem()
                && matching.stackSize == stone
                && foreign != null
                && foreign.getItem() == Items.gold_ingot
                && foreign.stackSize == 1,
            "Physical chest stock differs: expected stone=" + stone + ", gold=1");
    }

    private void checkFailurePreserved(WorldServer world) {
        check(
            world.getBlock(BX, Y, BZ) == BlockRegistrar.networkQuantumNode && world.getTileEntity(BX, Y, BZ) == rejected
                && !rejected.isInvalid()
                && world.getBlockMetadata(BX, Y, BZ) == rejectedMetadata
                && expected.getCompoundTag("rejected")
                    .equals(snapshot(rejected))
                && drops(world, BX, BZ) == 0,
            "Unrecognized input must retain the same old block and tile, exact typed NBT and zero loose items");
    }

    private static int drops(WorldServer world, int x, int z) {
        return world
            .getEntitiesWithinAABB(
                EntityItem.class,
                AxisAlignedBB.getBoundingBox(x - 1, Y - 1, z - 1, x + 2, Y + 3, z + 2))
            .size();
    }

    private static NBTTagCompound snapshot(TileEntity tile) {
        NBTTagCompound out = new NBTTagCompound();
        tile.writeToNBT(out);
        return out;
    }

    private static Path savedReceipt() {
        return saveRoot().resolve("stage5-migrated-receipt.dat");
    }

    private static Path saveRoot() {
        return DimensionManager.getWorld(0)
            .getSaveHandler()
            .getWorldDirectory()
            .toPath();
    }

    private static NBTTagCompound read(Path source) {
        try (InputStream stream = Files.newInputStream(source)) {
            return CompressedStreamTools.readCompressed(stream);
        } catch (IOException failure) {
            throw new IllegalStateException("Archived fixture or migration receipt missing: " + source, failure);
        }
    }

    private static void check(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException(detail);
    }
}
