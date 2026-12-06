// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_DynamoWireless;
import com.miaokatze.gtswn.common.device.DeviceLinkTargets;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.config.Config;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.MetaTileEntityIDs;
import gregtech.api.enums.TierEU;
import gregtech.api.interfaces.tileentity.IGregTechDeviceInformation;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;
import gregtech.common.misc.WirelessNetworkManager;
import gregtech.common.tileentities.machines.multi.MTELargeCombustionEngine;
import gregtech.common.tileentities.machines.multi.MTELargeNeutralizationEngine;
import tectech.thing.metaTileEntity.multi.MTEActiveTransformer;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;

/** Ordinary GT structures, GT storage calls and periodic callbacks in the owned test dimension. */
final class WirelessLinkDynamoScenario implements TestScenario {

    private static final long V = 2_147_483_640L;
    private static final int DEFAULT_INTERVAL = 1600;
    private final List<BaseMetaTileEntity> placed = new ArrayList<>();
    private final List<BaseMetaTileEntity> receivers = new ArrayList<>();
    private final StressMachineFixtures templates = new StressMachineFixtures();
    private UUID owner, naturalOwner;
    private TestEuScope accounting, naturalAccounting;
    private MTELargeCombustionEngine engine;
    private WirelessDynamoStructureChecks structures;
    private BaseMetaTileEntity engineHatch, period, wired, fuelTank, lubricantTank;
    private int oldInterval, fuelAtStart;
    private float oldUp, oldSecondary;
    private boolean oldWireFire, settingsCaptured, naturalOutput, checkedBefore, checkedAt, shortChecked;
    private long prevTimer;
    private BigInteger periodBaseline;

    @Override
    public String id() {
        return "eu.link_dynamo";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 3500;
    }

    @Override
    public String description() {
        return "Wireless dynamo native structures, real generation, overflow, isolation and settlement";
    }

    @Override
    public void start(TestContext ctx) {
        placed.clear();
        receivers.clear();
        naturalOutput = checkedBefore = checkedAt = shortChecked = false;
        fuelAtStart = 0;
        structures = null;
        accounting = naturalAccounting = null;
        owner = TestWorldFixtures.owner(id() + ctx.runId());
        naturalOwner = TestWorldFixtures.owner(id() + ":engine:" + ctx.runId());
        accounting = new TestEuScope(owner);
        naturalAccounting = new TestEuScope(naturalOwner);
        oldInterval = Config.wirelessLinkDynamoSyncIntervalTicks;
        oldSecondary = Config.secondaryUplinkLossEU;
        oldUp = Config.uplinkLossEU;
        oldWireFire = GregTechAPI.sMachineWireFire;
        settingsCaptured = true;
        Config.wirelessLinkDynamoSyncIntervalTicks = DEFAULT_INTERVAL;
        Config.secondaryUplinkLossEU = .10F;
        Config.uplinkLossEU = .25F;
        checkAssemblerRecipe(ctx, 0);
        checkAssemblerRecipe(ctx, 1);
        buildCombustion(ctx);
        testNeutralizer(ctx);
        testMixedOutputs(ctx);
        workingVoltage(ctx);
        sharedTecTechRating(ctx);
        structures = new WirelessDynamoStructureChecks(ctx, owner, templates);
        structures.run();
        settlement(ctx);
        wired = hatch(ctx, -14, 75, 7, owner);
        hatch(wired).setWorkingSettings(1, 2);
        wired.setStoredEU(2048);
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            BaseMetaTileEntity receiver = machine(
                ctx,
                wired.xCoord + side.offsetX,
                wired.yCoord + side.offsetY,
                wired.zCoord + side.offsetZ,
                ItemList.Hatch_Energy_UV.get(1),
                owner);
            receiver.setFrontFacing(side.getOpposite());
            receivers.add(receiver);
            demand(
                ctx,
                !hatch(wired).isOutputFacing(side) && !wired.outputsEnergyTo(side, false)
                    && !wired.drainEnergyUnits(side, 1, 1),
                "Native GT output/pull refused on " + side);
        }
        demand(
            ctx,
            !hatch(wired).isEnetOutput() && wired.getOutputVoltage() == 0 && wired.getStoredEU() == 2048,
            "External GT base voltage is zero while stored EU stays intact");
        period = hatch(ctx, -24, 77, -8, owner);
        periodBaseline = balance(owner);
        period.setStoredEU(100);
        prevTimer = period.getTimer();
    }

    private static void checkAssemblerRecipe(TestContext ctx, int terminalMode) {
        GTRecipe recipe = RecipeMaps.assemblerRecipes.findRecipeQuery()
            .items(GTSWNItemList.Wireless_Energy_Tap.getWithDamage(1, terminalMode), ItemList.Hatch_Energy_LV.get(1))
            .voltage(TierEU.LV)
            .find();
        demand(
            ctx,
            recipe != null && recipe.mDuration == 600
                && recipe.mEUt == TierEU.RECIPE_LV
                && recipe.mOutputs.length == 1
                && recipe.mOutputs[0].stackSize == 1
                && recipe.mOutputs[0].isItemEqual(GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1)),
            "The registered LV assembler recipe accepts terminal mode " + terminalMode
                + " and produces one hatch in 600 ticks");
    }

    private BaseMetaTileEntity machine(TestContext ctx, int x, int y, int z, ItemStack stack, UUID id) {
        BaseMetaTileEntity tile = TestWorldFixtures.machine(ctx.world(), x, y, z, stack, id);
        placed.add(tile);
        return tile;
    }

    private BaseMetaTileEntity hatch(TestContext ctx, int x, int y, int z, UUID id) {
        return machine(ctx, x, y, z, GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1), id);
    }

    private static WirelessLinkDynamoHatch hatch(BaseMetaTileEntity tile) {
        return (WirelessLinkDynamoHatch) tile.getMetaTileEntity();
    }

    private static BigInteger balance(UUID id) {
        return WirelessNetworkManager.getUserEU(id);
    }

    private static void demand(TestContext ctx, boolean value, String evidence) {
        TestWorldFixtures.require(ctx, value, evidence);
    }

    private void buildCombustion(TestContext ctx) {
        FakePlayer actor = TestWorldFixtures.player(ctx.world(), naturalOwner);
        BaseMetaTileEntity ctl = machine(ctx, 4, 78, 0, templates.template("MTELargeCombustionEngine"), naturalOwner);
        ctl.disableWorking();
        engine = (MTELargeCombustionEngine) ctl.getMetaTileEntity();
        engine.setExtendedFacing(ExtendedFacing.NORTH_NORMAL_NONE);
        engine.construct(ItemList.Tool_DataStick.get(1), false);
        StressMachineFixtures.nativeHatch(
            ctx,
            actor,
            engine,
            1,
            0,
            1,
            templates.template("MTEHatchCreativeMaintenance"),
            ForgeDirection.UP);
        StressMachineFixtures
            .nativeHatch(ctx, actor, engine, 1, 0, 3, ItemList.Hatch_Muffler_UV.get(1), ForgeDirection.UP);
        fuelTank = StressMachineFixtures
            .nativeHatch(ctx, actor, engine, 3, 0, 2, ItemList.Hatch_Input_EV.get(1), ForgeDirection.UP);
        lubricantTank = StressMachineFixtures
            .nativeHatch(ctx, actor, engine, 4, 0, 2, ItemList.Hatch_Input_EV.get(1), ForgeDirection.UP);
        engineHatch = StressMachineFixtures.nativeHatch(
            ctx,
            actor,
            engine,
            7,
            1,
            2,
            GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1),
            ForgeDirection.WEST);
        placed.add(engineHatch);
        WirelessLinkDynamoHatch output = hatch(engineHatch);
        output.setWorkingAmperage(64);
        demand(
            ctx,
            engine.checkStructure(true, ctl) && engine.mDynamoHatches.contains(output)
                && output.getWorkingAmperage() == 64
                && output.maxAmperesOut() == 64
                && output.maxEUOutput() == V,
            "Ordinary G slot forms the actual large combustion engine at retained 64 A/MAX");
        demand(
            ctx,
            DeviceLinkTargets.discover(engine).targets.isEmpty(),
            "The device terminal's actual formed-machine link list excludes this wireless hatch");
        demand(
            ctx,
            engine.addEnergyOutput(5 * V) && engineHatch.getStoredEU() == 5 * V,
            "Five MAX packets accepted by the formed ordinary slot in one controller call");
        engineHatch.setStoredEU(0);
        output.setWorkingSettings(1, 2);
        demand(
            ctx,
            engine.checkStructure(true, ctl) && engine.mDynamoHatches.size() == 1
                && output.maxAmperesOut() == 2
                && output.maxEUOutput() == 32
                && engine.addEnergyOutput(64)
                && engineHatch.getStoredEU() == 64,
            "Real G slot rechecks once; its saved LV and 2 A accept 64 EU/t");
        String[] scanner = engineHatch.getInfoData();
        String expectedRating = IGregTechDeviceInformation.encode("gtswn.link_dynamo.working_rating", "LV", "32", "2");
        String expectedPower = IGregTechDeviceInformation.encode("gt.tileentity.throughput", "64");
        demand(
            ctx,
            java.util.Arrays.equals(scanner, new String[] { expectedRating, expectedPower }),
            "Native GT scanner information for the formed controller hatch: " + java.util.Arrays.toString(scanner));
        ctx.event(
            "scanner_lv_2a",
            IGregTechDeviceInformation.decode(scanner[0]) + " | " + IGregTechDeviceInformation.decode(scanner[1]));
        NBTTagCompound waila = new NBTTagCompound();
        engineHatch.getWailaNBTData(
            actor,
            engineHatch,
            waila,
            ctx.world(),
            engineHatch.xCoord,
            engineHatch.yCoord,
            engineHatch.zCoord);
        demand(
            ctx,
            waila.hasKey("gtswnWorkingVoltageTier", 3) && waila.getInteger("gtswnWorkingVoltageTier") == 1
                && waila.hasKey("amperage", 4)
                && waila.getLong("amperage") == 2,
            "Real GT Waila server payload at LV/2 A: tier=" + waila.getInteger("gtswnWorkingVoltageTier")
                + ", amperage="
                + waila.getLong("amperage"));
        engineHatch.setStoredEU(0);
        ctx.world()
            .setBlockToAir(lubricantTank.xCoord, lubricantTank.yCoord, lubricantTank.zCoord);
        demand(
            ctx,
            !engine.checkStructure(true, ctl) && output.getWorkingVoltageTier() == 1
                && output.getWorkingAmperage() == 2,
            "Incomplete structure retains working voltage and current");
        lubricantTank = StressMachineFixtures
            .nativeHatch(ctx, actor, engine, 4, 0, 2, ItemList.Hatch_Input_EV.get(1), ForgeDirection.UP);
        output.setWorkingSettings(14, 64);
        demand(ctx, engine.checkStructure(true, ctl), "Repaired regular multiblock formed again");
    }

    private void fuelAndStart(TestContext ctx) {
        FluidStack diesel = StressMachineFixtures.dieselTestFuel();
        diesel.amount = 32000;
        FluidStack lubricant = Materials.Lubricant.getFluid(1000);
        fuelAtStart = fuelTank.fill(ForgeDirection.UP, diesel, true);
        int lubricantFilled = lubricantTank.fill(ForgeDirection.UP, lubricant, true);
        demand(
            ctx,
            fuelAtStart == diesel.amount && lubricantFilled == lubricant.amount,
            "Native input hatches filled through their upper faces: diesel=" + diesel.getFluid()
                .getName()
                + " "
                + fuelAtStart
                + "/32000 mB at tick "
                + fuelTank.getTimer()
                + ", lubricant="
                + lubricantFilled
                + "/1000 mB at tick "
                + lubricantTank.getTimer());
        engine.mEfficiency = 10000;
        engine.getBaseMetaTileEntity()
            .enableWorking();
        ctx.event(
            "generator_setup",
            "Real fuel and lubricant, warm initial efficiency 10000; natural production is accounted separately from controlled MAX packets");
    }

    private void testNeutralizer(TestContext ctx) {
        BaseMetaTileEntity ctl = machine(ctx, 16, 87, 8, templates.template("MTELargeNeutralizationEngine"), owner);
        MTELargeNeutralizationEngine neutral = (MTELargeNeutralizationEngine) ctl.getMetaTileEntity();
        ctl.disableWorking();
        neutral.setExtendedFacing(ExtendedFacing.NORTH_NORMAL_NONE);
        neutral.construct(ItemList.Tool_DataStick.get(1), false);
        BaseMetaTileEntity first = hatch(ctx, 18, 87, 8, owner);
        hatch(first).setWorkingAmperage(64);
        machine(ctx, 17, 87, 8, templates.template("MTEHatchCreativeMaintenance"), owner);
        machine(ctx, 15, 87, 8, ItemList.Hatch_Input_EV.get(1), owner);
        machine(ctx, 14, 87, 8, ItemList.Hatch_Input_Bus_EV.get(1), owner);
        demand(
            ctx,
            neutral.checkStructure(true, ctl)
                && (neutral.mDynamoHatches.contains(hatch(first)) ^ neutral.getExoticDynamoHatches()
                    .contains(hatch(first)))
                && hatch(first).maxAmperesOut() == 64,
            "Real large neutralization engine registers the configured hatch in exactly one combined-slot list");
        neutral.clearHatches();
        BaseMetaTileEntity second = hatch(ctx, 12, 77, 16, owner), third = hatch(ctx, 14, 77, 16, owner);
        hatch(first).setWorkingAmperage(Integer.MAX_VALUE);
        for (BaseMetaTileEntity each : new BaseMetaTileEntity[] { first, second, third }) {
            demand(
                ctx,
                neutral.addExoticDynamoToMachineList(each, 0),
                "Native multi-amp registration accepts the hatch");
        }
        long maxPerHatch = V * Integer.MAX_VALUE;
        demand(
            ctx,
            neutral.addEnergyOutputMultipleDynamos(Long.MAX_VALUE, true) && first.getStoredEU() == maxPerHatch
                && second.getStoredEU() == maxPerHatch
                && third.getStoredEU() == Long.MAX_VALUE - maxPerHatch - maxPerHatch,
            "Three default hatches deliver Long.MAX_VALUE in native order with saturated aggregate capacity");
        for (BaseMetaTileEntity each : new BaseMetaTileEntity[] { first, second, third }) each.setStoredEU(0);
        neutral.clearHatches();
        BaseMetaTileEntity regular = machine(ctx, 18, 77, 16, ItemList.Hatch_Dynamo_LV.get(1), owner);
        demand(
            ctx,
            neutral.addDynamoToMachineList(regular, 0) && neutral.addEnergyOutput(32) && regular.getStoredEU() == 32,
            "Ordinary non-wireless LV unit still takes its native packet");
        neutral.clearHatches();
    }

    private void testMixedOutputs(TestContext ctx) {
        BaseMetaTileEntity control = machine(ctx, -18, 145, -14, templates.template("MTELargeCombustionEngine"), owner);
        control.disableWorking();
        MTELargeCombustionEngine generator = (MTELargeCombustionEngine) control.getMetaTileEntity();
        BaseMetaTileEntity first = hatch(ctx, -14, 145, -14, owner);
        BaseMetaTileEntity next = machine(ctx, -10, 145, -14, ItemList.Hatch_Dynamo_IV.get(1), owner);
        demand(
            ctx,
            generator.addDynamoToMachineList(first, 0) && generator.addDynamoToMachineList(next, 0),
            "Native ordinary list holds the wireless MAX hatch ahead of an ordinary IV hatch");
        BigInteger before = balance(owner);
        float priorFee = Config.secondaryUplinkLossEU;
        boolean terrainExplosions = GregTechAPI.sMachineExplosions;
        try {
            Config.secondaryUplinkLossEU = 1F;
            first.setStoredEU(Long.MAX_VALUE - 100);
            demand(
                ctx,
                !first.increaseStoredEnergyUnits(350, false) && first.getStoredEU() == Long.MAX_VALUE - 100,
                "Rejected indivisible 350-EU GT packet leaves all of it with the sender");
            demand(
                ctx,
                generator.addEnergyOutputMultipleDynamos(350, true) && first.getStoredEU() == Long.MAX_VALUE
                    && next.getStoredEU() == 250
                    && balance(owner).equals(before),
                "Source at 100% loss accepted only its final 100 EU and the ordinary IV hatch received the remaining 250");
            demand(
                ctx,
                generator.addEnergyOutputMultipleDynamos(32, true) && next.getStoredEU() == 282
                    && first.getStoredEU() == Long.MAX_VALUE
                    && balance(owner).equals(before),
                "A subsequent controller offer was entirely redirected past the full non-creditable hatch");
            first.setStoredEU(0);
            next.setStoredEU(0);
            GregTechAPI.sMachineExplosions = false;
            demand(
                ctx,
                !generator.addEnergyOutputMultipleDynamos(32, false) && ctx.world()
                    .isAirBlock(control.xCoord, control.yCoord, control.zCoord) && balance(owner).equals(before),
                "Forbidding mixed IV/MAX voltages retained GT's native rejection and controller destruction");
        } finally {
            Config.secondaryUplinkLossEU = priorFee;
            GregTechAPI.sMachineExplosions = terrainExplosions;
        }
    }

    private void workingVoltage(TestContext ctx) {
        BaseMetaTileEntity plain = machine(ctx, -17, 156, -9, templates.template("MTELargeCombustionEngine"), owner);
        plain.disableWorking();
        MTELargeCombustionEngine generator = (MTELargeCombustionEngine) plain.getMetaTileEntity();
        BaseMetaTileEntity unit = hatch(ctx, -14, 156, -9, owner);
        WirelessLinkDynamoHatch wireless = hatch(unit);
        demand(
            ctx,
            wireless.getWorkingVoltageTier() == 14 && wireless.getWorkingAmperage() == Integer.MAX_VALUE,
            "Newly placed hatch starts at MAX and 2147483647 A");
        for (int tier = 0; tier <= 14; tier++) {
            wireless.setWorkingSettings(tier, tier + 1);
            demand(
                ctx,
                wireless.maxEUOutput() == GTValues.V[tier] && wireless.getOutputTier() == tier
                    && wireless.getWorkingAmperage() == tier + 1,
                "Native operating rating at " + GTValues.VN[tier]);
        }
        wireless.setWorkingSettings(1, 2);
        wireless.setWorkingSettings(-1, 4);
        wireless.setWorkingSettings(15, 4);
        wireless.setWorkingSettings(4, 0);
        demand(
            ctx,
            wireless.getWorkingVoltageTier() == 1 && wireless.getWorkingAmperage() == 2,
            "Invalid pairs did not partially change the saved LV/2 A");
        boolean explosions = GregTechAPI.sMachineExplosions;
        try {
            GregTechAPI.sMachineExplosions = false;
            demand(
                ctx,
                generator.addDynamoToMachineList(unit, 0) && generator.addEnergyOutput(64) && unit.getStoredEU() == 64,
                "Single LV/2 A generator accepted exactly 64 EU");
            unit.setStoredEU(0);
            demand(
                ctx,
                !generator.addEnergyOutput(65) && ctx.world()
                    .isAirBlock(plain.xCoord, plain.yCoord, plain.zCoord) && unit.getStoredEU() == 0,
                "65 EU at LV/2 A destroyed the GT controller before energy was credited");
        } finally {
            GregTechAPI.sMachineExplosions = explosions;
        }
        demand(
            ctx,
            ctx.world()
                .isAirBlock(unit.xCoord, unit.yCoord, unit.zCoord),
            "GT overvoltage also destroyed its registered dynamo");
        unit = hatch(ctx, -13, 156, -8, owner);
        wireless = hatch(unit);
        BaseMetaTileEntity tt = machine(ctx, -5, 156, -9, templates.template("MTEActiveTransformer"), owner);
        tt.disableWorking();
        TTMultiblockBase packets = (TTMultiblockBase) tt.getMetaTileEntity();
        BaseMetaTileEntity ordinary = machine(
            ctx,
            -10,
            156,
            -9,
            new ItemStack(GregTechAPI.sBlockMachines, 1, MetaTileEntityIDs.HV4ADynamoHatch.ID),
            owner);
        wireless.setWorkingSettings(1, 1);
        demand(
            ctx,
            packets.addDynamoToMachineList(unit, 0) && packets.addDynamoToMachineList(ordinary, 0),
            "TecTech native multi-dynamo list holds wireless LV/1 A before a native 4 A HV dynamo");
        demand(
            ctx,
            packets.addEnergyOutput_EM(8, 2) && unit.getStoredEU() == 8 && ordinary.getStoredEU() == 8,
            "TecTech split 8 V times 2 A into 8 EU for the wireless hatch and 8 EU for the following HV hatch");
        unit.setStoredEU(0);
        ordinary.setStoredEU(0);
        demand(
            ctx,
            packets.addEnergyOutput_EM(33, 1) && unit.getStoredEU() == 0
                && ordinary.getStoredEU() == 33
                && ctx.world()
                    .getTileEntity(tt.xCoord, tt.yCoord, tt.zCoord) == tt,
            "TecTech 33 V skipped the LV wireless hatch, delivered 33 EU to HV and preserved the original controller");
        ordinary.setStoredEU(0);
        wireless.setWorkingSettings(0, 2_147_483_646);
        ItemStack drop = unit.getDrops()
            .get(0);
        ctx.world()
            .setBlockToAir(unit.xCoord, unit.yCoord, unit.zCoord);
        BaseMetaTileEntity moved = placeDynamoItem(ctx, -8, 156, -9, drop);
        demand(
            ctx,
            hatch(moved).getWorkingVoltageTier() == 0 && hatch(moved).getWorkingAmperage() == 2_147_483_646,
            "Native GT dismantle drop and ItemMachines placement at a new position preserved ULV and MAX minus one A");
        ItemStack oldDrop = GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1);
        oldDrop.setTagCompound(new NBTTagCompound());
        oldDrop.getTagCompound()
            .setInteger("gtswnWorkingAmperage", 64);
        BaseMetaTileEntity legacy = placeDynamoItem(ctx, -6, 156, -10, oldDrop);
        demand(
            ctx,
            hatch(legacy).getWorkingVoltageTier() == 14 && hatch(legacy).getWorkingAmperage() == 64,
            "A legacy physical item with just the original current tag places at MAX/64 A");
        NBTTagCompound oldTile = new NBTTagCompound();
        legacy.writeToNBT(oldTile);
        oldTile.removeTag("gtswnWorkingVoltageTier");
        legacy.readFromNBT(oldTile);
        demand(
            ctx,
            hatch(legacy).getWorkingVoltageTier() == 14 && hatch(legacy).getWorkingAmperage() == 64,
            "Legacy tile NBT without voltage migrates to MAX and retains current");
    }

    private BaseMetaTileEntity placeDynamoItem(TestContext ctx, int x, int y, int z, ItemStack item) {
        TestWorldProbes.addPosition(x, y, z);
        demand(
            ctx,
            ctx.world()
                .isAirBlock(x, y, z)
                && ((ItemBlock) item.getItem()).placeBlockAt(
                    item,
                    TestWorldFixtures.player(ctx.world(), owner),
                    ctx.world(),
                    x,
                    y,
                    z,
                    2,
                    .5F,
                    .5F,
                    .5F,
                    0),
            "Native GT item placement at " + x + "," + y + "," + z);
        BaseMetaTileEntity tile = (BaseMetaTileEntity) ctx.world()
            .getTileEntity(x, y, z);
        placed.add(tile);
        return tile;
    }

    private void sharedTecTechRating(TestContext ctx) {
        BaseMetaTileEntity left = machine(ctx, 4, 136, -6, templates.template("MTEActiveTransformer"), owner);
        BaseMetaTileEntity right = machine(ctx, 6, 136, -6, templates.template("MTEActiveTransformer"), owner);
        MTEActiveTransformer a = (MTEActiveTransformer) left.getMetaTileEntity();
        MTEActiveTransformer b = (MTEActiveTransformer) right.getMetaTileEntity();
        for (MTEActiveTransformer transformer : new MTEActiveTransformer[] { a, b }) {
            transformer.getBaseMetaTileEntity()
                .disableWorking();
            transformer.setExtendedFacing(ExtendedFacing.NORTH_NORMAL_NONE);
            transformer.construct(ItemList.Tool_DataStick.get(1), false);
        }
        machine(ctx, 3, 136, -6, ItemList.Hatch_Energy_HV.get(1), owner);
        machine(ctx, 7, 136, -6, ItemList.Hatch_Energy_HV.get(1), owner);
        WirelessLinkDynamoHatch shared = hatch(hatch(ctx, 5, 136, -6, owner));
        shared.setWorkingSettings(1, 2);
        deriveRating(ctx, a, left, 32, 2, "left");
        deriveRating(ctx, b, right, 32, 2, "right");
        a.setStructureUpdateTime(19);
        b.setStructureUpdateTime(23);
        shared.setWorkingSettings(1, 2);
        demand(
            ctx,
            a.getStructureUpdateTime() == 19 && b.getStructureUpdateTime() == 23,
            "Saving an unchanged pair left both real controller timers alone");
        shared.setWorkingSettings(2, 64);
        demand(
            ctx,
            a.getStructureUpdateTime() == 1 && b.getStructureUpdateTime() == 1,
            "Changing the shared wireless unit scheduled both physically formed TecTech controllers for the next tick");
        readNextRating(ctx, a, left, 128, 64, "left");
        readNextRating(ctx, b, right, 128, 64, "right");
        b.clearHatches();
        a.setStructureUpdateTime(19);
        b.setStructureUpdateTime(23);
        shared.setWorkingSettings(0, 1);
        demand(
            ctx,
            a.getStructureUpdateTime() == 1 && b.getStructureUpdateTime() == 23,
            "A live controller whose native hatch list was detached no longer received updates");
        readNextRating(ctx, a, left, 8, 1, "remaining");
    }

    private static void deriveRating(TestContext ctx, MTEActiveTransformer multi, BaseMetaTileEntity tile, long volts,
        int amps, String side) {
        multi.setStructureUpdateTime(1);
        readNextRating(ctx, multi, tile, volts, amps, side);
    }

    private static void readNextRating(TestContext ctx, MTEActiveTransformer multi, BaseMetaTileEntity tile, long volts,
        int amps, String side) {
        multi.onPostTick(tile, 17);
        NBTTagCompound state = new NBTTagCompound();
        multi.saveNBTData(state);
        long minimum = state.getLong("eMaxGenEUmin"), maximum = state.getLong("eMaxGenEUmax"),
            rated = state.getLong("eGenRating");
        demand(
            ctx,
            multi.mMachine && minimum == volts && maximum == volts && rated == amps,
            "Native TT structure and operating cache " + side
                + ": formed="
                + multi.mMachine
                + " min="
                + minimum
                + " max="
                + maximum
                + " amperes="
                + rated);
    }

    private void settlement(TestContext ctx) {
        BaseMetaTileEntity candidate = hatch(ctx, -20, 75, 2, owner);
        BigInteger before = balance(owner);
        candidate.setStoredEU(Long.MAX_VALUE - 100);
        boolean accepted = candidate.increaseStoredEnergyUnits(350, false);
        BigInteger fullCredit = new BigInteger("8301034833169298226");
        demand(
            ctx,
            accepted && candidate.getStoredEU() == 250 && balance(owner).equals(before.add(fullCredit)),
            "Native 350-EU write credited one full buffer at 10% and retained 250 EU");
        hatch(candidate).setWorkingSettings(0, 64);
        candidate = (BaseMetaTileEntity) TestWorldFixtures.reload(ctx.world(), candidate);
        placed.add(candidate);
        demand(
            ctx,
            hatch(candidate).getWorkingAmperage() == 64 && hatch(candidate).getWorkingVoltageTier() == 0
                && candidate.getStoredEU() == 250
                && balance(owner).equals(before.add(fullCredit)),
            "Unload and native NBT reload preserve EU, explicit ULV zero and 64 A without settling");
        ctx.world()
            .setBlockToAir(candidate.xCoord, candidate.yCoord, candidate.zCoord);
        demand(
            ctx,
            balance(owner).equals(
                before.add(fullCredit)
                    .add(BigInteger.valueOf(225))),
            "Native dismantle settles the reloaded remainder once");
        BaseMetaTileEntity sameTick = hatch(ctx, -19, 75, 2, owner);
        before = balance(owner);
        sameTick.setStoredEU(Long.MAX_VALUE - 100);
        demand(ctx, sameTick.increaseStoredEnergyUnits(350, false), "Accepted same-tick full plus remainder");
        hatch(sameTick).onPreTick(sameTick, DEFAULT_INTERVAL);
        demand(
            ctx,
            sameTick.getStoredEU() == 250 && balance(owner).equals(before.add(fullCredit)),
            "Full event and controlled same-tick periodic callback cannot double-book the full batch");
        ctx.world()
            .setBlockToAir(sameTick.xCoord, sameTick.yCoord, sameTick.zCoord);
        demand(
            ctx,
            balance(owner).equals(
                before.add(fullCredit)
                    .add(BigInteger.valueOf(225))),
            "Breaking the same live tile in that same tick releases its residual and does not recredit its full batch");
        BaseMetaTileEntity failed = hatch(ctx, -21, 75, 2, owner);
        Config.secondaryUplinkLossEU = 1;
        before = balance(owner);
        failed.setStoredEU(Long.MAX_VALUE);
        demand(
            ctx,
            failed.getStoredEU() == Long.MAX_VALUE && balance(owner).equals(before),
            "Zero-credit full buffer retained");
        Config.secondaryUplinkLossEU = .10F;
        failed.setStoredEU(0);
        BaseMetaTileEntity ownerless = hatch(ctx, -22, 75, 2, null);
        ownerless.setOwnerName("");
        ownerless.setStoredEU(Long.MAX_VALUE);
        demand(
            ctx,
            ownerless.getStoredEU() == Long.MAX_VALUE && balance(owner).equals(before),
            "Absent owner retains full upload, without crediting a different owner");
        ownerless.setStoredEU(0);
        BaseMetaTileEntity purple = machine(ctx, -24, 75, 3, ItemList.Hatch_Dynamo_LV.get(1), owner);
        GTswn_Cover_DynamoWireless cover = (GTswn_Cover_DynamoWireless) TestWorldFixtures
            .cover(purple, GTSWNItemList.GTswn_Cover_Dynamo_Wireless);
        cover.configure();
        NBTTagCompound saved = cover.writeToNBT(new NBTTagCompound());
        NBTTagCompound data = saved.getCompoundTag("d");
        data.setLong("storedEU", Long.MAX_VALUE - 1);
        data.setLong("ticksSinceLastUpload", 0);
        saved.setTag("d", data);
        cover.readFromNbt(saved);
        purple.setStoredEU(((MTEHatchDynamo) purple.getMetaTileEntity()).getMinimumStoredEU() + 1);
        cover.doCoverThings((byte) 0, 1);
        demand(
            ctx,
            balance(owner).subtract(before)
                .equals(new BigInteger("6917529027641081855")),
            "Purple node reached full by a real 1-EU transfer and settled immediately at the distinct 25% standard fee");
        purple.detachCover(TestWorldFixtures.COVER_SIDE);
    }

    @Override
    public void tick(TestContext ctx) {
        // The .277 GT base accepts external fluid only after its sixth natural tile tick.
        if (fuelAtStart == 0 && fuelTank.getTimer() > 5 && lubricantTank.getTimer() > 5) fuelAndStart(ctx);
        if (ctx.tick() == 40) {
            structures.verifyRefresh();
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                demand(
                    ctx,
                    !wired.outputsEnergyTo(side, false) && !wired.drainEnergyUnits(side, 1, 1),
                    "Initialized native output/pull still refused on " + side);
            }
            demand(
                ctx,
                wired.getStoredEU() == 2048 && receivers.stream()
                    .allMatch(t -> t.getStoredEU() == 0),
                "Six real adjacent receivers left the source's EU intact over natural tile ticks");
            wired.setStoredEU(0);
        }
        if (fuelAtStart > 0 && !naturalOutput && engineHatch.getStoredEU() > 0) {
            FluidStack left = fuelTank.getTankInfo(ForgeDirection.UP)[0].fluid;
            int remaining = left == null ? 0 : left.amount;
            demand(
                ctx,
                remaining < fuelAtStart && engine.mDynamoHatches.contains(hatch(engineHatch)),
                "Natural large engine generation accompanied by real fuel consumption");
            ctx.event(
                "natural_output",
                "EU=" + engineHatch.getStoredEU() + ", fuelBefore=" + fuelAtStart + ", fuelRemaining=" + remaining);
            naturalOutput = true;
            engine.getBaseMetaTileEntity()
                .disableWorking();
        }
        long timer = period.getTimer();
        if (!checkedBefore && timer == DEFAULT_INTERVAL - 1) {
            demand(
                ctx,
                period.getStoredEU() == 100 && balance(owner).equals(periodBaseline),
                "Tick 1599 still retains the pending 100 EU");
            checkedBefore = true;
        }
        if (!checkedAt && timer == DEFAULT_INTERVAL) {
            demand(
                ctx,
                checkedBefore && prevTimer == DEFAULT_INTERVAL - 1
                    && period.getStoredEU() == 0
                    && balance(owner).equals(periodBaseline.add(BigInteger.valueOf(90))),
                "Tick 1600 credits the owner exactly once");
            checkedAt = true;
            Config.wirelessLinkDynamoSyncIntervalTicks = 7;
            period.setStoredEU(100);
            periodBaseline = balance(owner);
        } else if (checkedAt && !shortChecked && period.getStoredEU() == 0) {
            demand(
                ctx,
                timer <= DEFAULT_INTERVAL + 7 && balance(owner).equals(periodBaseline.add(BigInteger.valueOf(90))),
                "A configured seven-tick cycle is honored by the natural server callback");
            shortChecked = true;
            periodBaseline = balance(owner);
        }
        prevTimer = timer;
        if (timer < DEFAULT_INTERVAL + 16 || !shortChecked || !naturalOutput) return;
        demand(ctx, balance(owner).equals(periodBaseline), "Empty periodic callbacks never duplicate owner credit");
        for (BaseMetaTileEntity receiver : receivers)
            demand(ctx, receiver.getStoredEU() == 0, "Real GT neighbour receives no wired EU");
        wired.setStoredEU(1000);
        BigInteger before = balance(owner);
        GregTechAPI.sMachineWireFire = true;
        wired.doExplosion(8);
        demand(
            ctx,
            balance(owner).equals(before.add(BigInteger.valueOf(900))),
            "Native damage with wire-fire enabled credits the remainder only to wireless");
        for (BaseMetaTileEntity receiver : receivers)
            demand(ctx, receiver.getStoredEU() == 0, "Damage did not release EU to a neighbouring receiver");
        ctx.pass(
            "Native formation, generation, timed/early/removal settlement, exact ledger and six-sided isolation passed");
    }

    @Override
    public void cleanup(TestContext ctx) {
        try {
            if (structures != null) structures.cleanup();
            for (BaseMetaTileEntity tile : placed) {
                if (ctx.world()
                    .getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile && tile.getMetaTileEntity() != null) {
                    tile.disableWorking();
                    tile.setStoredEU(0);
                    ctx.world()
                        .setBlockToAir(tile.xCoord, tile.yCoord, tile.zCoord);
                }
            }
            clear(ctx, -2, 77, -1, 5, 79, 2);
            clear(ctx, 11, 82, 8, 21, 88, 10);
            clear(ctx, 2, 134, -10, 8, 138, -2);
        } finally {
            if (settingsCaptured) {
                Config.wirelessLinkDynamoSyncIntervalTicks = oldInterval;
                Config.secondaryUplinkLossEU = oldSecondary;
                Config.uplinkLossEU = oldUp;
                GregTechAPI.sMachineWireFire = oldWireFire;
                settingsCaptured = false;
            }
            if (naturalAccounting != null) naturalAccounting.close();
            if (accounting != null) accounting.close();
            demand(
                ctx,
                (naturalAccounting == null || naturalAccounting.restored())
                    && (accounting == null || accounting.restored()),
                "Original ledger and team entries, including absent keys, restored for both fixture owners");
        }
    }

    private static void clear(TestContext ctx, int x1, int y1, int z1, int x2, int y2, int z2) {
        for (int x = x1; x <= x2; x++) for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++) {
            if (!ctx.world()
                .isAirBlock(x, y, z))
                ctx.world()
                    .setBlockToAir(x, y, z);
        }
    }
}
