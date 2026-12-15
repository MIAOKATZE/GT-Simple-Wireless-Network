// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.definitions.IBlockDefinition;
import appeng.api.definitions.IBlocks;
import appeng.api.definitions.IItemDefinition;
import appeng.api.definitions.IItems;
import appeng.api.definitions.IMaterials;
import appeng.api.definitions.IParts;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.pathing.ControllerState;
import appeng.api.networking.pathing.IPathingGrid;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.ISecurityProvider;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.ICellInventory;
import appeng.api.storage.ICellInventoryHandler;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.tile.AEBaseTile;
import appeng.util.Platform;
import appeng.util.item.AEItemStack;
import appeng.util.item.AEItemStackType;

/** Shared native AE2/testworld scenario helpers without weakening any scenario assertion. */
public final class TestWorldScenarioOps {

    private TestWorldScenarioOps() {}

    public static void require(TestContext ctx, boolean condition, String detail) {
        TestWorldFixtures.require(ctx, condition, detail);
    }

    public static IBlocks aeBlocks() {
        return AEApi.instance()
            .definitions()
            .blocks();
    }

    public static IItems aeItems() {
        return AEApi.instance()
            .definitions()
            .items();
    }

    public static IMaterials aeMaterials() {
        return AEApi.instance()
            .definitions()
            .materials();
    }

    public static IParts aeParts() {
        return AEApi.instance()
            .definitions()
            .parts();
    }

    public static ItemStack aeStack(IItemDefinition def) {
        return def.maybeStack(1)
            .get();
    }

    public static ItemStack aeStack(IItemDefinition def, int count) {
        return def.maybeStack(count)
            .get();
    }

    public static Block aeBlock(IBlockDefinition def) {
        return def.maybeBlock()
            .get();
    }

    public static IItemList<IAEItemStack> aeItemList() {
        return AEApi.instance()
            .storage()
            .createItemList();
    }

    public static IAEItemStack aeStack(ItemStack stack) {
        return AEApi.instance()
            .storage()
            .createItemStack(stack);
    }

    public static IAEItemStack aeStack(Block block, int qty) {
        return AEItemStack.create(new ItemStack(block, qty));
    }

    public static IAEItemStack aeStack(Item item, int qty) {
        return AEItemStack.create(new ItemStack(item, qty));
    }

    public static IGridNode node(TileEntity tile) {
        return tile instanceof IGridHost ? ((IGridHost) tile).getGridNode(ForgeDirection.UNKNOWN) : null;
    }

    public static IGrid grid(IGridNode node) {
        return node == null ? null : node.getGrid();
    }

    public static IGrid grid(TileEntity tile) {
        return grid(node(tile));
    }

    public static IGrid requireGrid(TileEntity tile, String detail) {
        IGridNode n = node(tile);
        if (n == null) throw new IllegalStateException(detail);
        return n.getGrid();
    }

    public static ISecurityGrid security(IGrid grid) {
        return grid == null ? null : grid.getCache(ISecurityGrid.class);
    }

    public static ISecurityGrid security(TileEntity tile) {
        return security(grid(tile));
    }

    public static IPathingGrid path(IGrid grid) {
        return grid.getCache(IPathingGrid.class);
    }

    public static IEnergyGrid energy(IGrid grid) {
        return grid.getCache(IEnergyGrid.class);
    }

    public static boolean powered(IGrid grid) {
        return grid != null && energy(grid).isNetworkPowered();
    }

    public static boolean online(IGrid grid) {
        return grid != null && powered(grid)
            && !path(grid).isNetworkBooting()
            && path(grid).getControllerState() == ControllerState.CONTROLLER_ONLINE;
    }

    public static boolean conflict(IGrid grid) {
        return grid != null && !path(grid).isNetworkBooting()
            && path(grid).getControllerState() == ControllerState.CONTROLLER_CONFLICT;
    }

    public static boolean active(IGridNode node) {
        return node != null && node.getGrid() != null && node.isActive();
    }

    public static boolean activeWithChannels(IGridNode node) {
        return grid(node) != null && node.isActive() && node.meetsChannelRequirements();
    }

    public static boolean activeOn(IGridNode node, IGrid grid) {
        return node != null && node.isActive() && node.getGrid() == grid;
    }

    public static boolean joined(TileEntity tile, IGrid grid) {
        return activeOn(node(tile), grid);
    }

    public static IMEMonitor<IAEItemStack> monitor(IGrid grid) {
        return ((IStorageGrid) grid.getCache(IStorageGrid.class)).getItemInventory();
    }

    @SuppressWarnings("unchecked")
    public static ICellInventoryHandler<IAEItemStack> itemCell(ItemStack disk) {
        return (ICellInventoryHandler<IAEItemStack>) AEApi.instance()
            .registries()
            .cell()
            .getCellInventory(disk, null, AEItemStackType.ITEM_STACK_TYPE);
    }

    @SuppressWarnings("unchecked")
    public static ICellInventoryHandler<IAEItemStack> requireItemCellHandler(ItemStack cell, String detail) {
        Object handler = AEApi.instance()
            .registries()
            .cell()
            .getCellInventory(cell, null, StorageChannel.ITEMS);
        if (!(handler instanceof ICellInventoryHandler)) throw new IllegalStateException(detail);
        return (ICellInventoryHandler<IAEItemStack>) handler;
    }

    public static ICellInventory<IAEItemStack> requireItemCellInventory(ItemStack cell, String detail) {
        return requireItemCellHandler(cell, detail).getCellInv();
    }

    public static long physicalAmount(TileEntity drive, Block marker) {
        ItemStack disk = ((IInventory) drive).getStackInSlot(0);
        IAEItemStack stored = itemCell(disk).getCellInv()
            .getAvailableItems(aeItemList())
            .findPrecise(aeStack(marker, 1));
        return stored == null ? 0 : stored.getStackSize();
    }

    public static long monitorAmount(IMEMonitor<IAEItemStack> monitor, Block marker) {
        return monitorAmount(monitor, aeStack(marker, 1));
    }

    public static long monitorAmount(IMEMonitor<IAEItemStack> monitor, IAEItemStack marker) {
        IAEItemStack found = monitor.getStorageList()
            .findPrecise(marker);
        return found == null ? 0 : found.getStackSize();
    }

    public static long countItems(IItemList<IAEItemStack> items) {
        long total = 0;
        for (IAEItemStack item : items) total += item.getStackSize();
        return total;
    }

    public static ItemStack loadCellDisk(TestContext ctx, TileEntity drive, FakePlayer actor, Block item, int qty,
        String detail) {
        ItemStack disk = aeStack(aeItems().cell1k());
        require(
            ctx,
            itemCell(disk).getCellInv()
                .injectItems(aeStack(item, qty), Actionable.MODULATE, new PlayerSource(actor, null)) == null,
            detail);
        ((IInventory) drive).setInventorySlotContents(0, disk);
        return disk;
    }

    public static IGridConnection edgeBetween(IGridNode first, IGridNode second) {
        if (first == null || second == null) return null;
        for (IGridConnection edge : first.getConnections()) if (connected(edge, first, second)) return edge;
        return null;
    }

    public static boolean connected(IGridConnection edge, IGridNode first, IGridNode second) {
        return edge != null && first != null
            && second != null
            && first.getConnections()
                .contains(edge)
            && second.getConnections()
                .contains(edge)
            && edge.getOtherSide(first) == second
            && edge.getOtherSide(second) == first;
    }

    public static int edgeCount(IGridNode first, IGridNode second) {
        if (first == null || second == null) return 0;
        int count = 0;
        for (IGridConnection edge : first.getConnections()) if (edge.getOtherSide(first) == second) count++;
        return count;
    }

    public static int actorId(EntityPlayer actor) {
        return AEApi.instance()
            .registries()
            .players()
            .getID(actor);
    }

    public static int serverTick() {
        return MinecraftServer.getServer()
            .getTickCounter();
    }

    public static void power(TileEntity tile) {
        power(tile, 200);
    }

    public static void power(TileEntity tile, double amount) {
        if (!(tile instanceof IGridProxyable) || tile.isInvalid()) return;
        AENetworkProxy proxy = ((IGridProxyable) tile).getProxy();
        if (!proxy.isReady()) return;
        try {
            proxy.getEnergy()
                .injectPower(amount, Actionable.MODULATE);
        } catch (GridAccessException ignored) {}
    }

    public static void useQuantumTerminal(TestContext ctx, FakePlayer actor, ItemStack stack, int x, int y, int z) {
        actor.inventory.setInventorySlotContents(0, stack);
        actor.inventory.currentItem = 0;
        actor.setSneaking(false);
        ((ItemNetworkQuantumTerminal) stack.getItem())
            .onItemUseFirst(stack, actor, ctx.world(), x, y, z, 1, .5f, .5f, .5f);
    }

    public static TileEntity placeAeOwned(TestContext ctx, List<TileEntity> tracked, int x, int y, int z,
        IItemDefinition def, FakePlayer owner, String vacantDetail) {
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, y, z),
            vacantDetail);
        TileEntity tile = TestWorldFixtures.aeOwnedBlock(ctx.world(), x, y, z, aeStack(def), owner);
        if (tracked != null) tracked.add(tile);
        return tile;
    }

    public static TileEntity placeAeTrackedPos(TestContext ctx, List<int[]> positions, int x, int y, int z,
        ItemStack stack, FakePlayer owner) {
        if (positions != null) positions.add(new int[] { x, y, z });
        return TestWorldFixtures.aeOwnedBlock(ctx.world(), x, y, z, stack, owner);
    }

    public static TileEntityNetworkQuantumNode placeBoundQuantumCenter(TestContext ctx, List<TileEntity> tracked, int x,
        int y, int z, FakePlayer actor, ItemStack token) {
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, y, z),
            "Reserved native center coordinate is vacant");
        TileEntityNetworkQuantumNode center = TestWorldFixtures.placeQuantumNode(ctx.world(), x, y, z);
        if (tracked != null) tracked.add(
            ctx.world()
                .getTileEntity(x, y, z));
        ItemNetworkQuantumTerminal.applyAnchorToNode(token.copy(), center, actor);
        require(
            ctx,
            center.hasAnchor() && actor.getUniqueID()
                .toString()
                .equals(center.getPlacerUUID()),
            "The valid native terminal binds the actual placer");
        return center;
    }

    public static void clearBlockNoDrops(WorldServer world, int x, int y, int z) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile instanceof AEBaseTile) ((AEBaseTile) tile).disableDrops();
        world.setBlockToAir(x, y, z);
    }

    public static void clearPositionsNoDrops(WorldServer world, List<int[]> positions) {
        for (int i = positions.size() - 1; i >= 0; i--) {
            int[] p = positions.get(i);
            clearBlockNoDrops(world, p[0], p[1], p[2]);
        }
    }

    public static void clearTrackedTilesStrict(TestContext ctx, List<TileEntity> placed) {
        RuntimeException failure = null;
        for (int i = placed.size() - 1; i >= 0; i--) {
            TileEntity tile = placed.get(i);
            try {
                require(
                    ctx,
                    ctx.world()
                        .getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile,
                    "Cleanup touches only the exact installed fixture tile");
                if (tile instanceof AEBaseTile) ((AEBaseTile) tile).disableDrops();
                require(
                    ctx,
                    ctx.world()
                        .setBlockToAir(tile.xCoord, tile.yCoord, tile.zCoord),
                    "Remove fixture tile");
            } catch (RuntimeException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        placed.clear();
        if (failure != null) throw failure;
    }

    public static String identityHex(Object object) {
        return object == null ? "null" : Integer.toHexString(System.identityHashCode(object));
    }

    public static String stationKeyText(TileEntity tile) {
        return tile instanceof ISecurityProvider ? Long.toString(((ISecurityProvider) tile).getSecurityKey()) : "null";
    }

    // --- NBT helpers ---
    public static NBTTagCompound snapshot(ItemStack stack) {
        return (NBTTagCompound) stack.writeToNBT(new NBTTagCompound())
            .copy();
    }

    public static NBTTagCompound snapshot(TileEntity tile) {
        NBTTagCompound tag = new NBTTagCompound();
        tile.writeToNBT(tag);
        return (NBTTagCompound) tag.copy();
    }

    public static NBTTagCompound snapshot(WorldSavedData data) {
        NBTTagCompound tag = new NBTTagCompound();
        data.writeToNBT(tag);
        return (NBTTagCompound) tag.copy();
    }

    public static NBTTagCompound snapshot(FluidStack fluid) {
        return fluid.writeToNBT(new NBTTagCompound());
    }

    public static NBTTagList snapshot(InventoryPlayer inv) {
        return (NBTTagList) inv.writeToNBT(new NBTTagList())
            .copy();
    }

    public static NBTTagCompound snapshotAe(IAEStack<?> stack) {
        return Platform.writeStackNBT(stack, new NBTTagCompound());
    }

    public static NBTTagCompound tagOf(ItemStack stack) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        return stack.getTagCompound();
    }

    public static NBTTagCompound persistedTag(EntityPlayer player) {
        NBTTagCompound data = player.getEntityData();
        if (!data.hasKey(EntityPlayer.PERSISTED_NBT_TAG, 10))
            data.setTag(EntityPlayer.PERSISTED_NBT_TAG, new NBTTagCompound());
        return data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
    }

    public static ItemStack roundTripStack(ItemStack stack) {
        return ItemStack.loadItemStackFromNBT(snapshot(stack));
    }

    // --- Typed tile lookup helpers ---
    public static <T> T tileAt(World world, int x, int y, int z, Class<T> type) {
        TileEntity tile = world.getTileEntity(x, y, z);
        return type.isInstance(tile) ? type.cast(tile) : null;
    }

    public static <T> T requireTile(World world, int x, int y, int z, Class<T> type, String detail) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!type.isInstance(tile)) throw new IllegalStateException(detail);
        return type.cast(tile);
    }

    public static <T> T requireTile(TestContext ctx, int x, int y, int z, Class<T> type, String detail) {
        TileEntity tile = ctx.world()
            .getTileEntity(x, y, z);
        require(ctx, type.isInstance(tile), detail);
        return type.cast(tile);
    }

    public static TileEntityNetworkQuantumNode quantumCenterAt(World world, int x, int y, int z) {
        return QuantumNodePart.find(world.getTileEntity(x, y, z));
    }

    // --- Reflection helpers ---
    public static Field declaredField(Class<?> owner, String name) throws NoSuchFieldException {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    public static Method declaredMethod(Class<?> owner, String name, Class<?>... types) throws NoSuchMethodException {
        Method m = owner.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m;
    }

    public static <T> Constructor<T> declaredConstructor(Class<T> owner, Class<?>... types)
        throws NoSuchMethodException {
        Constructor<T> c = owner.getDeclaredConstructor(types);
        c.setAccessible(true);
        return c;
    }

    public static Object readField(Object target, Class<?> owner, String name) throws ReflectiveOperationException {
        return declaredField(owner, name).get(target);
    }

    public static Object readField(Object target, String name) throws ReflectiveOperationException {
        return readField(target, target.getClass(), name);
    }

    public static Object readStaticField(Class<?> owner, String name) throws ReflectiveOperationException {
        return declaredField(owner, name).get(null);
    }

    public static void writeField(Object target, String name, Object value) throws ReflectiveOperationException {
        declaredField(target.getClass(), name).set(target, value);
    }

    public static Object invokeMethod(Object target, Class<?> owner, String name, Class<?>[] types, Object... args)
        throws ReflectiveOperationException {
        return declaredMethod(owner, name, types).invoke(target, args);
    }

    public static Object invokeNoArg(Object target, Class<?> owner, String name) throws ReflectiveOperationException {
        return declaredMethod(owner, name).invoke(target);
    }
}
