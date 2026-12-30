// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.monitoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.miaokatze.gtswn.common.util.EUDataSet;

/** Property-based invariants for {@link NativeEUHistory} bounded FIFO archival and legacy self-healing. */
public class NativeEUHistoryPropertyTest {

    @Property(tries = 200)
    void repeatedClockRollbacksEvictOldestInBoundedFifoWithoutBricking(
        @ForAll @IntRange(min = 1, max = 128) int rollbacks) {
        NativeEUHistory history = new NativeEUHistory();
        EUDataSet active = new EUDataSet();
        assertTrue(history.bind("account:realm:owner", active));

        for (int i = 0; i < rollbacks; i++) {
            active.add(BigInteger.valueOf(i + 1L), i * 20L);
            assertTrue(history.breakClockContinuity(active), "clock rollback must never brick continuity");
            assertTrue(active.isEmpty(), "active dataset must be cleared after archiving rollback");
            assertTrue(
                history.archiveCount() <= NativeEUHistory.MAX_ARCHIVES,
                "archive count must stay bounded by MAX_ARCHIVES");
        }

        assertEquals(Math.min(rollbacks, NativeEUHistory.MAX_ARCHIVES), history.archiveCount());
        assertTrue(history.bind("account:realm:owner", active), "same source must remain bindable after rollbacks");

        NBTTagCompound tag = new NBTTagCompound();
        history.write(tag);
        assertFalse(tag.getBoolean("nativeEUContinuityPaused"), "continuity must never persist paused");
        NBTTagList savedArchives = tag.getTagList("nativeEUHistoryArchives", 10);
        assertEquals(history.archiveCount(), savedArchives.tagCount());
        if (rollbacks > NativeEUHistory.MAX_ARCHIVES) {
            // Oldest entries must have been evicted FIFO; newest archive holds the final rollback sample.
            EUDataSet newestArchived = new EUDataSet();
            newestArchived.loadFromNBT(savedArchives.getCompoundTagAt(savedArchives.tagCount() - 1), "history");
            assertEquals(
                BigInteger.valueOf(rollbacks),
                newestArchived.snapshot()
                    .get(0).eu);
        }
    }

    @Property(tries = 200)
    void legacySavedContinuityPausedSelfHealsOnReadAndTrimsOverflowArchives(
        @ForAll @IntRange(min = 0, max = 85) int legacyArchiveCount) {
        NBTTagCompound legacy = new NBTTagCompound();
        legacy.setString("nativeEUSource", "account:legacy:owner");
        legacy.setBoolean("nativeEUContinuityPaused", true);
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < legacyArchiveCount; i++) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("source", "legacy-" + i);
            list.appendTag(entry);
        }
        legacy.setTag("nativeEUHistoryArchives", list);

        NativeEUHistory restored = new NativeEUHistory();
        restored.read(legacy);
        assertEquals("account:legacy:owner", restored.source());
        assertEquals(Math.min(legacyArchiveCount, NativeEUHistory.MAX_ARCHIVES), restored.archiveCount());

        EUDataSet active = new EUDataSet();
        assertTrue(restored.bind("account:legacy:owner", active), "legacy paused monitor must self-heal for bind");
        active.add(BigInteger.TEN, 100L);
        assertTrue(restored.breakClockContinuity(active), "legacy paused monitor must self-heal for rollback");
        assertTrue(restored.archiveCount() <= NativeEUHistory.MAX_ARCHIVES);
    }

    @Property(tries = 200)
    void nbtRoundTripPreservesSourceAndBoundedArchiveCount(@ForAll @IntRange(min = 0, max = 40) int sourceSwitches,
        @ForAll @IntRange(min = 0, max = 40) int rollbacks) {
        NativeEUHistory history = new NativeEUHistory();
        EUDataSet active = new EUDataSet();
        for (int i = 0; i < sourceSwitches; i++) {
            active.add(BigInteger.valueOf(i), i);
            history.bind("src-" + i, active);
        }
        for (int i = 0; i < rollbacks; i++) {
            active.add(BigInteger.valueOf(1000L + i), 1000L + i);
            assertTrue(history.breakClockContinuity(active));
        }

        NBTTagCompound tag = new NBTTagCompound();
        history.write(tag);
        NativeEUHistory copy = new NativeEUHistory();
        copy.read(tag);
        assertEquals(history.source(), copy.source());
        assertEquals(history.archiveCount(), copy.archiveCount());
        assertTrue(copy.archiveCount() <= NativeEUHistory.MAX_ARCHIVES);
    }
}
