// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.Explosion;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerEventHandler;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.register.BlockRegistrar;

import appeng.api.AEApi;
import appeng.api.definitions.IBlocks;
import appeng.api.definitions.IParts;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.util.AEColor;
import appeng.parts.networking.PartQuartzFiber;
import appeng.tile.AEBaseTile;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;

/** Checks both Forge's coordinate resistance and Minecraft's resulting block and item changes. */
final class NativeQuantumBlastResistanceScenario implements TestScenario {

    static final String ID = "quantum.native_blast_resistance";

    private static final int LEGACY_X = -16, QUANTUM_X = 0, ORDINARY_X = 16, Y = 96, Z = 8, ANCHOR_Z = 24;
    private static final int[] BLAST_X = { LEGACY_X, QUANTUM_X, ORDINARY_X };
    private static final ForgeDirection FIBER_SIDE = ForgeDirection.EAST;
    private static final ForgeDirection ENDPOINT_SIDE = ForgeDirection.UP;
    private static final float STRENGTH = 4.0F;
    // At this strength even a ray through air cannot travel eight blocks.
    private static final int CLEARANCE = 8;

    private final List<EntityItem> spawnedDrops = new ArrayList<>();
    private boolean ownsFixtures;
    private FakePlayer owner;
    private TileEntity anchor;
    private TileEntityNetworkQuantumNode node;
    private Block multipart;
    private TileCableBus host;
    private IPart center, fiber, endpoint;
    private IGridConnection originalEdge;
    private float ordinaryResistance;
    private ItemStack fiberStack;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Native explosions preserve the bound quantum host and active terminal while ordinary AE parts drop";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public void start(TestContext ctx) {
        WorldServer world = ctx.world();
        TestWorldFixtures.requireTestWorld(world);
        TestWorldFixtures.require(ctx, world.playerEntities.isEmpty(), "The blast probe requires an empty test world");
        for (int x : BLAST_X) requireClearVolume(ctx, x);
        TestWorldFixtures.require(
            ctx,
            isEmpty(world, QUANTUM_X, Y, ANCHOR_Z) && isEmpty(world, QUANTUM_X + 1, Y, ANCHOR_Z),
            "Both remote anchor fixture positions are empty");
        ownsFixtures = true;
        owner = NativeSecurityStationSupport.actor(ctx, "owner");
        IBlocks blocks = AEApi.instance()
            .definitions()
            .blocks();
        multipart = blocks.multiPart()
            .maybeBlock()
            .get();
        anchor = TestWorldFixtures.aeOwnedBlock(
            world,
            QUANTUM_X,
            Y,
            ANCHOR_Z,
            blocks.controller()
                .maybeStack(1)
                .get(),
            owner);
        TestWorldFixtures.aeOwnedBlock(
            world,
            QUANTUM_X + 1,
            Y,
            ANCHOR_Z,
            blocks.energyCellCreative()
                .maybeStack(1)
                .get(),
            owner);
        ctx.event("blast_endpoint", "waiting for the isolated controller to become powered");
    }

    @Override
    public void tick(TestContext ctx) {
        if (node == null) {
            if (ItemNetworkQuantumTerminal.isControllerActive((TileController) anchor)) installBoundHost(ctx);
            return;
        }
        if (originalEdge == null) {
            IGridNode endpointNode = endpoint.getGridNode();
            if (!node.isLinked() || endpointNode == null || !endpointNode.isActive()) return;
            originalEdge = edge(node.getCoreGridNode(), endpointNode);
            if (originalEdge == null) return;
            resolveBlasts(ctx);
            return;
        }
        TestWorldFixtures
            .require(ctx, endpointRetained(), "The same native terminal edge and active channel survive a server tick");
        removeCenterAndResolve(ctx);
    }

    private void installBoundHost(TestContext ctx) {
        WorldServer world = ctx.world();
        ItemStack terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        ((ItemNetworkQuantumTerminal) terminal.getItem())
            .onItemUseFirst(terminal, owner, world, QUANTUM_X, Y, ANCHOR_Z, 1, .5F, .5F, .5F);
        TestWorldFixtures
            .require(ctx, ItemNetworkQuantumTerminal.isBound(terminal), "The terminal bound the powered anchor");

        node = TestWorldFixtures.placeQuantumNode(world, QUANTUM_X, Y, Z);
        ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, node, owner);
        host = (TileCableBus) world.getTileEntity(QUANTUM_X, Y, Z);
        center = host.getPart(ForgeDirection.UNKNOWN);
        TestWorldFixtures.require(
            ctx,
            node.hasAnchor() && center instanceof QuantumNodePart,
            "The native center is bound to the anchor");
        IParts parts = AEApi.instance()
            .definitions()
            .parts();
        fiberStack = parts.quartzFiber()
            .maybeStack(1)
            .get();
        TestWorldFixtures.require(
            ctx,
            host.addPart(fiberStack.copy(), FIBER_SIDE, owner) == FIBER_SIDE
                && host.getPart(FIBER_SIDE) instanceof PartQuartzFiber,
            "The quantum host has a native Quartz Fiber attachment");
        fiber = host.getPart(FIBER_SIDE);
        TestWorldFixtures.require(
            ctx,
            host.addPart(
                parts.terminal()
                    .maybeStack(1)
                    .get(),
                ENDPOINT_SIDE,
                owner) == ENDPOINT_SIDE,
            "The quantum host has a native ME Terminal endpoint");
        endpoint = host.getPart(ENDPOINT_SIDE);
        ctx.event("blast_endpoint", "waiting for the bound center and ME Terminal to become active");
    }

    private void resolveBlasts(TestContext ctx) {
        WorldServer world = ctx.world();
        ctx.event("blast_endpoint", "before active=true linked=true channels=" + originalEdge.getUsedChannels());
        TestWorldFixtures.place(world, LEGACY_X, Y, Z, BlockRegistrar.networkQuantumNode, 0);
        TileEntity legacy = world.getTileEntity(LEGACY_X, Y, Z);
        TestWorldFixtures.require(
            ctx,
            legacy instanceof TileEntityNetworkQuantumNode,
            "The legacy control has its original standalone tile");
        Probe legacyProbe = explode(ctx, "legacy", LEGACY_X);
        TestWorldFixtures.require(
            ctx,
            legacyProbe.resistance == 240000.0F && legacyProbe.affectedPositions == 0
                && legacyProbe.drops.isEmpty()
                && world.getBlock(LEGACY_X, Y, Z) == BlockRegistrar.networkQuantumNode
                && world.getTileEntity(LEGACY_X, Y, Z) == legacy,
            "The legacy coordinate resistance is 240000 and its original block and tile survive without drops");
        // Remove it before the world tick can migrate it to a multipart host.
        clear(world, LEGACY_X, Z);

        TestWorldFixtures.place(world, ORDINARY_X, Y, Z, multipart, 0);
        float empty = query(world, ORDINARY_X);
        ctx.event("coordinate_blast_resistance", "empty=" + empty);
        ItemStack glass = AEApi.instance()
            .definitions()
            .parts()
            .cableGlass()
            .stack(AEColor.Transparent, 1);
        TileCableBus ordinary = (TileCableBus) world.getTileEntity(ORDINARY_X, Y, Z);
        TestWorldFixtures.require(
            ctx,
            ordinary.addPart(glass.copy(), ForgeDirection.UNKNOWN, null) == ForgeDirection.UNKNOWN,
            "The ordinary host contains a real transparent glass cable");
        Probe ordinaryProbe = explode(ctx, "ordinary", ORDINARY_X);
        ordinaryResistance = ordinaryProbe.resistance;
        TestWorldFixtures.require(
            ctx,
            ordinaryResistance == empty && ordinaryResistance < legacyProbe.resistance
                && ordinaryProbe.reachedOrigin
                && isEmpty(world, ORDINARY_X, Y, Z)
                && hasSingleDrop(ordinaryProbe, glass),
            "The ordinary host matches empty AE resistance, is destroyed, and drops exactly one glass cable");

        Probe quantumProbe = explode(ctx, "nativeQuantum", QUANTUM_X);
        boolean sameHost = world.getBlock(QUANTUM_X, Y, Z) == multipart && world.getTileEntity(QUANTUM_X, Y, Z) == host;
        boolean sameCenter = sameHost && host.getPart(ForgeDirection.UNKNOWN) == center;
        boolean sameFiber = sameHost && host.getPart(FIBER_SIDE) == fiber;
        boolean sameEndpoint = sameHost && endpointRetained();
        ctx.event(
            "blast_endpoint",
            "after sameHost=" + sameHost
                + " sameCenter="
                + sameCenter
                + " sameFiber="
                + sameFiber
                + " sameActiveEndpointAndEdge="
                + sameEndpoint);
        ctx.check(
            quantumProbe.resistance == legacyProbe.resistance,
            "The native Forge coordinate query matches the legacy resistance");
        ctx.check(
            !quantumProbe.reachedOrigin && quantumProbe.affectedPositions == 0,
            "The native host absorbs the explosion at the source");
        TestWorldFixtures.require(
            ctx,
            sameCenter && sameFiber && sameEndpoint && quantumProbe.drops.isEmpty(),
            "The full blast preserves the original quantum host, center, fiber and active terminal edge with zero drops");
    }

    private void removeCenterAndResolve(TestContext ctx) {
        WorldServer world = ctx.world();
        host.removePart(ENDPOINT_SIDE, false);
        host.removePart(ForgeDirection.UNKNOWN, false);
        TestWorldFixtures.require(
            ctx,
            world.getBlock(QUANTUM_X, Y, Z) == multipart && world.getTileEntity(QUANTUM_X, Y, Z) == host
                && host.getPart(ForgeDirection.UNKNOWN) == null
                && host.getPart(FIBER_SIDE) == fiber,
            "Removing the terminal and center leaves the original host and Quartz Fiber");
        Probe removedProbe = explode(ctx, "removedCenter", QUANTUM_X);
        TestWorldFixtures.require(
            ctx,
            removedProbe.resistance == ordinaryResistance && removedProbe.reachedOrigin
                && isEmpty(world, QUANTUM_X, Y, Z)
                && hasSingleDrop(removedProbe, fiberStack),
            "With its center removed, the same host has ordinary resistance, is destroyed, and drops exactly one Quartz Fiber");
        ctx.pass(
            "The native blast preserves the bound quantum center and original active terminal edge with legacy blast resistance");
    }

    private boolean endpointRetained() {
        IGridNode endpointNode = endpoint.getGridNode();
        return host.getPart(ENDPOINT_SIDE) == endpoint && node.isLinked()
            && endpointNode != null
            && endpointNode.isActive()
            && edge(node.getCoreGridNode(), endpointNode) == originalEdge;
    }

    private static IGridConnection edge(IGridNode first, IGridNode second) {
        if (first == null) return null;
        for (IGridConnection edge : first.getConnections()) {
            if (edge.getOtherSide(first) == second && second.getConnections()
                .contains(edge)) return edge;
        }
        return null;
    }

    private static void requireClearVolume(TestContext ctx, int x) {
        WorldServer world = ctx.world();
        for (int bx = x - CLEARANCE; bx <= x + CLEARANCE; bx++) {
            for (int by = Y - CLEARANCE; by <= Y + CLEARANCE; by++) {
                for (int bz = Z - CLEARANCE; bz <= Z + CLEARANCE; bz++) {
                    if (!isEmpty(world, bx, by, bz)) {
                        throw new IllegalStateException("Blast clearance is occupied at " + bx + "," + by + "," + bz);
                    }
                }
            }
        }
    }

    private static boolean isEmpty(WorldServer world, int x, int y, int z) {
        return world.getBlock(x, y, z) == Blocks.air && world.getTileEntity(x, y, z) == null;
    }

    private static float query(WorldServer world, int x) {
        return world.getBlock(x, Y, Z)
            .getExplosionResistance(null, world, x, Y, Z, x + .5D, Y + .5D, Z + .5D);
    }

    @SuppressWarnings("unchecked")
    private Probe explode(TestContext ctx, String name, int x) {
        WorldServer world = ctx.world();
        // Forge examines entities farther out than the block rays travel.
        AxisAlignedBB entityVolume = AxisAlignedBB.getBoundingBox(x - 9, Y - 9, Z - 9, x + 10, Y + 10, Z + 10);
        TestWorldFixtures.require(
            ctx,
            world.playerEntities.isEmpty() && world.getEntitiesWithinAABBExcludingEntity(null, entityVolume)
                .isEmpty(),
            "The " + name + " blast volume contains no entities");
        float resistance = query(world, x);
        Explosion explosion;
        List<EntityItem> entities;
        try {
            explosion = world.newExplosion(null, x + .5D, Y + .5D, Z + .5D, STRENGTH, false, true);
        } finally {
            entities = world.getEntitiesWithinAABB(EntityItem.class, entityVolume);
            spawnedDrops.addAll(entities);
        }
        boolean reached = explosion.affectedBlockPositions.contains(new ChunkPosition(x, Y, Z));
        int affected = explosion.affectedBlockPositions.size();
        List<ItemStack> drops = new ArrayList<>();
        for (EntityItem item : entities) drops.add(
            item.getEntityItem()
                .copy());
        ctx.event(
            "coordinate_blast_resistance",
            name + " resistance="
                + resistance
                + " reachedOrigin="
                + reached
                + " affectedPositions="
                + affected
                + " originAir="
                + world.isAirBlock(x, Y, Z)
                + " drops="
                + drops);
        return new Probe(resistance, reached, affected, drops);
    }

    private static boolean hasSingleDrop(Probe probe, ItemStack expected) {
        if (probe.drops.size() != 1) return false;
        ItemStack drop = probe.drops.get(0);
        return drop.stackSize == 1 && drop.isItemEqual(expected);
    }

    @Override
    public void cleanup(TestContext ctx) {
        if (!ownsFixtures) return;
        WorldServer world = ctx.world();
        for (EntityItem item : spawnedDrops) item.setDead();
        spawnedDrops.clear();
        for (int x : BLAST_X) clear(world, x, Z);
        clear(world, QUANTUM_X, ANCHOR_Z);
        clear(world, QUANTUM_X + 1, ANCHOR_Z);
        long anchorPosition = QuantumControllerRegistry.pack(QUANTUM_X, Y, ANCHOR_Z);
        if (!QuantumControllerRegistry.get(world)
            .registeredStructure(anchorPosition)
            .isEmpty()) {
            QuantumControllerEventHandler.cancelStructure(world, anchorPosition);
        }
        ownsFixtures = false;
        node = null;
        originalEdge = null;
    }

    private static void clear(WorldServer world, int x, int z) {
        TileEntity tile = world.getTileEntity(x, Y, z);
        if (tile instanceof AEBaseTile) ((AEBaseTile) tile).disableDrops();
        world.setBlockToAir(x, Y, z);
    }

    private static final class Probe {

        final float resistance;
        final boolean reachedOrigin;
        final int affectedPositions;
        final List<ItemStack> drops;

        Probe(float resistance, boolean reachedOrigin, int affectedPositions, List<ItemStack> drops) {
            this.resistance = resistance;
            this.reachedOrigin = reachedOrigin;
            this.affectedPositions = affectedPositions;
            this.drops = drops;
        }
    }
}
