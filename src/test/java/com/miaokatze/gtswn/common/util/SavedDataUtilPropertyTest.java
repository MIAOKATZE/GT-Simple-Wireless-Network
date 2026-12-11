// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import net.jqwik.api.constraints.StringLength;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.storage.MapStorage;

/** Property tests locking SavedDataUtil per-World caching, isolation, and eviction invariants. */
public class SavedDataUtilPropertyTest {

    private static final class StubData extends WorldSavedData {

        StubData(String name) {
            super(name);
        }

        @Override
        public void readFromNBT(NBTTagCompound nbt) {}

        @Override
        public void writeToNBT(NBTTagCompound nbt) {}
    }

    private static final class CountingMapStorage extends MapStorage {

        final Map<String, WorldSavedData> backing = new HashMap<>();
        final AtomicInteger loadCalls = new AtomicInteger();

        CountingMapStorage() {
            super(null);
        }

        @Override
        public WorldSavedData loadData(Class clazz, String identifier) {
            loadCalls.incrementAndGet();
            WorldSavedData data = backing.get(identifier);
            return clazz.isInstance(data) ? data : null;
        }

        @Override
        public void setData(String identifier, WorldSavedData data) {
            backing.put(identifier, data);
        }
    }

    private static void setPerWorldStorage(World world, MapStorage storage) {
        try {
            Field f = World.class.getDeclaredField("perWorldStorage");
            f.setAccessible(true);
            f.set(world, storage);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static final class StubWorld extends World {

        StubWorld() {
            super(
                null,
                null,
                (net.minecraft.world.WorldProvider) null,
                (net.minecraft.world.WorldSettings) null,
                null);
        }

        @Override
        protected net.minecraft.world.chunk.IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }

        @Override
        public net.minecraft.entity.Entity getEntityByID(int id) {
            return null;
        }
    }

    private static World syntheticWorld(MapStorage storage) {
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field singleton = unsafeClass.getDeclaredField("theUnsafe");
            singleton.setAccessible(true);
            World world = (World) unsafeClass.getMethod("allocateInstance", Class.class)
                .invoke(singleton.get(null), StubWorld.class);
            setPerWorldStorage(world, storage);
            return world;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Property(tries = 60)
    void repeatedLoadsOnSameWorldHitCacheAndNeverCallStorageAgain(
        @ForAll @StringLength(min = 1, max = 16) String dataName,
        @ForAll @IntRange(min = 2, max = 10) int repetitions) {
        SavedDataUtil.clearAll();
        try {
            CountingMapStorage storage = new CountingMapStorage();
            World world = syntheticWorld(storage);
            AtomicInteger factoryCalls = new AtomicInteger();
            StubData first = SavedDataUtil.loadOrCreate(world, dataName, StubData.class, name -> {
                factoryCalls.incrementAndGet();
                return new StubData(name);
            });
            for (int i = 1; i < repetitions; i++) {
                StubData next = SavedDataUtil.loadOrCreate(world, dataName, StubData.class, name -> {
                    factoryCalls.incrementAndGet();
                    return new StubData(name);
                });
                assertSame(first, next);
            }
            assertEquals(1, storage.loadCalls.get());
            assertEquals(1, factoryCalls.get());
            assertEquals(1, SavedDataUtil.cachedWorldCount());
        } finally {
            SavedDataUtil.clearAll();
        }
    }

    @Property(tries = 60)
    void distinctWorldsNeverShareCachedInstancesAndEvictionForcesReload(
        @ForAll @Size(min = 1, max = 6) List<@StringLength(min = 1, max = 12) String> names) {
        SavedDataUtil.clearAll();
        try {
            CountingMapStorage storageA = new CountingMapStorage();
            CountingMapStorage storageB = new CountingMapStorage();
            World worldA = syntheticWorld(storageA);
            World worldB = syntheticWorld(storageB);
            for (String name : names) {
                StubData a = SavedDataUtil.loadOrCreate(worldA, name, StubData.class, StubData::new);
                StubData b = SavedDataUtil.loadOrCreate(worldB, name, StubData.class, StubData::new);
                assertNotSame(a, b);
            }
            int loadsBeforeEvict = storageA.loadCalls.get();
            SavedDataUtil.evict(worldA);
            assertEquals(1, SavedDataUtil.cachedWorldCount());
            String probe = names.get(0);
            StubData reloaded = SavedDataUtil.loadOrCreate(worldA, probe, StubData.class, StubData::new);
            assertEquals(loadsBeforeEvict + 1, storageA.loadCalls.get());
            assertSame(storageA.backing.get(probe), reloaded);

            // Replacing perWorldStorage on the same World instance must invalidate the old cache entry.
            CountingMapStorage replaced = new CountingMapStorage();
            setPerWorldStorage(worldA, replaced);
            StubData fresh = SavedDataUtil.loadOrCreate(worldA, probe, StubData.class, StubData::new);
            assertNotSame(reloaded, fresh);
            assertEquals(1, replaced.loadCalls.get());

            SavedDataUtil.clearAll();
            assertEquals(0, SavedDataUtil.cachedWorldCount());
        } finally {
            SavedDataUtil.clearAll();
        }
    }
}
