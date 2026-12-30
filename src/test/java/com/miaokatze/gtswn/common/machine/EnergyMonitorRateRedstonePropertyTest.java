// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.UUID;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.MapStorage;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.util.SavedDataUtil;

import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.common.misc.GlobalVariableStorage;
import gregtech.common.misc.spaceprojects.SpaceProjectManager;

class EnergyMonitorRateRedstonePropertyTest {

    @Property
    void redstoneFollowsTheCurrentSample(@ForAll @IntRange(min = 1, max = 2) int anchor, @ForAll boolean below)
        throws Exception {
        FixtureTile tile = new FixtureTile();
        tile.monitor.setAnchorMode(anchor);
        tile.monitor.setRedstoneMode(below ? 2 : 1);
        tile.monitor.setParam1Value(5);
        SpaceProjectManager.spaceTeams.put(tile.owner, tile.owner);
        try {
            // First slope is unavailable, then 0, +10, and finally +5 average versus 0 instantaneous.
            boolean last = below && anchor == 2;
            assertEquals(
                Arrays.asList(false, below, below, !below, !below, last),
                Arrays.asList(
                    tile.step(100, 1000),
                    tile.step(200, 1000),
                    tile.step(299, 2000),
                    tile.step(300, 2000),
                    tile.step(399, 2000),
                    tile.step(400, 2000)));

            // A long gap holds the previous signal for 600 ticks, including while samples accumulate.
            for (int tick = 601; tick < 1201; tick += 100) {
                assertEquals(last, tile.step(tick, 2000), "reload tick " + tick);
            }
            assertEquals(!below, tile.step(1201, 9000));
        } finally {
            GlobalVariableStorage.GlobalEnergy.remove(tile.owner);
            SpaceProjectManager.spaceTeams.remove(tile.owner);
            SavedDataUtil.evict(tile.world);
        }
    }

    private static final class FixtureTile extends BaseMetaTileEntity {

        final UUID owner = UUID.randomUUID();
        final FixtureWorld world;
        final MTEWirelessEnergyMonitor monitor = new MTEWirelessEnergyMonitor("monitor", new String[0]);
        final byte[] signals = new byte[6];

        FixtureTile() throws Exception {
            Class<?> unsafe = Class.forName("sun.misc.Unsafe");
            Field singleton = unsafe.getDeclaredField("theUnsafe");
            singleton.setAccessible(true);
            world = (FixtureWorld) unsafe.getMethod("allocateInstance", Class.class)
                .invoke(singleton.get(null), FixtureWorld.class);
            Field storage = World.class.getDeclaredField("perWorldStorage");
            storage.setAccessible(true);
            storage.set(world, new MapStorage(null));
            setWorldObj(world);
            NBTTagCompound data = new NBTTagCompound();
            data.setString("ownerUUID", owner.toString());
            monitor.loadNBTData(data);
            monitor.setBaseMetaTileEntity(this);
        }

        boolean step(long tick, long energy) {
            world.tick = tick;
            GlobalVariableStorage.GlobalEnergy.put(owner, BigInteger.valueOf(energy));
            monitor.stepServer(this);
            boolean active = monitor.emitsRedstoneSignal();
            for (byte signal : signals) assertEquals(active ? 15 : 0, signal, "output at tick " + tick);
            return active;
        }

        @Override
        public void markDirty() {}

        @Override
        public void setOutputRedstoneSignal(ForgeDirection side, byte strength) {
            signals[side.ordinal()] = strength;
        }
    }

    private static final class FixtureWorld extends WorldServer {

        long tick;

        private FixtureWorld() {
            super(null, null, "monitor", 0, null, null);
        }

        @Override
        public long getTotalWorldTime() {
            return tick;
        }

        @Override
        public Block getBlock(int x, int y, int z) {
            return null;
        }

        @Override
        public void notifyBlocksOfNeighborChange(int x, int y, int z, Block block) {}
    }
}
