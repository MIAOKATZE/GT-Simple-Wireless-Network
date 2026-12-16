// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

/** Stable individually runnable scenario IDs. Each scenario provisions its own minimal real fixture. */
public final class ScenarioRegistry {

    private ScenarioRegistry() {}

    public static void register() {
        TestWorldManager.register(new WirelessEuScenario(false));
        TestWorldManager.register(new WirelessEuScenario(true));
        TestWorldManager.register(new WirelessLinkDynamoScenario());
        TestWorldManager.register(new WirelessLinkDynamoClientFixture());
        for (WirelessStorageLabCase.Mode mode : WirelessStorageLabCase.Mode.values())
            TestWorldManager.register(new WirelessStorageLabCase(mode));
        TestWorldManager.register(new EnergyMonitorScenario());
        TestWorldManager.register(new PanelStructureScenario());
        TestWorldManager.register(new PanelAeSamplingScenario());
        TestWorldManager.register(new TerminalRenameScenario());
        TestWorldManager.register(new TerminalBaublesScenario());
        TestWorldManager.register(new DeviceWorldScenario());
        TestWorldManager.register(new DevicePagedDeliveryScenario());
        TestWorldManager.register(new DevicePagedClientScenario());
        TestWorldManager.register(new QuantumSafetyClientScenario());
        TestWorldManager.register(new QuantumNativePartsClientScenario());
        TestWorldManager.register(new QuantumMultiplayerScenario(QuantumMultiplayerScenario.ID));
        TestWorldManager.register(new QuantumMultiplayerScenario(QuantumMultiplayerScenario.TOPOLOGY_ID));
        TestWorldManager.register(new QuantumMultiplayerScenario(QuantumMultiplayerScenario.HELD_ID));
        TestWorldManager.register(new PortableMonitorScenario());
        TestWorldManager.register(new MonitorChargingScenario());
        TestWorldManager.register(new WirelessTapScenario());
        TestWorldManager.register(new QuantumWorldScenario(QuantumWorldScenario.Mode.BRIDGE));
        TestWorldManager.register(new QuantumWorldScenario(QuantumWorldScenario.Mode.MIGRATION));
        TestWorldManager.register(new QuantumWorldScenario(QuantumWorldScenario.Mode.INCORPORATION));
        TestWorldManager.register(new QuantumWorldScenario(QuantumWorldScenario.Mode.SAFETY));
        TestWorldManager.register(new NativeSecurityScenario(NativeSecurityScenario.Mode.PERMISSIONS));
        TestWorldManager.register(new NativeSecurityScenario(NativeSecurityScenario.Mode.RECOVERY));
        TestWorldManager.register(new QuantumSecurityTopologyScenario());
        TestWorldManager.register(new QuantumSecurityHistoryScenario(QuantumSecurityHistoryScenario.Mode.MIGRATION));
        TestWorldManager
            .register(new QuantumSecurityHistoryScenario(QuantumSecurityHistoryScenario.Mode.IDENTITY_RELOAD));
        TestWorldManager.register(new NativeHistoricalNodeScenario());
        TestWorldManager.register(new NativeIncorporationScopeScenario());
        TestWorldManager.register(new NativeQuantumProfileScopeScenario());
        TestWorldManager.register(new QuantumAnchorLifecycleScenario());
        TestWorldManager.register(new QuantumNativeBusSwap143Scenario());
        TestWorldManager.register(new QuantumNativeEnderIoScenario());
        TestWorldManager.register(new QuantumNativeEnderIoFluidScenario());
        TestWorldManager.register(new NativeStorageBusScenario());
        TestWorldManager.register(new NativeStorageTargetScenario());
        TestWorldManager.register(new NativeSideOrderScenario());
        TestWorldManager.register(new NativeRouteIsolationScenario(false));
        TestWorldManager.register(new NativeRouteIsolationScenario(true));
        TestWorldManager.register(new NativeCraftingUnloadScenario());
        TestWorldManager.register(new NativeHeldTerminalScenario());
        TestWorldManager.register(new NativeDimensionReloadScenario());
        TestWorldManager.register(new NativeCrossDimensionSidesScenario());
        TestWorldManager.register(new NativeOpenColdDiscoveryScenario(false));
        TestWorldManager.register(new NativeOpenColdDiscoveryScenario(true));
        NativeColdRecoveryScenario.register(false);
        NativeColdRecoveryScenario.registerBehavior();
        TestWorldManager.register(new NativeQuantumBlastResistanceScenario());
        TestWorldManager.register(new QuantumNativeFiberScenario());
        TestWorldManager.register(new QuantumNativeReloadScenario(false));
        TestWorldManager.register(new QuantumNativeReloadScenario(true));
        TestWorldManager.register(new ManualClientScenario());
        TestWorldManager.register(new QuantumStressScenario());
        TestWorldManager.register(new AeStorageStressScenario(false));
        TestWorldManager.register(new AeStorageStressScenario(true));
        TestWorldManager.register(new AeMachineStressScenario());
        TestWorldManager.register(new AeMachineStressScenario(AeMachineStressLayout.Profile.TWENTY_FIVE_HUNDRED));
        TestWorldManager.register(new OrderedAssemblyScenario());
        TestWorldManager.register(new MatrixOpisBenchScenario());
        TestWorldManager.register(new MatrixResearchManufactureScenario());
        TestWorldManager.register(new MatrixIndependentScenario());
        TestWorldManager.register(new MonitoringPerformanceScenario());
        TestWorldManager.register(new NativeFactoryStressScenario());
        TestWorldManager.register(new MatterManipulatorDualRouteScenario(true));
        TestWorldManager.register(new MatterManipulatorDualRouteScenario(false));
        TestWorldManager.register(new TestScenario() {

            @Override
            public String id() {
                return "performance.baseline";
            }

            @Override
            public String description() {
                return "Explicit-only 200 natural ticks with quiescent authored fixtures; contextual baseline, not mod-exclusive cost";
            }

            @Override
            public boolean includeInAll() {
                return false;
            }

            @Override
            public void start(TestContext context) {
                context.event(
                    "performance_scope",
                    "Quiescent fixture world; all server/mod work still runs. Compare only matched runtime conditions; no causal attribution or fixed performance threshold.");
            }

            @Override
            public void tick(TestContext context) {
                if (context.tick() >= 200)
                    context.pass("Observed 200 natural ticks of quiescent fixtures; no performance assertion");
            }
        });
    }
}
