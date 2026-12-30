// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.common.device.DeviceSampleScheduler;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanel;

/**
 * Wave 6B Stream B property-based proofs for:
 * <ul>
 * <li>{@link DeviceSampleScheduler.ReverseIndex} equivalence against naive full-scan</li>
 * <li>{@link NetworkInfoMonitorScheduler.DueTickQueue} exact-tick waking, immediate wake, rewind, and clear</li>
 * <li>{@link AEMonitorController#hasSamplingInterest()} blank-panel skip ({@code 0 keys -> false},
 * {@code >=1 key -> true})</li>
 * </ul>
 */
class Wave6BHotspotPropertyTest {

    private static final String[] TERMINALS = { "T0", "T1", "T2", "T3", "T4", "T5" };
    private static final String[] KEYS = { "0:1:2:3", "0:4:5:6", "0:7:8:9", "1:0:64:0", "1:16:64:16", "-1:2:3:4" };
    private static final String[] PANELS = { "P0", "P1", "P2", "P3", "P4", "P5", "P6", "P7" };

    enum IndexOp {
        SUBSCRIBE,
        UNSUBSCRIBE,
        REPLACE,
        REMOVE_TERMINAL,
        REMOVE_KEY,
        CLEAR
    }

    static final class IndexStep {

        final IndexOp op;
        final int terminalIdx;
        final int keyIdx;
        final int replaceMask;

        IndexStep(IndexOp op, int terminalIdx, int keyIdx, int replaceMask) {
            this.op = op;
            this.terminalIdx = terminalIdx;
            this.keyIdx = keyIdx;
            this.replaceMask = replaceMask;
        }
    }

    @Provide
    Arbitrary<List<IndexStep>> indexSteps() {
        return Arbitraries.integers()
            .between(1, 80)
            .flatMap(
                n -> Combinators.combine(
                    Arbitraries.of(IndexOp.values()),
                    Arbitraries.integers()
                        .between(0, TERMINALS.length - 1),
                    Arbitraries.integers()
                        .between(0, KEYS.length - 1),
                    Arbitraries.integers()
                        .between(0, (1 << KEYS.length) - 1))
                    .as(IndexStep::new)
                    .list()
                    .ofSize(n));
    }

    @Property(tries = 200)
    void deviceSampleSchedulerReverseIndexMatchesNaiveFullScan(@ForAll("indexSteps") List<IndexStep> steps) {
        DeviceSampleScheduler.ReverseIndex<String> index = new DeviceSampleScheduler.ReverseIndex<>();
        Map<String, Set<String>> oracle = new LinkedHashMap<>();

        for (IndexStep step : steps) {
            String terminal = TERMINALS[step.terminalIdx];
            String key = KEYS[step.keyIdx];
            switch (step.op) {
                case SUBSCRIBE:
                    index.subscribe(terminal, key);
                    oracle.computeIfAbsent(terminal, ignored -> new LinkedHashSet<>())
                        .add(key);
                    break;
                case UNSUBSCRIBE:
                    index.unsubscribe(terminal, key);
                    Set<String> existing = oracle.get(terminal);
                    if (existing != null && existing.remove(key) && existing.isEmpty()) {
                        oracle.remove(terminal);
                    }
                    break;
                case REPLACE: {
                    List<String> replacement = new ArrayList<>();
                    for (int bit = 0; bit < KEYS.length; bit++) {
                        if ((step.replaceMask & (1 << bit)) != 0) replacement.add(KEYS[bit]);
                    }
                    index.replaceSubscriptions(terminal, replacement);
                    if (replacement.isEmpty()) {
                        oracle.remove(terminal);
                    } else {
                        oracle.put(terminal, new LinkedHashSet<>(replacement));
                    }
                    break;
                }
                case REMOVE_TERMINAL:
                    index.removeTerminal(terminal);
                    oracle.remove(terminal);
                    break;
                case REMOVE_KEY:
                    index.removeKey(key);
                    oracle.values()
                        .removeIf(keys -> {
                            keys.remove(key);
                            return keys.isEmpty();
                        });
                    break;
                case CLEAR:
                    index.clear();
                    oracle.clear();
                    break;
            }

            assertEquals(oracle.isEmpty(), index.isEmpty(), "ReverseIndex.isEmpty() diverged from oracle");
            assertEquals(oracle.size(), index.terminalCount(), "ReverseIndex.terminalCount() diverged from oracle");
            for (String probeKey : KEYS) {
                Set<String> expected = new HashSet<>();
                for (Map.Entry<String, Set<String>> entry : oracle.entrySet()) {
                    if (entry.getValue()
                        .contains(probeKey)) {
                        expected.add(entry.getKey());
                    }
                }
                assertEquals(
                    expected,
                    index.lookup(probeKey),
                    "ReverseIndex.lookup(" + probeKey + ") diverged from naive full scan");
            }
        }
    }

    enum SchedOp {
        REGISTER,
        UNREGISTER,
        WAKE,
        ADVANCE,
        REWIND,
        CLEAR
    }

    static final class SchedStep {

        final SchedOp op;
        final int panelIdx;
        final int delta;
        final int interval;

        SchedStep(SchedOp op, int panelIdx, int delta, int interval) {
            this.op = op;
            this.panelIdx = panelIdx;
            this.delta = delta;
            this.interval = interval;
        }
    }

    @Provide
    Arbitrary<List<SchedStep>> schedSteps() {
        return Arbitraries.integers()
            .between(1, 60)
            .flatMap(
                n -> Combinators.combine(
                    Arbitraries.of(SchedOp.values()),
                    Arbitraries.integers()
                        .between(0, PANELS.length - 1),
                    Arbitraries.integers()
                        .between(0, 25),
                    Arbitraries.integers()
                        .between(5, 100))
                    .as(SchedStep::new)
                    .list()
                    .ofSize(n));
    }

    @Property(tries = 200)
    void networkInfoMonitorSchedulerDueTickQueueWakesExactTickAndHandlesClear(
        @ForAll("schedSteps") List<SchedStep> steps) {
        NetworkInfoMonitorScheduler.DueTickQueue<String> queue = new NetworkInfoMonitorScheduler.DueTickQueue<>();
        Map<String, Long> oracle = new HashMap<>();
        long now = 1_000L;
        long lastTick = Long.MIN_VALUE;

        for (SchedStep step : steps) {
            String panel = PANELS[step.panelIdx];
            switch (step.op) {
                case REGISTER:
                    queue.register(panel);
                    oracle.put(panel, Long.MIN_VALUE);
                    break;
                case UNREGISTER:
                    queue.unregister(panel);
                    oracle.remove(panel);
                    break;
                case WAKE:
                    queue.wake(panel);
                    if (oracle.containsKey(panel)) {
                        oracle.put(panel, Long.MIN_VALUE);
                    }
                    break;
                case ADVANCE:
                case REWIND: {
                    if (step.op == SchedOp.ADVANCE) {
                        now += step.delta;
                    } else {
                        now = Math.max(0L, now - Math.max(1, step.delta));
                    }
                    if (!oracle.isEmpty() && lastTick != Long.MIN_VALUE && now < lastTick) {
                        for (String key : oracle.keySet()) {
                            oracle.put(key, Long.MIN_VALUE);
                        }
                    }
                    if (!oracle.isEmpty()) lastTick = now;

                    Set<String> expectedDue = new HashSet<>();
                    for (Map.Entry<String, Long> entry : oracle.entrySet()) {
                        long due = entry.getValue();
                        if (due == Long.MIN_VALUE || now >= due) {
                            expectedDue.add(entry.getKey());
                        }
                    }

                    final long tickNow = now;
                    final int nextInterval = step.interval;
                    Set<String> actualDue = new HashSet<>();
                    int executed = queue.tickDue(tickNow, p -> {
                        assertTrue(actualDue.add(p), "Panel must execute at most once per tick: " + p);
                        return tickNow + nextInterval;
                    });

                    assertEquals(expectedDue.size(), executed, "Executed count must match exact due panel count");
                    assertEquals(expectedDue, actualDue, "Executed panel set must match exact due panels");
                    for (String p : expectedDue) {
                        oracle.put(p, tickNow + nextInterval);
                    }
                    break;
                }
                case CLEAR:
                    queue.clear();
                    oracle.clear();
                    lastTick = Long.MIN_VALUE;
                    assertTrue(queue.isEmpty());
                    assertEquals(0, queue.size());
                    assertEquals(Long.MAX_VALUE, queue.nextDueTick());
                    break;
            }
            assertEquals(oracle.size(), queue.size(), "DueTickQueue.size() diverged from oracle");
        }
    }

    @Property(tries = 200)
    @SuppressWarnings("unchecked")
    void blankPanelAeSamplingInterestTogglesWithTrackedKeys(@ForAll boolean hasChartItem, @ForAll boolean hasChartFluid,
        @ForAll @IntRange(min = 0, max = 3) int monitoredItemCount,
        @ForAll @IntRange(min = 0, max = 3) int monitoredFluidCount, @ForAll boolean hasWorld, @ForAll boolean isRemote,
        @ForAll boolean isInvalid) throws Exception {
        TileEntityNetworkInfoPanel panel = allocate(TileEntityNetworkInfoPanel.class);
        if (hasWorld) {
            World world = allocate(net.minecraft.world.WorldServer.class);
            world.isRemote = isRemote;
            panel.setWorldObj(world);
        }
        if (isInvalid) {
            field(TileEntity.class, "tileEntityInvalid").setBoolean(panel, true);
        }

        AEMonitorController controller = new AEMonitorController(panel, null, null, () -> {});
        if (hasChartItem) {
            field(AEMonitorController.class, "chartItem").set(controller, allocate(ItemStack.class));
        }
        if (hasChartFluid) {
            field(AEMonitorController.class, "chartFluid").set(controller, allocate(FluidStack.class));
        }
        List<ItemStack> items = (List<ItemStack>) field(AEMonitorController.class, "monitoredItems").get(controller);
        for (int i = 0; i < monitoredItemCount; i++) {
            items.add(allocate(ItemStack.class));
        }
        List<FluidStack> fluids = (List<FluidStack>) field(AEMonitorController.class, "monitoredFluids")
            .get(controller);
        for (int i = 0; i < monitoredFluidCount; i++) {
            fluids.add(allocate(FluidStack.class));
        }

        boolean hasAnyKey = hasChartItem || hasChartFluid || monitoredItemCount > 0 || monitoredFluidCount > 0;
        assertEquals(hasAnyKey, controller.hasTrackedKeys());
        boolean expectedInterest = hasWorld && !isRemote && !isInvalid && hasAnyKey;
        assertEquals(expectedInterest, controller.hasSamplingInterest());
        if (!hasAnyKey) {
            assertFalse(controller.hasSamplingInterest(), "Blank panel with 0 tracked AE keys must skip AE sampling");
        }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @SuppressWarnings("unchecked")
    private static <T> T allocate(Class<T> type) throws Exception {
        Class<?> unsafeType = Class.forName("sun.misc.Unsafe");
        Field singleton = unsafeType.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        return (T) unsafeType.getMethod("allocateInstance", Class.class)
            .invoke(singleton.get(null), type);
    }
}
