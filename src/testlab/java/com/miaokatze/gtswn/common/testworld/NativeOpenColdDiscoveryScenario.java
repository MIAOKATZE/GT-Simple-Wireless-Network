// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.WorldServer;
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

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.definitions.IBlockDefinition;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.parts.IPart;
import appeng.api.storage.ICellInventoryHandler;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.AEColor;
import appeng.me.GridNode;
import appeng.parts.networking.PartCable;
import appeng.tile.AEBaseTile;
import appeng.tile.networking.TileCableBus;
import appeng.util.Platform;
import appeng.util.item.AEItemStack;
import appeng.util.item.AEItemStackType;

/** Native ordinary-cable discovery against a legitimately recovered, paused open quantum grid. */
final class NativeOpenColdDiscoveryScenario implements TestScenario {

    static final String IMMEDIATE_ID = "quantum.native_cold_discovery_immediate";
    static final String SECURED_ID = "quantum.native_cold_discovery_secured";
    private static final int Y = TestWorldFixtures.Y;
    private static final int COLD_Z = 12;
    private static final int CABLE_X = -11;
    private static final int COLD_STOCK = 40, WIRED_STOCK = 11;

    private enum Phase {
        BIND,
        LINK,
        COLD,
        DRAIN,
        RESUME
    }

    private static final class Site {

        final int x, y, z;
        final Block block;

        Site(int x, int y, int z, Block block) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.block = block;
        }
    }

    private final boolean securedPeer;
    private final List<Site> sites = new ArrayList<>();
    private FakePlayer owner;
    private TileEntity anchor, station, coldDrive, wiredDrive;
    private TileEntityNetworkQuantumNode first, second;
    private TileCableBus coldHost, wiredHost;
    private PartCable coldCable, wiredCable, legalCable;
    private GridNode coldNode, wiredNode;
    private IPart attachment;
    private IGridConnection sideEdge, legalEdge;
    private ItemStack terminal, coldDisk, wiredDisk;
    private IGrid coldGrid, wiredGrid;
    private String generation;
    private Phase phase;
    private long since;
    private Set<Integer> beforeDrops;
    private int directionalAttempts;
    private long peerKeyAtAttempt;

    NativeOpenColdDiscoveryScenario(boolean securedPeer) {
        this.securedPeer = securedPeer;
    }

    @Override
    public String id() {
        return securedPeer ? SECURED_ID : IMMEDIATE_ID;
    }

    @Override
    public String description() {
        return "Actual AE glass cable discovery keeps the finding part and isolated physical stock when a cold merge is refused";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 1300;
    }

    @Override
    public void start(TestContext ctx) {
        TestWorldFixtures.requireTestWorld(ctx.world());
        owner = NativeSecurityStationSupport.actor(ctx, "owner");
        var blocks = AEApi.instance()
            .definitions()
            .blocks();
        anchor = place(ctx, 0, -8, blocks.controller());
        place(ctx, 1, -8, blocks.energyCellCreative());
        coldDrive = place(ctx, -13, COLD_Z, blocks.drive());
        coldDisk = loadDisk(ctx, coldDrive, Blocks.stone, COLD_STOCK);
        place(ctx, -14, COLD_Z, blocks.energyCellCreative());
        station = place(ctx, -12, 10, blocks.security());
        wiredDrive = place(ctx, -10, 9, blocks.drive());
        wiredDisk = loadDisk(ctx, wiredDrive, Blocks.dirt, WIRED_STOCK);
        place(ctx, -9, 9, blocks.energyCellCreative());
        coldHost = cable(ctx, CABLE_X, COLD_Z, AEColor.Blue);
        wiredHost = cable(ctx, CABLE_X, 11, AEColor.Red);
        cable(ctx, CABLE_X, 10, AEColor.Transparent);
        cable(ctx, -10, 10, AEColor.Transparent);
        legalCable = cablePart(cable(ctx, -10, 11, AEColor.Blue));
        TileCableBus source = securedPeer ? coldHost : wiredHost;
        ItemStack side = AEApi.instance()
            .definitions()
            .parts()
            .terminal()
            .maybeStack(1)
            .get();
        require(
            ctx,
            source.addPart(side, ForgeDirection.UP, owner) == ForgeDirection.UP,
            "The finding glass cable's real host accepts an original side terminal");
        attachment = source.getPart(ForgeDirection.UP);
        move(ctx, Phase.BIND);
    }

    @Override
    public void tick(TestContext ctx) throws Exception {
        if (ctx.tick() - since > 290) {
            ctx.fail("Timed out in " + phase + " for " + id());
            return;
        }
        IGridNode anchorNode = node(anchor);
        switch (phase) {
            case BIND -> {
                if (!active(anchorNode) || !active(node(wiredDrive)) || !active(node(station))) return;
                terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
                require(
                    ctx,
                    gesture(ctx, terminal, anchor.xCoord, anchor.yCoord, anchor.zCoord, false)
                        && ItemNetworkQuantumTerminal.isBound(terminal)
                        && !QuantumTerminalAccess.isNetworkSafetyEnabled(ctx.world(), anchor.xCoord, Y, anchor.zCoord),
                    "The actual loaded anchor binds under its ordinary no-station OFF rule");
                first = placeCenter(ctx, -12, COLD_Z);
                second = placeCenter(ctx, -18, COLD_Z);
                generation = first.getAnchorGeneration();
                move(ctx, Phase.LINK);
            }
            case LINK -> {
                if (!first.isLinked() || !second.isLinked() || !active(node(coldDrive))) return;
                IGridNode center = first.getCoreGridNode();
                IGridNode relay = QuantumSharedBridgeHub.relayFor(center);
                if (relay == null || QuantumSharedBridgeHub.relayFor(second.getCoreGridNode()) != relay
                    || edge(relay, anchorNode) == null) return;
                require(
                    ctx,
                    !generation.isEmpty() && generation.equals(second.getAnchorGeneration())
                        && first.sharedColdReceipt() == 0
                        && second.sharedColdReceipt() == 0,
                    "Both native placements preserve the real open anchor generation and unsigned proof state");
                stock(ctx, anchorNode.getGrid(), node(wiredDrive).getGrid(), true);
                ItemStack pause = terminal.copy();
                require(
                    ctx,
                    gesture(ctx, pause, anchor.xCoord, Y, anchor.zCoord, true)
                        && registry(ctx).isSuspendedController(anchorPosition()),
                    "The real terminal pause leaves the original controller loaded and registered");
                TileEntityNetworkQuantumNode reloadedFirst = TestWorldFixtures.reloadQuantumNode(ctx.world(), first);
                TileEntityNetworkQuantumNode reloadedSecond = TestWorldFixtures.reloadQuantumNode(ctx.world(), second);
                require(
                    ctx,
                    reloadedFirst != null && reloadedSecond != null
                        && reloadedFirst != first
                        && reloadedSecond != second,
                    "The original remote center NBT goes through native unload and reload with new live identities");
                first = reloadedFirst;
                second = reloadedSecond;
                move(ctx, Phase.COLD);
            }
            case COLD -> {
                IGridNode a = first.getCoreGridNode(), b = second.getCoreGridNode();
                if (a == null || b == null) return;
                IGridNode relay = QuantumSharedBridgeHub.relayFor(a);
                if (relay == null || relay != QuantumSharedBridgeHub.relayFor(b)
                    || edge(a, relay) == null
                    || edge(b, relay) == null) return;
                coldNode = (GridNode) cablePart(coldHost).getGridNode();
                wiredNode = (GridNode) cablePart(wiredHost).getGridNode();
                coldGrid = a.getGrid();
                wiredGrid = node(wiredDrive).getGrid();
                if (coldNode.getGrid() != coldGrid || wiredNode.getGrid() != wiredGrid
                    || !security(wiredGrid).isAvailable()
                    || wiredNode.getLastSecurityKey() == -1) return;
                if (coldNode.getLastSecurityKey() != -1) return;
                require(
                    ctx,
                    anchor == ctx.world()
                        .getTileEntity(anchor.xCoord, Y, anchor.zCoord)
                        && registry(ctx).isSuspendedController(anchorPosition())
                        && generation.equals(first.getAnchorGeneration())
                        && generation.equals(second.getAnchorGeneration())
                        && relay.getConnections()
                            .size() == 2
                        && QuantumSharedBridgeHub.uplinkFor(relay) == null
                        && coldGrid != wiredGrid
                        && coldGrid != anchorNode.getGrid()
                        && !QuantumSharedBridgeHub.permitsColdNativeMerge(wiredNode, coldNode),
                    "Natural dormant recovery created two reciprocal branches and no uplink, with a proven cold refusal");
                if (ctx.tick() - since < 20 || !QuantumSharedBridgeHub.standaloneConflicts(coldGrid)) return;
                stock(ctx, coldGrid, wiredGrid, false);
                discover(ctx);
                move(ctx, Phase.DRAIN);
            }
            case DRAIN -> {
                if (ctx.tick() - since < 20) return;
                verifyCables(ctx);
                stock(ctx, coldGrid, wiredGrid, false);
                exchange(ctx, wiredDrive, wiredGrid, Blocks.dirt, WIRED_STOCK);
                require(
                    ctx,
                    gesture(ctx, terminal, anchor.xCoord, Y, anchor.zCoord, false)
                        && registry(ctx).isQuantized(anchor.xCoord, Y, anchor.zCoord),
                    "The actual owner resumes the original anchor with its binding");
                move(ctx, Phase.RESUME);
            }
            case RESUME -> {
                if (!first.isLinked() || !second.isLinked() || !active(node(coldDrive))) return;
                stock(
                    ctx,
                    first.getCoreGridNode()
                        .getGrid(),
                    node(wiredDrive).getGrid(),
                    true);
                exchange(
                    ctx,
                    coldDrive,
                    first.getCoreGridNode()
                        .getGrid(),
                    Blocks.stone,
                    COLD_STOCK);
                ctx.pass(
                    "Cold-only refusal preserved the ordinary cable and side part, native discovery and physical stocks");
            }
        }
    }

    private void discover(TestContext ctx) {
        coldCable = cablePart(coldHost);
        wiredCable = cablePart(wiredHost);
        GridNode source = securedPeer ? coldNode : wiredNode;
        GridNode peer = securedPeer ? wiredNode : coldNode;
        PartCable changedCable = securedPeer ? coldCable : wiredCable;
        require(
            ctx,
            !Platform.securityCheck(peer, source) && (peer.getLastSecurityKey() == -1) != securedPeer
                && edge(source, peer) == null,
            "Native AE permits this pair and the peer's natural key selects the intended discovery pass");
        IGridNode attachmentNode = attachment.getGridNode();
        sideEdge = edge(source, attachmentNode);
        require(
            ctx,
            sideEdge != null && sideEdge.getDirection(source) == ForgeDirection.UNKNOWN,
            "The real side terminal has its original reciprocal internal edge");
        if (!securedPeer) {
            require(
                ctx,
                legalCable.getGridNode()
                    .getGrid() == wiredGrid && edge(source, legalCable.getGridNode()) == null,
                "The eastern legal cable is in the source's grid through the northern backup path");
        }
        beforeDrops = localDropIds(ctx.world());
        directionalAttempts = 0;
        peerKeyAtAttempt = Long.MIN_VALUE;
        TestWorldProbes.watchNativeConnections((first, second) -> {
            if (first == peer && second == source) {
                directionalAttempts++;
                peerKeyAtAttempt = peer.getLastSecurityKey();
            }
        });
        try {
            require(
                ctx,
                changedCable.changeColor(securedPeer ? AEColor.Red : AEColor.Blue, owner),
                "The actual AE cable changes color in place and invokes its original neighbor discovery");
        } finally {
            TestWorldProbes.watchNativeConnections(null);
        }
        legalEdge = edge(source, legalCable.getGridNode());
        ctx.event(
            "cold_native_discovery_attempt",
            "case=" + id()
                + ";peerKey="
                + peerKeyAtAttempt
                + ";directedAttempts="
                + directionalAttempts
                + ";legalEast="
                + (legalEdge != null));
        require(
            ctx,
            directionalAttempts > 0 && (peerKeyAtAttempt == -1) != securedPeer && edge(source, peer) == null,
            "The actual intended GridConnection invocation reached the guard and left the boundary disconnected");
    }

    private void verifyCables(TestContext ctx) {
        TileCableBus host = securedPeer ? coldHost : wiredHost;
        IGridNode source = securedPeer ? coldNode : wiredNode;
        Set<Integer> newDrops = localDropIds(ctx.world());
        newDrops.removeAll(beforeDrops);
        boolean coldPresent = tile(ctx.world(), coldHost) == coldHost
            && coldHost.getPart(ForgeDirection.UNKNOWN) == coldCable;
        boolean wiredPresent = tile(ctx.world(), wiredHost) == wiredHost
            && wiredHost.getPart(ForgeDirection.UNKNOWN) == wiredCable;
        boolean sidePresent = host.getPart(ForgeDirection.UP) == attachment
            && edge(source, attachment.getGridNode()) == sideEdge;
        ctx.event(
            "cold_native_discovery_cables",
            "phase=" + phase
                + ";coldCable="
                + coldPresent
                + ";wiredCable="
                + wiredPresent
                + ";sidePart="
                + sidePresent
                + ";drops="
                + newDrops.size());
        require(
            ctx,
            coldPresent && wiredPresent
                && sidePresent
                && newDrops.isEmpty()
                && coldNode.getGrid() == coldGrid
                && wiredNode.getGrid() == wiredGrid
                && edge(coldNode, wiredNode) == null,
            "Both original cable parts, their hosts and the side terminal survive on separate grids without a drop");
        if (!securedPeer) {
            require(
                ctx,
                legalEdge != null && edge(source, legalCable.getGridNode()) == legalEdge
                    && legalEdge.getDirection(source) == ForgeDirection.EAST
                    && legalEdge.getDirection(legalCable.getGridNode()) == ForgeDirection.WEST,
                "Discovery continued from the refused southern neighbor to the real reciprocal eastern edge");
        }
    }

    private TileEntityNetworkQuantumNode placeCenter(TestContext ctx, int x, int z) {
        support(ctx, x, z);
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, Y, z),
            "The native quantum placement coordinate is vacant");
        require(ctx, gesture(ctx, terminal, x, Y - 1, z, false), "The bound terminal performs real quantum placement");
        TileEntity host = ctx.world()
            .getTileEntity(x, Y, z);
        remember(ctx.world(), x, Y, z);
        TileEntityNetworkQuantumNode center = QuantumNodePart.find(host);
        require(
            ctx,
            center != null && owner.getUniqueID()
                .toString()
                .equals(center.getPlacerUUID()),
            "Actual terminal placement records the original actor on the native part");
        return center;
    }

    private TileCableBus cable(TestContext ctx, int x, int z, AEColor color) {
        support(ctx, x, z);
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, Y, z),
            "The ordinary cable placement coordinate is vacant");
        ItemStack glass = AEApi.instance()
            .definitions()
            .parts()
            .cableGlass()
            .stack(color, 1);
        boolean used = gesture(ctx, glass, x, Y - 1, z, false);
        remember(ctx.world(), x, Y, z);
        TileEntity tile = ctx.world()
            .getTileEntity(x, Y, z);
        require(
            ctx,
            used && glass.stackSize == 0
                && tile instanceof TileCableBus
                && ((TileCableBus) tile).getPart(ForgeDirection.UNKNOWN) instanceof PartCable,
            "Ordinary AE activation consumes exactly one glass cable and installs a native center");
        return (TileCableBus) tile;
    }

    private boolean gesture(TestContext ctx, ItemStack stack, int x, int y, int z, boolean shift) {
        ItemStack previous = owner.inventory.getStackInSlot(0);
        owner.setPosition(x + .5, Y, z + 1.5);
        owner.setSneaking(shift);
        owner.inventory.setInventorySlotContents(0, stack);
        try {
            return owner.theItemInWorldManager
                .activateBlockOrUseItem(owner, ctx.world(), stack, x, y, z, 1, .5F, .5F, .5F);
        } finally {
            owner.inventory.setInventorySlotContents(0, previous);
            owner.setSneaking(false);
        }
    }

    private TileEntity place(TestContext ctx, int x, int z, IBlockDefinition definition) {
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, Y, z),
            "The owned AE fixture coordinate is vacant");
        try {
            return TestWorldFixtures.aeOwnedBlock(
                ctx.world(),
                x,
                Y,
                z,
                definition.maybeStack(1)
                    .get(),
                owner);
        } finally {
            remember(ctx.world(), x, Y, z);
        }
    }

    private void support(TestContext ctx, int x, int z) {
        if (!ctx.world()
            .isAirBlock(x, Y - 1, z)) return;
        TestWorldFixtures.place(ctx.world(), x, Y - 1, z, Blocks.stone, 0);
        remember(ctx.world(), x, Y - 1, z);
    }

    private void remember(WorldServer world, int x, int y, int z) {
        if (!world.isAirBlock(x, y, z)) sites.add(new Site(x, y, z, world.getBlock(x, y, z)));
    }

    @Override
    public void cleanup(TestContext ctx) {
        TestWorldProbes.watchNativeConnections(null);
        WorldServer world = ctx.world();
        if (beforeDrops != null) {
            for (EntityItem item : localDrops(world)) {
                if (!beforeDrops.contains(item.getEntityId())) item.setDead();
            }
        }
        for (int index = sites.size() - 1; index >= 0; index--) {
            Site site = sites.get(index);
            if (world.isAirBlock(site.x, site.y, site.z)) continue;
            require(
                ctx,
                world.getBlock(site.x, site.y, site.z) == site.block,
                "Cleanup operates only on the owned fixture block");
            TileEntity tile = world.getTileEntity(site.x, site.y, site.z);
            if (tile instanceof AEBaseTile aeTile) aeTile.disableDrops();
            world.setBlockToAir(site.x, site.y, site.z);
        }
        if (anchor != null && !registry(ctx).registeredStructure(anchorPosition())
            .isEmpty()) {
            QuantumControllerEventHandler.cancelStructure(world, anchorPosition());
        }
        sites.clear();
    }

    private ItemStack loadDisk(TestContext ctx, TileEntity tile, Block item, int quantity) {
        ItemStack disk = AEApi.instance()
            .definitions()
            .items()
            .cell1k()
            .maybeStack(1)
            .get();
        require(
            ctx,
            cell(disk).getCellInv()
                .injectItems(stack(item, quantity), Actionable.MODULATE, new PlayerSource(owner, null)) == null,
            "A real native cell contains the unique fixture material");
        ((IInventory) tile).setInventorySlotContents(0, disk);
        return disk;
    }

    private void stock(TestContext ctx, IGrid cold, IGrid wired, boolean coldAvailable) {
        long stone = physical(coldDrive, Blocks.stone), dirt = physical(wiredDrive, Blocks.dirt);
        boolean disks = ((IInventory) coldDrive).getStackInSlot(0) == coldDisk
            && ((IInventory) wiredDrive).getStackInSlot(0) == wiredDisk;
        ctx.event(
            "cold_native_discovery_stock",
            "phase=" + phase + ";stone=" + stone + ";dirt=" + dirt + ";coldAvailable=" + coldAvailable);
        require(
            ctx,
            disks && stone == COLD_STOCK
                && dirt == WIRED_STOCK
                && cold != wired
                && amount(monitor(cold), Blocks.dirt) == 0
                && amount(monitor(wired), Blocks.stone) == 0
                && amount(monitor(wired), Blocks.dirt) == WIRED_STOCK
                && amount(monitor(cold), Blocks.stone) == (coldAvailable ? COLD_STOCK : 0),
            "The two original physical disks retain their exact independently visible stocks");
    }

    private void exchange(TestContext ctx, TileEntity drive, IGrid grid, Block marker, int quantity) {
        PlayerSource actor = new PlayerSource(owner, null);
        IMEMonitor<IAEItemStack> items = monitor(grid);
        IAEItemStack obtained = items.extractItems(stack(marker, 1), Actionable.MODULATE, actor);
        require(
            ctx,
            obtained != null && obtained.getStackSize() == 1 && physical(drive, marker) == quantity - 1,
            "The native ME withdrawal debits the original physical cell");
        require(
            ctx,
            items.injectItems(obtained, Actionable.MODULATE, actor) == null && physical(drive, marker) == quantity,
            "The native ME return credits the original physical cell");
    }

    private static long amount(IMEMonitor<IAEItemStack> monitor, Block item) {
        IAEItemStack stack = monitor.getStorageList()
            .findPrecise(stack(item, 1));
        return stack == null ? 0 : stack.getStackSize();
    }

    private static long physical(TileEntity drive, Block item) {
        ItemStack disk = ((IInventory) drive).getStackInSlot(0);
        IAEItemStack found = cell(disk).getCellInv()
            .getAvailableItems(
                AEApi.instance()
                    .storage()
                    .createItemList())
            .findPrecise(stack(item, 1));
        return found == null ? 0 : found.getStackSize();
    }

    @SuppressWarnings("unchecked")
    private static ICellInventoryHandler<IAEItemStack> cell(ItemStack disk) {
        return (ICellInventoryHandler<IAEItemStack>) AEApi.instance()
            .registries()
            .cell()
            .getCellInventory(disk, null, AEItemStackType.ITEM_STACK_TYPE);
    }

    private static IAEItemStack stack(Block item, int quantity) {
        return AEItemStack.create(new ItemStack(item, quantity));
    }

    private static IMEMonitor<IAEItemStack> monitor(IGrid grid) {
        return ((IStorageGrid) grid.getCache(IStorageGrid.class)).getItemInventory();
    }

    private static ISecurityGrid security(IGrid grid) {
        return grid.getCache(ISecurityGrid.class);
    }

    private static IGridNode node(TileEntity tile) {
        return NativeSecurityStationSupport.node(tile);
    }

    private static boolean active(IGridNode node) {
        return node != null && node.getGrid() != null && node.isActive();
    }

    private static PartCable cablePart(TileCableBus bus) {
        return (PartCable) bus.getPart(ForgeDirection.UNKNOWN);
    }

    private static TileEntity tile(WorldServer world, TileEntity reference) {
        return world.getTileEntity(reference.xCoord, reference.yCoord, reference.zCoord);
    }

    private static IGridConnection edge(IGridNode first, IGridNode second) {
        if (first == null || second == null) return null;
        for (IGridConnection edge : first.getConnections()) {
            if (edge.getOtherSide(first) == second && second.getConnections()
                .contains(edge)) return edge;
        }
        return null;
    }

    private static Set<Integer> localDropIds(WorldServer world) {
        Set<Integer> ids = new HashSet<>();
        for (EntityItem item : localDrops(world)) ids.add(item.getEntityId());
        return ids;
    }

    @SuppressWarnings("unchecked")
    private static List<EntityItem> localDrops(WorldServer world) {
        return world
            .getEntitiesWithinAABB(EntityItem.class, AxisAlignedBB.getBoundingBox(-14, Y - 1, 8, -8, Y + 3, 14));
    }

    private static QuantumControllerRegistry registry(TestContext ctx) {
        return QuantumControllerRegistry.get(ctx.world());
    }

    private long anchorPosition() {
        return QuantumControllerRegistry.pack(anchor.xCoord, Y, anchor.zCoord);
    }

    private void move(TestContext ctx, Phase next) {
        phase = next;
        since = ctx.tick();
    }

    private static void require(TestContext ctx, boolean condition, String detail) {
        TestWorldFixtures.require(ctx, condition, detail);
    }
}
