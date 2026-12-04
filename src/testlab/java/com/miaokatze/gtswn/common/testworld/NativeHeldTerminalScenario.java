// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerEventHandler;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;
import com.miaokatze.gtswn.common.quantum.QuantumTerminalAccess;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.config.Config;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.SecurityPermissions;
import appeng.api.definitions.IBlocks;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.pathing.ControllerState;
import appeng.api.networking.pathing.IPathingGrid;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.storage.ICellInventoryHandler;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.ITerminalHost;
import appeng.api.storage.data.IAEItemStack;
import appeng.container.implementations.ContainerMEMonitorable;
import appeng.core.sync.packets.PacketMonitorableAction;
import appeng.helpers.MonitorableAction;
import appeng.me.cache.NetworkMonitor;
import appeng.tile.AEBaseTile;
import appeng.tile.misc.TileInterface;
import appeng.util.item.AEItemStack;
import appeng.util.item.AEItemStackType;

/** Keeps an actual server-side AE terminal container open across native grid conflict and recovery. */
final class NativeHeldTerminalScenario implements TestScenario {

    static final String ID = "quantum.native_held_terminal";
    private static final int Y = TestWorldFixtures.Y;
    private static final int Z = -18;
    private static final int STORAGE_CENTER = -16;
    private static final int TERMINAL_CENTER = 19;
    private static final int WIRED_Z = 10;
    private static final int LOCAL_STOCK = 40;
    private static final int UPSTREAM_STOCK = 13;
    private static final int WIRED_STOCK = 11;
    private static final int CONFLICT_TICKS = 20;

    private enum Phase {
        AUTHORIZE,
        INSTALL_TERMINAL,
        OPEN,
        FOLLOWING_TICK,
        CONFLICT,
        STABLE,
        RECOVER,
        SECURITY,
        REVOKE,
        REGRANT
    }

    private final List<TileEntity> blocks = new ArrayList<>();
    private final List<Integer> supports = new ArrayList<>();
    private Phase phase = Phase.AUTHORIZE;
    private long since;
    private int suspensionTick, suspensionCount;
    private FakePlayer owner, member, outsider;
    private TileEntity anchor, station, localDrive, upstreamDrive, wiredDrive, terminalHost;
    private TileInterface localPort, remotePort, wiredPort;
    private TileEntityNetworkQuantumNode storageCenter, terminalCenter;
    private ItemStack ownerTerminal, memberCard;
    private IGrid retainedGrid, wiredGrid;
    private IGridNode relay, faceNode;
    private IGridConnection storageBranch, terminalBranch, uplink, faceEdge, ownerFaceEdge, interfaceEdge;
    private IGridConnection wiredEdge;
    private IPart face, ownerFace;
    private Container previous;
    private ContainerMEMonitorable held;
    private String generation;

    private static final class DriveSnapshot {

        private final IInventory drive;
        private final ItemStack disk;

        private DriveSnapshot(IInventory drive, ItemStack disk) {
            this.drive = drive;
            this.disk = disk;
        }

        static DriveSnapshot capture(TileEntity tile) {
            IInventory drive = (IInventory) tile;
            return new DriveSnapshot(
                drive,
                drive.getStackInSlot(0)
                    .copy());
        }

        boolean unchanged() {
            return ItemStack.areItemStacksEqual(disk, drive.getStackInSlot(0));
        }

        void restore() {
            if (!unchanged()) drive.setInventorySlotContents(0, disk);
        }
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "A held native AE terminal keeps its exact attachment, denies storage access on uplink removal and resumes after "
            + "legal reattachment, with independent wired stock and native permissions";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 1650;
    }

    @Override
    public void start(TestContext ctx) {
        TestWorldFixtures.requireTestWorld(ctx.world());
        require(ctx, Config.quantumSafetyEnabled, "Native quantum security is enabled for the permission fixture");
        phase = Phase.AUTHORIZE;
        since = ctx.tick();
        suspensionCount = 0;
        storageCenter = null;
        terminalCenter = null;
        owner = TestActors.player(ctx.world(), "owner");
        member = TestActors.player(ctx.world(), "member");
        outsider = TestActors.player(ctx.world(), "outsider");
        NativeSecurityMatrix.assertOrdinaryActors(ctx, "Held terminal actors", owner, member, outsider);
        IBlocks definitions = AEApi.instance()
            .definitions()
            .blocks();
        anchor = place(
            ctx,
            0,
            Z,
            definitions.controller()
                .maybeStack(1)
                .get(),
            owner);
        place(
            ctx,
            1,
            Z,
            definitions.energyCellCreative()
                .maybeStack(1)
                .get(),
            owner);
        upstreamDrive = drive(ctx, 2, Z, Blocks.cobblestone, UPSTREAM_STOCK);
        localDrive = drive(ctx, STORAGE_CENTER - 1, Z, Blocks.stone, LOCAL_STOCK);
        localPort = (TileInterface) place(
            ctx,
            STORAGE_CENTER - 2,
            Z,
            definitions.iface()
                .maybeStack(1)
                .get(),
            owner);
        station = place(
            ctx,
            STORAGE_CENTER,
            Z - 1,
            definitions.security()
                .maybeStack(1)
                .get(),
            owner);
        place(
            ctx,
            STORAGE_CENTER,
            Z - 2,
            definitions.energyCellCreative()
                .maybeStack(1)
                .get(),
            owner);
        remotePort = (TileInterface) place(
            ctx,
            TERMINAL_CENTER - 1,
            Z,
            definitions.iface()
                .maybeStack(1)
                .get(),
            member);
        place(
            ctx,
            TERMINAL_CENTER - 2,
            Z,
            definitions.energyCellCreative()
                .maybeStack(1)
                .get(),
            member);
        place(
            ctx,
            0,
            WIRED_Z,
            definitions.controller()
                .maybeStack(1)
                .get(),
            owner);
        place(
            ctx,
            1,
            WIRED_Z,
            definitions.energyCellCreative()
                .maybeStack(1)
                .get(),
            owner);
        wiredDrive = drive(ctx, 2, WIRED_Z, Blocks.dirt, WIRED_STOCK);
        wiredPort = (TileInterface) place(
            ctx,
            3,
            WIRED_Z,
            definitions.iface()
                .maybeStack(1)
                .get(),
            owner);
        memberCard = NativeSecurityStationSupport.allPermissionsCard(member);
    }

    @Override
    public void tick(TestContext ctx) {
        if (ctx.tick() - since > 400) {
            IGridNode remote = terminalCenter == null ? null : terminalCenter.getCoreGridNode();
            ctx.fail(
                "Native terminal timed out in phase " + phase
                    + " sameContainer="
                    + (held != null && member.openContainer == held)
                    + " sameHost="
                    + (terminalHost != null && ctx.world()
                        .getTileEntity(TERMINAL_CENTER, Y, Z) == terminalHost)
                    + " faceActive="
                    + active(faceNode)
                    + " reciprocalFaceEdge="
                    + connected(faceEdge, remote, faceNode));
            return;
        }
        IGridNode storage = storageCenter == null ? null : storageCenter.getCoreGridNode();
        IGridNode remote = terminalCenter == null ? null : terminalCenter.getCoreGridNode();
        IGrid grid = grid(storage);
        switch (phase) {
            case AUTHORIZE -> {
                if (!active(node(anchor)) || !active(node(station)) || !active(node(wiredPort))) return;
                ISecurityGrid security = security(grid(node(station)));
                if (!security.isAvailable() || security.getOwner() != actorId(owner)) return;
                require(
                    ctx,
                    NativeSecurityStationSupport.insertCard(ctx, station, owner, memberCard) == null,
                    "Owner adds the member's real biometric card to the source security station");
                ownerTerminal = bind(ctx, owner);
                storageCenter = placeCenter(ctx, STORAGE_CENTER, owner, ownerTerminal);
                move(ctx, Phase.INSTALL_TERMINAL);
            }
            case INSTALL_TERMINAL -> {
                if (!storageCenter.isLinked() || grid == null
                    || grid(node(station)) != grid
                    || !security(grid).hasPermission(member, SecurityPermissions.BUILD)) return;
                terminalCenter = placeCenter(ctx, TERMINAL_CENTER, member, bind(ctx, member));
                terminalHost = ctx.world()
                    .getTileEntity(TERMINAL_CENTER, Y, Z);
                IPartHost bus = (IPartHost) terminalHost;
                face = attach(ctx, bus, ForgeDirection.SOUTH, member);
                ownerFace = attach(ctx, bus, ForgeDirection.NORTH, owner);
                move(ctx, Phase.OPEN);
            }
            case OPEN -> {
                if (!online(grid) || !storageCenter.isLinked()
                    || !terminalCenter.isLinked()
                    || grid != grid(remote)
                    || grid != grid(node(anchor))
                    || grid != grid(node(localDrive))
                    || grid != grid(node(upstreamDrive))
                    || grid != grid(node(remotePort))
                    || !active(node(localDrive))
                    || !active(node(upstreamDrive))
                    || !active(node(remotePort))
                    || !active(node(localPort))
                    || !security(grid).isAvailable()
                    || !active(face.getGridNode())
                    || !active(ownerFace.getGridNode())
                    || !active(node(wiredDrive))
                    || !active(node(wiredPort))) return;
                open(ctx, storage, remote, grid);
            }
            case FOLLOWING_TICK -> {
                verifyBranches(ctx, storage, remote, false);
                verifyMounted(ctx, remote);
                verifySuspendedAccess(ctx, "following_tick", suspensionTick + 1);
                terminalAction(ctx, "following_tick_upstream", Blocks.cobblestone, upstreamDrive, UPSTREAM_STOCK, 0);
                move(ctx, Phase.CONFLICT);
            }
            case CONFLICT -> {
                if (!conflict(grid)) return;
                verifyConflict(ctx, storage, remote, grid, "first_conflict");
                move(ctx, Phase.STABLE);
            }
            case STABLE -> {
                if (ctx.tick() - since < CONFLICT_TICKS) return;
                verifyConflict(ctx, storage, remote, grid, "stable_conflict");
                verifyControllerStock(ctx, grid);
                require(
                    ctx,
                    use(ctx, owner, ownerTerminal, 0, Y, false) && quantized(ctx)
                        && ItemNetworkQuantumTerminal.isBound(ownerTerminal),
                    "Only the real owner restores the original controller uplink");
                move(ctx, Phase.RECOVER);
            }
            case RECOVER -> {
                if (!online(grid) || grid != grid(node(anchor))
                    || !storageCenter.isLinked()
                    || !terminalCenter.isLinked()
                    || !active(faceNode)
                    || !active(ownerFace.getGridNode())
                    || !active(node(remotePort))) return;
                IGridConnection restored = QuantumSharedBridgeHub.uplinkFor(relay);
                require(
                    ctx,
                    restored != uplink && connected(restored, relay, node(anchor))
                        && !QuantumSharedBridgeHub.standaloneConflicts(grid)
                        && generation.equals(storageCenter.getAnchorGeneration())
                        && generation.equals(terminalCenter.getAnchorGeneration()),
                    "Legitimate recovery establishes a new native uplink on the same relay and anchor generation");
                uplink = restored;
                verifyBranches(ctx, storage, remote, true);
                verifyMounted(ctx, remote);
                verifyWired(ctx, grid, "restored");
                terminalAction(ctx, "restored", Blocks.stone, localDrive, LOCAL_STOCK, 1);
                terminalAction(ctx, "restored_upstream", Blocks.cobblestone, upstreamDrive, UPSTREAM_STOCK, 1);
                monitorExchange(ctx, itemMonitor(grid), held.getActionSource(), localDrive, Blocks.stone, LOCAL_STOCK);
                require(
                    ctx,
                    QuantumTerminalAccess.changeNetworkSafety(owner, ownerTerminal, true) == null,
                    "Owner re-enables the authoritative native security provider");
                move(ctx, Phase.SECURITY);
            }
            case SECURITY -> {
                if (!storageCenter.isLinked() || !terminalCenter.isLinked()
                    || !active(node(remotePort))
                    || grid == null
                    || !security(grid).isAvailable()
                    || !security(grid).hasPermission(member, SecurityPermissions.BUILD)) return;
                verifyBranches(ctx, storage, remote, true);
                verifyPermissions(ctx, grid);
                if (suspensionCount == 1) {
                    ItemStack borrowed = ownerTerminal.copy();
                    require(
                        ctx,
                        use(ctx, outsider, borrowed, 0, Y, true) && quantized(ctx)
                            && ItemNetworkQuantumTerminal.isBound(borrowed),
                        "The outsider's real Shift gesture cannot remove the secured uplink");
                    verifyBranches(ctx, storage, remote, true);
                    verifyMounted(ctx, remote);
                    terminalAction(ctx, "outsider_denied", Blocks.stone, localDrive, LOCAL_STOCK, 1);
                    suspend(ctx, storage, remote);
                    return;
                }
                require(
                    ctx,
                    NativeSecurityStationSupport.extractCard(ctx, station, owner, memberCard) != null,
                    "Owner removes only the member's real card");
                move(ctx, Phase.REVOKE);
            }
            case REVOKE -> {
                if (terminalCenter.isLinked() || QuantumSharedBridgeHub.branchFor(remote) != null
                    || grid == null
                    || grid(faceNode) == null
                    || security(grid).hasPermission(member, SecurityPermissions.EXTRACT)) return;
                require(
                    ctx,
                    storageCenter.isLinked() && grid(remote) != grid
                        && connected(storageBranch, relay, storage)
                        && connected(uplink, relay, node(anchor))
                        && !terminalBranch.a()
                            .getConnections()
                            .contains(terminalBranch)
                        && !terminalBranch.b()
                            .getConnections()
                            .contains(terminalBranch),
                    "Revocation removes only the member's reciprocal branch");
                terminalAction(ctx, "member_revoked", Blocks.stone, localDrive, LOCAL_STOCK, 0);
                exchange(ctx, localPort, owner, localDrive, Blocks.stone, LOCAL_STOCK);
                verifyWired(ctx, grid, "member_revoked");
                require(
                    ctx,
                    NativeSecurityStationSupport.insertCard(ctx, station, owner, memberCard) == null,
                    "Owner restores the exact member card");
                move(ctx, Phase.REGRANT);
            }
            case REGRANT -> {
                if (!storageCenter.isLinked() || !terminalCenter.isLinked()
                    || !active(faceNode)
                    || !active(node(remotePort))
                    || !security(grid).hasPermission(member, SecurityPermissions.EXTRACT)) return;
                IGridConnection restored = QuantumSharedBridgeHub.branchFor(remote);
                require(
                    ctx,
                    restored != terminalBranch && connected(restored, relay, remote),
                    "Reauthorization restores only the member's branch with a new reciprocal edge");
                terminalBranch = restored;
                verifyBranches(ctx, storage, remote, true);
                verifyMounted(ctx, remote);
                verifyPermissions(ctx, grid);
                verifyWired(ctx, grid, "member_regranted");
                terminalAction(ctx, "member_regranted", Blocks.stone, localDrive, LOCAL_STOCK, 1);
                ctx.pass(
                    "The original AE server terminal and its native attachment survived conflict and recovered real "
                        + "stock service; independent wired stock and individual native permissions held");
            }
        }
    }

    private void open(TestContext ctx, IGridNode storage, IGridNode remote, IGrid grid) {
        require(
            ctx,
            node(station).getGrid() == grid && node(localPort).getGrid() == grid,
            "The real security station and local interface are on the intended grid");
        retainedGrid = grid;
        wiredGrid = grid(node(wiredPort));
        wiredEdge = edgeBetween(node(wiredDrive), node(wiredPort));
        generation = storageCenter.getAnchorGeneration();
        relay = QuantumSharedBridgeHub.relayFor(storage);
        storageBranch = QuantumSharedBridgeHub.branchFor(storage);
        terminalBranch = QuantumSharedBridgeHub.branchFor(remote);
        uplink = QuantumSharedBridgeHub.uplinkFor(relay);
        faceNode = face.getGridNode();
        faceEdge = edgeBetween(remote, faceNode);
        ownerFaceEdge = edgeBetween(remote, ownerFace.getGridNode());
        interfaceEdge = edgeBetween(remote, node(remotePort));
        require(
            ctx,
            remote.getPlayerID() == actorId(member) && ownerFace.getGridNode()
                .getPlayerID() == actorId(owner) && actorId(owner) != actorId(member),
            "The center and other native face retain distinct player identities");
        verifyBranches(ctx, storage, remote, true);
        verifyPermissions(ctx, grid);
        verifyWired(ctx, grid, "online");
        require(ctx, member.inventory.getItemStack() == null, "The test member has an empty native cursor");
        member.setPosition(TERMINAL_CENTER + 0.5, Y, Z + 2.5);
        previous = member.openContainer;
        held = new ContainerMEMonitorable(member.inventory, (ITerminalHost) face);
        member.openContainer = held;
        verifyMounted(ctx, remote);
        terminalAction(ctx, "online", Blocks.stone, localDrive, LOCAL_STOCK, 1);
        terminalAction(ctx, "online_upstream", Blocks.cobblestone, upstreamDrive, UPSTREAM_STOCK, 1);
        suspend(ctx, storage, remote);
    }

    private void suspend(TestContext ctx, IGridNode storage, IGridNode remote) {
        suspensionCount++;
        suspensionTick = serverTick();
        require(
            ctx,
            use(ctx, owner, ownerTerminal, 0, Y, true) && !quantized(ctx)
                && !ItemNetworkQuantumTerminal.isBound(ownerTerminal),
            "Real authorized Shift gesture removes the uplink");
        verifyBranches(ctx, storage, remote, false);
        verifyMounted(ctx, remote);
        require(
            ctx,
            grid(storage) == retainedGrid && grid(remote) == retainedGrid
                && QuantumSharedBridgeHub.standaloneConflicts(retainedGrid)
                && !uplink.a()
                    .getConnections()
                    .contains(uplink)
                && !uplink.b()
                    .getConnections()
                    .contains(uplink)
                && serverTick() == suspensionTick,
            "Only the exact uplink is removed on the action's return tick");
        terminalAction(ctx, "suspend_return", Blocks.cobblestone, upstreamDrive, UPSTREAM_STOCK, 0);
        verifyWired(ctx, retainedGrid, "suspend_return");
        verifySuspendedAccess(ctx, "suspend_return_local", suspensionTick);
        move(ctx, Phase.FOLLOWING_TICK);
    }

    private void verifyConflict(TestContext ctx, IGridNode storage, IGridNode remote, IGrid grid, String step) {
        require(
            ctx,
            conflict(grid) && grid == retainedGrid
                && grid(remote) == retainedGrid
                && grid(node(anchor)) != retainedGrid
                && powered(grid)
                && !faceNode.isActive()
                && QuantumSharedBridgeHub.standaloneConflicts(grid),
            "Powered original remote grid has native controller conflict and the original face cannot meet its channel");
        verifyBranches(ctx, storage, remote, false);
        verifyMounted(ctx, remote);
        require(
            ctx,
            terminalBranch.getUsedChannels() == 0 && faceEdge.getUsedChannels() == 0
                && interfaceEdge.getUsedChannels() == 0,
            "The branch, original face and interface carry no channels");
        terminalAction(ctx, step, Blocks.stone, localDrive, LOCAL_STOCK, 0);
        terminalAction(ctx, step + "_upstream", Blocks.cobblestone, upstreamDrive, UPSTREAM_STOCK, 0);
        terminalAction(ctx, step + "_other_network", Blocks.dirt, wiredDrive, WIRED_STOCK, 0);
        verifyWired(ctx, grid, step);
    }

    private void verifyMounted(TestContext ctx, IGridNode remote) {
        TileEntity currentHost = ctx.world()
            .getTileEntity(TERMINAL_CENTER, Y, Z);
        require(
            ctx,
            currentHost == terminalHost && currentHost instanceof IPartHost,
            "The opening terminal is still mounted to the original loaded host");
        IPartHost bus = (IPartHost) currentHost;
        IPart core = bus.getPart(ForgeDirection.UNKNOWN);
        boolean sameFaces = core != null && core.getGridNode() == remote
            && bus.getPart(ForgeDirection.SOUTH) == face
            && face.getGridNode() == faceNode
            && bus.getPart(ForgeDirection.NORTH) == ownerFace;
        boolean sameEdges = connected(faceEdge, remote, faceNode)
            && connected(ownerFaceEdge, remote, ownerFace.getGridNode())
            && connected(interfaceEdge, remote, node(remotePort));
        boolean sameContainer = held != null && member.openContainer == held && held.canInteractWith(member);
        ctx.event(
            "held_terminal_attachment",
            "phase=" + phase
                + " tick="
                + serverTick()
                + " container="
                + System.identityHashCode(held)
                + " face="
                + System.identityHashCode(face)
                + " edge="
                + System.identityHashCode(faceEdge)
                + " sameContainer="
                + sameContainer
                + " sameFaces="
                + sameFaces
                + " reciprocalEdges="
                + sameEdges);
        require(
            ctx,
            sameContainer && sameFaces && sameEdges && grid(faceNode) == grid(remote),
            "The original open native container and both mounted faces keep their original reciprocal center edges");
    }

    private void verifyBranches(TestContext ctx, IGridNode storage, IGridNode remote, boolean joined) {
        require(
            ctx,
            relay != null && QuantumSharedBridgeHub.isRelay(relay)
                && QuantumSharedBridgeHub.relayFor(storage) == relay
                && QuantumSharedBridgeHub.relayFor(remote) == relay
                && QuantumSharedBridgeHub.branchFor(storage) == storageBranch
                && QuantumSharedBridgeHub.branchFor(remote) == terminalBranch
                && storageBranch != terminalBranch
                && connected(storageBranch, relay, storage)
                && connected(terminalBranch, relay, remote),
            "Both actual centers keep distinct reciprocal branches on the same native shared relay");
        require(
            ctx,
            joined
                ? QuantumSharedBridgeHub.uplinkFor(relay) == uplink && connected(uplink, relay, node(anchor))
                    && relay.getConnections()
                        .size() == 3
                : QuantumSharedBridgeHub.uplinkFor(relay) == null && relay.getConnections()
                    .size() == 2,
            "Exactly one reciprocal uplink exists while joined and none during conflict");
    }

    private void verifyPermissions(TestContext ctx, IGrid grid) {
        ISecurityGrid rights = security(grid);
        require(
            ctx,
            rights.isAvailable() && rights.getOwner() == actorId(owner)
                && rights.hasPermission(member, SecurityPermissions.BUILD)
                && rights.hasPermission(member, SecurityPermissions.EXTRACT)
                && rights.hasPermission(member, SecurityPermissions.INJECT)
                && !rights.hasPermission(outsider, SecurityPermissions.BUILD)
                && !rights.hasPermission(outsider, SecurityPermissions.EXTRACT)
                && !rights.hasPermission(outsider, SecurityPermissions.INJECT),
            "The actual AE station allows the member and denies the outsider's build and storage operations");
        PlayerSource denied = new PlayerSource(outsider, remotePort);
        var deniedPort = remotePort.getMonitorable(ForgeDirection.NORTH, denied);
        IAEItemStack offered = stack(Blocks.stone, 1);
        require(
            ctx,
            deniedPort != remotePort && deniedPort.getItemInventory()
                .extractItems(stack(Blocks.stone, 1), Actionable.MODULATE, denied) == null
                && itemMonitor(grid).injectItems(offered, Actionable.MODULATE, denied) == offered
                && physical(localDrive, Blocks.stone) == LOCAL_STOCK,
            "The native interface and grid permissions deny the outsider access to shared stock");
        exchange(ctx, remotePort, member, localDrive, Blocks.stone, LOCAL_STOCK);
    }

    private void verifyControllerStock(TestContext ctx, IGrid remoteGrid) {
        IGrid controllerGrid = grid(node(anchor));
        require(
            ctx,
            controllerGrid != remoteGrid && controllerGrid != wiredGrid
                && online(controllerGrid)
                && grid(node(upstreamDrive)) == controllerGrid
                && active(node(upstreamDrive)),
            "The controller-side drive completes its own native pathing after the split");
        monitorExchange(
            ctx,
            itemMonitor(controllerGrid),
            new PlayerSource(owner, (IActionHost) anchor),
            upstreamDrive,
            Blocks.cobblestone,
            UPSTREAM_STOCK);
        ctx.event(
            "held_terminal_controller",
            "cycle=" + suspensionCount
                + " tick="
                + serverTick()
                + " nativeTake=1 nativeReturn=1 stock="
                + UPSTREAM_STOCK);
    }

    private void verifyWired(TestContext ctx, IGrid grid, String step) {
        require(
            ctx,
            wiredGrid != null && wiredGrid != grid
                && grid(node(wiredDrive)) == wiredGrid
                && grid(node(wiredPort)) == wiredGrid
                && online(wiredGrid)
                && active(node(wiredPort))
                && connected(wiredEdge, node(wiredDrive), node(wiredPort)),
            "The independent physical wired grid stays intact and online");
        IAEItemStack visible = itemMonitor(grid).getStorageList()
            .findPrecise(stack(Blocks.dirt, 1));
        require(
            ctx,
            visible == null || visible.getStackSize() == 0,
            "The shared topology cannot see the independent wired stock");
        exchange(ctx, wiredPort, owner, wiredDrive, Blocks.dirt, WIRED_STOCK);
        ctx.event("held_terminal_wired", "phase=" + step + " nativeTake=1 nativeReturn=1 stock=" + WIRED_STOCK);
    }

    private void verifySuspendedAccess(TestContext ctx, String step, int tick) {
        IMEMonitor<IAEItemStack> monitor = held.getItemMonitor();
        require(
            ctx,
            serverTick() == tick && member.openContainer == held
                && member.inventory.getItemStack() == null
                && grid(faceNode) == retainedGrid
                && monitor instanceof NetworkMonitor<?>
                && monitor == itemMonitor(retainedGrid)
                && physical(localDrive, Blocks.stone) == LOCAL_STOCK,
            "The original window still submits to the retained native grid monitor on " + step);
        DriveSnapshot local = DriveSnapshot.capture(localDrive);
        DriveSnapshot upstream = DriveSnapshot.capture(upstreamDrive);
        DriveSnapshot wired = DriveSnapshot.capture(wiredDrive);
        NBTTagList backpack = member.inventory.writeToNBT(new NBTTagList());
        boolean windowDenied;
        boolean monitorDenied;
        boolean stockUnchanged;
        boolean backpackUnchanged;
        try {
            windowDenied = probeSuspendedWindow(ctx, step);
            monitorDenied = probeSuspendedMonitor(ctx, step, monitor);
            stockUnchanged = local.unchanged() && upstream.unchanged() && wired.unchanged();
            backpackUnchanged = member.inventory.writeToNBT(new NBTTagList())
                .equals(backpack);
        } finally {
            // Undo fixture-owned residue if either half of a blocked transaction reaches a disk on a red run.
            member.inventory.setItemStack(null);
            if (!member.inventory.writeToNBT(new NBTTagList())
                .equals(backpack)) member.inventory.readFromNBT(backpack);
            local.restore();
            upstream.restore();
            wired.restore();
        }
        boolean restored = local.unchanged() && upstream.unchanged()
            && wired.unchanged()
            && member.inventory.writeToNBT(new NBTTagList())
                .equals(backpack)
            && member.inventory.getItemStack() == null;
        ctx.event(
            "held_terminal_conservation",
            "phase=" + step
                + " cycle="
                + suspensionCount
                + " tick="
                + serverTick()
                + " disksUnchanged="
                + stockUnchanged
                + " backpackUnchanged="
                + backpackUnchanged
                + " restored="
                + restored);
        require(
            ctx,
            serverTick() == tick && windowDenied && monitorDenied && stockUnchanged && backpackUnchanged && restored,
            "The original window and native monitor deny extraction and insertion with no inventory change on " + step);
    }

    private boolean probeSuspendedWindow(TestContext ctx, String step) {
        held.setTargetStack(stack(Blocks.stone, 1));
        terminalInput(MonitorableAction.ROLL_UP);
        ItemStack taken = member.inventory.getItemStack();
        int count = taken == null ? 0 : taken.stackSize;
        long afterTake = physical(localDrive, Blocks.stone);

        // Still try insertion when extraction returned nothing.
        ItemStack offered = taken == null ? new ItemStack(Blocks.stone, 1) : taken.copy();
        member.inventory.setItemStack(offered.copy());
        terminalInput(MonitorableAction.PICKUP_OR_SET_DOWN);
        ItemStack remainder = member.inventory.getItemStack();
        int inserted = offered.stackSize - (remainder == null ? 0 : remainder.stackSize);
        long afterInsert = physical(localDrive, Blocks.stone);
        ctx.event(
            "held_terminal_action",
            "phase=" + step
                + " cycle="
                + suspensionCount
                + " tick="
                + serverTick()
                + " nativeState="
                + path(retainedGrid).getControllerState()
                + " faceActive="
                + faceNode.isActive()
                + " cursorTaken="
                + count
                + " cursorInserted="
                + inserted
                + " diskBefore="
                + LOCAL_STOCK
                + " diskAfterTake="
                + afterTake
                + " diskAfterInsert="
                + afterInsert);
        return taken == null && ItemStack.areItemStacksEqual(remainder, offered)
            && afterTake == LOCAL_STOCK
            && afterInsert == LOCAL_STOCK;
    }

    private boolean probeSuspendedMonitor(TestContext ctx, String step, IMEMonitor<IAEItemStack> monitor) {
        BaseActionSource source = held.getActionSource();
        IAEItemStack request = stack(Blocks.stone, 1);
        long before = physical(localDrive, Blocks.stone);
        IAEItemStack simulatedTake = monitor.extractItems(request.copy(), Actionable.SIMULATE, source);
        IAEItemStack simulatedOffer = request.copy();
        IAEItemStack simulatedRemainder = monitor.injectItems(simulatedOffer, Actionable.SIMULATE, source);
        long afterSimulation = physical(localDrive, Blocks.stone);
        IAEItemStack taken = monitor.extractItems(request.copy(), Actionable.MODULATE, source);
        long afterTake = physical(localDrive, Blocks.stone);
        IAEItemStack offered = taken == null ? request.copy() : taken.copy();
        IAEItemStack remainder = monitor.injectItems(offered, Actionable.MODULATE, source);
        long afterInsert = physical(localDrive, Blocks.stone);
        ctx.event(
            "held_terminal_monitor",
            "phase=" + step
                + " cycle="
                + suspensionCount
                + " tick="
                + serverTick()
                + " simulatedTake="
                + (simulatedTake == null ? 0 : simulatedTake.getStackSize())
                + " simulatedInsert="
                + (1 - (simulatedRemainder == null ? 0 : simulatedRemainder.getStackSize()))
                + " actualTake="
                + (taken == null ? 0 : taken.getStackSize())
                + " actualInsert="
                + (1 - (remainder == null ? 0 : remainder.getStackSize()))
                + " diskBefore="
                + before
                + " diskAfterSimulation="
                + afterSimulation
                + " diskAfterTake="
                + afterTake
                + " diskAfterInsert="
                + afterInsert);
        return simulatedTake == null && simulatedRemainder == simulatedOffer
            && simulatedRemainder.getStackSize() == 1
            && simulatedRemainder.isSameType(request)
            && taken == null
            && remainder == offered
            && remainder.getStackSize() == 1
            && remainder.isSameType(request)
            && before == afterSimulation
            && before == afterTake
            && before == afterInsert;
    }

    private void terminalAction(TestContext ctx, String step, Block marker, TileEntity origin, int stock,
        int expected) {
        require(
            ctx,
            held != null && member.openContainer == held
                && member.inventory.getItemStack() == null
                && physical(origin, marker) == stock,
            "The same server container owns the empty cursor and original stock");
        held.setTargetStack(stack(marker, 1));
        terminalInput(MonitorableAction.ROLL_UP);
        ItemStack taken = member.inventory.getItemStack();
        int count = taken == null ? 0 : taken.stackSize;
        long afterTake = physical(origin, marker);
        require(
            ctx,
            afterTake == stock - count
                && (taken == null || ItemStack.areItemStacksEqual(taken, new ItemStack(marker, 1))),
            "Cursor and physical disk match");
        if (taken != null) terminalInput(MonitorableAction.PICKUP_OR_SET_DOWN);
        long restored = physical(origin, marker);
        ctx.event(
            "held_terminal_action",
            "phase=" + step
                + " tick="
                + serverTick()
                + " nativeState="
                + path(grid(faceNode)).getControllerState()
                + " faceActive="
                + faceNode.isActive()
                + " cursorTaken="
                + count
                + " diskBefore="
                + stock
                + " diskAfterTake="
                + afterTake
                + " restored="
                + restored);
        require(
            ctx,
            expected == count && restored == stock && member.inventory.getItemStack() == null,
            "The genuine AE server action returns any taken item to its original disk and matches the expected access");
    }

    private void terminalInput(MonitorableAction action) {
        PacketMonitorableAction packet = new PacketMonitorableAction(action, 0);
        packet.serverPacketData(null, packet, member);
    }

    private static void exchange(TestContext ctx, TileInterface port, FakePlayer actor, TileEntity origin, Block marker,
        int stock) {
        PlayerSource source = new PlayerSource(actor, (IActionHost) port);
        require(
            ctx,
            port.getMonitorable(ForgeDirection.NORTH, source) == port && physical(origin, marker) == stock,
            "The actor has real access to the expected physical stock through the native interface");
        monitorExchange(ctx, port.getItemInventory(), source, origin, marker, stock);
    }

    private static void monitorExchange(TestContext ctx, IMEMonitor<IAEItemStack> inventory, BaseActionSource source,
        TileEntity origin, Block marker, int stock) {
        require(ctx, physical(origin, marker) == stock, "The monitor starts with the expected physical stock");
        IAEItemStack taken = inventory.extractItems(stack(marker, 1), Actionable.MODULATE, source);
        require(
            ctx,
            taken != null && taken.getStackSize() == 1
                && physical(origin, marker) == stock - 1
                && inventory.injectItems(taken, Actionable.MODULATE, source) == null
                && physical(origin, marker) == stock,
            "The native monitor takes and returns one real item to the original disk");
    }

    private static IMEMonitor<IAEItemStack> itemMonitor(IGrid grid) {
        return ((IStorageGrid) grid.getCache(IStorageGrid.class)).getItemInventory();
    }

    private ItemStack bind(TestContext ctx, FakePlayer actor) {
        ItemStack terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        require(
            ctx,
            use(ctx, actor, terminal, 0, Y, false) && ItemNetworkQuantumTerminal.isBound(terminal),
            "The actor acquires the legitimate anchor through native item interaction");
        return terminal;
    }

    private TileEntityNetworkQuantumNode placeCenter(TestContext ctx, int x, FakePlayer actor, ItemStack terminal) {
        claim(ctx, x, Z);
        if (ctx.world()
            .isAirBlock(x, Y - 1, Z)) {
            TestWorldFixtures.place(ctx.world(), x, Y - 1, Z, Blocks.stone, 0);
            supports.add(x);
        }
        try {
            require(ctx, use(ctx, actor, terminal, x, Y - 1, false), "A real bound terminal places the quantum center");
        } finally {
            TileEntity tile = ctx.world()
                .getTileEntity(x, Y, Z);
            if (QuantumNodePart.find(tile) != null) blocks.add(tile);
        }
        TileEntityNetworkQuantumNode center = QuantumNodePart.find(
            ctx.world()
                .getTileEntity(x, Y, Z));
        require(
            ctx,
            center != null && center.hasAnchor()
                && center.getAnchorDim() == ctx.world().provider.dimensionId
                && center.getAnchorX() == 0
                && center.getAnchorY() == Y
                && center.getAnchorZ() == Z
                && actor.getUniqueID()
                    .toString()
                    .equals(center.getPlacerUUID()),
            "The placed center holds the exact validated anchor and actual actor");
        return center;
    }

    private static boolean use(TestContext ctx, FakePlayer actor, ItemStack terminal, int x, int y, boolean shift) {
        actor.setPosition(x + 0.5, Y, Z + 2.5);
        actor.inventory.currentItem = 0;
        actor.inventory.setInventorySlotContents(0, terminal);
        actor.setSneaking(shift);
        try {
            return actor.theItemInWorldManager
                .activateBlockOrUseItem(actor, ctx.world(), terminal, x, y, Z, 1, 0.5f, 0.5f, 0.5f);
        } finally {
            actor.setSneaking(false);
            actor.inventory.setInventorySlotContents(0, null);
        }
    }

    private static IPart attach(TestContext ctx, IPartHost bus, ForgeDirection side, FakePlayer actor) {
        ItemStack stack = AEApi.instance()
            .definitions()
            .parts()
            .terminal()
            .maybeStack(1)
            .get();
        require(
            ctx,
            bus.addPart(stack, side, actor) == side && bus.getPart(side) instanceof ITerminalHost,
            "Actual ME terminal attaches to the native cable host");
        return bus.getPart(side);
    }

    private TileEntity drive(TestContext ctx, int x, int z, Block marker, int stock) {
        ItemStack driveItem = AEApi.instance()
            .definitions()
            .blocks()
            .drive()
            .maybeStack(1)
            .get();
        TileEntity drive = place(ctx, x, z, driveItem, owner);
        ItemStack disk = AEApi.instance()
            .definitions()
            .items()
            .cell1k()
            .maybeStack(1)
            .get();
        require(
            ctx,
            cell(disk).getCellInv()
                .injectItems(stack(marker, stock), Actionable.MODULATE, new PlayerSource(owner, null)) == null,
            "Write distinguishable exact stock to a native 1k cell");
        ((IInventory) drive).setInventorySlotContents(0, disk);
        require(ctx, physical(drive, marker) == stock, "Read back the actual drive's physical 1k cell");
        return drive;
    }

    private TileEntity place(TestContext ctx, int x, int z, ItemStack item, FakePlayer actor) {
        claim(ctx, x, z);
        try {
            return TestWorldFixtures.aeOwnedBlock(ctx.world(), x, Y, z, item, actor);
        } finally {
            TileEntity tile = ctx.world()
                .getTileEntity(x, Y, z);
            if (tile != null && ctx.world()
                .getBlock(x, Y, z) == Block.getBlockFromItem(item.getItem())) blocks.add(tile);
        }
    }

    private static void claim(TestContext ctx, int x, int z) {
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, Y, z)
                && ctx.world()
                    .getTileEntity(x, Y, z) == null,
            "Empty fixture position " + x + "," + z);
    }

    private static IGridConnection edgeBetween(IGridNode first, IGridNode second) {
        for (IGridConnection edge : first.getConnections()) {
            if (connected(edge, first, second)) return edge;
        }
        return null;
    }

    private static boolean connected(IGridConnection edge, IGridNode first, IGridNode second) {
        return edge != null && first != null
            && second != null
            && first.getConnections()
                .contains(edge)
            && second.getConnections()
                .contains(edge)
            && edge.getOtherSide(first) == second
            && edge.getOtherSide(second) == first;
    }

    @SuppressWarnings("unchecked")
    private static ICellInventoryHandler<IAEItemStack> cell(ItemStack disk) {
        return (ICellInventoryHandler<IAEItemStack>) AEApi.instance()
            .registries()
            .cell()
            .getCellInventory(disk, null, AEItemStackType.ITEM_STACK_TYPE);
    }

    private static long physical(TileEntity drive, Block marker) {
        ItemStack disk = ((IInventory) drive).getStackInSlot(0);
        IAEItemStack stored = cell(disk).getCellInv()
            .getAvailableItems(
                AEApi.instance()
                    .storage()
                    .createItemList())
            .findPrecise(stack(marker, 1));
        return stored == null ? 0 : stored.getStackSize();
    }

    private static IAEItemStack stack(Block block, int quantity) {
        return AEItemStack.create(new ItemStack(block, quantity));
    }

    private static int serverTick() {
        return MinecraftServer.getServer()
            .getTickCounter();
    }

    private static int actorId(FakePlayer actor) {
        return AEApi.instance()
            .registries()
            .players()
            .getID(actor);
    }

    private static IGridNode node(TileEntity tile) {
        return NativeSecurityStationSupport.node(tile);
    }

    private static IGrid grid(IGridNode node) {
        return node == null ? null : node.getGrid();
    }

    private static boolean active(IGridNode node) {
        return grid(node) != null && node.isActive() && node.meetsChannelRequirements();
    }

    private static boolean powered(IGrid grid) {
        IEnergyGrid energy = grid.getCache(IEnergyGrid.class);
        return energy.isNetworkPowered();
    }

    private static IPathingGrid path(IGrid grid) {
        return grid.getCache(IPathingGrid.class);
    }

    private static boolean online(IGrid grid) {
        return grid != null && powered(grid)
            && !path(grid).isNetworkBooting()
            && path(grid).getControllerState() == ControllerState.CONTROLLER_ONLINE;
    }

    private static boolean conflict(IGrid grid) {
        return grid != null && !path(grid).isNetworkBooting()
            && path(grid).getControllerState() == ControllerState.CONTROLLER_CONFLICT;
    }

    private static ISecurityGrid security(IGrid grid) {
        return grid.getCache(ISecurityGrid.class);
    }

    private static void require(TestContext ctx, boolean condition, String detail) {
        TestWorldFixtures.require(ctx, condition, detail);
    }

    private boolean quantized(TestContext ctx) {
        return QuantumControllerRegistry.get(ctx.world())
            .isQuantized(0, Y, Z);
    }

    private void move(TestContext ctx, Phase next) {
        ctx.event("held_terminal_phase", "phase=" + next + " tick=" + serverTick());
        phase = next;
        since = ctx.tick();
    }

    @Override
    public void cleanup(TestContext ctx) {
        TestWorldFixtures.requireTestWorld(ctx.world());
        RuntimeException failure = null;
        if (held != null) {
            try {
                // The original cursor was empty. Discard only this fixture's failed transaction residue.
                member.inventory.setItemStack(null);
                held.onContainerClosed(member);
            } catch (RuntimeException error) {
                failure = error;
            } finally {
                if (member.openContainer == held) member.openContainer = previous;
                held = null;
            }
        }
        for (int index = blocks.size() - 1; index >= 0; index--) {
            TileEntity tile = blocks.get(index);
            try {
                require(
                    ctx,
                    ctx.world()
                        .getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile,
                    "Cleanup only removes the exact fixture tiles");
                if (tile == anchor && quantized(ctx)) {
                    QuantumControllerEventHandler.cancelStructure(ctx.world(), QuantumControllerRegistry.pack(0, Y, Z));
                }
                if (tile instanceof AEBaseTile nativeTile) nativeTile.disableDrops();
                require(
                    ctx,
                    ctx.world()
                        .setBlockToAir(tile.xCoord, tile.yCoord, tile.zCoord),
                    "Remove the owned tile");
            } catch (RuntimeException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        for (int x : supports) {
            try {
                require(
                    ctx,
                    ctx.world()
                        .getBlock(x, Y - 1, Z) == Blocks.stone
                        && ctx.world()
                            .getBlockMetadata(x, Y - 1, Z) == 0
                        && ctx.world()
                            .setBlockToAir(x, Y - 1, Z),
                    "Cleanup only removes the original fixture supports");
            } catch (RuntimeException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        blocks.clear();
        supports.clear();
        if (failure != null) throw failure;
    }
}
