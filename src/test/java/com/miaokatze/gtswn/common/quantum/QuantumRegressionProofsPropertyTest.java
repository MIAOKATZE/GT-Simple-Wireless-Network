// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import net.minecraft.nbt.NBTTagCompound;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

/**
 * Regression property proofs for v2.1.98:
 * 1) Native security / policy change instant node wake & backoff reset,
 * 2) Legacy NBT canonical alias adoption across adjacent components & migration chains,
 * 3) QuantumIncorporationRegistry ChunkEvent.Load instant anchor-chunk wake & heap rescheduling.
 */
class QuantumRegressionProofsPropertyTest {

    @Property(tries = 200)
    void nativeSecurityChangeWakesBackedOffNodeAndResetsBackoff(
        @ForAll @IntRange(min = -10, max = 100) int dim,
        @ForAll @IntRange(min = -500, max = 500) int ax,
        @ForAll @IntRange(min = 1, max = 250) int ay,
        @ForAll @IntRange(min = -500, max = 500) int az,
        @ForAll @IntRange(min = 40, max = 400) int priorBackoff,
        @ForAll @IntRange(min = 100, max = 100_000) long priorTick) throws Exception {

        TileEntityNetworkQuantumNode node = new TileEntityNetworkQuantumNode();
        Field anchorDimField = TileEntityNetworkQuantumNode.class.getDeclaredField("anchorDim");
        Field anchorXField = TileEntityNetworkQuantumNode.class.getDeclaredField("anchorX");
        Field anchorYField = TileEntityNetworkQuantumNode.class.getDeclaredField("anchorY");
        Field anchorZField = TileEntityNetworkQuantumNode.class.getDeclaredField("anchorZ");
        Field backoffField = TileEntityNetworkQuantumNode.class.getDeclaredField("reconnectBackoff");
        Field wakeField = TileEntityNetworkQuantumNode.class.getDeclaredField("wakeMaintenanceRequested");
        anchorDimField.setAccessible(true);
        anchorXField.setAccessible(true);
        anchorYField.setAccessible(true);
        anchorZField.setAccessible(true);
        backoffField.setAccessible(true);
        wakeField.setAccessible(true);

        anchorDimField.setInt(node, dim);
        anchorXField.setInt(node, ax);
        anchorYField.setInt(node, ay);
        anchorZField.setInt(node, az);
        backoffField.setInt(node, priorBackoff);
        wakeField.setBoolean(node, false);

        node.wakeForSecurityChange();

        assertEquals(20, backoffField.getInt(node), "Security change must reset reconnectBackoff to base interval");
        assertTrue(wakeField.getBoolean(node), "Security change must arm immediate wake maintenance");
        assertFalse(node.canSleepNativePart(), "Armed wake maintenance must prevent premature sleep");
    }

    @Property(tries = 200)
    void unanchoredOrInvalidNodeIgnoresSecurityWake(
        @ForAll boolean invalid,
        @ForAll @IntRange(min = 40, max = 400) int priorBackoff,
        @ForAll @IntRange(min = 100, max = 100_000) long priorTick) throws Exception {

        TileEntityNetworkQuantumNode node = new TileEntityNetworkQuantumNode();
        Field backoffField = TileEntityNetworkQuantumNode.class.getDeclaredField("reconnectBackoff");
        Field wakeField = TileEntityNetworkQuantumNode.class.getDeclaredField("wakeMaintenanceRequested");
        backoffField.setAccessible(true);
        wakeField.setAccessible(true);
        backoffField.setInt(node, priorBackoff);
        wakeField.setBoolean(node, false);
        if (invalid) {
            node.invalidate();
        }

        node.wakeForSecurityChange();

        assertEquals(priorBackoff, backoffField.getInt(node));
        assertFalse(wakeField.getBoolean(node));
    }

    @Property(tries = 200)
    void legacyRegistryAliasAdoptionConvergesToSingleCanonicalAnchor(
        @ForAll @IntRange(min = -5, max = 50) int dim,
        @ForAll @IntRange(min = -1000, max = 1000) int baseX,
        @ForAll @IntRange(min = 10, max = 200) int baseY,
        @ForAll @IntRange(min = -1000, max = 1000) int baseZ,
        @ForAll @IntRange(min = 2, max = 5) int length) {

        int[] coords = new int[length * 4];
        for (int i = 0; i < length; i++) {
            coords[i * 4] = dim;
            coords[i * 4 + 1] = baseX + i;
            coords[i * 4 + 2] = baseY;
            coords[i * 4 + 3] = baseZ;
        }
        NBTTagCompound legacyTag = new NBTTagCompound();
        legacyTag.setIntArray("controllers", coords);

        QuantumControllerRegistry registry = new QuantumControllerRegistry("legacy_test");
        registry.readFromNBT(legacyTag);

        QuantumControllerRegistry.CanonicalAnchor first = registry
            .resolveAnchor(QuantumControllerRegistry.pack(baseX, baseY, baseZ), "");
        assertNotNull(first, "Legacy component must resolve to a canonical anchor");
        assertFalse(first.generation.isEmpty(), "Adopted canonical anchor must have a non-empty generation");

        for (int i = 1; i < length; i++) {
            QuantumControllerRegistry.CanonicalAnchor resolved = registry
                .resolveAnchor(QuantumControllerRegistry.pack(baseX + i, baseY, baseZ), "");
            assertNotNull(resolved);
            assertEquals(first.position, resolved.position, "All legacy members must adopt the same canonical position");
            assertEquals(first.generation, resolved.generation, "All legacy members must share the same generation");
        }

        NBTTagCompound roundtripTag = new NBTTagCompound();
        registry.writeToNBT(roundtripTag);
        QuantumControllerRegistry reloaded = new QuantumControllerRegistry("legacy_roundtrip");
        reloaded.readFromNBT(roundtripTag);
        assertEquals(3, roundtripTag.getInteger("anchorSchema"));
        for (int i = 0; i < length; i++) {
            QuantumControllerRegistry.CanonicalAnchor afterReload = reloaded
                .resolveAnchor(QuantumControllerRegistry.pack(baseX + i, baseY, baseZ), "");
            assertNotNull(afterReload);
            assertEquals(first.position, afterReload.position);
            assertEquals(first.generation, afterReload.generation);
        }
    }

    @Property(tries = 200)
    void legacyAliasAdoptionFollowsMultiStepMigrationChains(
        @ForAll @IntRange(min = 0, max = 10) int dim,
        @ForAll @IntRange(min = -500, max = 500) int startX,
        @ForAll @IntRange(min = 10, max = 200) int y,
        @ForAll @IntRange(min = -500, max = 500) int startZ,
        @ForAll @IntRange(min = 1, max = 4) int hops) {

        QuantumMigrationJournal journal = new QuantumMigrationJournal("migration_test");
        AnchorKey current = new AnchorKey(dim, startX, y, startZ);
        String currentGen = "gen-0";

        for (int h = 1; h <= hops; h++) {
            AnchorKey next = new AnchorKey(dim, startX + h * 16, y, startZ + h * 16);
            String nextGen = "gen-" + h;
            journal.append(
                dim,
                java.util.Collections
                    .singleton(QuantumControllerRegistry.pack(current.getX(), current.getY(), current.getZ())),
                next,
                currentGen,
                nextGen);
            current = next;
            currentGen = nextGen;
        }

        QuantumMigrationJournal.Resolution resolved = journal
            .resolve(new AnchorKey(dim, startX, y, startZ), 0L, "gen-0");
        assertEquals(current, resolved.anchor, "Old anchor must follow full migration chain");
        assertEquals(currentGen, resolved.generation, "Old generation must advance to final migrated generation");
        assertEquals(journal.currentSequence(), resolved.sequence);
    }

    @Property(tries = 200)
    void incorporationChunkLoadInstantlyWakesOnlyMatchingAnchorChunk(
        @ForAll @IntRange(min = -2, max = 5) int targetDim,
        @ForAll @IntRange(min = -20, max = 20) int targetChunkX,
        @ForAll @IntRange(min = -20, max = 20) int targetChunkZ,
        @ForAll @Size(min = 1, max = 8) List<@IntRange(min = 20, max = 200) Integer> delays) throws Exception {

        QuantumIncorporationRegistry registry = new QuantumIncorporationRegistry("inc_wake_test");
        Field nextAttemptField = QuantumIncorporationRegistry.Entry.class.getDeclaredField("nextAttempt");
        Field backoffField = QuantumIncorporationRegistry.Entry.class.getDeclaredField("backoff");
        nextAttemptField.setAccessible(true);
        backoffField.setAccessible(true);

        List<QuantumIncorporationRegistry.Entry> matching = new ArrayList<>();
        List<QuantumIncorporationRegistry.Entry> nonMatching = new ArrayList<>();

        for (int i = 0; i < delays.size(); i++) {
            long delay = 1000L + delays.get(i);
            QuantumIncorporationRegistry.Entry match = new QuantumIncorporationRegistry.Entry();
            match.position = QuantumControllerRegistry.pack(i * 2, 64, 0);
            match.dim = targetDim;
            match.ax = (targetChunkX << 4) + (i & 15);
            match.ay = 64;
            match.az = (targetChunkZ << 4) + ((i * 3) & 15);
            registry.registerForTest(match);
            registry.scheduleForTest(match, delay);
            matching.add(match);

            QuantumIncorporationRegistry.Entry other = new QuantumIncorporationRegistry.Entry();
            other.position = QuantumControllerRegistry.pack(i * 2 + 1, 64, 16);
            other.dim = targetDim;
            other.ax = ((targetChunkX + 1) << 4) + (i & 15);
            other.ay = 64;
            other.az = (targetChunkZ << 4) + (i & 15);
            registry.registerForTest(other);
            registry.scheduleForTest(other, delay);
            nonMatching.add(other);
        }

        assertTrue(registry.peekScheduledTick() >= 1020L, "All entries must start backed off");

        int woken = registry.wakeAnchorChunk(targetDim, targetChunkX, targetChunkZ);
        assertEquals(matching.size(), woken, "Must wake every entry in the loaded anchor chunk");
        assertEquals(0L, registry.peekScheduledTick(), "Heap must reschedule woken entries to tick 0");

        for (QuantumIncorporationRegistry.Entry e : matching) {
            assertEquals(0L, nextAttemptField.getLong(e), "Matching entry nextAttempt must reset to 0L");
            assertEquals(20, backoffField.getInt(e), "Matching entry backoff must reset to 20");
        }
        for (QuantumIncorporationRegistry.Entry e : nonMatching) {
            assertTrue(nextAttemptField.getLong(e) >= 1020L, "Unrelated chunk entry must remain backed off");
            assertEquals(200, backoffField.getInt(e), "Unrelated chunk entry backoff must remain unchanged");
        }
    }

    @Property(tries = 200)
    void incorporationChunkLoadRespectsDimensionIsolation(
        @ForAll @IntRange(min = -10, max = 10) int dimA,
        @ForAll @IntRange(min = -20, max = 20) int chunkX,
        @ForAll @IntRange(min = -20, max = 20) int chunkZ,
        @ForAll @IntRange(min = 50, max = 200) int delay) throws Exception {

        int dimB = dimA + 1;
        QuantumIncorporationRegistry registry = new QuantumIncorporationRegistry("inc_dim_test");
        Field nextAttemptField = QuantumIncorporationRegistry.Entry.class.getDeclaredField("nextAttempt");
        nextAttemptField.setAccessible(true);

        QuantumIncorporationRegistry.Entry entryA = new QuantumIncorporationRegistry.Entry();
        entryA.position = QuantumControllerRegistry.pack(10, 64, 10);
        entryA.dim = dimA;
        entryA.ax = chunkX << 4;
        entryA.ay = 64;
        entryA.az = chunkZ << 4;
        registry.registerForTest(entryA);
        registry.scheduleForTest(entryA, 500L + delay);

        assertEquals(0, registry.wakeAnchorChunk(dimB, chunkX, chunkZ), "Different dimension must not wake entry");
        assertEquals(500L + delay, nextAttemptField.getLong(entryA));
        assertEquals(500L + delay, registry.peekScheduledTick());

        assertEquals(1, registry.wakeAnchorChunk(dimA, chunkX, chunkZ), "Matching dimension and chunk must wake entry");
        assertEquals(0L, nextAttemptField.getLong(entryA));
        assertEquals(0L, registry.peekScheduledTick());
    }
}
