// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.Y;
import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.cover;
import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.machine;
import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.require;

import java.math.BigInteger;

import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_EnergyWireless;
import com.miaokatze.gtswn.common.testworld.NativeSecurityStationSupport.RecordingActor;
import com.miaokatze.gtswn.crossmod.mm.CopySummary;
import com.recursive_pineapple.matter_manipulator.GlobalMMConfig;
import com.recursive_pineapple.matter_manipulator.common.items.MMItemList;
import com.recursive_pineapple.matter_manipulator.common.items.manipulator.ItemMatterManipulator;
import com.recursive_pineapple.matter_manipulator.common.items.manipulator.Location;
import com.recursive_pineapple.matter_manipulator.common.items.manipulator.MMState;

import cpw.mods.fml.common.Loader;
import gregtech.api.enums.ItemList;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.common.covers.Cover;
import gregtech.common.misc.WirelessNetworkManager;

/**
 * Live probe for Matter Manipulator 2.9.3 dual-route support: scheduled {@code FSMBuild}
 * ({@code useWorkScheduler=true}) and legacy direct {@code PendingBuild} ({@code useWorkScheduler=false}).
 */
final class MatterManipulatorDualRouteScenario implements TestScenario {

    private static final int SRC_X = -28, DST_X = -26, PROBE_Z = -16;
    private static final ForgeDirection SIDE = ForgeDirection.UP;

    private final boolean useWorkScheduler;
    private NativeProbe probe;

    MatterManipulatorDualRouteScenario(boolean useWorkScheduler) {
        this.useWorkScheduler = useWorkScheduler;
    }

    @Override
    public String id() {
        return useWorkScheduler ? "mm.dual_route.scheduled" : "mm.dual_route.direct";
    }

    @Override
    public String description() {
        return useWorkScheduler
            ? "Live Matter Manipulator COPY via 2.9.3 FSMBuild scheduler (useWorkScheduler=true): cover writeback, summary receipt, zero batch leak"
            : "Live Matter Manipulator COPY via legacy PendingBuild direct path (useWorkScheduler=false): cover writeback, summary receipt, zero batch leak";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 200;
    }

    @Override
    public void start(TestContext ctx) {
        probe = null;
        if (!Loader.isModLoaded("matter-manipulator")) {
            ctx.skip("matter-manipulator is not loaded");
            return;
        }
        probe = new NativeProbe(ctx, useWorkScheduler);
    }

    @Override
    public void tick(TestContext ctx) {
        if (probe != null) probe.tick(ctx);
    }

    @Override
    public void cleanup(TestContext ctx) {
        if (probe != null) {
            probe.cleanup(ctx);
            probe = null;
        }
    }

    /** Isolated nested class so optional Matter Manipulator types never link when MM is absent. */
    private static final class NativeProbe {

        private final boolean useWorkScheduler;
        private final boolean previousUseWorkScheduler;
        private final RecordingActor actor;
        private final TestEuScope euScope;
        private final ItemMatterManipulator mmItem;
        private final ItemStack mmStack;
        private final BaseMetaTileEntity destination;
        private int useTick;

        NativeProbe(TestContext ctx, boolean useWorkScheduler) {
            this.useWorkScheduler = useWorkScheduler;
            this.previousUseWorkScheduler = GlobalMMConfig.BuildingConfig.useWorkScheduler;

            WorldServer world = ctx.world();
            this.actor = NativeSecurityStationSupport.actor(ctx, "owner");
            this.actor.setPosition(SRC_X + 0.5, Y + 1.0, PROBE_Z + 2.5);
            this.actor.capabilities.isCreativeMode = false;
            this.actor.clearMessages();

            this.euScope = new TestEuScope(actor.getUniqueID());
            TestWorldProbes.addOwner(actor.getUniqueID());
            WirelessNetworkManager.addEUToGlobalEnergyMap(actor.getUniqueID(), new BigInteger("1000000000"));

            BaseMetaTileEntity source = machine(
                world,
                SRC_X,
                PROBE_Z,
                ItemList.Hatch_Energy_LV.get(1),
                actor.getUniqueID());
            Cover sourceCover = cover(source, GTSWNItemList.GTswn_Cover_Energy_Wireless);
            ((GTswn_Cover_EnergyWireless) sourceCover).configure(32, 1);

            this.destination = machine(world, DST_X, PROBE_Z, ItemList.Hatch_Energy_LV.get(1), actor.getUniqueID());
            require(
                ctx,
                !(destination.getCoverAtSide(SIDE) instanceof GTswn_Cover_EnergyWireless),
                "Destination hatch starts without wireless energy cover");

            ItemStack manipulator = MMItemList.MK3.get(1);
            require(
                ctx,
                manipulator != null && manipulator.getItem() instanceof ItemMatterManipulator,
                "Matter Manipulator MK3 item is registered");
            this.mmItem = (ItemMatterManipulator) manipulator.getItem();
            this.mmStack = manipulator;
            this.mmItem.charge(mmStack, 1_000_000_000D, Integer.MAX_VALUE, true, false);

            MMState state = ItemMatterManipulator.getState(mmStack);
            state.config.placeMode = MMState.PlaceMode.COPYING;
            state.config.coordA = new Location(world, SRC_X, Y, PROBE_Z);
            state.config.coordB = new Location(world, SRC_X, Y, PROBE_Z);
            state.config.coordC = new Location(world, DST_X, Y, PROBE_Z);
            ItemMatterManipulator.setState(mmStack, state);

            for (int i = 0; i < actor.inventory.mainInventory.length; i++) actor.inventory.mainInventory[i] = null;
            actor.inventory.setInventorySlotContents(0, mmStack);
            // Wireless covers on ordinary hatches are virtual: no cover or laser tube is supplied.
            actor.inventory.currentItem = 0;

            GlobalMMConfig.BuildingConfig.useWorkScheduler = useWorkScheduler;
            ctx.event(
                "mm_route",
                "Started MM dual-route probe with GlobalMMConfig.BuildingConfig.useWorkScheduler=" + useWorkScheduler);
        }

        void tick(TestContext ctx) {
            useTick++;
            mmItem.onUsingTick(mmStack, actor, Integer.MAX_VALUE - useTick);

            Cover installed = destination.getCoverAtSide(SIDE);
            boolean hasReceipt = hasMessage(actor, "gtswn.chat.mm.processed")
                && hasMessage(actor, "gtswn.chat.mm.links");
            if (!(installed instanceof GTswn_Cover_EnergyWireless) || !hasReceipt) return;

            mmItem.onPlayerStoppedUsing(mmStack, ctx.world(), actor, Integer.MAX_VALUE - useTick);
            NBTTagCompound data = new NBTTagCompound();
            installed.writeToNBT(data);
            NBTTagCompound config = data.getCompoundTag("d");
            require(
                ctx,
                GlobalMMConfig.BuildingConfig.useWorkScheduler == useWorkScheduler,
                "MM scheduler toggle remained at expected route setting");
            require(
                ctx,
                config.getInteger("voltage") == 32 && config.getDouble("amperageDecimal") == 1.0,
                "Copied wireless energy cover preserved voltage=32 and amperage=1");
            ItemStack cover = GTSWNItemList.GTswn_Cover_Energy_Wireless.get(1);
            int remaining = 0;
            for (ItemStack stack : actor.inventory.mainInventory) {
                if (stack != null && cover.isItemEqual(stack)) remaining += stack.stackSize;
            }
            require(ctx, remaining == 0, "Virtual cover inventory delta=" + remaining);
            require(ctx, CopySummary.activeCount() == 0, "No active CopySummary batch leaked after MM COPY finished");
            ctx.pass(
                "MM " + (useWorkScheduler ? "FSMBuild scheduled" : "PendingBuild direct")
                    + " route copied wireless cover, preserved config, emitted processed/links receipt, and left 0 active batches");
        }

        void cleanup(TestContext ctx) {
            try {
                mmItem.onPlayerStoppedUsing(mmStack, ctx.world(), actor, Integer.MAX_VALUE - Math.max(1, useTick));
            } finally {
                GlobalMMConfig.BuildingConfig.useWorkScheduler = previousUseWorkScheduler;
                euScope.close();
                ctx.world()
                    .setBlock(SRC_X, Y, PROBE_Z, Blocks.air, 0, 2);
                ctx.world()
                    .setBlock(DST_X, Y, PROBE_Z, Blocks.air, 0, 2);
            }
        }

        private static boolean hasMessage(RecordingActor actor, String token) {
            for (String line : actor.messages()) if (line.contains(token)) return true;
            return false;
        }
    }
}
