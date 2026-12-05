// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static com.miaokatze.gtswn.common.testworld.TestWorldFixtures.require;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute.*;

import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.play.server.S09PacketHeldItemChange;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_DynamoWireless;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_EnergyWireless;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationRegistry;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.network.PacketSyncWirelessStorageSettings;
import com.miaokatze.gtswn.network.WirelessStorageLegacyPeer;

import appeng.api.AEApi;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import crazypants.enderio.machine.IoMode;
import crazypants.enderio.machine.capbank.TileCapBank;
import gregtech.api.covers.CoverRegistry;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.common.covers.Cover;
import gregtech.common.items.IDMetaTool01;

/** Console-owned fixture; only a real non-OP client's vanilla held-slot packet advances the test. */
public final class WirelessStorageClientFixture implements TestScenario {

    private static final String BACKUP = "GTSWN_StorageClientRecovery", COOLDOWN = "GTSWN_LastQuantumInfo";
    private static final int ANCHOR_X = 25, ANCHOR_Z = 7;
    private final List<TileEntity> placed = new ArrayList<>();
    private EntityPlayerMP actor;
    private TestEuScope account;
    private NBTTagCompound backup;
    private Container previous;
    private int index, serverUses, nativeOpens;
    private int originalHatchTicks, originalNodeTicks;
    private boolean changedPeriods;
    private ItemStack[] savedHotbar;
    private boolean observing, quantum, overlap, anchor;
    private NBTTagCompound binding;
    private int[] floor;

    @Override
    public String id() {
        return "storage.wireless_client";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 7200;
    }

    @Override
    public void start(TestContext ctx) throws ReflectiveOperationException {
        actor = null;
        backup = null;
        account = null;
        floor = null;
        observing = quantum = overlap = anchor = false;
        index = -1;
        savedHotbar = null;
        changedPeriods = false;
        originalHatchTicks = Config.wirelessLinkDynamoSyncIntervalTicks;
        originalNodeTicks = Config.interactionRateTicks;
        placed.clear();
        for (Object value : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            if (!(value instanceof EntityPlayerMP player) || player instanceof FakePlayer) continue;
            require(ctx, actor == null, "Only one real TCP actor can own this scenario");
            actor = player;
        }
        require(
            ctx,
            actor != null && !actor.playerNetServerHandler.netManager.isLocalChannel()
                && actor.playerNetServerHandler.netManager.getSocketAddress() instanceof InetSocketAddress
                && actor.theItemInWorldManager.getGameType() == WorldSettings.GameType.SURVIVAL
                && !actor.canCommandSenderUseCommand(2, "gtswn")
                && !actor.canCommandSenderUseCommand(4, "gtswn"),
            "An unprivileged survival player joined through actual TCP");
        ctx.result.actor = "actual non-OP TCP " + actor.getUniqueID();
        ctx.result.transport = "Remote non-OP survival TCP client, server-observed clicks, placements, container and hotbar changes";
        ctx.result.actorLevel2 = ctx.result.actorLevel4 = false;
        require(
            ctx,
            Config.secondaryDownlinkLossEU == .5f && Config.secondaryUplinkLossEU == .125f
                && Config.downlinkLossEU == .375f
                && Config.uplinkLossEU == .25f
                && Config.wirelessLinkEnergyCellSyncIntervalTicks == 41
                && Config.wirelessLinkCapacitorBankSyncIntervalTicks == 61
                && Config.wirelessLinkVibrantCapacitorBankSyncIntervalTicks == 83
                && Config.wirelessLinkDenseEnergyCellSyncIntervalTicks == 23,
            "Rates and four distinct intervals came from the dedicated configuration before login");
        NBTTagCompound persisted = QuantumSafetyClientScenario.persisted(actor);
        require(
            ctx,
            !persisted.hasKey(BACKUP) && actor.inventory.getItemStack() == null && !TestUiKit.hasBackup(actor),
            "Actor has no pending recovery, cursor item or borrowed item kit");
        account = new TestEuScope(actor.getUniqueID());
        actor.closeScreen();
        backup = new NBTTagCompound();
        backup.setInteger("dim", actor.dimension);
        backup.setInteger("slot", actor.inventory.currentItem);
        backup.setDouble("x", actor.posX);
        backup.setDouble("y", actor.posY);
        backup.setDouble("z", actor.posZ);
        backup.setFloat("yaw", actor.rotationYaw);
        backup.setFloat("pitch", actor.rotationPitch);
        backup.setBoolean("sneak", actor.isSneaking());
        backup.setTag("inventory", actor.inventory.writeToNBT(new NBTTagList()));
        if (actor.getEntityData()
            .hasKey(COOLDOWN))
            backup.setLong(
                COOLDOWN,
                actor.getEntityData()
                    .getLong(COOLDOWN));
        persisted.setTag(BACKUP, backup.copy());
        QuantumSafetyClientScenario.save(actor);
        actor.inventory.clearInventory(null, -1);
        actor.setSneaking(false);
        QuantumSafetyClientScenario.transfer(actor, ctx.world(), 0.5, 65, -4.5, 0, 0);
        WirelessStorageFixtures.fund(actor.getUniqueID(), BigInteger.valueOf(30_000_000));
        int[] storagePositions = { AE, BANK, VIBRANT, DENSE };
        for (int i = 0; i < storagePositions.length; i++) {
            int type = WirelessStorageFixtures.TYPES[i], x = storagePositions[i];
            ItemStack item = WirelessStorageFixtures.wireless(type);
            TileEntity tile = WirelessStorageFixtures.place(ctx, x, Y, Z, item, actor);
            placed.add(tile);
            actor.inventory.mainInventory[type == 1 ? 7 : i + 1] = item.copy();
        }
        actor.inventory.mainInventory[4] = GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1);
        // The native GT tool factory also implements Forestry's optional grafter API.
        net.minecraft.item.Item tools = cpw.mods.fml.common.registry.GameRegistry
            .findItem("gregtech", "gt.metatool.01");
        actor.inventory.mainInventory[5] = (ItemStack) tools.getClass()
            .getMethod("getToolWithStats", int.class, int.class, Materials.class, Materials.class, long[].class)
            .invoke(tools, IDMetaTool01.SCREWDRIVER.ID, 1, Materials.Steel, Materials.Steel, null);
        machine(ctx, HATCH, Y, Z, GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1));
        BaseMetaTileEntity cover = machine(ctx, COVER, Y, Z, ItemList.Machine_LV_Macerator.get(1));
        attach(cover, ForgeDirection.NORTH, true);
        attach(cover, ForgeDirection.EAST, false);
        machine(ctx, ORDINARY, Y, Z, ItemList.Machine_LV_Macerator.get(1));
        placed
            .add(WirelessStorageFixtures.place(ctx, ORIGINAL_AE, Y, Z, WirelessStorageFixtures.original(0, 0), actor));
        placed.add(
            WirelessStorageFixtures.place(
                ctx,
                QUANTUM,
                Y,
                Z,
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .drive()
                    .maybeStack(1)
                    .get(),
                actor));
        placed.add(
            WirelessStorageFixtures.place(
                ctx,
                ANCHOR_X,
                Y,
                ANCHOR_Z,
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .controller()
                    .maybeStack(1)
                    .get(),
                actor));
        machine(ctx, PARTICLE_HATCH, PARTICLE_Y, PARTICLE_Z, GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1));
        attach(
            machine(ctx, PARTICLE_LV, PARTICLE_Y, PARTICLE_Z, ItemList.Hatch_Energy_LV.get(1)),
            ForgeDirection.NORTH,
            true);
        attach(
            machine(ctx, PARTICLE_HV, PARTICLE_Y, PARTICLE_Z, ItemList.Hatch_Energy_HV.get(1)),
            ForgeDirection.NORTH,
            true);
        ItemStack marker = new ItemStack(Items.paper);
        marker.setTagCompound(new NBTTagCompound());
        marker.getTagCompound()
            .setString(RUN, ctx.runId());
        marker.getTagCompound()
            .setInteger(INDEX, -1);
        actor.inventory.mainInventory[8] = marker;
        chooseEmpty();
        MinecraftForge.EVENT_BUS.register(this);
        observing = true;
    }

    private BaseMetaTileEntity machine(TestContext ctx, int x, int y, int z, ItemStack item) {
        BaseMetaTileEntity tile = TestWorldFixtures.machine(ctx.world(), x, y, z, item, actor.getUniqueID());
        tile.setOwnerName(actor.getCommandSenderName());
        placed.add(tile);
        return tile;
    }

    private static void attach(BaseMetaTileEntity tile, ForgeDirection side, boolean energy) {
        Cover cover = CoverRegistry.buildCover(
            (energy ? GTSWNItemList.GTswn_Cover_Energy_Wireless : GTSWNItemList.GTswn_Cover_Dynamo_Wireless).get(1),
            side,
            tile);
        tile.attachCover(cover);
        if (energy) ((GTswn_Cover_EnergyWireless) cover).configure(32, 1);
        else((GTswn_Cover_DynamoWireless) cover).configure();
        tile.issueCoverUpdate(side);
    }

    private void prepareQuantum(TestContext ctx) {
        QuantumControllerRegistry controllers = QuantumControllerRegistry.get(ctx.world());
        controllers.quantize(ANCHOR_X, Y, ANCHOR_Z);
        anchor = true;
        binding = new NBTTagCompound();
        binding.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM, ctx.world().provider.dimensionId);
        binding.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_X, ANCHOR_X);
        binding.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Y, Y);
        binding.setInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Z, ANCHOR_Z);
        binding.setString(
            ItemNetworkQuantumTerminal.NBT_ANCHOR_GENERATION,
            controllers.canonicalAnchor(QuantumControllerRegistry.pack(ANCHOR_X, Y, ANCHOR_Z)).generation);
        quantum = QuantumIncorporationRegistry.get(ctx.world())
            .add(ctx.world(), QUANTUM, Y, Z, binding, actor);
        require(
            ctx,
            quantum,
            "Actual ME drive joined its player's quantized controller for the legacy 12-byte ray lookup");
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public void observeUse(PlayerInteractEvent event) {
        if (index < 0 || actor == null
            || event.entityPlayer != actor
            || event.world != actor.worldObj
            || event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) return;
        Step step = STEPS.get(index);
        if (event.x == step.x() && event.y == step.y()
            && event.z == step.z()
            && event.face == step.face()
                .ordinal())
            serverUses++;
    }

    @Override
    public void tick(TestContext ctx) {
        if (!com.miaokatze.gtswn.common.util.PlayerRequestQueue.isOnline(actor))
            throw new IllegalStateException("Original non-OP actor disconnected");
        if (index < 0) {
            if (ctx.tick() < 40) return;
            prepareQuantum(ctx);
            move(ctx, 0);
            return;
        }
        if (actor.openContainer != previous && actor.openContainer != actor.inventoryContainer) nativeOpens++;
        previous = actor.openContainer;
        boolean last = index == STEPS.size() - 1;
        if (actor.inventory.currentItem != (last ? 7 : 6)) return;
        Step step = STEPS.get(index);
        String action = step.action();
        boolean query = ("alt".equals(action) && !step.chat()
            .isEmpty()) || "stale".equals(action) || "legacy".equals(action);
        boolean standard = "normal".equals(action) || ("alt".equals(action) && step.chat()
            .isEmpty());
        if (query || standard || "shift".equals(action)) require(
            ctx,
            (!query || serverUses == 0) && (!standard || serverUses == 1)
                && nativeOpens == (step.gui()
                    .isEmpty() ? 0 : 1),
            step.name() + " native server block activations=" + serverUses + " container open count=" + nativeOpens);
        if ("tool".equals(action)) require(ctx, serverUses == 1, "Actual screwdriver reached GT once");
        if ("place".equals(action)) {
            int type = step.x() == AE ? 0 : step.x() == DENSE ? 1 : step.x() == BANK ? 2 : 3;
            TileEntity tile = ctx.world()
                .getTileEntity(step.x(), Y, Z);
            require(
                ctx,
                serverUses == 1 && nativeOpens == 0
                    && tile instanceof com.miaokatze.gtswn.common.storage.WirelessStorageStatus
                    && WirelessStorageFixtures.energy(tile) == 0
                    && (type < 2 || tile.getBlockMetadata() == type)
                    && (type < 2 || ((TileCapBank) tile).getIoMode(ForgeDirection.UP) == IoMode.NONE),
                "Survival right-click placed native empty wireless type=" + type
                    + "; default physical top and unchanged zero energy");
            placed.add(tile);
            actor.inventory.mainInventory[type == 0 ? 1 : type == 1 ? 7 : type] = WirelessStorageFixtures
                .wireless(type);
        }
        if ("port".equals(action)) {
            IoMode expected = step.name()
                .endsWith("output") ? IoMode.PUSH : IoMode.DISABLED;
            TileCapBank bank = (TileCapBank) ctx.world()
                .getTileEntity(BANK, Y, Z);
            IoMode mode = bank.getIoMode(ForgeDirection.UP);
            long stored = bank.getEnergyStoredL();
            String observed = step.name() + " serverUses="
                + serverUses
                + " nativeOpens="
                + nativeOpens
                + " mode="
                + mode
                + " storedRF="
                + stored;
            ctx.event("wrench_port", observed);
            // The Yeta wrench posts its own Forge protection event in addition to the normal use event.
            require(
                ctx,
                serverUses >= 1 && serverUses <= 2 && nativeOpens == 0 && mode == expected && stored == 0,
                "One player wrench click changed the physical top to " + expected + ": " + observed);
        }
        if (last) ctx.pass("One real non-OP actor completed every correlated client fixture step");
        else move(ctx, index + 1);
    }

    private void move(TestContext ctx, int next) {
        removeFloor(ctx);
        index = next;
        Step step = STEPS.get(next);
        if ("snapshot".equals(step.action())) {
            if ("login-tooltip-settings".equals(step.name())) {
                prepareReviewHotbar(ctx);
            } else if ("legacy-tooltip-settings".equals(step.name())) {
                changedPeriods = true;
                Config.wirelessLinkDynamoSyncIntervalTicks = REVIEW_HATCH_TICKS;
                Config.interactionRateTicks = REVIEW_NODE_TICKS;
                WirelessStorageLegacyPeer.sendTo(actor);
            } else if ("current-tooltip-settings".equals(step.name())) {
                PacketSyncWirelessStorageSettings.sendTo(actor);
            } else if ("restored-tooltip-settings".equals(step.name())) {
                restorePeriods();
            }
            NBTTagCompound marker = actor.inventory.mainInventory[8].getTagCompound();
            marker.setInteger("hatchPeriod", Config.wirelessLinkDynamoSyncIntervalTicks);
            marker.setInteger("nodePeriod", Config.interactionRateTicks);
            ctx.event(
                "wireless_tooltip_periods",
                step.name() + " hatch="
                    + Config.wirelessLinkDynamoSyncIntervalTicks
                    + ", node="
                    + Config.interactionRateTicks
                    + ", cell/dense/bank/vibrant=41/23/61/83");
        }
        if ("place".equals(step.action())) {
            if (overlap && step.x() == AE) {
                QuantumIncorporationRegistry.get(ctx.world())
                    .remove(ctx.world(), AE, Y, Z, actor);
                overlap = false;
            }
            WirelessStorageFixtures.fund(actor.getUniqueID(), BigInteger.ZERO);
            if (step.x() == BANK) ctx.world()
                .setBlockToAir(BANK + 1, Y, Z);
            ctx.world()
                .setBlockToAir(step.x(), Y, Z);
            TestWorldFixtures.place(ctx.world(), step.x(), Y - 1, Z, Blocks.stone, 0);
        }
        if ("port".equals(step.action())) {
            if (savedHotbar != null) {
                System.arraycopy(savedHotbar, 0, actor.inventory.mainInventory, 0, savedHotbar.length);
                savedHotbar = null;
            }
            TileCapBank bank = (TileCapBank) ctx.world()
                .getTileEntity(BANK, Y, Z);
            IoMode before = bank.getIoMode(ForgeDirection.UP);
            IoMode expectedBefore = step.name()
                .endsWith("output") ? IoMode.NONE : IoMode.PUSH;
            require(ctx, before == expectedBefore, step.name() + " starts at actual physical top mode " + before);
            actor.inventory.mainInventory[5] = new ItemStack(
                cpw.mods.fml.common.registry.GameRegistry.findItem("EnderIO", "itemYetaWrench"));
        }
        if ("combined-wireless-quantum".equals(step.name())) {
            overlap = QuantumIncorporationRegistry.get(ctx.world())
                .add(ctx.world(), AE, Y, Z, binding, actor);
            require(ctx, overlap, "One wireless AE cell also has a real quantum incorporation registration");
        }
        if ("shared-bank-balance".equals(step.name()))
            placed.add(WirelessStorageFixtures.place(ctx, BANK + 1, Y, Z, WirelessStorageFixtures.wireless(2), actor));
        if ("turned".equals(step.action())) ((BaseMetaTileEntity) ctx.world()
            .getTileEntity(PARTICLE_HATCH, PARTICLE_Y, PARTICLE_Z)).setFrontFacing(ForgeDirection.EAST);
        if ("occluded".equals(step.action()))
            TestWorldFixtures.place(ctx.world(), PARTICLE_HATCH + 1, PARTICLE_Y, PARTICLE_Z, Blocks.stone, 0);
        if ("removed".equals(step.action())) {
            ctx.world()
                .setBlockToAir(PARTICLE_HATCH + 1, PARTICLE_Y, PARTICLE_Z);
            ctx.world()
                .setBlockToAir(PARTICLE_HATCH, PARTICLE_Y, PARTICLE_Z);
        }
        ForgeDirection side = step.face();
        double x = step.x() + .5 + 2.7 * side.offsetX;
        double z = step.z() + .5 + 2.7 * side.offsetZ;
        double y = step.y() - 1 + 2 * side.offsetY;
        if (side == ForgeDirection.UP) {
            x += .85;
            y += 1;
            z -= .68;
        }
        if (step.y() == PARTICLE_Y) {
            x = 1.5;
            y = 65;
            z = 13.2;
        }
        int fx = (int) Math.floor(x), fy = (int) Math.floor(y) - 1, fz = (int) Math.floor(z);
        if (ctx.world()
            .isAirBlock(fx, fy, fz)) {
            TestWorldFixtures.place(ctx.world(), fx, fy, fz, Blocks.stone, 0);
            floor = new int[] { fx, fy, fz };
        }
        double dx = step.x() + .5 - x, dz = step.z() + .5 - z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        float pitch = (float) -Math.toDegrees(Math.atan2(step.y() + .5 - y - actor.getEyeHeight(), Math.hypot(dx, dz)));
        actor.closeScreen();
        actor.setSneaking(false);
        actor.fallDistance = 0;
        QuantumSafetyClientScenario.transfer(actor, ctx.world(), x, y, z, yaw, pitch);
        actor.inventory.mainInventory[8].getTagCompound()
            .setInteger(INDEX, index);
        chooseEmpty();
        previous = actor.inventoryContainer;
        nativeOpens = serverUses = 0;
        ctx.event("client_stage", index + " " + step.name() + " face=" + side);
    }

    private void chooseEmpty() {
        actor.inventory.currentItem = 0;
        actor.playerNetServerHandler.sendPacket(new S09PacketHeldItemChange(0));
        actor.sendContainerToPlayer(actor.inventoryContainer);
    }

    /** Supply the review stacks after all placement inputs, keeping them away from automatic hotbar refills. */
    private void prepareReviewHotbar(TestContext ctx) {
        savedHotbar = new ItemStack[8];
        for (int slot = 0; slot < savedHotbar.length; slot++)
            savedHotbar[slot] = ItemStack.copyItemStack(actor.inventory.mainInventory[slot]);
        int[] positions = { AE, DENSE, BANK, VIBRANT };
        for (int type = 0; type < positions.length; type++) {
            long capacity = WirelessStorageFixtures.capacity(
                ctx.world()
                    .getTileEntity(positions[type], Y, Z));
            int stored = (int) (capacity / 2);
            ItemStack charged = WirelessStorageRecipes
                .find(WirelessStorageRecipes.terminal(0, 1), WirelessStorageFixtures.original(type, stored)).mOutputs[0]
                    .copy();
            require(
                ctx,
                stored > 0 && WirelessStorageFixtures.itemEnergy(charged) == stored,
                "Native review hotbar slot " + reviewStorageSlot(type) + " type " + type + " stores " + stored);
            actor.inventory.mainInventory[reviewStorageSlot(type)] = charged;
        }
        actor.inventory.mainInventory[4] = GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1);
        actor.inventory.mainInventory[ENERGY_COVER_SLOT] = GTSWNItemList.GTswn_Cover_Energy_Wireless.get(1);
        actor.inventory.mainInventory[POWER_COVER_SLOT] = GTSWNItemList.GTswn_Cover_Dynamo_Wireless.get(1);
        actor.inventory.markDirty();
        for (int slot = 0; slot < savedHotbar.length; slot++) {
            if (slot == 6) continue;
            var nativeSlot = actor.inventoryContainer.getSlotFromInventory(actor.inventory, slot);
            actor.sendSlotContents(actor.inventoryContainer, nativeSlot.slotNumber, nativeSlot.getStack());
            ItemStack stack = nativeSlot.getStack();
            ctx.event(
                "wireless_tooltip_slot",
                "hotbar=" + slot
                    + ", containerSlot="
                    + nativeSlot.slotNumber
                    + ", item="
                    + cpw.mods.fml.common.registry.GameRegistry.findUniqueIdentifierFor(stack.getItem())
                    + "@"
                    + stack.getItemDamage()
                    + ", NBT="
                    + stack.getTagCompound());
        }
    }

    private void restorePeriods() {
        if (!changedPeriods) return;
        Config.wirelessLinkDynamoSyncIntervalTicks = originalHatchTicks;
        Config.interactionRateTicks = originalNodeTicks;
        changedPeriods = false;
        if (com.miaokatze.gtswn.common.util.PlayerRequestQueue.isOnline(actor))
            PacketSyncWirelessStorageSettings.sendTo(actor);
    }

    private void removeFloor(TestContext ctx) {
        if (floor != null && ctx.world()
            .getBlock(floor[0], floor[1], floor[2]) == Blocks.stone) ctx.world()
                .setBlockToAir(floor[0], floor[1], floor[2]);
        floor = null;
    }

    @Override
    public void cleanup(TestContext ctx) {
        if (observing) MinecraftForge.EVENT_BUS.unregister(this);
        observing = false;
        try {
            restorePeriods();
            require(
                ctx,
                Config.wirelessLinkDynamoSyncIntervalTicks == originalHatchTicks
                    && Config.interactionRateTicks == originalNodeTicks,
                "Original server hatch and node periods restored");
            if (quantum) QuantumIncorporationRegistry.get(ctx.world())
                .remove(ctx.world(), QUANTUM, Y, Z, actor);
            if (overlap) QuantumIncorporationRegistry.get(ctx.world())
                .remove(ctx.world(), AE, Y, Z, actor);
            if (anchor) QuantumControllerRegistry.get(ctx.world())
                .dequantize(ANCHOR_X, Y, ANCHOR_Z);
            if (ctx.world()
                .getBlock(PARTICLE_HATCH + 1, PARTICLE_Y, PARTICLE_Z) == Blocks.stone)
                ctx.world()
                    .setBlockToAir(PARTICLE_HATCH + 1, PARTICLE_Y, PARTICLE_Z);
            removeFloor(ctx);
            for (TileEntity tile : placed) {
                if (tile instanceof BaseMetaTileEntity gt) {
                    for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS)
                        if (gt.hasCoverAtSide(side)) gt.detachCover(side);
                    gt.setStoredEU(0);
                }
                ctx.world()
                    .setBlockToAir(tile.xCoord, tile.yCoord, tile.zCoord);
            }
            placed.clear();
        } finally {
            try {
                if (backup != null) restore(ctx);
            } finally {
                if (account != null) {
                    account.close();
                    require(
                        ctx,
                        account.restored(),
                        "Original test player's global EU account and team restored exactly");
                }
            }
        }
    }

    private void restore(TestContext ctx) {
        actor.closeScreen();
        actor.inventory.readFromNBT(backup.getTagList("inventory", 10));
        actor.inventory.currentItem = backup.getInteger("slot");
        if (backup.hasKey(COOLDOWN)) actor.getEntityData()
            .setLong(COOLDOWN, backup.getLong(COOLDOWN));
        else actor.getEntityData()
            .removeTag(COOLDOWN);
        if (!com.miaokatze.gtswn.common.util.PlayerRequestQueue.isOnline(actor)) {
            QuantumSafetyClientScenario.save(actor);
            throw new IllegalStateException(
                "Disconnected during restoration; saved inventory and retained position backup");
        }
        int dimension = backup.getInteger("dim");
        if (DimensionManager.getWorld(dimension) == null) DimensionManager.initDimension(dimension);
        QuantumSafetyClientScenario.transfer(
            actor,
            DimensionManager.getWorld(dimension),
            backup.getDouble("x"),
            backup.getDouble("y"),
            backup.getDouble("z"),
            backup.getFloat("yaw"),
            backup.getFloat("pitch"));
        actor.setSneaking(backup.getBoolean("sneak"));
        actor.playerNetServerHandler.sendPacket(new S09PacketHeldItemChange(actor.inventory.currentItem));
        actor.sendContainerToPlayer(actor.inventoryContainer);
        require(
            ctx,
            actor.dimension == dimension && actor.posX == backup.getDouble("x")
                && actor.posY == backup.getDouble("y")
                && actor.posZ == backup.getDouble("z")
                && actor.inventory.writeToNBT(new NBTTagList())
                    .equals(backup.getTagList("inventory", 10)),
            "Original inventory NBT, dimension and position restored");
        QuantumSafetyClientScenario.persisted(actor)
            .removeTag(BACKUP);
        QuantumSafetyClientScenario.save(actor);
    }
}
