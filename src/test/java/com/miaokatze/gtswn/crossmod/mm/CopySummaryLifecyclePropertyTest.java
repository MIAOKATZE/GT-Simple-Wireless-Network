// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.mm;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.Size;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;

import org.junit.Test;

/**
 * Property and scenario tests for dual-route (PendingBuild + FSMBuild) task-identity CopySummary lifecycle:
 * duplicate finish, late old-task finish, interleaved replacement, parallel players, empty batches,
 * uninitialized early return, scheduler errors, cancellation, logout, and inventory/material conservation.
 */
public class CopySummaryLifecyclePropertyTest {

    enum Action {
        BEGIN_NEW,
        BEGIN_SAME,
        RECORD_LINK,
        RECORD_LINK_MISSING,
        RECORD_INCORP,
        RECORD_INCORP_MISSING,
        RECORD_NODE,
        RECORD_CONFIG,
        RECORD_DEFERRED,
        RECORD_REFILLED,
        COMPLETE_CURRENT,
        STOP_CURRENT,
        LATE_FINISH_OLD_COMPLETE,
        LATE_FINISH_OLD_STOP
    }

    @Test
    public void constructNewBeforeStopOldDoesNotPreemptOldStatsAndCancelNeverReportsCompleted() {
        CopySummary.Tracker<String, Object> tracker = new CopySummary.Tracker<>(new HashMap<>());
        List<ChatComponentTranslation> receipts = new ArrayList<>();
        Object oldTask = new Object();
        Object newTask = new Object();

        // 1. Old FSM task scheduled and records work.
        CopySummary.Batch oldBatch = tracker.begin("p1", oldTask, c -> receipts.add((ChatComponentTranslation) c));
        oldBatch.installed(target(1, 0), false, 1);

        // 2. Upstream constructs newTask BEFORE calling stopSchedulable(p1):
        // FSMBuildMixin does NOT call begin in <init>, so oldTask remains active.
        assertSame(oldBatch, tracker.active("p1"));
        oldBatch.configured(target(2, 0));

        // 3. stopSchedulable(p1) -> onUnscheduled() then finishBuild() (duplicate finish)
        assertTrue(tracker.finish("p1", oldTask, false, c -> receipts.add((ChatComponentTranslation) c)));
        assertFalse(tracker.finish("p1", oldTask, false, c -> receipts.add((ChatComponentTranslation) c)));
        assertEquals(0, tracker.activeCount());
        assertEquals(1, receipts.size());
        assertEquals(
            "gtswn.chat.mm.stopped",
            receipts.get(0)
                .getKey());

        // 4. scheduleWork(newTask) -> onScheduled()
        CopySummary.Batch newBatch = tracker.begin("p1", newTask, c -> receipts.add((ChatComponentTranslation) c));
        newBatch.installed(target(3, 0), true, 1);

        // 5. Late finish from oldTask (even claiming completed=true) must NOT disturb newTask or emit anything.
        assertFalse(tracker.finish("p1", oldTask, true, c -> receipts.add((ChatComponentTranslation) c)));
        assertSame(newBatch, tracker.active("p1"));
        assertEquals(1, receipts.size());

        // 6. Normal completion of newTask: completeBuild -> finishBuild(completed=true), then onUnscheduled(false).
        assertTrue(tracker.finish("p1", newTask, true, c -> receipts.add((ChatComponentTranslation) c)));
        assertFalse(tracker.finish("p1", newTask, false, c -> receipts.add((ChatComponentTranslation) c)));
        assertEquals(0, tracker.activeCount());
        assertEquals(2, receipts.size());
        assertEquals(
            "gtswn.chat.mm.processed",
            receipts.get(1)
                .getKey());
    }

    @Test
    public void uninitializedEarlyReturnAndSchedulerExceptionLeaveZeroLeakAndStaySilentWhenEmpty() {
        CopySummary.Tracker<String, Object> tracker = new CopySummary.Tracker<>(new HashMap<>());
        List<IChatComponent> receipts = new ArrayList<>();
        Object uninitTask = new Object();

        tracker.begin("p1", uninitTask, receipts::add);
        assertEquals(1, tracker.activeCount());
        // Stopped during INIT_ANALYZER / WAIT_FOR_ANALYZER (buildable == null -> finishBuild returns early)
        assertTrue(tracker.finish("p1", uninitTask, false, receipts::add));
        assertEquals(0, tracker.activeCount());
        assertTrue("Empty cancelled batch must emit no receipt", receipts.isEmpty());

        // Scheduler exception after partial progress
        Object failingTask = new Object();
        CopySummary.Batch failing = tracker.begin("p1", failingTask, receipts::add);
        failing.nodeRestored(target(4, -1));
        failing.deferred(target(5, 0));
        // WorkScheduler removes worker -> onUnscheduled -> finish(false), then error handler -> finishBuild -> no-op
        assertTrue(tracker.finish("p1", failingTask, false, receipts::add));
        assertFalse(tracker.finish("p1", failingTask, false, receipts::add));
        assertEquals(0, tracker.activeCount());
        assertEquals(1, receipts.size());
        assertEquals("gtswn.chat.mm.stopped", ((ChatComponentTranslation) receipts.get(0)).getKey());
    }

    @Test
    public void twoPlayersInParallelStayCompletelyIsolated() {
        CopySummary.Tracker<String, Object> tracker = new CopySummary.Tracker<>(new HashMap<>());
        List<ChatComponentTranslation> p1Receipts = new ArrayList<>();
        List<ChatComponentTranslation> p2Receipts = new ArrayList<>();
        Object t1 = new Object();
        Object t2 = new Object();

        CopySummary.Batch b1 = tracker.begin("p1", t1, c -> p1Receipts.add((ChatComponentTranslation) c));
        CopySummary.Batch b2 = tracker.begin("p2", t2, c -> p2Receipts.add((ChatComponentTranslation) c));
        b1.installed(target(10, 0), false, 2);
        b2.installed(target(20, -1), true, 1);

        assertEquals(2, tracker.activeCount());
        // p1 stops (cancelled), p2 completes
        assertTrue(tracker.finish("p1", t1, false, c -> p1Receipts.add((ChatComponentTranslation) c)));
        assertEquals(1, tracker.activeCount());
        assertSame(b2, tracker.active("p2"));

        assertTrue(tracker.finish("p2", t2, true, c -> p2Receipts.add((ChatComponentTranslation) c)));
        assertEquals(0, tracker.activeCount());

        assertEquals(1, p1Receipts.size());
        assertEquals(
            "gtswn.chat.mm.stopped",
            p1Receipts.get(0)
                .getKey());
        assertEquals(1, p2Receipts.size());
        assertEquals(
            "gtswn.chat.mm.processed",
            p2Receipts.get(0)
                .getKey());
    }

    @Test
    public void rapidReplacementClosesPreviousAsStoppedWithoutLosingStats() {
        CopySummary.Tracker<String, Object> tracker = new CopySummary.Tracker<>(new HashMap<>());
        List<ChatComponentTranslation> receipts = new ArrayList<>();
        Object first = new Object();
        Object second = new Object();

        CopySummary.Batch b1 = tracker.begin("p1", first, c -> receipts.add((ChatComponentTranslation) c));
        b1.installed(target(1, 0), false, 1);

        // Rapid replacement where begin(second) arrives before first's finish
        CopySummary.Batch b2 = tracker.begin("p1", second, c -> receipts.add((ChatComponentTranslation) c));
        assertEquals(1, receipts.size());
        assertEquals(
            "gtswn.chat.mm.stopped",
            receipts.get(0)
                .getKey());
        assertSame(b2, tracker.active("p1"));

        // Late finish of first must be ignored
        assertFalse(tracker.finish("p1", first, true, c -> receipts.add((ChatComponentTranslation) c)));
        b2.configured(target(2, 1));
        assertTrue(tracker.finish("p1", second, true, c -> receipts.add((ChatComponentTranslation) c)));
        assertEquals(0, tracker.activeCount());
        assertEquals(2, receipts.size());
        assertEquals(
            "gtswn.chat.mm.processed",
            receipts.get(1)
                .getKey());
    }

    @Property(tries = 200)
    void dualPlayerInterleavedLifecycleNeverLeaksOrMisreportsCompletion(
        @ForAll("steps") @Size(min = 1, max = 60) List<Step> steps) {
        CopySummary.Tracker<String, Object> tracker = new CopySummary.Tracker<>(new HashMap<>());
        Map<String, Object> currentTask = new HashMap<>();
        Map<String, Object> previousTask = new HashMap<>();
        Map<String, Boolean> currentHasContent = new HashMap<>();
        Map<String, List<ChatComponentTranslation>> receipts = new HashMap<>();
        Map<String, Integer> expectedReceipts = new HashMap<>();
        for (String p : new String[] { "p1", "p2" }) {
            receipts.put(p, new ArrayList<>());
            expectedReceipts.put(p, 0);
            currentHasContent.put(p, false);
        }

        for (Step step : steps) {
            String p = step.player;
            List<ChatComponentTranslation> sink = receipts.get(p);
            switch (step.action) {
                case BEGIN_NEW -> {
                    if (currentTask.get(p) != null && currentHasContent.get(p)) {
                        expectedReceipts.put(p, expectedReceipts.get(p) + 1);
                    }
                    previousTask.put(p, currentTask.get(p));
                    Object next = new Object();
                    currentTask.put(p, next);
                    currentHasContent.put(p, false);
                    tracker.begin(p, next, c -> sink.add((ChatComponentTranslation) c));
                }
                case BEGIN_SAME -> {
                    Object cur = currentTask.get(p);
                    if (cur != null) {
                        int before = sink.size();
                        tracker.begin(p, cur, c -> sink.add((ChatComponentTranslation) c));
                        assertEquals("Idempotent begin on same task emits nothing", before, sink.size());
                    }
                }
                case RECORD_LINK -> {
                    CopySummary.Batch b = tracker.active(p);
                    if (b != null) {
                        b.installed(target(step.coord, step.side), false, 1);
                        currentHasContent.put(p, true);
                    }
                }
                case RECORD_LINK_MISSING -> {
                    CopySummary.Batch b = tracker.active(p);
                    if (b != null) {
                        b.failed(target(step.coord, step.side), false, true);
                        currentHasContent.put(p, true);
                    }
                }
                case RECORD_INCORP -> {
                    CopySummary.Batch b = tracker.active(p);
                    if (b != null) {
                        b.installed(target(step.coord, -1), true, 1);
                        currentHasContent.put(p, true);
                    }
                }
                case RECORD_INCORP_MISSING -> {
                    CopySummary.Batch b = tracker.active(p);
                    if (b != null) {
                        b.failed(target(step.coord, -1), true, true);
                        currentHasContent.put(p, true);
                    }
                }
                case RECORD_NODE -> {
                    CopySummary.Batch b = tracker.active(p);
                    if (b != null) {
                        b.nodeRestored(target(step.coord, -1));
                        currentHasContent.put(p, true);
                    }
                }
                case RECORD_CONFIG -> {
                    CopySummary.Batch b = tracker.active(p);
                    if (b != null) {
                        b.configured(target(step.coord, step.side));
                        currentHasContent.put(p, true);
                    }
                }
                case RECORD_DEFERRED -> {
                    CopySummary.Batch b = tracker.active(p);
                    if (b != null) {
                        b.deferred(target(step.coord, step.side));
                        currentHasContent.put(p, true);
                    }
                }
                case RECORD_REFILLED -> {
                    CopySummary.Batch b = tracker.active(p);
                    if (b != null) {
                        b.refilled(target(step.coord, step.side));
                        // Refill clears deferred; recompute whether batch still has any content.
                        CopySummary.Counts c = b.counts();
                        boolean any = c.links > 0 || c.incorporations > 0
                            || c.missingTubes > 0
                            || c.linkFailures > 0
                            || c.missingAnchors > 0
                            || c.incorporationFailures > 0
                            || c.deferred > 0
                            || c.nodes > 0
                            || c.configurations > 0;
                        currentHasContent.put(p, any);
                    }
                }
                case COMPLETE_CURRENT -> {
                    Object cur = currentTask.get(p);
                    if (cur != null) {
                        int before = sink.size();
                        boolean closed = tracker.finish(p, cur, true, c -> sink.add((ChatComponentTranslation) c));
                        assertTrue(closed);
                        if (currentHasContent.get(p)) {
                            expectedReceipts.put(p, expectedReceipts.get(p) + 1);
                            assertEquals(before + 1, sink.size());
                            assertEquals(
                                "gtswn.chat.mm.processed",
                                sink.get(before)
                                    .getKey());
                        } else {
                            assertEquals(before, sink.size());
                        }
                        previousTask.put(p, cur);
                        currentTask.put(p, null);
                        currentHasContent.put(p, false);
                    }
                }
                case STOP_CURRENT -> {
                    Object cur = currentTask.get(p);
                    if (cur != null) {
                        int before = sink.size();
                        boolean closed = tracker.finish(p, cur, false, c -> sink.add((ChatComponentTranslation) c));
                        assertTrue(closed);
                        if (currentHasContent.get(p)) {
                            expectedReceipts.put(p, expectedReceipts.get(p) + 1);
                            assertEquals(before + 1, sink.size());
                            assertEquals(
                                "gtswn.chat.mm.stopped",
                                sink.get(before)
                                    .getKey());
                        } else {
                            assertEquals(before, sink.size());
                        }
                        previousTask.put(p, cur);
                        currentTask.put(p, null);
                        currentHasContent.put(p, false);
                    }
                }
                case LATE_FINISH_OLD_COMPLETE, LATE_FINISH_OLD_STOP -> {
                    Object old = previousTask.get(p);
                    if (old != null) {
                        int before = sink.size();
                        boolean completed = step.action == Action.LATE_FINISH_OLD_COMPLETE;
                        assertFalse(tracker.finish(p, old, completed, c -> sink.add((ChatComponentTranslation) c)));
                        assertEquals("Late old task finish must never emit", before, sink.size());
                    }
                }
            }
        }

        // Cleanup/logout all remaining active tasks -> zero active leak
        for (String p : new String[] { "p1", "p2" }) {
            Object cur = currentTask.get(p);
            if (cur != null) {
                List<ChatComponentTranslation> sink = receipts.get(p);
                int before = sink.size();
                assertTrue(tracker.finish(p, cur, false, c -> sink.add((ChatComponentTranslation) c)));
                if (currentHasContent.get(p)) {
                    expectedReceipts.put(p, expectedReceipts.get(p) + 1);
                    assertEquals(
                        "gtswn.chat.mm.stopped",
                        sink.get(before)
                            .getKey());
                }
            }
            assertEquals(
                expectedReceipts.get(p)
                    .intValue(),
                receipts.get(p)
                    .size());
        }
        assertEquals("No active batches may leak after all players exit", 0, tracker.activeCount());
    }

    @Property(tries = 150)
    void sameBlockMaterialAndReceiptConservationAcrossRetries(
        @ForAll("coords") @Size(min = 1, max = 12) List<Integer> coords, @ForAll boolean creative) {
        CopySummary.Batch batch = new CopySummary.Batch();
        Map<Integer, Boolean> linkInstalled = new HashMap<>();
        Map<Integer, Boolean> incorpInstalled = new HashMap<>();
        int tubesCharged = 0;
        int anchorsCharged = 0;

        for (int c : coords) {
            CopySummary.Target linkTarget = target(c, 0);
            CopySummary.Target incorpTarget = target(c, -1);
            // Simulate repeated apply attempts on same block: first missing material, then success, then config
            // writeback
            if (!linkInstalled.getOrDefault(c, false)) {
                batch.failed(linkTarget, false, true);
                int cost = creative ? 0 : 1;
                boolean committed = CopyMaterialTransaction.execute(() -> true, () -> true, () -> {}, () -> {});
                assertTrue(committed);
                batch.installed(linkTarget, false, cost);
                tubesCharged += cost;
                linkInstalled.put(c, true);
            }
            // Same-block configuration writeback after installation must not double-count materials or configurations
            batch.configured(linkTarget);
            batch.deferred(linkTarget);
            batch.refilled(linkTarget);

            if (!incorpInstalled.getOrDefault(c, false)) {
                batch.failed(incorpTarget, true, true);
                int cost = creative ? 0 : 1;
                batch.installed(incorpTarget, true, cost);
                anchorsCharged += cost;
                incorpInstalled.put(c, true);
            }
            batch.nodeRestored(target(c + 100, -1));
        }

        CopySummary.Counts counts = batch.counts();
        assertEquals(linkInstalled.size(), counts.links);
        assertEquals(tubesCharged, counts.tubes);
        assertEquals(0, counts.missingTubes);
        assertEquals(0, counts.configurations);
        assertEquals(0, counts.deferred);
        assertEquals(incorpInstalled.size(), counts.incorporations);
        assertEquals(anchorsCharged, counts.anchors);
        assertEquals(0, counts.missingAnchors);
        assertEquals(linkInstalled.size(), counts.nodes);
    }

    @Provide
    Arbitrary<List<Step>> steps() {
        Arbitrary<String> players = Arbitraries.of("p1", "p2");
        Arbitrary<Action> actions = Arbitraries.of(Action.class);
        Arbitrary<Integer> coords = Arbitraries.integers()
            .between(0, 3);
        Arbitrary<Integer> sides = Arbitraries.integers()
            .between(0, 5);
        return players.flatMap(p -> actions.flatMap(a -> coords.flatMap(c -> sides.map(s -> new Step(p, a, c, s)))))
            .list();
    }

    @Provide
    Arbitrary<List<Integer>> coords() {
        return Arbitraries.integers()
            .between(0, 5)
            .list();
    }

    static final class Step {

        final String player;
        final Action action;
        final int coord;
        final int side;

        Step(String player, Action action, int coord, int side) {
            this.player = player;
            this.action = action;
            this.coord = coord;
            this.side = side;
        }
    }

    private static CopySummary.Target target(int x, int side) {
        return new CopySummary.Target(0, x, 64, 0, side);
    }
}
