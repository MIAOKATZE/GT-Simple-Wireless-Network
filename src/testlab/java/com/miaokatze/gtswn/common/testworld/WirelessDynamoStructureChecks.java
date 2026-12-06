// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldServer;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;

import bartworks.common.tileentities.multis.MTEManualTrafo;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;
import gregtech.api.util.GTUtility;
import gtPlusPlus.core.block.ModBlocks;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTENuclearReactor;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.storage.MTEPowerSubStation;

/** Physical StructureLib layouts in the reserved upper layers of the isolated dynamo world. */
final class WirelessDynamoStructureChecks {

    private static final ChunkCoordinates STATION = new ChunkCoordinates(0, 175, 0);
    private static final ChunkCoordinates REACTOR = new ChunkCoordinates(0, 198, 0);
    private static final ChunkCoordinates TRAFO = new ChunkCoordinates(0, 221, 0);
    private final TestContext ctx;
    private final WorldServer world;
    private final UUID owner;
    private final StressMachineFixtures templates;
    private final List<ChunkCoordinates> reserved = new ArrayList<>();
    private MTEPowerSubStation left, right;
    private WirelessLinkDynamoHatch shared;
    private boolean verifiedRefresh;

    WirelessDynamoStructureChecks(TestContext ctx, UUID owner, StressMachineFixtures templates) {
        this.ctx = ctx;
        this.world = ctx.world();
        this.owner = owner;
        this.templates = templates;
    }

    void run() {
        TestWorldFixtures.requireTestWorld(world);
        reserve(STATION, -2, 6, 3, 0, 4);
        reserve(REACTOR, -3, 3, 3, 0, 6);
        reserve(TRAFO, -2, 2, 2, -1, 3);
        stations();
        transformer(reactor());
    }

    private void stations() {
        ChunkCoordinates other = at(STATION, 4, 0, 0);
        left = controller(STATION, MTEPowerSubStation.class);
        right = controller(other, MTEPowerSubStation.class);
        for (ChunkCoordinates base : new ChunkCoordinates[] { STATION, other }) {
            machine(at(base, -1, 0, 0), ItemList.Hatch_Energy_HV.get(1));
            machine(at(base, 1, 0, 0), ItemList.Hatch_Maintenance.get(1));
        }
        ChunkCoordinates seam = at(STATION, 2, 0, 2);
        machine(seam, ItemList.Hatch_Dynamo_IV.get(1));
        require(!formed(left), "EV-cell substation rejects an ordinary IV dynamo above the cell tier");
        machine(seam, ItemList.Hatch_Dynamo_MV.get(1));
        require(!formed(left), "EV-cell substation rejects an ordinary MV dynamo below its HV floor");
        shared = (WirelessLinkDynamoHatch) machine(seam, wireless()).getMetaTileEntity();
        shared.setWorkingSettings(VoltageIndex.LV, 2);
        require(
            formed(left) && formed(right)
                && left.mAllDynamoHatches.size() == 1
                && right.mAllDynamoHatches.size() == 1
                && left.mAllDynamoHatches.contains(shared)
                && right.mAllDynamoHatches.contains(shared),
            "Two EV-cell substations form around the same real dynamo, with one output registration on each");
        require(
            stationData(left).getLong("mBatteryCapacity") == 18 * MTEPowerSubStation.getCapacityFromCellTier(4)
                && average(left) == (GTValues.V[VoltageIndex.HV] + GTValues.V[VoltageIndex.LV]) / 2,
            "The two layers of EV cells and the saved LV output determine native capacity and running cost");
        left.setEUVar(10000);
        long priorLoss = stationData(left).getLong("mTotalEnergyLost");
        left.onRunningTick(null);
        long tax = stationData(left).getLong("mTotalEnergyLost") - priorLoss;
        require(
            shared.getEUVar() == 64 && left.getEUVar() == 10000 - tax - 64,
            "The native substation paid its own tax and moved exactly one LV/2 A packet");
        shared.setEUVar(0);
        left.setEUVar(0);
        left.setStructureUpdateTime(41);
        right.setStructureUpdateTime(43);
        shared.setWorkingSettings(VoltageIndex.LV, 2);
        require(
            left.getStructureUpdateTime() == 41 && right.getStructureUpdateTime() == 43,
            "Saving the existing pair leaves both formed controllers' recheck times alone");
        shared.setWorkingSettings(VoltageIndex.MV, 3);
        require(
            left.getStructureUpdateTime() == 1 && right.getStructureUpdateTime() == 1,
            "Changing the shared dynamo schedules both native controllers for their next tick");
    }

    void verifyRefresh() {
        if (verifiedRefresh) return;
        long expected = (GTValues.V[VoltageIndex.HV] + GTValues.V[VoltageIndex.MV]) / 2;
        require(
            left.mMachine && right.mMachine && average(left) == expected && average(right) == expected,
            "Both real controllers refreshed their cached running cost after the saved voltage changed");
        ChunkCoordinates missing = at(STATION, 6, 1, 4);
        world.setBlockToAir(missing.posX, missing.posY, missing.posZ);
        require(!formed(right) && left.mMachine, "Opening the second shell removes only its structure");
        left.setStructureUpdateTime(41);
        right.setStructureUpdateTime(43);
        shared.setWorkingSettings(VoltageIndex.ULV, 1);
        require(
            left.getStructureUpdateTime() == 1 && right.getStructureUpdateTime() == 43,
            "After the split the shared hatch schedules only the controller still attached");
        verifiedRefresh = true;
    }

    private ItemStack reactor() {
        MTENuclearReactor reactor = controller(REACTOR, MTENuclearReactor.class);
        for (int a : new int[] { -3, -2, -1 }) machine(at(REACTOR, a, 0, 0), ItemList.Hatch_Dynamo_EV.get(1));
        machine(at(REACTOR, 2, 0, 0), ItemList.Hatch_Maintenance.get(1));
        machine(at(REACTOR, 3, 0, 0), ItemList.Hatch_Input_IV.get(1));
        for (int a = -3; a <= 0; a++) machine(at(REACTOR, a, 0, 6), ItemList.Hatch_Output_IV.get(1));
        for (int a = -1; a <= 0; a++) {
            for (int c = 2; c <= 3; c++) machine(at(REACTOR, a, 3, c), ItemList.Hatch_Muffler_IV.get(1));
        }
        ChunkCoordinates fourth = at(REACTOR, 1, 0, 0);
        require(!formed(reactor) && reactor.mDynamoHatches.size() == 3, "LFTR keeps its four-dynamo requirement");
        machine(fourth, ItemList.Hatch_Dynamo_ZPM.get(1));
        require(!formed(reactor) && reactor.mDynamoHatches.size() == 4, "LFTR rejects an ordinary fourth ZPM dynamo");
        BaseMetaTileEntity output = machine(fourth, wireless());
        WirelessLinkDynamoHatch link = (WirelessLinkDynamoHatch) output.getMetaTileEntity();
        link.setWorkingSettings(VoltageIndex.MV, 7);
        require(
            formed(reactor) && reactor.mDynamoHatches.size() == 4
                && reactor.mDynamoHatches.contains(link)
                && link.maxEUOutput() == 128
                && link.maxAmperesOut() == 7,
            "LFTR accepts the wireless dynamo in its EV through LuV slot and retains its saved MV/7 A");
        ItemStack drop = output.getDrops()
            .get(0);
        block(fourth, ModBlocks.blockCasingsMisc, 12);
        return drop;
    }

    private void transformer(ItemStack drop) {
        MTEManualTrafo trafo = controller(TRAFO, MTEManualTrafo.class);
        machine(at(TRAFO, -1, 0, 0), ItemList.Hatch_Energy_LV.get(1));
        machine(at(TRAFO, 1, 0, 0), ItemList.Hatch_Maintenance.get(1));
        ChunkCoordinates first = at(TRAFO, -1, 2, 0), next = at(TRAFO, 0, 2, 0), last = at(TRAFO, 1, 2, 0);
        WirelessLinkDynamoHatch link = placeDrop(first, drop);
        machine(next, ItemList.Hatch_Dynamo_MV.get(1));
        require(
            formed(trafo) && trafo.mDynamoHatches.get(0) == link
                && trafo.getOutputTier() == VoltageIndex.MV
                && link.getWorkingAmperage() == 7,
            "The LFTR drop keeps its MV/7 A settings in the first transformer output beside an ordinary MV dynamo");
        trafo.getBaseMetaTileEntity()
            .enableWorking();
        require(
            trafo.checkProcessing()
                .wasSuccessful(),
            "One winding accepts the saved LV-to-MV step-up");
        link.setWorkingSettings(VoltageIndex.LV, 7);
        require(
            !trafo.checkProcessing()
                .wasSuccessful(),
            "One winding rejects a zero operating tier difference");
        trafo.getBaseMetaTileEntity()
            .disableWorking();
        machine(last, ItemList.Hatch_Dynamo_HV.get(1));
        require(!formed(trafo), "Two ordinary outputs of different tiers still invalidate the transformer");
        machine(first, ItemList.Hatch_Dynamo_MV.get(1));
        block(next, GregTechAPI.sBlockCasings1, 2);
        WirelessLinkDynamoHatch tail = (WirelessLinkDynamoHatch) machine(last, wireless()).getMetaTileEntity();
        require(
            formed(trafo) && trafo.mDynamoHatches.get(trafo.mDynamoHatches.size() - 1) == tail,
            "An ordinary first output and wireless last output also form");
        block(last, GregTechAPI.sBlockCasings1, 2);
        trafo.mInventory[1] = GTUtility.getIntegratedCircuit(2);
        ChunkCoordinates tap = at(TRAFO, 0, 1, -1);
        WirelessLinkDynamoHatch tapped = (WirelessLinkDynamoHatch) machine(tap, wireless()).getMetaTileEntity();
        require(
            formed(trafo) && trafo.mDynamoHatches.contains(tapped)
                && tapped.getWorkingVoltageTier() == VoltageIndex.MAX,
            "A wireless winding tap matches the single LV-to-MV winding independently of its working MAX voltage");
        machine(tap, ItemList.Hatch_Dynamo_HV.get(1));
        require(!formed(trafo), "An ordinary HV tap fails the same MV winding check");
    }

    private <T extends MTEEnhancedMultiBlockBase<?>> T controller(ChunkCoordinates pos, Class<T> type) {
        BaseMetaTileEntity tile = machine(pos, templates.template(type.getSimpleName()));
        tile.disableWorking();
        T machine = type.cast(tile.getMetaTileEntity());
        machine.setExtendedFacing(ExtendedFacing.NORTH_NORMAL_NONE);
        machine.construct(ItemList.Tool_DataStick.get(1), false);
        return machine;
    }

    private BaseMetaTileEntity machine(ChunkCoordinates pos, ItemStack stack) {
        return TestWorldFixtures.machine(world, pos.posX, pos.posY, pos.posZ, stack, owner);
    }

    private WirelessLinkDynamoHatch placeDrop(ChunkCoordinates pos, ItemStack stack) {
        world.setBlockToAir(pos.posX, pos.posY, pos.posZ);
        require(
            ((ItemBlock) stack.getItem()).placeBlockAt(
                stack,
                TestWorldFixtures.player(world, owner),
                world,
                pos.posX,
                pos.posY,
                pos.posZ,
                1,
                .5f,
                .5f,
                .5f,
                0),
            "The native item placed the dropped dynamo inside the next machine");
        return (WirelessLinkDynamoHatch) ((BaseMetaTileEntity) world.getTileEntity(pos.posX, pos.posY, pos.posZ))
            .getMetaTileEntity();
    }

    private void block(ChunkCoordinates pos, Block block, int meta) {
        TestWorldFixtures.place(world, pos.posX, pos.posY, pos.posZ, block, meta);
    }

    private static ItemStack wireless() {
        return GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1);
    }

    private static boolean formed(MTEEnhancedMultiBlockBase<?> controller) {
        return controller.checkStructure(true, controller.getBaseMetaTileEntity());
    }

    private static NBTTagCompound stationData(MTEPowerSubStation station) {
        NBTTagCompound tag = new NBTTagCompound();
        station.saveNBTData(tag);
        return tag;
    }

    private static long average(MTEPowerSubStation station) {
        return stationData(station).getLong("mAverageEuUsage");
    }

    private static ChunkCoordinates at(ChunkCoordinates origin, int a, int height, int c) {
        int[] offset = new int[3];
        ExtendedFacing.NORTH_NORMAL_NONE.getWorldOffset(new int[] { a, -height, c }, offset);
        return new ChunkCoordinates(origin.posX + offset[0], origin.posY + offset[1], origin.posZ + offset[2]);
    }

    private void reserve(ChunkCoordinates origin, int minA, int maxA, int maxHeight, int minC, int maxC) {
        for (int a = minA; a <= maxA; a++)
            for (int height = 0; height <= maxHeight; height++) for (int c = minC; c <= maxC; c++) {
                ChunkCoordinates pos = at(origin, a, height, c);
                if (!world.isAirBlock(pos.posX, pos.posY, pos.posZ))
                    throw new IllegalStateException("Occupied dynamo structure fixture at " + pos);
                reserved.add(pos);
            }
    }

    private void require(boolean condition, String evidence) {
        TestWorldFixtures.require(ctx, condition, evidence);
    }

    void cleanup() {
        for (ChunkCoordinates pos : reserved) {
            if (!world.isAirBlock(pos.posX, pos.posY, pos.posZ)) world.setBlockToAir(pos.posX, pos.posY, pos.posZ);
        }
    }
}
