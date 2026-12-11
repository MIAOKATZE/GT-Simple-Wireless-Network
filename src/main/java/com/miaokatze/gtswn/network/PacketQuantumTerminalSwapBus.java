// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.network;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.BlockEvent;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.monitoring.QuantumProfileAdapter;
import com.miaokatze.gtswn.common.quantum.QuantumBusReplacement;
import com.miaokatze.gtswn.common.quantum.QuantumBusTarget;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumMigrationJournal;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.quantum.QuantumTerminalAccess;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;
import com.miaokatze.gtswn.common.util.AnimationQualityHints;
import com.miaokatze.gtswn.common.util.PlayerRequestQueue;
import com.miaokatze.gtswn.common.util.QualityHintCounter;
import com.miaokatze.gtswn.common.util.QuantumTerminalSecurityHints;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.gtswn.register.BlockRegistrar;

import appeng.api.AEApi;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;
import appeng.util.Platform;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/**
 * Request 13 carries the clicked position, face and explicit removal intent.
 * The client intercepts native AE interaction; the main-thread job resolves and validates the current host.
 */
public class PacketQuantumTerminalSwapBus implements IMessage {

    /** 客户端拦截半径守卫：与玩家距离 &gt; 8 格的坐标视为伪造包静默丢弃 */
    private static final double MAX_INTERACT_DISTANCE_SQ = 64.0D;

    /** Forge 反射无参构造（反序列化时必需） */
    public PacketQuantumTerminalSwapBus() {}

    private int x;
    private int y;
    private int z;
    private int side;
    private boolean removeCore;

    public PacketQuantumTerminalSwapBus(int x, int y, int z, int side) {
        this(x, y, z, side, false);
    }

    public PacketQuantumTerminalSwapBus(int x, int y, int z, int side, boolean removeCore) {
        this.removeCore = removeCore;
        this.x = x;
        this.y = y;
        this.z = z;
        this.side = side;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.x = buf.readInt();
        this.y = buf.readInt();
        this.z = buf.readInt();
        this.side = buf.readInt();
        this.removeCore = buf.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.x);
        buf.writeInt(this.y);
        buf.writeInt(this.z);
        buf.writeInt(this.side);
        buf.writeBoolean(this.removeCore);
    }

    /** 待处理替换作业（Netty 线程入队，主线程 drain 消费） */
    private static final class SwapJob {

        final EntityPlayerMP player;
        final HeldTerminalReceipt receipt;
        final int x;
        final int y;
        final int z;
        final int side;
        final boolean removeCore;

        SwapJob(EntityPlayerMP player, int x, int y, int z, int side, boolean removeCore) {
            this.removeCore = removeCore;
            this.player = player;
            receipt = new HeldTerminalReceipt(player);
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
        }
    }

    /** 待处理作业队列（Netty 线程生产 / 主线程消费，仅服务端非空） */
    private static final int MAX_PENDING = 256, TICK_BUDGET = 8;
    private static final ArrayBlockingQueue<SwapJob> QUEUE = new ArrayBlockingQueue<>(MAX_PENDING);
    private static final com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue.Trigger DRAIN_TRIGGER = new com.miaokatze.gtswn.common.util.SelfArmingMainThreadQueue.Trigger(
        PacketQuantumTerminalSwapBus::drainQueue,
        () -> !QUEUE.isEmpty());

    public static void clear() {
        QUEUE.clear();
    }

    /** 包 13 注册时同步挂载登出清理监听（排空由 {@link #DRAIN_TRIGGER} 自武装驱动，空闲 tick 零轮询） */
    public static void register() {
        DrainListener listener = new DrainListener();
        FMLCommonHandler.instance()
            .bus()
            .register(listener);
    }

    private static void drainQueue() {
        for (int processed = 0; processed < TICK_BUDGET; processed++) {
            SwapJob job = QUEUE.poll();
            if (job == null) break;
            try {
                handleSwap(job);
            } catch (Throwable t) {
                GTSimpleWirelessNetwork.LOG.error("Quantum terminal center interaction failed", t);
            }
        }
    }

    /** ServerTickEvent(END) 主线程排水器（包 8/10/11 同款线程切换模式） */
    public static class DrainListener {

        @SubscribeEvent
        public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
            QUEUE.removeIf(job -> job.player == event.player);
        }

        public void onServerTick(TickEvent.ServerTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            drainQueue();
        }
    }

    /** Netty 线程 Handler：仅入队，不触世界 */
    public static class Handler implements IMessageHandler<PacketQuantumTerminalSwapBus, IMessage> {

        @Override
        public IMessage onMessage(PacketQuantumTerminalSwapBus msg, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player != null) {
                // Full queue rejects the new intent; never coalesce or overwrite ordered world mutations.
                if (QUEUE.offer(new SwapJob(player, msg.x, msg.y, msg.z, msg.side, msg.removeCore))) {
                    DRAIN_TRIGGER.arm();
                }
            }
            return null;
        }
    }

    private static void handleSwap(SwapJob job) {
        EntityPlayerMP player = job.player;
        if (!PlayerRequestQueue.isOnline(player) || !job.receipt.matches(player)) return;
        handleInteraction(player, job.x, job.y, job.z, job.side, job.removeCore, false);
    }

    /** Main-thread entry shared by packet requests and normal item use. */
    public static boolean handleInteraction(EntityPlayer player, int clickX, int clickY, int clickZ, int side) {
        return handleInteraction(player, clickX, clickY, clickZ, side, player.isSneaking(), true);
    }

    private static boolean handleInteraction(EntityPlayer player, int clickX, int clickY, int clickZ, int side,
        boolean removeCore, boolean allowNewHost) {
        World world = player.worldObj;
        if (world.isRemote || side < 0
            || side >= ForgeDirection.VALID_DIRECTIONS.length
            || removeCore != player.isSneaking()
            || !world.blockExists(clickX, clickY, clickZ)
            || !inReach(player, clickX, clickY, clickZ)) return false;
        ItemStack held = player.getHeldItem();
        if (held == null || held.stackSize <= 0 || !(held.getItem() instanceof ItemNetworkQuantumTerminal)) {
            return false;
        }
        if (!canUseTerminal(player, held)) return true;
        if (QuantumIncorporationRegistry.isIncorporated(world, clickX, clickY, clickZ)) return false;
        TileEntity clicked = world.getTileEntity(clickX, clickY, clickZ);
        if (removeCore) {
            TileEntityNetworkQuantumNode node = QuantumNodePart.find(clicked);
            if (node == null) return false;
            removeCore(player, held, side, clicked, node);
            return true;
        }
        if (!ItemNetworkQuantumTerminal.isBound(held) || clicked instanceof TileController) return false;
        QuantumBusTarget target = allowNewHost ? QuantumBusTarget.resolvePlacement(world, clickX, clickY, clickZ, side)
            : QuantumBusTarget.resolve(world, clickX, clickY, clickZ, side);
        if (target == null || !inReach(player, target.x, target.y, target.z)
            || QuantumIncorporationRegistry.isIncorporated(world, target.x, target.y, target.z)) return true;
        placeCore(player, held, side, world.getBlock(clickX, clickY, clickZ), target);
        return true;
    }

    private static boolean inReach(EntityPlayer player, int x, int y, int z) {
        return player.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) <= MAX_INTERACT_DISTANCE_SQ;
    }

    private static boolean canUseTerminal(EntityPlayer player, ItemStack held) {
        return QuantumTerminalAccess.validate(player, held) && QuantumProfileAdapter.profilePermits(player, held, true);
    }

    private static void placeCore(EntityPlayer player, ItemStack held, int side, Block clickedBlock,
        QuantumBusTarget target) {
        World world = player.worldObj;
        int x = target.x, y = target.y, z = target.z;
        if (!target.canEdit(player, side, held)) {
            ItemNetworkQuantumTerminal.sendMessage(player, "gtswn.chat.quantum.no_permission");
            return;
        }
        BlockSnapshot previous = BlockSnapshot.getBlockSnapshot(world, x, y, z);
        if (MinecraftForge.EVENT_BUS.post(new BlockEvent.PlaceEvent(previous, clickedBlock, player))) {
            ItemNetworkQuantumTerminal.sendMessage(player, "gtswn.chat.quantum.no_permission");
            return;
        }
        if (player.worldObj != world || player.getHeldItem() != held
            || held.stackSize <= 0
            || player.isSneaking()
            || !target.canEdit(player, side, held)
            || QuantumIncorporationRegistry.isIncorporated(world, x, y, z)
            || world.getTileEntity(x, y, z) != target.bus
            || world.getBlock(x, y, z) != previous.getReplacedBlock()
            || world.getBlockMetadata(x, y, z) != previous.meta) return;
        boolean wasOpen = QuantumTerminalSecurityHints.isOpen(held);
        if (!installCenter(world, target, previous, held, player)) {
            ItemNetworkQuantumTerminal.sendMessage(player, "gtswn.chat.quantum.swap_failed");
            return;
        }
        Block nodeBlock = BlockRegistrar.networkQuantumNode;
        world.playSoundEffect(
            x + 0.5D,
            y + 0.5D,
            z + 0.5D,
            nodeBlock.stepSound.func_150496_b(),
            (nodeBlock.stepSound.getVolume() + 1.0F) / 2.0F,
            nodeBlock.stepSound.getPitch() * 0.8F);
        AnimationQualityHints.show(player, QualityHintCounter.Kind.NODE);
        ItemNetworkQuantumTerminal.sendMessage(
            player,
            target.bus == null ? "gtswn.chat.quantum.node_placed" : "gtswn.chat.quantum.swap_done");
        QuantumTerminalSecurityHints.show(player, wasOpen);
    }

    private static boolean installCenter(World world, QuantumBusTarget target, BlockSnapshot previous, ItemStack held,
        EntityPlayer player) {
        int x = target.x, y = target.y, z = target.z;
        TileCableBus host = target.bus;
        Block createdBlock = null;
        boolean installed = false;
        try {
            if (host == null) {
                Block multipart = multipartBlock();
                if (multipart == null || !multipart.canPlaceBlockAt(world, x, y, z)) return false;
                createdBlock = multipart;
                if (!world.setBlock(x, y, z, multipart, 0, 2)) return false;
                if (!(world.getTileEntity(x, y, z) instanceof TileCableBus createdHost)) return false;
                host = createdHost;
            }
            installed = QuantumNodePart.installConfigured(host, player, node -> {
                ItemNetworkQuantumTerminal.applyAnchorToNode(held, node, player);
                if (!node.hasAnchor())
                    throw new IllegalStateException("Quantum terminal binding changed during placement");
            });
            return installed;
        } catch (RuntimeException e) {
            GTSimpleWirelessNetwork.LOG.error("Could not install the quantum center", e);
            return false;
        } finally {
            if (!installed) {
                if (createdBlock != null && previous.getReplacedBlock() != createdBlock
                    && world.getBlock(x, y, z) == createdBlock) {
                    TileEntity currentTile = world.getTileEntity(x, y, z);
                    if ((host == null && currentTile == null)
                        || (currentTile instanceof TileCableBus bus && (host == null || host == bus) && bus.isEmpty()))
                        previous.restore(true, false);
                }
            }
        }
    }

    private static Block multipartBlock() {
        return AEApi.instance()
            .definitions()
            .blocks()
            .multiPart()
            .maybeBlock()
            .orNull();
    }

    private static void removeCore(EntityPlayer player, ItemStack held, int side, TileEntity host,
        TileEntityNetworkQuantumNode node) {
        World world = player.worldObj;
        int x = host.xCoord, y = host.yCoord, z = host.zCoord;
        node.applyPendingMigrations(QuantumMigrationJournal.get(world));
        if (!world.canMineBlock(player, x, y, z) || !player.canPlayerEdit(x, y, z, side, held)
            || !canAccessNodeAnchor(player, held, node)) {
            ItemNetworkQuantumTerminal.sendMessage(player, "gtswn.chat.quantum.no_permission");
            return;
        }
        if (MinecraftForge.EVENT_BUS.post(
            new BlockEvent.BreakEvent(
                x,
                y,
                z,
                world,
                world.getBlock(x, y, z),
                world.getBlockMetadata(x, y, z),
                player))) {
            ItemNetworkQuantumTerminal.sendMessage(player, "gtswn.chat.quantum.no_permission");
            return;
        }
        if (player.worldObj != world || player.getHeldItem() != held
            || held.stackSize <= 0
            || !player.isSneaking()
            || !world.canMineBlock(player, x, y, z)
            || !player.canPlayerEdit(x, y, z, side, held)
            || QuantumIncorporationRegistry.isIncorporated(world, x, y, z)
            || world.getTileEntity(x, y, z) != host
            || QuantumNodePart.find(host) != node
            || !canUseTerminal(player, held)
            || !canAccessNodeAnchor(player, held, node)) return;
        boolean wasOpen = node.hasAnchor() && QuantumTerminalSecurityHints.isOpen(
            DimensionManager.getWorld(node.getAnchorDim()),
            node.getAnchorX(),
            node.getAnchorY(),
            node.getAnchorZ());
        boolean removed;
        try {
            if (host instanceof TileCableBus bus) {
                QuantumNodePart part = QuantumNodePart.centerOf(host);
                bus.removePart(ForgeDirection.UNKNOWN, false);
                if (bus.isEmpty() && world.getTileEntity(x, y, z) == bus) bus.cleanup();
                removed = bus.getPart(ForgeDirection.UNKNOWN) == null;
                if (removed) {
                    List<ItemStack> recovered = new ArrayList<>();
                    part.getDrops(recovered, true);
                    Platform.spawnDrops(world, x, y, z, recovered);
                }
            } else {
                removed = removeLegacyCore(world, node);
            }
        } catch (RuntimeException e) {
            GTSimpleWirelessNetwork.LOG.error("Could not remove the quantum center", e);
            removed = false;
        }
        if (!removed) {
            ItemNetworkQuantumTerminal.sendMessage(player, "gtswn.chat.quantum.swap_failed");
            return;
        }
        world.playSoundEffect(
            x + 0.5D,
            y + 0.5D,
            z + 0.5D,
            "random.pop",
            0.2F,
            ((world.rand.nextFloat() - world.rand.nextFloat()) * 0.7F + 1.0F) * 2.0F);
        ItemNetworkQuantumTerminal.sendMessage(player, "gtswn.chat.quantum.node_destroyed");
        QuantumTerminalSecurityHints.show(player, wasOpen);
    }

    private static boolean canAccessNodeAnchor(EntityPlayer player, ItemStack held, TileEntityNetworkQuantumNode node) {
        return !node.hasAnchor() || QuantumTerminalAccess.canAccessAnchor(
            player,
            held,
            DimensionManager.getWorld(node.getAnchorDim()),
            node.getAnchorX(),
            node.getAnchorY(),
            node.getAnchorZ());
    }

    private static boolean removeLegacyCore(World world, TileEntityNetworkQuantumNode node) {
        if (!node.canRemoveLegacyCore()) return false;
        int x = node.xCoord, y = node.yCoord, z = node.zCoord;
        if (!node.hasParts()) return world.setBlockToAir(x, y, z);
        Block nativeBlock = multipartBlock();
        if (nativeBlock == null) return false;
        // AE2's factory supplies the combined tile class, including its integration layers.
        TileEntity nativeTile = nativeBlock.createTileEntity(world, 0);
        if (!(nativeTile instanceof TileCableBus)) {
            throw new IllegalStateException("AE2 multipart factory did not create a cable bus");
        }
        TileCableBus bus = (TileCableBus) nativeTile;
        bus.setWorldObj(world);
        bus.xCoord = x;
        bus.yCoord = y;
        bus.zCoord = z;
        Block originalBlock = world.getBlock(x, y, z);
        int originalMetadata = world.getBlockMetadata(x, y, z);
        boolean removed = QuantumBusReplacement.removeCore(node, bus, new QuantumBusReplacement.Placement() {

            @Override
            public boolean install() {
                if (!world.setBlock(x, y, z, nativeBlock, 0, 2)
                    || !(world.getTileEntity(x, y, z) instanceof TileCableBus)) return false;
                world.setTileEntity(x, y, z, bus);
                return world.getBlock(x, y, z) == nativeBlock && world.getTileEntity(x, y, z) == bus;
            }

            @Override
            public void restore() {
                if (world.getBlock(x, y, z) != originalBlock || world.getBlockMetadata(x, y, z) != originalMetadata) {
                    if (!world.setBlock(x, y, z, originalBlock, originalMetadata, 2)) {
                        throw new IllegalStateException("Cannot restore original quantum node block");
                    }
                }
                node.validate();
                world.setTileEntity(x, y, z, node);
                if (world.getTileEntity(x, y, z) != node) {
                    throw new IllegalStateException("Cannot restore original quantum node tile");
                }
                node.markForSave();
                node.markForUpdate();
                node.notifyNeighbors();
            }
        });
        if (removed) {
            bus.markForSave();
            bus.markForUpdate();
            bus.notifyNeighbors();
        }
        return removed;
    }
}
