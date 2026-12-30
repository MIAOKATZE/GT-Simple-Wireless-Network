// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.cubicchunks;

import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.MinecraftForge;

import com.cardinalstar.cubicchunks.api.event.CubeEvent;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationIdentity;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationVisualSync;
import com.miaokatze.gtswn.common.quantum.QuantumTileLifecycle;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** Cubes can depart while their column remains resident. Mark unload before AE2 invalidates hosts. */
public final class QuantumCubeEvents {

    public static void register() {
        MinecraftForge.EVENT_BUS.register(new QuantumCubeEvents());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void unload(CubeEvent.Unload event) {
        if (!event.world.isRemote) presence(
            event.cube.getTileEntityMap()
                .values(),
            false);
    }

    @SubscribeEvent
    public void load(CubeEvent.Load event) {
        if (!event.world.isRemote) presence(
            event.cube.getTileEntityMap()
                .values(),
            true);
    }

    private static void presence(Iterable<TileEntity> tiles, boolean loaded) {
        boolean dirty = false;
        for (TileEntity tile : tiles) {
            if (loaded) QuantumTileLifecycle.loaded(tile);
            else QuantumTileLifecycle.unloaded(tile);
            if (!dirty && tile instanceof QuantumIncorporationIdentity identity
                && !identity.gtswn$getIncorporationIdentity()
                    .isEmpty()) {
                QuantumIncorporationVisualSync.changed(tile.getWorldObj(), tile.xCoord, tile.yCoord, tile.zCoord);
                dirty = true;
            }
        }
    }
}
