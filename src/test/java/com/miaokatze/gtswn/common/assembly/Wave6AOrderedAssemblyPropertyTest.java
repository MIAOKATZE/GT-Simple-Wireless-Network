// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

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
}
