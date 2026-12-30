// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumBusTarget;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.gtswn.network.GTSWNPacketHandler;
import com.miaokatze.gtswn.network.PacketQuantumTerminalSwapBus;

import appeng.tile.networking.TileCableBus;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Intercepts terminal bus placement and controlled core removal before AE2 part interaction. */
public class QuantumTerminalBusSwapHandler {

    private boolean interceptedBlockClick;

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (!event.entityPlayer.worldObj.isRemote) return;
        if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_AIR) {
            if (interceptedBlockClick) {
                interceptedBlockClick = false;
                event.setCanceled(true);
            }
            return;
        }
        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || event.face < 0 || event.face >= 6) return;
        EntityPlayer player = event.entityPlayer;
        if (GTSimpleWirelessNetwork.proxy.isQuantumIncorporationMode()) {
            return;
        }
        ItemStack held = player.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemNetworkQuantumTerminal)) {
            return;
        }
        if (QuantumIncorporationClientState.registered(player.worldObj, event.x, event.y, event.z)) return;
        TileEntity clicked = player.worldObj.getTileEntity(event.x, event.y, event.z);
        boolean removeCore = player.isSneaking();
        if (removeCore) {
            if (QuantumNodePart.find(clicked) == null) return;
        } else {
            if (!ItemNetworkQuantumTerminal.isBound(held)) return;
            QuantumBusTarget target = QuantumBusTarget
                .resolvePlacement(player.worldObj, event.x, event.y, event.z, event.face);
            if (target != null && target.bus == null) return; // Let C08 place a new multipart host.
            if (target == null && !(clicked instanceof TileCableBus)) return;
        }
        // Minecraft can fall through to another use-item event after the block event is canceled.
        interceptedBlockClick = true;
        event.setCanceled(true);
        GTSWNPacketHandler.NETWORK
            .sendToServer(new PacketQuantumTerminalSwapBus(event.x, event.y, event.z, event.face, removeCore));
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) interceptedBlockClick = false;
    }

    public static QuantumBusTarget previewTarget(EntityPlayer player, ItemStack held, int x, int y, int z, int side) {
        if (QuantumIncorporationClientState.registered(player.worldObj, x, y, z)) return null;
        QuantumBusTarget target = QuantumBusTarget.resolvePlacement(player.worldObj, x, y, z, side);
        return target != null
            && !QuantumIncorporationClientState.registered(player.worldObj, target.x, target.y, target.z)
            && target.canEdit(player, side, held)
            && target.supportsCenter() ? target : null;
    }
}
