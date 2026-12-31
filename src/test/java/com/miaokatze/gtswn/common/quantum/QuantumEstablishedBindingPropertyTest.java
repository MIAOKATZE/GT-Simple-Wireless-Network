// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.component;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.nbt.NBTTagCompound;

import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.Grid;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.MaintenanceFixture;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.MaintenanceNode;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTestFixtures.Provider;
import com.miaokatze.gtswn.config.Config;

import appeng.api.networking.IGridNode;

public class QuantumEstablishedBindingPropertyTest {

    @Property(tries = 64)
    void unmountedDimensionRestoresOnlyAnExistingBindingInItsOwnScope(
        @ForAll @IntRange(min = 23000, max = 23999) int dimension, @ForAll boolean legacy, @ForAll boolean indexed,
        @ForAll boolean reverse) {
        MaintenanceNode owner = binding(dimension, "original", legacy);
        Grid grid = new Grid(true, indexed);
        IGridNode center = grid.add(owner);
        owner.nativeNode = center;
        IGridNode peer = new Grid(true).add(new QuantumSecurityTestFixtures.Device());
        IGridNode first = reverse ? center : peer;
        IGridNode second = reverse ? peer : center;
        assertTrue(QuantumConnectionSecurity.permitsNativeConnection(first, second));
        QuantumSharedColdAdmission.Anchor anchor = QuantumSharedColdAdmission.dormantAnchor(owner);
        assertNotNull(anchor);
        assertTrue(QuantumSharedColdAdmission.permitted(owner, center, null, anchor));

        IGridNode foreign = grid.add(binding(dimension + 1, "other", legacy));
        assertFalse(QuantumConnectionSecurity.permitsNativeConnection(first, second));
        grid.remove(foreign);
        assertTrue(QuantumConnectionSecurity.permitsNativeConnection(first, second));
        owner.setAnchor(dimension, 0, 64, 0, "original");
        assertFalse(QuantumConnectionSecurity.permitsNativeConnection(first, second));
        assertNull(QuantumSharedColdAdmission.dormantAnchor(owner));
    }

    @Property
    void livePermissionChangesTakePrecedenceOverPreviouslySavedGrants(@ForAll boolean legacy, @ForAll boolean indexed,
        @ForAll boolean grantFirst) throws Exception {
        boolean safety = Config.quantumSafetyEnabled;
        Config.quantumSafetyEnabled = true;
        try (MaintenanceFixture fixture = new MaintenanceFixture(true, 1, 0, indexed)) {
            QuantumNetworkSecurityRegistry.get(fixture.world)
                .setSafety(fixture.world, component(fixture.world, 0), true);
            String generation = QuantumControllerRegistry.get(fixture.world)
                .canonicalAnchor(QuantumControllerRegistry.pack(0, 64, 0)).generation;
            MaintenanceNode owner = binding(fixture.world.provider.dimensionId, generation, legacy);
            IGridNode center = fixture.grid.add(owner);
            owner.nativeNode = center;
            assertTrue(owner.isNativeConnectionAuthorized(center, fixture.own.node));
            Provider station = new Provider();
            fixture.grid.add(station.host);
            station.owner = -1;
            assertTrue(owner.isNativeConnectionAuthorized(center, fixture.own.node));
            assertFalse(
                QuantumConnectionSecurity.mayBridge(fixture.world, 0, 64, 0, center, fixture.own.node, () -> 7));
            station.owner = 1;
            for (boolean granted : new boolean[] { grantFirst, !grantFirst, grantFirst }) {
                station.granted = granted;
                assertEquals(
                    granted ? QuantumSecurityFailure.NONE : QuantumSecurityFailure.BUILD_REQUIRED,
                    owner.sharedBridgeAuthorization(center, fixture.own.node));
            }
            fixture.grid.add(new Provider().host);
            assertEquals(
                QuantumSecurityFailure.MULTIPLE_PROVIDERS,
                owner.sharedBridgeAuthorization(center, fixture.own.node));
        } finally {
            Config.quantumSafetyEnabled = safety;
        }
    }

    private static MaintenanceNode binding(int dimension, String generation, boolean legacy) {
        NBTTagCompound saved = new NBTTagCompound();
        saved.setInteger("anchorDim", dimension);
        saved.setInteger("anchorY", 64);
        saved.setString("anchorGeneration", generation);
        if (!legacy) saved.setBoolean("establishedBinding", true);
        MaintenanceNode owner = new MaintenanceNode();
        owner.readNativePartNBT(saved);
        return owner;
    }
}
