// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.command.ICommandSender;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.assembly.MatrixAssemblyMember;
import com.miaokatze.gtswn.common.assembly.OrderedAssemblyGroup;
import com.miaokatze.gtswn.common.assembly.pattern.OrderedPatternLayout;

import appeng.api.AEApi;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.container.ContainerNull;
import appeng.util.Platform;
import appeng.util.inv.MEInventoryCrafting;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.GregTechAPI;
import gregtech.api.covers.CoverRegistry;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.VoidingMode;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;
import gregtech.common.tileentities.machines.multi.MTEAssemblyLine;
import tectech.thing.CustomItemList;

/**
 * Explicit OPIS benchmark: 10 full-length (16 item + 4 fluid) Assembly Lines, each with a Debug Data Access Hatch and
 * 200 distinct Assembly Line patterns installed, all actively working during a 200-tick OPIS profiling window.
 */
final class MatrixOpisBenchScenario implements TestScenario {

    private static final int LINES = 10;
    private static final int INPUTS = 16;
    private static final int FLUIDS = 4;
    private static final int TARGET_PATTERNS = 200;
    private static final int OPIS_WINDOW_TICKS = 200;

    private static final class LineFixture {

        final int index;
        final BaseMetaTileEntity controllerTile;
        final MTEAssemblyLine controller;
        final MTEHatchOutputBus output;
        final MatrixAssemblyMember firstBus;
        OrderedAssemblyGroup group;
        int recipeIndex;
        int pushedBatches;
        int observedRuns;
        int lastProgress;

        LineFixture(int index, BaseMetaTileEntity controllerTile, MTEAssemblyLine controller, MTEHatchOutputBus output,
            MatrixAssemblyMember firstBus) {
            this.index = index;
            this.controllerTile = controllerTile;
            this.controller = controller;
            this.output = output;
            this.firstBus = firstBus;
        }
    }

    private final List<LineFixture> lines = new ArrayList<>();
    private final List<ItemStack> encodedPatterns = new ArrayList<>();
    private final List<OrderedPatternLayout> decodedLayouts = new ArrayList<>();
    private final List<Integer> runnableIndices = new ArrayList<>();
    private int stage;
    private long stageTick;
    private int activeTicksAllTen;

    @Override
    public String id() {
        return "ordered_assembly.opis_bench";
    }

    @Override
    public String description() {
        return "OPIS live benchmark: 10 full-length ALs, 200 patterns each, Debug Data Access Hatch, all actively working";
    }

    @Override
    public boolean includeInAll() {
        return false;
    }

    @Override
    public int timeoutTicks() {
        return 3600;
    }

    @Override
    public void start(TestContext ctx) throws Exception {
        lines.clear();
        encodedPatterns.clear();
        decodedLayouts.clear();
        stage = 0;
        stageTick = ctx.tick();
        activeTicksAllTen = 0;

        selectPatterns(ctx);
        var owner = TestActors.player(ctx.world(), "owner");
        ItemStack debugDataAccess = CustomItemList.hatch_DebugDataAccess.get(1);
        require(ctx, debugDataAccess != null, "Debug Data Access Hatch item is registered");

        for (int idx = 0; idx < LINES; idx++) {
            int baseX = 0;
            int baseY = 72 + (idx / 5) * 10;
            int baseZ = -20 + (idx % 5) * 9;
            BaseMetaTileEntity controllerTile = TestWorldFixtures.machine(
                ctx.world(),
                baseX,
                baseY,
                baseZ,
                ItemList.Machine_Multi_Assemblyline.get(1),
                owner.getUniqueID());
            MTEAssemblyLine controller = (MTEAssemblyLine) controllerTile.getMetaTileEntity();
            controller.setVoidingMode(VoidingMode.VOID_NONE);
            controller.mWrench = controller.mScrewdriver = controller.mSoftMallet = controller.mHardHammer = controller.mSolderingTool = controller.mCrowbar = true;
            controller.mEfficiency = 10000;

            MatrixAssemblyMember firstBus = null;
            int[] firstBusPos = null;
            for (int i = 0; i < INPUTS; i++) {
                setRelBlock(ctx.world(), controller, baseX, baseY, baseZ, i, -1, 1, GregTechAPI.sBlockCasings2, 0);
                if (i != 0)
                    setRelBlock(ctx.world(), controller, baseX, baseY, baseZ, i, 0, 0, GregTechAPI.sBlockCasings3, 10);
                setRelBlock(ctx.world(), controller, baseX, baseY, baseZ, i, 0, 1, GregTechAPI.sBlockCasings2, 9);
                setRelBlock(ctx.world(), controller, baseX, baseY, baseZ, i, 0, 2, GregTechAPI.sBlockCasings3, 10);
                setRelBlock(ctx.world(), controller, baseX, baseY, baseZ, i, 1, 0, Blocks.glass, 0);
                setRelBlock(ctx.world(), controller, baseX, baseY, baseZ, i, 1, 1, GregTechAPI.sBlockCasings2, 5);
                setRelBlock(ctx.world(), controller, baseX, baseY, baseZ, i, 1, 2, Blocks.glass, 0);
                setRelBlock(ctx.world(), controller, baseX, baseY, baseZ, i, 2, 0, GregTechAPI.sBlockCasings2, 0);
                setRelBlock(ctx.world(), controller, baseX, baseY, baseZ, i, 2, 2, GregTechAPI.sBlockCasings2, 0);
                int[] p = relPos(controller, baseX, baseY, baseZ, i, 2, 1);
                BaseMetaTileEntity bus = TestWorldFixtures.machine(
                    ctx.world(),
                    p[0],
                    p[1],
                    p[2],
                    GTSWNItemList.Matrix_Grouped_Item_Input_ME.get(1),
                    owner.getUniqueID());
                bus.setFrontFacing(ForgeDirection.DOWN);
                if (i == 0) {
                    firstBus = (MatrixAssemblyMember) bus.getMetaTileEntity();
                    firstBusPos = p;
                }
            }
            for (int i = 0; i < FLUIDS; i++) {
                int[] p = relPos(controller, baseX, baseY, baseZ, i, 2, 0);
                BaseMetaTileEntity hatch = TestWorldFixtures.machine(
                    ctx.world(),
                    p[0],
                    p[1],
                    p[2],
                    GTSWNItemList.Matrix_Grouped_Fluid_Input_ME.get(1),
                    owner.getUniqueID());
                hatch.setFrontFacing(ForgeDirection.DOWN);
            }
            int[] outPos = relPos(controller, baseX, baseY, baseZ, INPUTS - 1, 2, 0);
            BaseMetaTileEntity outputTile = TestWorldFixtures.machine(
                ctx.world(),
                outPos[0],
                outPos[1],
                outPos[2],
                ItemList.Hatch_Output_Bus_LV.get(1),
                owner.getUniqueID());
            outputTile.setFrontFacing(ForgeDirection.DOWN);
            MTEHatchOutputBus output = (MTEHatchOutputBus) outputTile.getMetaTileEntity();

            int[] maintPos = relPos(controller, baseX, baseY, baseZ, 0, 2, 2);
            BaseMetaTileEntity maint = TestWorldFixtures.machine(
                ctx.world(),
                maintPos[0],
                maintPos[1],
                maintPos[2],
                ItemList.Hatch_Maintenance.get(1),
                owner.getUniqueID());
            maint.setFrontFacing(ForgeDirection.DOWN);

            int[] dataPos = relPos(controller, baseX, baseY, baseZ, 1, 0, 2);
            BaseMetaTileEntity dataHatch = TestWorldFixtures
                .machine(ctx.world(), dataPos[0], dataPos[1], dataPos[2], debugDataAccess.copy(), owner.getUniqueID());
            dataHatch.setFrontFacing(ForgeDirection.NORTH);

            int[] energyPos = relPos(controller, baseX, baseY, baseZ, 0, -1, 1);
            BaseMetaTileEntity energyTile = TestWorldFixtures.machine(
                ctx.world(),
                energyPos[0],
                energyPos[1],
                energyPos[2],
                ItemList.Hatch_Energy_UHV.get(1),
                owner.getUniqueID());
            energyTile.setFrontFacing(ForgeDirection.UP);
            energyTile.attachCover(
                CoverRegistry.buildCover(ItemList.Cover_Wireless_Energy_Debug.get(1), ForgeDirection.UP, energyTile));

            // Powered ME controller directly beneath the first item bus so each group has an active external ME link.
            TestWorldFixtures.aeOwnedBlock(
                ctx.world(),
                firstBusPos[0],
                firstBusPos[1] - 1,
                firstBusPos[2],
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .controller()
                    .maybeStack(1)
                    .get(),
                owner);
            TestWorldFixtures.aeOwnedBlock(
                ctx.world(),
                firstBusPos[0],
                firstBusPos[1] - 2,
                firstBusPos[2],
                AEApi.instance()
                    .definitions()
                    .blocks()
                    .energyCellCreative()
                    .maybeStack(1)
                    .get(),
                owner);

            boolean formed = controller.checkStructure(true, controllerTile);
            require(
                ctx,
                formed && controller.mMachine
                    && controller.mInputBusses.size() == INPUTS
                    && controller.mInputHatches.size() == FLUIDS,
                "Full-length Assembly Line #" + idx
                    + " formed="
                    + formed
                    + " items="
                    + controller.mInputBusses.size()
                    + " fluids="
                    + controller.mInputHatches.size());
            OrderedAssemblyGroup.refreshTopology(firstBus);
            OrderedAssemblyGroup group = firstBus.matrixPort()
                .group();
            require(ctx, group != null && group.editable(), "Matrix group #" + idx + " formed and editable");

            // Install 200 distinct Assembly Line patterns into this group's master pattern bank.
            var bank = group.master()
                .matrixPort()
                .patterns();
            for (int p = 0; p < encodedPatterns.size(); p++) {
                bank.setStackInSlot(
                    p,
                    encodedPatterns.get(p)
                        .copy());
            }

            LineFixture lf = new LineFixture(idx, controllerTile, controller, output, firstBus);
            lf.group = group;
            lf.recipeIndex = idx % encodedPatterns.size();
            lines.add(lf);
        }

        ctx.event(
            "bench_setup",
            "lines=" + lines.size()
                + "; hatchesPerLine="
                + (INPUTS + FLUIDS)
                + "; totalMatrixHatches="
                + (lines.size() * (INPUTS + FLUIDS))
                + "; patternsPerLine="
                + encodedPatterns.size()
                + "; totalRegistryALRecipes="
                + RecipeAssemblyLine.sAssemblylineRecipes.size());
        stage = 1;
        stageTick = ctx.tick();
    }

    @Override
    public void tick(TestContext ctx) throws Exception {
        if (stage == 1) {
            if (ctx.tick() - stageTick < 40) return;
            for (LineFixture lf : lines) {
                lf.group = lf.firstBus.matrixPort()
                    .group();
                if (lf.group == null || !lf.group.master()
                    .matrixPort()
                    .getProxy()
                    .isActive() || !lf.group.accepting()) {
                    if (ctx.tick() - stageTick > 400) throw new IllegalStateException(
                        "Line #" + lf.index
                            + " did not become active/accepting: reason="
                            + (lf.group == null ? "null" : lf.group.reason()));
                    return;
                }
            }
            for (LineFixture lf : lines) pushBatch(lf);
            stage = 2;
            stageTick = ctx.tick();
            return;
        }

        int running = 0;
        for (LineFixture lf : lines) {
            for (int s = 0; s < lf.output.mInventory.length; s++) lf.output.mInventory[s] = null;
            if (lf.controller.mMaxProgresstime > 0) {
                running++;
                if (lf.controller.mProgresstime < lf.lastProgress || lf.lastProgress == 0) lf.observedRuns++;
                lf.lastProgress = lf.controller.mProgresstime;
            }
            if (lf.group != null && lf.group.accepting() && lf.group.stage() == OrderedAssemblyGroup.Stage.IDLE) {
                lf.recipeIndex = (lf.recipeIndex + 1) % encodedPatterns.size();
                pushBatch(lf);
            }
        }

        if (stage == 2) {
            if (running == LINES) {
                runOpisCommand("opis_reset");
                runOpisCommand("opis_start");
                stage = 3;
                stageTick = ctx.tick();
                ctx.event("opis_started", "runningLines=" + running + "; startTick=" + ctx.tick());
            } else if (ctx.tick() - stageTick > 200) {
                throw new IllegalStateException("Only " + running + "/" + LINES + " Assembly Lines started working");
            }
            return;
        }

        if (stage == 3) {
            if (running == LINES) activeTicksAllTen++;
            if (ctx.tick() - stageTick >= OPIS_WINDOW_TICKS) {
                runOpisCommand("opis_stop");
                String teReport = runOpisCommand("opis_te");
                String opisReflection = collectOpisTileEntitySummary();
                int totalPushed = 0;
                int totalRuns = 0;
                for (LineFixture lf : lines) {
                    totalPushed += lf.pushedBatches;
                    totalRuns += lf.observedRuns;
                }
                ctx.event(
                    "opis_bench_result",
                    "windowTicks=" + OPIS_WINDOW_TICKS
                        + "; activeTicksAllTen="
                        + activeTicksAllTen
                        + "; totalPushedBatches="
                        + totalPushed
                        + "; totalObservedRuns="
                        + totalRuns);
                ctx.event("opis_te_command", teReport);
                ctx.event("opis_te_summary", opisReflection);
                require(
                    ctx,
                    activeTicksAllTen >= OPIS_WINDOW_TICKS / 2,
                    "All 10 Assembly Lines actively worked during the OPIS window: activeTicksAllTen="
                        + activeTicksAllTen);
                ctx.pass(
                    "OPIS benchmark completed: 10 full-length ALs, 200 patterns each, Debug Data Access Hatch, activeTicksAllTen="
                        + activeTicksAllTen
                        + "/"
                        + OPIS_WINDOW_TICKS);
            }
        }
    }

    private void pushBatch(LineFixture lf) {
        int slotIdx = runnableIndices.get(lf.recipeIndex % runnableIndices.size());
        OrderedPatternLayout layout = decodedLayouts.get(slotIdx);
        appeng.api.storage.data.IAEStack<?>[] inputs = layout.details()
            .getAEInputs();
        MEInventoryCrafting table = new MEInventoryCrafting(new ContainerNull(), inputs.length, 1);
        for (int i = 0; i < inputs.length; i++) {
            if (inputs[i] != null) table.setInventorySlotContents(i, inputs[i].copy());
        }
        boolean ok = ((ICraftingProvider) lf.group.master()).pushPattern(layout.details(), table);
        if (ok) lf.pushedBatches++;
    }

    private void selectPatterns(TestContext ctx) {
        runnableIndices.clear();
        List<RecipeAssemblyLine> candidates = new ArrayList<>();
        for (RecipeAssemblyLine r : RecipeAssemblyLine.sAssemblylineRecipes) {
            if (r == null || r.mInputs == null
                || r.mInputs.length == 0
                || r.mInputs.length > INPUTS
                || r.mFluidInputs == null
                || r.mFluidInputs.length > FLUIDS
                || r.mOutput == null
                || r.mOutput.stackSize <= 0
                || r.mEUt <= 0
                || r.mEUt > 2_000_000
                || r.mDuration < 20) continue;
            boolean ok = true;
            for (ItemStack in : r.mInputs) if (in == null || in.stackSize <= 0) ok = false;
            for (FluidStack fl : r.mFluidInputs) if (fl == null || fl.amount <= 0 || fl.amount > 1_000_000) ok = false;
            if (ok) candidates.add(r);
        }
        candidates.sort(Comparator.comparingInt((RecipeAssemblyLine r) -> r.mDuration));
        for (RecipeAssemblyLine r : candidates) {
            if (encodedPatterns.size() >= TARGET_PATTERNS) break;
            try {
                ItemStack encoded = encode(r.mInputs, r.mFluidInputs, r.mOutput);
                OrderedPatternLayout decoded = OrderedPatternLayout.decode(encoded, ctx.world());
                int idx = encodedPatterns.size();
                encodedPatterns.add(encoded);
                decodedLayouts.add(decoded);
                if (r.mEUt <= 524_288) runnableIndices.add(idx);
            } catch (RuntimeException ignored) {
                // Skip non-encodable recipes
            }
        }
        require(
            ctx,
            encodedPatterns.size() >= TARGET_PATTERNS && !runnableIndices.isEmpty(),
            "Selected " + encodedPatterns.size()
                + " distinct Assembly Line patterns (runnable="
                + runnableIndices.size()
                + ")");
    }

    private static ItemStack encode(ItemStack[] items, FluidStack[] fluids, ItemStack out) {
        ItemStack encoded = AEApi.instance()
            .definitions()
            .items()
            .encodedUltimatePattern()
            .maybeStack(1)
            .get();
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagList input = new NBTTagList();
        for (ItemStack item : items)
            input.appendTag(Platform.writeStackNBT(AEItemStack.create(item), new NBTTagCompound()));
        for (FluidStack fluid : fluids)
            input.appendTag(Platform.writeStackNBT(AEFluidStack.create(fluid), new NBTTagCompound()));
        NBTTagList output = new NBTTagList();
        output.appendTag(Platform.writeStackNBT(AEItemStack.create(out), new NBTTagCompound()));
        tag.setTag("in", input);
        tag.setTag("out", output);
        tag.setBoolean("crafting", false);
        tag.setBoolean("substitute", false);
        encoded.setTagCompound(tag);
        return encoded;
    }

    private static String runOpisCommand(String cmd) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return "no_server";
        List<String> captured = new ArrayList<>();
        ICommandSender capture = new ICommandSender() {

            @Override
            public String getCommandSenderName() {
                return "Server";
            }

            @Override
            public IChatComponent func_145748_c_() {
                return server.func_145748_c_();
            }

            @Override
            public void addChatMessage(IChatComponent component) {
                if (component != null) captured.add(component.getUnformattedText());
            }

            @Override
            public boolean canCommandSenderUseCommand(int permLevel, String commandName) {
                return true;
            }

            @Override
            public ChunkCoordinates getPlayerCoordinates() {
                return server.getPlayerCoordinates();
            }

            @Override
            public World getEntityWorld() {
                return server.getEntityWorld();
            }
        };
        if ("opis_te".equals(cmd)) {
            server.getCommandManager()
                .executeCommand(capture, cmd);
        } else {
            server.getCommandManager()
                .executeCommand(server, cmd);
        }
        return String.join(" | ", captured);
    }

    private String collectOpisTileEntitySummary() {
        try {
            Class<?> mgrClass = Class.forName("mcp.mobius.opis.data.managers.TileEntityManager");
            Object instance = mgrClass.getField("INSTANCE")
                .get(null);
            Method getWorses = mgrClass.getMethod("getWorses", int.class);
            @SuppressWarnings("unchecked")
            List<Object> stats = (List<Object>) getWorses.invoke(instance, 500);
            if (stats == null || stats.isEmpty()) return "opis_stats_empty";

            Map<String, double[]> byKind = new HashMap<>();
            List<String> top = new ArrayList<>();
            int topIdx = 0;
            for (Object entry : stats) {
                Class<?> ec = entry.getClass();
                Object updateObj = ec.getField("update")
                    .get(entry);
                double us = ((Number) updateObj.getClass()
                    .getField("timing")
                    .get(updateObj)).doubleValue();
                Object posObj = ec.getField("pos")
                    .get(entry);
                Class<?> pc = posObj.getClass();
                int x = pc.getField("x")
                    .getInt(posObj);
                int y = pc.getField("y")
                    .getInt(posObj);
                int z = pc.getField("z")
                    .getInt(posObj);
                int dim = pc.getField("dim")
                    .getInt(posObj);
                String label = resolveLabel(dim, x, y, z, entry.toString());
                double[] acc = byKind.computeIfAbsent(label, k -> new double[] { 0, 0, 0 });
                acc[0] += 1;
                acc[1] += us;
                acc[2] = Math.max(acc[2], us);
                if (topIdx < 15) {
                    top.add(
                        String.format(Locale.ROOT, "%s@(d%d,%d,%d,%d)=%s", label, dim, x, y, z, updateObj.toString()));
                    topIdx++;
                }
            }
            StringBuilder sb = new StringBuilder();
            sb.append("byKind={");
            for (Map.Entry<String, double[]> e : byKind.entrySet()) {
                double count = e.getValue()[0];
                double sum = e.getValue()[1];
                double max = e.getValue()[2];
                sb.append(
                    String.format(
                        Locale.ROOT,
                        "%s:[n=%.0f,sum=%.2f,avg=%.2f,max=%.2f]; ",
                        e.getKey(),
                        count,
                        sum,
                        sum / count,
                        max));
            }
            sb.append("} top15=[")
                .append(String.join(", ", top))
                .append("]");
            return sb.toString();
        } catch (Throwable t) {
            return "opis_reflection_error=" + t.getClass()
                .getSimpleName() + ":" + t.getMessage();
        }
    }

    private String resolveLabel(int dim, int x, int y, int z, String fallback) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return fallback;
        World w = server.worldServerForDimension(dim);
        if (w == null || !w.blockExists(x, y, z)) return fallback;
        TileEntity te = w.getTileEntity(x, y, z);
        if (te instanceof BaseMetaTileEntity bmte && bmte.getMetaTileEntity() != null) {
            Object mte = bmte.getMetaTileEntity();
            if (mte instanceof MatrixAssemblyMember member) {
                OrderedAssemblyGroup g = member.matrixPort()
                    .group();
                String role = g != null && g.master() == member ? "Master" : "Member";
                return mte.getClass()
                    .getSimpleName() + "("
                    + role
                    + ")";
            }
            return mte.getClass()
                .getSimpleName();
        }
        return te == null ? fallback
            : te.getClass()
                .getSimpleName();
    }

    private static int[] relPos(MTEAssemblyLine controller, int baseX, int baseY, int baseZ, int a, int b, int c) {
        int[] relative = new int[3];
        controller.getExtendedFacing()
            .getWorldOffset(new int[] { a, b, c }, relative);
        return new int[] { baseX + relative[0], baseY + relative[1], baseZ + relative[2] };
    }

    private static void setRelBlock(World world, MTEAssemblyLine controller, int baseX, int baseY, int baseZ, int a,
        int b, int c, Block block, int meta) {
        int[] p = relPos(controller, baseX, baseY, baseZ, a, b, c);
        world.setBlock(p[0], p[1], p[2], block, meta, 2);
    }

    private static void require(TestContext ctx, boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
        ctx.event("check", message);
    }
}
