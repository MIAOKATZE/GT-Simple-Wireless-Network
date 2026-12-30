// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.MaintenanceFixture;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.Provider;
import com.miaokatze.gtswn.config.Config;

import appeng.api.networking.IGridNode;

public class RestoreNativeChecksWideInventoryTest {

    static void armWideToLocal(MaintenanceFixture fixture, AtomicInteger changes) {
        List<IGridNode> wide = new ArrayList<>();
        for (int station = 0; station < 64; station++) wide.add(fixture.grid.add(new Provider(true).host));
        Provider remaining = new Provider(true);
        fixture.world.onRead = () -> {
            // The first authorization has already enumerated the wide native provider inventory.
            if (fixture.grid.machineReads < 2) return;
            fixture.world.onRead = null;
            for (IGridNode replaced : wide) fixture.grid.remove(replaced);
            fixture.grid.add(remaining.host);
            changes.incrementAndGet();
        };
        fixture.resetCounts();
    }

    @Test
    public void expandedProviderInventoryIsReplacedWithinOneBatchAndLaterEdgesStayLive() throws Exception {
        boolean previous = Config.quantumSafetyEnabled;
        Config.quantumSafetyEnabled = true;
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 4, 16, true)) {
            AtomicInteger changes = new AtomicInteger();
            armWideToLocal(fixture, changes);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals(1, changes.get());
            assertEquals(0, fixture.destroyed);
            assertTrue(fixture.world.tileReads >= 16);
            assertTrue(fixture.grid.machineReads >= 4);

            QuantumConnectionSecurity.restoreNativeChecks();
            assertTrue(QuantumConnectionSecurity.hasUnchangedOverride(fixture.edges.get(0), fixture.edges.get(15)));
            fixture.own.gtswn$setNetworkSafetyEnabled(true);
            QuantumConnectionSecurity.restoreNativeChecks();
            assertEquals(16, fixture.destroyed);
        } finally {
            Config.quantumSafetyEnabled = previous;
        }
    }
}
