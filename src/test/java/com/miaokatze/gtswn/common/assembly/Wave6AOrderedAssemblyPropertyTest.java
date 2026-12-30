// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.assembly;

import static com.miaokatze.gtswn.common.assembly.MatrixTopologyFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

import com.miaokatze.gtswn.common.assembly.pattern.OrderedPatternLayout;

/**
 * Wave 6A property-based proofs for {@link OrderedAssemblyGroup} item/fluid conservation,
 * partial-refund stage recovery (never wedged in {@code REFUNDING}), and {@code STAGED} sleep gate.
 */
class Wave6AOrderedAssemblyPropertyTest {

    @Property(tries = 200)
    void partialRefundNeverLeavesGroupWedgedInRefundingAndEmptyRefundResetsToIdle(
        @ForAll @IntRange(min = 1, max = 5) int patternSlots, @ForAll @IntRange(min = 1, max = 64) int stackSize,
        @ForAll boolean partialLeaveStock) throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);
        new Graph(fixture).external(items.get(0));

        OrderedPatternLayout layout = layout(patternSlots, new int[0]);
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, layout.pattern());
        assertTrue(deliver(group, layout, 1));
        assertEquals(OrderedAssemblyGroup.Stage.STAGED, field(OrderedAssemblyGroup.class, "stage").get(group));

        if (!partialLeaveStock) {
            for (MatrixAssemblyMember m : group.itemMembers()) {
                m.matrixSetItem(null);
            }
        } else {
            group.itemMembers()
                .get(0)
                .matrixSetItem(new net.minecraft.item.ItemStack(new net.minecraft.item.Item(), stackSize));
        }
        // Make getStorage() throw GridAccessException (allocated without AEConfig.instance) to test stage recovery
        appeng.me.helpers.AENetworkProxy activeProxy = group.master()
            .matrixPort()
            .getProxy();
        field(MatrixAssemblyPort.class, "proxy").set(
            group.master()
                .matrixPort(),
            new appeng.me.helpers.AENetworkProxy(null, "test", null, true) {

                @Override
                public appeng.api.networking.IGridNode getNode() {
                    return activeProxy.getNode();
                }

                @Override
                public boolean isActive() {
                    return true;
                }

                @Override
                public appeng.api.networking.storage.IStorageGrid getStorage() throws appeng.me.GridAccessException {
                    try {
                        Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                        unsafeField.setAccessible(true);
                        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);
                        throw (appeng.me.GridAccessException) unsafe
                            .allocateInstance(appeng.me.GridAccessException.class);
                    } catch (appeng.me.GridAccessException gae) {
                        throw gae;
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }
            });

        Method refund = OrderedAssemblyGroup.class.getDeclaredMethod("refund");
        refund.setAccessible(true);
        refund.invoke(group);

        assertFalse(field(OrderedAssemblyGroup.class, "refunding").getBoolean(group));
        OrderedAssemblyGroup.Stage after = (OrderedAssemblyGroup.Stage) field(OrderedAssemblyGroup.class, "stage")
            .get(group);
        assertNotEquals(
            OrderedAssemblyGroup.Stage.REFUNDING,
            after,
            "refund() must never leave group stuck in REFUNDING");

        if (!partialLeaveStock) {
            assertEquals(OrderedAssemblyGroup.Stage.IDLE, after);
            assertNull(field(OrderedAssemblyGroup.class, "batch").get(group));
            assertNull(field(OrderedAssemblyGroup.class, "acceptedLayout").get(group));
        } else {
            assertEquals(OrderedAssemblyGroup.Stage.STAGED, after);
            assertNotNull(field(OrderedAssemblyGroup.class, "batch").get(group));
        }
    }

    @Property(tries = 200)
    void stagedGroupAllowsSleepWhenCleanAndRefundingBlocksSleep(@ForAll @IntRange(min = 1, max = 5) int patternSlots)
        throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);
        new Graph(fixture).external(items.get(0));

        OrderedPatternLayout layout = layout(patternSlots, new int[0]);
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, layout.pattern());
        assertTrue(deliver(group, layout, 1));

        Field networkDirty = field(OrderedAssemblyGroup.class, "networkDirty");
        Field topologyDirty = field(OrderedAssemblyGroup.class, "topologyDirty");
        networkDirty.setBoolean(group, false);
        topologyDirty.setBoolean(group, false);

        assertTrue(
            group.canMemberSleep(group.master()),
            "Clean STAGED master must be allowed to sleep while waiting for consumption");

        field(OrderedAssemblyGroup.class, "stage").set(group, OrderedAssemblyGroup.Stage.REFUNDING);
        assertFalse(group.canMemberSleep(group.master()), "REFUNDING master must not sleep");
    }

    @Property(tries = 200)
    void quarantinedGroupRemainsQuarantinedWhenRefundCannotDrain(@ForAll @IntRange(min = 1, max = 5) int patternSlots)
        throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);
        new Graph(fixture).external(items.get(0));

        OrderedPatternLayout layout = layout(patternSlots, new int[0]);
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, layout.pattern());
        assertTrue(deliver(group, layout, 1));

        field(OrderedAssemblyGroup.class, "quarantinedLedger").set(group, new net.minecraft.nbt.NBTTagCompound());
        field(OrderedAssemblyGroup.class, "stage").set(group, OrderedAssemblyGroup.Stage.QUARANTINED);

        Method refund = OrderedAssemblyGroup.class.getDeclaredMethod("refund");
        refund.setAccessible(true);
        refund.invoke(group);

        assertEquals(OrderedAssemblyGroup.Stage.QUARANTINED, field(OrderedAssemblyGroup.class, "stage").get(group));
        assertFalse(field(OrderedAssemblyGroup.class, "refunding").getBoolean(group));
    }

    @Property(tries = 100)
    void depletedZeroStacksClearAcrossSleepingMembersAndNeverBreakSaveOrFollowUpRecipe(
        @ForAll @IntRange(min = 3, max = 5) int longSlots, @ForAll @IntRange(min = 1, max = 2) int shortSlots,
        @ForAll @IntRange(min = 2, max = 4) int shortCopies) throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        fixture.add(true, 0, 65, 0);
        fixture.add(true, 1, 65, 0);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);
        new Graph(fixture).external(items.get(0));

        OrderedPatternLayout longLayout = layout(longSlots, new int[] { 144, 288 });
        int[] shortVariants = new int[shortSlots];
        for (int i = 0; i < shortSlots; i++) shortVariants[i] = i;
        OrderedPatternLayout shortLayout = bufferLayout(shortVariants);
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, longLayout.pattern());
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(1, shortLayout.pattern());

        assertTrue(deliver(group, longLayout, 1));

        // Simulate GT in-place consumption decrementing every active slot down to 0 without waking sleeping members.
        for (int i = 0; i < longSlots; i++) {
            net.minecraft.item.ItemStack[] nativeItems = group.itemMembers()
                .get(i)
                .matrixNativeItems();
            assertNotNull(nativeItems[0]);
            nativeItems[0].stackSize = 0;
        }
        for (int i = 0; i < 2; i++) {
            net.minecraftforge.fluids.FluidStack nativeFluid = group.fluidMembers()
                .get(i)
                .matrixNativeFluid();
            assertNotNull(nativeFluid);
            nativeFluid.amount = 0;
        }

        // Saving any member while a 0-count ghost stack is present must never throw invalid_item_payload
        // and must never persist a 0-amount fluid tag.
        for (MatrixAssemblyMember member : group.physicalMembers()) {
            net.minecraft.nbt.NBTTagCompound saved = new net.minecraft.nbt.NBTTagCompound();
            member.matrixPort()
                .save(saved);
            assertFalse(
                saved.getCompoundTag("gtswnMatrix")
                    .hasKey("item"),
                "0-count item must not be written to NBT");
            assertFalse(saved.hasKey("mFluid"), "0-amount fluid must not be written to NBT");
        }

        // Delivering multiple copies of a shorter recipe must transition through IDLE, purge all 0-count ghosts,
        // and leave unused slots strictly null.
        assertTrue(group.accepting(), "Depleted 0-count slots must allow refreshBatch() to return to IDLE");
        assertEquals(OrderedAssemblyGroup.Stage.IDLE, group.stage());
        group.master()
            .matrixPort()
            .patterns()
            .setStackInSlot(0, shortLayout.pattern());
        for (int c = 0; c < shortCopies; c++) {
            assertTrue(deliver(group, shortLayout, 1));
        }
        for (int i = shortSlots; i < group.itemMembers()
            .size(); i++) {
            assertNull(
                group.itemMembers()
                    .get(i)
                    .matrixNativeItems()[0],
                "Unused item slot after shorter follow-up recipe must be null, not a 0-count ghost");
        }
        assertNull(
            group.fluidMembers()
                .get(1)
                .matrixNativeFluid(),
            "Unused fluid slot after shorter follow-up recipe must be null, not a 0-amount ghost");
    }

    @Property(tries = 50)
    void realMatrixBusAndHatchNormalizeZeroStacksAndForwardMirrorUpdateSlots(
        @ForAll @IntRange(min = -5, max = 0) int depletedAmount) throws Exception {
        Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);

        MatrixItemInputBus sourceBus = (MatrixItemInputBus) unsafe.allocateInstance(MatrixItemInputBus.class);
        net.minecraft.item.ItemStack[] sourceInv = new net.minecraft.item.ItemStack[] {
            new net.minecraft.item.ItemStack(new net.minecraft.item.Item(), depletedAmount) };
        field(gregtech.api.metatileentity.CommonMetaTileEntity.class, "mInventory").set(sourceBus, sourceInv);
        assertNull(sourceBus.matrixItem(), "matrixItem() must normalize <=0 stack to null");
        assertNull(sourceInv[0], "matrixItem() must clear <=0 stack in backing mInventory[0]");

        sourceInv[0] = new net.minecraft.item.ItemStack(new net.minecraft.item.Item(), depletedAmount);
        assertNull(sourceBus.matrixNativeItems()[0], "matrixNativeItems() must clear <=0 stack");

        MatrixFluidInputHatch sourceHatch = (MatrixFluidInputHatch) unsafe
            .allocateInstance(MatrixFluidInputHatch.class);
        net.minecraftforge.fluids.FluidStack zeroFluid = com.miaokatze.gtswn.test.FluidRegistryTestBootstrap.water(1);
        zeroFluid.amount = depletedAmount;
        field(gregtech.api.metatileentity.implementations.MTEBasicTank.class, "mFluid").set(sourceHatch, zeroFluid);
        assertNull(sourceHatch.matrixFluidStack(), "matrixFluidStack() must normalize <=0 fluid to null");
        assertNull(sourceHatch.matrixNativeFluid(), "matrixNativeFluid() must clear <=0 fluid");
    }

    @Property(tries = 40)
    void loadSelfHealsDepletedPayloadsAndPreservesSpecificFaultDetail(
        @ForAll @IntRange(min = -5, max = 0) int depletedAmount) throws Exception {
        Fixture fixture = new Fixture();
        List<MatrixAssemblyMember> items = fixture.items(false);
        fixture.add(true, 0, 65, 0);
        fixture.add(true, 1, 65, 0);
        OrderedAssemblyGroup.refreshTopology(items.get(0));
        OrderedAssemblyGroup group = items.get(0)
            .matrixPort()
            .group();
        assertNotNull(group);
        MatrixAssemblyMember itemMember = group.itemMembers()
            .get(0);
        MatrixAssemblyMember fluidMember = group.fluidMembers()
            .get(0);

        // 1. Old-save fluid hatch with mFluid.Amount <= 0 self-heals to null instead of quarantining.
        net.minecraft.nbt.NBTTagCompound fluidRoot = new net.minecraft.nbt.NBTTagCompound();
        fluidMember.matrixPort()
            .save(fluidRoot);
        net.minecraft.nbt.NBTTagCompound zeroFluidTag = new net.minecraft.nbt.NBTTagCompound();
        zeroFluidTag.setString("FluidName", "water");
        zeroFluidTag.setInteger("Amount", depletedAmount);
        fluidRoot.setTag("mFluid", zeroFluidTag);
        fluidMember.matrixPort()
            .load(fluidRoot);
        assertFalse(
            fluidMember.matrixPort()
                .quarantined(),
            "Fluid payload with Amount <= 0 must self-heal on load");
        assertEquals(
            "",
            fluidMember.matrixPort()
                .faultDetail());
        assertNull(fluidMember.matrixFluidStack());

        // 2. Old-save item bus with gtswnMatrix.item.count <= 0 self-heals to null instead of quarantining.
        net.minecraft.nbt.NBTTagCompound itemRoot = new net.minecraft.nbt.NBTTagCompound();
        itemMember.matrixPort()
            .save(itemRoot);
        net.minecraft.nbt.NBTTagCompound zeroItemTag = new net.minecraft.nbt.NBTTagCompound();
        zeroItemTag.setString("registry", "minecraft:stone");
        zeroItemTag.setInteger("damage", 0);
        zeroItemTag.setInteger("count", depletedAmount);
        itemRoot.getCompoundTag("gtswnMatrix")
            .setTag("item", zeroItemTag);
        itemMember.matrixPort()
            .load(itemRoot);
        assertFalse(
            itemMember.matrixPort()
                .quarantined(),
            "Item payload with count <= 0 must self-heal on load");
        assertEquals(
            "",
            itemMember.matrixPort()
                .faultDetail());
        assertNull(itemMember.matrixItem());

        // 3. Genuine corruption (e.g. unknown fluid with positive amount) still quarantines and records detail.
        net.minecraft.nbt.NBTTagCompound badFluidRoot = new net.minecraft.nbt.NBTTagCompound();
        fluidMember.matrixPort()
            .save(badFluidRoot);
        net.minecraft.nbt.NBTTagCompound unknownFluidTag = new net.minecraft.nbt.NBTTagCompound();
        unknownFluidTag.setString("FluidName", "gtswn_nonexistent_fluid");
        unknownFluidTag.setInteger("Amount", 144);
        badFluidRoot.setTag("mFluid", unknownFluidTag);
        fluidMember.matrixPort()
            .load(badFluidRoot);
        assertTrue(
            fluidMember.matrixPort()
                .quarantined());
        assertEquals(
            "invalid_saved_data",
            fluidMember.matrixPort()
                .fault());
        assertEquals(
            "unknown_fluid:gtswn_nonexistent_fluid",
            fluidMember.matrixPort()
                .faultDetail());
    }
}
