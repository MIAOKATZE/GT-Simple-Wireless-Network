// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;

import org.junit.Test;

import appeng.api.networking.IGrid;
import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.ItemList;
import appeng.util.prioitylist.PrecisePriorityList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

public class QuantumNativeCellFilterTest {

    @Test
    public void emptyAndMeaningfulSingletonNeedNoNativeSnapshot() {
        ObjectOpenHashSet<IAEItemStack> records = new ObjectOpenHashSet<>();
        assertEquals(QuantumNativeCellFilter.EMPTY_TRUE, QuantumNativeCellFilter.emptyIfKnown(records));
        records.add(sample(true));
        assertEquals(QuantumNativeCellFilter.EMPTY_FALSE, QuantumNativeCellFilter.emptyIfKnown(records));
        assertEquals(1, records.size());
    }

    @Test
    public void staleSingletonAndMultiEntryListsRetainNativeSelfCleaning() throws Exception {
        ItemList list = new ItemList();
        ObjectOpenHashSet<IAEItemStack> records = nativeRecords(list);
        PrecisePriorityList<IAEItemStack> partition = new PrecisePriorityList<>(list);
        records.add(sample(false));
        assertEquals(QuantumNativeCellFilter.EMPTY_UNKNOWN, QuantumNativeCellFilter.emptyIfKnown(records));
        assertEquals("The decision leaves the stale singleton for AE", 1, records.size());
        assertTrue(partition.isEmpty());
        assertTrue("Native hasNext removes the stale singleton", records.isEmpty());
        records.add(sample(false));
        records.add(sample(false));
        assertEquals(QuantumNativeCellFilter.EMPTY_UNKNOWN, QuantumNativeCellFilter.emptyIfKnown(records));
        assertEquals("The decision leaves multiple rows for AE", 2, records.size());
        assertTrue(partition.isEmpty());
        assertTrue("Native hasNext is still responsible for larger partitions", records.isEmpty());
    }

    @Test
    public void independentGridAndMissingIndexAreNotAuthorized() {
        assertFalse(QuantumNativeCellFilter.isBoundQuantumGrid(null));
        IGrid ordinary = (IGrid) Proxy.newProxyInstance(
            IGrid.class.getClassLoader(),
            new Class<?>[] { IGrid.class },
            (proxy, method, args) -> { throw new AssertionError("The decision must not query an ordinary AE grid"); });
        assertFalse(QuantumNativeCellFilter.isBoundQuantumGrid(ordinary));
        IGrid missing = (IGrid) Proxy.newProxyInstance(
            IGrid.class.getClassLoader(),
            new Class<?>[] { IGrid.class, QuantumSecurityTopology.TrackedGrid.class },
            (proxy, method, args) -> {
                if ("quantumSecurityScopes".equals(method.getName())) return null;
                throw new AssertionError("The decision must not build an absent quantum index");
            });
        assertFalse(QuantumNativeCellFilter.isBoundQuantumGrid(missing));
    }

    @SuppressWarnings("unchecked")
    private static ObjectOpenHashSet<IAEItemStack> nativeRecords(ItemList list) throws Exception {
        Field field = ItemList.class.getDeclaredField("setRecords");
        field.setAccessible(true);
        return (ObjectOpenHashSet<IAEItemStack>) field.get(list);
    }

    private static IAEItemStack sample(boolean meaningful) {
        return (IAEItemStack) Proxy.newProxyInstance(
            IAEItemStack.class.getClassLoader(),
            new Class<?>[] { IAEItemStack.class },
            (proxy, method, args) -> {
                String name = method.getName();
                if ("isMeaningful".equals(name)) return meaningful;
                if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                if ("equals".equals(name)) return proxy == args[0];
                throw new AssertionError(name);
            });
    }
}
