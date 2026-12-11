// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.gui.TerminalSupplyStore;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionSecurity;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumTerminalAccess;
import com.miaokatze.gtswn.common.util.AnimationQualityHints;
import com.miaokatze.gtswn.common.util.PlayerRequestQueue;
import com.miaokatze.gtswn.common.util.QualityHintCounter;
import com.miaokatze.gtswn.common.util.QuantumTerminalSecurityHints;

import appeng.api.config.SecurityPermissions;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.ISecurityGrid;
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

/** Client intent only; all world access and authorization run on the server tick thread. */
public class PacketQuantumIncorporation implements IMessage {

    private int x, y, z;
    // Retained for the existing packet layout; clients cannot choose the server toggle state.
    private boolean remove;
    private static final Map<UUID, Job> PENDING = new ConcurrentHashMap<>();

    public PacketQuantumIncorporation() {}

    public PacketQuantumIncorporation(int x, int y, int z, boolean remove) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.remove = remove;
    }

    @Override
    public void fromBytes(ByteBuf buffer) {
        x = buffer.readInt();
        y = buffer.readInt();
        z = buffer.readInt();
        remove = buffer.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buffer) {
        buffer.writeInt(x);
        buffer.writeInt(y);
        buffer.writeInt(z);
        buffer.writeBoolean(remove);
    }

    private static final com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue.Trigger DRAIN_TRIGGER = new com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue.Trigger(
        PacketQuantumIncorporation::drainPending,
        () -> !PENDING.isEmpty());

    public static class Handler implements IMessageHandler<PacketQuantumIncorporation, IMessage> {

        @Override
        public IMessage onMessage(PacketQuantumIncorporation message, MessageContext context) {
            EntityPlayerMP player = context.getServerHandler().playerEntity;
            if (player != null) {
                PENDING.putIfAbsent(player.getUniqueID(), new Job(player, message));
                DRAIN_TRIGGER.arm();
            }
            return null;
        }
    }

    /** Pending actions belong to the old server, not the next integrated save. */
    public static void clearServerState() {
        PENDING.clear();
    }

    private static void drainPending() {
        for (Map.Entry<UUID, Job> pending : PENDING.entrySet()) {
            if (PENDING.remove(pending.getKey(), pending.getValue())) {
                try {
                    handle(pending.getValue());
                } catch (RuntimeException failure) {
                    com.miaokatze.gtswn.main.GTSimpleWirelessNetwork.LOG.error("[量子并入] 请求失败", failure);
                }
            }
        }
    }

    public static class Drain {

        @SubscribeEvent
        public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
            PENDING.forEach((id, job) -> { if (job.player == event.player) PENDING.remove(id, job); });
        }

        public void tick(TickEvent.ServerTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            drainPending();
        }
    }

    private static void handle(Job job) {
        EntityPlayerMP player = job.player;
        PacketQuantumIncorporation message = job.message;
        if (!PlayerRequestQueue.isOnline(player) || !job.receipt.matches(player)) return;
        World world = player.worldObj;
        ItemStack held = player.getHeldItem();
        if (held == null || !(held.getItem() instanceof ItemNetworkQuantumTerminal)) return;
        if (!com.miaokatze.gtswn.common.monitoring.QuantumProfileAdapter.profilePermits(player, held, true)) {
            tell(
                player,
                com.miaokatze.gtswn.common.monitoring.QuantumProfileAdapter.profileDenialKey(player, held, true));
            return;
        }
        if (!world.blockExists(message.x, message.y, message.z)
            || player.getDistanceSq(message.x + 0.5, message.y + 0.5, message.z + 0.5) > 64) return;
        // Platform.getEyeOffset uses the client's eye-position convention; MP posY is feet.
        LookDirection look = Platform.getPlayerRay(player, (float) (player.posY + player.getEyeHeight()));
        MovingObjectPosition hit = world.rayTraceBlocks(look.getA(), look.getB(), false);
        if (hit == null || hit.blockX != message.x || hit.blockY != message.y || hit.blockZ != message.z) return;
        if (!world.canMineBlock(player, message.x, message.y, message.z)
            || !player.canPlayerEdit(message.x, message.y, message.z, hit.sideHit, held)) {
            tell(player, "gtswn.chat.quantum.world_edit_denied");
            return;
        }
        QuantumIncorporationRegistry registry = QuantumIncorporationRegistry.get(world);
        // Alt is a toggle. The authoritative registry decides even if the client cache is stale.
        if (QuantumIncorporationRegistry.isIncorporated(world, message.x, message.y, message.z)) {
            QuantumIncorporationRegistry.Entry entry = registry.find(world, message.x, message.y, message.z);
            World anchorWorld = entry == null ? null : DimensionManager.getWorld(entry.dim);
            if (entry == null || anchorWorld == null
                || QuantumControllerRegistry.get(anchorWorld)
                    .resolveAnchor(QuantumControllerRegistry.pack(entry.ax, entry.ay, entry.az), entry.anchorGeneration)
                    == null) {
                tell(player, "gtswn.chat.quantum.incorporation_offline");
                return;
            }
            if (!(QuantumTerminalAccess.validate(player, held)
                && QuantumTerminalAccess.canAccessAnchor(player, held, anchorWorld, entry.ax, entry.ay, entry.az))
                && !registry.canManageEntry(world, message.x, message.y, message.z, player)) {
                tell(player, QuantumTerminalAccess.nativeDenialKey(held, anchorWorld, entry.ax, entry.ay, entry.az));
                return;
            }
            if (!registry.canRemoveEntry(world, message.x, message.y, message.z, player)) {
                tell(
                    player,
                    registry.find(world, message.x, message.y, message.z) == entry
                        ? "gtswn.chat.quantum.incorporation_manage_required"
                        : "gtswn.chat.quantum.incorporation_offline");
                return;
            }
            boolean wasOpen = QuantumTerminalSecurityHints.isOpen(anchorWorld, entry.ax, entry.ay, entry.az);
            if (registry.remove(world, message.x, message.y, message.z, player)) {
                tell(player, "gtswn.chat.quantum.incorporation_removed");
                QuantumTerminalSecurityHints.show(player, wasOpen);
            } else tell(player, "gtswn.chat.quantum.incorporation_offline");
            return;
        }
        if (!QuantumTerminalAccess.validate(player, held)) {
            int[] anchor = ItemNetworkQuantumTerminal.getAnchor(held);
            tell(
                player,
                anchor == null ? "gtswn.chat.quantum.no_permission"
                    : QuantumTerminalAccess
                        .nativeDenialKey(held, DimensionManager.getWorld(anchor[0]), anchor[1], anchor[2], anchor[3]));
            return;
        }
        if (!ItemNetworkQuantumTerminal.isBound(held)) {
            tell(player, "gtswn.chat.quantum.need_bind");
            return;
        }
        if (!QuantumIncorporationRegistry.isEligible(world, message.x, message.y, message.z)) return;
        WorldServer anchor = DimensionManager.getWorld(
            held.getTagCompound()
                .getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_DIM));
        int ax = held.getTagCompound()
            .getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_X);
        int ay = held.getTagCompound()
            .getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Y);
        int az = held.getTagCompound()
            .getInteger(ItemNetworkQuantumTerminal.NBT_ANCHOR_Z);
        if (anchor == null || !anchor.blockExists(ax, ay, az)
            || !QuantumControllerRegistry.get(anchor)
                .isQuantized(ax, ay, az)) {
            tell(player, "gtswn.chat.quantum.incorporation_offline");
            return;
        }
        TileEntity controller = anchor.getTileEntity(ax, ay, az);
        TileEntity tile = world.getTileEntity(message.x, message.y, message.z);
        if (!(controller instanceof TileController)) {
            tell(player, "gtswn.chat.quantum.incorporation_offline");
            return;
        }
        if (!anchor.canMineBlock(player, ax, ay, az)) {
            tell(player, "gtswn.chat.quantum.world_edit_denied");
            return;
        }
        if (!canBuild((IGridHost) tile, player, held) || (QuantumTerminalAccess.isSecurityRequired(anchor, ax, ay, az)
            && !canBuild((IGridHost) controller, player, held))) {
            tell(player, "gtswn.chat.quantum.no_permission");
            return;
        }
        int suppliesBefore = TerminalSupplyStore.count(player, TerminalSupplyStore.Kind.ANCHOR);
        if (!player.capabilities.isCreativeMode
            && !TerminalSupplyStore.available(player, TerminalSupplyStore.Kind.ANCHOR)) {
            tell(player, "gtswn.chat.quantum.incorporation_need_anchor");
            return;
        }
        boolean wasOpen = QuantumTerminalSecurityHints.isOpen(anchor, ax, ay, az);
        if (registry.add(world, message.x, message.y, message.z, held.getTagCompound(), player)) {
            if (!player.capabilities.isCreativeMode)
                TerminalSupplyStore.consume(player, TerminalSupplyStore.Kind.ANCHOR);
            player.addChatMessage(
                TerminalSupplyStore.appendRemaining(
                    new ChatComponentTranslation("gtswn.chat.quantum.incorporation_added"),
                    player,
                    TerminalSupplyStore.Kind.ANCHOR,
                    suppliesBefore));
            AnimationQualityHints.show(player, QualityHintCounter.Kind.INCORPORATION);
            QuantumTerminalSecurityHints.show(player, wasOpen);
        }
    }

    private static boolean canBuild(IGridHost host, EntityPlayerMP player, ItemStack terminal) {
        boolean found = false;
        for (ForgeDirection direction : ForgeDirection.values()) {
            IGridNode node = host.getGridNode(direction);
            if (node == null) continue;
            if (node.getGrid() == null) return false;
            found = true;
            ISecurityGrid security = node.getGrid()
                .getCache(ISecurityGrid.class);
            if (!QuantumConnectionSecurity.bypassesNetworkSafety(terminal, node) && security != null
                && !security.hasPermission(player, SecurityPermissions.BUILD)) return false;
        }
        return found;
    }

    private static void tell(EntityPlayerMP player, String key) {
        player.addChatMessage(new ChatComponentTranslation(key));
    }

    private static final class Job {

        private final EntityPlayerMP player;
        private final PacketQuantumIncorporation message;
        private final HeldTerminalReceipt receipt;

        private Job(EntityPlayerMP player, PacketQuantumIncorporation message) {
            this.player = player;
            this.message = message;
            receipt = new HeldTerminalReceipt(player);
        }
    }
}
