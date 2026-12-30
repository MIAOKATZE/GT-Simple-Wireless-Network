// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.cubicchunks;

import net.minecraftforge.common.MinecraftForge;

import com.cardinalstar.cubicchunks.api.event.CubeEvent;
import com.miaokatze.gtswn.client.QuantumIncorporationClientState;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** Column snapshots survive vertical watch transitions, tile object references do not. */
public final class QuantumClientCubeEvents {

    public static void register() {
        MinecraftForge.EVENT_BUS.register(new QuantumClientCubeEvents());
    }

    @SubscribeEvent
    public void unload(CubeEvent.Unload event) {
        if (event.world.isRemote) presence(event, false);
    }

    @SubscribeEvent
    public void load(CubeEvent.Load event) {
        if (event.world.isRemote) presence(event, true);
    }

    private static void presence(CubeEvent event, boolean loaded) {
        QuantumIncorporationClientState
            .cubePresence(event.world, event.pos.getX(), event.pos.getY(), event.pos.getZ(), loaded);
    }
}
