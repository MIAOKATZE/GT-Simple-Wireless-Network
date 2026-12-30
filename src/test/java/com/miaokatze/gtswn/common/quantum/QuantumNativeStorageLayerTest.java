// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.implementations.tiles.ITileStorageMonitorable;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.parts.IPart;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.IStorageMonitorable;
import appeng.api.storage.data.IAEStackType;
import appeng.me.storage.AEExternalHandler;
import appeng.parts.layers.LayerITileStorageMonitorable;

public class QuantumNativeStorageLayerTest {

    @Test
    public void externalStorageUsesOnlyTheInstalledFaceAndPreservesTheActionSource() throws Exception {
        QuantumControllerSuspensionTest.initializeHeadlessPlatform();
        var allowed = new BaseActionSource();
        var denied = new BaseActionSource();
        var storage = new AEExternalHandler();
        // This test checks forwarding of the type, without initializing AE item registries in JUnit.
        var requestedType = (IAEStackType<?>) Proxy.newProxyInstance(
            IAEStackType.class.getClassLoader(),
            new Class<?>[] { IAEStackType.class },
            (target, method, args) -> { throw new AssertionError(method); });
        var inventory = (IMEMonitor<?>) Proxy.newProxyInstance(
            IMEMonitor.class.getClassLoader(),
            new Class<?>[] { IMEMonitor.class },
            (target, method, args) -> { throw new AssertionError(method); });
        IStorageMonitorable monitor = new IStorageMonitorable() {

            @Override
            public IMEMonitor<?> getMEMonitor(IAEStackType<?> type) {
                assertSame(requestedType, type);
                return inventory;
            }
        };
        IPart sidePart = (IPart) Proxy.newProxyInstance(
            IPart.class.getClassLoader(),
            new Class<?>[] { IPart.class, ITileStorageMonitorable.class },
            (target, method, args) -> {
                if (!method.getName()
                    .equals("getMonitorable")) throw new AssertionError(method);
                assertSame(ForgeDirection.EAST, args[0]);
                return args[1] == allowed ? monitor : null;
            });
        var mounted = new AtomicReference<>(sidePart);
        var nativeLayer = new LayerITileStorageMonitorable() {

            @Override
            public IPart getPart(ForgeDirection side) {
                return side == ForgeDirection.EAST ? mounted.get() : null;
            }
        };

        assertFalse(storage.canHandle(new TileEntityNetworkQuantumNode(), ForgeDirection.EAST, requestedType, allowed));
        assertTrue(storage.canHandle(nativeLayer, ForgeDirection.EAST, requestedType, allowed));
        assertSame(inventory, storage.getInventory(nativeLayer, ForgeDirection.EAST, requestedType, allowed));
        assertFalse(storage.canHandle(nativeLayer, ForgeDirection.WEST, requestedType, allowed));
        assertFalse(storage.canHandle(nativeLayer, ForgeDirection.EAST, requestedType, denied));
        assertNull(nativeLayer.getMonitorable(ForgeDirection.WEST, allowed));
        mounted.set(null);
        assertFalse(storage.canHandle(nativeLayer, ForgeDirection.EAST, requestedType, allowed));
        mounted.set(sidePart);
        assertSame(inventory, storage.getInventory(nativeLayer, ForgeDirection.EAST, requestedType, allowed));
    }
}
