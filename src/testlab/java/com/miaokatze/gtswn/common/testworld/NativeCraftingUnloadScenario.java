// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Future;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.ShapedRecipes;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.oredict.OreDictionary;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionMembership;
import com.miaokatze.gtswn.common.quantum.QuantumControllerRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;
import com.miaokatze.gtswn.common.quantum.QuantumTileLifecycle;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.definitions.IBlocks;
import appeng.api.definitions.IItemDefinition;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CraftingItemList;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.crafting.ICraftingJob;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPostPatternChangeListener;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.container.ContainerNull;
import appeng.helpers.PatternHelper;
import appeng.me.cache.CraftingGridCache;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.tile.AEBaseTile;
import appeng.tile.misc.TileInterface;
import appeng.tile.networking.TileController;
import appeng.tile.storage.TileDrive;
import appeng.util.Platform;
import appeng.util.item.AEItemStack;
import cpw.mods.fml.common.registry.GameRegistry;

/** Test-only isolation fixture. Actual processors, CPU jobs, and native pattern rebuilds. */
final class NativeCraftingUnloadScenario implements TestScenario {

    static final String ID = "quantum.native_crafting_unload";
    private static final int Y = TestWorldFixtures.Y, Z = -20;
    private static final int ANCHOR = -24, FIRST = -12, SECOND = 2, WIRED = 18, INPUT = 8;

    private final List<Integer> blocks = new ArrayList<>();
    private final Set<String> acceptedLinks = new HashSet<>();
    private FakePlayer owner;
    private ItemStack terminal;
    private TileEntityNetworkQuantumNode first, second;
    private TileInterface secondProvider;
    private Pattern extra;
    private Network quantum, wired;
    private IGrid originalQuantumGrid;
    private IGridNode sharedRelay;
    private IGridConnection originalUplink, firstBranch, secondBranch;
    private int phase;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Shared native quantum relay, real CPU outputs and an independent wired AE control across reload";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 900;
    }

    @Override
    public void start(TestContext ctx) {
        TestWorldFixtures.requireTestWorld(ctx.world());
        blocks.clear();
        acceptedLinks.clear();
        phase = 0;
        quantum = wired = null;
        owner = NativeSecurityStationSupport.actor(ctx, "owner");
        owner.setPosition(ANCHOR + .5, Y, Z + 2.5);
        terminal = GTSWNItemList.ME_Network_Quantum_Terminal.get(1);
        owner.inventory.setInventorySlotContents(0, terminal);
        IBlocks ae = AEApi.instance()
            .definitions()
            .blocks();
        quantum = new Network("quantum", place(ctx, ANCHOR, Z, ae.controller()));
        place(ctx, ANCHOR - 1, Z, ae.energyCellCreative());
        first = center(ctx, FIRST);
        second = center(ctx, SECOND);
        buildStorage(ctx, quantum, FIRST);
        secondProvider = (TileInterface) place(ctx, SECOND + 1, Z, ae.iface());
        place(ctx, SECOND + 2, Z, ae.molecularAssembler());
        wired = new Network("wired", place(ctx, WIRED, Z, ae.controller()));
        place(ctx, WIRED - 2, Z, ae.energyCellCreative());
        // A real plain glass cable separates the controller and its energy cell in the control.
        remember(ctx, WIRED - 1, Z);
        TileEntity ordinary = TestWorldFixtures.aeBlock(
            ctx.world(),
            WIRED - 1,
            Y,
            Z,
            ae.multiPart()
                .maybeBlock()
                .get());
        ItemStack cable = AEApi.instance()
            .definitions()
            .parts()
            .cableGlass()
            .stack(appeng.api.util.AEColor.Transparent, 1);
        require(
            ctx,
            cable != null && ((appeng.api.parts.IPartHost) ordinary).addPart(cable, ForgeDirection.UNKNOWN, owner)
                == ForgeDirection.UNKNOWN,
            "Ordinary control installs a native glass cable");
        buildStorage(ctx, wired, WIRED);
        List<Pattern> patterns = Pattern.select(ctx);
        quantum.pattern = patterns.get(0);
        wired.pattern = quantum.pattern;
        extra = patterns.get(1);
        require(
            ctx,
            !extra.output.isSameType(quantum.pattern.output),
            "Two distinct actual recipes contribute pattern providers");
        ctx.event("crafting_actual_native_recipes", "work=" + quantum.pattern.key + " extra=" + extra.key);
    }

    private void buildStorage(TestContext ctx, Network network, int x) {
        IBlocks ae = AEApi.instance()
            .definitions()
            .blocks();
        network.provider = (TileInterface) place(ctx, x + 1, Z, ae.iface());
        network.assembler = place(ctx, x + 2, Z, ae.molecularAssembler());
        TileDrive drive = (TileDrive) place(ctx, x, Z + 1, ae.drive());
        drive.setInventorySlotContents(
            0,
            AEApi.instance()
                .definitions()
                .items()
                .cell1k()
                .maybeStack(1)
                .get());
        network.drive = drive;
        place(ctx, x, Z - 1, ae.craftingStorage1k());
    }

    private TileEntity place(TestContext ctx, int x, int z, IItemDefinition definition) {
        remember(ctx, x, z);
        return TestWorldFixtures.aeOwnedBlock(
            ctx.world(),
            x,
            Y,
            z,
            definition.maybeStack(1)
                .get(),
            owner);
    }

    private TileEntityNetworkQuantumNode center(TestContext ctx, int x) {
        remember(ctx, x, Z);
        return TestWorldFixtures.placeQuantumNode(ctx.world(), x, Y, Z);
    }

    private void remember(TestContext ctx, int x, int z) {
        require(
            ctx,
            ctx.world()
                .isAirBlock(x, Y, z),
            "Owned native crafting fixture coordinate is vacant");
        blocks.add((x << 16) | (z & 0xffff));
    }

    @Override
    public void tick(TestContext ctx) throws Exception {
        if (phase == 0) {
            if (!ItemNetworkQuantumTerminal.isControllerActive((TileController) quantum.controller)) return;
            ((ItemNetworkQuantumTerminal) terminal.getItem()).onItemUseFirst(
                terminal,
                owner,
                ctx.world(),
                ANCHOR,
                Y,
                Z,
                ForgeDirection.SOUTH.ordinal(),
                .5F,
                .5F,
                .5F);
            require(ctx, ItemNetworkQuantumTerminal.isBound(terminal), "Actual terminal bound the quantum controller");
            ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, first, owner);
            ItemNetworkQuantumTerminal.applyAnchorToNode(terminal, second, owner);
            phase = 1;
            return;
        }
        if (phase == 1) {
            if (!ready(ctx)) return;
            quantum.pattern.install(quantum.provider);
            wired.pattern.install(wired.provider);
            extra.install(secondProvider);
            phase = 2;
            return;
        }
        if (phase == 2 || phase == 5) {
            if (!ready(ctx) || !quantum.publishes(ctx.world(), quantum.pattern)
                || !quantum.publishes(ctx.world(), extra)
                || !wired.publishes(ctx.world(), wired.pattern)) return;
            if (phase == 5) {
                IGridNode restoredAnchor = nativeNode(quantum.controller);
                IGridConnection restoredUplink = QuantumSharedBridgeHub.uplinkFor(sharedRelay);
                require(
                    ctx,
                    sharesBranches() && restoredUplink != originalUplink
                        && connected(restoredUplink, sharedRelay, restoredAnchor)
                        && restoredAnchor.getGrid() == sharedRelay.getGrid()
                        && sharedRelay.getConnections()
                            .size() == 3,
                    "Reload connects one new uplink to the original relay and both retained branches");
                require(
                    ctx,
                    wired.crafting() == wired.originalCache,
                    "Unrelated wired network retains the same native crafting cache after reload");
            }
            quantum.submitPlan(ctx);
            wired.submitPlan(ctx);
            ++phase;
            return;
        }
        if (phase == 3 || phase == 6) {
            boolean quantumDone = quantum.finishCraft(ctx, acceptedLinks);
            boolean wiredDone = wired.finishCraft(ctx, acceptedLinks);
            if (quantum.cpu != null && wired.cpu != null && quantum.cpu == wired.cpu) {
                throw new IllegalStateException("The independent networks used the same native CPU");
            }
            if (!quantumDone || !wiredDone) return;
            if (phase == 6) {
                require(ctx, acceptedLinks.size() == 4, "Four distinct native standalone CPU links retired");
                ctx.pass(
                    "Both native grids finish real CPU jobs before and after the shared controller unload and reload");
                return;
            }
            phase = 4;
            return;
        }
        unloadAndReload(ctx);
        phase = 5;
    }

    private boolean ready(TestContext ctx) {
        if (!first.isLinked() || !second.isLinked()
            || !quantum.ready()
            || !wired.ready()
            || !Network.joined(secondProvider, quantum.grid())) return false;
        require(
            ctx,
            quantum.grid() != wired.grid(),
            "Two powered providers share the quantum grid while the real wired control stays independent");
        return true;
    }

    private void unloadAndReload(TestContext ctx) throws Exception {
        IGridNode anchor = nativeNode(quantum.controller);
        originalQuantumGrid = anchor.getGrid();
        sharedRelay = QuantumSharedBridgeHub.relayFor(first.getCoreGridNode());
        firstBranch = QuantumSharedBridgeHub.branchFor(first.getCoreGridNode());
        secondBranch = QuantumSharedBridgeHub.branchFor(second.getCoreGridNode());
        originalUplink = QuantumSharedBridgeHub.uplinkFor(sharedRelay);
        require(
            ctx,
            sharesBranches() && sharedRelay.getGrid() == originalQuantumGrid
                && connected(originalUplink, sharedRelay, anchor)
                && sharedRelay.getConnections()
                    .size() == 3,
            "The old controller has a single reciprocal uplink to the relay with two retained branches");
        CraftingGridCache old = quantum.crafting();
        wired.originalCache = wired.crafting();
        int[] rebuilds = new int[2];
        ICraftingPostPatternChangeListener quantumListener = () -> rebuilds[0]++;
        ICraftingPostPatternChangeListener wiredListener = () -> rebuilds[1]++;
        Field depth = CraftingGridCache.class.getDeclaredField("pauseRebuilds");
        depth.setAccessible(true);
        int before = depth.getInt(null);
        old.addPostPatternChangeListeners(quantumListener);
        wired.originalCache.addPostPatternChangeListeners(wiredListener);
        try {
            long operation = ctx.operationStart();
            QuantumTileLifecycle.unloaded(quantum.controller);
            ctx.operationEnd("crafting.native_controller_preunload", operation);
            int after = depth.getInt(null);
            require(
                ctx,
                before == 0 && before == after
                    && endpoints(originalUplink) == 0
                    && QuantumSharedBridgeHub.uplinkFor(sharedRelay) == null
                    && sharedRelay.getConnections()
                        .size() == 2
                    && sharesBranches()
                    && sharedRelay.getGrid() == originalQuantumGrid
                    && anchor.getGrid() != originalQuantumGrid
                    && !first.isLinked()
                    && !second.isLinked(),
                "Native unload cuts the controller uplink and keeps both branches on the original grid");
            ctx.event(
                "crafting_preunload_rebuilds",
                "quantum=" + rebuilds[0] + " wired=" + rebuilds[1] + " depthBefore=" + before + " depthAfter=" + after);
            // Both crafting providers stay on the surviving grid when the controller uplink goes away.
            require(
                ctx,
                sharedRelay.getGrid()
                    .getCache(ICraftingGrid.class) == old && rebuilds[0] == 0
                    && rebuilds[1] == 0
                    && wired.publishes(ctx.world(), wired.pattern),
                "The original quantum cache and the independent wired cache keep their providers during uplink loss");
            quantum.controller = TestWorldFixtures.reload(ctx.world(), quantum.controller);
            ctx.event("crafting_tile_reload_rebuilds", "quantumOldCache=" + rebuilds[0] + " wired=" + rebuilds[1]);
            require(
                ctx,
                rebuilds[1] == 0 && wired.crafting() == wired.originalCache,
                "Reloading the affected controller does not rebuild the independent wired crafting cache");
        } finally {
            old.removePostPatternChangeListeners(quantumListener);
            wired.originalCache.removePostPatternChangeListeners(wiredListener);
        }
    }

    private boolean sharesBranches() {
        if (!QuantumSharedBridgeHub.isRelay(sharedRelay)) return false;
        IGrid grid = sharedRelay.getGrid();
        IGridNode firstCenter = first.getCoreGridNode(), secondCenter = second.getCoreGridNode();
        return grid != null && firstCenter != null
            && firstCenter.getGrid() == grid
            && secondCenter != null
            && secondCenter.getGrid() == grid
            && QuantumSharedBridgeHub.relayFor(firstCenter) == sharedRelay
            && QuantumSharedBridgeHub.relayFor(secondCenter) == sharedRelay
            && QuantumSharedBridgeHub.branchFor(firstCenter) == firstBranch
            && QuantumSharedBridgeHub.branchFor(secondCenter) == secondBranch
            && firstBranch != secondBranch
            && connected(firstBranch, sharedRelay, firstCenter)
            && connected(secondBranch, sharedRelay, secondCenter);
    }

    private static boolean connected(IGridConnection edge, IGridNode first, IGridNode second) {
        return edge != null && first != null
            && second != null
            && (edge.a() == first && edge.b() == second || edge.a() == second && edge.b() == first)
            && edge.getDirection(first) == ForgeDirection.UNKNOWN
            && endpoints(edge) == 2;
    }

    private static int endpoints(IGridConnection edge) {
        return (QuantumConnectionMembership.contains(edge.a(), edge) ? 1 : 0)
            + (QuantumConnectionMembership.contains(edge.b(), edge) ? 1 : 0);
    }

    private static IGridNode nativeNode(TileEntity tile) {
        return ((IGridHost) tile).getGridNode(ForgeDirection.UNKNOWN);
    }

    private static void require(TestContext ctx, boolean condition, String text) {
        TestWorldFixtures.require(ctx, condition, text);
    }

    @Override
    public void cleanup(TestContext ctx) {
        if (quantum != null) quantum.cancel();
        if (wired != null) wired.cancel();
        if (quantum != null) QuantumControllerRegistry.get(ctx.world())
            .dequantize(ANCHOR, Y, Z);
        for (int encoded : blocks) {
            int x = encoded >> 16, z = (short) encoded;
            TileEntity tile = ctx.world()
                .getTileEntity(x, Y, z);
            if (tile instanceof AEBaseTile) ((AEBaseTile) tile).disableDrops();
            ctx.world()
                .setBlockToAir(x, Y, z);
        }
        blocks.clear();
        if (owner != null) owner.inventory.clearInventory(null, -1);
    }

    private static final class Pattern {

        final ItemStack stack;
        final IAEItemStack material, output;
        final int inputCount;
        final String key;

        private Pattern(ItemStack stack, IAEItemStack material, IAEItemStack output, int inputCount, String key) {
            this.stack = stack;
            this.material = material;
            this.output = output;
            this.inputCount = inputCount;
            this.key = key;
        }

        static List<Pattern> select(TestContext ctx) {
            List<RecipeTemplate> candidates = new ArrayList<>();
            // One test setup pass over the pack's actual registered, deterministic native recipes.
            for (Object entry : CraftingManager.getInstance()
                .getRecipeList()) {
                if (!(entry instanceof IRecipe)) continue;
                RecipeTemplate template = RecipeTemplate.nativeRecipe((IRecipe) entry);
                if (template != null) candidates.add(template);
            }
            candidates.sort(Comparator.comparing(template -> template.key));
            List<Pattern> result = new ArrayList<>();
            for (RecipeTemplate candidate : candidates) {
                Pattern pattern = craft(ctx, candidate);
                if (pattern == null || (!result.isEmpty() && result.get(0).output.isSameType(pattern.output))) continue;
                result.add(pattern);
                if (result.size() == 2) return result;
            }
            throw new IllegalStateException(
                "The registered pack has fewer than two deterministic native homogeneous "
                    + "recipes validated by the production AE pattern parser; templates="
                    + candidates.size());
        }

        private static Pattern craft(TestContext ctx, RecipeTemplate template) {
            InventoryCrafting table = new InventoryCrafting(new ContainerNull(), 3, 3);
            for (int slot = 0; slot < 9; slot++) {
                if ((template.mask & (1 << slot)) != 0) table.setInventorySlotContents(slot, template.material.copy());
            }
            IRecipe recipe = Platform.findMatchingRecipe(table, ctx.world());
            if (recipe != template.recipe) return null;
            ItemStack output = recipe.getCraftingResult(table);
            if (!ItemStack.areItemStacksEqual(output, template.declared)) return null;
            NBTTagList inputList = new NBTTagList(), outputList = new NBTTagList();
            for (int slot = 0; slot < 9; slot++) {
                ItemStack input = table.getStackInSlot(slot);
                inputList.appendTag(
                    input == null ? new NBTTagCompound()
                        : Platform.writeStackNBT(AEItemStack.create(input), new NBTTagCompound()));
            }
            outputList.appendTag(Platform.writeStackNBT(AEItemStack.create(output), new NBTTagCompound()));
            NBTTagCompound data = new NBTTagCompound();
            data.setBoolean("crafting", true);
            data.setTag("in", inputList);
            data.setTag("out", outputList);
            ItemStack stack = AEApi.instance()
                .definitions()
                .items()
                .encodedPattern()
                .maybeStack(1)
                .get();
            stack.setTagCompound(data);
            PatternHelper nativePattern = new PatternHelper(stack, ctx.world());
            IAEItemStack material = AEItemStack.create(template.material), result = AEItemStack.create(output);
            IAEItemStack[] inputs = nativePattern.getCondensedInputs(), outputs = nativePattern.getCondensedOutputs();
            int count = Integer.bitCount(template.mask);
            require(
                ctx,
                nativePattern.isCraftable() && inputs.length == 1
                    && inputs[0].isSameType(material)
                    && inputs[0].getStackSize() == count
                    && outputs.length == 1
                    && outputs[0].isSameType(result)
                    && outputs[0].getStackSize() == result.getStackSize()
                    && ItemStack.areItemStacksEqual(nativePattern.getOutput(table, ctx.world()), output),
                "Native AE assembler pattern verifies the precise selected recipe " + template.key);
            return new Pattern(stack, material, result, count, template.key);
        }

        void install(TileInterface tile) {
            tile.getInventoryByName("patterns")
                .setInventorySlotContents(0, stack.copy());
        }
    }

    private static final class RecipeTemplate {

        final IRecipe recipe;
        final ItemStack material, declared;
        final int mask;
        final String key;

        RecipeTemplate(IRecipe recipe, ItemStack material, ItemStack declared, int mask) {
            this.recipe = recipe;
            this.material = material.copy();
            this.material.stackSize = 1;
            this.declared = declared.copy();
            this.mask = mask;
            this.key = identity(material) + "*"
                + Integer.bitCount(mask)
                + ">"
                + identity(declared)
                + "*"
                + declared.stackSize
                + "@"
                + Integer.toHexString(mask);
        }

        static RecipeTemplate nativeRecipe(IRecipe recipe) {
            ItemStack[] ingredients;
            int width;
            if (recipe.getClass() == ShapedRecipes.class) {
                ShapedRecipes shaped = (ShapedRecipes) recipe;
                ingredients = shaped.recipeItems;
                width = shaped.recipeWidth;
                if (width < 1 || width > 3
                    || shaped.recipeHeight < 1
                    || shaped.recipeHeight > 3
                    || ingredients.length != width * shaped.recipeHeight) return null;
            } else if (recipe.getClass() == ShapelessRecipes.class) {
                List<ItemStack> shapeless = ((ShapelessRecipes) recipe).recipeItems;
                ingredients = shapeless.toArray(new ItemStack[0]);
                width = 3;
            } else {
                return null;
            }
            ItemStack output = recipe.getRecipeOutput(), input = null;
            if (!eligible(output) || output.stackSize < 1 || output.stackSize > output.getMaxStackSize()) return null;
            int mask = 0;
            for (int i = 0; i < ingredients.length; i++) {
                ItemStack ingredient = ingredients[i];
                if (ingredient == null) continue;
                if (!eligible(ingredient) || ingredient.stackSize != 1
                    || ingredient.getItem()
                        .hasContainerItem(ingredient)
                    || (input != null && !input.isItemEqual(ingredient))) return null;
                input = ingredient;
                mask |= 1 << (i % width + 3 * (i / width));
            }
            if (input == null || input.isItemEqual(output) || Integer.bitCount(mask) >= INPUT) return null;
            return new RecipeTemplate(recipe, input, output, mask);
        }

        static boolean eligible(ItemStack stack) {
            return stack != null && stack.getItem() != null
                && !stack.hasTagCompound()
                && stack.getItemDamage() >= 0
                && stack.getItemDamage() < OreDictionary.WILDCARD_VALUE
                && identity(stack).startsWith("minecraft:");
        }

        private static String identity(ItemStack stack) {
            return String.valueOf(GameRegistry.findUniqueIdentifierFor(stack.getItem())) + ":" + stack.getItemDamage();
        }
    }

    private static final class Network {

        final String name;
        TileEntity controller;
        TileDrive drive;
        TileInterface provider;
        TileEntity assembler;
        Pattern pattern;
        CraftingGridCache originalCache;
        Future<ICraftingJob> planning;
        ICraftingLink job;
        CraftingCPUCluster cpu;
        long submittedAt;
        boolean done;

        private Network(String name, TileEntity controller) {
            this.name = name;
            this.controller = controller;
        }

        private IGrid grid() {
            return nativeNode(controller).getGrid();
        }

        private CraftingGridCache crafting() {
            return (CraftingGridCache) grid().getCache(ICraftingGrid.class);
        }

        private IMEMonitor<IAEItemStack> storage() {
            return ((IStorageGrid) grid().getCache(IStorageGrid.class)).getItemInventory();
        }

        boolean ready() {
            IGridNode anchor = nativeNode(controller);
            return anchor != null && anchor.isActive()
                && joined(drive, anchor.getGrid())
                && joined(provider, anchor.getGrid())
                && joined(assembler, anchor.getGrid())
                && crafting().getCpus()
                    .size() == 1;
        }

        private static boolean joined(TileEntity tile, IGrid grid) {
            IGridNode node = nativeNode(tile);
            return node != null && node.getGrid() == grid && node.isActive();
        }

        boolean publishes(WorldServer world, Pattern expected) {
            IAEItemStack listed = storage().getStorageList()
                .findPrecise(expected.output);
            return listed != null && listed.isCraftable()
                && !crafting().getCraftingFor(expected.output, null, -1, world)
                    .isEmpty();
        }

        void submitPlan(TestContext ctx) {
            IAEItemStack material = pattern.material.copy()
                .setStackSize(INPUT);
            require(
                ctx,
                amount(material) == 0 && amount(pattern.output) == 0,
                name + " starts with inspected empty input/output, so no stored output can satisfy the job");
            require(
                ctx,
                storage().injectItems(material, Actionable.MODULATE, source()) == null,
                name + " actual drive accepts the exact inputs");
            planning = crafting().beginCraftingJob(ctx.world(), grid(), source(), pattern.output.copy(), null);
            require(ctx, planning != null, name + " actual crafting planner accepted the request");
            job = null;
            cpu = null;
            done = false;
        }

        boolean finishCraft(TestContext ctx, Set<String> acceptedLinks) throws Exception {
            if (done) return true;
            if (job == null) {
                if (!planning.isDone()) return false;
                ICraftingJob planned = planning.get();
                require(ctx, !planned.isSimulation(), name + " uses real stored materials in the computed job");
                cpu = (CraftingCPUCluster) crafting().getCpus()
                    .iterator()
                    .next();
                job = crafting().submitJob(planned, null, cpu, false, source());
                require(
                    ctx,
                    job != null && job.isStandalone()
                        && cpu.getGrid() == grid()
                        && cpu.isActive()
                        && cpu.getLastCraftingLink() == job
                        && cpu.getUsedStorage() > 0
                        && acceptedLinks.add(job.getCraftingID()),
                    name + " actual independent AE CPU retained its unique job");
                submittedAt = ctx.tick();
                return false;
            }
            if (job.isCanceled()) require(ctx, false, name + " production CPU did not cancel the real job");
            long ticks = ctx.tick() - submittedAt;
            // AE clears the CPU's standalone link on completion without marking the detached link done.
            if (cpu.getLastCraftingLink() == job) return false;
            require(
                ctx,
                cpu.getLastCraftingLink() == null && cpu.isActive()
                    && cpu.getGrid() == grid()
                    && cpu.getUsedStorage() == 0
                    && cpu.getStackAmount(pattern.output, CraftingItemList.PENDING) == 0
                    && cpu.getStackAmount(pattern.output, CraftingItemList.ACTIVE) == 0
                    && cpu.getStackAmount(pattern.material, CraftingItemList.STORAGE) == 0,
                name + " actual native CPU retired this exact standalone work and holds no residual work or material");
            IAEItemStack material = pattern.material.copy();
            long output = amount(pattern.output), remaining = amount(material);
            require(
                ctx,
                output == pattern.output.getStackSize() && remaining == INPUT - pattern.inputCount,
                name + " native CPU produced exact output and conserved the real inputs");
            require(
                ctx,
                storage().extractItems(pattern.output.copy(), Actionable.MODULATE, source())
                    .getStackSize() == output
                    && storage().extractItems(material.setStackSize(remaining), Actionable.MODULATE, source())
                        .getStackSize() == remaining,
                name + " output and the remaining inputs can be read back from the real native drive");
            ctx.event(
                "crafting_business_witness",
                name + "; output="
                    + output
                    + "; input="
                    + INPUT
                    + "; consumed="
                    + pattern.inputCount
                    + "; remaining="
                    + remaining
                    + "; link="
                    + job.getCraftingID()
                    + "; nativeCpuRetired=true; standaloneLinkDone="
                    + job.isDone()
                    + "; completionTicks="
                    + ticks);
            done = true;
            return true;
        }

        private long amount(IAEItemStack item) {
            IAEItemStack stored = storage().getStorageList()
                .findPrecise(item);
            return stored == null ? 0 : stored.getStackSize();
        }

        private MachineSource source() {
            return new MachineSource((IActionHost) controller);
        }

        void cancel() {
            if (planning != null && !planning.isDone()) planning.cancel(true);
            if (job != null && cpu.getLastCraftingLink() == job && !job.isCanceled()) job.cancel();
        }
    }
}
