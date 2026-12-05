// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.TierEU;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;
import gregtech.common.misc.WirelessNetworkManager;
import gregtech.common.tileentities.machines.multi.MTELargeCombustionEngine;
import gregtech.common.tileentities.machines.multi.MTELargeNeutralizationEngine;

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
        settlement(ctx);
        wired = hatch(ctx, -14, 75, 7, owner);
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
        output.setWorkingAmperage(2);
        demand(
            ctx,
            engine.checkStructure(true, ctl) && output.maxAmperesOut() == 2
                && engine.addEnergyOutput(2 * V)
                && engineHatch.getStoredEU() == 2 * V,
            "Native recheck and two-packet allocation preserve the low working setting");
        engineHatch.setStoredEU(0);
        ctx.world()
            .setBlockToAir(lubricantTank.xCoord, lubricantTank.yCoord, lubricantTank.zCoord);
        demand(
            ctx,
            !engine.checkStructure(true, ctl) && output.getWorkingAmperage() == 2,
            "Incomplete structure retains working current");
        lubricantTank = StressMachineFixtures
            .nativeHatch(ctx, actor, engine, 4, 0, 2, ItemList.Hatch_Input_EV.get(1), ForgeDirection.UP);
        output.setWorkingAmperage(64);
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
                && (neutral.mDynamoHatches.contains(hatch(first)) || neutral.getExoticDynamoHatches()
                    .contains(hatch(first)))
                && hatch(first).maxAmperesOut() == 64,
            "Real large neutralization engine admits configured hatch through its combined C element");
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
        hatch(candidate).setWorkingAmperage(64);
        candidate = (BaseMetaTileEntity) TestWorldFixtures.reload(ctx.world(), candidate);
        placed.add(candidate);
        demand(
            ctx,
            hatch(candidate).getWorkingAmperage() == 64 && candidate.getStoredEU() == 250
                && balance(owner).equals(before.add(fullCredit)),
            "Unload and native NBT reload preserve both EU and current without settling");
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
