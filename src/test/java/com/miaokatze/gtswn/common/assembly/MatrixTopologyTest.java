// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.assembly;

import static com.miaokatze.gtswn.common.assembly.MatrixTopologyFixtures.*;
import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyAdapter;
import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblySession;
import com.miaokatze.gtswn.common.assembly.pattern.OrderedPatternLayout;
import com.miaokatze.gtswn.test.FluidRegistryTestBootstrap;

import appeng.api.networking.IGridConnection;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.IDataCopyable;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTRecipe.RecipeAssemblyLine;
import gregtech.common.tileentities.machines.multi.MTEAssemblyLine;

public class MatrixTopologyTest {

    @org.junit.BeforeClass
    public static void initializeHeadlessAePlatform() throws Exception {
        MatrixTopologyFixtures.initializeHeadlessAePlatform();
    }

    @Test
    public void interfaceVisibilityFollowsOnlyTheSourceBankAcrossReloads() throws Exception {
        for (boolean fluid : new boolean[] { false, true }) {
            Fixture fixture = new Fixture();
            MatrixAssemblyHatch source = (MatrixAssemblyHatch) fixture.add(fluid, 0, 64, 0);
            MatrixAssemblyHatch other = (MatrixAssemblyHatch) fixture.add(fluid, 1, 64, 0);
            MatrixAssemblyPort port = source.matrixPort();
            assertFalse(port.setTerminalVisible(false));
            OrderedAssemblyGroup group = formed(source);
            assertSame(source, group.master());
            assertTrue(source.shouldDisplay());
            assertFalse(other.shouldDisplay());
            assertFalse(
                other.matrixPort()
                    .setTerminalVisible(true));
            NBTTagCompound original = new NBTTagCompound();
            port.save(original);
            assertFalse(
                original.getCompoundTag("gtswnMatrix")
                    .hasKey("terminalHidden"));
            NBTTagCompound ledger = group.saveLedger();
            field(MatrixAssemblyPort.class, "patternChange").setBoolean(port, false);
            assertTrue(port.setTerminalVisible(false));
            assertFalse(port.setTerminalVisible(false));
            assertFalse(source.shouldDisplay());
            assertFalse(other.shouldDisplay());
            assertFalse(field(MatrixAssemblyPort.class, "patternChange").getBoolean(port));
            assertEquals(ledger, group.saveLedger());

            NBTTagCompound hidden = new NBTTagCompound();
            port.save(hidden);
            assertTrue(port.setTerminalVisible(true));
            assertTrue(source.shouldDisplay());
            port.load(hidden);
            assertFalse(source.shouldDisplay());
            port.load(original);
            assertTrue(source.shouldDisplay());
            assertFalse(other.shouldDisplay());
        }
    }

    @Test
    public void aMirrorCannotBecomeATerminalSource() throws Exception {
        for (boolean fluid : new boolean[] { false, true }) {
            Fixture fixture = new Fixture();
            MatrixAssemblyHatch mirror = (MatrixAssemblyHatch) fixture.add(fluid, 0, 64, 0, true);
            MatrixAssemblyHatch other = (MatrixAssemblyHatch) fixture.add(fluid, 1, 64, 0);
            assertTrue(formed(mirror).isMirror());
            assertFalse(
                mirror.matrixPort()
                    .setTerminalVisible(false));
            assertFalse(
                mirror.matrixPort()
                    .setTerminalVisible(true));
            assertFalse(mirror.shouldDisplay());
            assertFalse(other.shouldDisplay());
        }
    }

    @Test
    public void stableInventoryReadsShareTopologyAndKeepRealAmountsLive() throws Exception {
        for (int count : new int[] { 5, 16 }) {
            Fixture fixture = new Fixture();
            List<MatrixAssemblyMember> members = new ArrayList<>();
            for (int i = 0; i < count; i++) members.add(fixture.add(false, i, 64, 0));
            OrderedAssemblyGroup group = formed(members.get(0));
            new Graph(fixture).external(members.get(0));
            field(OrderedAssemblyGroup.class, "stage").set(group, OrderedAssemblyGroup.Stage.STAGED);
            for (MatrixAssemblyMember member : members) member.matrixSetItem(new ItemStack(new Item(), 10));
            assertTrue(group.permitsMachineWork());
            group.topologyChanged();
            fixture.world.tileReads = 0;
            for (MatrixAssemblyMember member : members)
                assertEquals(10, ((MatrixItemInputBus) member).getFirstStack().stackSize);
            int reads = fixture.world.tileReads;
            assertTrue(
                "Stable full-row reads must not repeat a component scan per slot: " + reads,
                reads <= count * 10 + 10);
            System.out.println("MATRIX_READ members=" + count + " worldTileLookups=" + reads);
            members.get(0)
                .matrixNativeItems()[0].stackSize = 7;
            assertEquals(7, ((MatrixItemInputBus) members.get(0)).getFirstStack().stackSize);
            assertEquals(reads + 2, fixture.world.tileReads);
        }
    }

    @Test
    public void idleTicksAvoidRepeatedWorldTileLookupsAndStillReactToChanges() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> members = new ArrayList<>();
        for (int i = 0; i < 16; i++) members.add(fixture.add(false, i, 64, 0));
        for (int i = 0; i < 4; i++) members.add(fixture.add(true, i, 64, 1));
        OrderedAssemblyGroup group = formed(members.get(0));
        new Graph(fixture).external(members.get(0));
        group.tick();

        List<MatrixAssemblyMember> mirrorMembers = new ArrayList<>();
        mirrorMembers.add(fixture.add(false, 0, 64, 20, true));
        for (int i = 1; i < 16; i++) mirrorMembers.add(fixture.add(false, i, 64, 20));
        for (int i = 0; i < 4; i++) mirrorMembers.add(fixture.add(true, i, 64, 21));
        OrderedAssemblyGroup mirrorGroup = formed(mirrorMembers.get(0));
        assertTrue(
            mirrorMembers.get(0)
                .matrixPort()
                .bindMirror(
                    members.get(0)
                        .matrixPort()
                        .copySource()));
        mirrorGroup.tick();

        fixture.world.tileReads = 0;
        for (long t = 1; t < 100; t++) {
            fixture.world.worldTime = t;
            for (MatrixAssemblyMember member : members) {
                OrderedAssemblyGroup.topologyTick(member, t);
                if (group.master() == member) group.tick();
            }
            for (MatrixAssemblyMember member : mirrorMembers) {
                OrderedAssemblyGroup.topologyTick(member, t);
                if (mirrorGroup.master() == member) mirrorGroup.tick();
            }
        }
        assertEquals(
            "Clean idle source and mirror groups must not scan world tiles every tick",
            0,
            fixture.world.tileReads);

        fixture.world.worldTime = 100;
        OrderedAssemblyGroup.topologyTick(group.master(), 100);
        group.tick();
        assertTrue("Periodic fallback at tick 100 must recheck topology", fixture.world.tileReads > 0);

        fixture.world.tileReads = 0;
        fixture.world.worldTime = 101;
        ((MatrixItemInputBus) members.get(0)).onMachineBlockUpdate();
        assertTrue(group.topologyValid());
        assertTrue("Neighbor update must immediately invalidate cached topology", fixture.world.tileReads > 0);

        fixture.world.tileReads = 0;
        mirrorGroup.tick();
        assertTrue("Source topology change must invalidate mirror consumer cache", fixture.world.tileReads > 0);
    }

    @Test
    public void sameTickTopologyEventsRevokeReadCertificatesAndWritesCheckFreshMembers() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> members = fixture.items(false);
        OrderedAssemblyGroup group = formed(members.get(0));
        new Graph(fixture).external(members.get(0));
        field(OrderedAssemblyGroup.class, "stage").set(group, OrderedAssemblyGroup.Stage.STAGED);
        members.get(0)
            .matrixSetItem(new ItemStack(new Item(), 10));
        MatrixItemInputBus bus = (MatrixItemInputBus) members.get(0);
        assertNotNull(bus.getFirstStack());
        TileEntity removed = fixture.world.tiles.remove(key(1, 64, 0));
        // Even an external replacement which omitted the normal GT notification cannot debit stock.
        assertNull(bus.decrStackSize(0, 1));
        assertEquals(
            10,
            members.get(0)
                .matrixItem().stackSize);
        fixture.world.tiles.put(key(1, 64, 0), removed);
        bus.onMachineBlockUpdate();
        assertNotNull(bus.getFirstStack());
        fixture.world.unloaded.add(key(1, 64, 0));
        bus.onMachineBlockUpdate();
        assertNull(bus.getFirstStack());
        fixture.world.unloaded.clear();
        bus.onMachineBlockUpdate();
        assertNotNull(bus.getFirstStack());
        group.networkChanged();
        assertEquals(10, bus.getFirstStack().stackSize);
    }

    @Test
    public void acceptedPatternCacheIsTransientAndInvalidReloadDoesNotDiscardStock() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> members = fixture.items(false);
        OrderedAssemblyGroup group = formed(members.get(0));
        new Graph(fixture).external(members.get(0));
        OrderedPatternLayout accepted = layout(5, new int[0]);
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, accepted.pattern());
        assertTrue(deliver(group, accepted, 1));
        assertSame(accepted, field(OrderedAssemblyGroup.class, "acceptedLayout").get(group));
        Method acceptedLayout = OrderedAssemblyGroup.class.getDeclaredMethod("acceptedLayout");
        acceptedLayout.setAccessible(true);
        assertSame(accepted, acceptedLayout.invoke(group));
        assertSame(accepted, acceptedLayout.invoke(group));
        NBTTagCompound saved = group.saveLedger();
        restoreLedger(group, saved);
        assertNull(field(OrderedAssemblyGroup.class, "acceptedLayout").get(group));
        ItemStack storedPattern = group.master()
            .matrixPort()
            .patterns()
            .getStackInSlot(0);
        storedPattern.getTagCompound()
            .setBoolean("InvalidPattern", true);
        // The detached helper fixture is not an initialized AE codec. Explicit corruption tests
        // our cold-cache refusal without claiming to bootstrap the complete AE runtime.
        try {
            acceptedLayout.invoke(group);
            fail("A corrupt restored pattern must not create a usable cache");
        } catch (java.lang.reflect.InvocationTargetException rejected) {
            assertTrue(
                rejected.getCause() instanceof com.miaokatze.gtswn.common.assembly.pattern.PatternValidationException);
        }
        assertNull(field(OrderedAssemblyGroup.class, "acceptedLayout").get(group));
        assertEquals(
            Integer.MAX_VALUE,
            members.get(0)
                .matrixNativeItems()[0].stackSize);
        storedPattern.getTagCompound()
            .removeTag("InvalidPattern");
        assertEquals(saved, group.saveLedger());
        assertEquals(2, saved.getInteger("distributionSchema"));
    }

    @Test
    public void nativeConsumptionRechecksCurrentBatchPatternAndPhysicalMembers() throws Exception {
        Fixture fixture = new Fixture();
        initializeNativeAssemblyLine(fixture.unsafe);
        List<MatrixAssemblyMember> members = fixture.items(false);
        OrderedAssemblyGroup group = formed(members.get(0));
        new Graph(fixture).external(members.get(0));
        OrderedPatternLayout accepted = layout(5, new int[0]);
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, accepted.pattern());
        assertTrue(deliver(group, accepted, 1));
        MTEAssemblyLine controller = new MTEAssemblyLine("matrix_consumption_boundary");
        fixture.attach(controller, 40, 64, 20);
        controller.setExtendedFacing(ExtendedFacing.of(ForgeDirection.NORTH));
        for (MatrixAssemblyMember member : members) {
            ((BaseMetaTileEntity) member.getBaseMetaTileEntity()).setFrontFacing(ForgeDirection.DOWN);
            controller.mInputBusses.add((MTEHatchInputBus) member);
        }
        NativeAssemblySession session = new NativeAssemblySession(controller);
        Object batch = field(OrderedAssemblyGroup.class, "batch").get(group);
        field(OrderedAssemblyGroup.class, "nativeOwner").set(group, group);
        field(OrderedAssemblyGroup.class, "nativeBatch").set(group, batch);
        assertTrue(group.validateNativeConsumption(session));
        field(OrderedAssemblyGroup.class, "nativeBatch").set(group, UUID.randomUUID());
        assertFalse(group.validateNativeConsumption(session));
        field(OrderedAssemblyGroup.class, "nativeBatch").set(group, batch);
        ItemStack pattern = group.master()
            .matrixPort()
            .patterns()
            .getStackInSlot(0);
        pattern.getTagCompound()
            .setBoolean("test_pattern_changed", true);
        assertFalse(group.validateNativeConsumption(session));
        pattern.getTagCompound()
            .removeTag("test_pattern_changed");
        assertTrue(group.validateNativeConsumption(session));
        fixture.world.tiles.remove(key(1, 64, 0));
        assertFalse(group.validateNativeConsumption(session));
        assertEquals(
            Integer.MAX_VALUE,
            members.get(0)
                .matrixNativeItems()[0].stackSize);
    }

    @Test
    public void diagnosticResearchCatalogueIgnoresAStaleHatch() throws Exception {
        Fixture fixture = new Fixture();
        initializeNativeAssemblyLine(fixture.unsafe);
        MTEAssemblyLine controller = new MTEAssemblyLine("matrix_research_authorization");
        fixture.attach(controller, 20, 64, 20);
        RecipeAssemblyLine researched = (RecipeAssemblyLine) fixture.unsafe.allocateInstance(RecipeAssemblyLine.class);
        FixtureDataHatch stale = new FixtureDataHatch(Collections.emptyList());
        FixtureDataHatch live = new FixtureDataHatch(Collections.singletonList(researched));
        fixture.attach(live, 19, 64, 20);
        controller.mDataAccessHatches.add(stale);
        controller.mDataAccessHatches.add(live);

        NativeAssemblySession session = new NativeAssemblySession(controller);
        assertEquals(Collections.singletonList(researched), session.authorizedRecipes());

        controller.mDataAccessHatches.remove(live);
        assertTrue(
            session.authorizedRecipes()
                .isEmpty());
    }

    @Test
    public void savedControllerOwnershipDoesNotConstrainStorageButNativeLayoutStillNeedsToMatch() throws Exception {
        Fixture fixture = new Fixture();
        initializeNativeAssemblyLine(fixture.unsafe);
        List<MatrixAssemblyMember> members = fixture.items(false);
        OrderedAssemblyGroup group = formed(members.get(0));
        new Graph(fixture).external(members.get(0));
        NBTTagCompound saved = group.saveLedger();

        saved.setString(
            "controller",
            UUID.randomUUID()
                .toString());
        saved.setIntArray("controllerPosition", new int[] { 0, 20, 64, 20 });
        restoreLedger(group, saved);
        MTEAssemblyLine replacement = new MTEAssemblyLine("matrix_replacement");
        fixture.attach(replacement, 40, 64, 20);
        replacement.setExtendedFacing(ExtendedFacing.of(ForgeDirection.NORTH));
        for (MatrixAssemblyMember member : members) replacement.mInputBusses.add((MTEHatchInputBus) member);
        NativeAssemblySession session = new NativeAssemblySession(replacement);
        OrderedAssemblyGroup.controllerChecked(group.master(), replacement, true);
        assertTrue("Unformed replacement cannot revoke intake", group.accepting());
        for (MatrixAssemblyMember member : members)
            ((BaseMetaTileEntity) member.getBaseMetaTileEntity()).setFrontFacing(ForgeDirection.DOWN);
        BaseMetaTileEntity first = (BaseMetaTileEntity) members.get(0)
            .getBaseMetaTileEntity();
        first.setFrontFacing(ForgeDirection.UP);
        OrderedAssemblyGroup.structureChecked(group.master(), session, true);
        assertNull(group.session());
        assertTrue(group.accepting());
        assertEquals("", group.reason());
        first.setFrontFacing(ForgeDirection.DOWN);
        OrderedAssemblyGroup.structureChecked(group.master(), session, true);
        assertSame(session, group.session());
        assertFalse(
            group.saveLedger()
                .hasKey("controller"));
    }

    @Test
    public void detachedLiveControllerClaimsDoNotBlockANewOwnerButRealSharedInputsRemainRejected() throws Exception {
        Fixture fixture = new Fixture();
        MTEHatchInputBus member = (MTEHatchInputBus) fixture.add(false, 0, 64, 0);
        initializeNativeAssemblyLine(fixture.unsafe);
        MTEAssemblyLine first = new MTEAssemblyLine("matrix_identity_first");
        MTEAssemblyLine second = new MTEAssemblyLine("matrix_identity_second");
        fixture.attach(first, 20, 64, 20);
        fixture.attach(second, 24, 64, 20);
        first.mInputBusses.add(member);
        second.mInputBusses.add(member);
        NativeAssemblySession before = new NativeAssemblySession(first);
        NativeAssemblySession after = new NativeAssemblySession(second);
        Class<?> index = Class.forName("com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblyIdentityIndex");
        Method verify = index.getDeclaredMethod("verify", NativeAssemblySession.class);
        Method removed = index.getDeclaredMethod("removed", NativeAssemblySession.class);
        verify.setAccessible(true);
        removed.setAccessible(true);
        try {
            assertTrue((Boolean) verify.invoke(null, before));
            assertFalse(
                "Two live controllers still using the same member must conflict",
                (Boolean) verify.invoke(null, after));
            assertFalse((Boolean) verify.invoke(null, before));
            first.mInputBusses.clear();
            assertTrue(NativeAssemblyAdapter.isLive(first));
            assertTrue(
                "A live controller that no longer contains this member must release its obsolete ownership claim",
                (Boolean) verify.invoke(null, after));
            assertTrue((Boolean) verify.invoke(null, before));
            MatrixAssemblyMember duplicate = fixture.add(false, 1, 64, 0);
            field(MatrixAssemblyPort.class, "memberId")
                .set(duplicate.matrixPort(), ((MatrixAssemblyMember) member).orderedMemberId());
            second.mInputBusses.clear();
            first.mInputBusses.add((MTEHatchInputBus) duplicate);
            assertTrue(
                "A copied UUID at another physical member must not block the independent structure",
                (Boolean) verify.invoke(null, before));
        } finally {
            removed.invoke(null, before);
            removed.invoke(null, after);
        }
    }

    @Test
    public void threeCopiedAssemblyLinesKeepTheirSavedUuidsAtIndependentWorldPositions() throws Exception {
        Fixture fixture = new Fixture();
        fixture.world.provider.dimensionId = 180;
        initializeNativeAssemblyLine(fixture.unsafe);
        String[] itemIds = { "6290cd28-f666-48dd-bdaa-bbe913a457c2", "38dfb18e-e61d-479f-b4c8-0b3cf96a43fc",
            "012a74e2-535b-413a-9b6e-cf0d48ff9b7f", "051e7689-c02d-4c0a-81bc-83ab7ada08c6",
            "8af4b738-fdaa-4c87-b369-36ea3199e70e", "25656092-f6d5-471f-b7c8-2709c025df8b",
            "78cb1a80-baf6-452a-9886-2eea5853df3a", "c6a9696e-4632-4781-8673-11e5827139ca",
            "337c7b34-0eed-4753-8a87-4d3a9b26b7ca", "ab19d526-93f5-4561-a4c1-7158c38fa214" };
        String[] fluidIds = { "9e0f9d8d-23cf-416b-8762-aaf3358fdf9f", "2babfacc-8484-46c3-a506-eb19d2727e36",
            "547028cf-74f9-4d6d-bf17-7609806ec9f6", "949e3fa3-7c19-4972-afc3-97f0f316663a" };
        NBTTagCompound identity = savedNativeIdentity(UUID.fromString("686f3a20-1351-42c9-b770-37e81621fa2e"));
        List<NativeAssemblySession> sessions = new ArrayList<>();
        Method verify = identityIndexMethod("verify"), removed = identityIndexMethod("removed");
        try {
            // Exact controller/member positions and UUID relationships from the read-only dimension-180 evidence.
            for (int line = 0; line < 3; line++) {
                int z = 40 + line * 6;
                MTEAssemblyLine controller = new MTEAssemblyLine("matrix_copied_line_" + line);
                fixture.attach(controller, 219, 40, z);
                for (int i = 0; i < itemIds.length; i++) {
                    MatrixAssemblyMember member = fixture.add(false, 219 + i, 38, z - 1);
                    String id = itemIds[i];
                    if (i == 0 && line < 2) id = line == 0 ? "097ae118-4f79-46a6-851b-dd6b35279f71"
                        : "0b2bd3af-bcaf-4ee1-b35e-31dcdc0914a1";
                    if (i == 1 && line == 1) id = "d9c8a322-8910-4f41-ac1b-78679ac8ef0b";
                    field(MatrixAssemblyPort.class, "memberId").set(member.matrixPort(), UUID.fromString(id));
                    controller.mInputBusses.add((MTEHatchInputBus) member);
                }
                for (int i = 0; i < fluidIds.length; i++) {
                    MatrixAssemblyMember member = fixture.add(true, 219 + i, 38, z);
                    String id = i == 3 && line < 2 ? "4ea5fac0-c3de-4035-bafe-6f81d4e80b0b" : fluidIds[i];
                    field(MatrixAssemblyPort.class, "memberId").set(member.matrixPort(), UUID.fromString(id));
                    controller.mInputHatches.add((MTEHatchInput) member);
                }
                NativeAssemblySession session = new NativeAssemblySession(controller);
                session.load(identity);
                sessions.add(session);
                OrderedAssemblyGroup.refreshTopology((MatrixAssemblyMember) controller.mInputBusses.get(0));
                assertEquals(
                    14,
                    ((MatrixAssemblyMember) controller.mInputBusses.get(0)).matrixPort()
                        .group()
                        .physicalMembers()
                        .size());
                assertTrue("Independent copied line at z=" + z, (Boolean) verify.invoke(null, session));
            }
            for (NativeAssemblySession session : sessions) {
                assertTrue((Boolean) verify.invoke(null, session));
                NBTTagCompound after = new NBTTagCompound();
                session.save(after);
                assertEquals("Verification must not rewrite copied controller identity", identity, after);
            }
        } finally {
            for (NativeAssemblySession session : sessions) removed.invoke(null, session);
        }
    }

    @Test
    public void samePositionReloadAndSeparateWorldCopiesRetainTheirSavedIdentity() throws Exception {
        Fixture fixture = new Fixture();
        initializeNativeAssemblyLine(fixture.unsafe);
        MatrixAssemblyMember original = fixture.add(false, 0, 64, 0);
        MTEAssemblyLine first = new MTEAssemblyLine("matrix_identity_before_reload");
        fixture.attach(first, 20, 64, 20);
        first.mInputBusses.add((MTEHatchInputBus) original);
        NativeAssemblySession before = new NativeAssemblySession(first);
        NBTTagCompound identity = new NBTTagCompound();
        before.save(identity);
        List<NativeAssemblySession> sessions = new ArrayList<>();
        sessions.add(before);
        Method verify = identityIndexMethod("verify"), removed = identityIndexMethod("removed");
        try {
            assertTrue((Boolean) verify.invoke(null, before));
            for (Fixture destination : new Fixture[] { fixture, new Fixture() }) {
                MatrixAssemblyMember reloaded = destination.add(false, 0, 64, 0);
                field(MatrixAssemblyPort.class, "memberId").set(reloaded.matrixPort(), original.orderedMemberId());
                MTEAssemblyLine controller = new MTEAssemblyLine("matrix_identity_reloaded");
                destination.attach(controller, 20, 64, 20);
                controller.mInputBusses.add((MTEHatchInputBus) reloaded);
                NativeAssemblySession restored = new NativeAssemblySession(controller);
                restored.load(identity);
                sessions.add(restored);
                assertTrue((Boolean) verify.invoke(null, restored));
                NBTTagCompound after = new NBTTagCompound();
                restored.save(after);
                assertEquals(identity, after);
                assertEquals(original.orderedMemberId(), reloaded.orderedMemberId());
            }
        } finally {
            for (NativeAssemblySession session : sessions) removed.invoke(null, session);
        }
    }

    @Test
    public void duplicateUuidsWithinOnePhysicalGroupStillFailTheExistingTopologyGate() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        field(MatrixAssemblyPort.class, "memberId").set(
            items.get(1)
                .matrixPort(),
            items.get(0)
                .orderedMemberId());
        Method check = OrderedAssemblyGroup.class.getDeclaredMethod("checkTopology");
        check.setAccessible(true);
        assertFalse((Boolean) check.invoke(group));
        assertEquals(
            "duplicate_identity",
            group.saveLedger()
                .getString("reason"));
    }

    @Test
    public void anInvalidDownstreamControllerDoesNotRejectStorageOrPatternPreview() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        initializeNativeAssemblyLine(fixture.unsafe);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        Graph graph = new Graph(fixture);
        graph.external(items.get(0));
        MTEAssemblyLine controller = new MTEAssemblyLine("matrix_identity_diagnostic");
        fixture.attach(controller, 20, 64, 20);
        for (MatrixAssemblyMember member : items) controller.mInputBusses.add((MTEHatchInputBus) member);
        controller.mMachine = true;
        OrderedAssemblyGroup.controllerChecked(items.get(0), controller, true);
        NativeAssemblySession session = new NativeAssemblySession(controller);
        NBTTagCompound saved = new NBTTagCompound(), unknown = new NBTTagCompound();
        unknown.setInteger("schema", 42);
        saved.setTag("gtswnOrderedAssemblyController", unknown);
        session.load(saved);
        field(NativeAssemblySession.class, "blockedReason").set(session, "old_recipe_check_failure");
        field(OrderedAssemblyGroup.class, "session").set(group, session);
        field(OrderedAssemblyGroup.class, "nativeBound").setBoolean(group, true);
        OrderedPatternLayout pattern = layout(1, new int[0]);
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, pattern.pattern());
        assertEquals("unknown_controller_identity", session.patternAdvertisementReason());
        assertFalse(session.readyForPatternAdvertisement());
        assertEquals("", group.reason());
        assertEquals("", group.previewReason(pattern));
        assertTrue(group.accepting());
        group.provideCrafting(
            (ICraftingProviderHelper) Proxy.newProxyInstance(
                ICraftingProviderHelper.class.getClassLoader(),
                new Class<?>[] { ICraftingProviderHelper.class },
                (proxy, method, args) -> {
                    assertEquals("addCraftingOption", method.getName());
                    return null;
                }));
    }

    @Test
    public void horizontalBareColumnsConfigureWithZeroThroughFourFluidsWithoutGrantingNativeAccess() throws Exception {
        for (boolean alongZ : new boolean[] { false, true })
            for (int fluidCount = 0; fluidCount <= 4; fluidCount++) assertHorizontalBareColumn(alongZ, fluidCount);
    }

    private static void assertHorizontalBareColumn(boolean alongZ, int fluidCount) throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(alongZ);
        for (int i = 0; i < fluidCount; i++) fixture.add(true, alongZ ? 1 : i, 64, alongZ ? i : 1);
        OrderedAssemblyGroup.refreshTopology(items.get(3));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);
        assertNull(group.session());
        assertNull(group.diagnosticControllerPosition());
        assertTrue(group.editable());
        assertFalse(group.accepting());
        assertFalse(group.validateNativeState(new NativeAssemblySession(null)));
        OrderedAssemblyGroup.structureChecked(items.get(0), new NativeAssemblySession(null), false);
        assertSame(
            group,
            items.get(0)
                .matrixPort()
                .group());
        assertTrue(group.editable());
        assertEquals(
            fluidCount,
            group.fluidMembers()
                .size());
        for (MatrixAssemblyMember member : fixture.members) {
            assertSame(
                group,
                member.matrixPort()
                    .group());
            assertFalse(NativeAssemblyAdapter.permitsNativeAccess(member));
            assertEquals(
                fixture.expectedMask(member),
                member.matrixPort()
                    .connectionMask());
        }
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(
                0,
                layout(1, new int[0]).details()
                    .getPattern());
        group.provideCrafting(rejectingHelper("An unformed group must not advertise its stored pattern"));
        NBTTagCompound ledger = group.saveLedger();
        assertFalse(ledger.hasKey("controller"));
        assertFalse(ledger.hasKey("controllerPosition"));
        assertEquals(
            group.master()
                .orderedMemberId()
                .toString(),
            ledger.getString("master"));
    }

    @Test
    public void verticalSingleTypeColumnsKeepHorizontalFrontsAndVerifiedUpDownConnections() throws Exception {
        for (boolean fluid : new boolean[] { false, true }) {
            Fixture fixture = new Fixture();
            int count = fluid ? 4 : 16;
            for (int i = 0; i < count; i++) setFacing(fixture.add(fluid, 0, 64 + i, 0), ForgeDirection.NORTH);
            OrderedAssemblyGroup.refreshTopology(fixture.members.get(count - 1));
            OrderedAssemblyGroup group = fixture.members.get(0)
                .matrixPort()
                .group();
            assertNotNull(group);
            assertTrue(group.editable());
            assertNull(group.session());
            assertFalse(group.accepting());
            for (int i = 0; i < count; i++) {
                MatrixAssemblyMember member = fixture.members.get(i);
                assertSame(
                    group,
                    member.matrixPort()
                        .group());
                int mask = (i > 0 ? ForgeDirection.DOWN.flag : 0) | (i + 1 < count ? ForgeDirection.UP.flag : 0);
                assertEquals(
                    mask,
                    member.matrixPort()
                        .connectionMask());
                EnumSet<ForgeDirection> sides = EnumSet.of(ForgeDirection.NORTH);
                if (i > 0) sides.add(ForgeDirection.DOWN);
                if (i + 1 < count) sides.add(ForgeDirection.UP);
                assertEquals(sides, MatrixAssemblyPort.connectionSides(ForgeDirection.NORTH, mask));
                assertEquals(
                    (i > 0 ? 8 : 0) | (i + 1 < count ? 4 : 0),
                    MatrixAssemblyTextures.faceMask(mask, ForgeDirection.NORTH));
            }
        }
    }

    @Test
    public void verticalParallelTypedColumnsAllowFluidGapsAndOneMemberOfTheOtherType() throws Exception {
        for (boolean besideX : new boolean[] { false, true }) for (int fluidCount = 1; fluidCount <= 4; fluidCount++) {
            Fixture fixture = new Fixture();
            for (int i = 0; i < 7; i++) fixture.add(false, 0, 64 + i, 0);
            for (int i = 0; i < fluidCount; i++) fixture.add(true, besideX ? 1 : 0, 64 + i * 2, besideX ? 0 : 1);
            OrderedAssemblyGroup.refreshTopology(fixture.members.get(3));
            OrderedAssemblyGroup group = fixture.members.get(0)
                .matrixPort()
                .group();
            assertNotNull(group);
            assertTrue(group.editable());
            assertEquals(
                fluidCount,
                group.fluidMembers()
                    .size());
            for (MatrixAssemblyMember member : fixture.members) assertEquals(
                fixture.expectedMask(member),
                member.matrixPort()
                    .connectionMask());
        }
        Fixture fixture = new Fixture();
        MatrixAssemblyMember item = fixture.add(false, 0, 64, 0);
        fixture.add(true, 1, 64, 0);
        fixture.add(true, 1, 65, 0);
        OrderedAssemblyGroup.refreshTopology(item);
        assertTrue(
            item.matrixPort()
                .group()
                .editable());
    }

    @Test
    public void verticalTopologyStillRejectsMixedAxesBranchesItemGapsAndDetachedColumns() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = new ArrayList<>(), fluids = new ArrayList<>();
        items.add(fixture.add(false, 0, 64, 0));
        items.add(fixture.add(false, 0, 65, 0));
        fluids.add(fixture.add(true, 1, 64, 0));
        fluids.add(fixture.add(true, 2, 64, 0));
        assertEquals("fluid_column", OrderedAssemblyGroup.topologyFault(items, fluids));
        fluids.clear();
        items.add(fixture.add(false, 1, 65, 0));
        assertEquals("item_column", OrderedAssemblyGroup.topologyFault(items, fluids));
        items.remove(2);
        items.set(1, fixture.add(false, 0, 66, 0));
        assertEquals("item_column", OrderedAssemblyGroup.topologyFault(items, fluids));
        items.set(1, fixture.add(false, 0, 65, 0));
        fluids.add(fixture.add(true, 2, 64, 0));
        fluids.add(fixture.add(true, 2, 65, 0));
        assertEquals("disconnected_members", OrderedAssemblyGroup.topologyFault(items, fluids));
    }

    @Test
    public void aVerticalGroupsUniqueMeEntryOrdersBothTypesAndMultipleEntriesRemainRejected() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = new ArrayList<>(), fluids = new ArrayList<>();
        for (int i = 0; i < 5; i++) items.add(fixture.add(false, 0, 64 + i, 0));
        for (int i = 0; i < 4; i++) fluids.add(fixture.add(true, 1, 64 + i, 0));
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        Graph graph = new Graph(fixture);
        IGridConnection top = graph.external(items.get(4));
        assertEquals(1, group.externalConnectionCount());
        assertSame(
            items.get(4),
            group.itemMembers()
                .get(0));
        assertSame(
            fluids.get(3),
            group.fluidMembers()
                .get(0));
        IGridConnection bottom = graph.external(items.get(0));
        assertEquals(2, group.externalConnectionCount());
        assertEquals("multiple_external_connections", group.reason());
        assertSame(
            items.get(4),
            group.itemMembers()
                .get(0));
        graph.remove(top);
        assertEquals(1, group.externalConnectionCount());
        assertSame(
            items.get(0),
            group.itemMembers()
                .get(0));
        assertSame(
            fluids.get(0),
            group.fluidMembers()
                .get(0));
        graph.remove(bottom);
        assertEquals(0, group.externalConnectionCount());
        assertEquals("no_external_connection", group.reason());
    }

    @Test
    public void aVerticalNativeBindingUsesItsActualAlignmentAndStillChecksEveryMemberFront() throws Exception {
        Fixture fixture = new Fixture();
        ExtendedFacing alignment = ExtendedFacing.NORTH_CLOCKWISE_NONE;
        for (int i = 0; i < 5; i++) setFacing(fixture.add(false, 0, 64 + i, 0), alignment.getRelativeDownInWorld());
        OrderedAssemblyGroup.refreshTopology(fixture.members.get(0));
        OrderedAssemblyGroup group = fixture.members.get(0)
            .matrixPort()
            .group();
        initializeNativeAssemblyLine(fixture.unsafe);
        MTEAssemblyLine controller = new MTEAssemblyLine("matrix_vertical_alignment");
        fixture.attach(controller, 20, 64, 20);
        field(gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase.class, "mExtendedFacing")
            .set(controller, alignment);
        for (MatrixAssemblyMember member : fixture.members) controller.mInputBusses.add((MTEHatchInputBus) member);
        NativeAssemblySession session = new NativeAssemblySession(controller);
        field(OrderedAssemblyGroup.class, "session").set(group, session);
        field(OrderedAssemblyGroup.class, "alignment").set(group, alignment);
        Method check = OrderedAssemblyGroup.class.getDeclaredMethod("nativeLayoutMatches", NativeAssemblySession.class);
        check.setAccessible(true);
        assertTrue((Boolean) check.invoke(group, session));
        setFacing(fixture.members.get(2), ForgeDirection.NORTH);
        assertFalse((Boolean) check.invoke(group, session));
        assertEquals("member_facing", field(OrderedAssemblyGroup.class, "reason").get(group));
    }

    @Test
    public void topologyInvalidationAndRecoveryNotifyThePatternCatalogueOnlyOnTransitions() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup group = formed(items.get(0));
        MatrixAssemblyPort port = group.master()
            .matrixPort();
        Field patternChange = field(MatrixAssemblyPort.class, "patternChange");
        patternChange.setBoolean(port, false);
        group.invalidate("topology_changed");
        assertTrue(patternChange.getBoolean(port));
        patternChange.setBoolean(port, false);
        group.invalidate("topology_changed");
        assertFalse(patternChange.getBoolean(port));
        OrderedAssemblyGroup.refreshTopology(items.get(1));
        assertSame(
            group,
            items.get(1)
                .matrixPort()
                .group());
        assertTrue(group.editable());
        assertTrue(patternChange.getBoolean(port));
        patternChange.setBoolean(port, false);
        OrderedAssemblyGroup.refreshTopology(items.get(2));
        assertFalse(patternChange.getBoolean(port));
    }

    @Test
    public void capacityCheckUsesPhysicalPositionsAndTanksBeforeAnyNativeBinding() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        MatrixFluidInputHatch fluid = (MatrixFluidInputHatch) fixture.add(true, 0, 64, 1);
        OrderedAssemblyGroup group = formed(items.get(0));
        assertNull(group.session());
        assertFalse(group.accepting());
        Method capacity = OrderedAssemblyGroup.class.getDeclaredMethod("capacityReason", OrderedPatternLayout.class);
        capacity.setAccessible(true);
        assertEquals("", capacity.invoke(group, layout(5, new int[0])));
        assertEquals("not_enough_members", capacity.invoke(group, layout(6, new int[0])));
        assertEquals("", capacity.invoke(group, layout(1, new int[] { fluid.getCapacity() })));
        assertEquals(Integer.MAX_VALUE, fluid.getCapacity());
        assertEquals("not_enough_members", capacity.invoke(group, layout(1, new int[] { 1, 1 })));
        for (MatrixAssemblyMember member : fixture.members) {
            assertNull(member.matrixItem());
            assertNull(member.matrixFluidStack());
            assertFalse(NativeAssemblyAdapter.permitsNativeAccess(member));
        }
    }

    @Test
    public void verticalColumnsFormButSideBranchesNeverFormAGroup() throws Exception {
        Fixture vertical = new Fixture();
        for (int i = 0; i < 5; i++) vertical.add(false, 0, 64 + i, 0);
        OrderedAssemblyGroup.refreshTopology(vertical.members.get(0));
        assertNotNull(
            vertical.members.get(0)
                .matrixPort()
                .group());

        Fixture branch = new Fixture();
        List<MatrixAssemblyMember> items = branch.items(false);
        branch.add(false, 2, 64, 1);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        assertNull(
            items.get(0)
                .matrixPort()
                .group());

        Fixture fluidBranch = new Fixture();
        items = fluidBranch.items(false);
        fluidBranch.add(true, 0, 64, 1);
        fluidBranch.add(true, 0, 64, 2);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        assertNull(
            items.get(0)
                .matrixPort()
                .group());
    }

    @Test
    public void aNativeRecheckPreservesTheCurrentGroupsRealBranchRefusal() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        NativeAssemblySession session = new NativeAssemblySession(null);
        field(OrderedAssemblyGroup.class, "session").set(group, session);
        field(OrderedAssemblyGroup.class, "nativeBound").setBoolean(group, true);
        MatrixAssemblyMember branch = fixture.add(false, 2, 65, 0);
        OrderedAssemblyGroup.structureChecked(items.get(0), session, true);
        assertSame(
            group,
            items.get(0)
                .matrixPort()
                .group());
        assertEquals("item_column", group.reason());
        assertFalse(group.editable());
        assertFalse(group.accepting());
        assertFalse(field(OrderedAssemblyGroup.class, "nativeBound").getBoolean(group));
        assertNull(
            branch.matrixPort()
                .group());
        for (MatrixAssemblyMember member : items) assertEquals(
            0,
            member.matrixPort()
                .connectionMask());
        fixture.world.tiles.remove(key(2, 65, 0));
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        assertSame(
            group,
            items.get(0)
                .matrixPort()
                .group());
        assertTrue(group.editable());
        assertFalse(group.accepting());
    }

    @Test
    public void fluidGapsUseOnlyRealFaceBridgesAndAnAddedItemKeepsTheExistingMaster() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        MatrixAssemblyMember fluid = fixture.add(true, 0, 64, 1);
        fixture.add(true, 3, 64, 1);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup first = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(first);
        assertEquals(
            ForgeDirection.NORTH.flag,
            fluid.matrixPort()
                .connectionMask());
        MatrixAssemblyMember added = fixture.add(false, -1, 64, 0);
        OrderedAssemblyGroup.refreshTopology(added);
        OrderedAssemblyGroup expanded = added.matrixPort()
            .group();
        assertNotSame(first, expanded);
        assertSame(first.master(), expanded.master());
        assertEquals(
            ForgeDirection.EAST.flag,
            added.matrixPort()
                .connectionMask());
        for (MatrixAssemblyMember member : fixture.members) assertEquals(
            fixture.expectedMask(member),
            member.matrixPort()
                .connectionMask());
    }

    @Test
    public void anInflightMembershipChangeRetainsTheBatchAndPhysicalMaterials() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        field(OrderedAssemblyGroup.class, "stage").set(group, OrderedAssemblyGroup.Stage.STAGED);
        field(OrderedAssemblyGroup.class, "batch").set(group, UUID.randomUUID());
        field(OrderedAssemblyGroup.class, "recipeKey")
            .set(group, "v1:" + String.join("", Collections.nCopies(64, "0")));
        field(OrderedAssemblyGroup.class, "patternSlot").setInt(group, 0);
        items.get(0)
            .matrixSetItem(new ItemStack(new Item(), 7));
        NBTTagCompound before = group.saveLedger();
        MatrixAssemblyMember extra = fixture.add(false, -1, 64, 0);
        OrderedAssemblyGroup.refreshTopology(extra);
        assertNull(
            extra.matrixPort()
                .group());
        assertSame(
            group,
            items.get(0)
                .matrixPort()
                .group());
        assertEquals(OrderedAssemblyGroup.Stage.STAGED, group.stage());
        assertEquals(
            before.getString("batch"),
            group.saveLedger()
                .getString("batch"));
        assertEquals(
            7,
            items.get(0)
                .matrixItem().stackSize);
        assertFalse(group.editable());
        for (MatrixAssemblyMember member : items) assertEquals(
            0,
            member.matrixPort()
                .connectionMask());
    }

    @Test
    public void aLegacyReverseScanLedgerRetainsRecipeOrdinalsAndThePhysicalUiMasterBeforeNativeRebinding()
        throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        MatrixAssemblyMember master = group.master();
        NBTTagCompound legacy = group.saveLedger();
        legacy.removeTag("master");
        legacy.setString(
            "controller",
            UUID.randomUUID()
                .toString());
        legacy.setIntArray("controllerPosition", new int[] { 0, 0, 66, 2 });
        NBTTagList original = legacy.getTagList("members", 10), reversed = new NBTTagList();
        for (int i = original.tagCount() - 1; i >= 0; i--) reversed.appendTag(
            original.getCompoundTagAt(i)
                .copy());
        legacy.setTag("members", reversed);
        for (MatrixAssemblyMember member : items) member.matrixPort()
            .bind(null);
        field(MatrixAssemblyPort.class, "restoredLedger").set(master.matrixPort(), legacy);
        OrderedAssemblyGroup.refreshTopology(items.get(2));
        OrderedAssemblyGroup restored = master.matrixPort()
            .group();
        assertNotSame(group, restored);
        assertSame(master, restored.master());
        assertSame(
            items.get(4),
            restored.itemMembers()
                .get(0));
        assertArrayEquals(new int[] { 4, 64, 0 }, restored.diagnosticMemberPosition(false, 0));
        assertNull(
            "Legacy controller metadata is no longer an ownership constraint",
            restored.diagnosticControllerPosition());
        assertNull(restored.session());
        assertTrue(restored.editable());
        assertFalse(restored.accepting());
        assertFalse(restored.validateNativeState(new NativeAssemblySession(null)));
        assertEquals("no_external_connection", restored.reason());
    }

    @Test
    public void aReloadedMasterKeepsTheSameBatchOnlyAtItsSavedIdentityAndPosition() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        field(OrderedAssemblyGroup.class, "stage").set(group, OrderedAssemblyGroup.Stage.STAGED);
        UUID batch = UUID.randomUUID();
        field(OrderedAssemblyGroup.class, "batch").set(group, batch);
        MatrixAssemblyMember replacement = fixture.add(false, 0, 64, 0);
        replacement.matrixSetItem(new ItemStack(new Item(), 1));
        field(MatrixAssemblyPort.class, "memberId").set(
            replacement.matrixPort(),
            items.get(0)
                .orderedMemberId());
        OrderedAssemblyGroup.refreshTopology(items.get(1));
        assertSame(
            group,
            replacement.matrixPort()
                .group());
        assertSame(replacement, group.master());
        assertEquals(OrderedAssemblyGroup.Stage.STAGED, group.stage());
        assertEquals(
            batch.toString(),
            group.saveLedger()
                .getString("batch"));
        assertFalse(group.editable());
        assertFalse(group.accepting());
    }

    @Test
    public void missingWorldTilesAndForeignGroupOwnershipNeverRetainABridge() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        fixture.world.tiles.remove(key(4, 64, 0));
        updateConnections(group);
        assertEquals(
            ForgeDirection.WEST.flag,
            items.get(3)
                .matrixPort()
                .connectionMask());
        assertEquals(
            0,
            items.get(4)
                .matrixPort()
                .connectionMask());
        items.get(2)
            .matrixPort()
            .bind(null);
        updateConnections(group);
        assertEquals(
            ForgeDirection.WEST.flag,
            items.get(1)
                .matrixPort()
                .connectionMask());
        assertEquals(
            0,
            items.get(2)
                .matrixPort()
                .connectionMask());
        assertEquals(
            0,
            items.get(3)
                .matrixPort()
                .connectionMask());
    }

    @Test
    public void synchronousAeCraftingRefreshDuringConnectionUpdatesKeepsEveryPhysicalMember() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        fixture.add(true, 0, 64, 1);
        OrderedAssemblyGroup group = formed(items.get(0));
        Graph graph = new Graph(fixture);
        graph.external(items.get(4));
        for (MatrixAssemblyMember member : fixture.members) member.matrixPort()
            .connectionMask(0);
        int[] callbacks = { 0 };
        ICraftingProviderHelper helper = rejectingHelper("A bare group cannot advertise a pattern");
        MatrixAssemblyMember first = items.get(0);
        field(MatrixAssemblyPort.class, "proxy")
            .set(first.matrixPort(), proxyOnSideUpdate(graph.nodes.get(first).node, () -> {
                callbacks[0]++;
                first.matrixPort()
                    .provideCrafting(helper);
            }));
        updateConnections(group);
        assertEquals(1, callbacks[0]);
        assertSame(
            items.get(4),
            group.itemMembers()
                .get(0));
        assertArrayEquals(new int[] { 4, 64, 0 }, group.diagnosticMemberPosition(false, 0));
        assertEquals(
            items.get(4)
                .orderedMemberId()
                .toString(),
            group.saveLedger()
                .getTagList("members", 10)
                .getCompoundTagAt(0)
                .getString("id"));
        assertEquals(
            fixture.members.size(),
            group.physicalMembers()
                .size());
        for (MatrixAssemblyMember member : fixture.members) {
            assertSame(
                group,
                member.matrixPort()
                    .group());
            assertEquals(
                fixture.expectedMask(member),
                member.matrixPort()
                    .connectionMask());
        }
    }

    @Test
    public void connectionCallbacksCannotClearMembersAlreadyReboundToAReplacementGroup() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        fixture.add(true, 0, 64, 1);
        OrderedAssemblyGroup previous = formed(items.get(0));
        Graph graph = new Graph(fixture);
        graph.external(items.get(4));
        for (MatrixAssemblyMember member : fixture.members) member.matrixPort()
            .connectionMask(0);
        MatrixAssemblyMember added = fixture.add(false, -1, 64, 0);
        TileEntity addedTile = fixture.world.tiles.remove(key(-1, 64, 0));
        boolean[] rebound = { false };
        MatrixAssemblyMember first = items.get(0);
        field(MatrixAssemblyPort.class, "proxy")
            .set(first.matrixPort(), proxyOnSideUpdate(graph.nodes.get(first).node, () -> {
                if (rebound[0]) return;
                rebound[0] = true;
                fixture.world.tiles.put(key(-1, 64, 0), addedTile);
                OrderedAssemblyGroup.refreshTopology(added);
            }));
        updateConnections(previous);
        OrderedAssemblyGroup replacement = first.matrixPort()
            .group();
        assertTrue(rebound[0]);
        assertNotSame(previous, replacement);
        for (MatrixAssemblyMember member : fixture.members) {
            assertSame(
                replacement,
                member.matrixPort()
                    .group());
            assertEquals(
                fixture.expectedMask(member),
                member.matrixPort()
                    .connectionMask());
        }
    }

    @Test
    public void losingNativeFormationDoesNotChangeThePatternCatalogue() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        NativeAssemblySession session = new NativeAssemblySession(null);
        field(OrderedAssemblyGroup.class, "session").set(group, session);
        field(OrderedAssemblyGroup.class, "nativeBound").setBoolean(group, true);
        MatrixAssemblyPort port = group.master()
            .matrixPort();
        field(MatrixAssemblyPort.class, "patternChange").setBoolean(port, false);
        OrderedAssemblyGroup.structureChecked(items.get(0), session, false);
        assertFalse(field(OrderedAssemblyGroup.class, "nativeBound").getBoolean(group));
        assertFalse(field(MatrixAssemblyPort.class, "patternChange").getBoolean(port));
        field(MatrixAssemblyPort.class, "patternChange").setBoolean(port, false);
        OrderedAssemblyGroup.structureChecked(items.get(0), session, false);
        assertFalse(field(MatrixAssemblyPort.class, "patternChange").getBoolean(port));
        assertTrue(group.editable());
    }

    @Test
    public void nativeStoppedAfterGtClearsAMembersBaseCannotRewriteTheStoredBatch() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        NativeAssemblySession session = new NativeAssemblySession(null);
        field(OrderedAssemblyGroup.class, "session").set(group, session);
        field(OrderedAssemblyGroup.class, "stage").set(group, OrderedAssemblyGroup.Stage.RUNNING);
        UUID batch = UUID.randomUUID();
        field(OrderedAssemblyGroup.class, "batch").set(group, batch);
        group.invalidate("member_unloaded");
        fixture.world.tiles.remove(key(4, 64, 0));
        field(MetaTileEntity.class, "mBaseMetaTileEntity").set(items.get(4), null);
        field(MatrixAssemblyPort.class, "patternChange").setBoolean(
            items.get(0)
                .matrixPort(),
            false);
        group.onNativeStopped(session, "structure_incomplete");
        assertEquals(OrderedAssemblyGroup.Stage.RUNNING, group.stage());
        assertEquals(
            batch.toString(),
            group.saveLedger()
                .getString("batch"));
        assertFalse(
            field(MatrixAssemblyPort.class, "patternChange").getBoolean(
                items.get(0)
                    .matrixPort()));
        assertFalse(group.accepting());
    }

    @Test
    public void repeatedPositionsAccumulateWholePackagesAndOverflowRetainsEveryOtherPosition() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        fixture.add(true, 0, 64, 1);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        Graph graph = new Graph(fixture);
        graph.external(items.get(4));
        fixture.controller(group, 20);
        OrderedPatternLayout layout = bufferLayout(new int[] { 0, 1, 1, 2 });
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, layout.pattern());
        assertTrue(deliver(group, layout, 10));
        assertTrue(deliver(group, layout, 6));
        assertSame(
            items.get(4),
            group.itemMembers()
                .get(0));
        for (int i = 0; i < 4; i++) {
            ItemStack stored = group.itemMembers()
                .get(i)
                .matrixItem();
            assertEquals(16, stored.stackSize);
            assertEquals(new int[] { 0, 1, 1, 2 }[i], stored.getItemDamage());
        }
        assertNull(
            group.itemMembers()
                .get(4)
                .matrixItem());
        assertEquals(
            1600,
            group.fluidMembers()
                .get(0)
                .matrixFluidStack().amount);
        MatrixItemInputBus ordinary = (MatrixItemInputBus) group.itemMembers()
            .get(0);
        assertEquals(1, ordinary.getSizeInventory());
        assertEquals(16, ordinary.getStackInSlot(0).stackSize);
        ItemStack full = group.itemMembers()
            .get(3)
            .matrixItem();
        full.stackSize = Integer.MAX_VALUE;
        group.itemMembers()
            .get(3)
            .matrixSetItem(full);
        assertFalse(deliver(group, layout, 1));
        assertEquals("amount_overflow", group.reason());
        assertEquals(
            16,
            group.itemMembers()
                .get(0)
                .matrixItem().stackSize);
        assertEquals(
            Integer.MAX_VALUE,
            group.itemMembers()
                .get(3)
                .matrixItem().stackSize);
        assertEquals(
            1600,
            group.fluidMembers()
                .get(0)
                .matrixFluidStack().amount);
        assertFalse(deliver(group, bufferLayout(new int[] { 1, 1, 1, 2 }), 1));
        assertEquals("different_pattern", group.reason());
    }

    @Test
    public void invisibleExternalEdgesCountButInternalEdgesDoNotAndAnInflightOriginCannotMove() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        Graph graph = new Graph(fixture);
        assertEquals(0, group.externalConnectionCount());
        IGridConnection original = graph.external(items.get(4));
        fixture.controller(group, 20);
        assertEquals(1, group.externalConnectionCount());
        int reads = graph.reads();
        assertEquals(1, group.externalConnectionCount());
        assertTrue(group.permitsMachineWork());
        assertEquals(reads, graph.reads());
        field(OrderedAssemblyGroup.class, "stage").set(group, OrderedAssemblyGroup.Stage.STAGED);
        field(OrderedAssemblyGroup.class, "genericInput").setBoolean(group, true);
        items.get(0)
            .matrixSetItem(new ItemStack(new Item(), 10));
        IGridConnection extra = graph.external(items.get(0));
        assertEquals(2, group.externalConnectionCount());
        assertEquals("multiple_external_connections", group.reason());
        assertFalse(group.permitsMachineWork());
        assertNull(((MatrixItemInputBus) items.get(0)).getStackInSlot(0));
        graph.remove(original);
        assertEquals(1, group.externalConnectionCount());
        assertEquals("entry_changed", group.reason());
        assertEquals(
            10,
            items.get(0)
                .matrixItem().stackSize);
        graph.remove(extra);
        graph.external(items.get(4));
        assertTrue(group.permitsMachineWork());
        assertEquals(10, ((MatrixItemInputBus) items.get(0)).getStackInSlot(0).stackSize);
    }

    @Test
    public void independentStorageLocksUntilBothResourceKindsEmptyAndIgnoresMachineProgress() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        fixture.add(true, 0, 64, 1);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        Graph graph = new Graph(fixture);
        graph.external(items.get(0));
        OrderedPatternLayout a = bufferLayout(new int[] { 0, 1, 1, 2 });
        OrderedPatternLayout b = bufferLayout(new int[] { 1, 0, 1, 2 });
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, a.pattern());
        assertTrue("No controller/research is needed", group.accepting());
        assertTrue(deliver(group, a, 2));
        assertTrue(deliver(group, a, 1));
        assertFalse(deliver(group, b, 1));
        assertEquals("different_pattern", group.reason());
        for (MatrixAssemblyMember member : group.itemMembers()) {
            MatrixItemInputBus bus = (MatrixItemInputBus) member;
            assertTrue(bus.allowPullStack(bus.getBaseMetaTileEntity(), 0, ForgeDirection.EAST, bus.getFirstStack()));
            assertArrayEquals(new int[] { 0 }, bus.getAccessibleSlotsFromSide(ForgeDirection.EAST.ordinal()));
            assertFalse(bus.allowPutStack(bus.getBaseMetaTileEntity(), 0, ForgeDirection.WEST, null));
            bus.decrStackSize(0, Integer.MAX_VALUE);
        }
        assertFalse("Residual fluid keeps A locked", deliver(group, b, 1));
        MatrixFluidInputHatch hatch = (MatrixFluidInputHatch) group.fluidMembers()
            .get(0);
        assertTrue(
            hatch.canDrain(
                ForgeDirection.SOUTH,
                FluidRegistryTestBootstrap.water(1)
                    .getFluid()));
        assertFalse(
            hatch.canFill(
                ForgeDirection.SOUTH,
                FluidRegistryTestBootstrap.water(1)
                    .getFluid()));
        assertEquals(300, hatch.drain(ForgeDirection.SOUTH, 300, false).amount);
        assertEquals(300, hatch.getFluidAmount());
        assertEquals(300, hatch.getTankInfo(ForgeDirection.SOUTH)[0].fluid.amount);
        assertEquals(300, hatch.drain(ForgeDirection.SOUTH, 300, true).amount);
        MTEMultiBlockBase first = fixture.controller(group, 20);
        first.mMaxProgresstime = 40;
        fixture.controller(group, 24);
        assertTrue("Multiple downstream consumers do not revoke storage", group.permitsMachineWork());
        assertTrue(group.editable());
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, b.pattern());
        assertTrue(deliver(group, b, 1));
        UUID batch = (UUID) field(OrderedAssemblyGroup.class, "batch").get(group);
        NativeAssemblySession old = new NativeAssemblySession(null);
        group.onNativeFinished(old);
        group.onNativeStopped(old, "old_failure");
        assertEquals(batch, field(OrderedAssemblyGroup.class, "batch").get(group));
        assertEquals(OrderedAssemblyGroup.Stage.STAGED, group.stage());
        assertTrue(group.accepting());
        assertFalse(deliver(group, a, 1));
    }

    @Test
    public void flashMemoryMouseHooksBindBothMemberTypesAndKeepTheExistingCopyFormat() throws Exception {
        Field stack = field(ItemList.class, "mStack");
        Field unset = field(ItemList.class, "mHasNotBeenSet");
        Object previousStack = stack.get(ItemList.Tool_DataStick);
        boolean previousUnset = unset.getBoolean(ItemList.Tool_DataStick);
        Item tool = new Item();
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null);
        Field feather = field(Items.class, "feather");
        Object featherBase = unsafe.staticFieldBase(feather);
        long featherOffset = unsafe.staticFieldOffset(feather);
        Object previousFeather = feather.get(null);
        // Native GT stack matching reads raw metadata through feather; plain JUnit has no vanilla bootstrap.
        if (previousFeather == null) unsafe.putObjectVolatile(featherBase, featherOffset, tool);
        ItemList.Tool_DataStick.set(new ItemStack(tool));
        try {
            for (boolean fluid : new boolean[] { false, true }) {
                Fixture fixture = new Fixture();
                MatrixAssemblyMember source = fixture.add(fluid, 0, 64, 0);
                fixture.add(fluid, 1, 64, 0);
                MatrixAssemblyMember mirror = fixture.add(fluid, 20, 64, 0, true);
                fixture.add(fluid, 21, 64, 0);
                FixturePlayer player = (FixturePlayer) fixture.unsafe.allocateInstance(FixturePlayer.class);
                player.inventory = new InventoryPlayer(player);
                player.messages = new ArrayList<>();
                ItemStack flash = new ItemStack(tool);
                NBTTagCompound originalTag = new NBTTagCompound();
                originalTag.setString("untouched", "unbound");
                flash.setTagCompound(originalTag);
                player.inventory.mainInventory[0] = flash;

                ((MetaTileEntity) mirror).onLeftclick(mirror.getBaseMetaTileEntity(), player);
                assertEquals(originalTag, flash.getTagCompound());
                assertEquals("gtswn.matrix.data_stick.copy_failed", player.lastMessageKey());
                ((MetaTileEntity) source).onLeftclick(source.getBaseMetaTileEntity(), player);
                NBTTagCompound address = (NBTTagCompound) flash.getTagCompound()
                    .copy();
                assertEquals(MatrixMirrorLink.DATA_TYPE, address.getString("type"));
                assertEquals(1, address.getInteger("schema"));
                assertTrue(flash.hasDisplayName());
                assertEquals("gtswn.matrix.data_stick.copied", player.lastMessageKey());
                assertTrue(((MetaTileEntity) mirror).onRightclick(mirror.getBaseMetaTileEntity(), player));
                assertEquals("gtswn.matrix.data_stick.linked", player.lastMessageKey());
                assertEquals(
                    address,
                    mirror.matrixPort()
                        .mirrorLink()
                        .save());

                // A linked mirror copies the same source address, rather than its own physical coordinates.
                ((MetaTileEntity) mirror).onLeftclick(mirror.getBaseMetaTileEntity(), player);
                assertEquals(address, flash.getTagCompound());
                flash.getTagCompound()
                    .setInteger("dimension", 99);
                assertTrue(((MetaTileEntity) mirror).onRightclick(mirror.getBaseMetaTileEntity(), player));
                assertEquals("gtswn.matrix.data_stick.link_failed", player.lastMessageKey());
                assertEquals(
                    address,
                    mirror.matrixPort()
                        .mirrorLink()
                        .save());
                player.inventory.mainInventory[0] = new ItemStack(new Item());
                assertFalse(
                    mirror.matrixPort()
                        .tryBindDataStick(player));

                // Existing copy/paste tools and their schema-1 payload remain accepted without migration.
                NBTTagCompound copied = ((IDataCopyable) source).getCopiedData(player);
                assertEquals(1, copied.getInteger("schema"));
                assertTrue(((IDataCopyable) mirror).pasteCopiedData(player, copied));
                assertEquals(
                    copied,
                    mirror.matrixPort()
                        .mirrorLink()
                        .save());
            }
        } finally {
            stack.set(ItemList.Tool_DataStick, previousStack);
            unset.setBoolean(ItemList.Tool_DataStick, previousUnset);
            unsafe.putObjectVolatile(featherBase, featherOffset, previousFeather);
        }
    }

    @Test
    public void mixedRoleTextureTransitionsFollowOnlyVerifiedPhysicalEdgesOnEveryFace() throws Exception {
        Fixture fixture = new Fixture();
        MatrixAssemblyMember item = fixture.add(false, 0, 64, 0);
        MatrixAssemblyMember mirror = fixture.add(false, 1, 64, 0, true);
        MatrixAssemblyMember fluid = fixture.add(true, 1, 64, 1);
        assertEquals(0, MatrixAssemblyTextures.transitionMask(item));
        OrderedAssemblyGroup.refreshTopology(item);
        assertEquals(ForgeDirection.EAST.flag, MatrixAssemblyTextures.transitionMask(item));
        assertEquals(
            ForgeDirection.WEST.flag | ForgeDirection.SOUTH.flag,
            MatrixAssemblyTextures.transitionMask(mirror));
        assertEquals(ForgeDirection.NORTH.flag, MatrixAssemblyTextures.transitionMask(fluid));
        Field facing = field(BaseMetaTileEntity.class, "mFacing");
        for (MatrixAssemblyMember member : new MatrixAssemblyMember[] { item, mirror, fluid }) {
            for (ForgeDirection front : ForgeDirection.VALID_DIRECTIONS) {
                facing.set(member.getBaseMetaTileEntity(), front);
                assertEquals(
                    4 + Integer.bitCount(
                        MatrixAssemblyTextures.faceMask(MatrixAssemblyTextures.transitionMask(member), front)),
                    MatrixAssemblyTextures.front(member, null).length);
            }
        }
        item.matrixPort()
            .readConnectionMask(0);
        assertEquals(0, MatrixAssemblyTextures.transitionMask(item));
        assertEquals(4, MatrixAssemblyTextures.front(item, null).length);
    }

    @Test
    public void standaloneSourceFeedsARotatedMirrorWithoutCreatingLocalStockOrASecondProvider() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> original = fixture.items(false);
        fixture.add(true, 0, 64, 1);
        OrderedAssemblyGroup source = formed(original.get(0));
        Graph graph = new Graph(fixture);
        graph.external(original.get(4));
        OrderedPatternLayout layout = bufferLayout(new int[] { 0, 1, 1, 2 });
        source.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, layout.pattern());
        NBTTagCompound address = original.get(0)
            .matrixPort()
            .copySource();
        assertNotNull(address);
        assertTrue(source.accepting());
        MatrixAssemblyMember anchor = fixture.add(false, 20, 64, 20, true);
        for (int i = 1; i < 5; i++) fixture.add(false, 20, 64, 20 + i);
        fixture.add(true, 19, 64, 20);
        OrderedAssemblyGroup destination = formed(anchor);
        assertTrue(
            anchor.matrixPort()
                .bindMirror(address));
        fixture.controller(destination, 40);
        assertTrue(destination.permitsMachineWork());
        assertTrue(source.accepting());
        assertNull(source.session());
        initializeNativeAssemblyLine(fixture.unsafe);
        MTEAssemblyLine unformed = new MTEAssemblyLine("matrix_unformed_local_source");
        fixture.attach(unformed, 60, 64, 20);
        for (MatrixAssemblyMember member : source.itemMembers()) unformed.mInputBusses.add((MTEHatchInputBus) member);
        for (MatrixAssemblyMember member : source.fluidMembers()) unformed.mInputHatches.add((MTEHatchInput) member);
        OrderedAssemblyGroup.controllerChecked(source.master(), unformed, true);
        field(OrderedAssemblyGroup.class, "session").set(source, new NativeAssemblySession(unformed));
        assertFalse(unformed.mMachine);
        assertTrue(source.accepting());
        assertEquals("", source.reason());
        assertEquals("", destination.reason());
        assertEquals("", source.previewReason(layout));
        assertFalse(destination.accepting());
        assertFalse(((MatrixItemInputBus) anchor).shouldDisplay());
        assertNull(((MatrixItemInputBus) anchor).getGridNode(ForgeDirection.DOWN));
        assertTrue(deliver(source, layout, 2));
        for (int i = 0; i < 4; i++) {
            MatrixItemInputBus target = (MatrixItemInputBus) destination.itemMembers()
                .get(i);
            MatrixItemInputBus owner = (MatrixItemInputBus) source.itemMembers()
                .get(i);
            assertNull(target.matrixItem());
            assertSame(owner.matrixNativeItems(), target.getRealInventory());
            assertSame(owner.matrixNativeItems()[0], target.getFirstStack());
        }
        MatrixFluidInputHatch targetFluid = (MatrixFluidInputHatch) destination.fluidMembers()
            .get(0);
        assertNull(targetFluid.matrixFluidStack());
        assertSame(
            source.fluidMembers()
                .get(0)
                .matrixNativeFluid(),
            targetFluid.getFillableStack());
        assertEquals(50, targetFluid.drain(50, true).amount);
        assertEquals(
            150,
            source.fluidMembers()
                .get(0)
                .matrixFluidStack().amount);
        assertFalse(
            anchor.matrixPort()
                .clearMirror());
        IGridConnection extra = graph.external(original.get(0));
        assertFalse(destination.permitsMachineWork());
        assertNull(targetFluid.getFillableStack());
        assertEquals(
            150,
            source.fluidMembers()
                .get(0)
                .matrixFluidStack().amount);
        graph.remove(extra);
        assertTrue(destination.permitsMachineWork());
        original.get(0)
            .matrixPort()
            .removed();
        fixture.world.unloaded.add(key(0, 64, 0));
        assertFalse(destination.permitsMachineWork());
        assertNull(
            ((MatrixItemInputBus) destination.itemMembers()
                .get(0)).getFirstStack());
        assertEquals(
            2,
            source.itemMembers()
                .get(0)
                .matrixItem().stackSize);
    }

    @Test
    public void mirrorHorizontalVerticalRotationKeepsTheCopiedMemberAndEveryTypedOffsetAndFront() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> sourceItems = fixture.items(false);
        MatrixAssemblyMember firstFluid = fixture.add(true, 0, 64, 1);
        MatrixAssemblyMember secondFluid = fixture.add(true, 3, 64, 1);
        for (MatrixAssemblyMember member : fixture.members) setFacing(member, ForgeDirection.NORTH);
        OrderedAssemblyGroup.refreshTopology(sourceItems.get(2));
        OrderedAssemblyGroup source = sourceItems.get(0)
            .matrixPort()
            .group();
        NBTTagCompound address = sourceItems.get(2)
            .matrixPort()
            .copySource();
        assertEquals(1, address.getInteger("schema"));
        List<MatrixAssemblyMember> targets = new ArrayList<>();
        for (int i = 0; i < 5; i++) targets.add(fixture.add(false, 20, 68 + i, 20, i == 2));
        MatrixAssemblyMember targetFirstFluid = fixture.add(true, 20, 68, 21);
        MatrixAssemblyMember targetSecondFluid = fixture.add(true, 20, 71, 21);
        targets.add(targetFirstFluid);
        targets.add(targetSecondFluid);
        for (MatrixAssemblyMember member : targets) setFacing(member, ForgeDirection.NORTH);
        MatrixAssemblyMember anchor = targets.get(2);
        OrderedAssemblyGroup.refreshTopology(anchor);
        OrderedAssemblyGroup destination = anchor.matrixPort()
            .group();
        assertNotNull(destination);
        MatrixMirrorLink link = new MatrixMirrorLink(address);
        Map<MatrixAssemblyMember, MatrixAssemblyMember> mapping = link.mapping(source, destination, anchor);
        assertNotNull(mapping);
        for (int i = 0; i < 5; i++) assertSame(sourceItems.get(i), mapping.get(targets.get(i)));
        assertSame(firstFluid, mapping.get(targetFirstFluid));
        assertSame(secondFluid, mapping.get(targetSecondFluid));
        Map<MatrixAssemblyMember, MatrixAssemblyMember> reverse = MatrixMirrorLink.mapPositions(
            destination.physicalMembers(),
            source.physicalMembers(),
            new int[] { 20, 70, 20 },
            new int[] { 2, 64, 0 });
        assertNotNull(reverse);
        for (Map.Entry<MatrixAssemblyMember, MatrixAssemblyMember> pair : mapping.entrySet())
            assertSame(pair.getKey(), reverse.get(pair.getValue()));
        assertTrue(
            anchor.matrixPort()
                .bindMirror(address));
        assertEquals(
            address,
            anchor.matrixPort()
                .mirrorLink()
                .save());
        setFacing(targetFirstFluid, ForgeDirection.EAST);
        assertNull(link.mapping(source, destination, anchor));
        setFacing(targetFirstFluid, ForgeDirection.NORTH);
        assertNull(link.mapping(source, destination, targets.get(1)));
    }

    @Test
    public void reflectedSideBySideGroupsKeepTypedSourcePositionsAndMeOrder() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> sourceItems = fixture.items(false);
        MatrixAssemblyMember sourceFluid0 = fixture.add(true, 0, 64, -1);
        MatrixAssemblyMember sourceFluid1 = fixture.add(true, 1, 64, -1);
        new Graph(fixture).external(sourceItems.get(4));
        List<MatrixAssemblyMember> targetItems = new ArrayList<>();
        for (int i = 0; i < 5; i++) targetItems.add(fixture.add(false, i, 64, 2, i == 2));
        MatrixAssemblyMember targetFluid0 = fixture.add(true, 0, 64, 3);
        MatrixAssemblyMember targetFluid1 = fixture.add(true, 1, 64, 3);
        for (MatrixAssemblyMember member : fixture.members) setFacing(member, ForgeDirection.UP);
        for (int i = 0; i < 5; i++) fixture.world.tiles.put(key(i, 64, 1), new TileEntity());

        MatrixAssemblyMember anchor = targetItems.get(2);
        OrderedAssemblyGroup.refreshTopology(sourceItems.get(0));
        OrderedAssemblyGroup.refreshTopology(anchor);
        OrderedAssemblyGroup source = sourceItems.get(0)
            .matrixPort()
            .group();
        OrderedAssemblyGroup destination = anchor.matrixPort()
            .group();
        assertNotNull(source);
        assertNotNull(destination);
        assertNotSame(source, destination);
        assertEquals(
            7,
            source.physicalMembers()
                .size());
        assertEquals(
            7,
            destination.physicalMembers()
                .size());

        IDataCopyable sourceData = (IDataCopyable) sourceItems.get(2);
        IDataCopyable targetData = (IDataCopyable) anchor;
        NBTTagCompound address = sourceData.getCopiedData(null);
        assertNotNull(address);
        assertEquals(1, address.getInteger("schema"));
        setFacing(targetFluid0, ForgeDirection.DOWN);
        assertFalse(targetData.pasteCopiedData(null, address));
        assertNull(
            anchor.matrixPort()
                .mirrorLink());
        setFacing(targetFluid0, ForgeDirection.UP);
        assertTrue(
            "The fluid column is on the reflected side, not a rotated arrangement",
            targetData.pasteCopiedData(null, address));
        assertEquals(
            address,
            anchor.matrixPort()
                .mirrorLink()
                .save());

        for (int i = 0; i < 5; i++)
            assertSame(sourceItems.get(i), destination.diagnosticMaterialMember(targetItems.get(i)));
        assertSame(sourceFluid0, destination.diagnosticMaterialMember(targetFluid0));
        assertSame(sourceFluid1, destination.diagnosticMaterialMember(targetFluid1));
        assertEquals(
            Arrays.asList(targetItems.get(4), targetItems.get(3), anchor, targetItems.get(1), targetItems.get(0)),
            destination.itemMembers());
        assertEquals(Arrays.asList(targetFluid1, targetFluid0), destination.fluidMembers());
        assertTrue(
            anchor.matrixPort()
                .clearMirror());
    }

    @Test
    public void mirrorBindingRequiresMatchingTypedLayoutExactIdentityAndEmptyDestination() throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> sourceItems = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(sourceItems.get(0));
        NBTTagCompound address = sourceItems.get(0)
            .matrixPort()
            .copySource();
        MatrixAssemblyMember anchor = fixture.add(false, 20, 64, 20, true);
        for (int i = 1; i < 5; i++) fixture.add(false, 20 + i, 64, 20);
        OrderedAssemblyGroup.refreshTopology(anchor);
        anchor.matrixSetItem(new ItemStack(new Item(), 1));
        assertFalse(
            anchor.matrixPort()
                .bindMirror(address));
        assertNotNull(anchor.matrixItem());
        anchor.matrixSetItem(null);
        assertTrue(
            anchor.matrixPort()
                .bindMirror(address));
        assertTrue(
            anchor.matrixPort()
                .clearMirror());
        field(MatrixAssemblyPort.class, "memberId").set(
            sourceItems.get(0)
                .matrixPort(),
            UUID.randomUUID());
        assertFalse(
            anchor.matrixPort()
                .bindMirror(address));
        NBTTagCompound invalid = (NBTTagCompound) address.copy();
        invalid.setInteger("dimension", 99);
        assertFalse(
            anchor.matrixPort()
                .bindMirror(invalid));
        fixture.add(true, 20, 64, 21);
        OrderedAssemblyGroup.refreshTopology(anchor);
        assertFalse(
            anchor.matrixPort()
                .bindMirror(address));
    }

    @Test
    public void mirrorsDrainTheSourceWithoutAControllerAndEmptySourceUnlocksBeforeAnyMachineFinishes()
        throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> original = fixture.items(false);
        fixture.add(true, 0, 64, 1);
        OrderedAssemblyGroup source = formed(original.get(0));
        new Graph(fixture).external(original.get(0));
        OrderedPatternLayout a = bufferLayout(new int[] { 0, 1, 1, 2 });
        source.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, a.pattern());
        NBTTagCompound address = source.master()
            .matrixPort()
            .copySource();
        MatrixAssemblyMember anchor = fixture.add(false, 20, 64, 0, true);
        for (int i = 1; i < 5; i++) fixture.add(false, 20 + i, 64, 0);
        fixture.add(true, 20, 64, 1);
        OrderedAssemblyGroup mirror = formed(anchor);
        assertTrue(
            anchor.matrixPort()
                .bindMirror(address));
        assertTrue(deliver(source, a, 2));
        for (MatrixAssemblyMember member : mirror.itemMembers()) {
            MatrixItemInputBus bus = (MatrixItemInputBus) member;
            ItemStack removed = bus.decrStackSize(0, Integer.MAX_VALUE);
            if (removed != null) assertEquals(2, removed.stackSize);
            assertNull(member.matrixItem());
        }
        assertFalse(source.editable());
        MatrixFluidInputHatch fluid = (MatrixFluidInputHatch) mirror.fluidMembers()
            .get(0);
        assertEquals(200, fluid.drain(ForgeDirection.UP, 200, true).amount);
        assertNull(
            source.fluidMembers()
                .get(0)
                .matrixFluidStack());
        assertTrue(source.editable());
        assertTrue(
            anchor.matrixPort()
                .clearMirror());
    }

    @Test
    public void abnormalAndUnknownLedgerDataRemainRecoverableRatherThanMigratingToIdle() throws Exception {
        Fixture fixture = new Fixture();
        OrderedAssemblyGroup group = formed(
            fixture.items(false)
                .get(0));
        NBTTagCompound saved = group.saveLedger();
        saved.setInteger("distributionSchema", 42);
        restoreLedger(group, saved);
        assertEquals(OrderedAssemblyGroup.Stage.QUARANTINED, group.stage());
        assertEquals(saved, group.saveLedger());
        assertFalse(group.editable());
        NBTTagCompound abnormal = (NBTTagCompound) saved.copy();
        abnormal.setInteger("distributionSchema", 2);
        abnormal.setString("stage", "QUARANTINED");
        abnormal.setString("reason", "partial_consumption");
        restoreLedger(group, abnormal);
        assertEquals(OrderedAssemblyGroup.Stage.QUARANTINED, group.stage());
        assertEquals(abnormal, group.saveLedger());
        assertFalse(group.editable());
    }

    @Test
    public void minimalStandaloneColumnsAcceptWithoutAnyControllerOrResearchInBothOrientations() throws Exception {
        for (int kind = 0; kind < 4; kind++) {
            Fixture fixture = new Fixture();
            boolean vertical = kind == 1, fluidOnly = kind == 3;
            MatrixAssemblyMember anchor = fixture.add(fluidOnly, 0, 64, 0);
            fixture.add(fluidOnly, vertical ? 0 : 1, vertical ? 65 : 64, 0);
            if (kind < 2) fixture.add(true, 0, 64, 1);
            OrderedAssemblyGroup.refreshTopology(anchor);
            OrderedAssemblyGroup group = anchor.matrixPort()
                .group();
            new Graph(fixture).external(anchor);
            OrderedPatternLayout pattern = layout(
                fluidOnly ? 0 : 2,
                kind < 2 ? new int[] { 100 } : fluidOnly ? new int[] { 100, 100 } : new int[0]);
            group.master()
                .matrixPort()
                .patterns()
                .setStackInSlot(0, pattern.pattern());
            assertNull(group.session());
            assertNull(group.diagnosticControllerPosition());
            assertTrue(group.accepting());
            assertEquals("", group.previewReason(pattern));
            assertTrue("Independent layout kind=" + kind, deliver(group, pattern, 1));
            assertFalse(group.editable());
            for (MatrixAssemblyMember member : group.itemMembers())
                assertEquals(Integer.MAX_VALUE, member.matrixItem().stackSize);
            for (MatrixAssemblyMember member : group.fluidMembers())
                assertEquals(100, member.matrixFluidStack().amount);
        }
    }
}
