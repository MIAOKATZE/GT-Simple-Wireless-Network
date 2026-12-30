// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.List;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/** Property-based invariants for {@link EUCacheBridge#readSync(NBTTagCompound)} monotonicity and capacity bounds. */
public class EUCacheBridgeSyncPropertyTest {

    private static NBTTagCompound fullPacket(long seq, int sampleCount, long baseTick) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong("euSyncSeq", seq);
        tag.setInteger("euSyncKind", 0);
        tag.setString("cachedEu", Long.toString(seq * 100L));
        tag.setDouble("cachedEut", seq * 1.5D);
        tag.setString("cachedStatus", "full-" + seq);
        NBTTagList samples = new NBTTagList();
        for (int i = 0; i < sampleCount; i++) {
            long t = baseTick + i;
            samples.appendTag(new NetworkInfoSample(t, t, BigInteger.valueOf(t), 1.0D).toNBT());
        }
        tag.setTag("samples", samples);
        return tag;
    }

    private static NBTTagCompound deltaPacket(long seq, long tick) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong("euSyncSeq", seq);
        tag.setInteger("euSyncKind", 1);
        tag.setString("cachedEu", Long.toString(seq * 100L));
        tag.setDouble("cachedEut", seq * 1.5D);
        tag.setString("cachedStatus", "delta-" + seq);
        NBTTagList samples = new NBTTagList();
        samples.appendTag(new NetworkInfoSample(tick, tick, BigInteger.valueOf(tick), 1.0D).toNBT());
        tag.setTag("samples", samples);
        return tag;
    }

    @Property(tries = 200)
    void staleReorderedFullSyncNeverRegressesSeqOrOverwritesState(
        @ForAll @LongRange(min = 1, max = 10_000) long newerSeq,
        @ForAll @LongRange(min = 1, max = 10_000) long staleDelta,
        @ForAll @IntRange(min = 1, max = 30) int newerSamples, @ForAll @IntRange(min = 1, max = 30) int staleSamples) {
        EUCacheBridge bridge = new EUCacheBridge(null, null);
        bridge.readSync(fullPacket(newerSeq, newerSamples, 1000L));

        BigInteger expectedEu = bridge.getCachedEu();
        double expectedEut = bridge.getCachedEut();
        String expectedStatus = bridge.getCachedStatus();
        int expectedSize = bridge.getCachedSamples()
            .size();
        long expectedNewestTick = bridge.getCachedSamples()
            .get(expectedSize - 1).tick;

        long staleSeq = Math.max(0L, newerSeq - staleDelta);
        if (staleSeq < newerSeq) {
            bridge.readSync(fullPacket(staleSeq, staleSamples, 10L));
            assertEquals(expectedEu, bridge.getCachedEu(), "stale full sync must not overwrite cachedEu");
            assertEquals(expectedEut, bridge.getCachedEut(), "stale full sync must not overwrite cachedEut");
            assertEquals(expectedStatus, bridge.getCachedStatus(), "stale full sync must not overwrite cachedStatus");
            assertEquals(
                expectedSize,
                bridge.getCachedSamples()
                    .size(),
                "stale full sync must not alter sample count");
            assertEquals(
                expectedNewestTick,
                bridge.getCachedSamples()
                    .get(expectedSize - 1).tick,
                "stale full sync must not replace sample window");
        }
    }

    @Property(tries = 200)
    void fullSyncAndFallbackAlwaysCapCachedSamplesToWindowChainCapacity(
        @ForAll @IntRange(min = 0, max = 150) int sampleCount, @ForAll boolean legacyWithoutHeader) {
        EUCacheBridge bridge = new EUCacheBridge(null, null);
        NBTTagCompound tag = fullPacket(1L, sampleCount, 100L);
        if (legacyWithoutHeader) {
            tag.removeTag("euSyncSeq");
            tag.removeTag("euSyncKind");
        }

        bridge.readSync(tag);
        List<NetworkInfoSample> cached = bridge.getCachedSamples();
        int expectedSize = Math.min(sampleCount, WindowChain.CAPACITY);
        assertEquals(expectedSize, cached.size(), "cachedSamples must be capped at WindowChain.CAPACITY");
        if (expectedSize > 0) {
            long expectedNewest = 100L + sampleCount - 1L;
            long expectedOldest = expectedNewest - expectedSize + 1L;
            assertEquals(expectedOldest, cached.get(0).tick, "capping must retain the newest window slice");
            assertEquals(expectedNewest, cached.get(cached.size() - 1).tick);
        }
    }

    @Property(tries = 200)
    void monotonicFullAndDeltaSequencesMaintainBoundedWindowAndRecoverFromDesync(
        @ForAll @IntRange(min = 1, max = 80) int initialSamples, @ForAll @IntRange(min = 1, max = 40) int deltaSteps,
        @ForAll @IntRange(min = 2, max = 10) int gapJump) {
        EUCacheBridge bridge = new EUCacheBridge(null, null);
        long seq = 1L;
        long tick = 1000L;
        bridge.readSync(fullPacket(seq, initialSamples, tick));
        tick += initialSamples;
        assertTrue(
            bridge.getCachedSamples()
                .size() <= WindowChain.CAPACITY);

        for (int i = 0; i < deltaSteps; i++) {
            seq++;
            tick++;
            bridge.readSync(deltaPacket(seq, tick));
            assertTrue(
                bridge.getCachedSamples()
                    .size() <= WindowChain.CAPACITY);
        }

        // Introduce a real gap -> desync locks sample window
        long gapSeq = seq + gapJump;
        int sizeBeforeGap = bridge.getCachedSamples()
            .size();
        bridge.readSync(deltaPacket(gapSeq, tick + 100L));
        assertEquals(
            sizeBeforeGap,
            bridge.getCachedSamples()
                .size(),
            "gap delta must preserve existing sample window");

        // Stale full sync before gapSeq must be ignored
        bridge.readSync(fullPacket(seq, 3, 1L));
        assertEquals(
            sizeBeforeGap,
            bridge.getCachedSamples()
                .size(),
            "stale full sync must be ignored during desync");

        // Monotonic full sync at gapSeq recovers and allows subsequent deltas
        bridge.readSync(fullPacket(gapSeq, 5, tick + 200L));
        assertEquals(
            5,
            bridge.getCachedSamples()
                .size());
        bridge.readSync(deltaPacket(gapSeq + 1L, tick + 300L));
        assertEquals(
            6,
            bridge.getCachedSamples()
                .size());
    }
}
