// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.network;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumControllerIdentity;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumNetworkMigration;
import com.miaokatze.gtswn.common.quantum.QuantumTerminalAccess;
import com.miaokatze.gtswn.common.util.PlayerRequestQueue;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import appeng.tile.networking.TileController;
import appeng.util.LookDirection;
import appeng.util.Platform;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** All state and world access stay on the server END tick, including cancellation. */
public final class PacketQuantumMigration implements IMessage {

    public static final int REQUIRED_TICKS = 300;
    public static final int BEGIN = 0;
    public static final int HOLD = 1;
    public static final int CANCEL = 2;
    public static final int COMPLETE = 3;
    // An entity owns its intents and charge. Only the replay barrier survives respawn on the same connection.
    private static final Map<EntityPlayerMP, Inbox> PENDING = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final Map<EntityPlayerMP, Charge> CHARGES = new IdentityHashMap<>();
    private static final Map<NetHandlerPlayServer, Long> LAST_SESSION = new IdentityHashMap<>();
    private static final QuantumMigrationAnnouncements ANNOUNCEMENTS = new QuantumMigrationAnnouncements();
    private static long serverTick;
    int action = -1;
    long session;
    int x, y, z;

    public PacketQuantumMigration() {}

    public PacketQuantumMigration(int action, long session, int x, int y, int z) {
        this.action = action;
        this.session = session;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** Server stop also runs for integrated worlds, whose static fields otherwise outlive the save. */
    public static void clearServerState() {
        PENDING.clear();
        CHARGES.clear();
        LAST_SESSION.clear();
        ANNOUNCEMENTS.clear();
        serverTick = 0;
    }

    @Override
    public void fromBytes(ByteBuf buffer) {
        action = -1;
        if (buffer.readableBytes() != 21) return;
        int candidate = buffer.readUnsignedByte();
        session = buffer.readLong();
        x = buffer.readInt();
        y = buffer.readInt();
        z = buffer.readInt();
        if (candidate <= COMPLETE && session > 0) action = candidate;
    }

    @Override
    public void toBytes(ByteBuf buffer) {
        buffer.writeByte(action);
        buffer.writeLong(session);
        buffer.writeInt(x);
        buffer.writeInt(y);
        buffer.writeInt(z);
    }

    private static final Drain SELF_DRAIN = new Drain();
    private static final com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue.Trigger DRAIN_TRIGGER = new com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue.Trigger(
        () -> SELF_DRAIN.tick(com.miaokatze.gtswn.common.util.ServerTickTaskQueue.END_EVENT),
        () -> !CHARGES.isEmpty() || !PENDING.isEmpty());

    /** Detach a whole batch so cancellation and its queued intents share the same cutoff. */
    private static Inbox[] takePending() {
        synchronized (PENDING) {
            Inbox[] batch = PENDING.values()
                .toArray(new Inbox[0]);
            PENDING.clear();
            return batch;
        }
    }

    public static class Handler implements IMessageHandler<PacketQuantumMigration, IMessage> {

        @Override
        public IMessage onMessage(PacketQuantumMigration message, MessageContext context) {
            EntityPlayerMP player = context.getServerHandler().playerEntity;
            if (player != null && message.action >= BEGIN && message.action <= COMPLETE && message.session > 0) {
                synchronized (PENDING) {
                    PENDING.computeIfAbsent(player, ignored -> new Inbox())
                        .add(new Request(player, message));
                }
                DRAIN_TRIGGER.arm();
            }
            return null;
        }
    }

    public static class Drain {

        public void tick(TickEvent.ServerTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            serverTick++;
            if (serverTick % 20 == 0) ANNOUNCEMENTS.expire(System.nanoTime());
            // Drain intents before validating/committing, so a same-tick CANCEL always wins.
            for (Inbox inbox : takePending()) {
                Request cancellation = inbox.pollCancellation();
                if (cancellation != null) handle(cancellation);
                Request request;
                while ((request = inbox.poll()) != null) {
                    try {
                        handle(request);
                    } catch (RuntimeException failure) {
                        stop(request.player);
                        result(request.player, request.message.session, PacketQuantumMigrationResult.REJECTED);
                        GTSimpleWirelessNetwork.LOG.error("[Quantum migration] Request failed", failure);
                    }
                }
            }
            Iterator<Charge> iterator = CHARGES.values()
                .iterator();
            while (iterator.hasNext()) {
                Charge charge = iterator.next();
                try {
                    if (!charge.progress.validate(serverTick, charge.valid())) {
                        charge.clearUse();
                        iterator.remove();
                        result(charge.player, charge.session, PacketQuantumMigrationResult.CANCELLED);
                    } else if (charge.progress.consume(serverTick)) {
                        // Consume and remove before mutation: failure and duplicate packets cannot replay it.
                        iterator.remove();
                        charge.clearUse();
                        boolean migrated = QuantumNetworkMigration
                            .migrate(charge.player, charge.stack, charge.world, charge.x, charge.y, charge.z);
                        result(
                            charge.player,
                            charge.session,
                            migrated ? PacketQuantumMigrationResult.SUCCESS : PacketQuantumMigrationResult.REJECTED);
                    }
                } catch (RuntimeException failure) {
                    charge.clearUse();
                    // Removal above can precede a backend exception.
                    if (CHARGES.get(charge.player) == charge) iterator.remove();
                    result(charge.player, charge.session, PacketQuantumMigrationResult.REJECTED);
                    GTSimpleWirelessNetwork.LOG.error("[Quantum migration] Charge failed", failure);
                }
            }
        }

        @SubscribeEvent
        public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
            if (!(event.player instanceof EntityPlayerMP player)) return;
            stop(player);
            LAST_SESSION.remove(player.playerNetServerHandler);
            PENDING.remove(player);
        }
    }

    private static void handle(Request request) {
        EntityPlayerMP player = request.player;
        if (!PlayerRequestQueue.isOnline(player)) return;
        PacketQuantumMigration message = request.message;
        NetHandlerPlayServer connection = player.playerNetServerHandler;
        Charge charge = CHARGES.get(player);
        if (message.action == CANCEL) {
            // IDs increase per connection. A cancellation is also a barrier against queued BEGINs.
            Long previous = LAST_SESSION.get(connection);
            if (previous == null || message.session > previous) LAST_SESSION.put(connection, message.session);
            if (charge != null && charge.session <= message.session) stop(player);
            return;
        }
        if (message.action == BEGIN) {
            Long previous = LAST_SESSION.get(connection);
            if (previous != null && message.session <= previous) return;
            // A new BEGIN cannot replace an active credential or reset its timer.
            if (charge != null) return;
            LAST_SESSION.put(connection, message.session);
            ItemStack stack = player.getHeldItem();
            if (!basicValid(player, stack) || !pointing(player, message.x, message.y, message.z)
                || !QuantumNetworkMigration.canStart(player, stack, player.worldObj, message.x, message.y, message.z)) {
                result(player, message.session, PacketQuantumMigrationResult.REJECTED);
                return;
            }
            // canStart synchronizes terminal migrations; snapshot the resulting anchor, never the stale packet state.
            charge = new Charge(player, stack, message);
            player.setItemInUse(stack, stack.getMaxItemUseDuration());
            CHARGES.put(player, charge);
            announceStart(charge);
            return;
        }
        if (charge == null || charge.session != message.session) return;
        if (charge.x != message.x || charge.y != message.y || charge.z != message.z) {
            stop(player);
        } else if (message.action == HOLD) {
            charge.progress.heartbeat(serverTick);
        } else if (message.action == COMPLETE) {
            charge.progress.complete();
        }
    }

    private static void stop(EntityPlayerMP player) {
        Charge charge = CHARGES.remove(player);
        if (charge != null) {
            charge.clearUse();
            result(charge.player, charge.session, PacketQuantumMigrationResult.CANCELLED);
        }
    }

    private static void announceStart(Charge charge) {
        if (!Config.quantumMigrationStartAnnouncement
            || !ANNOUNCEMENTS.reserve(charge.player.getUniqueID(), System.nanoTime())) return;
        MinecraftServer.getServer()
            .getConfigurationManager()
            .sendChatMsg(
                new ChatComponentTranslation(
                    "gtswn.chat.quantum.migration_started",
                    charge.player.getCommandSenderName(),
                    charge.sourceWorld.provider.getDimensionName(),
                    charge.source[0],
                    charge.source[1],
                    charge.source[2],
                    charge.source[3],
                    charge.world.provider.getDimensionName(),
                    charge.dimension,
                    charge.x,
                    charge.y,
                    charge.z));
    }

    private static void result(EntityPlayerMP player, long session, int result) {
        if (player.playerNetServerHandler != null && player.playerNetServerHandler.netManager.isChannelOpen())
            GTSWNPacketHandler.NETWORK.sendTo(new PacketQuantumMigrationResult(session, result), player);
    }

    private static boolean basicValid(EntityPlayerMP player, ItemStack stack) {
        return player.isEntityAlive() && PlayerRequestQueue.isOnline(player)
            && !player.isSneaking()
            && player.openContainer == player.inventoryContainer
            && stack != null
            && stack.stackSize > 0
            && stack.getItem() instanceof ItemNetworkQuantumTerminal
            && ItemNetworkQuantumTerminal.isBound(stack);
    }

    private static boolean pointing(EntityPlayerMP player, int x, int y, int z) {
        if (!player.worldObj.blockExists(x, y, z) || player.getDistanceSq(x + 0.5, y + 0.5, z + 0.5) > 64) return false;
        LookDirection ray = Platform.getPlayerRay(player, (float) (player.posY + player.getEyeHeight()));
        MovingObjectPosition hit = player.worldObj.rayTraceBlocks(ray.getA(), ray.getB(), false);
        return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
            && hit.blockX == x
            && hit.blockY == y
            && hit.blockZ == z;
    }

    private static final class Charge {

        final EntityPlayerMP player;
        final ItemStack stack;
        final World world;
        final TileEntity target;
        final int slot, dimension, x, y, z;
        final int[] source;
        final World sourceWorld;
        final TileEntity sourceController;
        final String sourceIdentity;
        final long session;
        final QuantumMigrationSession progress = new QuantumMigrationSession(serverTick);

        Charge(EntityPlayerMP player, ItemStack stack, PacketQuantumMigration message) {
            this.player = player;
            this.stack = stack;
            world = player.worldObj;
            x = message.x;
            y = message.y;
            z = message.z;
            session = message.session;
            target = world.getTileEntity(x, y, z);
            slot = player.inventory.currentItem;
            dimension = player.dimension;
            source = ItemNetworkQuantumTerminal.getAnchor(stack);
            sourceWorld = DimensionManager.getWorld(source[0]);
            sourceController = sourceWorld != null && sourceWorld.blockExists(source[1], source[2], source[3])
                ? sourceWorld.getTileEntity(source[1], source[2], source[3])
                : null;
            sourceIdentity = sourceController instanceof QuantumControllerIdentity
                ? ((QuantumControllerIdentity) sourceController).gtswn$getControllerIdentity()
                : "";
        }

        boolean valid() {
            if (!(basicValid(player, stack) && player.worldObj == world
                && player.dimension == dimension
                && player.inventory.currentItem == slot
                && player.getHeldItem() == stack
                // Native player updates clear use when the held stack changes. getItemInUse is client-only.
                && player.isUsingItem()
                && target instanceof TileController
                && pointing(player, x, y, z)
                && world.getTileEntity(x, y, z) == target)) return false;
            // Permission loss ends this credential immediately. Synchronization can also change its anchor.
            if (!QuantumTerminalAccess.canManage(player, stack)) {
                player.addChatMessage(new ChatComponentTranslation("gtswn.chat.quantum.manage_permission_required"));
                return false;
            }
            return Arrays.equals(source, ItemNetworkQuantumTerminal.getAnchor(stack)) && sourceCurrent();
        }

        boolean sourceCurrent() {
            return sourceWorld != null && DimensionManager.getWorld(source[0]) == sourceWorld
                && sourceWorld.blockExists(source[1], source[2], source[3])
                && sourceWorld.getTileEntity(source[1], source[2], source[3]) == sourceController
                && sourceController instanceof TileController
                && !sourceIdentity.isEmpty()
                && sourceIdentity.equals(((QuantumControllerIdentity) sourceController).gtswn$getControllerIdentity())
                && QuantumControllerRegistry.get(sourceWorld)
                    .isQuantized(source[1], source[2], source[3]);
        }

        void clearUse() {
            if (player.worldObj == world && player.dimension == dimension
                && player.inventory.currentItem == slot
                && player.getHeldItem() == stack
                && player.isUsingItem()) player.clearItemInUse();
        }
    }

    static final class Request {

        final EntityPlayerMP player;
        final PacketQuantumMigration message;

        Request(EntityPlayerMP player, PacketQuantumMigration message) {
            this.player = player;
            this.message = message;
        }
    }

    static final class Inbox {

        private final ArrayDeque<Request> queue = new ArrayDeque<>(4);
        private Request cancellation;

        void add(Request request) {
            PacketQuantumMigration next = request.message;
            if (next.action == CANCEL) {
                if (cancellation == null || next.session > cancellation.message.session) cancellation = request;
                return;
            }
            if (cancellation != null) {
                long barrier = cancellation.message.session;
                if (next.session <= barrier) return;
                // Session IDs increase per connection. Retire the cancelled prefix once before admitting a new press.
                while (!queue.isEmpty() && queue.peekFirst().message.session <= barrier) queue.removeFirst();
            }
            // Identical consecutive heartbeats validate at the same server tick. Keep target changes observable.
            if (next.action == HOLD && !queue.isEmpty()) {
                PacketQuantumMigration last = queue.peekLast().message;
                if (last.action == HOLD && last.session == next.session
                    && last.x == next.x
                    && last.y == next.y
                    && last.z == next.z) return;
            }
            if (queue.size() < 64) queue.add(request);
        }

        Request pollCancellation() {
            Request request = cancellation;
            cancellation = null;
            return request;
        }

        Request poll() {
            return queue.poll();
        }
    }
}
