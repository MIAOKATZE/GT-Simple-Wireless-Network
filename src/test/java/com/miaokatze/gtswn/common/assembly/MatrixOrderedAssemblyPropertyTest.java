// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.assembly;

import static com.miaokatze.gtswn.common.assembly.MatrixTopologyFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.alignment.enumerable.Flip;
import com.miaokatze.gtswn.assembly.nativeintegration.NativeAssemblySession;
import com.miaokatze.gtswn.test.FluidRegistryTestBootstrap;

import appeng.api.networking.IGridConnection;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

/**
 * Wave 1 property-based invariants for {@link OrderedAssemblyGroup}, {@link MatrixAssemblyPort}, and
 * {@link MatrixMirrorLink} (anchored to 9b63643, 74a1f53, d914193).
 */
public class MatrixOrderedAssemblyPropertyTest {

    @Provide
    Arbitrary<ForgeDirection> validFacings() {
        return Arbitraries.of(ForgeDirection.VALID_DIRECTIONS);
    }

    @Provide
    Arbitrary<ExtendedFacing> mirrorTransforms() {
        List<ExtendedFacing> transforms = new ArrayList<>();
        for (ExtendedFacing value : ExtendedFacing.VALUES) {
            if (value.getFlip() == Flip.NONE || value.getFlip() == Flip.HORIZONTAL) {
                transforms.add(value);
            }
        }
        return Arbitraries.of(transforms);
    }

    @Property(tries = 200)
    void sleepGateMatchesVerifiedCleanStateAndDirtyTopologyForcesWake(
        @ForAll @IntRange(min = 2, max = 16) int itemCount, @ForAll @IntRange(min = 0, max = 4) int fluidCount,
        @ForAll @IntRange(min = 0, max = 2) int axis, @ForAll OrderedAssemblyGroup.Stage stage,
        @ForAll boolean refunding, @ForAll boolean networkDirty) throws Exception {
        Fixture fixture = new Fixture();
        int actualFluids = Math.min(fluidCount, itemCount);
        List<MatrixAssemblyMember> items = addColumn(fixture, false, axis, itemCount, 0, 64, 0, -1);
        addAdjacentFluids(fixture, axis, actualFluids, true, 0, 64, 0, itemCount, 0);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);
        assertTrue(group.isVerified());

        new Graph(fixture).external(items.get(0));
        Field stageField = field(OrderedAssemblyGroup.class, "stage");
        Field refundingField = field(OrderedAssemblyGroup.class, "refunding");
        Field networkDirtyField = field(OrderedAssemblyGroup.class, "networkDirty");
        Field topologyDirtyField = field(OrderedAssemblyGroup.class, "topologyDirty");
        AtomicLong revision = (AtomicLong) field(OrderedAssemblyGroup.class, "topologyRevision").get(group);

        stageField.set(group, stage);
        refundingField.setBoolean(group, refunding);
        networkDirtyField.setBoolean(group, networkDirty);
        topologyDirtyField.setBoolean(group, false);

        for (MatrixAssemblyMember member : group.physicalMembers()) {
            boolean expectedSleep;
            if (networkDirty) {
                expectedSleep = false;
            } else if (member != group.master()) {
                expectedSleep = true;
            } else {
                expectedSleep = (stage == OrderedAssemblyGroup.Stage.IDLE || stage == OrderedAssemblyGroup.Stage.STAGED)
                    && !refunding;
            }
            assertEquals(expectedSleep, group.canMemberSleep(member), "sleep gate mismatch for member");
        }

        long revBefore = revision.get();
        group.topologyChanged();
        assertTrue(topologyDirtyField.getBoolean(group), "topologyChanged must mark topologyDirty");
        assertEquals(revBefore + 1, revision.get(), "topologyChanged must advance topologyRevision");
        for (MatrixAssemblyMember member : group.physicalMembers()) {
            assertFalse(group.canMemberSleep(member), "dirty topology must block sleep for every member");
        }

        if (stage == OrderedAssemblyGroup.Stage.IDLE && !refunding && !networkDirty) {
            OrderedAssemblyGroup.refreshTopology(group.master());
            assertFalse(topologyDirtyField.getBoolean(group), "refreshTopology on clean group clears topologyDirty");
            assertTrue(group.canMemberSleep(group.master()), "clean idle master must regain sleep eligibility");
        }
    }

    @Property(tries = 200)
    void horizontalAndVerticalParallelColumnsWithFluidGapsFormVerifiedTopology(
        @ForAll @IntRange(min = 0, max = 2) int axis, @ForAll @IntRange(min = 2, max = 16) int itemCount,
        @ForAll @IntRange(min = 0, max = 4) int fluidCount, @ForAll boolean sidePositive,
        @ForAll @IntRange(min = 0, max = 65535) int gapSeed) throws Exception {
        Fixture fixture = new Fixture();
        int actualFluids = Math.min(fluidCount, itemCount);
        List<MatrixAssemblyMember> items = addColumn(fixture, false, axis, itemCount, 0, 64, 0, -1);
        List<MatrixAssemblyMember> fluids = addAdjacentFluids(
            fixture,
            axis,
            actualFluids,
            sidePositive,
            0,
            64,
            0,
            itemCount,
            gapSeed);

        assertEquals("", OrderedAssemblyGroup.topologyFault(items, fluids), "valid parallel column must have no fault");
        OrderedAssemblyGroup.refreshTopology(items.get(itemCount / 2));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);
        assertTrue(group.isVerified());
        assertTrue(group.editable());
        assertEquals(
            itemCount,
            group.itemMembers()
                .size());
        assertEquals(
            actualFluids,
            group.fluidMembers()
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

    @Property(tries = 200)
    void mirrorTransformPreservesCopiedAnchorTypedOffsetsAndFrontFaces(
        @ForAll @IntRange(min = 3, max = 8) int itemCount, @ForAll @IntRange(min = 1, max = 3) int fluidCount,
        @ForAll boolean verticalSource, @ForAll @IntRange(min = 0, max = 7) int anchorRaw,
        @ForAll("validFacings") ForgeDirection sourceFront, @ForAll("mirrorTransforms") ExtendedFacing transform)
        throws Exception {
        Fixture fixture = new Fixture();
        int axis = verticalSource ? 2 : 0;
        int actualFluids = Math.min(fluidCount, itemCount - 1);
        List<MatrixAssemblyMember> sourceItems = addColumn(fixture, false, axis, itemCount, 0, 64, 0, -1);
        // Place fluids starting at index 0 (never symmetric with itemCount >= 3 and actualFluids <= itemCount - 1).
        List<MatrixAssemblyMember> sourceFluids = new ArrayList<>();
        for (int i = 0; i < actualFluids; i++) {
            int fx = verticalSource ? 0 : i;
            int fy = verticalSource ? 64 + i : 64;
            int fz = 1;
            sourceFluids.add(fixture.add(true, fx, fy, fz));
        }
        List<MatrixAssemblyMember> sourceAll = new ArrayList<>();
        sourceAll.addAll(sourceItems);
        sourceAll.addAll(sourceFluids);
        Field facingField = field(BaseMetaTileEntity.class, "mFacing");
        for (MatrixAssemblyMember member : sourceAll) {
            facingField.set(member.getBaseMetaTileEntity(), sourceFront);
        }

        int anchorIdx = anchorRaw % itemCount;
        MatrixAssemblyMember sourceAnchor = sourceItems.get(anchorIdx);
        OrderedAssemblyGroup.refreshTopology(sourceAnchor);
        OrderedAssemblyGroup source = sourceAnchor.matrixPort()
            .group();
        assertNotNull(source);
        NBTTagCompound address = sourceAnchor.matrixPort()
            .copySource();
        assertNotNull(address);

        BaseMetaTileEntity anchorTile = (BaseMetaTileEntity) sourceAnchor.getBaseMetaTileEntity();
        int ax = anchorTile.xCoord, ay = anchorTile.yCoord, az = anchorTile.zCoord;
        int destBaseX = 40, destBaseY = 80, destBaseZ = 40;
        int[] frontVec = new int[3];
        transform.getWorldOffset(new int[] { sourceFront.offsetX, sourceFront.offsetY, sourceFront.offsetZ }, frontVec);
        ForgeDirection destFront = directionFor(frontVec[0], frontVec[1], frontVec[2]);
        assertNotNull(destFront);

        MatrixAssemblyMember destAnchor = null;
        List<MatrixAssemblyMember> destMembers = new ArrayList<>();
        for (MatrixAssemblyMember member : sourceAll) {
            BaseMetaTileEntity tile = (BaseMetaTileEntity) member.getBaseMetaTileEntity();
            int[] offset = new int[3];
            transform.getWorldOffset(new int[] { tile.xCoord - ax, tile.yCoord - ay, tile.zCoord - az }, offset);
            boolean isAnchor = member == sourceAnchor;
            MatrixAssemblyMember placed = fixture.add(
                member.matrixFluid(),
                destBaseX + offset[0],
                destBaseY + offset[1],
                destBaseZ + offset[2],
                isAnchor);
            facingField.set(placed.getBaseMetaTileEntity(), destFront);
            destMembers.add(placed);
            if (isAnchor) destAnchor = placed;
        }
        assertNotNull(destAnchor);
        OrderedAssemblyGroup.refreshTopology(destAnchor);
        OrderedAssemblyGroup destination = destAnchor.matrixPort()
            .group();
        assertNotNull(destination);
        assertEquals(
            sourceAll.size(),
            destination.physicalMembers()
                .size());

        MatrixMirrorLink link = new MatrixMirrorLink(address);
        Map<MatrixAssemblyMember, MatrixAssemblyMember> mapping = link.mapping(source, destination, destAnchor);
        assertNotNull(mapping, "valid 3D rotation/reflection must produce a mirror mapping");
        assertEquals(sourceAll.size(), mapping.size(), "mapping must be a bijection over all physical members");
        assertSame(sourceAnchor, mapping.get(destAnchor), "mirror anchor must map to copied source anchor");
        for (Map.Entry<MatrixAssemblyMember, MatrixAssemblyMember> entry : mapping.entrySet()) {
            assertEquals(
                entry.getValue()
                    .matrixFluid(),
                entry.getKey()
                    .matrixFluid(),
                "mirror mapping must preserve item/fluid member type");
        }
        assertTrue(
            destAnchor.matrixPort()
                .bindMirror(address));
        assertTrue(
            destAnchor.matrixPort()
                .clearMirror());
    }

    @Property(tries = 200)
    void inFlightBatchLedgerConservesBatchIdentityAndStockOnNativeStopAndReload(
        @ForAll @IntRange(min = 2, max = 8) int itemCount, @ForAll @IntRange(min = 0, max = 2) int fluidCount,
        @ForAll @IntRange(min = 1, max = 64) int stackSize, @ForAll @IntRange(min = 1, max = 10000) int fluidAmount,
        @ForAll boolean runningStage) throws Exception {
        Fixture fixture = new Fixture();
        int actualFluids = Math.min(fluidCount, itemCount);
        List<MatrixAssemblyMember> items = addColumn(fixture, false, 0, itemCount, 0, 64, 0, -1);
        List<MatrixAssemblyMember> fluids = addAdjacentFluids(fixture, 0, actualFluids, true, 0, 64, 0, itemCount, 0);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);

        NativeAssemblySession session = new NativeAssemblySession(null);
        OrderedAssemblyGroup.Stage initialStage = runningStage ? OrderedAssemblyGroup.Stage.RUNNING
            : OrderedAssemblyGroup.Stage.STAGED;
        UUID batch = UUID.randomUUID();
        field(OrderedAssemblyGroup.class, "session").set(group, session);
        field(OrderedAssemblyGroup.class, "stage").set(group, initialStage);
        field(OrderedAssemblyGroup.class, "batch").set(group, batch);
        field(OrderedAssemblyGroup.class, "recipeKey")
            .set(group, "v1:" + String.join("", Collections.nCopies(64, "a")));
        field(OrderedAssemblyGroup.class, "patternSlot").setInt(group, 0);

        Item item = new Item();
        for (MatrixAssemblyMember member : items) {
            member.matrixSetItem(new ItemStack(item, stackSize));
        }
        for (MatrixAssemblyMember member : fluids) {
            member.matrixSetFluid(FluidRegistryTestBootstrap.water(fluidAmount));
        }

        NBTTagCompound before = group.saveLedger();
        assertEquals(2, before.getInteger("distributionSchema"));
        assertEquals(batch.toString(), before.getString("batch"));

        // Adding an extra adjacent member while in-flight must neither absorb it nor discard batch/stock.
        MatrixAssemblyMember extra = fixture.add(false, -1, 64, 0);
        OrderedAssemblyGroup.refreshTopology(extra);
        assertNull(
            extra.matrixPort()
                .group(),
            "in-flight group must not absorb an added member");
        assertEquals(initialStage, group.stage());
        assertEquals(
            batch.toString(),
            group.saveLedger()
                .getString("batch"));
        assertEquals(
            stackSize,
            items.get(0)
                .matrixItem().stackSize);
        if (!fluids.isEmpty()) {
            assertEquals(
                fluidAmount,
                fluids.get(0)
                    .matrixFluidStack().amount);
        }

        // Native stop after GT teardown clears a member's base tile must never rewrite stage or batch.
        fixture.world.tiles.remove(key(-1, 64, 0));
        group.invalidate("member_unloaded");
        MatrixAssemblyMember lastItem = items.get(itemCount - 1);
        fixture.world.tiles.remove(key(itemCount - 1, 64, 0));
        field(MetaTileEntity.class, "mBaseMetaTileEntity").set(lastItem, null);
        field(MatrixAssemblyPort.class, "patternChange").setBoolean(
            group.master()
                .matrixPort(),
            false);

        group.onNativeStopped(session, "structure_incomplete");
        assertEquals(initialStage, group.stage());
        assertEquals(
            batch.toString(),
            group.saveLedger()
                .getString("batch"));
        assertFalse(
            field(MatrixAssemblyPort.class, "patternChange").getBoolean(
                group.master()
                    .matrixPort()));
        assertFalse(group.accepting());
        for (int i = 0; i < itemCount - 1; i++) {
            assertEquals(
                stackSize,
                items.get(i)
                    .matrixItem().stackSize);
        }
        for (MatrixAssemblyMember member : fluids) {
            assertEquals(fluidAmount, member.matrixFluidStack().amount);
        }
    }

    @Property(tries = 200)
    void uniqueExternalMeEntryOrdersItemsAndFluidsDeterministicallyAndRejectsMultiple(
        @ForAll @IntRange(min = 2, max = 10) int itemCount, @ForAll @IntRange(min = 1, max = 4) int fluidCount,
        @ForAll @IntRange(min = 0, max = 2) int axis, @ForAll boolean enterAtEnd) throws Exception {
        Fixture fixture = new Fixture();
        int actualFluids = Math.min(fluidCount, itemCount);
        List<MatrixAssemblyMember> items = addColumn(fixture, false, axis, itemCount, 0, 64, 0, -1);
        List<MatrixAssemblyMember> fluids = addAdjacentFluids(
            fixture,
            axis,
            actualFluids,
            true,
            0,
            64,
            0,
            itemCount,
            0);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);

        Graph graph = new Graph(fixture);
        MatrixAssemblyMember entryItem = enterAtEnd ? items.get(itemCount - 1) : items.get(0);
        MatrixAssemblyMember otherEnd = enterAtEnd ? items.get(0) : items.get(itemCount - 1);
        IGridConnection firstEdge = graph.external(entryItem);

        assertEquals(1, group.externalConnectionCount());
        assertSame(
            entryItem,
            group.itemMembers()
                .get(0));
        assertSame(
            enterAtEnd ? fluids.get(actualFluids - 1) : fluids.get(0),
            group.fluidMembers()
                .get(0));

        IGridConnection secondEdge = graph.external(otherEnd);
        assertEquals(2, group.externalConnectionCount());
        assertEquals("multiple_external_connections", group.reason());
        assertSame(
            entryItem,
            group.itemMembers()
                .get(0));

        graph.remove(firstEdge);
        assertEquals(1, group.externalConnectionCount());
        assertSame(
            otherEnd,
            group.itemMembers()
                .get(0));

        graph.remove(secondEdge);
        assertEquals(0, group.externalConnectionCount());
        assertEquals("no_external_connection", group.reason());
    }

    private static List<MatrixAssemblyMember> addColumn(Fixture fixture, boolean fluid, int axis, int count, int bx,
        int by, int bz, int mirrorIdx) throws Exception {
        List<MatrixAssemblyMember> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int x = bx + (axis == 0 ? i : 0);
            int y = by + (axis == 2 ? i : 0);
            int z = bz + (axis == 1 ? i : 0);
            result.add(fixture.add(fluid, x, y, z, i == mirrorIdx));
        }
        return result;
    }

    private static List<MatrixAssemblyMember> addAdjacentFluids(Fixture fixture, int axis, int count,
        boolean sidePositive, int bx, int by, int bz, int itemCount, int gapSeed) throws Exception {
        List<MatrixAssemblyMember> result = new ArrayList<>(count);
        if (count == 0) return result;
        int side = sidePositive ? 1 : -1;
        List<Integer> positions = new ArrayList<>(itemCount);
        for (int i = 0; i < itemCount; i++) positions.add(i);
        // Select 'count' distinct indices in ascending order using gapSeed.
        List<Integer> chosen = new ArrayList<>(count);
        int state = gapSeed;
        for (int i = 0; i < count; i++) {
            int idx = Math.floorMod(state, positions.size());
            chosen.add(positions.remove(idx));
            state = state * 31 + 17;
        }
        Collections.sort(chosen);
        for (int pos : chosen) {
            int x = bx + (axis == 0 ? pos : axis == 1 ? side : side);
            int y = by + (axis == 2 ? pos : 0);
            int z = bz + (axis == 1 ? pos : axis == 0 ? side : 0);
            result.add(fixture.add(true, x, y, z));
        }
        return result;
    }

    private static ForgeDirection directionFor(int ox, int oy, int oz) {
        for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
            if (dir.offsetX == ox && dir.offsetY == oy && dir.offsetZ == oz) return dir;
        }
        return null;
    }
}
