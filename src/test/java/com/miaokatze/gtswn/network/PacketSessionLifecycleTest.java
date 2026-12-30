// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import static org.junit.Assert.*;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.network.INetHandler;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.management.ServerConfigurationManager;

import org.junit.Test;

import com.miaokatze.gtswn.common.device.DeviceTerminalRequestQueue;
import com.miaokatze.gtswn.common.util.PlayerRequestQueue;
import com.miaokatze.gtswn.common.util.ServerTickTaskQueue;

import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;

public class PacketSessionLifecycleTest {

    private static final class Player extends EntityPlayerMP {

        UUID id;

        private Player() {
            super(null, null, null, null);
        }

        @Override
        public UUID getUniqueID() {
            return id;
        }

        @Override
        public String getCommandSenderName() {
            return "same-player";
        }

        @Override
        public ItemStack getHeldItem() {
            throw new AssertionError("A cancelled or stale request must not inspect inventory");
        }
    }

    private static Object allocate(Class<?> type) throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        Field field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return unsafe.getMethod("allocateInstance", Class.class)
            .invoke(field.get(null), type);
    }

    private static Player player(UUID id) throws Exception {
        Player player = (Player) allocate(Player.class);
        player.id = id;
        return player;
    }

    private static Object field(Class<?> owner, Object instance, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }

    private static Object job(Class<?> owner, EntityPlayerMP player) throws Exception {
        String nested = owner == PacketTerminalGesture.class || owner == PacketRequestQuantumReveal.class ? "Request"
            : "Job";
        Object job = allocate(Class.forName(owner.getName() + "$" + nested));
        Field field = job.getClass()
            .getDeclaredField("player");
        field.setAccessible(true);
        field.set(job, player);
        return job;
    }

    @SuppressWarnings("unchecked")
    @Test
    public void quantumLogoutDiscardsOnlyTheDepartingEntityAndStopReleasesAllPendingActions() throws Exception {
        UUID shared = UUID.randomUUID();
        Player departing = player(shared), replacement = player(shared);
        for (Class<?> owner : new Class<?>[] { PacketQuantumIncorporation.class, PacketRequestQuantumReveal.class,
            PacketTerminalGesture.class, PacketSetQuantumNetworkColor.class }) {
            Method clear = owner.getMethod("clearServerState");
            Map<UUID, Object> pending = (Map<UUID, Object>) field(owner, null, "PENDING");
            clear.invoke(null);
            try {
                Object oldJob = job(owner, departing);
                Object newJob = job(owner, replacement);
                Object listener = Class.forName(owner.getName() + "$Drain")
                    .getDeclaredConstructor()
                    .newInstance();
                Method logout = listener.getClass()
                    .getMethod("logout", PlayerEvent.PlayerLoggedOutEvent.class);
                pending.put(shared, newJob);
                logout.invoke(listener, new PlayerEvent.PlayerLoggedOutEvent(departing));
                assertSame(newJob, pending.get(shared));
                pending.put(shared, oldJob);
                logout.invoke(listener, new PlayerEvent.PlayerLoggedOutEvent(departing));
                assertTrue(pending.isEmpty());
                pending.put(shared, newJob);
                clear.invoke(null);
                assertTrue(pending.isEmpty());
            } finally {
                clear.invoke(null);
            }
        }
    }

    @SuppressWarnings("unchecked")
    @Test
    public void aDepartedPlayersCancellationCannotClearAReplacementCharge() throws Exception {
        UUID id = UUID.randomUUID();
        Player departing = player(id);
        Object cancellation = job(PacketTerminalGesture.class, departing);
        Field action = cancellation.getClass()
            .getDeclaredField("action");
        action.setAccessible(true);
        action.setInt(cancellation, PacketTerminalGesture.CANCEL_REVEAL);
        Object replacementCharge = allocate(Class.forName(PacketTerminalGesture.class.getName() + "$Charge"));
        Map<UUID, Object> charges = (Map<UUID, Object>) field(PacketTerminalGesture.class, null, "CHARGES");
        Method handle = PacketTerminalGesture.class.getDeclaredMethod("handle", cancellation.getClass());
        handle.setAccessible(true);
        PacketTerminalGesture.clearServerState();
        try {
            charges.put(id, replacementCharge);
            handle.invoke(null, cancellation);
            assertSame(replacementCharge, charges.get(id));
        } finally {
            PacketTerminalGesture.clearServerState();
        }
    }

    @Test
    public void aDepartedPlayersMigrationCancelCannotAdvanceTheNextConnectionsSessionBarrier() throws Exception {
        Player departing = player(UUID.randomUUID());
        PacketQuantumMigration.Request cancellation = new PacketQuantumMigration.Request(
            departing,
            new PacketQuantumMigration(PacketQuantumMigration.CANCEL, Long.MAX_VALUE, 0, 0, 0));
        Method handle = PacketQuantumMigration.class.getDeclaredMethod("handle", PacketQuantumMigration.Request.class);
        handle.setAccessible(true);
        PacketQuantumMigration.clearServerState();
        try {
            handle.invoke(null, cancellation);
            assertTrue(((Map<?, ?>) field(PacketQuantumMigration.class, null, "LAST_SESSION")).isEmpty());
        } finally {
            PacketQuantumMigration.clearServerState();
        }
    }

    @Test
    public void lateCancelCannotMaskTheCurrentConnectionsMigrationCancel() throws Exception {
        checkMigrationReconnect(false);
    }

    @Test
    public void lateLogoutCannotDiscardTheCurrentConnectionsMigrationInboxOrBarrier() throws Exception {
        checkMigrationReconnect(true);
    }

    private static MessageContext connection(Player player) throws Exception {
        NetHandlerPlayServer handler = new NetHandlerPlayServer(null, new NetworkManager(false) {

            @Override
            public boolean isChannelOpen() {
                return true;
            }
        }, player);
        Constructor<MessageContext> context = MessageContext.class
            .getDeclaredConstructor(INetHandler.class, Side.class);
        context.setAccessible(true);
        return context.newInstance(handler, Side.SERVER);
    }

    private static void checkMigrationReconnect(boolean logoutBeforeDrain) throws Exception {
        Player old = player(UUID.randomUUID()), current = player(old.id);
        MessageContext previous = connection(old), replacement = connection(current);
        DedicatedServer server = (DedicatedServer) allocate(DedicatedServer.class);
        DedicatedPlayerList manager = (DedicatedPlayerList) allocate(DedicatedPlayerList.class);
        Field players = ServerConfigurationManager.class.getDeclaredField("playerEntityList");
        players.setAccessible(true);
        players.set(manager, Collections.singletonList(current));
        server.func_152361_a(manager);
        Field singleton = MinecraftServer.class.getDeclaredField("mcServer");
        singleton.setAccessible(true);
        Object saved = singleton.get(null);
        PacketQuantumMigration.Handler handler = new PacketQuantumMigration.Handler();
        PacketQuantumMigration.Drain drain = new PacketQuantumMigration.Drain();
        ServerTickTaskQueue.clearTasks();
        PacketQuantumMigration.clearServerState();
        try {
            singleton.set(null, server);
            handler.onMessage(new PacketQuantumMigration(PacketQuantumMigration.CANCEL, 5, 0, 0, 0), replacement);
            if (logoutBeforeDrain) {
                drain.logout(new PlayerEvent.PlayerLoggedOutEvent(old));
            } else {
                handler.onMessage(
                    new PacketQuantumMigration(PacketQuantumMigration.CANCEL, Long.MAX_VALUE, 0, 0, 0),
                    previous);
            }
            ServerTickTaskQueue.drainEnd();
            Map<?, ?> barriers = (Map<?, ?>) field(PacketQuantumMigration.class, null, "LAST_SESSION");
            assertEquals(1, barriers.size());
            assertEquals(5L, barriers.get(current.playerNetServerHandler));
            drain.logout(new PlayerEvent.PlayerLoggedOutEvent(old));
            // A replay and a same-batch cancellation must both stop BEGIN before it reaches the held stack.
            handler.onMessage(new PacketQuantumMigration(PacketQuantumMigration.BEGIN, 5, 0, 0, 0), replacement);
            ServerTickTaskQueue.drainEnd();
            handler.onMessage(new PacketQuantumMigration(PacketQuantumMigration.BEGIN, 6, 0, 0, 0), replacement);
            handler.onMessage(new PacketQuantumMigration(PacketQuantumMigration.CANCEL, 6, 0, 0, 0), replacement);
            ServerTickTaskQueue.drainEnd();
            assertEquals(6L, barriers.get(current.playerNetServerHandler));
            drain.logout(new PlayerEvent.PlayerLoggedOutEvent(current));
            assertTrue(barriers.isEmpty());
        } finally {
            singleton.set(null, saved);
            PacketQuantumMigration.clearServerState();
            ServerTickTaskQueue.clearTasks();
        }
    }

    @Test
    public void deviceVisualAndFactoryActionsNeverAttachToAReplacementEntityWithTheSameProfile() throws Exception {
        UUID id = UUID.randomUUID();
        Player original = player(id), replacement = player(id);
        Class<?> pending = Class.forName(DeviceTerminalVisualActionQueue.class.getName() + "$Pending");
        Method belongs = pending.getDeclaredMethod("belongsTo", EntityPlayerMP.class);
        belongs.setAccessible(true);
        for (Class<?> messageType : new Class<?>[] { PacketDeviceTerminalVisualAction.class,
            PacketEngineeringDeviceAction.class }) {
            Constructor<?> constructor = pending.getDeclaredConstructor(EntityPlayerMP.class, messageType);
            constructor.setAccessible(true);
            Object message = allocate(messageType);
            Object action = constructor.newInstance(original, message);
            assertTrue((Boolean) belongs.invoke(action, original));
            assertFalse((Boolean) belongs.invoke(action, replacement));
            assertFalse((Boolean) belongs.invoke(action, new Object[] { null }));
        }
    }

    private static Collection<?> queued(Object queue) throws Exception {
        return (Collection<?>) field(PlayerRequestQueue.class, queue, "pending");
    }

    @Test
    public void deviceStopAndLogoutReleaseInheritedRequestsNotOnlyDeliveryMetadata() throws Exception {
        DeviceTerminalRequestQueue.clear();
        Object queue = field(DeviceTerminalRequestQueue.class, null, "INSTANCE");
        Player departing = player(UUID.randomUUID()), replacement = player(departing.id);
        try {
            DeviceTerminalRequestQueue.enqueue(departing);
            DeviceTerminalRequestQueue.enqueue(replacement);
            assertEquals(2, queued(queue).size());
            DeviceTerminalRequestQueue.onPlayerLoggedOut(departing);
            assertEquals(1, queued(queue).size());
            DeviceTerminalRequestQueue.clear();
            assertTrue(queued(queue).isEmpty());
            DeviceTerminalRequestQueue.enqueue(replacement);
            assertEquals(1, queued(queue).size());
        } finally {
            DeviceTerminalRequestQueue.clear();
        }
    }

    @Test
    public void safetyResetAlsoDropsPendingIntentsAndReopensAdmission() throws Exception {
        Object queue = field(PacketSetQuantumNetworkSafety.class, null, "QUEUE");
        Method enqueue = queue.getClass()
            .getDeclaredMethod("enqueue", EntityPlayerMP.class, PacketSetQuantumNetworkSafety.class);
        enqueue.setAccessible(true);
        Player player = player(UUID.randomUUID());
        PacketSetQuantumNetworkSafety.clearContexts();
        try {
            enqueue.invoke(queue, player, new PacketSetQuantumNetworkSafety());
            assertEquals(1, queued(queue).size());
            PacketSetQuantumNetworkSafety.clearContexts();
            assertTrue(queued(queue).isEmpty());
            enqueue.invoke(queue, player, new PacketSetQuantumNetworkSafety());
            assertEquals(1, queued(queue).size());
            new PacketSetQuantumNetworkSafety.Drain().logout(new PlayerEvent.PlayerLoggedOutEvent(player));
            assertTrue(queued(queue).isEmpty());
        } finally {
            PacketSetQuantumNetworkSafety.clearContexts();
        }
    }
}
