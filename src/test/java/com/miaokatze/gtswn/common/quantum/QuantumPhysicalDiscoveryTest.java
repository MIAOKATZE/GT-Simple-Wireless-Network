// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.miaokatze.gtswn.mixins.ae2.QuantumIncorporationGridNodeMixin;

import appeng.api.exceptions.SecurityConnectionException;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.me.GridConnection;

public class QuantumPhysicalDiscoveryTest {

    @Test
    public void onlyAColdMergeRefusalForThisExactDiscoverySkipsTheNeighbor() throws Exception {
        IGridNode peer = ordinaryNode();
        IGridNode source = ordinaryNode();
        ForgeDirection face = ForgeDirection.NORTH;

        assertNull(
            discover(
                peer,
                source,
                face,
                failedWith(new QuantumPhysicalConnection.ColdMergeDenied(peer, source, face))));

        SecurityConnectionException nativeDenial = new SecurityConnectionException();
        assertSame(
            nativeDenial,
            assertThrows(InvocationTargetException.class, () -> discover(peer, source, face, failedWith(nativeDenial)))
                .getCause());

        SecurityConnectionException differentFace = new QuantumPhysicalConnection.ColdMergeDenied(
            peer,
            source,
            ForgeDirection.SOUTH);
        assertSame(
            differentFace,
            assertThrows(InvocationTargetException.class, () -> discover(peer, source, face, failedWith(differentFace)))
                .getCause());
    }

    private static Object discover(IGridNode peer, IGridNode source, ForgeDirection face,
        Operation<GridConnection> original) throws Exception {
        Method method = QuantumIncorporationGridNodeMixin.class.getDeclaredMethod(
            "gtswn$discoverWithoutBreakingMachine",
            IGridNode.class,
            IGridNode.class,
            ForgeDirection.class,
            Operation.class);
        method.setAccessible(true);
        return method.invoke(new QuantumIncorporationGridNodeMixin() {}, peer, source, face, original);
    }

    private static IGridNode ordinaryNode() {
        IGridHost host = (IGridHost) Proxy.newProxyInstance(
            IGridHost.class.getClassLoader(),
            new Class<?>[] { IGridHost.class },
            (proxy, method, args) -> { throw new AssertionError(method); });
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> {
                if (method.getName()
                    .equals("getMachine")) return host;
                throw new AssertionError(method);
            });
    }

    private static Operation<GridConnection> failedWith(SecurityConnectionException failure) {
        return args -> throwChecked(failure);
    }

    @SuppressWarnings("unchecked")
    private static <E extends Exception> GridConnection throwChecked(Exception failure) throws E {
        throw (E) failure;
    }
}
