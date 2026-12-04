// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static com.miaokatze.gtswn.common.testworld.NativeSecurityStationSupport.node;
import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.require;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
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
import appeng.api.implementations.tiles.ITileStorageMonitorable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.storage.ICellInventoryHandler;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.AEColor;
import appeng.helpers.IInterfaceHost;
import appeng.me.storage.AEExternalHandler;
import appeng.parts.PartPlacement;
import appeng.parts.misc.PartInterface;
import appeng.parts.misc.PartStorageBus;
import appeng.tile.AEBaseTile;
import appeng.tile.networking.TileController;
import appeng.tile.storage.TileDrive;
import appeng.util.item.AEItemStackType;

/** An ordinary AE storage bus accesses an ME interface mounted on a quantum host across two grids. */
final class NativeStorageTargetScenario implements TestScenario {

    static final String ID = "quantum.native_storage_target";
    private static final int Y = TestWorldFixtures.Y, Z = 26;
    private static final int ANCHOR_X = -22, TARGET_X = -15, BUS_X = -14;
    private static final int STOCK = 11;
    private static final ForgeDirection TARGET_SIDE = ForgeDirection.EAST, BUS_SIDE = ForgeDirection.WEST;

    private final List<TileEntity> fixtures = new ArrayList<>();
    private RecordingActor actor;
    private TileEntity anchor, observer;
    private TileDrive drive;
    private TileEntityNetworkQuantumNode center;
    private IPartHost targetHost, busHost;
    private IPart target, bus;
    private IAEItemStack marker, extracted;
    private Phase phase;
    private long phaseTick;

    private enum Phase {
        BIND,
        INSTALL_BUS,
        INITIAL,
        EXTRACTED,
        RETURNED,
        INTERFACE_REMOVED,
        INTERFACE_RESTORED
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Native external AE storage bus reads and writes a physical cell through a quantum side interface";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 600;
    }

    @Override
    public void start(TestContext ctx) {
        WorldServer world = ctx.world();
        TestWorldFixtures.requireTestWorld(world);
        for (int x : new int[] { ANCHOR_X - 1, ANCHOR_X, TARGET_X - 1, TARGET_X, BUS_X, BUS_X + 1, BUS_X + 2 }) {
            require(
                ctx,
                world.isAirBlock(x, Y, Z) && world.getTileEntity(x, Y, Z) == null,
                "Storage target fixture coordinate is empty at x=" + x);
        }
        require(
            ctx,
            !QuantumControllerRegistry.get(world)
                .isQuantized(ANCHOR_X, Y, Z),
            "The fixture anchor position has no prior quantum owner");
        actor = NativeSecurityStationSupport.actor(ctx, "owner");
        NativeSecurityMatrix.assertOrdinaryActors(ctx, ID, actor);
        var ae = AEApi.instance()
            .definitions();
        var blocks = ae.blocks();
        place(
            ctx,
            ANCHOR_X - 1,
            blocks.energyCellCreative()
                .maybeStack(1)
                .get());
        anchor = place(
            ctx,
            ANCHOR_X,
            blocks.controller()
                .maybeStack(1)
                .get());
        place(
            ctx,
            BUS_X + 2,
            blocks.energyCellCreative()
                .maybeStack(1)
                .get());
        observer = place(
            ctx,
            BUS_X + 1,
            blocks.controller()
                .maybeStack(1)
                .get());
        marker = AEApi.instance()
            .storage()
            .createItemStack(new ItemStack(Items.emerald));
        advance(ctx, Phase.BIND);
    }

    @Override
    public void tick(TestContext ctx) {
        if (phase == Phase.BIND) {
            if (!ItemNetworkQuantumTerminal.isControllerActive((TileController) anchor)
                || !ItemNetworkQuantumTerminal.isControllerActive((TileController) observer)) return;
            placeInterface(ctx);
            advance(ctx, Phase.INSTALL_BUS);
            return;
        }
        IGrid sourceGrid = grid(node(anchor));
        IGrid observerGrid = grid(node(observer));
        if (phase == Phase.INSTALL_BUS) {
            if (!center.isLinked() || sourceGrid == null
                || observerGrid == null
                || activeGrid(target.getGridNode()) != sourceGrid
                || activeGrid(node(drive)) != sourceGrid) {
                if (ctx.tick() - phaseTick >= 120) {
                    ctx.fail(
                        "Storage target fixture is not ready: linked=" + center.isLinked()
                            + ", sourceGrid="
                            + (sourceGrid != null)
                            + ", observerGrid="
                            + (observerGrid != null)
                            + ", interfaceOnSource="
                            + (sourceGrid != null && activeGrid(target.getGridNode()) == sourceGrid)
                            + ", driveOnSource="
                            + (sourceGrid != null && activeGrid(node(drive)) == sourceGrid));
                }
                return;
            }
            require(
                ctx,
                sourceGrid != observerGrid && !((IInterfaceHost) target).getInterfaceDuality()
                    .hasConfig(),
                "The target interface is unconfigured and on a grid separate from the observing controller");
            require(
                ctx,
                items(sourceGrid).injectItems(
                    marker.copy()
                        .setStackSize(STOCK),
                    Actionable.MODULATE,
                    new PlayerSource(actor, null)) == null && physicalStock() == STOCK,
                "The anchor grid received 11 emeralds in its real ME cell");
            var ae = AEApi.instance()
                .definitions();
            busHost = (IPartHost) place(
                ctx,
                BUS_X,
                ae.blocks()
                    .multiPart()
                    .maybeStack(1)
                    .get());
            var parts = ae.parts();
            install(
                ctx,
                busHost,
                ForgeDirection.UNKNOWN,
                parts.cableGlass()
                    .stack(AEColor.Transparent, 1));
            bus = install(
                ctx,
                busHost,
                BUS_SIDE,
                parts.storageBus()
                    .maybeStack(1)
                    .get());
            require(ctx, bus instanceof PartStorageBus, "The ordinary glass host has a native item storage bus");
            advance(ctx, Phase.INITIAL);
            return;
        }

        // Allow the native part connection and ME monitor notifications to settle after each operation.
        if (ctx.tick() - phaseTick < (phase == Phase.INITIAL ? 120 : 20)) return;
        boolean removed = phase == Phase.INTERFACE_REMOVED;
        require(
            ctx,
            sourceGrid != null && observerGrid != null
                && sourceGrid != observerGrid
                && center.isLinked()
                && ctx.world()
                    .getTileEntity(TARGET_X, Y, Z) == targetHost.getTile()
                && (removed ? targetHost.getPart(TARGET_SIDE) == null
                    : targetHost.getPart(TARGET_SIDE) == target && activeGrid(target.getGridNode()) == sourceGrid)
                && activeGrid(node(drive)) == sourceGrid
                && busHost.getPart(BUS_SIDE) == bus
                && activeGrid(bus.getGridNode()) == observerGrid,
            "The active interface, drive and storage bus remain on their two separate grids");

        IMEMonitor<IAEItemStack> observingItems = items(observerGrid);
        int expectedPhysical = phase == Phase.EXTRACTED ? STOCK - 1 : STOCK;
        int expectedVisible = removed ? 0 : expectedPhysical;
        long seen = amount(
            observingItems.getStorageList()
                .findPrecise(marker));
        long physical = physicalStock();
        ctx.event("storage_target_stock", phase + " observer=" + seen + " physical=" + physical);

        if (phase == Phase.INITIAL) {
            var source = new MachineSource((IActionHost) bus);
            require(
                ctx,
                ((ITileStorageMonitorable) target).getMonitorable(TARGET_SIDE, source) == target,
                "The native interface grants the storage-bus machine source access to its grid");
            var handler = AEApi.instance()
                .registries()
                .externalStorage()
                .getHandler(targetHost.getTile(), TARGET_SIDE, AEItemStackType.ITEM_STACK_TYPE, source);
            ctx.event(
                "storage_target_handler",
                "host=" + targetHost.getTile()
                    .getClass()
                    .getName()
                    + " handler="
                    + (handler == null ? "none"
                        : handler.getClass()
                            .getName()));
            require(
                ctx,
                handler instanceof AEExternalHandler,
                "AE resolves the quantum tile's side interface through its native external storage handler");
        }

        require(
            ctx,
            seen == expectedVisible && physical == expectedPhysical,
            "Expected " + expectedVisible + " visible and " + expectedPhysical + " physical emeralds");
        PlayerSource player = new PlayerSource(actor, null);
        switch (phase) {
            case INITIAL -> {
                extracted = observingItems.extractItems(marker.copy(), Actionable.MODULATE, player);
                require(
                    ctx,
                    extracted != null && extracted.isSameType(marker) && extracted.getStackSize() == 1,
                    "The observing grid extracted one emerald through the native storage bus");
                advance(ctx, Phase.EXTRACTED);
            }
            case EXTRACTED -> {
                require(
                    ctx,
                    observingItems.injectItems(extracted, Actionable.MODULATE, player) == null,
                    "The observing grid returned the emerald through the same bus");
                advance(ctx, Phase.RETURNED);
            }
            case RETURNED -> {
                targetHost.removePart(TARGET_SIDE, false);
                advance(ctx, Phase.INTERFACE_REMOVED);
            }
            case INTERFACE_REMOVED -> {
                require(
                    ctx,
                    observingItems.extractItems(marker.copy(), Actionable.SIMULATE, player) == null,
                    "The external storage bus cannot extract after removal from the unchanged target tile");
                IPart previous = target;
                installTargetInterface(ctx);
                require(ctx, target != previous, "A newly installed native interface replaced the removed one");
                advance(ctx, Phase.INTERFACE_RESTORED);
            }
            case INTERFACE_RESTORED -> ctx.pass(
                "The real stock went 11 to 10 to 11, vanished on detaching the interface and returned on remount");
            default -> throw new IllegalStateException("Unexpected storage target phase " + phase);
        }
    }

    private void placeInterface(TestContext ctx) {
        ItemStack terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        equip(ANCHOR_X, terminal);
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
        require(ctx, ItemNetworkQuantumTerminal.isBound(terminal), "The quantum terminal bound the powered anchor");
        center = TestWorldFixtures.placeQuantumNode(ctx.world(), TARGET_X, Y, Z);
        TileEntity tile = ctx.world()
            .getTileEntity(TARGET_X, Y, Z);
        fixtures.add(tile);
        targetHost = (IPartHost) tile;
        ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, center, actor);
        require(
            ctx,
            center.hasAnchor() && center.getAnchorX() == ANCHOR_X && center.getAnchorZ() == Z,
            "The quantum center received its anchor binding");
        installTargetInterface(ctx);
        // Match the proved conduit fixture: the physical source cell is attached directly to the quantum host.
        var ae = AEApi.instance()
            .definitions();
        drive = (TileDrive) place(
            ctx,
            TARGET_X - 1,
            ae.blocks()
                .drive()
                .maybeStack(1)
                .get());
        drive.setInventorySlotContents(
            0,
            ae.items()
                .cell1k()
                .maybeStack(1)
                .get());
    }

    private void installTargetInterface(TestContext ctx) {
        target = install(
            ctx,
            targetHost,
            TARGET_SIDE,
            AEApi.instance()
                .definitions()
                .parts()
                .iface()
                .maybeStack(1)
                .get());
        require(ctx, target instanceof PartInterface, "The quantum host has a native side ME interface");
    }

    private TileEntity place(TestContext ctx, int x, ItemStack stack) {
        actor.setPosition(x + .5, Y, Z + 2.5);
        TileEntity tile = TestWorldFixtures.aeOwnedBlock(ctx.world(), x, Y, Z, stack, actor);
        fixtures.add(tile);
        return tile;
    }

    private IPart install(TestContext ctx, IPartHost host, ForgeDirection side, ItemStack stack) {
        int x = host.getTile().xCoord;
        equip(x, stack);
        require(
            ctx,
            PartPlacement.tryPlace(stack, actor, ctx.world(), x, Y, Z, side, host) && stack.stackSize == 0
                && actor.getHeldItem() == null,
            "AE installed and consumed the part at x=" + x + ", side=" + side);
        return host.getPart(side);
    }

    private void equip(int x, ItemStack stack) {
        actor.setPosition(x + .5, Y, Z + 2.5);
        actor.inventory.setInventorySlotContents(0, stack);
    }

    private void advance(TestContext ctx, Phase next) {
        phase = next;
        phaseTick = ctx.tick();
    }

    private static IGrid activeGrid(IGridNode node) {
        return node != null && node.isActive() ? node.getGrid() : null;
    }

    private static IGrid grid(IGridNode node) {
        return node == null ? null : node.getGrid();
    }

    private static IMEMonitor<IAEItemStack> items(IGrid grid) {
        return ((IStorageGrid) grid.getCache(IStorageGrid.class)).getItemInventory();
    }

    private static long amount(IAEItemStack stack) {
        return stack == null ? 0 : stack.getStackSize();
    }

    @SuppressWarnings("unchecked")
    private long physicalStock() {
        var handler = AEApi.instance()
            .registries()
            .cell()
            .getCellInventory(drive.getStackInSlot(0), null, AEItemStackType.ITEM_STACK_TYPE);
        if (!(handler instanceof ICellInventoryHandler<?>cell)) {
            throw new IllegalStateException("The fixture drive's physical ME cell is unavailable");
        }
        return amount(
            ((ICellInventoryHandler<IAEItemStack>) cell).getCellInv()
                .getAvailableItems(
                    AEApi.instance()
                        .storage()
                        .createItemList())
                .findPrecise(marker));
    }

    @Override
    public void cleanup(TestContext ctx) {
        WorldServer world = ctx.world();
        boolean removed = true;
        for (int i = fixtures.size() - 1; i >= 0; i--) {
            TileEntity tile = fixtures.get(i);
            if (world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) != tile) {
                removed = false;
                continue;
            }
            if (tile instanceof AEBaseTile ae) ae.disableDrops();
            if (tile == drive) drive.setInventorySlotContents(0, null);
            if (tile instanceof IPartHost host && host == targetHost
                && target != null
                && host.getPart(TARGET_SIDE) == target) {
                host.removePart(TARGET_SIDE, true);
            }
            removed &= world.setBlockToAir(tile.xCoord, tile.yCoord, tile.zCoord);
            if (tile == anchor && QuantumControllerRegistry.get(world)
                .isQuantized(ANCHOR_X, Y, Z)) {
                QuantumControllerEventHandler.cancelStructure(world, QuantumControllerRegistry.pack(ANCHOR_X, Y, Z));
            }
        }
        fixtures.clear();
        boolean anchorCleared = anchor == null || !QuantumControllerRegistry.get(world)
            .isQuantized(ANCHOR_X, Y, Z);
        if (actor != null) actor.inventory.clearInventory(null, -1);
        actor = null;
        anchor = observer = null;
        center = null;
        drive = null;
        targetHost = busHost = null;
        target = null;
        bus = null;
        marker = extracted = null;
        require(ctx, removed && anchorCleared, "Cleanup removed the owned fixtures and quantum anchor");
    }
}
