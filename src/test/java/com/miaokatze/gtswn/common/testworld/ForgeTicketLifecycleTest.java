// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;

import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.ForgeChunkManager.LoadingCallback;
import net.minecraftforge.common.ForgeChunkManager.Ticket;

import org.junit.Test;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.ImmutableBiMap;
import com.google.common.collect.Multimap;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import cpw.mods.fml.common.DummyModContainer;
import cpw.mods.fml.common.LoadController;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModMetadata;
import sun.misc.Unsafe;

public class ForgeTicketLifecycleTest {

    @Test
    @SuppressWarnings("unchecked")
    public void bootstrapEnablesForgeRequestsAndReleasesOnlyTestRunTicketsOnReload() throws Exception {
        Unsafe unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        Loader loader = (Loader) unsafe.allocateInstance(Loader.class);
        LoadController controller = (LoadController) unsafe.allocateInstance(LoadController.class);
        WorldServer world = (WorldServer) unsafe.allocateInstance(WorldServer.class);
        GTSimpleWirelessNetwork mod = new GTSimpleWirelessNetwork();
        String id = GTSimpleWirelessNetwork.MODID;
        ModMetadata metadata = new ModMetadata();
        metadata.modId = id;
        field(Loader.class, "modController").set(loader, controller);
        field(LoadController.class, "modObjectList")
            .set(controller, ImmutableBiMap.of(new DummyModContainer(metadata), mod));

        Field instance = field(Loader.class, "instance");
        Field limit = field(ForgeChunkManager.class, "defaultMaxCount");
        Object previousLoader = instance.get(null);
        int previousLimit = limit.getInt(null);
        GTSimpleWirelessNetwork previousMod = GTSimpleWirelessNetwork.instance;
        Map<String, LoadingCallback> callbacks = (Map<String, LoadingCallback>) field(
            ForgeChunkManager.class,
            "callbacks").get(null);
        Map<World, Multimap<String, Ticket>> worlds = (Map<World, Multimap<String, Ticket>>) field(
            ForgeChunkManager.class,
            "tickets").get(null);
        LoadingCallback previousCallback = callbacks.remove(id);
        try {
            instance.set(null, loader);
            limit.setInt(null, 4);
            worlds.put(world, ArrayListMultimap.create());
            GTSimpleWirelessNetwork.instance = mod;
            new TestLabBootstrap().init();
            Ticket guard = request(mod, world);
            guard.getModData()
                .setString("miaoOwner", "GTSWNTestRun");
            Ticket auxiliary = request(mod, world);
            auxiliary.getModData()
                .setBoolean("GTSWNTestRun", true);
            Ticket unrelated = request(mod, world);
            callbacks.get(id)
                .ticketsLoaded(Arrays.asList(guard, auxiliary, unrelated), world);
            assertEquals(
                Arrays.asList(unrelated),
                worlds.get(world)
                    .get(id));
        } finally {
            worlds.remove(world);
            if (previousCallback == null) callbacks.remove(id);
            else callbacks.put(id, previousCallback);
            GTSimpleWirelessNetwork.instance = previousMod;
            limit.setInt(null, previousLimit);
            instance.set(null, previousLoader);
        }
    }

    private static Ticket request(GTSimpleWirelessNetwork mod, WorldServer world) {
        Ticket ticket = ForgeChunkManager.requestTicket(mod, world, ForgeChunkManager.Type.NORMAL);
        assertNotNull(ticket);
        return ticket;
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field result = type.getDeclaredField(name);
        result.setAccessible(true);
        return result;
    }
}
