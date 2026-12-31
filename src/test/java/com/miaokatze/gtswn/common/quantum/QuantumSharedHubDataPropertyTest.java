// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static com.miaokatze.gtswn.common.quantum.QuantumControllerPlacementTest.controller;
import static com.miaokatze.gtswn.common.quantum.QuantumControllerPlacementTest.pos;
import static com.miaokatze.gtswn.common.quantum.QuantumControllerPlacementTest.world;
import static com.miaokatze.gtswn.common.quantum.QuantumNativePartFixtures.field;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.minecraft.nbt.NBTTagCompound;

import appeng.me.GridNode;
import appeng.me.GridStorage;

public class QuantumSharedHubDataPropertyTest {

    @Property(tries = 64)
    void legacySaveGainsOneNativeRecordAndReusesItAcrossReloads(@ForAll @LongRange(min = 0) long storage,
        @ForAll long security, @ForAll @IntRange(min = 0) int actor) throws Exception {
        QuantumSharedHubData legacy = new QuantumSharedHubData("legacy");
        GridNode node = new GridNode(null);
        node.setLastSecurityKey(security);
        node.setPlayerID(actor);
        field(GridNode.class, "myStorage").set(node, new GridStorage(storage, null));
        Reloaded received = new Reloaded();
        legacy.restore("original", received);
        assertNull(received.record);
        legacy.remember("original", node);
        assertTrue(legacy.isDirty());
        NBTTagCompound disk = new NBTTagCompound();
        legacy.writeToNBT(disk);
        assertEquals(
            1,
            disk.func_150296_c()
                .size());
        QuantumSharedHubData reload = new QuantumSharedHubData("reloaded");
        reload.readFromNBT(disk);
        disk.removeTag("original");
        reload.restore("replacement", received);
        assertNull(received.record);
        reload.restore("original", received);
        assertEquals(storage, received.record.getLong("g"));
        assertEquals(security, received.record.getLong("k"));
        assertEquals(actor, received.record.getInteger("p"));
        reload.remember("original", node);
        assertFalse(reload.isDirty());
        reload.writeToNBT(disk);
        disk.getCompoundTag("original")
            .removeTag("g");
        reload.readFromNBT(disk);
        received.record = null;
        reload.restore("original", received);
        assertNull(received.record);
    }

    @Property
    void onlyTheLastRetiredControllerForgetsTheHub(@ForAll boolean transferred, @ForAll boolean reverse)
        throws Exception {
        var world = world();
        controller(world, 0);
        controller(world, 1);
        QuantumControllerRegistry registry = QuantumControllerRegistry.get(world);
        registry.quantizeAll(new HashSet<>(Arrays.asList(pos(0), pos(1))), pos(0));
        String generation = registry.canonicalAnchor(pos(0)).generation;
        QuantumSharedHubData hubs = QuantumSharedHubData.get(world);
        GridNode node = new GridNode(null);
        field(GridNode.class, "myStorage").set(node, new GridStorage(42, null));
        hubs.remember(generation, node);
        registry.dequantize(pos(reverse ? 1 : 0));
        NBTTagCompound disk = new NBTTagCompound();
        hubs.writeToNBT(disk);
        assertTrue(disk.hasKey(generation));
        registry.dequantize(pos(reverse ? 0 : 1), transferred ? generation : "different");
        disk = new NBTTagCompound();
        hubs.writeToNBT(disk);
        assertEquals(transferred, disk.hasKey(generation));
    }

    private static final class Reloaded extends GridNode {

        private NBTTagCompound record;

        Reloaded() {
            super(null);
        }

        @Override
        public void loadFromNBT(String name, NBTTagCompound tag) {
            record = tag.getCompoundTag(name);
        }
    }
}
