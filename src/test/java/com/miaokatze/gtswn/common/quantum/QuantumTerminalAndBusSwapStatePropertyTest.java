// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.DEPRECATED_BUS;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.RECOVERED;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.STORAGE_BUS;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.binding;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.installWorld;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.legacyInstallData;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.proxyIdentity;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.registerFixtureItems;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.save;
import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.allocate;
import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.component;
import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.controller;
import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.field;
import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.world;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.FixtureBus;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.InstallWorld;
import com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.StorageBusConfigPart;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.FixtureWorld;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.Grid;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.mixins.ae2.TileCableBusAccessor;

import appeng.api.config.Settings;
import appeng.api.config.StorageFilter;
import appeng.parts.CableBusContainer;
import appeng.tile.networking.TileCableBus;

/**
 * P5 property-based invariants for quantum terminal upgrade/binding/denied-action NBT integrity,
 * deprecated side-part conversion verification, and bus-swap / legacy migration rollback to
 * byte-identical original host NBT on mid-stage faults (1..3) or concurrent host mutation.
 *
 * Anchored to historical commits: 6c69230, 3469ae1, 1387037.
 */
public class QuantumTerminalAndBusSwapStatePropertyTest {

    private static final ItemNetworkQuantumTerminal TERMINAL_ITEM = new ItemNetworkQuantumTerminal();
    private static final Item NON_TERMINAL_ITEM = new Item();

    // -------------------------------------------------------------------------
    // Invariant 1 (1387037, 3469ae1): Terminal denied actions never corrupt NBT
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void deniedTerminalActionsAndInvalidGuardsNeverCorruptStackNbt(
        @ForAll boolean bound,
        @ForAll boolean remoteWorld,
        @ForAll boolean nonTerminal,
        @ForAll @IntRange(min = -8, max = 8) int dim,
        @ForAll @IntRange(min = -256, max = 256) int x,
        @ForAll @IntRange(min = 1, max = 240) int y,
        @ForAll @IntRange(min = -256, max = 256) int z,
        @ForAll @IntRange(min = 0, max = 1000) int customTagValue) throws Exception {
        boolean previousSafety = Config.quantumSafetyEnabled;
        Config.quantumSafetyEnabled = true;
        QuantumConnectionSecurity.clearConnections();
        try {
            FixtureWorld world = world();
            world.provider.dimensionId = 37401;
            world.isRemote = remoteWorld;

            TerminalTestPlayer player = testPlayer(world);
            ItemStack stack = new ItemStack(nonTerminal ? NON_TERMINAL_ITEM : TERMINAL_ITEM, 1, 0);
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("CustomExternalMarker", customTagValue);
            tag.setString("CustomExternalName", "kept-" + customTagValue);
            if (bound) {
                tag.setByte(ItemNetworkQuantumTerminal.NBT_BOUND, (byte) 1);
                tag.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM, dim);
                tag.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_X, x);
                tag.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Y, y);
                tag.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Z, z);
                tag.setString(ItemNetworkQuantumTerminal.NBT_ANCHOR_GENERATION, "gen-" + customTagValue);
                tag.setByte(ItemNetworkQuantumTerminal.NBT_ANCHOR_SCHEMA, ItemNetworkQuantumTerminal.ANCHOR_SCHEMA);
                tag.setLong(ItemNetworkQuantumTerminal.NBT_SYNC_EPOCH, QuantumTerminalSyncEpoch.current());
            }
            stack.setTagCompound(tag);
            NBTTagCompound snapshotBefore = (NBTTagCompound) tag.copy();

            // Remote world, non-terminal item, or unloaded anchor world must deny and never corrupt NBT.
            if (remoteWorld || nonTerminal) {
                QuantumTerminalAccess.upgradeLoadedItem(player, stack);
                assertFalse(QuantumTerminalAccess.validate(player, stack));
                assertFalse(QuantumTerminalAccess.canManage(player, stack));
                assertFalse(QuantumTerminalAccess.canAccessAnchor(player, stack, world, x, y, z));
                assertFalse(QuantumTerminalAccess.canManageAnchor(player, stack, world, x, y, z));
                assertFalse(QuantumTerminalAccess.canManageNativeAnchor(player, stack, world, x, y, z));
                assertFalse(QuantumTerminalAccess.canRecoverController(player, stack, world, x, y, z));
            } else {
                // Anchor dim is not registered in DimensionManager -> bound actions must deny cleanly.
                if (bound) {
                    assertFalse(QuantumTerminalAccess.validate(player, stack));
                    assertFalse(QuantumTerminalAccess.canManage(player, stack));
                }
                assertFalse(QuantumTerminalAccess.canManageNativeAnchor(player, stack, world, x, y, z));
                assertFalse(QuantumTerminalAccess.canRecoverController(player, stack, world, x, y, z));
            }

            // Applying a denied terminal to a quantum node must never overwrite the node's anchor.
            TileEntityNetworkQuantumNode node = new TileEntityNetworkQuantumNode();
            if (remoteWorld || nonTerminal || bound) {
                ItemNetworkQuantumTerminal.applyAnchorToNode(stack, node, player);
                assertFalse(node.hasAnchor(), "denied terminal must never bind a quantum node");
            }

            // External NBT keys and denied stack NBT must remain completely uncorrupted.
            NBTTagCompound after = stack.getTagCompound();
            assertEquals(customTagValue, after.getInteger("CustomExternalMarker"));
            assertEquals("kept-" + customTagValue, after.getString("CustomExternalName"));
            if (remoteWorld || nonTerminal) {
                assertEquals(
                    snapshotBefore,
                    after,
                    "denied remote/non-terminal action must leave stack NBT byte-identical");
            } else if (!bound) {
                assertFalse(
                    ItemNetworkQuantumTerminal.isBound(stack),
                    "unbound terminal must stay unbound after denied server-side checks");
                assertFalse(after.hasKey(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM));
                assertFalse(after.hasKey(ItemNetworkQuantumTerminal.NBT_ANCHOR_X));
                assertFalse(after.hasKey(ItemNetworkQuantumTerminal.NBT_ANCHOR_Y));
                assertFalse(after.hasKey(ItemNetworkQuantumTerminal.NBT_ANCHOR_Z));
                assertFalse(after.hasKey(ItemNetworkQuantumTerminal.NBT_ANCHOR_GENERATION));
            } else {
                assertEquals(dim, after.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM));
                assertEquals(x, after.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_X));
                assertEquals(y, after.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Y));
                assertEquals(z, after.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Z));
                assertEquals(
                    "gen-" + customTagValue,
                    after.getString(ItemNetworkQuantumTerminal.NBT_ANCHOR_GENERATION));
            }
            QuantumTerminalAccess.clearPendingUpgrade(stack);
        } finally {
            QuantumConnectionSecurity.clearConnections();
            Config.quantumSafetyEnabled = previousSafety;
        }
    }

    // -------------------------------------------------------------------------
    // Invariant 2 (1387037, 3469ae1): Terminal upgrade state machine converges
    // cleanly across unloaded -> loaded dimension transitions & preserves external NBT
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    @SuppressWarnings("unchecked")
    void terminalUpgradeDefersWhileUnloadedThenConvergesIdempotentlyOnLoad(
        @ForAll @IntRange(min = -64, max = 64) int ctrlX,
        @ForAll @IntRange(min = 0, max = 500) int externalTag,
        @ForAll boolean staleSchema) throws Exception {
        int dim = 37402;
        Map<Integer, WorldServer> worlds = (Map<Integer, WorldServer>) field(DimensionManager.class, "worlds")
            .get(null);
        WorldServer previousWorld = worlds.remove(dim);
        ItemStack stack = new ItemStack(TERMINAL_ITEM, 1, 0);
        try {
            FixtureWorld anchorWorld = world();
            anchorWorld.provider.dimensionId = dim;
            Grid grid = new Grid();
            controller(anchorWorld, ctrlX, grid);
            String generation = QuantumControllerRegistry.get(anchorWorld)
                .canonicalAnchor(QuantumControllerRegistry.pack(ctrlX, 64, 0)).generation;
            QuantumNetworkSecurityRegistry.get(anchorWorld)
                .setSafety(anchorWorld, component(anchorWorld, ctrlX), false);

            FixtureWorld playerWorld = world();
            playerWorld.provider.dimensionId = 37403;
            TerminalTestPlayer player = testPlayer(playerWorld);

            NBTTagCompound tag = new NBTTagCompound();
            tag.setByte(ItemNetworkQuantumTerminal.NBT_BOUND, (byte) 1);
            tag.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM, dim);
            tag.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_X, ctrlX);
            tag.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Y, 64);
            tag.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Z, 0);
            tag.setString(ItemNetworkQuantumTerminal.NBT_ANCHOR_GENERATION, generation);
            tag.setByte(
                ItemNetworkQuantumTerminal.NBT_ANCHOR_SCHEMA,
                staleSchema ? (byte) 1 : ItemNetworkQuantumTerminal.ANCHOR_SCHEMA);
            tag.setLong(ItemNetworkQuantumTerminal.NBT_SYNC_EPOCH, QuantumTerminalSyncEpoch.current() - 1L);
            tag.setInteger("ExternalTag", externalTag);
            stack.setTagCompound(tag);

            // Step 1: Anchor dimension is unloaded -> upgrade defers without corrupting anchor or external NBT.
            QuantumTerminalAccess.upgradeLoadedItem(player, stack);
            assertEquals(dim, tag.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM));
            assertEquals(ctrlX, tag.getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_X));
            assertEquals(externalTag, tag.getInteger("ExternalTag"));

            // Step 2: Anchor dimension loads -> upgrade converges to ANCHOR_SCHEMA and current sync epoch.
            worlds.put(dim, anchorWorld);
            QuantumTerminalAccess.upgradeLoadedItem(player, stack);
            assertEquals(
                ItemNetworkQuantumTerminal.ANCHOR_SCHEMA,
                tag.getByte(ItemNetworkQuantumTerminal.NBT_ANCHOR_SCHEMA));
            assertEquals(
                QuantumTerminalSyncEpoch.current(),
                tag.getLong(ItemNetworkQuantumTerminal.NBT_SYNC_EPOCH));
            assertEquals(externalTag, tag.getInteger("ExternalTag"));

            // Step 3: Idempotency — re-running upgrade leaves NBT byte-identical.
            NBTTagCompound converged = (NBTTagCompound) tag.copy();
            QuantumTerminalAccess.upgradeLoadedItem(player, stack);
            assertEquals(converged, stack.getTagCompound(), "converged terminal upgrade must be idempotent");
        } finally {
            QuantumTerminalAccess.clearPendingUpgrade(stack);
            if (previousWorld == null) worlds.remove(dim);
            else worlds.put(dim, previousWorld);
        }
    }

    // -------------------------------------------------------------------------
    // Invariant 3 (6c69230): Deprecated part conversion succeeds cleanly or rejects
    // with byte-identical original legacy NBT
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void deprecatedPartConversionVerifiesStructuredStateAndPreservesOriginalNbtOnRejection(
        @ForAll ForgeDirection rawSide,
        @ForAll @IntRange(min = 0, max = 5) int conversionMode,
        @ForAll @IntRange(min = -500, max = 500) int legacyPriority,
        @ForAll StorageFilter filter,
        @ForAll @IntRange(min = 1, max = 999) int playerId,
        @ForAll @IntRange(min = 1, max = 99999) long securityKey) throws Exception {
        registerFixtureItems();
        ForgeDirection side = rawSide == ForgeDirection.UNKNOWN ? ForgeDirection.EAST : rawSide;
        String defKey = "def:" + side.ordinal();
        String stateKey = "extra:" + side.ordinal();

        NBTTagCompound previousState = new NBTTagCompound();
        if (conversionMode != 0) {
            previousState.setTag("part", proxyIdentity(playerId, securityKey, securityKey + 7L));
        }
        previousState.setInteger("legacyPriority", legacyPriority);
        previousState.setString(Settings.STORAGE_FILTER.name(), filter.name());

        NBTTagCompound partContainer = new NBTTagCompound();
        partContainer.setTag(defKey, new ItemStack(DEPRECATED_BUS, 1, conversionMode).writeToNBT(new NBTTagCompound()));
        partContainer.setTag(stateKey, previousState);

        NBTTagCompound legacy = binding();
        legacy.setTag("partContainer", partContainer);
        NBTTagCompound unchanged = (NBTTagCompound) legacy.copy();

        NBTTagCompound prepared = QuantumLegacyNodeMigration
            .buildNativeData(legacy, new ItemStack(QuantumNativePartFixtures.item));
        FixtureBus bus = new FixtureBus();
        DEPRECATED_BUS.reading = bus;
        DEPRECATED_BUS.side = side;
        try {
            if (conversionMode == 0) {
                QuantumLegacyNodeMigration.loadVerifiedParts(prepared, bus.getCableBus());
                assertTrue(
                    bus.getPart(side) instanceof StorageBusConfigPart,
                    "valid deprecated part must convert to StorageBusConfigPart");
                NBTTagCompound savedBus = save(bus);
                NBTTagCompound savedState = savedBus.getCompoundTag(stateKey);
                assertEquals(legacyPriority, savedState.getInteger("priority"));
                assertEquals(filter.name(), savedState.getString(Settings.STORAGE_FILTER.name()));
            } else {
                assertThrows(
                    IllegalArgumentException.class,
                    () -> QuantumLegacyNodeMigration.loadVerifiedParts(prepared, bus.getCableBus()),
                    "invalid deprecated conversion mode " + conversionMode + " must be rejected");
            }
            assertEquals(
                unchanged,
                legacy,
                "original legacy host NBT must remain byte-identical regardless of conversion outcome");
        } finally {
            DEPRECATED_BUS.reading = null;
            DEPRECATED_BUS.side = ForgeDirection.EAST;
        }
    }

    // -------------------------------------------------------------------------
    // Invariant 4 (6c69230): Mid-stage installation faults (1..3) and concurrent
    // host mutation roll back to byte-identical original host NBT
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void legacyMigrationFaultsAndConcurrentMutationRollBackToByteIdenticalHostNbt(
        @ForAll @IntRange(min = 1, max = 5) int scenario,
        @ForAll ForgeDirection rawSide,
        @ForAll @IntRange(min = -200, max = 200) int priority,
        @ForAll @IntRange(min = 0, max = 15) int metadata) throws Exception {
        registerFixtureItems();
        ForgeDirection side = rawSide == ForgeDirection.UNKNOWN ? ForgeDirection.EAST : rawSide;
        InstallWorld world = installWorld();
        world.metadata = metadata;

        boolean unverifiablePart = (scenario == 5);
        boolean concurrentMutation = (scenario == 4);
        NBTTagCompound saved = legacyInstallData(unverifiablePart ? RECOVERED : STORAGE_BUS, side, priority);
        NBTTagCompound unchanged = (NBTTagCompound) saved.copy();
        TileEntityNetworkQuantumNode source = world.legacy(saved);

        if (scenario >= 1 && scenario <= 3) {
            world.fault = scenario;
            assertEquals(
                QuantumLegacyNodeMigration.Result.RESTORED_LEGACY,
                QuantumLegacyNodeMigration
                    .migrate(source, saved, world.multipart, new ItemStack(QuantumNativePartFixtures.item)),
                "mid-stage fault " + scenario + " must roll back to RESTORED_LEGACY");
            assertSame(world.original, world.block);
            assertSame(source, world.tile);
            assertFalse(source.isInvalid());
            assertEquals(
                1L,
                world.loadedTileEntityList.stream()
                    .filter(tile -> tile == source)
                    .count());
            assertEquals(metadata, world.metadata);
            assertFalse(
                source.getPartContainer()
                    .isInWorld());
            assertTrue(source.getPart(side) instanceof StorageBusConfigPart);
            assertSame(source.getPartContainer(), world.preparedOwner);
            assertTrue(
                world.prepared.getCableBus()
                    .isEmpty());
        } else if (concurrentMutation) {
            TileEntity alternate = new TileEntityNetworkQuantumNode();
            world.prepared.changed = () -> world.tile = alternate;
            assertEquals(
                QuantumLegacyNodeMigration.Result.HOST_CHANGED,
                QuantumLegacyNodeMigration
                    .migrate(source, saved, world.multipart, new ItemStack(QuantumNativePartFixtures.item)),
                "concurrent host mutation must abort with HOST_CHANGED");
            assertSame(world.original, world.block);
            assertSame(alternate, world.tile);
            assertEquals(metadata, world.metadata);
            assertEquals(0, world.blockWrites);
            assertEquals(0, world.tileWrites);
            assertFalse(source.hasParts());
        } else {
            assertThrows(
                IllegalArgumentException.class,
                () -> QuantumLegacyNodeMigration
                    .migrate(source, saved, world.multipart, new ItemStack(QuantumNativePartFixtures.item)),
                "unverifiable side part must abort before any world mutation");
            assertSame(world.original, world.block);
            assertSame(source, world.tile);
            assertEquals(metadata, world.metadata);
            assertEquals(0, world.blockWrites);
            assertEquals(0, world.tileWrites);
            assertFalse(source.hasParts());
        }
        assertEquals(unchanged, saved, "source legacy NBT must remain byte-identical after any fault or abort");
    }

    // -------------------------------------------------------------------------
    // Invariant 5 (6c69230): QuantumBusReplacement.installPrepared and replace()
    // rollback guarantees byte-identical bus container NBT
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void busReplacementRollbackRestoresHostAndByteIdenticalContainerNbt(
        @ForAll ForgeDirection rawSide,
        @ForAll @IntRange(min = -100, max = 100) int priority,
        @ForAll @IntRange(min = 0, max = 3) int faultMode) throws Exception {
        registerFixtureItems();
        ForgeDirection side = rawSide == ForgeDirection.UNKNOWN ? ForgeDirection.EAST : rawSide;

        AccessibleBus original = new AccessibleBus();
        assertEquals(side, original.addPart(new ItemStack(STORAGE_BUS), side, null));
        NBTTagCompound sideCfg = new NBTTagCompound();
        sideCfg.setInteger("priority", priority);
        original.getPart(side)
            .readFromNBT(sideCfg);
        NBTTagCompound beforeNbt = save(original);
        CableBusContainer originalContainer = original.getCableBus();

        TileEntityNetworkQuantumNode target = new TileEntityNetworkQuantumNode();
        int[] restores = { 0 };
        QuantumBusReplacement.Placement placement = new QuantumBusReplacement.Placement() {

            @Override
            public boolean install() {
                if (faultMode == 0) return true;
                if (faultMode == 1) return false;
                throw new IllegalStateException("Injected bus swap fault " + faultMode);
            }

            @Override
            public void restore() {
                restores[0]++;
                if (faultMode == 3) throw new IllegalStateException("Injected rollback fault");
            }
        };

        if (faultMode == 0) {
            assertTrue(QuantumBusReplacement.replace(original, target, placement));
            assertEquals(0, restores[0], "committed bus swap must not invoke restore");
            assertSame(originalContainer, target.getPartContainer());
        } else if (faultMode == 1) {
            assertFalse(QuantumBusReplacement.replace(original, target, placement));
            assertEquals(1, restores[0], "uncommitted bus swap must invoke restore exactly once");
            assertSame(originalContainer, original.getCableBus());
            assertEquals(
                beforeNbt,
                save(original),
                "rolled-back bus container NBT must be byte-identical to pre-swap NBT");
        } else {
            assertThrows(
                IllegalStateException.class,
                () -> QuantumBusReplacement.replace(original, target, placement));
            assertEquals(1, restores[0], "throwing bus swap must invoke restore exactly once");
            assertSame(originalContainer, original.getCableBus());
            assertEquals(
                beforeNbt,
                save(original),
                "exception-rolled-back bus container NBT must be byte-identical to pre-swap NBT");
        }
    }

    private static final class AccessibleBus extends TileCableBus implements TileCableBusAccessor {

        @Override
        public void markForSave() {}

        @Override
        public void markForUpdate() {}

        @Override
        public void gtswn$setCableBus(CableBusContainer container) {
            try {
                field(TileCableBus.class, "cb").set(this, container);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }
    }

    private static final class TerminalTestPlayer extends EntityPlayerMP {

        UUID id;

        private TerminalTestPlayer() {
            super(null, null, null, null);
        }

        @Override
        public UUID getUniqueID() {
            return id;
        }

        @Override
        public String getCommandSenderName() {
            return "prop-tester";
        }
    }

    private static TerminalTestPlayer testPlayer(FixtureWorld world) throws Exception {
        TerminalTestPlayer player = (TerminalTestPlayer) allocate(TerminalTestPlayer.class);
        player.id = UUID.randomUUID();
        player.inventory = new InventoryPlayer(player);
        player.worldObj = world;
        return player;
    }
}
