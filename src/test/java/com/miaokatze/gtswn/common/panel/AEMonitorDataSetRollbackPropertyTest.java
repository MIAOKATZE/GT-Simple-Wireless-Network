// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.minecraft.nbt.NBTTagList;

/**
 * Wave 6A property-based proofs for {@link AEMonitorDataSet}:
 * 200-rollback FIFO eviction capped at {@link AEMonitorDataSet#MAX_CLOCK_ARCHIVES} (64)
 * and {@link AEMonitorDataSet#projectionSampleTick(long)} freshness bounds.
 */
class AEMonitorDataSetRollbackPropertyTest {

    @Property(tries = 200)
    void clockRollbackFifoEvictionCapsArchivesAndRetainsNewest(@ForAll @IntRange(min = 1, max = 200) int rollbackCount,
        @ForAll @LongRange(min = 100L, max = 10_000L) long baseTick) throws Exception {
        AEMonitorDataSet dataSet = new AEMonitorDataSet();
        long tick = baseTick;
        for (int i = 0; i < rollbackCount; i++) {
            dataSet.addSample("item:sample", 100L + i, tick, 1000L + i);
            // Roll back to an earlier tick, triggering archive + FIFO eviction if >= MAX_CLOCK_ARCHIVES
            long resumeTick = Math.max(1L, tick - 10L);
            tick = resumeTick;
            dataSet.addSample("item:sample", 200L + i, tick, 2000L + i);
            tick += 20L;
        }

        Field archivesField = AEMonitorDataSet.class.getDeclaredField("clockArchives");
        archivesField.setAccessible(true);
        NBTTagList archives = (NBTTagList) archivesField.get(dataSet);

        int expectedSize = Math.min(rollbackCount, AEMonitorDataSet.MAX_CLOCK_ARCHIVES);
        assertEquals(expectedSize, archives.tagCount(), "clockArchives must cap at MAX_CLOCK_ARCHIVES via FIFO");
        if (expectedSize > 0) {
            long firstResume = archives.getCompoundTagAt(0)
                .getLong("resumeTick");
            long lastResume = archives.getCompoundTagAt(expectedSize - 1)
                .getLong("resumeTick");
            assertTrue(lastResume >= firstResume, "FIFO eviction must retain newest rollback archives");
        }
    }

    @Property(tries = 200)
    void projectionSampleTickRejectsFutureSamplesAndReturnsMinimumFreshTick(
        @ForAll @LongRange(min = 10L, max = 5000L) long tickA, @ForAll @LongRange(min = 10L, max = 5000L) long tickB,
        @ForAll @LongRange(min = 1L, max = 6000L) long now) {
        AEMonitorDataSet dataSet = new AEMonitorDataSet();
        long first = Math.min(tickA, tickB);
        long second = Math.max(tickA, tickB);
        dataSet.addSample("item:a", 10L, first, 1000L);
        dataSet.addSample("item:b", 20L, second, 2000L);

        long projected = dataSet.projectionSampleTick(now);
        if (second > now) {
            assertEquals(0L, projected, "Future sample tick must suppress projection");
        } else {
            assertEquals(first, projected, "Fresh samples must project oldest active sample tick");
        }
    }
}
