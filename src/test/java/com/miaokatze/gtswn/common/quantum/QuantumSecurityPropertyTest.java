// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.UUID;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.config.Config;

import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.ISecurityProvider;
import appeng.util.ReadOnlyCollection;

/**
 * D2 property-based invariants for {@link QuantumConnectionSecurity} and {@link QuantumTerminalAccess}.
 */
public class QuantumSecurityPropertyTest {

    private static final Item NON_TERMINAL_ITEM = new Item();
    private static final ItemNetworkQuantumTerminal QUANTUM_TERMINAL_ITEM = new ItemNetworkQuantumTerminal();

    @Property(tries = 200)
    void nonQuantumHostsNeverBypassNativeCheckAndSymmetryHolds(@ForAll boolean safetyEnabled,
        @ForAll boolean firstNull, @ForAll boolean secondNull,
        @ForAll @IntRange(min = -1, max = 64) int firstPlayerId,
        @ForAll @IntRange(min = -1, max = 64) int secondPlayerId,
        @ForAll boolean firstHasGrid, @ForAll boolean secondHasGrid) {
        boolean previousSafety = Config.quantumSafetyEnabled;
        Config.quantumSafetyEnabled = safetyEnabled;
        QuantumConnectionSecurity.clearConnections();
        try {
            IGridNode first = firstNull ? null : plainGridNode(firstPlayerId, firstHasGrid);
            IGridNode second = secondNull ? null : plainGridNode(secondPlayerId, secondHasGrid);
            boolean ab = QuantumConnectionSecurity.bypassesNativeCheck(first, second);
            boolean ba = QuantumConnectionSecurity.bypassesNativeCheck(second, first);
            assertEquals(ab, ba, "bypassesNativeCheck must be symmetric");
            assertFalse(ab, "non-quantum hosts must never bypass native check");
            assertTrue(
                QuantumConnectionSecurity.permitsNativeConnection(first, second),
                "non-quantum hosts with no quantum core/relay/billing must not be blocked");
            assertTrue(
                QuantumConnectionSecurity.permitsNativeConnection(second, first),
                "permitsNativeConnection must be symmetric for non-quantum hosts");
        } finally {
            QuantumConnectionSecurity.clearConnections();
            Config.quantumSafetyEnabled = previousSafety;
        }
    }

    @Property(tries = 200)
    void enrolledPermissionMatrixNeverEscalatesOnMissingKeyOrUnavailableGrid(
        @ForAll boolean keyMatches, @ForAll boolean available,
        @ForAll @IntRange(min = -2, max = 10) int ownerId,
        @ForAll @IntRange(min = -2, max = 10) int actorId,
        @ForAll boolean hasBuild, @ForAll boolean hasSecurity, @ForAll boolean management) {
        EnumSet<SecurityPermissions> grants = EnumSet.noneOf(SecurityPermissions.class);
        if (hasBuild) {
            grants.add(SecurityPermissions.BUILD);
        }
        if (hasSecurity) {
            grants.add(SecurityPermissions.SECURITY);
        }
        ISecurityGrid security = securityGrid(ownerId, available, grants);

        boolean actual = QuantumTerminalAccess.permitsEnrolled(security, keyMatches, null, management, actorId);
        boolean expected;
        if (!keyMatches || !available || ownerId < 0) {
            expected = false;
        } else if (management) {
            expected = ownerId == actorId || hasSecurity;
        } else {
            expected = hasBuild;
        }
        assertEquals(expected, actual, "permitsEnrolled must match exact AE security matrix");

        assertFalse(
            QuantumTerminalAccess.permitsEnrolled(null, keyMatches, null, management, actorId),
            "null ISecurityGrid must always deny");
    }

    @Property(tries = 200)
    void providerChecksSeparateBuildFromSecurityAndRejectInvalidActors(
        @ForAll @IntRange(min = -2, max = 10) int ownerId,
        @ForAll @IntRange(min = -2, max = 10) int actorId,
        @ForAll boolean hasBuild, @ForAll boolean hasSecurity, @ForAll boolean wildcardGrant) {
        EnumSet<SecurityPermissions> grants = EnumSet.noneOf(SecurityPermissions.class);
        if (hasBuild) {
            grants.add(SecurityPermissions.BUILD);
        }
        if (hasSecurity) {
            grants.add(SecurityPermissions.SECURITY);
        }
        int grantTarget = wildcardGrant ? -1 : actorId;
        ISecurityProvider provider = securityProvider(ownerId, grantTarget, grants);

        boolean actualBuild = QuantumConnectionSecurity.permitsProvider(provider, actorId);
        boolean actualSafety = QuantumTerminalAccess.permitsSafetyProvider(provider, actorId);

        boolean validIds = ownerId >= 0 && actorId >= 0;
        boolean expectedBuild = validIds && hasBuild;
        boolean expectedSafety = validIds && (ownerId == actorId || hasSecurity);

        assertEquals(expectedBuild, actualBuild, "permitsProvider must require valid ids and BUILD");
        assertEquals(expectedSafety, actualSafety, "permitsSafetyProvider must require owner or SECURITY");

        assertFalse(QuantumConnectionSecurity.permitsProvider(null, actorId));
        assertFalse(QuantumTerminalAccess.permitsSafetyProvider(null, actorId));
    }

    @Property(tries = 200)
    void nullPlayerOrNonTerminalNeverOpensTerminal(@ForAll boolean nullPlayer, @ForAll boolean nullStack,
        @ForAll boolean remoteWorld, @ForAll boolean terminalStackWhenNullPlayer,
        @ForAll @IntRange(min = 1, max = 64) int stackSize, @ForAll @IntRange(min = 0, max = 15) int meta)
        throws Exception {
        EntityPlayer player = nullPlayer ? null : testPlayer(remoteWorld);
        ItemStack stack;
        if (nullStack) {
            stack = null;
        } else if (nullPlayer && terminalStackWhenNullPlayer) {
            stack = new ItemStack(QUANTUM_TERMINAL_ITEM, 1, meta);
        } else {
            stack = new ItemStack(NON_TERMINAL_ITEM, stackSize, meta);
        }
        assertFalse(
            QuantumTerminalAccess.canOpenTerminal(player, stack),
            "null player or non-terminal stack must never open quantum terminal");
    }

    @Property(tries = 200)
    void globalSafetyOffFallsBackToLocalScopeForQuantizedController(
        @ForAll boolean globalSafetyEnabled, @ForAll boolean networkSafetyEnabled,
        @ForAll @IntRange(min = -256, max = 256) int ownX,
        @ForAll @IntRange(min = 16, max = 128) int peerOffset,
        @ForAll @IntRange(min = -10, max = 10) int dimensionId) throws Exception {
        boolean previousSafety = Config.quantumSafetyEnabled;
        QuantumConnectionSecurity.clearConnections();
        try {
            QuantumConnectionSecurityContextTest.FixtureWorld world = QuantumConnectionSecurityContextTest.world();
            world.provider.dimensionId = dimensionId;
            QuantumConnectionSecurityContextTest.Grid grid = new QuantumConnectionSecurityContextTest.Grid();
            int peerX = ownX + peerOffset;
            QuantumConnectionSecurityContextTest.Controller own = QuantumConnectionSecurityContextTest
                .controller(world, ownX, grid);
            QuantumConnectionSecurityContextTest.Controller peer = QuantumConnectionSecurityContextTest
                .controller(world, peerX, grid);

            QuantumNetworkSecurityRegistry.get(world)
                .setSafety(world, QuantumTerminalAccess.networkMembers(world, ownX, 64, 0), networkSafetyEnabled);
            QuantumNetworkSecurityRegistry.get(world)
                .setSafety(world, QuantumTerminalAccess.networkMembers(world, peerX, 64, 0), networkSafetyEnabled);
            Config.quantumSafetyEnabled = globalSafetyEnabled;

            boolean expectedLocalFallback = !globalSafetyEnabled || !networkSafetyEnabled;
            boolean actual = QuantumConnectionSecurity
                .bypassesNetworkSafety(world, ownX, 64, 0, own.node, peer.node);
            assertEquals(
                expectedLocalFallback,
                actual,
                "local scope fallback must hold iff global safety is OFF or network safety is OFF");
        } finally {
            QuantumConnectionSecurity.clearConnections();
            Config.quantumSafetyEnabled = previousSafety;
        }
    }

    private static final class TestPlayer extends EntityPlayerMP {

        UUID id;

        private TestPlayer() {
            super(null, null, null, null);
        }

        @Override
        public UUID getUniqueID() {
            return id;
        }
    }

    private static EntityPlayer testPlayer(boolean remoteWorld) throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        Field field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        TestPlayer player = (TestPlayer) unsafe.getMethod("allocateInstance", Class.class)
            .invoke(field.get(null), TestPlayer.class);
        player.id = UUID.randomUUID();
        player.inventory = new InventoryPlayer(player);
        QuantumConnectionSecurityContextTest.FixtureWorld world = QuantumConnectionSecurityContextTest.world();
        world.isRemote = remoteWorld;
        player.worldObj = world;
        return player;
    }

    private static IGridNode plainGridNode(int playerId, boolean hasGrid) {
        IGridHost host = (IGridHost) Proxy.newProxyInstance(
            IGridHost.class.getClassLoader(),
            new Class<?>[] { IGridHost.class },
            (proxy, method, args) -> null);
        IGrid grid = hasGrid ? emptyGrid() : null;
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> {
                if ("getMachine".equals(method.getName())) {
                    return host;
                }
                if ("getGrid".equals(method.getName())) {
                    return grid;
                }
                if ("getPlayerID".equals(method.getName())) {
                    return playerId;
                }
                return null;
            });
    }

    private static IGrid emptyGrid() {
        return (IGrid) Proxy.newProxyInstance(
            IGrid.class.getClassLoader(),
            new Class<?>[] { IGrid.class },
            (proxy, method, args) -> {
                if ("getMachinesClasses".equals(method.getName())) {
                    return Collections.emptySet();
                }
                if ("getMachines".equals(method.getName())) {
                    return new ReadOnlyCollection<>(Collections.emptyList());
                }
                if ("isEmpty".equals(method.getName())) {
                    return true;
                }
                return null;
            });
    }

    private static ISecurityGrid securityGrid(int ownerId, boolean available, EnumSet<SecurityPermissions> grants) {
        return (ISecurityGrid) Proxy.newProxyInstance(
            ISecurityGrid.class.getClassLoader(),
            new Class<?>[] { ISecurityGrid.class },
            (proxy, method, args) -> {
                if ("getOwner".equals(method.getName())) {
                    return ownerId;
                }
                if ("isAvailable".equals(method.getName())) {
                    return available;
                }
                if ("hasPermission".equals(method.getName())) {
                    return grants.contains(args[1]);
                }
                return null;
            });
    }

    @SuppressWarnings("unchecked")
    private static ISecurityProvider securityProvider(int ownerId, int grantTarget,
        EnumSet<SecurityPermissions> grants) {
        return (ISecurityProvider) Proxy.newProxyInstance(
            ISecurityProvider.class.getClassLoader(),
            new Class<?>[] { ISecurityProvider.class },
            (proxy, method, args) -> {
                if ("getOwner".equals(method.getName())) {
                    return ownerId;
                }
                if ("readPermissions".equals(method.getName())) {
                    ((HashMap<Integer, EnumSet<SecurityPermissions>>) args[0])
                        .put(grantTarget, EnumSet.copyOf(grants));
                    return null;
                }
                return null;
            });
    }
}
