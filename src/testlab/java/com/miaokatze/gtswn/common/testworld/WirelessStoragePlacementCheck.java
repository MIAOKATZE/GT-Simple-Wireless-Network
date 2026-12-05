// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.require;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageFixtures.*;

import java.math.BigInteger;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.world.BlockEvent;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.tile.networking.TileEnergyCell;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import crazypants.enderio.machine.capbank.TileCapBank;

/** Uses the same Forge placement transaction and harvesting manager as a connected survival player. */
public final class WirelessStoragePlacementCheck {

    private static final int HEIGHT = Y + 2, Z = 5;
    private final TestContext ctx;
    private final UUID owner;
    private final FakePlayer actor;
    private final Set<Integer> columns = new LinkedHashSet<>();
    private int canceledX, cancellations;

    WirelessStoragePlacementCheck(TestContext ctx, UUID owner) {
        this.ctx = ctx;
        this.owner = owner;
        actor = TestWorldFixtures.player(ctx.world(), owner);
        actor.theItemInWorldManager.setGameType(WorldSettings.GameType.SURVIVAL);
    }

    void start() {
        fund(owner, BigInteger.valueOf(100_000_000L));
        int[] precharged = { 0, 2_500_000, 24_000_000, 8_000_000 };
        for (int i = 0; i < TYPES.length; i++) {
            int type = TYPES[i], x = -21 + 4 * i;
            BigInteger before = balance(owner);
            TileEntity tile = put(x, upgraded(type, precharged[i]));
            long cap = capacity(tile);
            BigInteger debit = before.subtract(balance(owner));
            require(
                ctx,
                energy(tile) == cap && debit.equals(cost(type, cap - precharged[i])),
                "Forge placement returned with a full buffer; type=" + type
                    + " carried="
                    + precharged[i]
                    + " stored="
                    + energy(tile)
                    + " debit="
                    + debit);
            if (type == 1) require(
                ctx,
                cap == 16_000_000 && debit.equals(BigInteger.valueOf(4_400_000)),
                "Placing the half-full dense cell added 8,000,000 AE for 4,400,000 EU");
            if (type < 2) {
                double carried = cap;
                if (type == 0) {
                    ((TileEnergyCell) tile).extractAEPower(.5, Actionable.MODULATE, PowerMultiplier.ONE);
                    carried -= .5;
                }
                BigInteger beforeMine = balance(owner);
                ItemStack drop = harvest(x, type);
                require(
                    ctx,
                    itemEnergy(drop) == carried && balance(owner).equals(beforeMine),
                    "Survival pickaxe returned " + carried + " AE on one item, with no change to wireless EU");
                put(x, drop);
                require(
                    ctx,
                    balance(owner).equals(type == 0 ? beforeMine.subtract(BigInteger.ONE) : beforeMine),
                    "Re-placing a nearly full or full AE item paid only for the missing fraction, type=" + type);
            }
        }
        canceledPlacement(-3, 1);
        canceledPlacement(0, 2);
        fund(owner, BigInteger.ZERO);
        put(5, upgraded(2, 4_999_999));
        put(6, upgraded(2, 4_999_999));
        fund(owner, BigInteger.ONE);
        TileCapBank joined = (TileCapBank) put(7, upgraded(2, 4_999_999));
        require(
            ctx,
            joined.getNetwork() != null && joined.getNetwork()
                .getMembers()
                .size() == 3 && energy(joined) == 15_000_000 && balance(owner).signum() == 0,
            "Adding the third bank settled all three 1-RF deficits with a single 1-EU payment");
        joined.addEnergy(-7);
        long groupBefore = energy(joined);
        ItemStack middle = harvest(6, 2);
        TileCapBank left = (TileCapBank) ctx.world()
            .getTileEntity(5, HEIGHT, Z);
        require(
            ctx,
            left.getEnergyStored() + (long) itemEnergy(middle) + joined.getEnergyStored() == groupBefore
                && balance(owner).signum() == 0,
            "Harvesting one live bank preserved its RF share, the other two shares and the wireless balance");
    }

    private static ItemStack upgraded(int type, int charge) {
        return WirelessStorageRecipes.find(WirelessStorageRecipes.terminal(0, 1), original(type, charge)).mOutputs[0]
            .copy();
    }

    private void click(int x, ItemStack stack) {
        if (columns.add(x)) {
            TestWorldFixtures.place(ctx.world(), x, HEIGHT - 1, Z, Blocks.stone, 0);
            TestWorldProbes.addPosition(x, HEIGHT, Z);
        }
        actor.setPosition(x + .5, HEIGHT, Z + 1.5);
        actor.inventory.setInventorySlotContents(0, stack);
        actor.theItemInWorldManager
            .activateBlockOrUseItem(actor, ctx.world(), stack, x, HEIGHT - 1, Z, 1, .5f, 1f, .5f);
    }

    private TileEntity put(int x, ItemStack stack) {
        click(x, stack);
        TileEntity tile = ctx.world()
            .getTileEntity(x, HEIGHT, Z);
        require(ctx, tile != null && stack.stackSize == 0, "Survival placement committed at x=" + x);
        return tile;
    }

    private void canceledPlacement(int x, int type) {
        canceledX = x;
        int seen = cancellations;
        BigInteger before = balance(owner);
        ItemStack stack = wireless(type);
        MinecraftForge.EVENT_BUS.register(this);
        try {
            click(x, stack);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(this);
        }
        require(
            ctx,
            cancellations == seen + 1 && ctx.world()
                .isAirBlock(x, HEIGHT, Z) && stack.stackSize == 1 && balance(owner).equals(before),
            "Forge canceled the real placement, retained the item and left the wireless balance untouched, type="
                + type);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void cancel(BlockEvent.PlaceEvent event) {
        if (event.player == actor && event.world == ctx.world()
            && event.x == canceledX
            && event.y == HEIGHT
            && event.z == Z) {
            cancellations++;
            event.setCanceled(true);
        }
    }

    private ItemStack harvest(int x, int type) {
        actor.setPosition(x + .5, HEIGHT, Z + 1.5);
        actor.inventory.setInventorySlotContents(0, new ItemStack(Items.diamond_pickaxe));
        require(
            ctx,
            actor.theItemInWorldManager.tryHarvestBlock(x, HEIGHT, Z) && ctx.world()
                .isAirBlock(x, HEIGHT, Z),
            "Survival mining removed the device at x=" + x);
        ItemStack drop = null;
        AxisAlignedBB area = AxisAlignedBB
            .getBoundingBox(x - .25, HEIGHT - .25, Z - .25, x + 1.25, HEIGHT + 1.25, Z + 1.25);
        for (Object entity : ctx.world()
            .getEntitiesWithinAABB(EntityItem.class, area)) {
            EntityItem item = (EntityItem) entity;
            if (item.isDead || !item.getEntityItem()
                .isItemEqual(wireless(type))) continue;
            require(ctx, drop == null && item.getEntityItem().stackSize == 1, "Exactly one device drop was emitted");
            drop = item.getEntityItem()
                .copy();
            item.setDead();
        }
        require(ctx, drop != null, "The native survival harvest produced the matching device item");
        return drop;
    }

    void close() {
        for (int x : columns) {
            ctx.world()
                .setBlockToAir(x, HEIGHT, Z);
            ctx.world()
                .setBlockToAir(x, HEIGHT - 1, Z);
        }
    }
}
