// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import java.util.Iterator;

import net.minecraft.world.ChunkPosition;
import net.minecraft.world.World;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.ExplosionEvent;
import net.minecraftforge.event.world.WorldEvent;

import appeng.util.InventoryAdaptor;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

public class QuantumIncorporationEvents {

    private long lastErrorTick = Long.MIN_VALUE;

    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!QuantumIncorporationRegistry.hasActiveWorlds()) return;
        for (World world : QuantumIncorporationRegistry.activeWorldsSnapshot()) {
            try {
                QuantumIncorporationRegistry.getRaw(world)
                    .tick(world);
            } catch (RuntimeException failure) {
                long now = world.getTotalWorldTime();
                if (lastErrorTick == Long.MIN_VALUE || now - lastErrorTick >= 200) {
                    lastErrorTick = now;
                    com.miaokatze.gtswn.main.GTSimpleWirelessNetwork.LOG.error("[量子并入] 维护异常", failure);
                }
            }
        }
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload event) {
        if (!event.world.isRemote) {
            QuantumTileLifecycle.worldUnloading(event.world);
            QuantumIncorporationRegistry.onWorldUnloaded(event.world);
            QuantumIncorporationRegistry.getRaw(event.world)
                .unload();
            int dim = event.world.provider.dimensionId;
            QuantumNetworkStatsCache.onWorldUnload(dim);
            QuantumNetworkData.onWorldUnload(dim);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void releaseInventoryAdaptors(WorldEvent.Unload event) {
        // AE expires its one-tick cache on the next lookup, which may never occur on an idle server.
        if (!event.world.isRemote) InventoryAdaptor.clearCache();
        com.miaokatze.gtswn.common.util.SavedDataUtil.evict(event.world);
    }

    @SubscribeEvent
    public void load(WorldEvent.Load event) {
        if (!event.world.isRemote) {
            QuantumTileLifecycle.worldLoaded(event.world);
            QuantumIncorporationRegistry.onWorldLoaded(event.world);
        }
    }

    @SubscribeEvent
    public void chunkLoad(ChunkEvent.Load event) {
        if (event.world == null || event.world.isRemote || !QuantumIncorporationRegistry.hasActiveWorlds()) return;
        int cx = event.getChunk().xPosition;
        int cz = event.getChunk().zPosition;
        QuantumIncorporationRegistry.onAnchorChunkLoaded(event.world.provider.dimensionId, cx, cz);
        QuantumIncorporationRegistry.onLocalChunkLoaded(event.world, cx, cz);
    }

    @SubscribeEvent
    public void explosion(ExplosionEvent.Detonate event) {
        if (event.world.isRemote) return;
        Iterator<ChunkPosition> iterator = event.getAffectedBlocks()
            .iterator();
        while (iterator.hasNext()) {
            ChunkPosition pos = iterator.next();
            if (QuantumIncorporationRegistry.isIncorporated(event.world, pos.chunkPosX, pos.chunkPosY, pos.chunkPosZ))
                iterator.remove();
        }
    }
}
