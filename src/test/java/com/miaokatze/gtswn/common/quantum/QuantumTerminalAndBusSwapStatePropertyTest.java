// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.STORAGE_BUS;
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
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.FixtureWorld;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.Grid;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.mixins.ae2.TileCableBusAccessor;

import appeng.parts.CableBusContainer;
import appeng.tile.networking.TileCableBus;

/**
 * Terminal integrity across denied actions, load transitions and bus replacement failures.
 */
public class QuantumTerminalAndBusSwapStatePropertyTest {

    private static final ItemNetworkQuantumTerminal TERMINAL_ITEM = new ItemNetworkQuantumTerminal();
    private static final Item NON_TERMINAL_ITEM = new Item();

    // -------------------------------------------------------------------------
    // Invariant 1 (1387037, 3469ae1): Terminal denied actions never corrupt NBT
    // -------------------------------------------------------------------------

    @Property(tries = 200)
    void deniedTerminalActionsAndInvalidGuardsNeverCorruptStackNbt(@ForAll boolean bound, @ForAll boolean remoteWorld,
        @ForAll boolean nonTerminal, @ForAll @IntRange(min = -8, max = 8) int dim,
        @ForAll @IntRange(min = -256, max = 256) int x, @ForAll @IntRange(min = 1, max = 240) int y,
        @ForAll @IntRange(min = -256, max = 256) int z, @ForAll @IntRange(min = 0, max = 1000) int customTagValue)
        throws Exception {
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
        @ForAll @IntRange(min = -64, max = 64) int ctrlX, @ForAll @IntRange(min = 0, max = 500) int externalTag,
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
            assertEquals(QuantumTerminalSyncEpoch.current(), tag.getLong(ItemNetworkQuantumTerminal.NBT_SYNC_EPOCH));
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
    // Bus replacement must restore the complete original payload when installation fails.

    @Property(tries = 200)
    void busReplacementRollbackRestoresHostAndByteIdenticalContainerNbt(@ForAll ForgeDirection rawSide,
        @ForAll @IntRange(min = -100, max = 100) int priority, @ForAll @IntRange(min = 0, max = 3) int faultMode)
        throws Exception {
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
            assertThrows(IllegalStateException.class, () -> QuantumBusReplacement.replace(original, target, placement));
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
