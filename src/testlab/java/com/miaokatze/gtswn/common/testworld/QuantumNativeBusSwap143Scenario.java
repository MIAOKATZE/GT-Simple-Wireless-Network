// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.StatCollector;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.BlockEvent;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.quantum.QuantumTerminalAccess;
import com.miaokatze.gtswn.common.testworld.NativeSecurityStationSupport.RecordingActor;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.AEApi;
import appeng.api.config.Upgrades;
import appeng.api.implementations.IUpgradeableHost;
import appeng.api.implementations.tiles.ISegmentedInventory;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.util.AEColor;
import appeng.helpers.IPriorityHost;
import appeng.parts.AEBasePart;
import appeng.parts.CableBusContainer;
import appeng.parts.PartPlacement;
import appeng.parts.networking.PartQuartzFiber;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** The issue #143 fixture now exercises the native center through normal server item callbacks. */
final class QuantumNativeBusSwap143Scenario implements TestScenario {

    private static final int CONTROLLER_X = -24, FIBER_FIRST_X = -20, CORE_FIRST_X = -16, OCCUPIED_X = -12;
    private static final int SUPPORT_X = -8, Y = TestWorldFixtures.Y, Z = 24;
    private static final int NEW_HOST_Z = Z + 1;
    private static final ForgeDirection CLICK_FACE = ForgeDirection.SOUTH;
    private RecordingActor actor;
    private TileController controller;
    private HostFixture fiberFirst, coreFirst, occupied;
    private LandProtection protection;
    private ItemStack terminal, heldBeforeSwap;
    private int stage;

    @Override
    public String id() {
        return "quantum.native_bus_swap_143";
    }

    @Override
    public String description() {
        return "Terminal installs and removes native centers in place, preserving Quartz Fiber and configured parts";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public boolean preserveFixturesBeforeRun() {
        // No reset: refuse occupied cells instead of modifying pre-existing test fixtures.
        return true;
    }

    @Override
    public int timeoutTicks() {
        return 400;
    }

    @Override
    public void start(TestContext ctx) {
        WorldServer world = ctx.world();
        TestWorldFixtures.requireTestWorld(world);
        for (int x : new int[] { CONTROLLER_X, FIBER_FIRST_X, CORE_FIRST_X, OCCUPIED_X, SUPPORT_X }) {
            requireVacant(ctx, x, Y, Z);
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                requireVacant(ctx, x + side.offsetX, Y + side.offsetY, Z + side.offsetZ);
            }
        }
        for (int x : new int[] { FIBER_FIRST_X, CORE_FIRST_X, OCCUPIED_X, SUPPORT_X }) {
            require(ctx, noDrops(world, x), "No pre-existing item drops near the buses at " + x);
        }
        stage = 0;
        actor = NativeSecurityStationSupport.actor(ctx, "owner");
        actor.theItemInWorldManager.setGameType(WorldSettings.GameType.SURVIVAL);
        NativeSecurityMatrix.assertOrdinaryActors(ctx, "issue #143", actor);
        controller = (TileController) TestWorldFixtures.aeOwnedBlock(
            world,
            CONTROLLER_X,
            Y,
            Z,
            AEApi.instance()
                .definitions()
                .blocks()
                .controller()
                .maybeStack(1)
                .get(),
            actor);
        fiberFirst = prepareBus(ctx, FIBER_FIRST_X, true);
        coreFirst = prepareBus(ctx, CORE_FIRST_X, false);
        occupied = prepareBus(ctx, OCCUPIED_X, false);
        addPart(
            ctx,
            occupied.bus,
            OCCUPIED_X,
            ForgeDirection.UNKNOWN,
            AEApi.instance()
                .definitions()
                .parts()
                .cableGlass()
                .stack(AEColor.Transparent, 1));
        TestWorldFixtures.place(world, SUPPORT_X, Y, Z, Blocks.stone, 0);
        TestWorldFixtures.place(world, CORE_FIRST_X, Y, Z - 1, Blocks.stone, 0);
        protection = new LandProtection(actor);
        MinecraftForge.EVENT_BUS.register(protection);
        terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        ctx.event("swap_scope", "Server item callbacks with a non-OP survival actor; no client, Netty or GUI proof");
    }

    @Override
    public void tick(TestContext ctx) {
        NativeSecurityStationSupport.power(controller);
        if (stage == 0) {
            if (!ItemNetworkQuantumTerminal.isControllerActive(controller) || !fiberFirst.container.isInWorld()
                || !coreFirst.container.isInWorld()
                || !occupied.container.isInWorld()) return;
            useTerminal(ctx, CONTROLLER_X, Z, false);
            require(ctx, ItemNetworkQuantumTerminal.isBound(terminal), "Controller click bound the terminal");
            require(ctx, QuantumTerminalAccess.validate(actor, terminal), "The bound terminal is usable");
            heldBeforeSwap = terminal.copy();
            stage = 1;
            return;
        }
        if (stage == 1) {
            IPart ordinaryCenter = occupied.bus.getPart(ForgeDirection.UNKNOWN);
            useTerminal(ctx, OCCUPIED_X, Z, false);
            require(
                ctx,
                occupied.bus.getPart(ForgeDirection.UNKNOWN) == ordinaryCenter,
                "An occupied center remains the same part");
            require(
                ctx,
                ctx.world()
                    .isAirBlock(OCCUPIED_X, Y, Z + 1),
                "Occupied bus did not create a second host");
            assertPartsAndInventory(ctx, occupied);

            protection.denyPlacement = true;
            useTerminal(ctx, FIBER_FIRST_X, Z, false);
            expectMessage(ctx, "gtswn.chat.quantum.no_permission");
            require(
                ctx,
                fiberFirst.bus.getPart(ForgeDirection.UNKNOWN) == null,
                "Denied in-place install left the center empty");
            assertPartsAndInventory(ctx, fiberFirst);
            useTerminal(ctx, SUPPORT_X, Z, false);
            expectMessage(ctx, "gtswn.chat.quantum.no_permission");
            requireVacant(ctx, SUPPORT_X, Y, NEW_HOST_Z);
            protection.denyPlacement = false;

            assertBindingRollback(ctx, FIBER_FIRST_X);
            require(
                ctx,
                fiberFirst.bus.getPart(ForgeDirection.UNKNOWN) == null,
                "Rollback removed the tentative center");
            assertPartsAndInventory(ctx, fiberFirst);
            assertBindingRollback(ctx, SUPPORT_X);
            requireVacant(ctx, SUPPORT_X, Y, NEW_HOST_Z);

            useTerminal(ctx, FIBER_FIRST_X, Z, false);
            expectMessage(ctx, "gtswn.chat.quantum.swap_done");
            assertInstalled(ctx, fiberFirst);
            QuantumNodePart first = QuantumNodePart.centerOf(fiberFirst.bus);
            useTerminal(ctx, FIBER_FIRST_X, Z, false);
            require(ctx, QuantumNodePart.centerOf(fiberFirst.bus) == first, "Repeated placement kept the same center");
            requireVacant(ctx, FIBER_FIRST_X, Y, Z + 1);

            useTerminal(ctx, CORE_FIRST_X, Z - 1, false);
            expectMessage(ctx, "gtswn.chat.quantum.swap_done");
            assertInstalled(ctx, coreFirst);
            addFiber(ctx, coreFirst.bus, CORE_FIRST_X);
            coreFirst.parts[ForgeDirection.UP.ordinal()] = coreFirst.bus.getPart(ForgeDirection.UP);
            assertInstalled(ctx, coreFirst);

            useTerminal(ctx, SUPPORT_X, Z, false);
            expectMessage(ctx, "gtswn.chat.quantum.node_placed");
            require(
                ctx,
                ctx.world()
                    .getTileEntity(SUPPORT_X, Y, NEW_HOST_Z) instanceof TileCableBus,
                "Terminal creates a native host at the clicked face offset");
            require(
                ctx,
                QuantumNodePart.centerOf(
                    ctx.world()
                        .getTileEntity(SUPPORT_X, Y, NEW_HOST_Z))
                    != null,
                "New host contains a real quantum center");
            stage = 2;
            return;
        }
        assertInstalled(ctx, fiberFirst);
        assertInstalled(ctx, coreFirst);
        protection.denyRemoval = true;
        useTerminal(ctx, FIBER_FIRST_X, Z, true);
        expectMessage(ctx, "gtswn.chat.quantum.no_permission");
        assertInstalled(ctx, fiberFirst);
        protection.denyRemoval = false;

        useTerminal(ctx, FIBER_FIRST_X, Z, true);
        expectMessage(ctx, "gtswn.chat.quantum.node_destroyed");
        require(ctx, fiberFirst.bus.getPart(ForgeDirection.UNKNOWN) == null, "Terminal removed just the center");
        assertPartsAndInventory(ctx, fiberFirst);
        useTerminal(ctx, SUPPORT_X, NEW_HOST_Z, true);
        expectMessage(ctx, "gtswn.chat.quantum.node_destroyed");
        requireVacant(ctx, SUPPORT_X, Y, NEW_HOST_Z);
        require(ctx, noDrops(ctx.world(), SUPPORT_X), "Removing the sole center did not drop a core");
        assertHeldTerminal(ctx);
        ctx.pass(
            "Native center addition and removal preserved the host, side parts, inventory, and terminal; both Quartz Fiber placement orders succeeded");
    }

    private HostFixture prepareBus(TestContext ctx, int x, boolean withQuartzFiber) {
        WorldServer world = ctx.world();
        ItemStack multipart = AEApi.instance()
            .definitions()
            .blocks()
            .multiPart()
            .maybeStack(1)
            .get();
        TileCableBus bus = (TileCableBus) TestWorldFixtures.aeOwnedBlock(world, x, Y, Z, multipart, actor);
        addPart(
            ctx,
            bus,
            x,
            CLICK_FACE,
            AEApi.instance()
                .definitions()
                .parts()
                .storageBus()
                .maybeStack(1)
                .get());
        IPart storage = bus.getPart(CLICK_FACE);
        ((IPriorityHost) storage).setPriority(702);
        ((IUpgradeableHost) storage).getInventoryByName("upgrades")
            .setInventorySlotContents(
                0,
                AEApi.instance()
                    .definitions()
                    .materials()
                    .cardCapacity()
                    .maybeStack(1)
                    .get());
        addPart(
            ctx,
            bus,
            x,
            ForgeDirection.NORTH,
            AEApi.instance()
                .definitions()
                .parts()
                .iface()
                .maybeStack(1)
                .get());
        ISegmentedInventory iface = (ISegmentedInventory) bus.getPart(ForgeDirection.NORTH);
        iface.getInventoryByName("config")
            .setInventorySlotContents(0, marker());
        iface.getInventoryByName("storage")
            .setInventorySlotContents(0, marker());
        if (withQuartzFiber) addFiber(ctx, bus, x);
        require(ctx, bus.getPart(ForgeDirection.UNKNOWN) == null, "Original native bus has no center cable");
        return new HostFixture(world, x, bus);
    }

    private static ItemStack marker() {
        return new ItemStack(Items.redstone, 8);
    }

    private void addFiber(TestContext ctx, TileCableBus bus, int x) {
        addPart(
            ctx,
            bus,
            x,
            ForgeDirection.UP,
            AEApi.instance()
                .definitions()
                .parts()
                .quartzFiber()
                .maybeStack(1)
                .get());
        require(
            ctx,
            bus.getPart(ForgeDirection.UP) instanceof PartQuartzFiber,
            "Original host has real AE2 Quartz Fiber");
    }

    private void addPart(TestContext ctx, TileCableBus bus, int x, ForgeDirection side, ItemStack stack) {
        positionActor(x);
        int slot = actor.inventory.currentItem;
        ItemStack previous = actor.getHeldItem();
        actor.inventory.setInventorySlotContents(slot, stack);
        try {
            require(
                ctx,
                PartPlacement.tryPlace(stack, actor, ctx.world(), x, Y, Z, side, bus) && stack.stackSize == 0
                    && actor.getHeldItem() == null
                    && bus.getPart(side) instanceof AEBasePart,
                "Native AE2 part placed on " + side + " and consumed from the active slot");
        } finally {
            actor.inventory.setInventorySlotContents(slot, previous);
        }
    }

    private void useTerminal(TestContext ctx, int x, int z, boolean sneaking) {
        actor.setPosition(x + .5, Y, z + 2.5);
        actor.setSneaking(sneaking);
        actor.inventory.setInventorySlotContents(0, terminal);
        actor.clearMessages();
        // This enters the normal Forge right-click and onItemUseFirst path, not the swap helper directly.
        require(
            ctx,
            actor.theItemInWorldManager
                .activateBlockOrUseItem(actor, ctx.world(), terminal, x, Y, z, CLICK_FACE.ordinal(), .5f, .5f, 1f),
            "Forge consumed the terminal interaction at x=" + x + ", z=" + z);
    }

    private void assertBindingRollback(TestContext ctx, int x) {
        protection.revokeBinding = true;
        try {
            useTerminal(ctx, x, Z, false);
            expectMessage(ctx, "gtswn.chat.quantum.swap_failed");
        } finally {
            protection.revokeBinding = false;
            terminal.setTagCompound(
                (NBTTagCompound) heldBeforeSwap.getTagCompound()
                    .copy());
        }
    }

    private void positionActor(int x) {
        actor.setPosition(x + .5, Y, Z + 2.5);
        actor.setSneaking(false);
    }

    private void expectMessage(TestContext ctx, String key, Object... args) {
        String expected = StatCollector.translateToLocalFormatted(key, args);
        ctx.event("swap_feedback", key + ": " + actor.messages());
        require(
            ctx,
            actor.messages()
                .stream()
                .anyMatch(message -> message.endsWith(" | " + expected)),
            "Actual item interaction reported " + key);
    }

    private void assertInstalled(TestContext ctx, HostFixture fixture) {
        QuantumNodePart center = QuantumNodePart.centerOf(fixture.bus);
        TileEntityNetworkQuantumNode node = center == null ? null : center.quantumNode();
        require(
            ctx,
            node != null && node.hasAnchor()
                && node.getAnchorX() == CONTROLLER_X
                && node.getAnchorY() == Y
                && node.getAnchorZ() == Z
                && actor.getUniqueID()
                    .toString()
                    .equals(node.getPlacerUUID()),
            "Native center received the terminal binding and owner");
        if (fixture.bus.getPart(ForgeDirection.UP) instanceof PartQuartzFiber fiber) {
            IGridNode local = center.getGridNode();
            IGridNode inner = fiber.getGridNode();
            IGridNode outer = fiber.getExternalFacingNode();
            require(
                ctx,
                local != null && inner != null
                    && outer != null
                    && local.getGrid() == inner.getGrid()
                    && local.getGrid() != outer.getGrid(),
                "Center connects only to the Quartz Fiber's inner grid");
        }
        assertPartsAndInventory(ctx, fixture);
    }

    private void assertPartsAndInventory(TestContext ctx, HostFixture fixture) {
        WorldServer world = ctx.world();
        require(
            ctx,
            world.getBlock(fixture.x, Y, Z) == fixture.block && world.getBlockMetadata(fixture.x, Y, Z) == fixture.meta
                && world.getTileEntity(fixture.x, Y, Z) == fixture.bus
                && !fixture.bus.isInvalid()
                && fixture.bus.getCableBus() == fixture.container
                && fixture.container.getTile() == fixture.bus,
            "Native block, tile and container kept their identity");
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            IPart part = fixture.parts[side.ordinal()];
            require(
                ctx,
                fixture.container.getPart(side) == part
                    && (part == null || ((AEBasePart) part).getTile() == fixture.bus),
                "Original part and host preserved at " + side);
        }
        IPart storage = fixture.parts[CLICK_FACE.ordinal()];
        ISegmentedInventory iface = (ISegmentedInventory) fixture.parts[ForgeDirection.NORTH.ordinal()];
        require(ctx, ((IPriorityHost) storage).getPriority() == 702, "Storage bus retained its priority");
        require(
            ctx,
            ((IUpgradeableHost) storage).getInstalledUpgrades(Upgrades.CAPACITY) == 1,
            "Storage bus retained its capacity upgrade");
        require(
            ctx,
            ItemStack.areItemStacksEqual(
                marker(),
                iface.getInventoryByName("config")
                    .getStackInSlot(0)),
            "ME interface kept its configured stock");
        require(
            ctx,
            ItemStack.areItemStacksEqual(
                marker(),
                iface.getInventoryByName("storage")
                    .getStackInSlot(0)),
            "ME interface kept the actual items in its buffer");
        assertHeldTerminal(ctx);
        require(ctx, noDrops(world, fixture.x), "No item drops appeared near the bus");
    }

    private void assertHeldTerminal(TestContext ctx) {
        require(
            ctx,
            actor.getHeldItem() == terminal && ItemStack.areItemStacksEqual(terminal, heldBeforeSwap),
            "Held terminal, count and NBT are unchanged");
    }

    private static void requireVacant(TestContext ctx, int x, int y, int z) {
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, y, z)
                && ctx.world()
                    .getTileEntity(x, y, z) == null,
            "Vacant issue #143 fixture space required at " + x + "," + y + "," + z);
    }

    private static boolean noDrops(WorldServer world, int x) {
        return world
            .getEntitiesWithinAABB(
                EntityItem.class,
                AxisAlignedBB.getBoundingBox(x - 1, Y - 1, Z - 1, x + 2, Y + 2, Z + 3))
            .isEmpty();
    }

    private static void require(TestContext ctx, boolean condition, String detail) {
        TestWorldFixtures.require(ctx, condition, detail);
    }

    @Override
    public void cleanup(TestContext ctx) {
        if (protection != null) MinecraftForge.EVENT_BUS.unregister(protection);
        protection = null;
        if (actor != null) actor.inventory.clearInventory(null, -1);
        actor = null;
        controller = null;
        terminal = heldBeforeSwap = null;
        fiberFirst = coreFirst = occupied = null;
        // Retain only this run's fixtures for inspection; never clear the surrounding test world.
    }

    public static final class LandProtection {

        private final RecordingActor actor;
        boolean denyPlacement, denyRemoval, revokeBinding;

        LandProtection(RecordingActor actor) {
            this.actor = actor;
        }

        @SubscribeEvent
        public void onPlacement(BlockEvent.PlaceEvent event) {
            if (event.player != actor) return;
            if (denyPlacement) event.setCanceled(true);
            if (revokeBinding) event.itemInHand.setTagCompound(null);
        }

        @SubscribeEvent
        public void onRemoval(BlockEvent.BreakEvent event) {
            if (denyRemoval && event.getPlayer() == actor) event.setCanceled(true);
        }
    }

    private static final class HostFixture {

        final int x, meta;
        final Block block;
        final TileCableBus bus;
        final CableBusContainer container;
        final IPart[] parts = new IPart[ForgeDirection.VALID_DIRECTIONS.length];

        HostFixture(WorldServer world, int x, TileCableBus bus) {
            this.x = x;
            this.bus = bus;
            this.block = world.getBlock(x, Y, Z);
            this.meta = world.getBlockMetadata(x, Y, Z);
            this.container = bus.getCableBus();
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                parts[side.ordinal()] = bus.getPart(side);
            }
        }
    }
}
