// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.require;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageFixtures.*;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.config.Config;

import appeng.api.config.AccessRestriction;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.PowerUnits;
import appeng.api.implementations.items.IAEItemPowerStorage;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.tile.networking.TileEnergyCell;
import cofh.api.energy.IEnergyContainerItem;
import crazypants.enderio.machine.IoMode;
import crazypants.enderio.machine.capbank.TileCapBank;
import gregtech.api.GregTechAPI;
import gregtech.common.misc.spaceprojects.SpaceProjectManager;

/** Natural server ticks with separately owned, funded devices and the real GT/AE2/Ender IO inventories. */
final class WirelessStorageScenario implements TestScenario {

    private static final int[] SHORT = { 7, 11, 17, 23 };
    private static final BigInteger RESERVE = BigInteger.valueOf(100_000_000L);
    private final List<TestEuScope> accounts = new ArrayList<>();
    private final TileEntity[] devices = new TileEntity[TYPES.length], shortDevices = new TileEntity[TYPES.length];
    private final UUID[] owners = new UUID[TYPES.length], shortOwners = new UUID[TYPES.length];
    private final long[] missing = { 200, 360, 360, 200 };
    private final BigInteger[] shortCosts = new BigInteger[TYPES.length];
    private final TileCapBank[][] groups = new TileCapBank[6][2];
    private final TileCapBank[] remainder = new TileCapBank[3];
    private final List<TileCapBank> large = new ArrayList<>();
    private final int[] savedIntervals = new int[TYPES.length];
    private boolean captured;
    private float savedLoss;
    private double savedRatioAE;
    private int savedRatioRF;
    private UUID groupOwner, teammate, largeOwner;
    private final TileEntity[] unbound = new TileEntity[TYPES.length];
    private final UUID[] replacementOwners = new UUID[TYPES.length];
    private WirelessStoragePlacementCheck placement;
    private ItemStack itemLoad;
    private TileCapBank rfLoad;
    private long shortStart;

    @Override
    public String id() {
        return "storage.wireless_native";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 850;
    }

    private UUID account(TestContext ctx, String label) {
        UUID owner = TestWorldFixtures.owner(ctx.runId() + ":" + label);
        accounts.add(new TestEuScope(owner));
        fund(owner, BigInteger.ZERO);
        return owner;
    }

    static void intervals(int[] periods) {
        Config.wirelessLinkEnergyCellSyncIntervalTicks = periods[0];
        Config.wirelessLinkCapacitorBankSyncIntervalTicks = periods[1];
        Config.wirelessLinkVibrantCapacitorBankSyncIntervalTicks = periods[2];
        Config.wirelessLinkDenseEnergyCellSyncIntervalTicks = periods[3];
    }

    @Override
    public void start(TestContext ctx) {
        accounts.clear();
        large.clear();
        shortStart = -1;
        groupOwner = teammate = largeOwner = null;
        savedIntervals[0] = Config.wirelessLinkEnergyCellSyncIntervalTicks;
        savedIntervals[1] = Config.wirelessLinkCapacitorBankSyncIntervalTicks;
        savedIntervals[2] = Config.wirelessLinkVibrantCapacitorBankSyncIntervalTicks;
        savedIntervals[3] = Config.wirelessLinkDenseEnergyCellSyncIntervalTicks;
        savedLoss = Config.secondaryDownlinkLossEU;
        savedRatioAE = PowerUnits.EU.conversionRatio;
        savedRatioRF = GregTechAPI.mEUtoRF;
        captured = true;
        require(
            ctx,
            java.util.Arrays.stream(savedIntervals)
                .allMatch(period -> period == 500),
            "Registered Linux server loaded all four 500-tick defaults");
        Config.secondaryDownlinkLossEU = .10f;
        WirelessStorageRecipes.test(ctx);
        for (int i = 0; i < TYPES.length; i++) {
            int type = TYPES[i];
            owners[i] = account(ctx, "default-" + type);
            shortOwners[i] = account(ctx, "short-" + type);
            devices[i] = place(
                ctx,
                -20 + i * 4,
                Y,
                22,
                wireless(type),
                TestWorldFixtures.player(ctx.world(), owners[i]));
        }
        for (int i = 0; i < TYPES.length; i++) {
            ItemStack identity = wireless(TYPES[i]);
            TestWorldFixtures.place(
                ctx.world(),
                -24 + 4 * i,
                Y,
                18,
                net.minecraft.block.Block.getBlockFromItem(identity.getItem()),
                identity.getItemDamage());
            unbound[i] = ctx.world()
                .getTileEntity(-24 + 4 * i, Y, 18);
        }
        groupOwner = account(ctx, "membership");
        teammate = account(ctx, "same-team-other-placer");
        SpaceProjectManager.putInTeam(teammate, groupOwner);
        FakePlayer first = TestWorldFixtures.player(ctx.world(), groupOwner),
            second = TestWorldFixtures.player(ctx.world(), teammate);
        for (int i = 0; i < groups.length; i++) {
            boolean reverse = (i & 1) != 0;
            int x = -21 + i * 4;
            ItemStack other = i < 2 ? original(2, 0) : wireless(i < 4 ? 3 : 2);
            FakePlayer otherActor = i < 4 ? first : second;
            groups[i][reverse ? 1 : 0] = bank(
                ctx,
                x + (reverse ? 1 : 0),
                76,
                21,
                reverse ? other : wireless(2),
                reverse ? otherActor : first);
            groups[i][reverse ? 0 : 1] = bank(
                ctx,
                x + (reverse ? 0 : 1),
                76,
                21,
                reverse ? wireless(2) : other,
                reverse ? first : otherActor);
        }
        for (int i = 0; i < 3; i++) {
            int charge = i == 1 ? 24_999_999 : 25_000_000;
            ItemStack charged = WirelessStorageRecipes
                .find(WirelessStorageRecipes.terminal(0, 1), original(3, charge)).mOutputs[0].copy();
            remainder[i] = bank(ctx, 15 + i, 76, 15, charged, first);
        }
        largeOwner = account(ctx, "86-empty");
        FakePlayer largePlayer = TestWorldFixtures.player(ctx.world(), largeOwner);
        for (int i = 0; i < 86; i++)
            large.add(bank(ctx, 2 + i % 6, 76 + i / 30, -12 + (i / 6) % 5, wireless(3), largePlayer));
        placement = new WirelessStoragePlacementCheck(ctx, account(ctx, "placement"));
        placement.start();
    }

    private static TileCapBank bank(TestContext ctx, int x, int y, int z, ItemStack stack, FakePlayer actor) {
        return (TileCapBank) place(ctx, x, y, z, stack, actor);
    }

    private void groups(TestContext ctx) {
        require(
            ctx,
            SpaceProjectManager.getLeader(teammate)
                .equals(groupOwner),
            "Other placer has the same real GT team leader");
        for (int i = 0; i < groups.length; i++) {
            TileCapBank left = groups[i][0], right = groups[i][1];
            require(
                ctx,
                left.getNetwork() != null && right.getNetwork() != null
                    && left.getNetwork() != right.getNetwork()
                    && !left.canConnectTo(right)
                    && !right.canConnectTo(left),
                "Different networks in both placement orders for original/tier/teammate pair " + i);
        }
        require(
            ctx,
            joinedTotal() == 74_999_999 && localTotal() == 74_999_999
                && remainder[0].getNetwork()
                    .getMembers()
                    .size() == 3,
            "Native 3-bank group straddles x=15/16 and retains its 74,999,999 RF");
        TileCapBank removed = remainder[1];
        require(ctx, removed.getEnergyStored() > 0, "Middle member has its own native energy share");
        ItemStack middle = WirelessStorageReload.drop(ctx, removed);
        require(
            ctx,
            itemEnergy(middle) == removed.getEnergyStored(),
            "Safe native bank drop carries that member's exact amount");
        ctx.world()
            .setBlockToAir(removed.xCoord, removed.yCoord, removed.zCoord);
        require(
            ctx,
            remainder[0].getEnergyStored() + itemEnergy(middle) + remainder[2].getEnergyStored() == 74_999_999,
            "Separating the middle member preserves every RF across the two chunk columns");
        remainder[1] = bank(ctx, 16, 76, 15, middle, TestWorldFixtures.player(ctx.world(), groupOwner));
        require(
            ctx,
            large.get(0)
                .getNetwork()
                .getMembers()
                .size() == 86 && capacity(large.get(0)) == 2_150_000_000L,
            "86 actual native vibrant banks formed with 2,150,000,000 RF of empty shared capacity");
    }

    private long joinedTotal() {
        return remainder[0].getEnergyStoredL();
    }

    private long localTotal() {
        return (long) remainder[0].getEnergyStored() + remainder[1].getEnergyStored() + remainder[2].getEnergyStored();
    }

    @Override
    public void tick(TestContext ctx) {
        long time = ctx.tick();
        if (time == 8) {
            checkInput(ctx);
            groups(ctx);
            for (int i = 0; i < TYPES.length; i++) {
                require(
                    ctx,
                    energy(devices[i]) == 0 && balance(owners[i]).signum() == 0,
                    "Unfunded placement preserved the empty device and owner balance, type=" + TYPES[i]);
                fund(owners[i], RESERVE);
            }
            require(
                ctx,
                energy(large.get(0)) == 0 && balance(largeOwner).signum() == 0,
                "The unfunded 86-bank placement did not credit RF or debit EU");
            fund(largeOwner, cost(3, 2_150_000_000L).add(RESERVE));
        }
        if (time == 499 || time == 500) {
            boolean due = time == 500;
            for (int i = 0; i < TYPES.length; i++) {
                long cap = capacity(devices[i]), stored = energy(devices[i]);
                if (TYPES[i] == 1) require(
                    ctx,
                    cap == 16_000_000L && cost(1, cap).equals(BigInteger.valueOf(8_800_000L)),
                    "Dense AE cell on the registered pack stores 16,000,000 AE and costs 8,800,000 EU from empty at 10%");
                BigInteger expected = due ? RESERVE.subtract(cost(TYPES[i], cap)) : RESERVE;
                require(
                    ctx,
                    cap > 0 && stored == (due ? cap : 0) && expected.equals(balance(owners[i])),
                    "Natural tick " + time
                        + " type="
                        + TYPES[i]
                        + " stored="
                        + stored
                        + "/"
                        + cap
                        + " balance="
                        + balance(owners[i])
                        + " expected="
                        + expected);
            }
            long energy = large.get(0)
                .getEnergyStoredL();
            require(
                ctx,
                energy == (due ? 2_150_000_000L : 0L)
                    && balance(largeOwner).equals(due ? RESERVE : cost(3, 2_150_000_000L).add(RESERVE)),
                "Natural tick " + time
                    + ": entire 86-bank group holds "
                    + energy
                    + " RF, owner balance="
                    + balance(largeOwner));
            for (TileEntity empty : unbound)
                require(ctx, energy(empty) == 0, "Unbound isolated tile remained empty at tick " + time);
        }
        if (time == 501) {
            long distributed = 0;
            for (TileCapBank tile : large) distributed += tile.getEnergyStored();
            require(
                ctx,
                distributed == 2_150_000_000L && joinedTotal() == 74_999_999 && localTotal() == 74_999_999,
                "Native member writeback conserves the long-valued 86-bank group and the reconnected three-bank remainder");
            output(ctx);
            beginShort(ctx);
        }
        if (shortStart >= 0) shortTick(ctx, time - shortStart);
    }

    private void checkInput(TestContext ctx) {
        for (int index : new int[] { 0, 3 }) checkAeInput(ctx, index);
        for (int i = 1; i < 3; i++) checkRfInput(ctx, i);
    }

    private void checkAeInput(TestContext ctx, int index) {
        TileEnergyCell ae = (TileEnergyCell) devices[index];
        require(
            ctx,
            ae.getPowerFlow() == AccessRestriction.READ && ae.injectAEPower(19, Actionable.SIMULATE) == 19
                && ae.injectAEPower(19, Actionable.MODULATE) == 19
                && energy(ae) == 0,
            "AE grid permission plus direct simulated/real injection leave the cell at zero");
        ItemStack cell = wireless(TYPES[index]), ordinaryCell = original(TYPES[index], 0);
        require(
            ctx,
            ((IAEItemPowerStorage) cell.getItem()).injectAEPower(cell, 23) == 23 && itemEnergy(cell) == 0
                && ((IAEItemPowerStorage) ordinaryCell.getItem()).injectAEPower(ordinaryCell, 23) == 0
                && itemEnergy(ordinaryCell) == 23,
            "AE charger item API rejects the wireless item; the ordinary AE item accepts the same charge");
    }

    private void checkRfInput(TestContext ctx, int i) {
        TileCapBank bank = (TileCapBank) devices[i];
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) require(
            ctx,
            bank.receiveEnergy(side, 37, true) == 0 && bank.receiveEnergy(side, 37, false) == 0
                && !bank.isInputEnabled(side)
                && bank.getMaxEnergyRecieved(side) == 0,
            "RF simulated and real insertion and conduit receiver query reject " + side + ", type=" + TYPES[i]);
        bank.addEnergy(41);
        require(ctx, energy(bank) == 0, "Positive conduit balancing cannot inject RF");
        ItemStack item = wireless(TYPES[i]), ordinary = original(TYPES[i], 0);
        IEnergyContainerItem api = (IEnergyContainerItem) item.getItem();
        require(
            ctx,
            api.receiveEnergy(item, 37, true) == 0 && api.receiveEnergy(item, 37, false) == 0
                && itemEnergy(item) == 0
                && ((IEnergyContainerItem) ordinary.getItem()).receiveEnergy(ordinary, 37, false) == 37,
            "RF item charger denies both modes on wireless item and charges its ordinary control");
    }

    private void output(TestContext ctx) {
        for (int i : new int[] { 0, 3 }) checkAeOutput(ctx, (TileEnergyCell) devices[i]);
        connectRfLoads(ctx);
    }

    private void checkAeOutput(TestContext ctx, TileEnergyCell cell) {
        IEnergyGrid grid = cell.getProxy()
            .getNode()
            .getGrid()
            .getCache(IEnergyGrid.class);
        double drained = grid.extractAEPower(99, Actionable.MODULATE, PowerMultiplier.ONE);
        require(
            ctx,
            drained == 99 && cell.getAECurrentPower() < cell.getAEMaxPower(),
            "Real ME energy cache can withdraw power from the previously empty isolated cell: " + drained + " AE");
    }

    private void connectRfLoads(TestContext ctx) {
        TileCapBank source = (TileCapBank) devices[1];
        itemLoad = original(2, 0);
        source.setInventorySlotContents(3, itemLoad);
        rfLoad = bank(
            ctx,
            source.xCoord + 1,
            source.yCoord,
            source.zCoord,
            original(2, 0),
            TestWorldFixtures.player(ctx.world(), groupOwner));
        rfLoad.setIoMode(ForgeDirection.WEST, IoMode.PULL);
        source.setIoMode(ForgeDirection.EAST, IoMode.PUSH);
        ((TileCapBank) devices[2]).addEnergy(-57);
        require(ctx, capacity(devices[2]) - energy(devices[2]) == 57, "Native conduit withdrawal keeps working");
    }

    private void beginShort(TestContext ctx) {
        intervals(SHORT);
        Config.secondaryDownlinkLossEU = .25f;
        GregTechAPI.mEUtoRF = 425;
        PowerUnits.EU.conversionRatio = 2.5 * PowerUnits.AE.conversionRatio;
        shortStart = ctx.tick();
        for (int i = 0; i < TYPES.length; i++) {
            int type = TYPES[i];
            ItemStack item = WirelessStorageRecipes.find(
                WirelessStorageRecipes.terminal(1, 1),
                original(type, (int) (capacity(devices[i]) - missing[i]))).mOutputs[0].copy();
            shortCosts[i] = cost(type, missing[i]);
            fund(shortOwners[i], shortCosts[i].subtract(BigInteger.ONE));
            shortDevices[i] = place(ctx, 2 + 4 * i, Y, 22, item, TestWorldFixtures.player(ctx.world(), shortOwners[i]));
            require(
                ctx,
                capacity(shortDevices[i]) - energy(shortDevices[i]) == missing[i],
                "A new placer inherits only the crafted " + type + " item's stored energy");
        }
    }

    private void shortTick(TestContext ctx, long age) {
        for (int i = 0; i < TYPES.length; i++) {
            int period = SHORT[i];
            BigInteger price = shortCosts[i];
            TileEntity tile = shortDevices[i];
            long gap = capacity(tile) - energy(tile);
            if (age == period - 1 || age == period) {
                require(
                    ctx,
                    gap == missing[i] && balance(shortOwners[i]).equals(price.subtract(BigInteger.ONE)),
                    "At age " + age + " period " + period + " insufficient funds preserve RF/AE and EU");
                if (age == period) fund(shortOwners[i], price.add(BigInteger.TEN));
            }
            if (age == 2 * period - 1 || age == 2 * period) {
                boolean before = age % period != 0;
                require(
                    ctx,
                    gap == (before ? missing[i] : 0)
                        && balance(shortOwners[i]).equals(before ? price.add(BigInteger.TEN) : BigInteger.TEN),
                    "At age " + age
                        + " independent period="
                        + period
                        + ", native missing="
                        + gap
                        + ", EU="
                        + balance(shortOwners[i]));
            }
            if (age == 3 * period) {
                require(
                    ctx,
                    gap == 0 && balance(shortOwners[i]).equals(BigInteger.TEN),
                    "Full device skips the next " + period + "-tick settlement");
                if (TYPES[i] < 2) ((TileEnergyCell) tile).extractAEPower(1, Actionable.MODULATE, PowerMultiplier.ONE);
                else((TileCapBank) tile).addEnergy(-1);
            }
            if (age == 4 * period) require(
                ctx,
                gap == 0 && balance(shortOwners[i]).equals(BigInteger.valueOf(9)),
                "Exactly one missing native unit is refilled for one whole EU, type=" + TYPES[i]);
        }
        if (age == 4L * SHORT[3] + 2) {
            ItemStack charged = ((TileCapBank) devices[1]).getStackInSlot(3);
            require(
                ctx,
                charged != null && itemEnergy(charged) > 0 && rfLoad.getEnergyStoredL() > 0,
                "Native capacitor inventory and adjacent RF load received "
                    + (charged == null ? 0 : itemEnergy(charged))
                    + " and "
                    + rfLoad.getEnergyStoredL()
                    + " RF");
            for (int i = 0; i < TYPES.length; i++) rebind(ctx, i);
        }
        if (age == 6L * SHORT[3] + 2) {
            for (int i = 0; i < TYPES.length; i++) require(
                ctx,
                energy(shortDevices[i]) == capacity(shortDevices[i])
                    && balance(replacementOwners[i]).equals(BigInteger.valueOf(9))
                    && balance(shortOwners[i]).equals(BigInteger.valueOf(9)),
                "Only the new placer paid the outstanding one-unit shortfall, type=" + TYPES[i]);
            ctx.pass(
                "Four storage types: natural deadlines, new owners, native safe drops and charging, real recipes, groups and outputs");
        }
    }

    private void rebind(TestContext ctx, int index) {
        TileEntity tile = shortDevices[index];
        int type = TYPES[index], x = tile.xCoord, y = tile.yCoord, z = tile.zCoord;
        BigInteger balanceBeforeRemoval = balance(shortOwners[index]);
        FakePlayer first = TestWorldFixtures.player(ctx.world(), shortOwners[index]);
        first.setPosition(x + .5, y, z - .5);
        if (type < 2) {
            ((TileEnergyCell) tile).extractAEPower(1, Actionable.MODULATE, PowerMultiplier.ONE);
            first.inventory.mainInventory[0] = appeng.api.AEApi.instance()
                .definitions()
                .items()
                .certusQuartzWrench()
                .maybeStack(1)
                .get();
            first.setSneaking(true);
            tile.getBlockType()
                .onBlockActivated(ctx.world(), x, y, z, first, ForgeDirection.NORTH.ordinal(), .5f, .5f, 0);
            first.setSneaking(false);
        } else {
            ((TileCapBank) tile).addEnergy(-1);
            net.minecraft.block.Block block = tile.getBlockType();
            int meta = tile.getBlockMetadata();
            require(
                ctx,
                block.removedByPlayer(ctx.world(), first, x, y, z, true),
                "Native bank authorized its survival harvest");
            block.harvestBlock(ctx.world(), first, x, y, z, meta);
        }
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, y, z),
            "Ordinary dismantling removed wireless type=" + type);
        ItemStack drop = null, identity = wireless(type);
        for (Object event : ctx.world()
            .getEntitiesWithinAABB(
                net.minecraft.entity.item.EntityItem.class,
                net.minecraft.util.AxisAlignedBB.getBoundingBox(x - 1, y - 1, z - 1, x + 2, y + 2, z + 2))) {
            net.minecraft.entity.item.EntityItem item = (net.minecraft.entity.item.EntityItem) event;
            if (item.isDead || !item.getEntityItem()
                .isItemEqual(identity)) continue;
            require(ctx, drop == null, "Dismantling produced only one matching charged item");
            drop = item.getEntityItem()
                .copy();
            item.setDead();
        }
        long cap = capacity(devices[index]);
        require(
            ctx,
            drop != null && itemEnergy(drop) == cap - 1,
            "Real dismantled item keeps its paid native energy, type=" + type);
        require(
            ctx,
            balance(shortOwners[index]).equals(balanceBeforeRemoval),
            "Removing the charged device leaves its placer's wireless account unchanged, type=" + type);
        replacementOwners[index] = account(ctx, "replacer-" + type);
        fund(replacementOwners[index], BigInteger.TEN);
        shortDevices[index] = place(
            ctx,
            x,
            y,
            z,
            drop,
            TestWorldFixtures.player(ctx.world(), replacementOwners[index]));
        require(
            ctx,
            energy(shortDevices[index]) == cap && balance(replacementOwners[index]).equals(BigInteger.valueOf(9))
                && balance(shortOwners[index]).equals(balanceBeforeRemoval),
            "Re-placement returned with the full native buffer after the new owner paid one EU, type=" + type);
    }

    @Override
    public void cleanup(TestContext ctx) {
        try {
            removeFixtures(ctx);
        } finally {
            restoreAccounting(ctx);
        }
    }

    private void removeFixtures(TestContext ctx) {
        if (placement != null) placement.close();
        List<TileEntity> teardown = new ArrayList<>(large);
        java.util.Collections.addAll(teardown, devices);
        java.util.Collections.addAll(teardown, shortDevices);
        java.util.Collections.addAll(teardown, remainder);
        for (TileCapBank[] pair : groups) java.util.Collections.addAll(teardown, pair);
        teardown.add(rfLoad);
        java.util.Collections.addAll(teardown, unbound);
        for (TileEntity tile : teardown) {
            if (tile != null && ctx.world()
                .getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile) ctx.world()
                    .setBlockToAir(tile.xCoord, tile.yCoord, tile.zCoord);
        }
    }

    private void restoreAccounting(TestContext ctx) {
        if (captured) {
            intervals(savedIntervals);
            Config.secondaryDownlinkLossEU = savedLoss;
            PowerUnits.EU.conversionRatio = savedRatioAE;
            GregTechAPI.mEUtoRF = savedRatioRF;
        }
        captured = false;
        if (teammate != null && groupOwner != null && groupOwner.equals(SpaceProjectManager.spaceTeams.get(teammate)))
            SpaceProjectManager.putInTeam(teammate, teammate);
        for (TestEuScope scope : accounts) scope.close();
        for (TestEuScope scope : accounts) {
            require(ctx, scope.restored(), "Restored the original synthetic owner EU and GT team entry");
        }
        accounts.clear();
    }
}
