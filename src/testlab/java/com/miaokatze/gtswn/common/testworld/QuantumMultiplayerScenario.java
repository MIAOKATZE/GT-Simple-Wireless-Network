// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.server.S09PacketHeldItemChange;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ServerChatEvent;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionMembership;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumNetworkSecurityRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;
import com.miaokatze.gtswn.common.quantum.QuantumTerminalAccess;
import com.miaokatze.gtswn.common.quantum.QuantumTerminalRequestQueue;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.config.Config;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.SecurityPermissions;
import appeng.api.implementations.items.IBiometricCard;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.pathing.ControllerState;
import appeng.api.networking.pathing.IPathingGrid;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.parts.IPart;
import appeng.api.storage.ICellInventory;
import appeng.api.storage.ICellInventoryHandler;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEItemStack;
import appeng.container.implementations.ContainerMEMonitorable;
import appeng.core.sync.AppEngPacketHandlerBase.PacketTypes;
import appeng.helpers.MonitorableAction;
import appeng.tile.AEBaseTile;
import appeng.tile.networking.TileCableBus;
import appeng.tile.storage.TileDrive;
import appeng.util.item.AEItemStack;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLEmbeddedChannel;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

/** Two real TCP sessions interact with one stock through distinct quantum terminals and biometric cards. */
public final class QuantumMultiplayerScenario implements TestScenario {

    static final String ID = "quantum.multiplayer_access";
    static final String HELD_ID = "quantum.multiplayer_held_terminal";
    static final String TOPOLOGY_ID = "quantum.multiplayer_stock_topology";
    private static final String BACKUP = "GTSWN_Multiplayer_Backup_v1";
    private static final String OBSERVER = "gtswn-testlab-multiplayer-monitor";
    private static final int Y = TestWorldFixtures.Y, Z = 8, INITIAL = 40;

    private enum Step {

        OPEN(0, 0),
        TAKE_BOTH(1, 1),
        PUT_BOTH(0, 0),
        OPEN_REVOKED(0, 0),
        TAKE_REVOKED(1, 0),
        PUT_OWNER(0, 0),
        OPEN_RESTORED(0, 0),
        TAKE_RESTORED(1, 1),
        PUT_RESTORED(0, 0),
        SUSPEND(0, 0),
        CONFLICT(0, 0),
        RESUME(0, 0),
        TAKE_HELD(0, 1),
        PUT_HELD(0, 0),
        OPEN_FRESH(0, 0),
        TAKE_FRESH(0, 1),
        PUT_FRESH(0, 0);

        final int a, b;

        Step(int a, int b) {
            this.a = a;
            this.b = b;
        }

        MonitorableAction input(boolean first) {
            if (this == PUT_OWNER && !first
                || first && (this == TAKE_HELD || this == PUT_HELD || this == TAKE_FRESH || this == PUT_FRESH))
                return null;
            if (this == CONFLICT && !first) return MonitorableAction.ROLL_UP;
            if (name().startsWith("TAKE")) return MonitorableAction.ROLL_UP;
            if (name().startsWith("PUT")) return MonitorableAction.PICKUP_OR_SET_DOWN;
            return null;
        }
    }

    private final List<TileEntity> placed = new ArrayList<>();
    private final List<Long> introduced = new ArrayList<>();
    private final String selection;
    private final boolean topologyOnly, heldWindow;
    private Participant a, b;
    private TileEntity controller, station, remotePower;
    private TileDrive drive;
    private NativeSecurityStationSupport.RecordingActor owner;
    private ItemStack terminal, peerCard, stockCell;
    private String run;
    private volatile Step step;
    private boolean registered, bound, seeded, hadCards, opened;
    private FMLEmbeddedChannel channel;
    private long began, bothAcknowledged;
    private long conflictSince;
    private Container heldContainer, freshContainer;
    private int heldWindowId;
    private IGrid heldGrid;
    private IGridNode heldRelay;
    private IGridConnection heldUplink, heldBranchA, heldBranchB, heldFaceEdge, heldDriveEdge;
    private String heldGeneration;

    QuantumMultiplayerScenario(String selection) {
        this.selection = selection;
        topologyOnly = TOPOLOGY_ID.equals(selection);
        heldWindow = HELD_ID.equals(selection);
    }

    public String id() {
        return selection;
    }

    static boolean isClientCase(String selection) {
        return ID.equals(selection) || HELD_ID.equals(selection);
    }

    public String description() {
        return topologyOnly ? "Native shared ME drive geometry, channel, power and forty stone for both terminals"
            : heldWindow ? "Two survival clients preserve the peer's open ME terminal across a real anchor pause"
                : "Two simultaneous survival clients take and return shared ME stock across card revocation";
    }

    public boolean includeInAll() {
        return false;
    }

    public int timeoutTicks() {
        return topologyOnly ? 1200 : 7200;
    }

    @Override
    public void start(TestContext ctx) {
        TestWorldFixtures.requireTestWorld(ctx.world());
        require(Config.quantumSafetyEnabled, "Requires global quantum safety enabled");
        a = new Participant("MiaoHostQA", 8);
        b = new Participant("MiaoHostQAPeer", 16);
        run = ctx.runId();
        step = null;
        registered = bound = seeded = hadCards = opened = false;
        controller = station = null;
        remotePower = null;
        drive = null;
        stockCell = null;
        owner = null;
        channel = null;
        heldContainer = freshContainer = null;
        heldGrid = null;
        heldRelay = null;
        heldUplink = heldBranchA = heldBranchB = heldFaceEdge = heldDriveEdge = null;
        conflictSince = -1;
        placed.clear();
        introduced.clear();
        if (!topologyOnly) attachActors(ctx);
        owner = NativeSecurityStationSupport.actor(ctx, "owner");
        owner.setPosition(.5, Y, Z + 2.5);
        var defs = AEApi.instance()
            .definitions();
        controller = place(
            ctx,
            0,
            Z,
            defs.blocks()
                .controller()
                .maybeStack(1)
                .get());
        station = place(
            ctx,
            -1,
            Z,
            defs.blocks()
                .security()
                .maybeStack(1)
                .get());
        place(
            ctx,
            0,
            Z - 1,
            defs.blocks()
                .energyCellCreative()
                .maybeStack(1)
                .get());
        drive = (TileDrive) place(
            ctx,
            a.x - 1,
            Z,
            defs.blocks()
                .drive()
                .maybeStack(1)
                .get());
        stockCell = defs.items()
            .cell1k()
            .maybeStack(1)
            .get();
        require(
            cellInventory(stockCell).injectItems(
                AEItemStack.create(new ItemStack(Blocks.stone, INITIAL)),
                Actionable.MODULATE,
                new PlayerSource(owner, null)) == null,
            "The original empty 1k cell accepts all forty stone before installation");
        require(physicalStock() == INITIAL, "Reopening the unmounted cell returns exactly forty stone");
        drive.setInventorySlotContents(0, stockCell);
        a.placeCenter(ctx, placed);
        b.placeCenter(ctx, placed);
        if (heldWindow) {
            remotePower = place(
                ctx,
                a.x,
                Z - 1,
                defs.blocks()
                    .energyCellCreative()
                    .maybeStack(1)
                    .get());
        }
        if (topologyOnly) {
            ctx.result.transport = "Native dedicated server with two physical terminal parts and one shared cell";
            return;
        }
        channel = NetworkRegistry.INSTANCE.getChannel("AE2", Side.SERVER);
        require(channel != null, "Native AE channel available");
        channel.pipeline()
            .addFirst(OBSERVER, new ChannelInboundHandlerAdapter() {

                @Override
                public void channelRead(ChannelHandlerContext pipeline, Object message) {
                    Step active = step;
                    if (message instanceof FMLProxyPacket packet && active != null) {
                        Participant p = packet.handler() == a.connection ? a
                            : packet.handler() == b.connection ? b : null;
                        ByteBuf bytes = packet.payload();
                        int index = bytes.readerIndex();
                        if (p != null && bytes.readableBytes() == 12
                            && bytes.getInt(index) == PacketTypes.PACKET_MONITORABLE_ACTION.ordinal()) {
                            MonitorableAction expected = active.input(p == a);
                            if (expected != null && bytes.getInt(index + 4) == expected.ordinal()
                                && bytes.getInt(index + 8) == -1) {
                                p.packetAt = System.nanoTime();
                                p.packets.incrementAndGet();
                            } else p.unexpected.incrementAndGet();
                        }
                    }
                    pipeline.fireChannelRead(message);
                }
            });
        MinecraftForge.EVENT_BUS.register(this);
        registered = true;
    }

    private void attachActors(TestContext ctx) {
        for (Object online : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) online;
            if (player instanceof FakePlayer) continue;
            Participant role = player.getCommandSenderName()
                .equals(a.name) ? a : b;
            require(
                role.name.equals(player.getCommandSenderName()) && role.player == null,
                "Requires exactly the two registered players");
            role.player = player;
            role.connection = player.playerNetServerHandler;
            role.requireOrdinary();
        }
        require(
            a.player != null && b.player != null
                && a.connection != b.connection
                && !a.player.getUniqueID()
                    .equals(b.player.getUniqueID())
                && !a.connection.netManager.getSocketAddress()
                    .equals(b.connection.netManager.getSocketAddress()),
            "Requires two distinct live profiles and sockets");
        ctx.result.actor = a.name + "=" + a.player.getUniqueID() + ", " + b.name + "=" + b.player.getUniqueID();
        ctx.result.actorLevel2 = ctx.result.actorLevel4 = false;
        ctx.result.transport = "Two actual Forge TCP clients, their native terminal actions and run-scoped chat acknowledgements";
        a.backup(ctx);
        b.backup(ctx);
    }

    private TileEntity place(TestContext ctx, int x, int z, ItemStack block) {
        require(
            ctx.world()
                .isAirBlock(x, Y, z),
            "Fixture position available");
        TileEntity tile = TestWorldFixtures.aeOwnedBlock(ctx.world(), x, Y, z, block, owner);
        placed.add(tile);
        return tile;
    }

    @SubscribeEvent
    public void acknowledge(ServerChatEvent event) {
        Step active = step;
        Participant p = event.player == a.player ? a : event.player == b.player ? b : null;
        if (active == null || p == null || event.player.playerNetServerHandler != p.connection) return;
        String prefix = "GTSWN-MP-ACK " + run + " " + active + " ";
        if (!event.message.startsWith(prefix)) return;
        event.setCanceled(true);
        p.ackAt = System.nanoTime();
        p.ack = p.ack == null ? event.message.substring(prefix.length()) : "Duplicate ACK";
    }

    @Override
    public void tick(TestContext ctx) {
        if (!topologyOnly) {
            a.requireOrdinary();
            b.requireOrdinary();
        }
        NativeSecurityStationSupport.power(controller);
        if (heldWindow && heldContainer != null) {
            tickHeld(ctx);
            return;
        }
        if (!NativeSecurityStationSupport.ready(controller, station)) return;
        IGrid grid = NativeSecurityStationSupport.node(controller)
            .getGrid();
        ISecurityGrid security = grid.getCache(ISecurityGrid.class);
        if (!bound) {
            terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
            owner.inventory.setInventorySlotContents(0, terminal);
            ((ItemNetworkQuantumTerminal) terminal.getItem())
                .onItemUseFirst(terminal, owner, ctx.world(), 0, Y, Z, 1, .5f, .5f, .5f);
            require(ItemNetworkQuantumTerminal.isBound(terminal), "Controller bound through real terminal");
            terminal = NativeSecurityStationSupport.encodeAt(ctx, terminal, station, owner, introduced::add);
            owner.inventory.setInventorySlotContents(0, terminal);
            require(
                QuantumTerminalAccess.setNetworkSafety(owner, terminal, true),
                "Quantum network safety enabled by owner");
            a.bind(terminal, owner);
            b.bind(terminal, owner);
            if (!topologyOnly) {
                grant(ctx, NativeSecurityStationSupport.allPermissionsCard(a.player));
                peerCard = NativeSecurityStationSupport.allPermissionsCard(b.player);
                grant(ctx, peerCard);
            }
            bound = true;
            began = ctx.tick();
            return;
        }
        if (!a.onGrid(grid) || !b.onGrid(grid)) {
            require(!seeded, "Both active terminals stay on the original storage grid");
            return;
        }
        if (!seeded) {
            IGridNode driveNode = NativeSecurityStationSupport.node(drive);
            IGrid driveGrid = driveNode == null ? null : driveNode.getGrid();
            boolean adjacent = driveAttachedToQuantumCenter(driveNode);
            boolean channel = driveNode != null && driveNode.meetsChannelRequirements();
            IEnergyGrid driveEnergy = driveGrid == null ? null : driveGrid.getCache(IEnergyGrid.class);
            boolean powered = driveEnergy != null && driveEnergy.isNetworkPowered();
            boolean active = driveNode != null && driveNode.isActive();
            boolean mounted = adjacent && driveGrid == grid && channel && powered && active;
            long visible = stored(grid);
            boolean firstExtract = topologyOnly || security.hasPermission(a.player, SecurityPermissions.EXTRACT);
            boolean peerExtract = topologyOnly || security.hasPermission(b.player, SecurityPermissions.EXTRACT);
            if (!mounted || visible != INITIAL || !firstExtract || !peerExtract) {
                if (ctx.tick() - began >= 400) throw new IllegalStateException(
                    "Drive not ready for both players: node=" + (driveNode != null)
                        + " driveCenterEdge="
                        + adjacent
                        + " sameGrid="
                        + (driveGrid == grid)
                        + " channel="
                        + channel
                        + " powered="
                        + powered
                        + " active="
                        + active
                        + " visible="
                        + visible
                        + " physical="
                        + physicalStock()
                        + (topologyOnly ? "" : " firstExtract=" + firstExtract + " peerExtract=" + peerExtract));
                return;
            }
            require(
                drive.getStackInSlot(0) == stockCell && physicalStock() == INITIAL,
                "Original 1k cell is mounted on the shared grid");
            ctx.event(
                "multiplayer_stock_ready",
                "Drive has a native east/west edge to the first anchored center, active channel and power on the shared grid; physical=40 visible=40");
            if (topologyOnly) {
                ctx.pass(
                    "Both native terminal ports and the original cell share one powered grid with forty stored stone");
                return;
            }
            a.position(ctx);
            b.position(ctx);
            seeded = true;
            hadCards = true;
            began = ctx.tick();
            return;
        }
        if (!opened) {
            if (ctx.tick() - began < 20) return;
            opened = true;
            begin(ctx, Step.OPEN);
            return;
        }
        boolean peerAllowed = security.hasPermission(b.player, SecurityPermissions.EXTRACT);
        if (step == null) {
            if (peerAllowed == hadCards) begin(ctx, hadCards ? Step.OPEN_RESTORED : Step.OPEN_REVOKED);
            return;
        }
        require(
            security.hasPermission(a.player, SecurityPermissions.EXTRACT) && peerAllowed == hadCards
                && security.hasPermission(a.player, SecurityPermissions.INJECT)
                && security.hasPermission(b.player, SecurityPermissions.INJECT)
                && QuantumTerminalAccess.isNetworkSafetyEnabled(ctx.world(), 0, Y, Z),
            "Expected per-player grants and local policy stay active");
        if (ctx.tick() - began > 900) throw new IllegalStateException("Timed out " + facts(grid));
        require(a.ack == null || a.ack.equals("OK"), a.name + " " + a.ack);
        require(b.ack == null || b.ack.equals("OK"), b.name + " " + b.ack);
        if (a.ack == null || b.ack == null) return;
        if (bothAcknowledged < 0) bothAcknowledged = ctx.tick();
        if (ctx.tick() - bothAcknowledged < 10) return;
        if (!a.open() || !b.open()
            || !a.matches(step, true)
            || !b.matches(step, false)
            || stored(grid) != INITIAL - step.a - step.b) return;
        a.checkParkedInventory();
        b.checkParkedInventory();
        require(
            drive.getStackInSlot(0) == stockCell && physicalStock() == INITIAL - step.a - step.b,
            "The original physical cell and both native cursors still total forty stone");
        ctx.event("two_player_stock", facts(grid));
        switch (step) {
            case PUT_BOTH -> {
                if (heldWindow) startHeld(ctx, grid);
                else replacePeerCard(ctx, false);
            }
            case PUT_OWNER -> replacePeerCard(ctx, true);
            case PUT_RESTORED -> {
                a.cue(run, "DONE");
                b.cue(run, "DONE");
                ctx.pass(
                    "Both actual players transferred stock on one quantum network. Only the revoked player was denied. All forty stone returned.");
            }
            default -> begin(ctx, Step.values()[step.ordinal() + 1]);
        }
    }

    private void startHeld(TestContext ctx, IGrid grid) {
        heldContainer = b.player.openContainer;
        heldWindowId = heldContainer.windowId;
        heldGrid = grid;
        IGridNode first = a.center.getCoreGridNode(), second = b.center.getCoreGridNode();
        heldRelay = QuantumSharedBridgeHub.relayFor(first);
        heldBranchA = QuantumSharedBridgeHub.branchFor(first);
        heldBranchB = QuantumSharedBridgeHub.branchFor(second);
        heldUplink = QuantumSharedBridgeHub.uplinkFor(heldRelay);
        heldFaceEdge = edgeBetween(second, b.face.getGridNode());
        heldDriveEdge = edgeBetween(first, NativeSecurityStationSupport.node(drive));
        heldGeneration = b.center.getAnchorGeneration();
        IPathingGrid path = heldGrid.getCache(IPathingGrid.class);
        require(
            heldRelay != null && reciprocal(heldUplink, heldRelay, NativeSecurityStationSupport.node(controller))
                && !heldGeneration.isEmpty()
                && path.getControllerState() == ControllerState.CONTROLLER_ONLINE,
            "Both terminals start on the original live shared uplink");
        verifyHeldEdges(ctx);
        require(
            QuantumTerminalAccess.canManageAnchor(a.player, terminal.copy(), ctx.world(), 0, Y, Z),
            "The ordinary controller operator has native management permission");
        a.player.inventory.setInventorySlotContents(a.player.inventory.currentItem, terminal.copy());
        a.sync();
        QuantumSafetyClientScenario.transfer(a.player, ctx.world(), .5, Y - 1, Z + 2.7, 180, 4);
        ctx.event("held_terminal_original", heldFacts(ControllerState.CONTROLLER_ONLINE));
        begin(ctx, Step.SUSPEND);
    }

    private void tickHeld(TestContext ctx) {
        require(a.ack == null || a.ack.equals("OK"), a.name + " " + a.ack);
        require(
            b.ack == null || b.ack.equals("OK")
                || step == Step.CONFLICT && (b.ack.equals("NO_VISIBLE_STOCK") || b.ack.equals("DENIAL_ATTEMPT_SENT")),
            b.name + " " + b.ack);
        verifyHeldEdges(ctx);
        if (step.ordinal() < Step.OPEN_FRESH.ordinal()) {
            require(
                b.player.openContainer == heldContainer && b.open() && heldContainer.windowId == heldWindowId,
                "The peer's original server ME container, terminal face and window ID survive every tick");
        }
        b.checkParkedInventory();
        boolean quantized = QuantumControllerRegistry.get(ctx.world())
            .isQuantized(0, Y, Z);
        IPathingGrid path = heldGrid.getCache(IPathingGrid.class);
        ControllerState state = path.getControllerState();
        require(ctx.tick() - began <= 900, "Timed out " + heldFacts(state));
        if (step == Step.SUSPEND || step == Step.CONFLICT) {
            boolean stable = !quantized && !a.center.isLinked()
                && !b.center.isLinked()
                && QuantumSharedBridgeHub.uplinkFor(heldRelay) == null
                && !QuantumConnectionMembership.contains(heldRelay, heldUplink)
                && !QuantumConnectionMembership.contains(NativeSecurityStationSupport.node(controller), heldUplink)
                && state == ControllerState.CONTROLLER_CONFLICT
                && !path.isNetworkBooting()
                && !b.face.getGridNode()
                    .isActive()
                && !((ContainerMEMonitorable) heldContainer).isPowered();
            if (stable && conflictSince < 0) conflictSince = ctx.tick();
            if (!stable) conflictSince = -1;
            if (step == Step.CONFLICT) require(stable, "Detached native conflict remains stable throughout input");
            require(
                a.cursor() == 0 && b.cursor() == 0 && physicalStock() == INITIAL,
                "The original cell keeps all forty stone and both live cursors stay empty during the cut");
            if (step == Step.SUSPEND && (conflictSince < 0 || ctx.tick() - conflictSince < 20)) return;
        }
        if (a.ack == null || b.ack == null) return;
        if (bothAcknowledged < 0) bothAcknowledged = ctx.tick();
        if (ctx.tick() - bothAcknowledged < 10) return;
        if (!a.matches(step, true) || !b.matches(step, false)) return;
        switch (step) {
            case SUSPEND -> {
                require(
                    a.player.openContainer == a.player.inventoryContainer && a.player.getHeldItem() != null
                        && !ItemNetworkQuantumTerminal.isBound(a.player.getHeldItem()),
                    "The operator's native Shift use paused the controller and unbound their held terminal");
                ctx.event("held_terminal_conflict_stable", heldFacts(state));
                begin(ctx, Step.CONFLICT);
            }
            case CONFLICT -> {
                require(!"OK".equals(b.ack), "The peer explicitly recorded its conflict window observation");
                ctx.event("held_terminal_conflict_observed", heldFacts(state));
                begin(ctx, Step.RESUME);
            }
            case RESUME -> {
                if (!quantized || !a.onGrid(heldGrid)
                    || !b.onGrid(heldGrid)
                    || path.isNetworkBooting()
                    || state != ControllerState.CONTROLLER_ONLINE
                    || stored(heldGrid) != INITIAL
                    || !((ContainerMEMonitorable) heldContainer).isPowered()) return;
                IGridConnection replacement = QuantumSharedBridgeHub.uplinkFor(heldRelay);
                require(
                    replacement != heldUplink
                        && reciprocal(replacement, heldRelay, NativeSecurityStationSupport.node(controller))
                        && a.player.getHeldItem() != null
                        && ItemNetworkQuantumTerminal.isBound(a.player.getHeldItem()),
                    "The operator's native right click binds back to the same controller with a replacement uplink");
                a.player.inventory.setInventorySlotContents(a.player.inventory.currentItem, null);
                a.sync();
                a.checkParkedInventory();
                ctx.event("held_terminal_restored", heldFacts(state));
                begin(ctx, Step.TAKE_HELD);
            }
            default -> {
                if (stored(heldGrid) != INITIAL - step.b || physicalStock() != INITIAL - step.b) return;
                require(
                    state == ControllerState.CONTROLLER_ONLINE && a.onGrid(heldGrid) && b.onGrid(heldGrid),
                    "Both original terminals remain on the restored online grid during transactions");
                require(b.open(), "The peer's native target is still the original terminal face");
                if (step == Step.OPEN_FRESH) {
                    freshContainer = b.player.openContainer;
                    require(
                        freshContainer != heldContainer && freshContainer.windowId != heldWindowId,
                        "Fresh control has a different real server container and window ID");
                } else if (freshContainer != null) require(
                    b.player.openContainer == freshContainer,
                    "Fresh take and return use one real server container");
                ctx.event("held_terminal_stock", heldFacts(state));
                if (step == Step.PUT_FRESH) {
                    a.cue(run, "DONE");
                    b.cue(run, "DONE");
                    ctx.pass(
                        "The original peer window denied extraction during native conflict and recovered with its original terminal. Both the recovered and a fresh window took and returned stock.");
                } else begin(ctx, Step.values()[step.ordinal() + 1]);
            }
        }
    }

    private void verifyHeldEdges(TestContext ctx) {
        IGridNode first = a.center.getCoreGridNode(), second = b.center.getCoreGridNode();
        IGridNode power = NativeSecurityStationSupport.node(remotePower);
        IEnergyGrid energy = heldGrid.getCache(IEnergyGrid.class);
        require(
            a.sameInstallation(ctx) && b.sameInstallation(ctx)
                && a.center.getAnchorGeneration()
                    .equals(heldGeneration)
                && b.center.getAnchorGeneration()
                    .equals(heldGeneration)
                && a.face.getGridNode()
                    .getGrid() == heldGrid
                && b.face.getGridNode()
                    .getGrid() == heldGrid
                && first.getGrid() == heldGrid
                && second.getGrid() == heldGrid
                && QuantumSharedBridgeHub.branchFor(first) == heldBranchA
                && QuantumSharedBridgeHub.branchFor(second) == heldBranchB
                && reciprocal(heldBranchA, first, heldRelay)
                && reciprocal(heldBranchB, second, heldRelay)
                && reciprocal(heldFaceEdge, second, b.face.getGridNode())
                && reciprocal(heldDriveEdge, first, NativeSecurityStationSupport.node(drive))
                && drive.getStackInSlot(0) == stockCell
                && power != null
                && power.getGrid() == heldGrid
                && energy.isNetworkPowered(),
            "Original hosts, SOUTH faces, reciprocal local and relay edges, original drive cell and remote power remain intact");
    }

    private String heldFacts(ControllerState state) {
        IGridConnection uplink = QuantumSharedBridgeHub.uplinkFor(heldRelay);
        return step + " controller="
            + state
            + " physical="
            + physicalStock()
            + " originalWindow="
            + heldWindowId
            + " sameServerContainer="
            + (b.player.openContainer == heldContainer)
            + " uplink="
            + (uplink == null ? "absent" : uplink == heldUplink ? "original" : "replacement")
            + " retainedSouthFace=true reciprocalOriginalEdges=true remotePower=true generation="
            + heldGeneration
            + " "
            + a.facts()
            + " "
            + b.facts();
    }

    private static IGridConnection edgeBetween(IGridNode node, IGridNode neighbor) {
        for (IGridConnection edge : node.getConnections()) {
            if (edge.getOtherSide(node) == neighbor) return edge;
        }
        return null;
    }

    private static boolean reciprocal(IGridConnection edge, IGridNode first, IGridNode second) {
        return edge != null && second != null
            && QuantumConnectionMembership.contains(first, edge)
            && QuantumConnectionMembership.contains(second, edge)
            && edge.getOtherSide(first) == second;
    }

    private void replacePeerCard(TestContext ctx, boolean full) {
        require(
            NativeSecurityStationSupport.extractCard(ctx, station, owner, peerCard) != null,
            "Recover previous biometric card");
        peerCard = NativeSecurityStationSupport.allPermissionsCard(b.player);
        if (!full) ((IBiometricCard) peerCard.getItem()).removePermission(peerCard, SecurityPermissions.EXTRACT);
        grant(ctx, peerCard);
        hadCards = full;
        step = null;
    }

    private void grant(TestContext ctx, ItemStack card) {
        require(
            NativeSecurityStationSupport.insertCard(ctx, station, owner, card) == null,
            "Native station accepted card");
    }

    private static ICellInventory<IAEItemStack> cellInventory(ItemStack cell) {
        Object handler = AEApi.instance()
            .registries()
            .cell()
            .getCellInventory(cell, null, StorageChannel.ITEMS);
        require(handler instanceof ICellInventoryHandler, "Expected an actual native item cell");
        @SuppressWarnings("unchecked")
        ICellInventoryHandler<IAEItemStack> typed = (ICellInventoryHandler<IAEItemStack>) handler;
        return typed.getCellInv();
    }

    private long physicalStock() {
        ICellInventory<IAEItemStack> cell = cellInventory(stockCell);
        IAEItemStack stone = cell.getAvailableItems(
            AEApi.instance()
                .storage()
                .createItemList())
            .findPrecise(AEItemStack.create(new ItemStack(Blocks.stone)));
        long count = stone == null ? 0 : stone.getStackSize();
        require(count == cell.getStoredItemCount(), "Foreign material in the original player-test cell");
        return count;
    }

    private static long stored(IGrid grid) {
        IStorageGrid storage = grid.getCache(IStorageGrid.class);
        IAEItemStack stack = storage.getItemInventory()
            .getStorageList()
            .findPrecise(AEItemStack.create(new ItemStack(Blocks.stone)));
        return stack == null ? 0 : stack.getStackSize();
    }

    private String facts(IGrid grid) {
        return step + " stored=" + stored(grid) + " peerExtract=" + hadCards + " " + a.facts() + " " + b.facts();
    }

    private void begin(TestContext ctx, Step next) {
        a.reset();
        b.reset();
        bothAcknowledged = -1;
        began = ctx.tick();
        step = next;
        if (next == Step.SUSPEND || next == Step.RESUME) a.cue(run, next.name(), 0);
        else a.cue(run, next.name());
        b.cue(run, next.name());
    }

    @Override
    public void cleanup(TestContext ctx) {
        step = null;
        try {
            if (registered) MinecraftForge.EVENT_BUS.unregister(this);
            if (channel != null && channel.pipeline()
                .get(OBSERVER) != null) channel.pipeline()
                    .remove(OBSERVER);
        } finally {
            try {
                if (a != null) a.restore(ctx);
            } finally {
                try {
                    if (b != null) b.restore(ctx);
                } finally {
                    for (int i = placed.size() - 1; i >= 0; i--) {
                        TileEntity tile = placed.get(i);
                        if (ctx.world()
                            .getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) != tile) continue;
                        if (tile instanceof AEBaseTile ae) ae.disableDrops();
                        ctx.world()
                            .setBlockToAir(tile.xCoord, tile.yCoord, tile.zCoord);
                    }
                    if (controller != null) QuantumControllerRegistry.get(ctx.world())
                        .dequantize(0, Y, Z);
                    for (long key : introduced) TestFixtureAccess
                        .forgetProvider(QuantumNetworkSecurityRegistry.providerRegistry(ctx.world()), ctx.world(), key);
                    if (owner != null) owner.inventory.clearInventory(null, -1);
                }
            }
        }
    }

    private static void require(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException(detail);
    }

    private boolean driveAttachedToQuantumCenter(IGridNode driveNode) {
        IGridNode center = a.center.getCoreGridNode();
        if (driveNode == null || center == null) return false;
        for (IGridConnection edge : driveNode.getConnections()) {
            if (edge.getOtherSide(driveNode) == center && edge.getDirection(driveNode) == ForgeDirection.EAST
                && edge.getDirection(center) == ForgeDirection.WEST
                && QuantumConnectionMembership.contains(center, edge)) return true;
        }
        return false;
    }

    private static final class Participant {

        final String name;
        final int x;
        final AtomicInteger packets = new AtomicInteger(), unexpected = new AtomicInteger();
        EntityPlayerMP player;
        NetHandlerPlayServer connection;
        TileEntityNetworkQuantumNode center;
        TileCableBus host;
        IPart face;
        NBTTagCompound before;
        NBTTagList parkedInventory;
        volatile String ack;
        long sentAt;
        volatile long packetAt, ackAt;

        Participant(String name, int x) {
            this.name = name;
            this.x = x;
        }

        void requireOrdinary() {
            require(
                QuantumTerminalRequestQueue.isOnline(player) && player.playerNetServerHandler == connection
                    && !connection.netManager.isLocalChannel()
                    && connection.netManager.getSocketAddress() instanceof InetSocketAddress
                    && player.theItemInWorldManager.getGameType() == WorldSettings.GameType.SURVIVAL
                    && !player.capabilities.isCreativeMode
                    && !player.canCommandSenderUseCommand(2, "gtswn")
                    && !player.canCommandSenderUseCommand(4, "gtswn"),
                name + " requires its original unprivileged survival TCP session");
        }

        void backup(TestContext ctx) {
            NBTTagCompound persisted = QuantumSafetyClientScenario.persisted(player);
            require(
                player.openContainer == player.inventoryContainer && player.inventory.getItemStack() == null
                    && !TestUiKit.hasBackup(player)
                    && !persisted.hasKey(BACKUP),
                "Expected idle player without pending recovery");
            NBTTagCompound state = new NBTTagCompound();
            state.setString("Run", ctx.runId());
            state.setTag("Inventory", player.inventory.writeToNBT(new NBTTagList()));
            state.setInteger("Selected", player.inventory.currentItem);
            state.setInteger("Dimension", player.dimension);
            state.setBoolean("Sneaking", player.isSneaking());
            state.setDouble("X", player.posX);
            state.setDouble("Y", player.posY);
            state.setDouble("Z", player.posZ);
            state.setFloat("Yaw", player.rotationYaw);
            state.setFloat("Pitch", player.rotationPitch);
            persisted.setTag(BACKUP, state.copy());
            before = state;
            QuantumSafetyClientScenario.save(player);
            ctx.event("real_actor_backup", "run=" + ctx.runId() + " actor=" + player.getUniqueID());
        }

        void placeCenter(TestContext ctx, List<TileEntity> placed) {
            require(
                ctx.world()
                    .isAirBlock(x, Y, Z),
                "Empty remote center position");
            center = TestWorldFixtures.placeQuantumNode(ctx.world(), x, Y, Z);
            host = (TileCableBus) ctx.world()
                .getTileEntity(x, Y, Z);
            placed.add(host);
        }

        void bind(ItemStack terminal, EntityPlayerMP owner) {
            ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, center, owner);
            require(
                center.hasAnchor() && host.addPart(
                    AEApi.instance()
                        .definitions()
                        .parts()
                        .terminal()
                        .maybeStack(1)
                        .get(),
                    ForgeDirection.SOUTH,
                    owner) == ForgeDirection.SOUTH,
                "Bound center accepts a native ME terminal");
            face = host.getPart(ForgeDirection.SOUTH);
        }

        boolean onGrid(IGrid grid) {
            IGridNode node = face.getGridNode();
            return center.isLinked() && center.getCoreGridNode() != null
                && center.getCoreGridNode()
                    .getGrid() == grid
                && node != null
                && node.getGrid() == grid
                && node.isActive()
                && node.meetsChannelRequirements();
        }

        void position(TestContext ctx) {
            player.inventory.mainInventory[player.inventory.currentItem] = null;
            player.setSneaking(false);
            QuantumSafetyClientScenario.transfer(player, ctx.world(), x + .5, Y - 1, Z + 2.7, 180, 4);
            sync();
            parkedInventory = player.inventory.writeToNBT(new NBTTagList());
        }

        void checkParkedInventory() {
            require(
                player.inventory.writeToNBT(new NBTTagList())
                    .equals(parkedInventory),
                name + " main inventory and armor retained throughout terminal transactions");
        }

        void reset() {
            ack = null;
            packetAt = ackAt = 0;
            packets.set(0);
            unexpected.set(0);
        }

        void cue(String run, String stage) {
            cue(run, stage, x);
        }

        void cue(String run, String stage, int targetX) {
            sentAt = System.nanoTime();
            player.addChatMessage(
                new ChatComponentText("GTSWN-MP " + run + " " + stage + " " + targetX + " " + Y + " " + Z));
        }

        boolean open() {
            return player.openContainer instanceof ContainerMEMonitorable container && container.getTarget() == face;
        }

        boolean sameInstallation(TestContext ctx) {
            return ctx.world()
                .getTileEntity(x, Y, Z) == host && host.getPart(ForgeDirection.SOUTH) == face;
        }

        int cursor() {
            ItemStack held = player.inventory.getItemStack();
            if (held == null) return 0;
            return ItemStack.areItemStacksEqual(held, new ItemStack(Blocks.stone, held.stackSize)) ? held.stackSize
                : -1;
        }

        boolean matches(Step step, boolean first) {
            int expected = step == Step.CONFLICT && !first && "NO_VISIBLE_STOCK".equals(ack) ? 0
                : step.input(first) == null ? 0 : 1;
            return packets.get() == expected && unexpected.get() == 0 && cursor() == (first ? step.a : step.b);
        }

        String facts() {
            return name + "[window="
                + player.openContainer.windowId
                + ",nativeFace="
                + open()
                + ",cursor="
                + cursor()
                + ",packets="
                + packets
                + ",unexpected="
                + unexpected
                + ",ack="
                + ack
                + ",cueToActionMs="
                + millisSinceCue(packetAt)
                + ",cueToAckMs="
                + millisSinceCue(ackAt)
                + "]";
        }

        double millisSinceCue(long receivedAt) {
            return receivedAt == 0 ? -1 : (receivedAt - sentAt) / 1_000_000D;
        }

        void sync() {
            player.inventory.markDirty();
            player.inventoryContainer.detectAndSendChanges();
            player.sendContainerToPlayer(player.inventoryContainer);
        }

        void restore(TestContext ctx) {
            if (before == null) return;
            require(
                QuantumTerminalRequestQueue.isOnline(player),
                name + " disconnected, durable original state retained for offline recovery");
            require(cursor() >= 0, name + " unexpected cursor item, durable backup retained");
            player.inventory.setItemStack(null);
            player.closeScreen();
            int dim = before.getInteger("Dimension");
            if (DimensionManager.getWorld(dim) == null) DimensionManager.initDimension(dim);
            WorldServer world = DimensionManager.getWorld(dim);
            QuantumSafetyClientScenario.transfer(
                player,
                world,
                before.getDouble("X"),
                before.getDouble("Y"),
                before.getDouble("Z"),
                before.getFloat("Yaw"),
                before.getFloat("Pitch"));
            player.inventory.readFromNBT(before.getTagList("Inventory", 10));
            player.inventory.currentItem = before.getInteger("Selected");
            player.setSneaking(before.getBoolean("Sneaking"));
            connection.sendPacket(new S09PacketHeldItemChange(player.inventory.currentItem));
            sync();
            require(
                player.dimension == dim && player.posX == before.getDouble("X")
                    && player.posY == before.getDouble("Y")
                    && player.posZ == before.getDouble("Z")
                    && player.inventory.writeToNBT(new NBTTagList())
                        .equals(before.getTag("Inventory"))
                    && player.inventory.currentItem == before.getInteger("Selected")
                    && player.isSneaking() == before.getBoolean("Sneaking")
                    && player.rotationYaw == before.getFloat("Yaw")
                    && player.rotationPitch == before.getFloat("Pitch")
                    && player.inventory.getItemStack() == null,
                name + " exact player inventory and position restored");
            QuantumSafetyClientScenario.persisted(player)
                .removeTag(BACKUP);
            QuantumSafetyClientScenario.save(player);
            ctx.event(
                "real_actor_restored",
                "run=" + ctx.runId() + " actor=" + player.getUniqueID() + " inventory/position restored");
            before = null;
        }
    }
}
