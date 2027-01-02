// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.charging;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.miaokatze.gtswn.common.items.PortableWirelessNetworkMonitor;
import com.miaokatze.gtswn.common.resonance.ResonanceRelief;
import com.miaokatze.gtswn.common.util.InventoryHintReminder;
import com.miaokatze.gtswn.recipe.MonitorBatteryRecipe;

import baubles.api.BaublesApi;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Optional;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.ItemCraftedEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gregtech.api.enums.GTValues;
import gregtech.common.items.ItemGTToolbox;
import gregtech.common.misc.WirelessNetworkManager;

/** Server authoritative charging; empty players only pay for a scan once per second. */
public final class MonitorChargingHandler {

    private static final int IDLE_SLEEP_TICKS = 20;

    private static final class PlayerChargeState {

        boolean hasBattery;
        int sleepUntilTick = Integer.MIN_VALUE;
    }

    private final Map<EntityPlayer, PlayerChargeState> states = new WeakHashMap<>();
    private final List<ItemStack> scratchTargets = new ArrayList<>();
    private final List<ItemStack> scratchMonitors = new ArrayList<>();
    private final List<ChargingTarget> scratchDirect = new ArrayList<>();
    private final List<ItemStack> scratchToolboxes = new ArrayList<>();
    private final Map<ItemStack, Boolean> scratchCharging = new IdentityHashMap<>();
    private final Map<ItemStack, ChargingTarget> scratchSeen = new IdentityHashMap<>();

    @SubscribeEvent
    public void onCraft(ItemCraftedEvent event) {
        if (event.player.worldObj.isRemote || !(event.craftMatrix instanceof InventoryCrafting)) return;
        ItemStack[] inputs = MonitorBatteryRecipe.inputs((InventoryCrafting) event.craftMatrix);
        if (inputs == null || !ItemStack.areItemStacksEqual(
            new MonitorBatteryRecipe().getCraftingResult((InventoryCrafting) event.craftMatrix),
            event.crafting)) return;
        ItemStack old = MonitorBattery.remove(inputs[0]);
        if (old == null) return;
        // Consume this remainder before vanilla's container-item pass; automation still uses that pass.
        inputs[0].getTagCompound()
            .removeTag(MonitorBattery.NBT_BATTERY);
        if (!event.player.inventory.addItemStackToInventory(old))
            event.player.dropPlayerItemWithRandomChoice(old, false);
    }

    @SubscribeEvent
    public void onTick(TickEvent.PlayerTickEvent event) {
        EntityPlayer player = event.player;
        if (event.phase != TickEvent.Phase.END || player.worldObj.isRemote) return;
        PlayerChargeState state = states.get(player);
        boolean knownBattery = state != null && state.hasBattery;
        int sleepUntil = state != null ? state.sleepUntilTick : Integer.MIN_VALUE;
        if (!shouldScan(knownBattery, player.ticksExisted, sleepUntil)) return;
        if (state == null) {
            state = new PlayerChargeState();
            states.put(player, state);
        }
        List<ItemStack> targets = scratchTargets;
        List<ItemStack> monitors = scratchMonitors;
        List<ChargingTarget> direct = scratchDirect;
        List<ItemStack> toolboxes = scratchToolboxes;
        Map<ItemStack, Boolean> charging = scratchCharging;
        Map<ItemStack, ChargingTarget> seen = scratchSeen;
        try {
            collect(player.inventory, targets, monitors, true);
            if (Loader.isModLoaded("Baubles")) collectBaubles(player, targets, monitors);
            boolean hasBattery = false;
            for (int i = 0, n = monitors.size(); i < n; i++) {
                if (MonitorBattery.hasBattery(monitors.get(i))) {
                    hasBattery = true;
                    break;
                }
            }
            state.hasBattery = hasBattery;
            if (monitors.isEmpty()) {
                state.sleepUntilTick = Integer.MIN_VALUE;
                return;
            }
            if (player.ticksExisted % 20 == 0) remind(player, monitors);
            if (!hasBattery) {
                state.sleepUntilTick = Integer.MIN_VALUE;
                return;
            }
            for (int i = 0, n = targets.size(); i < n; i++) {
                ItemStack target = targets.get(i);
                if (seen.containsKey(target)) continue;
                if (target.getItem() instanceof ItemGTToolbox) {
                    if (!ToolboxCharging.canCharge(target, player.isSwingInProgress)) continue;
                    toolboxes.add(target);
                }
                ChargingTarget entry = new ChargingTarget(target, 1);
                seen.put(target, entry);
                direct.add(entry);
            }
            // Rotate priority when several terminals share finite caches.
            int monitorCount = monitors.size();
            int first = Math.floorMod(player.ticksExisted, monitorCount);
            boolean anyCharged = false;
            boolean anyRefilled = false;
            for (int i = 0; i < monitorCount; i++) {
                ItemStack monitor = monitors.get((first + i) % monitorCount);
                if (!MonitorBattery.hasBattery(monitor)) continue;
                NBTTagCompound data = MonitorBattery.data(monitor);
                if (player.ticksExisted % 200 == 0 && refill(monitor, data)) anyRefilled = true;
                boolean didCharge = chargeTargets(data, direct, player.ticksExisted);
                if (didCharge) anyCharged = true;
                charging.put(monitor, didCharge);
            }
            // Read contents after all outer-manager battery writes, avoiding a stale handler overwriting the battery.
            if (player.ticksExisted % ToolboxCharging.INTERVAL == 0 && !toolboxes.isEmpty()) {
                boolean hasCharge = false;
                for (int i = 0; i < monitorCount; i++) {
                    ItemStack monitor = monitors.get(i);
                    if (MonitorBattery.hasBattery(monitor) && BatteryCharge.get(MonitorBattery.data(monitor))
                        .signum() > 0) {
                        hasCharge = true;
                        break;
                    }
                }
                if (hasCharge) {
                    int boxStart = ToolboxCharging.firstBox(player.ticksExisted, toolboxes.size());
                    for (int b = 0; b < ToolboxCharging.selectedBoxes(toolboxes.size()); b++) {
                        ToolboxCharging box = new ToolboxCharging(toolboxes.get((boxStart + b) % toolboxes.size()));
                        boolean dirty = false;
                        for (int i = 0; i < monitorCount; i++) {
                            ItemStack monitor = monitors.get((first + i) % monitorCount);
                            if (!MonitorBattery.hasBattery(monitor)) continue;
                            if (chargeTargets(MonitorBattery.data(monitor), box.targets, player.ticksExisted)) {
                                charging.put(monitor, true);
                                anyCharged = true;
                                dirty = true;
                            }
                        }
                        if (dirty) box.save();
                    }
                }
            }
            boolean anyQuietTransition = false;
            for (int i = 0; i < monitorCount; i++) {
                ItemStack monitor = monitors.get(i);
                if (MonitorBattery.hasBattery(monitor)) {
                    NBTTagCompound data = MonitorBattery.data(monitor);
                    updateStatus(data, Boolean.TRUE.equals(charging.get(monitor)));
                    if (BatteryCharge.get(data)
                        .signum() > 0) {
                        int st = data.getInteger("Status");
                        if (st == 2 || st == 3) anyQuietTransition = true;
                    }
                }
            }
            state.sleepUntilTick = nextSleepUntilTick(player.ticksExisted, anyCharged, anyRefilled, anyQuietTransition);
        } finally {
            targets.clear();
            monitors.clear();
            direct.clear();
            toolboxes.clear();
            charging.clear();
            seen.clear();
        }
    }

    static boolean shouldScan(boolean hasInstalledBattery, int tick) {
        return hasInstalledBattery || tick % 20 == 0;
    }

    public static boolean shouldScan(boolean hasInstalledBattery, int tick, int sleepUntilTick) {
        if (!hasInstalledBattery) return tick % IDLE_SLEEP_TICKS == 0;
        return tick >= sleepUntilTick || tick % IDLE_SLEEP_TICKS == 0;
    }

    public static int nextSleepUntilTick(int tick, boolean anyCharged, boolean anyRefilled,
        boolean anyQuietTransition) {
        if (anyCharged || anyRefilled || anyQuietTransition) return tick + 1;
        int mod = Math.floorMod(tick, IDLE_SLEEP_TICKS);
        return tick + (IDLE_SLEEP_TICKS - mod);
    }

    private static boolean chargeTargets(NBTTagCompound data, List<ChargingTarget> targets, int tick) {
        BigDecimal cache = BatteryCharge.get(data);
        int tier = data.getInteger("Tier");
        if (cache.signum() <= 0 || tier < 0 || tier >= GTValues.V.length) return false;
        boolean charging = false;
        int start = targets.isEmpty() ? 0 : Math.floorMod(tick, targets.size());
        for (int j = 0; j < targets.size() && cache.signum() > 0; j++) {
            double received = targets.get((start + j) % targets.size())
                .charge(BatteryCharge.available(cache), tier);
            if (received > 0) {
                cache = cache.subtract(BatteryCharge.value(received))
                    .max(BigDecimal.ZERO);
                charging = true;
            }
        }
        if (charging) BatteryCharge.set(data, cache);
        return charging;
    }

    private static void collect(IInventory inventory, List<ItemStack> targets, List<ItemStack> monitors,
        boolean includeMonitors) {
        if (inventory == null) return;
        for (int i = 0; i < inventory.getSizeInventory(); i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (stack == null) continue;
            if (stack.getItem() instanceof PortableWirelessNetworkMonitor) {
                // InventoryPlayer's last four slots are armour: terminals draw only in bag/baubles.
                if (includeMonitors && (!(inventory instanceof net.minecraft.entity.player.InventoryPlayer) || i < 36))
                    monitors.add(stack);
            } else if (ItemCharging.supports(stack)) targets.add(stack);
        }
    }

    @Optional.Method(modid = "Baubles")
    private static void collectBaubles(EntityPlayer player, List<ItemStack> targets, List<ItemStack> monitors) {
        collect(BaublesApi.getBaubles(player), targets, monitors, true);
    }

    private static boolean refill(ItemStack monitor, NBTTagCompound data) {
        BigDecimal missing = BatteryCharge.missing(data);
        if (missing.signum() <= 0 || !PortableWirelessNetworkMonitor.isMonitorBound(monitor)) return false;
        try {
            UUID owner = UUID.fromString(PortableWirelessNetworkMonitor.getOwnerUUID(monitor));
            BigInteger deduction = ChargeMath.deduction(missing, ResonanceRelief.rates(owner).downlink);
            if (WirelessNetworkManager.addEUToGlobalEnergyMap(owner, deduction.negate())) {
                BatteryCharge.set(data, BatteryCharge.capacity(data));
                return true;
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid saved owner UUID cannot withdraw energy.
        }
        return false;
    }

    private static void updateStatus(NBTTagCompound data, boolean charging) {
        if (BatteryCharge.get(data)
            .signum() <= 0) {
            // Interrupted work stays pending: lack of energy must never count as a quiet completion.
            data.setInteger("Status", charging || data.getInteger("Status") == 2 ? 2 : 0);
            data.setInteger("Quiet", 0);
            return;
        }
        if (charging) {
            data.setInteger("Status", 2);
            data.setInteger("Quiet", 0);
        } else {
            int status = data.getInteger("Status");
            if (status == 2 || status == 3) {
                int quiet = data.getInteger("Quiet") + 1;
                data.setInteger("Quiet", quiet);
                data.setInteger("Status", ChargeMath.quietStatus(quiet));
            } else data.setInteger("Status", 1);
        }
    }

    private static void remind(EntityPlayer player, List<ItemStack> monitors) {
        // Any installed battery demonstrates that the player already knows this feature.
        for (ItemStack monitor : monitors) {
            if (MonitorBattery.hasBattery(monitor)) return;
        }
        InventoryHintReminder
            .remind(player, "GTSWNChargeHintCount", "GTSWNMonitorHeldTicks", "gtswn.chat.monitor.charging_hint");
    }
}
