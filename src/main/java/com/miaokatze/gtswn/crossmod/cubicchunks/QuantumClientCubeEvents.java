// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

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
