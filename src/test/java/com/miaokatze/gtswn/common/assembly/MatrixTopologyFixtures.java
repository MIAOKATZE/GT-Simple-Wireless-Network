// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.assembly;

import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.ISaveHandler;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblySession;
import com.miaokatze.gtswn.common.assembly.pattern.OrderedPatternLayout;
import com.miaokatze.gtswn.test.FluidRegistryTestBootstrap;

import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.me.helpers.AENetworkProxy;
import appeng.util.ReadOnlyCollection;
import cpw.mods.fml.common.Loader;
import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.CommonMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchDataAccess;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;
import gregtech.common.tileentities.machines.multi.MTEAssemblyLine;

/** Shared headless world, AE graph, and GT tile fixtures for ordered matrix assembly tests. */
final class MatrixTopologyFixtures {

    private MatrixTopologyFixtures() {}

    static void initializeHeadlessAePlatform() throws Exception {
        // AE's real pattern decoder initializes Platform; supply only its optional-mod lookup precondition.
        Field singleton = field(sun.misc.Unsafe.class, "theUnsafe");
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) singleton.get(null);
        Field instance = field(Loader.class, "instance");
        Object previous = instance.get(null);
        try {
            Object headless = unsafe.allocateInstance(Loader.class);
            field(Loader.class, "namedMods").set(headless, Collections.emptyMap());
            instance.set(null, headless);
            Class.forName("appeng.util.Platform", true, MatrixTopologyFixtures.class.getClassLoader());
        } finally {
            instance.set(null, previous);
        }
    }

    static void initializeNativeAssemblyLine(sun.misc.Unsafe unsafe) throws Exception {
        // Reuse the headless Loader precondition from FluidRegistryTestBootstrap. The real AL's static
        // structure also requires two nonnull casing blocks, even though this test never scans a structure.
        Field instance = field(Loader.class, "instance");
        Object previousLoader = instance.get(null);
        Block previousSecond = GregTechAPI.sBlockCasings2, previousThird = GregTechAPI.sBlockCasings3;
        Thread thread = Thread.currentThread();
        String previousName = thread.getName();
        try {
            if (previousLoader == null) {
                Object headless = unsafe.allocateInstance(Loader.class);
                field(Loader.class, "namedMods").set(headless, Collections.emptyMap());
                instance.set(null, headless);
            }
            if (previousSecond == null) GregTechAPI.sBlockCasings2 = new Block(Material.iron) {};
            if (previousThird == null) GregTechAPI.sBlockCasings3 = new Block(Material.iron) {};
            Field hint = field(com.gtnewhorizon.structurelib.StructureLib.class, "blockHint");
            Object previousHint = hint.get(null);
            try {
                if (previousHint == null) hint.set(null, new Block(Material.iron) {});
                thread.setName("Server thread");
                Class.forName(MTEAssemblyLine.class.getName(), true, MatrixTopologyFixtures.class.getClassLoader());
            } finally {
                hint.set(null, previousHint);
            }
        } finally {
            thread.setName(previousName);
            GregTechAPI.sBlockCasings2 = previousSecond;
            GregTechAPI.sBlockCasings3 = previousThird;
            instance.set(null, previousLoader);
        }
    }

    static Method identityIndexMethod(String name) throws Exception {
        Class<?> index = Class.forName("com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyIdentityIndex");
        Method method = index.getDeclaredMethod(name, NativeAssemblySession.class);
        method.setAccessible(true);
        return method;
    }

    static NBTTagCompound savedNativeIdentity(UUID id) {
        NBTTagCompound identity = new NBTTagCompound(), root = new NBTTagCompound();
        identity.setInteger("schema", 1);
        identity.setLong("uuidMost", id.getMostSignificantBits());
        identity.setLong("uuidLeast", id.getLeastSignificantBits());
        identity.setLong("runSequence", 20);
        identity.setBoolean("recordedRunning", false);
        identity.setString("lastNativeEvent", "LOCAL_FINISHED");
        root.setTag("gtswnOrderedAssemblyController", identity);
        return root;
    }

    static OrderedPatternLayout bufferLayout(int[] variants) throws Exception {
        Class<?> fixtures = Class.forName("com.miaokatze.gtswn.common.assembly.pattern.AssemblyPatternFixtures");
        invoke(fixtures, "initialize", new Class<?>[0]);
        IAEStack<?>[] inputs = new IAEStack<?>[variants.length + 1];
        for (int i = 0; i < variants.length; i++) {
            ItemStack item = (ItemStack) invoke(fixtures, "input", new Class<?>[] { int.class }, 1);
            item.setItemDamage(variants[i]);
            inputs[i] = (IAEStack<?>) invoke(fixtures, "item", new Class<?>[] { ItemStack.class }, item);
        }
        inputs[variants.length] = (IAEStack<?>) invoke(
            fixtures,
            "fluid",
            new Class<?>[] { net.minecraftforge.fluids.FluidStack.class },
            FluidRegistryTestBootstrap.water(100));
        IAEItemStack output = (IAEItemStack) invoke(
            fixtures,
            "item",
            new Class<?>[] { ItemStack.class },
            invoke(fixtures, "output", new Class<?>[] { int.class }, 1));
        return OrderedPatternLayout.decode(
            (ICraftingPatternDetails) invoke(
                fixtures,
                "ultimate",
                new Class<?>[] { IAEStack[].class, IAEItemStack.class },
                inputs,
                output));
    }

    static boolean deliver(OrderedAssemblyGroup group, OrderedPatternLayout layout, int copies) throws Exception {
        IAEStack<?>[] inputs = layout.details()
            .getAEInputs()
            .clone();
        for (int i = 0; i < inputs.length; i++) inputs[i] = inputs[i].copy()
            .setStackSize(inputs[i].getStackSize() * copies);
        Class<?> fixtures = Class.forName("com.miaokatze.gtswn.common.assembly.pattern.AssemblyPatternFixtures");
        net.minecraft.inventory.InventoryCrafting table = (net.minecraft.inventory.InventoryCrafting) invoke(
            fixtures,
            "table",
            new Class<?>[] { IAEStack[].class },
            (Object) inputs);
        if (!group.accepting()) return false;
        if (field(OrderedAssemblyGroup.class, "stage").get(group) != OrderedAssemblyGroup.Stage.IDLE) {
            return group.accept(layout.details(), table);
        }
        Method accept = OrderedAssemblyGroup.class.getDeclaredMethod(
            "acceptInstalledVerified",
            OrderedPatternLayout.class,
            net.minecraft.inventory.InventoryCrafting.class,
            int.class);
        accept.setAccessible(true);
        return (Boolean) accept.invoke(group, layout, table, 0);
    }

    static OrderedPatternLayout layout(int itemCount, int[] fluidAmounts) throws Exception {
        Class<?> fixtures = Class.forName("com.miaokatze.gtswn.common.assembly.pattern.AssemblyPatternFixtures");
        invoke(fixtures, "initialize", new Class<?>[0]);
        IAEStack<?>[] inputs = new IAEStack<?>[itemCount + fluidAmounts.length];
        for (int i = 0; i < itemCount; i++) {
            ItemStack stack = (ItemStack) invoke(fixtures, "input", new Class<?>[] { int.class }, Integer.MAX_VALUE);
            inputs[i] = (IAEStack<?>) invoke(fixtures, "item", new Class<?>[] { ItemStack.class }, stack);
        }
        for (int i = 0; i < fluidAmounts.length; i++) inputs[itemCount + i] = (IAEStack<?>) invoke(
            fixtures,
            "fluid",
            new Class<?>[] { net.minecraftforge.fluids.FluidStack.class },
            FluidRegistryTestBootstrap.water(fluidAmounts[i]));
        ItemStack output = (ItemStack) invoke(fixtures, "output", new Class<?>[] { int.class }, 1);
        IAEItemStack result = (IAEItemStack) invoke(fixtures, "item", new Class<?>[] { ItemStack.class }, output);
        ICraftingPatternDetails details = (ICraftingPatternDetails) invoke(
            fixtures,
            "ultimate",
            new Class<?>[] { IAEStack[].class, IAEItemStack.class },
            inputs,
            result);
        return OrderedPatternLayout.decode(details);
    }

    static String key(int x, int y, int z) {
        return x + ":" + y + ":" + z;
    }

    static Object invoke(Class<?> type, String name, Class<?>[] signature, Object... arguments) throws Exception {
        Method method = type.getDeclaredMethod(name, signature);
        method.setAccessible(true);
        return method.invoke(null, arguments);
    }

    static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    static OrderedAssemblyGroup formed(MatrixAssemblyMember trigger) {
        OrderedAssemblyGroup.refreshTopology(trigger);
        return trigger.matrixPort()
            .group();
    }

    static void setFacing(MatrixAssemblyMember member, ForgeDirection facing) throws Exception {
        field(BaseMetaTileEntity.class, "mFacing").set(member.getBaseMetaTileEntity(), facing);
    }

    static void restoreLedger(OrderedAssemblyGroup group, NBTTagCompound ledger) throws Exception {
        Method restore = OrderedAssemblyGroup.class.getDeclaredMethod("restore", NBTTagCompound.class);
        restore.setAccessible(true);
        restore.invoke(group, ledger);
    }

    static void updateConnections(OrderedAssemblyGroup group) throws Exception {
        Method update = OrderedAssemblyGroup.class.getDeclaredMethod("updateConnections");
        update.setAccessible(true);
        update.invoke(group);
    }

    static AENetworkProxy proxyOnSideUpdate(IGridNode node, Runnable onSideUpdate) {
        return new AENetworkProxy(null, "test", null, true) {

            @Override
            public IGridNode getNode() {
                return node;
            }

            @Override
            public boolean isActive() {
                return true;
            }

            @Override
            public void setValidSides(EnumSet<ForgeDirection> sides) {
                onSideUpdate.run();
            }
        };
    }

    static ICraftingProviderHelper rejectingHelper(String message) {
        return (ICraftingProviderHelper) Proxy.newProxyInstance(
            ICraftingProviderHelper.class.getClassLoader(),
            new Class<?>[] { ICraftingProviderHelper.class },
            (proxy, method, args) -> {
                throw new AssertionError(message);
            });
    }

    static final class FixtureDataHatch extends MTEHatchDataAccess {

        private final List<RecipeAssemblyLine> recipes;

        FixtureDataHatch(List<RecipeAssemblyLine> recipes) {
            super("matrix_data_hatch", 4, new String[0], new ITexture[0][][]);
            this.recipes = recipes;
        }

        @Override
        public List<RecipeAssemblyLine> getAssemblyLineRecipes() {
            return recipes;
        }
    }

    static final class Graph {

        final Fixture fixture;
        final Map<MatrixAssemblyMember, Endpoint> nodes = new HashMap<>();

        Graph(Fixture fixture) throws Exception {
            this.fixture = fixture;
            for (MatrixAssemblyMember member : fixture.members) {
                Endpoint endpoint = new Endpoint();
                nodes.put(member, endpoint);
                field(MatrixAssemblyPort.class, "proxy")
                    .set(member.matrixPort(), new AENetworkProxy(null, "test", null, true) {

                        @Override
                        public IGridNode getNode() {
                            return endpoint.node;
                        }

                        @Override
                        public boolean isActive() {
                            return true;
                        }
                    });
            }
            for (int i = 1; i < fixture.members.size(); i++)
                connect(nodes.get(fixture.members.get(i - 1)), nodes.get(fixture.members.get(i)));
            fixture.members.get(0)
                .matrixPort()
                .networkChanged();
        }

        IGridConnection external(MatrixAssemblyMember member) {
            IGridConnection edge = connect(nodes.get(member), new Endpoint());
            member.matrixPort()
                .networkChanged();
            return edge;
        }

        void remove(IGridConnection edge) {
            for (Endpoint endpoint : nodes.values()) endpoint.edges.remove(edge);
            fixture.members.get(0)
                .matrixPort()
                .networkChanged();
        }

        int reads() {
            return nodes.values()
                .stream()
                .mapToInt(node -> node.reads)
                .sum();
        }

        private static IGridConnection connect(Endpoint left, Endpoint right) {
            IGridConnection edge = (IGridConnection) Proxy.newProxyInstance(
                IGridConnection.class.getClassLoader(),
                new Class<?>[] { IGridConnection.class },
                (proxy, method, args) -> {
                    if (method.getName()
                        .equals("getOtherSide")) return args[0] == left.node ? right.node : left.node;
                    if (method.getName()
                        .equals("equals")) return proxy == args[0];
                    throw new AssertionError(method);
                });
            left.edges.add(edge);
            right.edges.add(edge);
            return edge;
        }
    }

    static final class Endpoint {

        final List<IGridConnection> edges = new ArrayList<>();
        int reads;
        final IGridNode node = (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> {
                if (method.getName()
                    .equals("getConnections")) {
                    reads++;
                    return new ReadOnlyCollection<>(edges);
                }
                throw new AssertionError(method);
            });
    }

    static final class Fixture {

        final sun.misc.Unsafe unsafe;
        final FixtureWorld world;
        final List<MatrixAssemblyMember> members = new ArrayList<>();

        Fixture() throws Exception {
            Field singleton = field(sun.misc.Unsafe.class, "theUnsafe");
            unsafe = (sun.misc.Unsafe) singleton.get(null);
            world = (FixtureWorld) unsafe.allocateInstance(FixtureWorld.class);
            world.tiles = new HashMap<>();
            world.unloaded = new HashSet<>();
            field(World.class, "provider").set(world, new WorldProviderSurface());
        }

        List<MatrixAssemblyMember> items(boolean alongZ) throws Exception {
            List<MatrixAssemblyMember> items = new ArrayList<>();
            for (int i = 0; i < 5; i++) items.add(add(false, alongZ ? 0 : i, 64, alongZ ? i : 0));
            return items;
        }

        MatrixAssemblyMember add(boolean fluid, int x, int y, int z) throws Exception {
            return add(fluid, x, y, z, false);
        }

        MatrixAssemblyMember add(boolean fluid, int x, int y, int z, boolean mirror) throws Exception {
            Class<? extends MetaTileEntity> type = fluid ? MatrixFluidInputHatch.class : MatrixItemInputBus.class;
            MetaTileEntity meta = (MetaTileEntity) unsafe.allocateInstance(type);
            MatrixAssemblyMember member = (MatrixAssemblyMember) meta;
            field(type, "mirror").setBoolean(meta, mirror);
            MatrixAssemblyPort port = new MatrixAssemblyPort(member);
            field(type, "matrix").set(meta, port);
            field(CommonMetaTileEntity.class, "mInventory").set(meta, new ItemStack[fluid ? 0 : 1]);
            field(MatrixAssemblyPort.class, "proxy").set(port, new AENetworkProxy(null, "matrixProxy", null, true) {

                @Override
                public IGridNode getNode() {
                    return null;
                }
            });
            attach(meta, x, y, z);
            members.add(member);
            return member;
        }

        void attach(MetaTileEntity meta, int x, int y, int z) {
            QuietTile tile = new QuietTile();
            tile.setWorldObj(world);
            tile.xCoord = x;
            tile.yCoord = y;
            tile.zCoord = z;
            meta.setBaseMetaTileEntity(tile);
            world.tiles.put(key(x, y, z), tile);
        }

        MTEMultiBlockBase controller(OrderedAssemblyGroup group, int x) throws Exception {
            MTEMultiBlockBase controller = new FixtureController();
            for (MatrixAssemblyMember member : group.itemMembers())
                controller.mInputBusses.add((MTEHatchInputBus) member);
            for (MatrixAssemblyMember member : group.fluidMembers())
                controller.mInputHatches.add((MTEHatchInput) member);
            attach(controller, x, 64, 20);
            controller.mMachine = true;
            OrderedAssemblyGroup.controllerChecked(group.master(), controller, true);
            return controller;
        }

        int expectedMask(MatrixAssemblyMember member) {
            BaseMetaTileEntity tile = (BaseMetaTileEntity) member.getBaseMetaTileEntity();
            int mask = 0;
            for (ForgeDirection face : ForgeDirection.VALID_DIRECTIONS) {
                TileEntity other = world.tiles
                    .get(key(tile.xCoord + face.offsetX, tile.yCoord + face.offsetY, tile.zCoord + face.offsetZ));
                if (other instanceof BaseMetaTileEntity gt && gt.getMetaTileEntity() instanceof MatrixAssemblyMember)
                    mask |= face.flag;
            }
            return mask;
        }
    }

    static final class FixturePlayer extends EntityPlayerMP {

        List<IChatComponent> messages;

        private FixturePlayer() {
            super(null, null, null, null);
        }

        @Override
        public void addChatMessage(IChatComponent message) {
            messages.add(message);
        }

        String lastMessageKey() {
            return ((ChatComponentTranslation) messages.get(messages.size() - 1)).getKey();
        }
    }

    /** Ordinary native controller state without the client-only tooltip class initializer. */
    static final class FixtureController extends MTEMultiBlockBase {

        FixtureController() {
            super("matrix_topology_test");
        }

        @Override
        public String[] getDescription() {
            return new String[0];
        }

        @Override
        public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
            return new FixtureController();
        }

        @Override
        public ITexture[] getTexture(IGregTechTileEntity tile, ForgeDirection side, ForgeDirection facing, int color,
            boolean active, boolean redstone) {
            return new ITexture[0];
        }
    }

    static final class QuietTile extends BaseMetaTileEntity {

        @Override
        public void markDirty() {}
    }

    static final class FixtureWorld extends WorldServer {

        Map<String, TileEntity> tiles;
        Set<String> unloaded;
        int tileReads;
        long worldTime;

        private FixtureWorld() {
            super(null, (ISaveHandler) null, "fixture", 0, (WorldSettings) null, (Profiler) null);
        }

        @Override
        public boolean blockExists(int x, int y, int z) {
            return !unloaded.contains(key(x, y, z));
        }

        @Override
        public long getTotalWorldTime() {
            return worldTime;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            tileReads++;
            assertTrue("Topology must not load a missing chunk", blockExists(x, y, z));
            return tiles.get(key(x, y, z));
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }

        @Override
        public Entity getEntityByID(int id) {
            return null;
        }
    }
}
