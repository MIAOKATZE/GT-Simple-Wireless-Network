// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.device;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.ISaveHandler;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.After;
import org.junit.Test;

import com.miaokatze.gtswn.common.covers.GTswn_Cover_DynamoWireless;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_EnergyWireless;
import com.miaokatze.gtswn.common.items.WirelessEnergyTap;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.network.NodeRevealRequestQueue;

import gregtech.api.covers.CoverContext;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;
import gregtech.api.metatileentity.implementations.MTEHatchEnergy;
import gregtech.api.metatileentity.implementations.MTEHatchEnergyDebug;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEWirelessEnergy;
import tectech.thing.metaTileEntity.hatch.MTEHatchWirelessDynamoMulti;
import tectech.thing.metaTileEntity.hatch.MTEHatchWirelessMulti;
import tectech.thing.metaTileEntity.single.MTEDebugPowerGenerator;

/** Real GT hatch lists and cover types in a point-only fixture world; no game startup. */
public class DeviceLinkTargetsTest {

    @After
    public void clearFixtureCoverRegistrations() {
        NodeRevealRequestQueue.clearServerState();
    }

    private static final class CountingMulti extends DeviceMachineIdentityTest.IdentityMulti {

        int nativeListReads;

        @Override
        public List<MTEHatch> getExoticAndNormalEnergyHatchList() {
            nativeListReads++;
            return super.getExoticAndNormalEnergyHatchList();
        }
    }

    @Test
    public void sampledNodeIdentityReusesValidatedDiscoveryAtEveryHatchScale() throws Exception {
        for (int count : new int[] { 1, 64, 1024 }) {
            FixtureWorld world = world();
            CountingMulti multi = new CountingMulti();
            tile(world, multi, 0);
            multi.mMachine = true;
            for (int i = 1; i <= count; i++) {
                MTEHatchEnergy energy = energy();
                tile(world, energy, i).coversAt(ForgeDirection.NORTH, false);
                multi.mEnergyHatches.add(energy);
            }
            MTEHatchDynamo dynamo = dynamo();
            tile(world, dynamo, count + 1).coversAt(ForgeDirection.NORTH, true);
            multi.mDynamoHatches.add(dynamo);
            DeviceLinkTargets.Discovery discovery = DeviceLinkTargets.discover(multi);
            assertEquals(count + 1, discovery.summary.total());
            assertEquals(3, DeviceMachineIdentity.linkNodeType(multi, discovery));
            assertEquals(1, multi.nativeListReads);
            assertEquals(
                DeviceMachineIdentity.linkNodeType(multi),
                DeviceMachineIdentity.linkNodeType(multi, discovery));
            multi.mMachine = false;
            assertEquals(
                DeviceMachineIdentity.linkNodeType(multi),
                DeviceMachineIdentity.linkNodeType(multi, DeviceLinkTargets.discover(multi)));
        }
    }

    @Test
    public void twelveHatchesDeduplicateNormalAndExoticListsWithoutCountingController() throws Exception {
        FixtureWorld world = world();
        DeviceMachineIdentityTest.IdentityMulti multi = new DeviceMachineIdentityTest.IdentityMulti();
        Tile controller = tile(world, multi, 0);
        controller.coversAt(ForgeDirection.NORTH, false);
        multi.mMachine = true;
        for (int i = 1; i <= 9; i++) {
            MTEHatchEnergy hatch = energy();
            Tile tile = tile(world, hatch, i);
            if (i <= 6) tile.coversAt(ForgeDirection.NORTH, false);
            multi.mEnergyHatches.add(hatch);
            multi.getExoticEnergyHatches()
                .add(hatch); // same live instance must count once
        }
        for (int i = 10; i <= 12; i++) {
            MTEHatchDynamo hatch = dynamo();
            Tile tile = tile(world, hatch, i);
            if (i <= 11) tile.coversAt(ForgeDirection.NORTH, true);
            multi.mDynamoHatches.add(hatch);
        }
        DeviceLinkSummary summary = DeviceLinkTargets.discover(multi).summary;
        assertEquals(DeviceLinkSummary.KNOWN, summary.state);
        assertEquals(6, summary.energyConnected);
        assertEquals(9, summary.energyTotal);
        assertEquals(2, summary.dynamoConnected);
        assertEquals(3, summary.dynamoTotal);
        assertEquals(8, summary.connected());
        assertEquals(12, summary.total());
        assertEquals(12, DeviceLinkTargets.discover(multi).targets.size());
        multi.mMachine = false;
        assertEquals(DeviceLinkSummary.UNVERIFIED, DeviceLinkTargets.discover(multi).summary);
    }

    @Test
    public void replacementUnloadAndWrongTypeCannotBecomeAnAttachedTarget() throws Exception {
        FixtureWorld world = world();
        DeviceMachineIdentityTest.IdentityMulti multi = new DeviceMachineIdentityTest.IdentityMulti();
        tile(world, multi, 0);
        multi.mMachine = true;
        MTEHatchEnergy energy = energy();
        Tile hatch = tile(world, energy, 1);
        multi.mEnergyHatches.add(energy);
        hatch.coversAt(ForgeDirection.NORTH, true); // wrong corresponding type
        assertEquals(0, DeviceLinkTargets.discover(multi).summary.connected());
        assertEquals(1, DeviceLinkTargets.discover(multi).summary.total());
        hatch.coversAt(ForgeDirection.NORTH, false);
        hatch.coversAt(ForgeDirection.SOUTH, false); // abnormal multiple faces
        assertEquals(0, DeviceLinkTargets.discover(multi).summary.connected());
        world.tiles.remove(1);
        assertEquals(DeviceLinkSummary.UNVERIFIED, DeviceLinkTargets.discover(multi).summary);
        tile(world, energy(), 1); // another same-type tile is not the registered instance
        assertEquals(DeviceLinkSummary.UNVERIFIED, DeviceLinkTargets.discover(multi).summary);
    }

    @Test
    public void automaticEnergyHatchDoesNotWaitForStructureAndExcludesDynamoControllerAndInput() throws Exception {
        FixtureWorld world = world();
        MTEHatchEnergy energy = energy();
        tile(world, energy, 1);
        assertNotNull(DeviceLinkTargets.placed(energy));
        assertEquals(ForgeDirection.NORTH, DeviceLinkTargets.placed(energy).side);
        MTEHatchDynamo dynamo = dynamo();
        tile(world, dynamo, 2);
        assertNull(DeviceLinkTargets.placed(dynamo));
        DeviceMachineIdentityTest.IdentityMulti controller = new DeviceMachineIdentityTest.IdentityMulti();
        tile(world, controller, 3);
        assertNull(DeviceLinkTargets.placed(controller));
        MTEHatchInput input = new MTEHatchInput("input", 1, new String[0], null);
        tile(world, input, 4);
        assertNull(DeviceLinkTargets.placed(input));
    }

    @Test
    public void automaticAndBatchLinksSkipWirelessAndDebugMachinesButKeepOrdinaryHatches() throws Exception {
        FixtureWorld world = world();
        DeviceMachineIdentityTest.IdentityMulti multi = new DeviceMachineIdentityTest.IdentityMulti();
        tile(world, multi, 0);
        multi.mMachine = true;
        WirelessEnergyTap tap = new WirelessEnergyTap();
        ItemStack stack = new ItemStack(tap);
        int x = 0;
        for (IMetaTileEntity machine : new IMetaTileEntity[] {
            new MTEWirelessEnergy("wireless", (byte) 3, new String[0], null),
            new MTEHatchWirelessMulti("multi", 3, 16, new String[0], null),
            new MTEHatchWirelessDynamoMulti("out", 3, 16, new String[0], null),
            new MTEHatchEnergyDebug("debug", (byte) 14, new String[0], null),
            new MTEDebugPowerGenerator("gen", 1, new String[0], null) }) {
            Tile target = tile(world, machine, ++x);
            assertNull(DeviceLinkTargets.placed(machine));
            boolean dynamo = machine instanceof MTEHatchWirelessDynamoMulti;
            if (machine instanceof MTEHatch hatch) {
                if (dynamo) multi.getExoticDynamoHatches()
                    .add(hatch);
                else multi.getExoticEnergyHatches()
                    .add(hatch);
            }
            assertEquals(
                WirelessEnergyTap.LinkResult.FAILED,
                tap.setLinkState(stack, null, world, target, ForgeDirection.NORTH, dynamo, true));
            assertFalse(target.hasCoverAtSide(ForgeDirection.NORTH));
            assertNull(stack.stackTagCompound);
        }
        MTEHatchEnergy ordinary = energy();
        tile(world, ordinary, ++x);
        multi.mEnergyHatches.add(ordinary);
        DeviceLinkTargets.Discovery found = DeviceLinkTargets.discover(multi);
        assertEquals(1, found.targets.size());
        assertSame(ordinary, found.targets.get(0).machine);
    }

    @Test
    public void desiredStateSkipsCompletedWorkAndRejectsWrongTypeWithoutTogglingOrChangingMode() throws Exception {
        FixtureWorld world = world();
        Tile tile = tile(world, energy(), 1);
        WirelessEnergyTap tap = new WirelessEnergyTap();
        ItemStack stack = new ItemStack(tap);
        stack.stackTagCompound = new NBTTagCompound();
        stack.stackTagCompound.setBoolean("OutputMode", true);
        assertEquals(
            WirelessEnergyTap.LinkResult.SKIPPED,
            tap.setLinkState(stack, null, world, tile, ForgeDirection.NORTH, false, false));
        tile.coversAt(ForgeDirection.NORTH, false);
        Object cover = tile.getCoverAtSide(ForgeDirection.NORTH);
        assertEquals(
            WirelessEnergyTap.LinkResult.SKIPPED,
            tap.setLinkState(stack, null, world, tile, ForgeDirection.NORTH, false, true));
        assertSame(cover, tile.getCoverAtSide(ForgeDirection.NORTH));
        assertEquals(
            WirelessEnergyTap.LinkResult.FAILED,
            tap.setLinkState(stack, null, world, tile, ForgeDirection.NORTH, true, true));
        tile.coversAt(ForgeDirection.SOUTH, false);
        assertEquals(
            WirelessEnergyTap.LinkResult.FAILED,
            tap.setLinkState(stack, null, world, tile, ForgeDirection.NORTH, false, false));
        assertTrue(stack.stackTagCompound.getBoolean("OutputMode"));
        assertFalse(stack.stackTagCompound.hasKey("LastUseTime"));
    }

    @Test
    public void wirelessHatchIsExcludedFromDiscoveryAndBothLinkActionsLeaveTheOriginalCoverInPlace() throws Exception {
        java.lang.reflect.Constructor<WirelessLinkDynamoHatch> constructor = WirelessLinkDynamoHatch.class
            .getDeclaredConstructor(String.class, String[].class, gregtech.api.interfaces.ITexture[][][].class);
        constructor.setAccessible(true);
        WirelessLinkDynamoHatch hatch = constructor.newInstance("wireless", new String[0], null);
        FixtureWorld world = world();
        Tile target = tile(world, hatch, 1);
        target.coversAt(ForgeDirection.NORTH, true);
        Object original = target.getCoverAtSide(ForgeDirection.NORTH);
        DeviceMachineIdentityTest.IdentityMulti multi = new DeviceMachineIdentityTest.IdentityMulti();
        tile(world, multi, 0);
        multi.mMachine = true;
        multi.getExoticDynamoHatches()
            .add(hatch);
        assertNull(DeviceLinkTargets.placed(hatch));
        assertTrue(DeviceLinkTargets.discover(multi).targets.isEmpty());
        assertEquals(0, DeviceMachineIdentity.linkNodeType(multi));
        WirelessEnergyTap tap = new WirelessEnergyTap();
        ItemStack stack = new ItemStack(tap);
        for (boolean dynamo : new boolean[] { false, true }) {
            for (boolean install : new boolean[] { false, true }) {
                assertEquals(
                    WirelessEnergyTap.LinkResult.FAILED,
                    tap.setLinkState(stack, null, world, target, ForgeDirection.NORTH, dynamo, install));
                assertSame(original, target.getCoverAtSide(ForgeDirection.NORTH));
                assertNull(stack.stackTagCompound);
            }
        }
        MTEHatchDynamo other = dynamo();
        tile(world, other, 2);
        multi.mDynamoHatches.add(other);
        assertEquals(1, DeviceLinkTargets.discover(multi).targets.size());
    }

    private static MTEHatchEnergy energy() {
        return new MTEHatchEnergy("energy", 3, new String[0], null);
    }

    private static MTEHatchDynamo dynamo() {
        return new MTEHatchDynamo("dynamo", 3, new String[0], null);
    }

    private static Tile tile(FixtureWorld world, IMetaTileEntity machine, int x) {
        Tile tile = new Tile();
        tile.setWorldObj(world);
        tile.xCoord = x;
        tile.yCoord = 64;
        tile.setMetaTileEntity(machine);
        machine.setBaseMetaTileEntity(tile);
        world.tiles.put(x, tile);
        return tile;
    }

    private static FixtureWorld world() throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        Field field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        FixtureWorld world = (FixtureWorld) unsafe.getMethod("allocateInstance", Class.class)
            .invoke(field.get(null), FixtureWorld.class);
        world.tiles = new HashMap<>();
        return world;
    }

    private static final class Tile extends BaseMetaTileEntity {

        @Override
        public ForgeDirection getFrontFacing() {
            return ForgeDirection.NORTH;
        }

        void coversAt(ForgeDirection face, boolean dynamo) {
            covers[face.ordinal()] = dynamo ? new GTswn_Cover_DynamoWireless(new CoverContext(null, face, this))
                : new GTswn_Cover_EnergyWireless(new CoverContext(null, face, this));
        }
    }

    private static final class FixtureWorld extends World {

        Map<Integer, TileEntity> tiles;

        private FixtureWorld() {
            super((ISaveHandler) null, "fixture", (WorldProvider) null, (WorldSettings) null, (Profiler) null);
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            throw new AssertionError("Chunk load");
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }

        @Override
        public Entity getEntityByID(int id) {
            return null;
        }

        @Override
        public boolean blockExists(int x, int y, int z) {
            return tiles.containsKey(x);
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return tiles.get(x);
        }
    }
}
