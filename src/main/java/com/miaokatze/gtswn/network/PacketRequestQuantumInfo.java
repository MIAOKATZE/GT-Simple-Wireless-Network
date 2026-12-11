// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.quantum.QuantumConnectionInfo;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationRegistry;
import com.miaokatze.gtswn.common.storage.WirelessLinkStatus;

import appeng.util.LookDirection;
import appeng.util.Platform;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** Empty-hand information requests have no mutation or terminal-action path. */
public final class PacketRequestQuantumInfo implements IMessage {

    private static final Map<UUID, Job> PENDING = new ConcurrentHashMap<>();
    private static final com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue.Trigger DRAIN_TRIGGER = new com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue.Trigger(
        PacketRequestQuantumInfo::drainPending,
        () -> !PENDING.isEmpty());
    private int x, y, z;
    private int side = -1;
    boolean valid;

    public PacketRequestQuantumInfo() {}

    public PacketRequestQuantumInfo(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
        valid = true;
    }

    public PacketRequestQuantumInfo(int x, int y, int z, int side) {
        this(x, y, z);
        if (side < 0 || side >= 6) throw new IllegalArgumentException("Invalid block face " + side);
        this.side = side;
    }

    @Override
    public void fromBytes(ByteBuf buffer) {
        valid = false;
        side = -1;
        int length = buffer.readableBytes();
        if (length != 12 && (length != 13 || buffer.getUnsignedByte(buffer.readerIndex() + 12) >= 6)) return;
        x = buffer.readInt();
        y = buffer.readInt();
        z = buffer.readInt();
        if (length == 13) side = buffer.readUnsignedByte();
        valid = true;
    }

    @Override
    public void toBytes(ByteBuf buffer) {
        buffer.writeInt(x);
        buffer.writeInt(y);
        buffer.writeInt(z);
        if (side >= 0) buffer.writeByte(side);
    }

    boolean matches(MovingObjectPosition hit) {
        return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
            && hit.blockX == x
            && hit.blockY == y
            && hit.blockZ == z
            && (side < 0 || hit.sideHit == side);
    }

    public static final class Handler implements IMessageHandler<PacketRequestQuantumInfo, IMessage> {

        @Override
        public IMessage onMessage(PacketRequestQuantumInfo message, MessageContext context) {
            EntityPlayerMP player = context.getServerHandler().playerEntity;
            if (message.valid && connected(player)) {
                PENDING.putIfAbsent(player.getUniqueID(), new Job(player, message));
                DRAIN_TRIGGER.arm();
            }
            return null;
        }
    }

    private static void drainPending() {
        for (Map.Entry<UUID, Job> pending : PENDING.entrySet()) {
            if (!PENDING.remove(pending.getKey(), pending.getValue())) continue;
            try {
                handle(pending.getValue());
            } catch (RuntimeException failure) {
                com.miaokatze.gtswn.main.GTSimpleWirelessNetwork.LOG
                    .error("[Quantum information] Request failed", failure);
            }
        }
    }

    public static final class Drain {

        public void tick(TickEvent.ServerTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            drainPending();
        }
    }

    private static boolean connected(EntityPlayerMP player) {
        return player != null && player.isEntityAlive()
            && player.playerNetServerHandler != null
            && player.playerNetServerHandler.netManager.isChannelOpen();
    }

    private static void handle(Job job) {
        EntityPlayerMP player = job.player;
        PacketRequestQuantumInfo message = job.message;
        if (!connected(player) || player.getHeldItem() != null || player.dimension != job.dimension) return;
        World world = player.worldObj;
        if (!world.blockExists(message.x, message.y, message.z)
            || player.getDistanceSq(message.x + 0.5, message.y + 0.5, message.z + 0.5) > 64) return;
        LookDirection look = Platform.getPlayerRay(player, (float) (player.posY + player.getEyeHeight()));
        MovingObjectPosition hit = world.rayTraceBlocks(look.getA(), look.getB(), false);
        if (!message.matches(hit)) return;
        long now = world.getTotalWorldTime();
        String cooldown = "GTSWN_LastQuantumInfo";
        if (player.getEntityData()
            .hasKey(cooldown)
            && now >= player.getEntityData()
                .getLong(cooldown)
            && now - player.getEntityData()
                .getLong(cooldown) < 5)
            return;
        Object target = null;
        if (message.side >= 0) {
            TileEntity tile = world.getTileEntity(message.x, message.y, message.z);
            target = WirelessLinkStatus.target(tile, message.side);
            if (target == null || (tile instanceof IInventory inventory && !inventory.isUseableByPlayer(player)))
                return;
        }
        QuantumIncorporationRegistry.Entry entry = QuantumIncorporationRegistry.get(world)
            .find(world, message.x, message.y, message.z);
        if (target == null && entry == null) return;
        player.getEntityData()
            .setLong(cooldown, now);
        if (target != null) WirelessLinkStatus.show(player, target);
        if (entry != null) QuantumConnectionInfo.incorporation(player, entry, message.x, message.y, message.z);
    }

    private static final class Job {

        final EntityPlayerMP player;
        final PacketRequestQuantumInfo message;
        final int dimension;

        Job(EntityPlayerMP player, PacketRequestQuantumInfo message) {
            this.player = player;
            this.message = message;
            dimension = player.dimension;
        }
    }
}
