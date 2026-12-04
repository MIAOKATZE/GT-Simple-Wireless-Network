// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.client.C0BPacketEntityAction;
import net.minecraft.network.play.server.S09PacketHeldItemChange;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.BlockEvent;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumNetworkColorRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.util.PlayerRequestQueue;
import com.miaokatze.gtswn.network.PacketQuantumTerminalSwapBus;

import appeng.api.AEApi;
import appeng.api.implementations.IUpgradeableHost;
import appeng.api.implementations.tiles.ISegmentedInventory;
import appeng.api.parts.IFacadePart;
import appeng.api.parts.IPart;
import appeng.api.parts.PartItemStack;
import appeng.api.parts.SelectedPart;
import appeng.core.sync.AppEngPacketHandlerBase.PacketTypes;
import appeng.helpers.IPriorityHost;
import appeng.items.parts.ItemFacade;
import appeng.parts.CableBusContainer;
import appeng.parts.networking.PartQuartzFiber;
import appeng.tile.AEBaseTile;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.util.LookDirection;
import appeng.util.Platform;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLEmbeddedChannel;
import cpw.mods.fml.common.network.FMLIndexedMessageToMessageCodec;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

/** World results for the program-driven real client, independently of its input and frame report. */
public final class QuantumNativePartsClientScenario implements TestScenario {

    public static final String ID = "quantum.native_parts_client";
    public static final String RUN_MARKER = "GTSWN_NativeParts_Run", STEP_MARKER = "GTSWN_NativeParts_Step";
    public static final String READY_MARKER = "GTSWN_NativeParts_ServerPose";
    public static final int X = 24, Y = TestWorldFixtures.Y, Z = -24, CONTROLLER_X = X - 4;
    private static final String BACKUP = "GTSWN_NativeParts_Backup", OBSERVER = "gtswn-native-parts-server-observer";

    public enum Step {

        BIND(0, false, CONTROLLER_X + .5, Z + 3.1, CONTROLLER_X + .5, .5, Z + .5, ForgeDirection.UNKNOWN),
        PLACE(0, false, X + 2.6, Z + 2.3, X + .93, .5, Z + .65, ForgeDirection.EAST),
        FACADE(1, false, X + .5, Z - 2.6, X + .5, .5, Z + .45, ForgeDirection.UNKNOWN),
        BUS(2, true, X + 2.6, Z - 1.4, X + .93, .5, Z + .35, ForgeDirection.EAST),
        CORE(2, true, X + .5, Z + 3.1, X + .5, .5, Z + .5, ForgeDirection.UNKNOWN),
        FIBER(2, true, X + .5, Z + 3.1, X + .5, .85, Z + .5, ForgeDirection.UP),
        INTERFACE(2, true, X - 2.6, Z + .5, X + .15, .5, Z + .5, ForgeDirection.WEST),
        DONE(2, false, X - 2.6, Z + .5, X + .5, .5, Z + .5, ForgeDirection.UNKNOWN);

        public final int slot;
        public final boolean sneak;
        public final double cameraX, cameraZ, aimX, aimY, aimZ;
        public final ForgeDirection side;

        Step(int slot, boolean sneak, double cameraX, double cameraZ, double aimX, double aimHeight, double aimZ,
            ForgeDirection side) {
            this.slot = slot;
            this.sneak = sneak;
            this.cameraX = cameraX;
            this.cameraZ = cameraZ;
            this.aimX = aimX;
            this.aimY = Y + aimHeight;
            this.aimZ = aimZ;
            this.side = side;
        }
    }

    private final AtomicInteger decodedPlacementPackets = new AtomicInteger();
    private final AtomicInteger sneakStarts = new AtomicInteger(), sneakStops = new AtomicInteger();
    private final AtomicInteger aeWrenchPackets = new AtomicInteger(), breaks = new AtomicInteger();
    private final ArrayBlockingQueue<String> packetFacts = new ArrayBlockingQueue<>(32);
    private EntityPlayerMP actor;
    private volatile Object connection;
    private NBTTagCompound original;
    private ItemStack terminal, facadeItem, wrench, capacity;
    private ItemStack[] expectedDrops;
    private TileController controller;
    private TileCableBus host;
    private CableBusContainer container;
    private IPart storage, fiber, iface;
    private QuantumNodePart center;
    private IFacadePart facade;
    private volatile Step step;
    private FMLEmbeddedChannel channel, aeChannel;
    private Channel actorChannel;
    private long doneAt;
    private boolean marksInstalled, listenerRegistered;

    public String id() {
        return ID;
    }

    public String description() {
        return "Real non-OP client places a quantum center and facade, then selects and wrenches native parts with exact drops";
    }

    public boolean includeInAll() {
        return false;
    }

    public int timeoutTicks() {
        return 1500;
    }

    public void start(TestContext ctx) {
        TestWorldFixtures.requireTestWorld(ctx.world());
        decodedPlacementPackets.set(0);
        sneakStarts.set(0);
        sneakStops.set(0);
        aeWrenchPackets.set(0);
        packetFacts.clear();
        breaks.set(0);
        step = null;
        for (Object candidate : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            if (candidate instanceof EntityPlayerMP player && !(player instanceof FakePlayer)) {
                require(ctx, actor == null, "Exactly one actual actor online");
                actor = player;
            }
        }
        require(
            ctx,
            actor != null && !actor.canCommandSenderUseCommand(2, "gtswn")
                && !actor.canCommandSenderUseCommand(4, "gtswn"),
            "Actual TCP actor is non-OP");
        require(
            ctx,
            actor.theItemInWorldManager.getGameType() == WorldSettings.GameType.SURVIVAL,
            "Actual actor is in survival mode");
        require(
            ctx,
            !actor.playerNetServerHandler.netManager.isLocalChannel()
                && actor.playerNetServerHandler.netManager.getSocketAddress() instanceof InetSocketAddress,
            "Actual peer uses a TCP socket");
        require(ctx, actor.inventory.getItemStack() == null && !TestUiKit.hasBackup(actor), "No other actor fixture");
        require(
            ctx,
            !QuantumSafetyClientScenario.persisted(actor)
                .hasKey(BACKUP),
            "No actor recovery pending");
        require(
            ctx,
            ctx.world()
                .isAirBlock(X, Y, Z)
                && ctx.world()
                    .isAirBlock(CONTROLLER_X, Y, Z)
                && items(ctx.world()).isEmpty(),
            "Owned fixture coordinates and drop area are clear");
        ctx.result.actor = "actual TCP non-OP survival actor UUID=" + actor.getUniqueID();
        ctx.result.actorLevel2 = false;
        ctx.result.actorLevel4 = false;
        connection = actor.playerNetServerHandler;
        backup(ctx);
        marksInstalled = true;
        controller = (TileController) TestWorldFixtures.aeOwnedBlock(
            ctx.world(),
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
        host = (TileCableBus) TestWorldFixtures.aeOwnedBlock(
            ctx.world(),
            X,
            Y,
            Z,
            AEApi.instance()
                .definitions()
                .blocks()
                .multiPart()
                .maybeStack(1)
                .get(),
            actor);
        container = host.getCableBus();
        storage = add(
            ctx,
            AEApi.instance()
                .definitions()
                .parts()
                .storageBus()
                .maybeStack(1)
                .get(),
            ForgeDirection.EAST);
        fiber = add(
            ctx,
            AEApi.instance()
                .definitions()
                .parts()
                .quartzFiber()
                .maybeStack(1)
                .get(),
            ForgeDirection.UP);
        iface = add(
            ctx,
            AEApi.instance()
                .definitions()
                .parts()
                .iface()
                .maybeStack(1)
                .get(),
            ForgeDirection.WEST);
        capacity = AEApi.instance()
            .definitions()
            .materials()
            .cardCapacity()
            .maybeStack(1)
            .get();
        ((IPriorityHost) storage).setPriority(702);
        ((IUpgradeableHost) storage).getInventoryByName("upgrades")
            .setInventorySlotContents(0, capacity.copy());
        ISegmentedInventory buffers = (ISegmentedInventory) iface;
        buffers.getInventoryByName("config")
            .setInventorySlotContents(0, stock());
        buffers.getInventoryByName("storage")
            .setInventorySlotContents(0, stock());
        ItemFacade item = (ItemFacade) AEApi.instance()
            .definitions()
            .items()
            .facade()
            .maybeItem()
            .get();
        facadeItem = item.createFacadeForItem(new ItemStack(Blocks.stone), false);
        require(ctx, facadeItem != null, "Native stone facade is available");
        wrench = AEApi.instance()
            .definitions()
            .items()
            .certusQuartzWrench()
            .maybeStack(1)
            .get();
        terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        observeTransport(ctx);
    }

    private void backup(TestContext ctx) {
        actor.closeScreen();
        original = new NBTTagCompound();
        original.setString("Run", ctx.runId());
        original.setInteger("Dimension", actor.dimension);
        original.setInteger("Slot", actor.inventory.currentItem);
        original.setDouble("X", actor.posX);
        original.setDouble("Y", actor.posY);
        original.setDouble("Z", actor.posZ);
        original.setFloat("Yaw", actor.rotationYaw);
        original.setFloat("Pitch", actor.rotationPitch);
        original.setBoolean("Sneak", actor.isSneaking());
        for (int slot = 0; slot < 3; slot++) {
            ItemStack stack = actor.inventory.mainInventory[slot];
            if (stack != null) original.setTag("Slot" + slot, stack.writeToNBT(new NBTTagCompound()));
        }
        QuantumSafetyClientScenario.persisted(actor)
            .setTag(BACKUP, original.copy());
        QuantumSafetyClientScenario.save(actor);
    }

    private void observeTransport(TestContext ctx) {
        channel = NetworkRegistry.INSTANCE.getChannel("gtswn", Side.SERVER);
        ChannelHandlerContext codec = channel == null ? null
            : channel.pipeline()
                .context(FMLIndexedMessageToMessageCodec.class);
        require(ctx, codec != null, "Native GTSWN server decoder is present");
        channel.pipeline()
            .addAfter(codec.name(), OBSERVER, new ChannelInboundHandlerAdapter() {

                @Override
                public void channelRead(ChannelHandlerContext ctx, Object message) {
                    if (message instanceof PacketQuantumTerminalSwapBus && ctx.channel()
                        .attr(NetworkRegistry.NET_HANDLER)
                        .get() == connection) {
                        decodedPlacementPackets.incrementAndGet();
                    }
                    ctx.fireChannelRead(message);
                }
            });
        actorChannel = actor.playerNetServerHandler.netManager.channel();
        actorChannel.pipeline()
            .addBefore("packet_handler", OBSERVER, new ChannelInboundHandlerAdapter() {

                @Override
                public void channelRead(ChannelHandlerContext ctx, Object message) {
                    if (message instanceof C0BPacketEntityAction action) {
                        if (action.func_149513_d() == 1) sneakStarts.incrementAndGet();
                        if (action.func_149513_d() == 2) sneakStops.incrementAndGet();
                    }
                    ctx.fireChannelRead(message);
                }
            });
        aeChannel = NetworkRegistry.INSTANCE.getChannel("AE2", Side.SERVER);
        require(ctx, aeChannel != null, "Native AE2 server packet channel is present");
        aeChannel.pipeline()
            .addFirst(OBSERVER, new ChannelInboundHandlerAdapter() {

                @Override
                public void channelRead(ChannelHandlerContext ctx, Object message) {
                    if (message instanceof FMLProxyPacket packet && packet.handler() == connection) {
                        ByteBuf bytes = packet.payload();
                        int start = bytes.readerIndex();
                        if (bytes.readableBytes() >= 19
                            && bytes.getInt(start) == PacketTypes.PACKET_PART_INTERACTION.ordinal()
                            && bytes.getBoolean(start + 18)) {
                            aeWrenchPackets.incrementAndGet();
                            packetFacts.offer(
                                "AE2 wrench packet at " + step
                                    + " x="
                                    + bytes.getInt(start + 4)
                                    + " y="
                                    + bytes.getInt(start + 8)
                                    + " z="
                                    + bytes.getInt(start + 12)
                                    + " side="
                                    + ForgeDirection.getOrientation(bytes.getUnsignedByte(start + 16))
                                    + " part="
                                    + bytes.getBoolean(start + 17)
                                    + " C0B start/stop="
                                    + sneakStarts.get()
                                    + "/"
                                    + sneakStops.get());
                        }
                    }
                    ctx.fireChannelRead(message);
                }
            });
        MinecraftForge.EVENT_BUS.register(this);
        listenerRegistered = true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onBreak(BlockEvent.BreakEvent event) {
        if (actor == null || event.getPlayer() != actor
            || event.world != actor.worldObj
            || event.x != X
            || event.y != Y
            || event.z != Z) return;
        packetFacts.offer("Native BreakEvent at " + step + " canceled=" + event.isCanceled());
        if (!event.isCanceled()) breaks.incrementAndGet();
    }

    private IPart add(TestContext ctx, ItemStack part, ForgeDirection side) {
        require(ctx, host.addPart(part, side, actor) == side, "Native fixture part installed at " + side);
        return host.getPart(side);
    }

    private void recordTransport(TestContext ctx) {
        for (String fact; (fact = packetFacts.poll()) != null;) ctx.event("native_wrench_input", fact);
    }

    private void observeWrenchPose(TestContext ctx, boolean signalClient) {
        WorldServer world = ctx.world();
        boolean sameWorld = actor.worldObj == world;
        boolean sneaking = actor.isSneaking();
        float eyeY = (float) (actor.posY + actor.getEyeHeight() - (sneaking ? .08F : 0));
        LookDirection look = Platform.getPlayerRay(actor, eyeY);
        MovingObjectPosition hit = sameWorld ? world.rayTraceBlocks(look.getA(), look.getB(), false) : null;
        boolean hitHost = host != null && hit != null
            && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
            && hit.blockX == X
            && hit.blockY == Y
            && hit.blockZ == Z
            && world.getTileEntity(X, Y, Z) == host;
        SelectedPart actual = hitHost ? host.selectPart(hit.hitVec.addVector(-X, -Y, -Z)) : new SelectedPart();
        ItemStack held = actor.getHeldItem();
        boolean nativeTool = held == wrench && Platform.isWrench(actor, held, X, Y, Z);
        boolean editable = hitHost && world.canMineBlock(actor, X, Y, Z)
            && actor.canPlayerEdit(X, Y, Z, hit.sideHit, held);
        boolean ready = sneaking && nativeTool
            && editable
            && actual.part != null
            && actual.side == step.side
            && actual.part == host.getPart(step.side);
        if (signalClient && !ready) return;
        ctx.event(
            "native_wrench_pose",
            "step=" + step
                + " ready="
                + ready
                + " player="
                + actor.posX
                + ","
                + actor.posY
                + ","
                + actor.posZ
                + " eyeY="
                + eyeY
                + " rotation="
                + actor.rotationYaw
                + ","
                + actor.rotationPitch
                + " heldSlot="
                + actor.inventory.currentItem
                + " nativeWrench="
                + nativeTool
                + " sneaking="
                + sneaking
                + " selectedSide="
                + actual.side
                + " part="
                + actual.part
                + " editable="
                + editable
                + " ray="
                + hit
                + " C0B start/stop="
                + sneakStarts.get()
                + "/"
                + sneakStops.get()
                + " wrenchPackets="
                + aeWrenchPackets.get()
                + " acceptedBreakEvents="
                + breaks);
        if (signalClient) {
            terminal.getTagCompound()
                .setString(READY_MARKER, step.name());
            sync();
        }
    }

    public void tick(TestContext ctx) {
        if (!PlayerRequestQueue.isOnline(actor) || actor.playerNetServerHandler != connection
            || actor.canCommandSenderUseCommand(2, "gtswn")
            || actor.canCommandSenderUseCommand(4, "gtswn")) {
            throw new IllegalStateException("Original actor and TCP connection must remain non-OP");
        }
        NativeSecurityStationSupport.power(controller);
        recordTransport(ctx);
        if (step == null) {
            if (!container.isInWorld() || !ItemNetworkQuantumTerminal.isControllerActive(controller)) return;
            actor.inventory.mainInventory[0] = terminal;
            actor.inventory.mainInventory[1] = facadeItem.copy();
            actor.inventory.mainInventory[2] = wrench;
            advance(ctx, Step.BIND);
            return;
        }
        if (step.sneak && !step.name()
            .equals(
                terminal.getTagCompound()
                    .getString(READY_MARKER))) {
            observeWrenchPose(ctx, true);
        }
        switch (step) {
            case BIND -> {
                if (!ItemNetworkQuantumTerminal.isBound(terminal)) return;
                int[] anchor = ItemNetworkQuantumTerminal.getAnchor(terminal);
                require(
                    ctx,
                    anchor[0] == ctx.world().provider.dimensionId && anchor[1] == CONTROLLER_X
                        && anchor[2] == Y
                        && anchor[3] == Z,
                    "Client bound the terminal to the actual controller");
                advance(ctx, Step.PLACE);
            }
            case PLACE -> {
                center = QuantumNodePart.centerOf(host);
                if (center == null) return;
                require(ctx, decodedPlacementPackets.get() == 1, "One decoded packet 13 from the actual actor");
                require(
                    ctx,
                    center.quantumNode()
                        .hasAnchor()
                        && center.quantumNode()
                            .getPlacerUUID()
                            .equals(
                                actor.getUniqueID()
                                    .toString()),
                    "Terminal binding and actual actor owner in native center");
                assertHost(ctx, true, true, true);
                require(
                    ctx,
                    center.getGridNode() != null && fiber instanceof PartQuartzFiber quartz
                        && quartz.getGridNode() != null
                        && quartz.getExternalFacingNode() != null
                        && center.getGridNode()
                            .getGrid()
                            == quartz.getGridNode()
                                .getGrid()
                        && center.getGridNode()
                            .getGrid()
                            != quartz.getExternalFacingNode()
                                .getGrid(),
                    "Quantum center connects only to Quartz Fiber inner grid");
                require(
                    ctx,
                    actor.inventory.mainInventory[0] == terminal && terminal.stackSize == 1
                        && items(ctx.world()).isEmpty(),
                    "Terminal remained reusable and placement made no item drops");
                advance(ctx, Step.FACADE);
            }
            case FACADE -> {
                facade = host.getFacadeContainer()
                    .getFacade(ForgeDirection.NORTH);
                if (facade == null) return;
                require(ctx, actor.inventory.mainInventory[1] == null, "Native survival placement consumed one facade");
                assertHost(ctx, true, true, true);
                advance(ctx, Step.BUS);
            }
            case BUS -> {
                if (host.getPart(ForgeDirection.EAST) != null) return;
                require(
                    ctx,
                    breaks.get() == 1 && host.getFacadeContainer()
                        .getFacade(ForgeDirection.NORTH) == facade,
                    "Storage bus wrench event kept the original facade");
                assertHost(ctx, true, false, true);
                requireDrops(ctx);
                advance(ctx, Step.CORE);
            }
            case CORE -> {
                if (host.getPart(ForgeDirection.UNKNOWN) != null) return;
                require(
                    ctx,
                    breaks.get() == 2 && host.getFacadeContainer()
                        .getFacade(ForgeDirection.NORTH) == null,
                    "Center wrench event removed the unsupported facade");
                assertHost(ctx, false, false, true);
                requireDrops(ctx);
                advance(ctx, Step.FIBER);
            }
            case FIBER -> {
                if (host.getPart(ForgeDirection.UP) != null) return;
                require(ctx, breaks.get() == 3, "Fiber removal used the native wrench event");
                assertHost(ctx, false, false, false);
                requireDrops(ctx);
                advance(ctx, Step.INTERFACE);
            }
            case INTERFACE -> {
                if (!ctx.world()
                    .isAirBlock(X, Y, Z)) return;
                require(
                    ctx,
                    breaks.get() == 4 && ctx.world()
                        .getTileEntity(X, Y, Z) == null,
                    "Wrenching the last side part removed the empty host");
                requireDrops(ctx);
                require(
                    ctx,
                    actor.inventory.mainInventory[2] == wrench && wrench.stackSize == 1,
                    "Native AE wrench survived the sequence");
                ctx.result.transport = "real TCP peer: decoded GTSWN packet 13 and four native AE BreakEvents";
                advance(ctx, Step.DONE);
                doneAt = ctx.tick();
            }
            case DONE -> {
                if (ctx.tick() - doneAt >= 60) ctx.pass(
                    "Native placement and four targeted wrench removals preserved other parts and produced exact drops");
            }
        }
    }

    private void advance(TestContext ctx, Step next) {
        if (next.sneak) expectedDrops = snapshotDrops(ctx, next);
        step = next;
        if (!terminal.hasTagCompound()) terminal.setTagCompound(new NBTTagCompound());
        terminal.getTagCompound()
            .setString(RUN_MARKER, ctx.runId());
        terminal.getTagCompound()
            .setString(STEP_MARKER, next.name());
        terminal.getTagCompound()
            .removeTag(READY_MARKER);
        QuantumSafetyClientScenario.transfer(actor, ctx.world(), next.cameraX, Y, next.cameraZ, 0, 0);
        sync();
        ctx.event("fixture_step", "run=" + ctx.runId() + " step=" + next.name());
    }

    private ItemStack[] snapshotDrops(TestContext ctx, Step next) {
        // Save the live return stack before a wrench can mutate or detach the targeted part.
        return switch (next) {
            case BUS -> {
                ItemStack part = storage.getItemStack(PartItemStack.Wrench)
                    .copy();
                NBTTagCompound settings = part.getTagCompound();
                require(
                    ctx,
                    settings != null && settings.getInteger("priority") == 702 && settings.hasKey("configManager", 10),
                    "AE2 wrench stack carries configured storage bus settings");
                yield new ItemStack[] { part, capacity.copy() };
            }
            case CORE -> new ItemStack[] { facade.getItemStack()
                .copy() };
            case FIBER -> new ItemStack[] { fiber.getItemStack(PartItemStack.Wrench)
                .copy() };
            case INTERFACE -> new ItemStack[] { iface.getItemStack(PartItemStack.Wrench)
                .copy(), stock() };
            default -> throw new IllegalArgumentException("Not a wrench step: " + next);
        };
    }

    private void assertHost(TestContext ctx, boolean keepCore, boolean keepStorage, boolean keepFiber) {
        require(
            ctx,
            ctx.world()
                .getTileEntity(X, Y, Z) == host && host.getCableBus() == container
                && host.getPart(ForgeDirection.UNKNOWN) == (keepCore ? center : null)
                && host.getPart(ForgeDirection.EAST) == (keepStorage ? storage : null)
                && host.getPart(ForgeDirection.UP) == (keepFiber ? fiber : null)
                && host.getPart(ForgeDirection.WEST) == iface,
            "Same native host, container and untargeted parts at " + step);
        ISegmentedInventory buffers = (ISegmentedInventory) iface;
        require(
            ctx,
            ItemStack.areItemStacksEqual(
                stock(),
                buffers.getInventoryByName("config")
                    .getStackInSlot(0))
                && ItemStack.areItemStacksEqual(
                    stock(),
                    buffers.getInventoryByName("storage")
                        .getStackInSlot(0)),
            "Original interface config and eight-item buffer preserved at " + step);
        if (keepStorage) require(
            ctx,
            ((IPriorityHost) storage).getPriority() == 702 && ItemStack.areItemStacksEqual(
                capacity,
                ((IUpgradeableHost) storage).getInventoryByName("upgrades")
                    .getStackInSlot(0)),
            "Storage bus priority and upgrade preserved at " + step);
    }

    private static ItemStack stock() {
        return new ItemStack(Items.redstone, 8);
    }

    @SuppressWarnings("unchecked")
    private static List<EntityItem> items(WorldServer world) {
        return world.getEntitiesWithinAABB(
            EntityItem.class,
            AxisAlignedBB.getBoundingBox(X - 1, Y - 1, Z - 1, X + 2, Y + 2, Z + 2));
    }

    private void requireDrops(TestContext ctx) {
        List<EntityItem> drops = new ArrayList<>(items(ctx.world()));
        List<String> actual = new ArrayList<>(drops.size());
        for (EntityItem drop : drops) actual.add(describeStack(drop.getEntityItem()));
        List<String> expected = new ArrayList<>(expectedDrops.length);
        for (ItemStack stack : expectedDrops) expected.add(describeStack(stack));
        ctx.event("native_wrench_drops", "step=" + step + " expected=" + expected + " actual=" + actual);
        require(ctx, drops.size() == expectedDrops.length, "Exact number of native drop entities at " + step);
        for (ItemStack stack : expectedDrops) {
            EntityItem match = drops.stream()
                .filter(drop -> ItemStack.areItemStacksEqual(stack, drop.getEntityItem()))
                .findFirst()
                .orElse(null);
            require(ctx, match != null, "Exact native drop stack at " + step + ": " + describeStack(stack));
            drops.remove(match);
            match.setDead();
        }
    }

    private static String describeStack(ItemStack stack) {
        return stack + " NBT=" + stack.getTagCompound();
    }

    private void sync() {
        actor.inventory.markDirty();
        actor.inventoryContainer.detectAndSendChanges();
        actor.sendContainerToPlayer(actor.inventoryContainer);
    }

    public void cleanup(TestContext ctx) {
        recordTransport(ctx);
        if (actor != null && actor.worldObj == ctx.world() && step != null && step.sneak) observeWrenchPose(ctx, false);
        if (listenerRegistered) MinecraftForge.EVENT_BUS.unregister(this);
        listenerRegistered = false;
        if (channel != null && channel.pipeline()
            .get(OBSERVER) != null) channel.pipeline()
                .remove(OBSERVER);
        channel = null;
        if (aeChannel != null && aeChannel.pipeline()
            .get(OBSERVER) != null) aeChannel.pipeline()
                .remove(OBSERVER);
        if (actorChannel != null && actorChannel.pipeline()
            .get(OBSERVER) != null) actorChannel.pipeline()
                .remove(OBSERVER);
        aeChannel = null;
        actorChannel = null;
        try {
            if (marksInstalled) {
                TileEntity tile = ctx.world()
                    .getTileEntity(X, Y, Z);
                if (tile instanceof TileCableBus bus) bus.disableDrops();
                ctx.world()
                    .setBlockToAir(X, Y, Z);
                long anchor = QuantumControllerRegistry.pack(CONTROLLER_X, Y, Z);
                QuantumControllerRegistry registry = QuantumControllerRegistry.get(ctx.world());
                registry.dequantize(anchor);
                if (controller != null) ((AEBaseTile) (TileEntity) controller).disableDrops();
                ctx.world()
                    .setBlockToAir(CONTROLLER_X, Y, Z);
                registry.forgetRemovedControllerHistory(position -> position == anchor);
                QuantumNetworkColorRegistry.get(ctx.world())
                    .forgetColors(position -> position == anchor);
                for (EntityItem drop : items(ctx.world())) drop.setDead();
                require(
                    ctx,
                    ctx.world()
                        .isAirBlock(X, Y, Z)
                        && ctx.world()
                            .isAirBlock(CONTROLLER_X, Y, Z)
                        && items(ctx.world()).stream()
                            .allMatch(drop -> drop.isDead),
                    "Exact owned blocks and drops removed");
            }
        } finally {
            try {
                if (original != null) restore(ctx);
            } finally {
                actor = null;
                original = null;
                marksInstalled = false;
                connection = null;
                controller = null;
                host = null;
            }
        }
    }

    private void restore(TestContext ctx) {
        for (int slot = 0; slot < 3; slot++) {
            actor.inventory.mainInventory[slot] = original.hasKey("Slot" + slot, 10)
                ? ItemStack.loadItemStackFromNBT(original.getCompoundTag("Slot" + slot))
                : null;
        }
        actor.inventory.currentItem = original.getInteger("Slot");
        if (!PlayerRequestQueue.isOnline(actor)) {
            QuantumSafetyClientScenario.save(actor);
            throw new IllegalStateException(
                "Actor disconnected; original hotbar saved and persistent return position retained");
        }
        actor.closeScreen();
        actor.setSneaking(original.getBoolean("Sneak"));
        actor.playerNetServerHandler.sendPacket(new S09PacketHeldItemChange(actor.inventory.currentItem));
        int dimension = original.getInteger("Dimension");
        if (DimensionManager.getWorld(dimension) == null) DimensionManager.initDimension(dimension);
        QuantumSafetyClientScenario.transfer(
            actor,
            DimensionManager.getWorld(dimension),
            original.getDouble("X"),
            original.getDouble("Y"),
            original.getDouble("Z"),
            original.getFloat("Yaw"),
            original.getFloat("Pitch"));
        sync();
        require(
            ctx,
            actor.dimension == dimension && actor.posX == original.getDouble("X")
                && actor.posY == original.getDouble("Y")
                && actor.posZ == original.getDouble("Z")
                && actor.inventory.currentItem == original.getInteger("Slot"),
            "Exact actor dimension, position and selected slot restored");
        for (int slot = 0; slot < 3; slot++) {
            ItemStack restored = actor.inventory.mainInventory[slot];
            require(
                ctx,
                restored == null ? !original.hasKey("Slot" + slot)
                    : original.getCompoundTag("Slot" + slot)
                        .equals(restored.writeToNBT(new NBTTagCompound())),
                "Exact actor inventory restored for slot " + slot);
        }
        QuantumSafetyClientScenario.persisted(actor)
            .removeTag(BACKUP);
        QuantumSafetyClientScenario.save(actor);
    }

    private static void require(TestContext ctx, boolean condition, String detail) {
        TestWorldFixtures.require(ctx, condition, detail);
    }
}
