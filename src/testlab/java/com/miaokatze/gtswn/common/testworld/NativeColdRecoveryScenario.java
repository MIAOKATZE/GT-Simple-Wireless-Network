// SPDX-License-Identifier: AGPL-3.0-only

package com.miaokatze.gtswn.common.testworld;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityFailure;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub.Branch;
import com.miaokatze.gtswn.common.quantum.QuantumSharedColdAdmission;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.AEApi;
import appeng.api.config.SecurityPermissions;
import appeng.api.definitions.IItemDefinition;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.tile.AEBaseTile;
import appeng.tile.misc.TileSecurity;
import appeng.tile.networking.TileController;

/** Real native relay, grid, cards and receipts; fixture controls contention within one server tick. */
final class NativeColdRecoveryScenario implements TestScenario {

    private static final int Y = TestWorldFixtures.Y;
    private static final int ANCHOR = -24, FIRST_MEMBER = -16, FIRST_CANDIDATE = 4, SPACING = 4;
    private final int b, r;
    private final boolean countAuthorizations, baseline;
    private final List<TileEntity> placed = new ArrayList<>();
    private RelayFixture blocked, healthy;
    private FakePlayer owner;
    private Method maintainCold;
    private Field members;
    private int phase, warmTick, observedTick;

    NativeColdRecoveryScenario(int existing, int waiting, boolean baseline) {
        this(existing, waiting, true, baseline);
    }

    private NativeColdRecoveryScenario(int existing, int waiting, boolean countAuthorizations, boolean baseline) {
        b = existing;
        r = waiting;
        this.countAuthorizations = countAuthorizations;
        this.baseline = baseline;
    }

    static void register(boolean baseline) {
        TestWorldManager.register(new NativeColdRecoveryScenario(2, 2, baseline));
        TestWorldManager.register(new NativeColdRecoveryScenario(2, 4, baseline));
        TestWorldManager.register(new NativeColdRecoveryScenario(3, 2, baseline));
    }

    static void registerBehavior() {
        TestWorldManager.register(new NativeColdRecoveryScenario(2, 4, false, false));
    }

    @Override
    public String id() {
        return countAuthorizations ? "quantum.native_cold_recovery_b" + b + "_r" + r : "quantum.native_cold_recovery";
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
    public void start(TestContext ctx) throws Exception {
        require(ctx, TestWorldProbes.enabled(), "Cold recovery uses the active native observer");
        owner = actor(ctx, "owner");
        maintainCold = TileEntityNetworkQuantumNode.class.getDeclaredMethod("maintainSharedCold");
        maintainCold.setAccessible(true);
        members = QuantumSharedBridgeHub.class.getDeclaredField("members");
        members.setAccessible(true);
        blocked = new RelayFixture(ctx, -10, b, r, true);
        healthy = new RelayFixture(ctx, 10, 1, 3, false);
        phase = 0;
    }

    @Override
    public void tick(TestContext ctx) throws Exception {
        if (phase == 0) {
            if (!blocked.ready() || !healthy.ready()) return;
            blocked.placeExisting(ctx);
            healthy.placeExisting(ctx);
            phase++;
            return;
        }
        if (phase == 1) {
            if (!blocked.warm(blocked.existing) || !healthy.warm(healthy.existing)) return;
            blocked.placeWaiting(ctx);
            healthy.placeWaiting(ctx);
            phase++;
            return;
        }
        if (phase == 2) {
            if (!blocked.warm(blocked.waiting) || !healthy.warm(healthy.waiting)) return;
            warmTick = serverTick();
            phase++;
            return;
        }
        if (phase == 3) {
            if (serverTick() == warmTick) return;
            observedTick = serverTick();
            ctx.event("native_cold_recovery_window", "warmTick=" + warmTick + " serverTick=" + observedTick);
            blocked.cutUplink(ctx);
            healthy.cutUplink(ctx);
            blocked.revokeLast(ctx);
            observeBlocked(ctx);
            observeHealthy(ctx);
            blocked.restoreCard(ctx);
            phase++;
            return;
        }
        if (serverTick() == observedTick) return;
        // Natural maintenance may already have joined this candidate by the following callback.
        TileEntityNetworkQuantumNode recovering = blocked.waiting.get(0);
        if (recovering.sharedBridgeBranch() == null) maintain(recovering);
        if (recovering.sharedBridgeBranch() == null) return;
        blocked.assertJoined(ctx, recovering);
        ctx.pass("Native cold recovery limits verified with a healthy competing relay and real card regrant");
    }

    private void observeBlocked(TestContext ctx) {
        try (NativeColdRecoveryProbe probe = countAuthorizations ? new NativeColdRecoveryProbe(observedTick) : null) {
            for (TileEntityNetworkQuantumNode candidate : blocked.waiting) {
                attempt(probe, candidate);
                require(
                    ctx,
                    candidate.sharedBridgeBranch() == null && candidate.sharedColdPending(),
                    "The previously linked candidate stays pending without merging into the revoked relay");
            }
            if (probe != null) {
                probe.report(ctx, "revoked", b, 0);
                require(
                    ctx,
                    probe.requests == r && probe.candidateChecks >= 1,
                    "Cold candidate authorization was reached");
                require(ctx, probe.constructions == 0, "Revoked relay made no native candidate connection");
                if (baseline) {
                    require(
                        ctx,
                        probe.candidateChecks == r && probe.memberChecks == b * r
                            && probe.permissionReads == r + b * r
                            && probe.reserved == 0,
                        "Baseline rechecks all B existing members and reads their original station on each R request");
                } else {
                    require(
                        ctx,
                        probe.memberChecks == b && probe.permissionReads <= b + r && probe.reserved == 0,
                        "One complete member check covers the revoked relay without spending a native connection slot");
                }
            }
        }
        blocked.assertCut(ctx);
    }

    private void observeHealthy(TestContext ctx) {
        try (NativeColdRecoveryProbe probe = countAuthorizations ? new NativeColdRecoveryProbe(observedTick) : null) {
            int joined = 0;
            for (TileEntityNetworkQuantumNode candidate : healthy.waiting) {
                attempt(probe, candidate);
                if (candidate.sharedBridgeBranch() == null) continue;
                healthy.assertJoined(ctx, candidate);
                joined++;
            }
            require(
                ctx,
                serverTick() == observedTick && joined > 0 && joined <= 2,
                "At least one healthy candidate joins during the same tick within the connection limit");
            ctx.event("native_cold_recovery_progress", "serverTick=" + observedTick + " healthyJoined=" + joined);
            if (probe != null) {
                probe.report(ctx, "healthy", 1, joined);
                require(
                    ctx,
                    probe.constructions == joined && probe.reserved == joined && probe.deferred > 0,
                    "The healthy relay uses native budget slots and its remaining candidate encounters the limit");
            }
        }
    }

    private void attempt(NativeColdRecoveryProbe probe, TileEntityNetworkQuantumNode candidate) {
        if (probe == null) maintain(candidate);
        else probe.observe(candidate, () -> maintain(candidate));
    }

    private void maintain(TileEntityNetworkQuantumNode candidate) {
        try {
            if (!(Boolean) maintainCold.invoke(candidate))
                throw new IllegalStateException("The fixture candidate did not enter the dormant path");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native cold maintenance failed", error);
        }
    }

    private final class RelayFixture {

        final int z, oldCount, waitingCount;
        final boolean revocable;
        final TileController anchor;
        final TileSecurity station;
        final List<TileEntityNetworkQuantumNode> existing = new ArrayList<>();
        final List<TileEntityNetworkQuantumNode> waiting = new ArrayList<>();
        final Map<TileEntityNetworkQuantumNode, ItemStack> cards = new HashMap<>();
        final Map<TileEntityNetworkQuantumNode, Branch> branches = new HashMap<>();
        ItemStack terminal, removedCard;
        IGridNode relay;

        RelayFixture(TestContext ctx, int z, int oldCount, int waitingCount, boolean revocable) {
            this.z = z;
            this.oldCount = oldCount;
            this.waitingCount = waitingCount;
            this.revocable = revocable;
            anchor = (TileController) place(
                ctx,
                ANCHOR,
                z,
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .controller());
            place(
                ctx,
                ANCHOR + 1,
                z,
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .energyCellCreative());
            station = (TileSecurity) place(
                ctx,
                FIRST_MEMBER,
                z + 1,
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .security());
            place(
                ctx,
                FIRST_MEMBER,
                z + 2,
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .energyCellCreative());
        }

        boolean ready() {
            IGridNode stationNode = NativeJoinTiming.readyNode(station);
            return stationNode != null && stationNode.isActive()
                && ItemNetworkQuantumTerminal.isControllerActive(anchor);
        }

        void placeExisting(TestContext ctx) {
            terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
            owner.setPosition(ANCHOR + .5, Y, z + 2.5);
            owner.inventory.setInventorySlotContents(0, terminal);
            try {
                ((ItemNetworkQuantumTerminal) terminal.getItem()).onItemUseFirst(
                    terminal,
                    owner,
                    ctx.world(),
                    ANCHOR,
                    Y,
                    z,
                    ForgeDirection.SOUTH.ordinal(),
                    .5F,
                    .5F,
                    .5F);
            } finally {
                owner.inventory.setInventorySlotContents(0, null);
            }
            require(ctx, ItemNetworkQuantumTerminal.isBound(terminal), "Actual controller callback binds a terminal");
            for (int i = 0; i < oldCount; i++) {
                FakePlayer actor = revocable ? actor(ctx, "existing-" + i) : owner;
                ItemStack card = revocable ? NativeSecurityStationSupport.allPermissionsCard(actor) : null;
                if (card != null) require(
                    ctx,
                    NativeSecurityStationSupport.insertCard(ctx, station, owner, card) == null,
                    "Real station accepts its existing member card");
                TileEntityNetworkQuantumNode center = placeCenter(ctx, FIRST_MEMBER + SPACING * i, z, actor, terminal);
                existing.add(center);
                if (card != null) cards.put(center, card);
            }
        }

        void placeWaiting(TestContext ctx) {
            for (int i = 0; i < waitingCount; i++) {
                waiting.add(placeCenter(ctx, FIRST_CANDIDATE + SPACING * i, z, owner, terminal));
            }
        }

        boolean warm(List<TileEntityNetworkQuantumNode> centers) {
            IGridNode stationNode = NativeSecurityStationSupport.node(station);
            for (TileEntityNetworkQuantumNode center : centers) {
                if (!center.isLinked() || center.sharedColdReceipt() == 0
                    || stationNode == null
                    || center.getCoreGridNode()
                        .getGrid() != stationNode.getGrid())
                    return false;
            }
            return true;
        }

        void cutUplink(TestContext ctx) {
            for (TileEntityNetworkQuantumNode candidate : waiting) {
                long receipt = candidate.sharedColdReceipt();
                candidate.sharedBridgeWithdraw(QuantumSecurityFailure.NONE);
                require(
                    ctx,
                    candidate.sharedBridgeBranch() == null && candidate.sharedColdReceipt() == receipt,
                    "Withdraw a candidate while preserving its authentic native receipt");
            }
            relay = QuantumSharedBridgeHub.relayFor(
                existing.get(0)
                    .getCoreGridNode());
            require(ctx, relay != null && QuantumSharedBridgeHub.uplinkFor(relay) != null, "Hot relay has an uplink");
            for (TileEntityNetworkQuantumNode center : existing) branches.put(center, center.sharedBridgeBranch());
            // Public terminal pause also notifies every loaded owner. Mark this fixture anchor dormant
            // and remove the exact native uplink so the old branches remain where they were.
            require(
                ctx,
                QuantumControllerRegistry.get(ctx.world())
                    .suspendStructure(QuantumControllerRegistry.pack(ANCHOR, Y, z)),
                "Anchor remains in the world with its saved generation and is marked dormant");
            branches.get(existing.get(0))
                .dropUplink();
            assertCut(ctx);
        }

        void assertCut(TestContext ctx) {
            require(
                ctx,
                QuantumSharedBridgeHub.uplinkFor(relay) == null && NativeSecurityStationSupport.node(station)
                    .getGrid() == relay.getGrid(),
                "Native station remains on the separate relay grid without an uplink");
            for (TileEntityNetworkQuantumNode center : existing) {
                Branch previous = branches.get(center);
                require(
                    ctx,
                    previous != null && previous == center.sharedBridgeBranch()
                        && previous.live()
                        && QuantumSharedBridgeHub.relayFor(center.getCoreGridNode()) == relay,
                    "Original member retains the exact reciprocal branch after the uplink cut");
            }
        }

        void revokeLast(TestContext ctx) throws IllegalAccessException {
            // IdentityHashMap iteration order is runtime-dependent. Use the actual final member.
            Map<?, ?> actual = (Map<?, ?>) members.get(relay.getMachine());
            require(ctx, actual.size() == oldCount, "Retained relay has exactly B original members");
            TileEntityNetworkQuantumNode last = null;
            for (Object member : actual.keySet()) last = (TileEntityNetworkQuantumNode) member;
            removedCard = cards.get(last);
            require(
                ctx,
                removedCard != null
                    && NativeSecurityStationSupport.extractCard(ctx, station, owner, removedCard) != null,
                "Remove the last actual old member's real card");
            HashMap<Integer, EnumSet<SecurityPermissions>> grants = new HashMap<>();
            station.readPermissions(grants);
            require(
                ctx,
                !grants.getOrDefault(last.getNativeOwnerID(), EnumSet.noneOf(SecurityPermissions.class))
                    .contains(SecurityPermissions.BUILD),
                "The exact station's live BUILD permission is explicitly revoked for the last member");
            for (TileEntityNetworkQuantumNode candidate : waiting) require(
                ctx,
                candidate.sharedColdReceipt() != 0 && QuantumSharedColdAdmission.dormantAnchor(candidate) != null
                    && grants.get(candidate.getNativeOwnerID())
                        .contains(SecurityPermissions.BUILD),
                "Each candidate retains its own authentic receipt and live BUILD permission");
            assertCut(ctx);
        }

        void restoreCard(TestContext ctx) {
            require(
                ctx,
                NativeSecurityStationSupport.insertCard(ctx, station, owner, removedCard) == null,
                "Restore the exact revoked biometric card to the same security station");
        }

        void assertJoined(TestContext ctx, TileEntityNetworkQuantumNode candidate) {
            Branch branch = candidate.sharedBridgeBranch();
            IGridNode center = candidate.getCoreGridNode();
            IGridConnection edge = branch.edge();
            require(
                ctx,
                branch.live() && QuantumSharedBridgeHub.relayFor(center) == relay
                    && center.getConnections()
                        .contains(edge)
                    && relay.getConnections()
                        .contains(edge)
                    && !candidate.sharedColdPending(),
                "Healthy or reauthorized candidate joins the exact retained relay by a reciprocal native edge");
        }
    }

    private FakePlayer actor(TestContext ctx, String role) {
        return TestWorldFixtures.player(ctx.world(), TestWorldFixtures.owner(id() + "/" + role));
    }

    private TileEntityNetworkQuantumNode placeCenter(TestContext ctx, int x, int z, FakePlayer actor, ItemStack token) {
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, Y, z),
            "Reserved native center coordinate is vacant");
        TileEntityNetworkQuantumNode center = TestWorldFixtures.placeQuantumNode(ctx.world(), x, Y, z);
        placed.add(
            ctx.world()
                .getTileEntity(x, Y, z));
        ItemNetworkQuantumTerminal.applyAnchorToNode(token.copy(), center, actor);
        require(
            ctx,
            center.hasAnchor() && actor.getUniqueID()
                .toString()
                .equals(center.getPlacerUUID()),
            "The valid native terminal binds the actual placer");
        return center;
    }

    private TileEntity place(TestContext ctx, int x, int z, IItemDefinition definition) {
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, Y, z),
            "Reserved native fixture coordinate is vacant");
        TileEntity tile = TestWorldFixtures.aeOwnedBlock(
            ctx.world(),
            x,
            Y,
            z,
            definition.maybeStack(1)
                .get(),
            owner);
        placed.add(tile);
        return tile;
    }

    private static int serverTick() {
        return MinecraftServer.getServer()
            .getTickCounter();
    }

    private static void require(TestContext ctx, boolean result, String detail) {
        TestWorldFixtures.require(ctx, result, detail);
    }

    @Override
    public void cleanup(TestContext ctx) {
        RuntimeException failure = null;
        for (int i = placed.size() - 1; i >= 0; i--) {
            TileEntity tile = placed.get(i);
            try {
                require(
                    ctx,
                    ctx.world()
                        .getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile,
                    "Cleanup touches only the exact installed fixture tile");
                if (tile instanceof AEBaseTile) ((AEBaseTile) tile).disableDrops();
                require(
                    ctx,
                    ctx.world()
                        .setBlockToAir(tile.xCoord, tile.yCoord, tile.zCoord),
                    "Remove fixture tile");
            } catch (RuntimeException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        placed.clear();
        if (failure != null) throw failure;
    }
}
