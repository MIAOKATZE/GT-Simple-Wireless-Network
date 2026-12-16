// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.google.gson.GsonBuilder;
import com.miaokatze.miaokatzecore.api.testlab.LabCase;

public class TestLabCatalogTest {

    @Test
    @SuppressWarnings("unchecked")
    public void exportsDeclaredCatalogWithoutStartingAWorldOrScenario() throws Exception {
        Field registry = TestWorldManager.class.getDeclaredField("SCENARIOS");
        registry.setAccessible(true);
        Map<String, TestScenario> scenarios = (Map<String, TestScenario>) registry.get(null);
        Map<String, TestScenario> previous = new LinkedHashMap<>(scenarios);
        try {
            scenarios.clear();
            ScenarioRegistry.register();
            List<LabCase> cases = new TestLabBootstrap().cases();
            assertEquals(74, scenarios.size());
            assertEquals(86, cases.size());
            LabCase safetyClient = cases.stream()
                .filter(entry -> "quantum.safety_client".equals(entry.id()))
                .findFirst()
                .get();
            assertEquals("client-server", safetyClient.lane());
            assertTrue(safetyClient.requiresRealActor());
            assertFalse(safetyClient.defaultSuite());
            LabCase partsClient = cases.stream()
                .filter(entry -> QuantumNativePartsClientScenario.ID.equals(entry.id()))
                .findFirst()
                .get();
            assertEquals("client-server", partsClient.lane());
            assertTrue(partsClient.requiresRealActor());
            assertFalse(partsClient.defaultSuite());
            for (String selection : new String[] { WirelessLinkDynamoClientFixture.ID, "storage.wireless_client",
                QuantumMultiplayerScenario.ID, QuantumMultiplayerScenario.HELD_ID }) {
                LabCase multiplayer = cases.stream()
                    .filter(entry -> selection.equals(entry.id()))
                    .findFirst()
                    .get();
                assertEquals("client-server", multiplayer.lane());
                assertTrue(multiplayer.requiresRealActor());
                assertFalse(multiplayer.defaultSuite());
            }
            for (String explicit : new String[] { "eu.link_dynamo", "storage.wireless_native",
                "storage.wireless_prepare", "storage.wireless_reopen", "quantum.native_security_topology",
                "quantum.native_security_migration", "quantum.native_security_identity_reload",
                "quantum.native_historical_actor", "quantum.native_incorporation_scope", "quantum.native_profile_scope",
                "quantum.native_reload_prepare", "quantum.native_reload_verify", "quantum.native_bus_swap_143",
                "quantum.native_enderio_item", "quantum.native_enderio_fluid", "quantum.native_storage_bus",
                "quantum.native_storage_target", NativeSideOrderScenario.ID, NativeRouteIsolationScenario.ID,
                NativeRouteIsolationScenario.RETIREMENT_ID, NativeCraftingUnloadScenario.ID,
                NativeDimensionReloadScenario.ID, NativeCrossDimensionSidesScenario.ID,
                NativeOpenColdDiscoveryScenario.IMMEDIATE_ID, NativeOpenColdDiscoveryScenario.SECURED_ID,
                "quantum.native_cold_recovery_b2_r2", "quantum.native_cold_recovery_b2_r4",
                "quantum.native_cold_recovery_b3_r2", "quantum.native_cold_recovery",
                NativeQuantumBlastResistanceScenario.ID, NativeHeldTerminalScenario.ID,
                QuantumMultiplayerScenario.TOPOLOGY_ID, "quantum.native_fiber_isolation",
                "ordered_assembly.independent_distribution", "matrix_research.native_manufacture",
                "mm.dual_route.scheduled", "mm.dual_route.direct" }) {
                LabCase item = cases.stream()
                    .filter(entry -> explicit.equals(entry.id()))
                    .findFirst()
                    .get();
                assertEquals("server", item.lane());
                assertFalse(item.defaultSuite());
                assertFalse(item.requiresRealActor());
            }
            assertEquals(
                19,
                cases.stream()
                    .filter(LabCase::defaultSuite)
                    .count());
            List<Map<String, Object>> entries = new ArrayList<>();
            for (LabCase entry : cases) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", entry.id());
                item.put("title", entry.title());
                item.put("lane", entry.lane());
                item.put("tags", entry.tags());
                item.put("defaultSuite", entry.defaultSuite());
                item.put("requiresRealActor", entry.requiresRealActor());
                entries.add(item);
            }
            String target = System.getProperty("gtswn.testlab.catalog");
            if (target != null) {
                Map<String, Object> document = new LinkedHashMap<>();
                document.put("schemaVersion", 1);
                document.put("module", "gtswn");
                document.put(
                    "evidence",
                    "declared catalog only; runtime list is authoritative; no scenarios were executed");
                document.put("cases", entries);
                Path output = Paths.get(target)
                    .toAbsolutePath()
                    .normalize();
                Files.createDirectories(output.getParent());
                Files.write(
                    output,
                    new GsonBuilder().setPrettyPrinting()
                        .create()
                        .toJson(document)
                        .getBytes(StandardCharsets.UTF_8));
            }
        } finally {
            scenarios.clear();
            scenarios.putAll(previous);
        }
    }
}
