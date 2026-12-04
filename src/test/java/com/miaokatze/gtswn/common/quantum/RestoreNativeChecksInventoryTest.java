// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.miaokatze.gtswn.common.quantum.QuantumConnectionSecurityContextTest.Controller;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionSecurityContextTest.Grid;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionSecurityContextTest.MaintenanceFixture;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionSecurityContextTest.Provider;
import com.miaokatze.gtswn.config.Config;

import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;

public class RestoreNativeChecksInventoryTest {

    private boolean previousSafety;

    @Before
    public void enableGlobalSafety() {
        previousSafety = Config.quantumSafetyEnabled;
        Config.quantumSafetyEnabled = true;
    }

    @After
    public void restoreGlobalSafety() {
        Config.quantumSafetyEnabled = previousSafety;
        QuantumConnectionSecurity.clearConnections();
    }

    @Test
    public void dirtyBatchKeepsLocalEdgesAndRechecksOtherNativeGridByIdentity() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 4, 6, true)) {
            Grid otherGrid = new Grid(true, true);
            Controller other = QuantumConnectionSecurityContextTest.controller(fixture.world, 128, otherGrid);
            enable(fixture, 128, false);
            Provider actual = new Provider(true);
            Provider equivalentButForeign = new Provider(true);
            assertEquals(actual.host, equivalentButForeign.host);
            assertNotSame(actual.host, equivalentButForeign.host);
            fixture.grid.add(actual.host);
            fixture.grid.add(new Provider(true).host);

            IGridNode center = fixture.edges.get(0)
                .a();
            IGridConnection admitted = fixture.addEdge(center, otherGrid, other.node);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue(
                otherGrid.connections.get(other.node)
                    .contains(admitted));

            IGridNode foreign = otherGrid.add(equivalentButForeign.host);
            IGridConnection newlyDiscovered = fixture.addEdge(center, otherGrid, other.node);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertFalse(
                otherGrid.connections.get(other.node)
                    .contains(admitted));
            assertFalse(
                otherGrid.connections.get(other.node)
                    .contains(newlyDiscovered));
            assertEquals(2, fixture.destroyed);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue(QuantumConnectionSecurity.hasUnchangedOverride(fixture.edges.get(0), fixture.edges.get(5)));

            otherGrid.remove(foreign);
            fixture.grid.add(equivalentButForeign.host);
            IGridConnection restored = fixture.addEdge(center, otherGrid, other.node);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue(
                otherGrid.connections.get(other.node)
                    .contains(restored));
            assertEquals(2, fixture.destroyed);
        }
    }

    @Test
    public void nativeLazyGetterReentersStandaloneAclAndDoesNotPoisonBatchInventory() throws Exception {
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 4, 6, true)) {
            Grid separate = new Grid(true, true);
            Controller protectedController = QuantumConnectionSecurityContextTest
                .controller(fixture.world, 128, separate);
            Provider guarded = new Provider();
            separate.add(guarded.host);
            enable(fixture, 128, true);
            assertEquals(QuantumSecurityFailure.NONE, authorize(fixture, protectedController));

            AtomicInteger callbacks = new AtomicInteger();
            fixture.own.onLookup = () -> {
                callbacks.incrementAndGet();
                guarded.granted = false;
                assertEquals(QuantumSecurityFailure.BUILD_REQUIRED, authorize(fixture, protectedController));
                guarded.granted = true;
                assertEquals(QuantumSecurityFailure.NONE, authorize(fixture, protectedController));
            };
            QuantumSecurityTopology.changed();
            QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals(1, callbacks.get());
            assertEquals(0, fixture.destroyed);

            enable(fixture, 0, true);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals(6, fixture.destroyed);
            assertEquals(QuantumSecurityFailure.NONE, authorize(fixture, protectedController));
            assertFalse(QuantumConnectionSecurity.hasUnchangedOverride(fixture.edges.get(0), fixture.edges.get(5)));
        }
    }

    private static void enable(MaintenanceFixture fixture, int x, boolean value) {
        QuantumNetworkSecurityRegistry.get(fixture.world)
            .setSafety(
                fixture.world,
                QuantumControllerRegistry.get(fixture.world)
                    .registeredStructure(QuantumControllerRegistry.pack(x, 64, 0)),
                value);
    }

    private static QuantumSecurityFailure authorize(MaintenanceFixture fixture, Controller controller) {
        return QuantumConnectionSecurity
            .bridgeFailure(fixture.world, controller.xCoord, 64, 0, controller.node, controller.node, () -> 7);
    }
}
