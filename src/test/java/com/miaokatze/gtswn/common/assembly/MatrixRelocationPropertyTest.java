// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.assembly;

import static com.miaokatze.gtswn.common.assembly.MatrixTopologyFixtures.*;
import static org.junit.Assert.*;

import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.BeforeClass;
import org.junit.Test;

import com.miaokatze.gtswn.common.assembly.pattern.OrderedPatternLayout;

public class MatrixRelocationPropertyTest {

    @BeforeClass
    public static void initialize() throws Exception {
        initializeHeadlessAePlatform();
    }

    @Test
    public void rigidTranslationRetainsRecipeOrderAndUpdatesTheSavedLocations() throws Exception {
        for (int dx : new int[] { -37, 0, 46 }) for (boolean reverse : new boolean[] { false, true }) {
            int entry = reverse ? 2 : 0;
            NBTTagCompound[] saved = snapshot(false, entry);
            NBTTagList ids = ledger(saved).getTagList("members", 10);
            Fixture target = new Fixture();
            target.world.unloaded.add(key(0, 64, 0));
            for (int i = 0; i < saved.length; i++) place(target, saved, i, dx);
            OrderedAssemblyGroup group = formed(target.members.get(3));
            assertTrue(group.editable());
            assertSame(target.members.get(0), group.master());
            new Graph(target).external(target.members.get(entry));
            assertTrue(group.accepting());
            NBTTagList updated = group.saveLedger()
                .getTagList("members", 10);
            for (int i = 0; i < 4; i++) {
                int index = reverse && i < 3 ? 2 - i : i;
                assertEquals(
                    ids.getCompoundTagAt(i)
                        .getString("id"),
                    updated.getCompoundTagAt(i)
                        .getString("id"));
                assertArrayEquals(
                    new int[] { dx + (index == 3 ? 0 : index), 71, index == 3 ? -15 : -16 },
                    updated.getCompoundTagAt(i)
                        .getIntArray("position"));
            }
        }
    }

    @Test
    public void changingCableEndsAfterAMoveOnlyBlocksRealLeftovers() throws Exception {
        for (boolean stocked : new boolean[] { false, true }) {
            NBTTagCompound[] saved = snapshot(stocked, 0);
            Fixture target = new Fixture();
            for (int i = 0; i < saved.length; i++) {
                MatrixAssemblyMember placed = place(target, saved, i, 100);
                formed(placed);
            }
            OrderedAssemblyGroup group = formed(target.members.get(0));
            Graph network = new Graph(target);
            var opposite = network.external(target.members.get(2));
            assertEquals(stocked ? "entry_changed" : "", group.reason());
            assertEquals(!stocked, group.editable());
            assertEquals(!stocked, group.accepting());
            network.remove(opposite);
            network.external(target.members.get(0));
            assertTrue(group.accepting());
            if (stocked) {
                assertEquals(
                    513,
                    group.itemMembers()
                        .get(0)
                        .matrixItem().stackSize);
                assertEquals(
                    51300,
                    group.fluidMembers()
                        .get(0)
                        .matrixFluidStack().amount);
            }
        }
    }

    @Test
    public void masterFirstOrLastConvergesWithoutDuplicatingOrLosingStagedStock() throws Exception {
        for (int[] order : new int[][] { { 0, 1, 2, 3 }, { 2, 1, 3, 0 } }) {
            NBTTagCompound[] saved = snapshot(true, 0);
            Fixture target = new Fixture();
            MatrixAssemblyMember[] moved = new MatrixAssemblyMember[4];
            for (int index : order) {
                moved[index] = place(target, saved, index, 32);
                target.world.worldTime++;
                OrderedAssemblyGroup partial = formed(moved[index]);
                if (target.members.size() < 4 && partial != null) {
                    assertFalse(partial.editable());
                    assertFalse(partial.accepting());
                }
            }
            OrderedAssemblyGroup group = moved[0].matrixPort()
                .group();
            assertEquals(OrderedAssemblyGroup.Stage.STAGED, group.stage());
            assertSame(moved[0], group.master());
            assertEquals(
                ledger(saved).getString("batch"),
                group.saveLedger()
                    .getString("batch"));
            for (MatrixAssemblyMember member : moved) assertSame(group, formed(member));
            for (int i = 0; i < 3; i++) {
                ItemStack item = moved[i].matrixItem();
                assertEquals(513, item.stackSize);
                assertEquals(i + 1, item.getItemDamage());
            }
            assertEquals(51300, moved[3].matrixFluidStack().amount);
            assertNotNull(
                group.master()
                    .matrixPort()
                    .patterns()
                    .getStackInSlot(0));
            assertFalse(group.editable());
        }
    }

    @Test
    public void resavedIncompleteMasterRetainsOriginalLedgerUntilTheLastMemberArrives() throws Exception {
        NBTTagCompound[] saved = snapshot(false, 0);
        Fixture fragment = new Fixture();
        MatrixAssemblyMember master = place(fragment, saved, 0, 32);
        place(fragment, saved, 1, 32);
        OrderedAssemblyGroup partial = formed(master);
        assertFalse(partial.editable());
        assertFalse(partial.accepting());
        NBTTagCompound original = ledger(saved);
        saved[0] = save(master);
        assertEquals(original, ledger(saved));
        Fixture reloaded = new Fixture();
        for (int i = 0; i < saved.length; i++) place(reloaded, saved, i, 32);
        assertTrue(formed(reloaded.members.get(2)).editable());
    }

    @Test
    public void replacementNonuniformDisplacementAndUnknownSchemaKeepOriginalEvidence() throws Exception {
        for (int fault = 0; fault < 6; fault++) {
            NBTTagCompound[] saved = snapshot(false, 0);
            NBTTagCompound original = ledger(saved);
            if (fault == 0) saved[1].getCompoundTag("gtswnMatrix")
                .setString(
                    "member",
                    UUID.randomUUID()
                        .toString());
            if (fault == 1) original.getTagList("members", 10)
                .getCompoundTagAt(1)
                .setIntArray("position", new int[] { 1, 65, 0 });
            if (fault == 2) original.setInteger("distributionSchema", 99);
            if (fault == 3) original.setString("stage", "QUARANTINED");
            if (fault == 4) original.setString(
                "networkOrigin",
                saved[2].getCompoundTag("gtswnMatrix")
                    .getString("member"));
            Fixture target = new Fixture();
            for (int i = 0; i < saved.length; i++) place(target, saved, i, 32);
            if (fault == 5) target.add(false, 1, 64, 0)
                .matrixPort()
                .load(saved[1]);
            OrderedAssemblyGroup group = formed(target.members.get(0));
            assertFalse(group.editable());
            assertFalse(group.accepting());
            assertEquals(OrderedAssemblyGroup.Stage.QUARANTINED, group.stage());
            assertEquals(original, group.saveLedger());
        }
    }

    private static NBTTagCompound[] snapshot(boolean stocked, int entry) throws Exception {
        Fixture source = new Fixture();
        for (int i = 0; i < 3; i++) source.add(false, i, 64, 0);
        source.add(true, 0, 64, 1);
        OrderedAssemblyGroup group = formed(source.members.get(0));
        new Graph(source).external(source.members.get(entry));
        assertTrue(group.accepting());
        if (stocked) {
            OrderedPatternLayout pattern = bufferLayout(new int[] { 1, 2, 3 });
            group.master()
                .matrixPort()
                .patterns()
                .setStackInSlot(0, pattern.pattern());
            assertTrue(deliver(group, pattern, 513));
        }
        NBTTagCompound[] saved = new NBTTagCompound[4];
        for (int i = 0; i < saved.length; i++) saved[i] = save(source.members.get(i));
        return saved;
    }

    private static NBTTagCompound save(MatrixAssemblyMember member) {
        NBTTagCompound root = new NBTTagCompound();
        member.matrixPort()
            .save(root);
        return root;
    }

    private static NBTTagCompound ledger(NBTTagCompound[] saved) {
        return saved[0].getCompoundTag("gtswnMatrix")
            .getCompoundTag("ledger");
    }

    private static MatrixAssemblyMember place(Fixture target, NBTTagCompound[] saved, int index, int dx)
        throws Exception {
        MatrixAssemblyMember member = target.add(index == 3, dx + (index == 3 ? 0 : index), 71, index == 3 ? -15 : -16);
        member.matrixPort()
            .load(saved[index]);
        assertFalse(
            member.matrixPort()
                .quarantined());
        return member;
    }
}
