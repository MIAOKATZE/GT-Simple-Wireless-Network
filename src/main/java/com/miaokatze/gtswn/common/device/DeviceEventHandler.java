// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.device;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ChunkEvent;

import com.miaokatze.gtswn.common.baubles.TerminalBaubles;
import com.miaokatze.gtswn.common.items.ItemDeviceInfoTerminal;
import com.miaokatze.gtswn.common.util.LinkLossRates;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.network.GTSWNPacketHandler;
import com.miaokatze.gtswn.network.PacketSyncLinkLossRates;
import com.miaokatze.gtswn.network.PacketSyncWirelessStorageSettings;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** 设备信息终端事件处理器（阶段 B，双总线注册见 CommonProxy）。 */
public class DeviceEventHandler {

    @SubscribeEvent
    public void onLinkQueueTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) com.miaokatze.gtswn.network.DeviceLinkActionQueue.tick();
    }

    /** Main inventory + optional Baubles reconciliation once per second; no world/history scan. */
    @SubscribeEvent
    public void onHeldTerminalInventoryTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.worldObj.isRemote
            || event.player.worldObj.getTotalWorldTime() % 20 != 0
            || !(event.player instanceof net.minecraft.entity.player.EntityPlayerMP)) return;
        net.minecraft.server.MinecraftServer server = net.minecraft.server.MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager()
            .func_152612_a(event.player.getCommandSenderName()) != event.player) return;
        DeviceTerminalDataStore.synchronizeHeldTerminals(
            event.player.getUniqueID(),
            collectHeldTerminalIds(event.player.inventory.mainInventory, TerminalBaubles.inventory(event.player)));
        TerminalLinkSettings.observeCombinedHint((net.minecraft.entity.player.EntityPlayerMP) event.player);
    }

    /** Guard server vanilla interaction before block activation; custom travel remains packet24-only. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onVisualVanillaInteraction(PlayerInteractEvent event) {
        if (event.world.isRemote || !(event.entityPlayer instanceof net.minecraft.entity.player.EntityPlayerMP)
            || (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_AIR
                && event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK))
            return;
        net.minecraft.entity.player.EntityPlayerMP player = (net.minecraft.entity.player.EntityPlayerMP) event.entityPlayer;
        if (com.miaokatze.gtswn.network.DeviceTerminalVisualActionQueue
            .shouldConsumeVanillaUse(player, player.getHeldItem())) {
            event.useBlock = cpw.mods.fml.common.eventhandler.Event.Result.DENY;
            event.useItem = cpw.mods.fml.common.eventhandler.Event.Result.DENY;
            event.setCanceled(true);
        }
    }

    /**
     * 方块放置事件：可工作 GT 机器 → 登记（owner=放置者，localName=机器本地名）；
     * 放置者背包（含热栏）内的设备信息终端逐台自动绑定该机器。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onBlockPlace(BlockEvent.PlaceEvent event) {
        if (event.world.isRemote) {
            return;
        }
        // GT5U ItemMachines.placeBlockAt 在 PlaceEvent 前已同步挂载 MTE，此处可直接判别（D1）
        TileEntity te = event.world.getTileEntity(event.x, event.y, event.z);
        if (event.player instanceof net.minecraft.entity.player.EntityPlayerMP)
            com.miaokatze.gtswn.network.DeviceLinkActionQueue
                .placed((net.minecraft.entity.player.EntityPlayerMP) event.player, event.world, te);
        IMetaTileEntity mte = te instanceof IGregTechTileEntity ? ((IGregTechTileEntity) te).getMetaTileEntity() : null;
        if (!DeviceMachineTypes.isWorkingMachine(mte)) {
            return;
        }
        int dim = event.world.provider.dimensionId;
        String key = DeviceRegistryData.makeKey(dim, event.x, event.y, event.z);
        String localName = mte.getLocalName();
        // 登记 / 覆盖（重放同位机器刷新 owner 与显示名，幂等）
        DeviceRegistryData.get(event.world)
            .registerPlacement(key, event.player.getUniqueID(), localName, ((IGregTechTileEntity) te).getMetaTileID());
        // 放置者背包内的终端逐台自动绑定 + 轻提示（同时补登记活跃索引，覆盖会话内新获得终端）
        DeviceTerminalDataStore store = DeviceTerminalDataStore.get(event.world);
        byte powerType = DeviceMachineTypes.isGeneratorMachine(mte) ? DeviceTerminalDataStore.POWER_TYPE_GENERATE
            : DeviceTerminalDataStore.POWER_TYPE_CONSUME;
        for (UUID terminalId : collectTerminalIds(event.player)) {
            // Explicit profiles have fixed source imports; automatic placement must not silently expand them.
            com.miaokatze.gtswn.common.monitoring.MonitoringProfiles profiles = com.miaokatze.gtswn.common.monitoring.MonitoringProfiles
                .get(event.world);
            if (profiles.profileForTerminal(terminalId) != null
                || !profiles.canModify(event.player.getUniqueID(), terminalId)) continue;
            DeviceTerminalDataStore.ensureActiveTerminal(event.player.getUniqueID(), terminalId);
            DeviceTerminalDataStore.AddResult result = store.addBinding(
                terminalId,
                key,
                localName,
                dim,
                event.x,
                event.y,
                event.z,
                powerType,
                ((IGregTechTileEntity) te).getMetaTileID(),
                DeviceMachineIdentity.linkNodeType(mte),
                DevicePowerCapabilities.capabilityMask(mte));
            switch (result) {
                case SUCCESS:
                    sendMessage(event.player, "gtswn.device.chat.auto_bound", localName);
                    break;
                case LIMIT_REACHED:
                    sendMessage(event.player, "gtswn.device.chat.limit", Config.deviceTerminalMaxMachines);
                    break;
                case ALREADY_BOUND:
                default:
                    // 已绑定：静默（重复放置常见，避免刷屏）
                    break;
            }
        }
    }

    /**
     * 方块破坏事件：已登记机器 → 登记表出册 + 遍历所有终端删除该键（version++）。
     * 只在确系已登记时级联，普通方块破坏零开销。
     */
    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.world.isRemote) {
            return;
        }
        TileEntity removedTile = event.world.getTileEntity(event.x, event.y, event.z);
        if (removedTile instanceof IGregTechTileEntity) {
            DeviceFlowMonitor.forget(((IGregTechTileEntity) removedTile).getMetaTileEntity());
        }
        String key = DeviceRegistryData.makeKey(event.world.provider.dimensionId, event.x, event.y, event.z);
        DeviceRegistryData registry = DeviceRegistryData.get(event.world);
        if (registry.unregister(key)) {
            DeviceTerminalDataStore.get(event.world)
                .removeKeyFromAll(key);
        }
    }

    /** Loaded chunk lifecycle releases watched machine references immediately. No other chunks are queried. */
    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload event) {
        if (event.world.isRemote || !DeviceFlowMonitor.hasTracked()) return;
        for (Object tile : event.getChunk().chunkTileEntityMap.values()) {
            if (tile instanceof IGregTechTileEntity)
                DeviceFlowMonitor.forget(((IGregTechTileEntity) tile).getMetaTileEntity());
        }
    }

    /**
     * 玩家登录：扫描背包（含热栏）和已初始化的饰品终端，登记活跃索引。
     */
    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.player.worldObj.isRemote) {
            return;
        }
        Set<UUID> ids = collectTerminalIds(event.player);
        ids.addAll(
            collectHeldTerminalIds(event.player.inventory.mainInventory, TerminalBaubles.inventory(event.player)));
        DeviceTerminalDataStore.onPlayerLoggedIn(event.player.getUniqueID(), ids);
        if (event.player instanceof EntityPlayerMP player) {
            com.miaokatze.gtswn.network.DeviceLinkActionQueue.syncSettings(player);
            GTSWNPacketHandler.NETWORK.sendTo(new PacketSyncLinkLossRates(LinkLossRates.configured()), player);
            PacketSyncWirelessStorageSettings.sendTo(player);
            TerminalLinkSettings.observeCombinedHint(player);
        }
    }

    /**
     * 玩家登录出：移除活跃索引（无人持有的终端停止采样；扫描状态由阶段 C 登出清理接管）。
     */
    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.player.worldObj.isRemote) {
            return;
        }
        DeviceTerminalDataStore.onPlayerLoggedOut(event.player.getUniqueID());
        com.miaokatze.gtswn.network.DeviceLinkActionQueue.onLogout(event.player.getUniqueID());
    }

    /** Read-only holder union. Wearing/using a terminal, not this reconciliation, initializes its identity. */
    static Set<UUID> collectHeldTerminalIds(ItemStack[] mainInventory, IInventory baubles) {
        Set<UUID> ids = null;
        for (ItemStack stack : mainInventory) ids = collectHeldTerminalId(ids, stack);
        if (baubles != null) for (int slot = 0; slot < baubles.getSizeInventory(); slot++) {
            ids = collectHeldTerminalId(ids, baubles.getStackInSlot(slot));
        }
        return ids == null ? Collections.emptySet() : ids;
    }

    private static Set<UUID> collectHeldTerminalId(Set<UUID> ids, ItemStack stack) {
        if (stack != null && stack.getItem() instanceof ItemDeviceInfoTerminal) {
            UUID id = ItemDeviceInfoTerminal.readTerminalId(stack);
            if (id != null) {
                if (ids == null) ids = new LinkedHashSet<>();
                ids.add(id);
            }
        }
        return ids;
    }

    /**
     * 收集玩家背包（含热栏 0-8，1.7.10 无副手）内全部终端实例 UUID。
     * 服务端调用：首用终端会现场生成并写入 DIT_UUID。
     */
    private static Set<UUID> collectTerminalIds(EntityPlayer player) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (ItemStack stack : player.inventory.mainInventory) {
            if (stack != null && stack.getItem() instanceof ItemDeviceInfoTerminal) {
                ids.add(ItemDeviceInfoTerminal.getOrCreateTerminalId(stack));
            }
        }
        return ids;
    }

    /** 服务端向玩家发送本地化聊天提示（仅服务端调用） */
    private static void sendMessage(EntityPlayer player, String key, Object... args) {
        player.addChatMessage(new ChatComponentTranslation(key, args));
    }
}
