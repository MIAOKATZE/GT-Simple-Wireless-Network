// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerEventHandler;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.testworld.NativeSecurityStationSupport.RecordingActor;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.AEColor;
import appeng.parts.PartPlacement;
import appeng.parts.misc.PartStorageBus;
import appeng.parts.networking.PartCable;
import appeng.tile.AEBaseTile;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.util.item.AEItemStack;

/** Compares the same AE item storage bus on a bound quantum center and on a plain glass cable. */
final class NativeStorageBusScenario implements TestScenario {

    static final String ID = "quantum.native_storage_bus";
    private static final int Y = TestWorldFixtures.Y, Z = 27;
    private static final int ANCHOR_X = -22, QUANTUM_X = -15, CONTROL_X = 13, CABLE_X = 14;
    private static final int ORIGINAL_STOCK = 11, REPLACEMENT_STOCK = 17;
    private static final ForgeDirection FACE = ForgeDirection.EAST;

    private final List<TileEntity> fixtures = new ArrayList<>();
    private RecordingActor actor;
    private TileEntity anchor, control;
    private TileEntityNetworkQuantumNode center;
    private Arm quantum, wired;
    private TileEntityChest retiredChest;
    private Phase phase;
    private long phaseTick;

    private enum Phase {
        BIND,
        INITIAL,
        EXTRACTED,
        RETURNED,
        REPLACED,
        REPLACEMENT_RETURNED
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Native storage bus chest reads, writes and neighbor replacement on quantum and wired grids";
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
        return 600;
    }

    @Override
    public void start(TestContext ctx) {
        WorldServer world = ctx.world();
        TestWorldFixtures.requireTestWorld(world);
        for (int x : new int[] { ANCHOR_X - 1, ANCHOR_X, QUANTUM_X, QUANTUM_X + 1, CONTROL_X - 1, CONTROL_X, CABLE_X,
            CABLE_X + 1 }) {
            require(
                ctx,
                world.isAirBlock(x, Y, Z) && world.getTileEntity(x, Y, Z) == null,
                "Storage-bus fixture coordinate is vacant at x=" + x);
        }
        require(
            ctx,
            !QuantumControllerRegistry.get(world)
                .isQuantized(ANCHOR_X, Y, Z),
            "No previous quantum anchor owns the storage-bus fixture coordinate");
        actor = NativeSecurityStationSupport.actor(ctx, "owner");
        NativeSecurityMatrix.assertOrdinaryActors(ctx, ID, actor);
        var blocks = AEApi.instance()
            .definitions()
            .blocks();
        placeAe(
            ctx,
            ANCHOR_X - 1,
            blocks.energyCellCreative()
                .maybeStack(1)
                .get());
        anchor = placeAe(
            ctx,
            ANCHOR_X,
            blocks.controller()
                .maybeStack(1)
                .get());
        placeAe(
            ctx,
            CONTROL_X - 1,
            blocks.energyCellCreative()
                .maybeStack(1)
                .get());
        control = placeAe(
            ctx,
            CONTROL_X,
            blocks.controller()
                .maybeStack(1)
                .get());

        center = TestWorldFixtures.placeQuantumNode(world, QUANTUM_X, Y, Z);
        TileEntity quantumTile = remember(world.getTileEntity(QUANTUM_X, Y, Z));
        TileEntity cableTile = placeAe(
            ctx,
            CABLE_X,
            blocks.multiPart()
                .maybeStack(1)
                .get());
        require(
            ctx,
            quantumTile instanceof IPartHost && cableTile instanceof TileCableBus,
            "Quantum host exposes native part placement and the control is a native AE cable host");
        IPartHost quantumHost = (IPartHost) quantumTile;
        IPartHost cableHost = (IPartHost) cableTile;
        ItemStack cable = AEApi.instance()
            .definitions()
            .parts()
            .cableGlass()
            .stack(AEColor.Transparent, 1);
        installPart(ctx, cableHost, ForgeDirection.UNKNOWN, cable);
        require(
            ctx,
            cableHost.getPart(ForgeDirection.UNKNOWN) instanceof PartCable,
            "Control uses a native AE glass cable center");
        quantum = new Arm(
            quantumHost,
            placeChest(ctx, QUANTUM_X + 1, Items.iron_ingot, ORIGINAL_STOCK),
            Items.iron_ingot);
        wired = new Arm(cableHost, placeChest(ctx, CABLE_X + 1, Items.gold_ingot, ORIGINAL_STOCK), Items.gold_ingot);
        advance(ctx, Phase.BIND);
    }

    @Override
    public void tick(TestContext ctx) {
        if (phase == Phase.BIND) {
            if (!ItemNetworkQuantumTerminal.isControllerActive((TileController) anchor)
                || !ItemNetworkQuantumTerminal.isControllerActive((TileController) control)
                || !hostReady(quantum.host)
                || !hostReady(wired.host)) return;
            bind(ctx);
            installBus(ctx, wired);
            installBus(ctx, quantum);
            advance(ctx, Phase.INITIAL);
            return;
        }
        // Allow the native AE channel and storage notifications to settle between actions.
        if (ctx.tick() - phaseTick < (phase == Phase.INITIAL ? 120 : 20)) return;

        IGrid wiredGrid = grid(control);
        IGrid quantumGrid = grid(anchor);
        assertTopology(
            ctx,
            "wired",
            wired,
            wired.host.getPart(ForgeDirection.UNKNOWN)
                .getGridNode(),
            wiredGrid);
        IMEMonitor<IAEItemStack> wiredItems = monitor(wiredGrid);
        account(ctx, "wired", wired, wiredItems, phase == Phase.EXTRACTED ? ORIGINAL_STOCK - 1 : ORIGINAL_STOCK);
        assertTopology(ctx, "quantum", quantum, center.getCoreGridNode(), quantumGrid);
        require(
            ctx,
            center.isLinked() && quantumGrid != wiredGrid,
            "The bound center reaches its anchor and the two controller grids remain independent");
        IMEMonitor<IAEItemStack> quantumItems = monitor(quantumGrid);
        require(
            ctx,
            visible(wiredItems, quantum.marker) == 0 && visible(quantumItems, wired.marker) == 0,
            "Each controller sees only its own chest marker");

        switch (phase) {
            case INITIAL -> {
                account(ctx, "quantum", quantum, quantumItems, ORIGINAL_STOCK);
                wired.extracted = extract(ctx, "wired", wired, wiredItems);
                quantum.extracted = extract(ctx, "quantum", quantum, quantumItems);
                advance(ctx, Phase.EXTRACTED);
            }
            case EXTRACTED -> {
                account(ctx, "quantum", quantum, quantumItems, ORIGINAL_STOCK - 1);
                reinsert(ctx, "wired", wiredItems, wired.extracted);
                reinsert(ctx, "quantum", quantumItems, quantum.extracted);
                advance(ctx, Phase.RETURNED);
            }
            case RETURNED -> {
                account(ctx, "quantum", quantum, quantumItems, ORIGINAL_STOCK);
                retiredChest = quantum.chest;
                clear(retiredChest);
                quantum.marker = Items.redstone;
                quantum.chest = placeChest(ctx, QUANTUM_X + 1, quantum.marker, REPLACEMENT_STOCK);
                fixtures.remove(retiredChest);
                require(
                    ctx,
                    retiredChest.isInvalid() && quantum.chest != retiredChest,
                    "The chest was physically replaced while the original AE storage bus stayed installed");
                advance(ctx, Phase.REPLACED);
            }
            case REPLACED -> {
                account(ctx, "replacement", quantum, quantumItems, REPLACEMENT_STOCK);
                require(
                    ctx,
                    visible(quantumItems, Items.iron_ingot) == 0,
                    "The grid dropped the removed chest's original marker");
                IAEItemStack extracted = extract(ctx, "replacement", quantum, quantumItems);
                require(
                    ctx,
                    physical(quantum.chest, quantum.marker) == REPLACEMENT_STOCK - 1,
                    "The extraction moved the replacement chest's stock");
                reinsert(ctx, "replacement", quantumItems, extracted);
                advance(ctx, Phase.REPLACEMENT_RETURNED);
            }
            case REPLACEMENT_RETURNED -> {
                account(ctx, "replacement", quantum, quantumItems, REPLACEMENT_STOCK);
                require(
                    ctx,
                    physical(retiredChest, quantum.marker) == 0,
                    "The removed chest received none of the returned stock");
                ctx.pass(
                    "Both native grids moved their real chest stock 11 to 10 to 11; quantum followed its new chest");
            }
            default -> throw new IllegalStateException("Unexpected storage-bus phase " + phase);
        }
    }

    private void bind(TestContext ctx) {
        ItemStack terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        actor.setPosition(ANCHOR_X + .5, Y, Z + 2.5);
        actor.inventory.setInventorySlotContents(0, terminal);
        ((ItemNetworkQuantumTerminal) terminal.getItem()).onItemUseFirst(
            terminal,
            actor,
            ctx.world(),
            ANCHOR_X,
            Y,
            Z,
            ForgeDirection.SOUTH.ordinal(),
            .5F,
            .5F,
            .5F);
        require(ctx, ItemNetworkQuantumTerminal.isBound(terminal), "Quantum terminal bound the powered controller");
        ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, center, actor);
        require(
            ctx,
            center.hasAnchor() && center.getAnchorX() == ANCHOR_X && center.getAnchorZ() == Z,
            "The native quantum center received the validated binding before storage-bus placement");
    }

    private void installBus(TestContext ctx, Arm arm) {
        ItemStack storageBus = AEApi.instance()
            .definitions()
            .parts()
            .storageBus()
            .maybeStack(1)
            .get();
        installPart(ctx, arm.host, FACE, storageBus);
        require(ctx, arm.host.getPart(FACE) instanceof PartStorageBus, "Installed AE item storage bus faces the chest");
        arm.bus = arm.host.getPart(FACE);
    }

    private static boolean hostReady(IPartHost host) {
        return !(host instanceof TileCableBus cableHost) || cableHost.getCableBus()
            .isInWorld();
    }

    private void installPart(TestContext ctx, IPartHost host, ForgeDirection side, ItemStack stack) {
        int x = host.getTile().xCoord;
        actor.setPosition(x + .5, Y, Z + 2.5);
        actor.inventory.setInventorySlotContents(0, stack);
        require(
            ctx,
            PartPlacement.tryPlace(stack, actor, ctx.world(), x, Y, Z, side, host) && stack.stackSize == 0
                && actor.getHeldItem() == null,
            "Native AE placed and consumed the part at x=" + x + ", side=" + side);
    }

    private static void assertTopology(TestContext ctx, String label, Arm arm, IGridNode middle, IGrid grid) {
        IGridNode bus = arm.bus.getGridNode();
        boolean sameGrid = grid != null && middle != null
            && bus != null
            && middle.getGrid() == grid
            && bus.getGrid() == grid;
        boolean powered = bus != null && bus.getGrid() != null
            && ((IEnergyGrid) bus.getGrid()
                .getCache(IEnergyGrid.class)).isNetworkPowered();
        boolean channel = bus != null && bus.meetsChannelRequirements();
        boolean active = bus != null && bus.isActive();
        int edges = reciprocalEdges(middle, bus);
        ctx.event(
            "storage_bus_topology",
            label + " sameGrid="
                + sameGrid
                + " powered="
                + powered
                + " channel="
                + channel
                + " active="
                + active
                + " reciprocalEdges="
                + edges);
        require(
            ctx,
            arm.host.getPart(FACE) == arm.bus && sameGrid && powered && channel && active && edges == 1,
            label + " storage bus stays installed, powered, channeled and tied to its center by one native edge");
    }

    private static int reciprocalEdges(IGridNode middle, IGridNode bus) {
        if (middle == null || bus == null) return 0;
        int count = 0;
        for (IGridConnection edge : middle.getConnections()) {
            if (edge.getOtherSide(middle) == bus && bus.getConnections()
                .contains(edge)) count++;
        }
        return count;
    }

    private static IGrid grid(TileEntity tile) {
        IGridNode node = ((IGridHost) tile).getGridNode(ForgeDirection.UNKNOWN);
        return node == null ? null : node.getGrid();
    }

    private static IMEMonitor<IAEItemStack> monitor(IGrid grid) {
        return ((IStorageGrid) grid.getCache(IStorageGrid.class)).getItemInventory();
    }

    private static long visible(IMEMonitor<IAEItemStack> items, Item marker) {
        IAEItemStack found = items.getStorageList()
            .findPrecise(marker(marker));
        return found == null ? 0 : found.getStackSize();
    }

    private static int physical(TileEntityChest chest, Item marker) {
        int count = 0;
        for (int slot = 0; slot < chest.getSizeInventory(); slot++) {
            ItemStack stack = chest.getStackInSlot(slot);
            if (stack != null && stack.getItem() == marker && stack.getItemDamage() == 0) count += stack.stackSize;
        }
        return count;
    }

    private static IAEItemStack marker(Item marker) {
        return AEItemStack.create(new ItemStack(marker));
    }

    private static void account(TestContext ctx, String label, Arm arm, IMEMonitor<IAEItemStack> items, int expected) {
        long listed = visible(items, arm.marker);
        int chest = physical(arm.chest, arm.marker);
        ctx.event("storage_bus_stock", label + " expected=" + expected + " grid=" + listed + " chest=" + chest);
        require(ctx, listed == expected && chest == expected, label + " grid and real chest both report " + expected);
    }

    private IAEItemStack extract(TestContext ctx, String label, Arm arm, IMEMonitor<IAEItemStack> items) {
        IAEItemStack expected = marker(arm.marker);
        IAEItemStack extracted = items.extractItems(expected, Actionable.MODULATE, new PlayerSource(actor, null));
        require(
            ctx,
            extracted != null && extracted.getStackSize() == 1 && extracted.isSameType(expected),
            label + " grid returned exactly one item from its chest");
        return extracted;
    }

    private void reinsert(TestContext ctx, String label, IMEMonitor<IAEItemStack> items, IAEItemStack extracted) {
        require(
            ctx,
            items.injectItems(extracted, Actionable.MODULATE, new PlayerSource(actor, null)) == null,
            label + " grid accepted the extracted item back into storage");
    }

    private TileEntity placeAe(TestContext ctx, int x, ItemStack stack) {
        actor.setPosition(x + .5, Y, Z + 2.5);
        return remember(TestWorldFixtures.aeOwnedBlock(ctx.world(), x, Y, Z, stack, actor));
    }

    private TileEntityChest placeChest(TestContext ctx, int x, Item marker, int count) {
        TestWorldFixtures.place(ctx.world(), x, Y, Z, Blocks.chest, 2);
        TileEntityChest chest = remember(
            (TileEntityChest) ctx.world()
                .getTileEntity(x, Y, Z));
        chest.setInventorySlotContents(0, new ItemStack(marker, count));
        chest.markDirty();
        return chest;
    }

    private <T extends TileEntity> T remember(T tile) {
        fixtures.add(tile);
        return tile;
    }

    private void advance(TestContext ctx, Phase next) {
        phase = next;
        phaseTick = ctx.tick();
    }

    @Override
    public void cleanup(TestContext ctx) {
        WorldServer world = ctx.world();
        boolean removedAll = true;
        for (int i = fixtures.size() - 1; i >= 0; i--) {
            TileEntity tile = fixtures.get(i);
            if (world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) != tile) {
                removedAll = false;
                continue;
            }
            if (tile instanceof TileEntityChest chest) clear(chest);
            if (tile instanceof AEBaseTile aeTile) {
                aeTile.disableDrops();
            } else if (tile instanceof IPartHost host && quantum != null
                && quantum.bus != null
                && host.getPart(FACE) == quantum.bus) {
                    // The legacy quantum block drops attached parts when the block is removed.
                    host.removePart(FACE, true);
                }
            if (!world.setBlockToAir(tile.xCoord, tile.yCoord, tile.zCoord)) {
                removedAll = false;
            } else if (tile == anchor && QuantumControllerRegistry.get(world)
                .isQuantized(ANCHOR_X, Y, Z)) {
                    QuantumControllerEventHandler
                        .cancelStructure(world, QuantumControllerRegistry.pack(ANCHOR_X, Y, Z));
                }
        }
        fixtures.clear();
        if (actor != null) actor.inventory.clearInventory(null, -1);
        actor = null;
        anchor = control = null;
        center = null;
        quantum = wired = null;
        retiredChest = null;
        require(ctx, removedAll, "Storage-bus cleanup removed the fixture tiles while preserving unexpected tiles");
    }

    private static void clear(TileEntityChest chest) {
        for (int slot = 0; slot < chest.getSizeInventory(); slot++) chest.setInventorySlotContents(slot, null);
    }

    private static void require(TestContext ctx, boolean condition, String detail) {
        TestWorldFixtures.require(ctx, condition, detail);
    }

    private static final class Arm {

        final IPartHost host;
        TileEntityChest chest;
        Item marker;
        IPart bus;
        IAEItemStack extracted;

        Arm(IPartHost host, TileEntityChest chest, Item marker) {
            this.host = host;
            this.chest = chest;
            this.marker = marker;
        }
    }
}
