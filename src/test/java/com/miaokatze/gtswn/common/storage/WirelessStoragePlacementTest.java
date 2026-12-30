// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.storage;

import static org.junit.Assert.assertEquals;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.chunk.IChunkProvider;

import org.junit.Test;

public class WirelessStoragePlacementTest {

    @Test
    public void forgeCommitsTheFirstNativeCallbackOnlyAfterTheListenersAccept() throws Exception {
        PlacementWorld world = world();
        AtomicInteger payments = new AtomicInteger();
        WirelessStoragePlacement attempt = WirelessStoragePlacement.begin(world);
        world.captureBlockSnapshots = true;
        WirelessStoragePlacement.afterNativePlacement(world.tile, payments::incrementAndGet);
        WirelessStoragePlacement.afterNativePlacement(world.tile, () -> payments.addAndGet(10));
        world.captureBlockSnapshots = false;
        assertEquals(0, payments.get());
        attempt.finish(true);
        assertEquals(1, payments.get());
    }

    @Test
    public void aReplacedOrCanceledBlockCannotDebitEvenIfItsCoordinateIsImmediatelyReused() throws Exception {
        PlacementWorld world = world();
        AtomicInteger payments = new AtomicInteger();
        WirelessStoragePlacement canceled = WirelessStoragePlacement.begin(world);
        world.captureBlockSnapshots = true;
        WirelessStoragePlacement.afterNativePlacement(world.tile, payments::incrementAndGet);
        world.captureBlockSnapshots = false;
        canceled.finish(false);
        WirelessStoragePlacement replaced = WirelessStoragePlacement.begin(world);
        world.captureBlockSnapshots = true;
        WirelessStoragePlacement.afterNativePlacement(world.tile, payments::incrementAndGet);
        world.captureBlockSnapshots = false;
        world.installTile();
        WirelessStoragePlacement.afterNativePlacement(world.tile, payments::incrementAndGet);
        replaced.finish(true);
        assertEquals(0, payments.get());
        // A subsequent direct placement uses the new tile, with no leaked Forge callback.
        WirelessStoragePlacement.afterNativePlacement(world.tile, payments::incrementAndGet);
        assertEquals(1, payments.get());
    }

    private static PlacementWorld world() throws Exception {
        // The normal World constructor loads a save. This fixture only supplies lookup at one position.
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        Field field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        PlacementWorld world = (PlacementWorld) unsafe.getMethod("allocateInstance", Class.class)
            .invoke(field.get(null), PlacementWorld.class);
        world.installTile();
        return world;
    }

    private static final class PlacementWorld extends World {

        private TileEntity tile;

        private PlacementWorld() {
            super(null, "wireless-placement", (WorldProvider) null, null, null);
        }

        private void installTile() {
            tile = new TileEntity();
            tile.setWorldObj(this);
        }

        @Override
        public boolean blockExists(int x, int y, int z) {
            return true;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return tile;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }

        @Override
        public Entity getEntityByID(int id) {
            return null;
        }
    }
}
