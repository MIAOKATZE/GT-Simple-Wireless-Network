// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.jupiter.api.Test;

import com.miaokatze.gtswn.common.covers.WirelessNodeIndexCodec;
import com.miaokatze.gtswn.common.covers.WirelessNodeRegistry;
import com.miaokatze.gtswn.common.util.PackedBlockPosition;

class QuantumHeightTest {

    @Property
    void oldPlayableCoordinatesKeepTheirExactBits(@ForAll @IntRange(min = -30000000, max = 30000000) int x,
        @ForAll @IntRange(min = -2048, max = 2047) int y, @ForAll @IntRange(min = -30000000, max = 30000000) int z) {
        long original = ((long) x << 38) | ((long) (y & 4095) << 26) | (z & 0x3ffffffL);
        assertEquals(original, roundTrip(x, y, z));
    }

    @Property
    void highLocationsRemainDistinctFromNegativeCoordinates(@ForAll @IntRange(min = -1048576, max = 1048575) int x,
        @ForAll @IntRange(min = 2048, max = 4095) int y, @ForAll @IntRange(min = -1048576, max = 1048575) int z) {
        long high = roundTrip(x, y, z);
        assertNotEquals(roundTrip(x, y - 4096, z), high);
        assertTrue((high & 0x3ffffffL) > 30000000);
    }

    private static long roundTrip(int x, int y, int z) {
        long packed = QuantumControllerRegistry.pack(x, y, z);
        assertEquals(x, WirelessNodeIndexCodec.unpackX(packed));
        assertEquals(y, WirelessNodeIndexCodec.unpackY(packed));
        assertEquals(z, WirelessNodeIndexCodec.unpackZ(packed));
        return packed;
    }

    @Test
    void everyLayerHasItsOwnKeyAtCoordinateLimits() {
        for (int z : new int[] { -1500000, -1048576, -1, 0, 1048575, 1500000 }) {
            Set<Long> positions = new HashSet<>();
            for (int y = -2048; y <= 4095; y++) assertTrue(positions.add(roundTrip(-17, y, z)));
        }
        assertThrows(IllegalArgumentException.class, () -> PackedBlockPosition.pack(0, 2048, -1500001));
        assertThrows(IllegalArgumentException.class, () -> PackedBlockPosition.pack(0, 3583, 1500001));
    }

    @Test
    void commonAndClientProxiesLinkWithoutCubicChunks() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        assertThrows(
            ClassNotFoundException.class,
            () -> loader.loadClass("com.cardinalstar.cubicchunks.api.event.CubeEvent"));
        for (String name : Arrays.asList("CommonProxy", "ClientProxy")) {
            assertTrue(
                loader.loadClass("com.miaokatze.gtswn.main." + name)
                    .getDeclaredMethods().length > 0);
        }
    }

    @Test
    void unloadingACubeBeforeAeInvalidationPreservesTheAnchor() throws Exception {
        QuantumControllerPlacementTest.FixtureWorld world = QuantumControllerPlacementTest.world();
        QuantumControllerPlacementTest.Controller tile = QuantumControllerPlacementTest.controller(world, 1);
        world.tiles.clear();
        tile.yCoord = 3583;
        long key = roundTrip(1, tile.yCoord, 0);
        world.tiles.put(key, tile);
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
        assertTrue(registry.quantizeAll(Collections.singleton(key), key));
        String generation = registry.canonicalAnchor(key).generation;
        QuantumTileLifecycle.unloaded(tile);
        QuantumTileLifecycle.removed(tile);
        assertTrue(registry.isStoredCanonical(key, generation));
        QuantumTileLifecycle.loaded(tile);
        assertFalse(QuantumTileLifecycle.isUnloading(tile));
        assertEquals(generation, registry.canonicalAnchor(key).generation);
    }

    @Test
    void controllersAcrossTheSignBoundaryKeepTheirChannelsAndAnchorAfterReload() {
        long bottom = roundTrip(-16, 2047, -17), top = roundTrip(-16, 2048, -17);
        Set<Long> members = new HashSet<>(Arrays.asList(bottom, top));
        QuantumControllerRegistry registered = new QuantumControllerRegistry("test");
        assertTrue(registered.quantizeAll(members, top));
        registered.unload();
        NBTTagCompound saved = new NBTTagCompound();
        registered.writeToNBT(saved);
        QuantumControllerRegistry reloaded = new QuantumControllerRegistry("test");
        reloaded.readFromNBT(saved);
        assertEquals(top, reloaded.canonicalAnchor(bottom).position);
        assertEquals(members, reloaded.registeredStructure(top));
        assertEquals(320, QuantumControllerRegistry.computeTotalChannels(members));
        assertEquals(members, QuantumNetworkStatsCache.onlineConnectedComponent(top, members, p -> true));
        assertEquals(new AnchorKey(117, -16, 2048, -17), reloaded.canonicalKey(new AnchorKey(117, -16, 2047, -17)));
    }

    @Test
    void crossDimensionJournalReplaysOnlyTheHighBindingWithoutAWorld() {
        QuantumMigrationJournal journal = new QuantumMigrationJournal("test");
        AnchorKey original = new AnchorKey(117, 31, 3583, -42), target = new AnchorKey(0, 1, 64, 2);
        AnchorKey negative = new AnchorKey(117, 31, -513, -42);
        Set<Long> source = Collections.singleton(roundTrip(31, 3583, -42));
        journal.append(117, source, target, "old", "new", source);
        NBTTagCompound saved = new NBTTagCompound();
        journal.writeToNBT(saved);
        QuantumMigrationJournal restored = new QuantumMigrationJournal("test");
        restored.readFromNBT(saved);
        assertEquals(target, restored.resolve(original, 0, "old").anchor);
        assertEquals(target, restored.resolve(original, 0).anchor);
        assertEquals(negative, restored.resolve(negative, 0, "old").anchor);
    }

    @Test
    void wirelessRadiusAndChunkIndexesSurviveNbtAndSeparateAliasedLayers() {
        WirelessNodeRegistry registered = new WirelessNodeRegistry("test");
        for (int y : new int[] { -513, 2047, 2048, 3583 }) registered.register(null, -1, y, -17, (byte) 0);
        NBTTagCompound saved = new NBTTagCompound();
        registered.writeToNBT(saved);
        WirelessNodeRegistry restored = new WirelessNodeRegistry("test");
        restored.readFromNBT(saved);
        Map<Long, Byte> slab = restored.snapshotInXRange(-1, -1);
        assertEquals(4, slab.size());
        int inChunk = 0;
        for (Map.Entry<Long, Byte> ignored : restored.readViewInChunkRectangle(-1, -2, -1, -2)) inChunk++;
        assertEquals(4, inChunk);
        Set<Integer> found = new HashSet<>();
        WirelessNodeIndexCodec.selectWithinRadius(slab, roundTrip(-1, 2048, -17), 1, 16, (packed, x, y, z, type) -> {
            found.add(y);
            return WirelessNodeIndexCodec.ProbeResult.VALID;
        });
        assertEquals(new HashSet<>(Arrays.asList(2047, 2048)), found);
    }
}
