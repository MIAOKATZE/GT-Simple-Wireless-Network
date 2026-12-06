// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.require;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageFixtures.*;

import java.math.BigInteger;
import java.util.UUID;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraftforge.common.util.FakePlayer;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.common.storage.WirelessStorageStatus;

import crazypants.enderio.machine.capbank.TileCapBank;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.common.misc.GlobalEnergyWorldSavedData;
import gregtech.common.misc.GlobalVariableStorage;
import gregtech.common.misc.spaceprojects.SpaceProjectManager;
import gregtech.common.misc.spaceprojects.SpaceProjectWorldSavedData;

/** The preparation and verification jobs share only their leased world and a disk marker in that world. */
final class WirelessStorageReload implements TestScenario {

    private static final String PROCESS = UUID.randomUUID()
        .toString(), KEY = "GTSWNStorageRestart";
    private static final BigInteger CREDIT = BigInteger.valueOf(79);
    private final boolean verify;
    private UUID owner;
    private boolean keep;
    private TileEntityChest chest;
    private TileCapBank bank;

    WirelessStorageReload(boolean verify) {
        this.verify = verify;
    }

    @Override
    public String id() {
        return verify ? "storage.wireless_reopen" : "storage.wireless_prepare";
    }

    @Override
    public boolean preserveFixturesBeforeRun() {
        return verify;
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 800;
    }

    @Override
    public void start(TestContext ctx) {
        keep = false;
        owner = null;
        if (!verify) {
            UUID fresh = TestWorldFixtures.owner("storage-restart:" + ctx.runId());
            require(
                ctx,
                !GlobalVariableStorage.GlobalEnergy.containsKey(fresh)
                    && !SpaceProjectManager.spaceTeams.containsKey(fresh),
                "Restart job owns a previously absent team and account");
            owner = fresh;
            fund(owner, BigInteger.ZERO);
            FakePlayer actor = TestWorldFixtures.player(ctx.world(), owner);
            ItemStack dense = WirelessStorageRecipes
                .find(WirelessStorageRecipes.terminal(1, 1), original(1, 15_999_999)).mOutputs[0];
            place(ctx, 12, Y, 14, dense.copy(), actor);
            for (int i = 0; i < 3; i++) {
                int charge = i == 1 ? 24_999_999 : 25_000_000;
                ItemStack output = WirelessStorageRecipes
                    .find(WirelessStorageRecipes.terminal(0, 1), original(3, charge)).mOutputs[0];
                place(ctx, 15 + i, Y, 14, output.copy(), actor);
            }
            TestWorldFixtures.place(ctx.world(), 14, Y, 12, Blocks.chest, 2);
            BaseMetaTileEntity kept = TestWorldFixtures
                .machine(ctx.world(), 10, Y, 14, GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1), owner);
            ((WirelessLinkDynamoHatch) kept.getMetaTileEntity()).setWorkingSettings(0, Integer.MAX_VALUE - 1);
        }
        chest = (TileEntityChest) ctx.world()
            .getTileEntity(14, Y, 12);
        require(ctx, chest != null, "Restart marker chest exists in the owned world");
        bank = (TileCapBank) ctx.world()
            .getTileEntity(15, Y, 14);
        require(ctx, bank instanceof WirelessStorageStatus, "Persisted member occupies the expected chunk edge");
        if (verify) {
            ItemStack marker = chest.getStackInSlot(0);
            require(
                ctx,
                marker != null && marker.hasTagCompound()
                    && marker.getTagCompound()
                        .hasKey(KEY),
                "Exact persisted receipt loaded");
            NBTTagCompound record = marker.getTagCompound()
                .getCompoundTag(KEY);
            UUID persistedOwner = UUID.fromString(record.getString("owner"));
            require(
                ctx,
                !PROCESS.equals(record.getString("process")) && !ctx.runId()
                    .equals(record.getString("businessRun"))
                    && persistedOwner
                        .equals(TestWorldFixtures.owner("storage-restart:" + record.getString("businessRun"))),
                "Distinct JVM and business run opened the original prepared account and world");
            owner = persistedOwner;
            require(
                ctx,
                ((WirelessStorageStatus) bank).wirelessTicksRemaining() > 0 && balance(owner).equals(CREDIT)
                    && energy(
                        ctx.world()
                            .getTileEntity(12, Y, 14))
                        == 15_999_999,
                "Reading the same world in another JVM preserved the future deadline and both outstanding shortfalls");
            ctx.event(
                "cross_jvm",
                "prepareProcess=" + record.getString("process")
                    + " verifyProcess="
                    + PROCESS
                    + " prepareRun="
                    + record.getString("businessRun")
                    + " savedBalance="
                    + record.getString("balance"));
        }
        BaseMetaTileEntity persisted = (BaseMetaTileEntity) ctx.world()
            .getTileEntity(10, Y, 14);
        require(
            ctx,
            persisted != null && persisted.getMetaTileEntity() instanceof WirelessLinkDynamoHatch hatch
                && hatch.getWorkingVoltageTier() == 0
                && hatch.getWorkingAmperage() == Integer.MAX_VALUE - 1
                && owner.equals(persisted.getOwnerUuid()),
            "Owned GT hatch retained explicit ULV and 2147483646 A "
                + (verify ? "after a separate JVM reopened the world" : "before closing the first JVM"));
        if (!verify) {
            BaseMetaTileEntity source = TestWorldFixtures
                .machine(ctx.world(), 11, Y, 12, GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1), owner);
            ((WirelessLinkDynamoHatch) source.getMetaTileEntity()).setWorkingSettings(1, 2);
            chest.setInventorySlotContents(
                1,
                source.getDrops()
                    .get(0));
            ctx.world()
                .setBlockToAir(11, Y, 12);
            chest.markDirty();
        } else {
            ItemStack saved = chest.getStackInSlot(1);
            require(
                ctx,
                saved != null && saved.isItemEqual(GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1))
                    && ctx.world()
                        .isAirBlock(11, Y, 12)
                    && ((ItemBlock) saved.getItem()).placeBlockAt(
                        saved,
                        TestWorldFixtures.player(ctx.world(), owner),
                        ctx.world(),
                        11,
                        Y,
                        12,
                        2,
                        .5F,
                        .5F,
                        .5F,
                        0),
                "The second JVM placed the exact persisted native GT dismantle drop from chest slot 1");
            WirelessLinkDynamoHatch placed = (WirelessLinkDynamoHatch) ((BaseMetaTileEntity) ctx.world()
                .getTileEntity(11, Y, 12)).getMetaTileEntity();
            require(
                ctx,
                placed.getWorkingVoltageTier() == 1 && placed.getWorkingAmperage() == 2,
                "Stored GT drop retained LV and 2 A across the restart");
        }
    }

    @Override
    public void tick(TestContext ctx) throws Exception {
        if (!verify && ctx.tick() == 2) {
            require(
                ctx,
                balance(owner).signum() == 0 && energy(bank) == 74_999_999
                    && energy(
                        ctx.world()
                            .getTileEntity(12, Y, 14))
                        == 15_999_999,
                "Unfunded placement kept all charged inputs before the restart account was credited");
            fund(owner, CREDIT);
        }
        if (ctx.tick() != (verify ? 515 : 12)) return;
        require(
            ctx,
            bank.getNetwork() != null && bank.getNetwork()
                .getMembers()
                .size() == 3 && capacity(bank) == 75_000_000L,
            "Three real members span chunk columns zero and one after load");
        long total = 0;
        for (int i = 0; i < 3; i++) total += ((TileCapBank) ctx.world()
            .getTileEntity(15 + i, Y, 14)).getEnergyStored();
        net.minecraft.tileentity.TileEntity dense = ctx.world()
            .getTileEntity(12, Y, 14);
        require(
            ctx,
            dense instanceof WirelessStorageStatus && capacity(dense) == 16_000_000L
                && energy(dense) == (verify ? 16_000_000L : 15_999_999L),
            "Persisted dense cell uses its ordinary AE storage and refills one missing unit once");
        require(
            ctx,
            total == energy(bank) && total == (verify ? 75_000_000L : 74_999_999L)
                && balance(owner).equals(verify ? CREDIT.subtract(BigInteger.valueOf(2)) : CREDIT),
            "Actual member sum=" + total + " network=" + energy(bank) + " persisted owner EU=" + balance(owner));
        if (!verify) {
            NBTTagCompound record = new NBTTagCompound();
            record.setString("process", PROCESS);
            record.setString("businessRun", ctx.runId());
            record.setString("owner", owner.toString());
            record.setString("balance", balance(owner).toString());
            record.setLong("remaining", ((WirelessStorageStatus) bank).wirelessTicksRemaining());
            ItemStack receipt = new ItemStack(Items.paper);
            receipt.setTagCompound(new NBTTagCompound());
            receipt.getTagCompound()
                .setTag(KEY, record);
            chest.setInventorySlotContents(0, receipt);
            chest.markDirty();
            ctx.world()
                .saveAllChunks(true, null);
            keep = true;
        }
        ctx.pass(
            verify ? "Reopened the RF group and dense AE cell in a new JVM; exactly one payment for each missing unit"
                : "Saved the cross-chunk bank shares, next due tick and original owner balance for a new JVM");
    }

    static ItemStack drop(TestContext ctx, TileCapBank tile) {
        for (ItemStack drop : tile.getBlockType()
            .getDrops(ctx.world(), tile.xCoord, tile.yCoord, tile.zCoord, tile.getBlockMetadata(), 0))
            if (drop.isItemEqual(wireless(tile.getBlockMetadata()))) return drop;
        throw new IllegalStateException("Ender IO did not return the corresponding wireless bank drop");
    }

    @Override
    public void cleanup(TestContext ctx) {
        if (owner == null || keep) return;
        GlobalVariableStorage.GlobalEnergy.remove(owner);
        SpaceProjectManager.spaceTeams.remove(owner);
        if (GlobalEnergyWorldSavedData.INSTANCE != null) GlobalEnergyWorldSavedData.INSTANCE.markDirty();
        if (SpaceProjectWorldSavedData.INSTANCE != null) SpaceProjectWorldSavedData.INSTANCE.markDirty();
        require(
            ctx,
            !GlobalVariableStorage.GlobalEnergy.containsKey(owner)
                && !SpaceProjectManager.spaceTeams.containsKey(owner),
            "Restored the exact original absence of the persisted account and GT team");
        if (chest != null) {
            chest.setInventorySlotContents(0, null);
            chest.setInventorySlotContents(1, null);
        }
        ctx.world()
            .setBlockToAir(10, Y, 14);
        ctx.world()
            .setBlockToAir(11, Y, 12);
    }
}
