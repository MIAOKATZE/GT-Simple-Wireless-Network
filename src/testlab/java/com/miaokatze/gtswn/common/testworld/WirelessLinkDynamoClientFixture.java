// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.math.BigInteger;
import java.net.InetSocketAddress;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.server.S09PacketHeldItemChange;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.covers.GTswn_Cover_DynamoWireless;
import com.miaokatze.gtswn.common.covers.WirelessNodeIndexCodec;
import com.miaokatze.gtswn.common.covers.WirelessNodeRegistry;
import com.miaokatze.gtswn.common.device.DeviceLinkTargets;
import com.miaokatze.gtswn.common.items.WirelessEnergyTap;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.config.Config;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.api.enums.ItemList;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.common.misc.WirelessNetworkManager;

/** Linux half of the real TCP screen/terminal inspection. The only completion signal is an actual held-slot change. */
public final class WirelessLinkDynamoClientFixture implements TestScenario {

    public static final String ID = "eu.link_dynamo_client";
    private static final String BACKUP = "GTSWN_LinkDynamoActor_v1";
    private static final String ACQUISITION_HINT = "GTSWNTerminalAcquisitionHint";
    private static final int[] SLOTS = { 0, 1, 2, 4, 7, 8 };
    private static final int Y = 65, Z = 12;
    private EntityPlayerMP actor;
    private BaseMetaTileEntity candidate, normal;
    private NBTTagCompound original;
    private TestEuScope account;
    private int emptyUses, rejected, controlUses, deviceUses;
    private boolean observing, credited, logoutObserved;
    private String phase;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Real non-OP TCP actor edits and restores wireless dynamo current, confirms link terminals and captures its face";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 3600;
    }

    @Override
    public void start(TestContext ctx) {
        actor = null;
        candidate = normal = null;
        original = null;
        account = null;
        observing = credited = false;
        logoutObserved = false;
        phase = "";
        emptyUses = rejected = controlUses = deviceUses = 0;
        for (Object value : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            if (!(value instanceof EntityPlayerMP player) || value instanceof FakePlayer) continue;
            check(ctx, actor == null, "Exactly one real test actor may use this fixture");
            actor = player;
        }
        check(
            ctx,
            actor != null && !actor.playerNetServerHandler.netManager.isLocalChannel()
                && actor.playerNetServerHandler.netManager.getSocketAddress() instanceof InetSocketAddress
                && actor.theItemInWorldManager.getGameType() == WorldSettings.GameType.SURVIVAL
                && !actor.canCommandSenderUseCommand(2, "gtswn")
                && !actor.canCommandSenderUseCommand(4, "gtswn"),
            "Actual remote client is a non-OP survival actor on TCP");
        ctx.result.actor = "actual non-OP TCP actor " + actor.getUniqueID();
        ctx.result.actorLevel2 = ctx.result.actorLevel4 = false;
        check(
            ctx,
            actor.inventory.getItemStack() == null && !TestUiKit.hasBackup(actor)
                && !QuantumSafetyClientScenario.persisted(actor)
                    .hasKey(BACKUP),
            "No previous held-item or recovery session");
        check(
            ctx,
            ctx.world()
                .isAirBlock(0, Y, Z)
                && ctx.world()
                    .isAirBlock(2, Y, Z),
            "The two exact fixture locations are empty");
        check(
            ctx,
            Config.uplinkLossEU == .25F && Config.downlinkLossEU == .375F
                && Config.secondaryUplinkLossEU == .125F
                && Config.secondaryDownlinkLossEU == .5F,
            "Dedicated server loaded the four fixture fees before player login");
        account = new TestEuScope(actor.getUniqueID());
        actor.closeScreen();
        original = new NBTTagCompound();
        original.setString("run", ctx.runId());
        original.setInteger("dim", actor.dimension);
        original.setInteger("selected", actor.inventory.currentItem);
        original.setDouble("x", actor.posX);
        original.setDouble("y", actor.posY);
        original.setDouble("z", actor.posZ);
        original.setFloat("yaw", actor.rotationYaw);
        original.setFloat("pitch", actor.rotationPitch);
        original.setBoolean("sneaking", actor.isSneaking());
        NBTTagCompound persisted = QuantumSafetyClientScenario.persisted(actor);
        if (persisted.hasKey(ACQUISITION_HINT)) original.setTag(
            ACQUISITION_HINT,
            persisted.getTag(ACQUISITION_HINT)
                .copy());
        for (int slot : SLOTS) {
            ItemStack stack = actor.inventory.mainInventory[slot];
            if (stack != null) original.setTag("slot" + slot, stack.writeToNBT(new NBTTagCompound()));
        }
        QuantumSafetyClientScenario.persisted(actor)
            .setTag(BACKUP, original.copy());
        QuantumSafetyClientScenario.save(actor);
        candidate = TestWorldFixtures
            .machine(ctx.world(), 0, Y, Z, GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1), actor.getUniqueID());
        normal = TestWorldFixtures.machine(ctx.world(), 2, Y, Z, ItemList.Hatch_Dynamo_LV.get(1), actor.getUniqueID());
        candidate.setOwnerName(actor.getCommandSenderName());
        normal.setOwnerName(actor.getCommandSenderName());
        QuantumSafetyClientScenario.transfer(actor, ctx.world(), 1.5, Y, 9.25, 0, 0);
        actor.setSneaking(false);
        actor.inventory.currentItem = 0;
        for (int slot : SLOTS) actor.inventory.mainInventory[slot] = null;
        ItemStack tool = GTSWNItemList.Wireless_Energy_Tap.get(1);
        actor.inventory.mainInventory[1] = tool;
        actor.inventory.mainInventory[2] = GTSWNItemList.Device_Info_Terminal.get(1);
        actor.inventory.mainInventory[4] = GTSWNItemList.Wireless_Link_Dynamo_Hatch.get(1);
        ItemStack marker = new ItemStack(Items.paper);
        marker.setTagCompound(new NBTTagCompound());
        marker.stackTagCompound.setString("GTSWN_LinkDynamoRun", ctx.runId());
        actor.inventory.mainInventory[8] = marker;
        actor.playerNetServerHandler.sendPacket(new S09PacketHeldItemChange(0));
        WirelessEnergyTap tap = (WirelessEnergyTap) tool.getItem();
        check(
            ctx,
            tap.setLinkState(tool, actor, ctx.world(), candidate, ForgeDirection.NORTH, false, true)
                == WirelessEnergyTap.LinkResult.FAILED
                && tap.setLinkState(tool, actor, ctx.world(), candidate, ForgeDirection.NORTH, true, true)
                    == WirelessEnergyTap.LinkResult.FAILED
                && DeviceLinkTargets.placed(candidate.getMetaTileEntity()) == null,
            "Device terminal's state-setting paths refuse both node modes");
        step(ctx, "ready");
        MinecraftForge.EVENT_BUS.register(this);
        observing = true;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public void interaction(PlayerInteractEvent event) {
        if (actor == null || event.entityPlayer != actor
            || event.world != actor.worldObj
            || event.y != Y
            || event.z != Z
            || event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) return;
        ItemStack held = actor.getHeldItem();
        if (event.x == 0 && held == null) emptyUses++;
        if (held != null && held.getItem() instanceof WirelessEnergyTap
            && WirelessEnergyTap.getOutputModeStatic(held)) {
            if (event.x == 0) rejected++;
            if (event.x == 2) controlUses++;
        }
        if (event.x == 0 && held != null
            && held.getItem() == GTSWNItemList.Device_Info_Terminal.get(1)
                .getItem())
            deviceUses++;
    }

    @Override
    public void tick(TestContext ctx) {
        if ("savedLV2".equals(phase) && !com.miaokatze.gtswn.common.util.PlayerRequestQueue.isOnline(actor)) {
            if (!logoutObserved) {
                ctx.event("tcp_logout", "The original player/connection left at server tick " + ctx.tick());
                logoutObserved = true;
            }
            EntityPlayerMP joined = MinecraftServer.getServer()
                .getConfigurationManager()
                .func_152612_a(actor.getCommandSenderName());
            if (joined == null || joined == actor) return;
            check(
                ctx,
                joined.getUniqueID()
                    .equals(actor.getUniqueID()) && joined.playerNetServerHandler != actor.playerNetServerHandler
                    && !joined.playerNetServerHandler.netManager.isLocalChannel()
                    && joined.theItemInWorldManager.getGameType() == WorldSettings.GameType.SURVIVAL
                    && !joined.canCommandSenderUseCommand(2, "gtswn")
                    && QuantumSafetyClientScenario.persisted(joined)
                        .getCompoundTag(BACKUP)
                        .getString("run")
                        .equals(ctx.runId()),
                "Fresh native TCP player logged in with the original identity, permission and persisted recovery marker");
            actor = joined;
            QuantumSafetyClientScenario.transfer(actor, ctx.world(), 1.5, Y, 9.25, 0, 0);
            actor.inventory.currentItem = 0;
            actor.playerNetServerHandler.sendPacket(new S09PacketHeldItemChange(0));
            step(ctx, "rejoined");
        }
        checkActor();
        WirelessLinkDynamoHatch hatch = (WirelessLinkDynamoHatch) candidate.getMetaTileEntity();
        if (!credited && ctx.tick() >= 40) {
            BigInteger before = WirelessNetworkManager.getUserEU(actor.getUniqueID());
            candidate.setStoredEU(Long.MAX_VALUE - 1);
            check(
                ctx,
                candidate.increaseStoredEnergyUnits(1, false) && candidate.getStoredEU() == 0
                    && WirelessNetworkManager.getUserEU(actor.getUniqueID())
                        .subtract(before)
                        .equals(new BigInteger("8070450532247928831")),
                "A real full-buffer upload at 12.5% occurred while the actor observed the source");
            credited = true;
            actor.inventory.mainInventory[8].stackTagCompound.setBoolean("GTSWN_LinkDynamoCredited", true);
            sync();
        }
        int tier = hatch.getWorkingVoltageTier(), amps = hatch.getWorkingAmperage();
        if ("ready".equals(phase) && (tier != 14 || amps != Integer.MAX_VALUE)) {
            check(
                ctx,
                emptyUses >= 2 && tier == 1 && amps == 2,
                "After an unsaved close and second open the only committed transition was MAX/max to LV/2 A");
            step(ctx, "savedLV2");
        } else if ("savedLV2".equals(phase)) {
            checkStable(tier == 1 && amps == 2, "Unchanged LV/2 before reconnect");
        } else if ("rejoined".equals(phase) && (tier != 1 || amps != 2)) {
            check(
                ctx,
                logoutObserved && emptyUses >= 4 && tier == 14 && amps == Integer.MAX_VALUE,
                "After re-login and a new empty-hand open one reset restored both operating values");
            step(ctx, "default");
        } else if ("default".equals(phase)
            && normal.getCoverAtSide(ForgeDirection.NORTH) instanceof GTswn_Cover_DynamoWireless) {
                check(
                    ctx,
                    rejected > 0 && controlUses > 0 && !candidate.hasCoverAtSide(ForgeDirection.NORTH),
                    "Same real purple terminal refused the wireless unit and installed on the ordinary LV dynamo");
                step(ctx, "covered");
            } else if ("covered".equals(phase) && actor.inventory.currentItem == 7) {
                check(
                    ctx,
                    credited && deviceUses > 0 && !DeviceLinkTargets.acceptsLinkNodes(hatch),
                    "The actual device-terminal click leaves this wireless unit outside link targets");
                ctx.event(
                    "native_inputs",
                    "empty=" + emptyUses
                        + ", rejected="
                        + rejected
                        + ", positive="
                        + controlUses
                        + ", device="
                        + deviceUses);
                ctx.pass(
                    "Native CRT voltage and current, re-login, reset, both terminal paths and owner credit on TCP");
            }
    }

    private void step(TestContext ctx, String next) {
        phase = next;
        actor.inventory.mainInventory[8].stackTagCompound.setString("GTSWN_LinkDynamoPhase", phase);
        sync();
        ctx.event("native_fixture_phase", phase);
    }

    private void sync() {
        actor.inventory.markDirty();
        actor.sendContainerToPlayer(actor.inventoryContainer);
    }

    private void checkActor() {
        if (!com.miaokatze.gtswn.common.util.PlayerRequestQueue.isOnline(actor)
            || actor.canCommandSenderUseCommand(2, "gtswn"))
            throw new IllegalStateException("The original non-OP TCP actor is required");
    }

    private static void checkStable(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException(detail);
    }

    private static void check(TestContext ctx, boolean condition, String evidence) {
        TestWorldFixtures.require(ctx, condition, evidence);
    }

    @Override
    public void cleanup(TestContext ctx) {
        if (observing) MinecraftForge.EVENT_BUS.unregister(this);
        observing = false;
        try {
            if (normal != null) {
                if (normal.hasCoverAtSide(ForgeDirection.NORTH)) normal.detachCover(ForgeDirection.NORTH);
                normal.setStoredEU(0);
                ctx.world()
                    .setBlockToAir(2, Y, Z);
                check(
                    ctx,
                    !WirelessNodeRegistry.get(ctx.world())
                        .snapshot(ctx.world())
                        .containsKey(WirelessNodeIndexCodec.pack(2, Y, Z)),
                    "The normal positive-control node was removed from the real owner-world index");
            }
            if (candidate != null) {
                candidate.setStoredEU(0);
                ctx.world()
                    .setBlockToAir(0, Y, Z);
            }
        } finally {
            try {
                if (original != null) restore(ctx);
            } finally {
                if (account != null) account.close();
                check(
                    ctx,
                    account == null || account.restored(),
                    "Original TCP actor ledger and team entries restored");
                actor = null;
                account = null;
                original = null;
            }
        }
    }

    private void restore(TestContext ctx) {
        NBTTagCompound persisted = QuantumSafetyClientScenario.persisted(actor);
        if (original.hasKey(ACQUISITION_HINT)) persisted.setTag(
            ACQUISITION_HINT,
            original.getTag(ACQUISITION_HINT)
                .copy());
        else persisted.removeTag(ACQUISITION_HINT);
        for (int slot : SLOTS) actor.inventory.mainInventory[slot] = original.hasKey("slot" + slot)
            ? ItemStack.loadItemStackFromNBT(original.getCompoundTag("slot" + slot))
            : null;
        actor.inventory.currentItem = original.getInteger("selected");
        if (!com.miaokatze.gtswn.common.util.PlayerRequestQueue.isOnline(actor)) {
            QuantumSafetyClientScenario.save(actor);
            throw new IllegalStateException(
                "Disconnected; original inventory saved and persisted location backup retained");
        }
        actor.closeScreen();
        int dimension = original.getInteger("dim");
        if (DimensionManager.getWorld(dimension) == null) DimensionManager.initDimension(dimension);
        QuantumSafetyClientScenario.transfer(
            actor,
            DimensionManager.getWorld(dimension),
            original.getDouble("x"),
            original.getDouble("y"),
            original.getDouble("z"),
            original.getFloat("yaw"),
            original.getFloat("pitch"));
        actor.setSneaking(original.getBoolean("sneaking"));
        actor.playerNetServerHandler.sendPacket(new S09PacketHeldItemChange(actor.inventory.currentItem));
        sync();
        check(
            ctx,
            actor.dimension == dimension && actor.posX == original.getDouble("x")
                && actor.posY == original.getDouble("y")
                && actor.posZ == original.getDouble("z")
                && actor.inventory.currentItem == original.getInteger("selected"),
            "Original dimension, position and selected slot restored");
        for (int slot : SLOTS) {
            ItemStack stack = actor.inventory.mainInventory[slot];
            check(
                ctx,
                stack == null ? !original.hasKey("slot" + slot)
                    : stack.writeToNBT(new NBTTagCompound())
                        .equals(original.getCompoundTag("slot" + slot)),
                "Restored original stack and NBT in hotbar slot " + slot);
        }
        QuantumSafetyClientScenario.persisted(actor)
            .removeTag(BACKUP);
        QuantumSafetyClientScenario.save(actor);
    }
}
