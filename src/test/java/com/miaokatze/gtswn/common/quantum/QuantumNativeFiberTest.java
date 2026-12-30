// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Set;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import com.google.common.collect.ImmutableSet;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.config.Actionable;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.parts.SelectedPart;
import appeng.me.helpers.AENetworkProxy;
import appeng.parts.CableBusContainer;
import appeng.parts.networking.PartQuartzFiber;

/** Exercises native AE2 part/container behavior with controlled energy grids and no Forge server. */
public class QuantumNativeFiberTest {

    @Test
    public void nativeFiberExposesTheOuterNodeAndOnlyTransfersEnergyBetweenSeparateGrids() throws Exception {
        PartQuartzFiber fiber = new PartQuartzFiber(new ItemStack(new Item()));
        FiberContainer container = new FiberContainer(fiber);
        AENetworkProxy inside = fiber.getProxy();
        AENetworkProxy outside = (AENetworkProxy) field(PartQuartzFiber.class, "outerProxy").get(fiber);
        EnergyFixture near = new EnergyFixture(24);
        EnergyFixture far = new EnergyFixture(3);
        IGridNode insideNode = installGrid(inside, fiber, near.grid);
        IGridNode outsideNode = installGrid(outside, fiber, far.grid);

        assertSame(insideNode, fiber.getGridNode());
        assertSame(outsideNode, fiber.getExternalFacingNode());
        assertSame(outsideNode, container.getGridNode(ForgeDirection.EAST));
        assertNotSame(near.grid, far.grid);
        assertNotSame(insideNode.getGrid(), outsideNode.getGrid());
        assertTrue(inside.hasFlag(GridFlags.CANNOT_CARRY));
        assertTrue(outside.hasFlag(GridFlags.CANNOT_CARRY));
        assertTrue(
            inside.getConnectableSides()
                .isEmpty());
        assertEquals(Collections.singleton(ForgeDirection.EAST), outside.getConnectableSides());

        assertEquals(8, fiber.extractAEPower(8, Actionable.SIMULATE, Collections.singleton(far.energy)), 0);
        assertEquals(24, near.available, 0);
        assertEquals(8, fiber.extractAEPower(8, Actionable.MODULATE, Collections.singleton(far.energy)), 0);
        assertEquals(16, near.available, 0);
        assertEquals(3, far.available, 0);
        assertEquals(2, fiber.extractAEPower(2, Actionable.MODULATE, Collections.singleton(near.energy)), 0);
        assertEquals(16, near.available, 0);
        assertEquals(1, far.available, 0);
        assertEquals(0, fiber.extractAEPower(8, Actionable.MODULATE, ImmutableSet.of(near.energy, far.energy)), 0);

        IGridNode legacy = node(new TileEntityNetworkQuantumNode(), near.grid);
        IGridNode otherLegacy = node(new TileEntityNetworkQuantumNode(), far.grid);
        assertTrue(QuantumPhysicalConnection.blocksAdjacentCenters(legacy, otherLegacy));
        assertTrue(QuantumPhysicalConnection.blocksAdjacentCenters(otherLegacy, legacy));
        assertFalse(QuantumPhysicalConnection.blocksAdjacentCenters(legacy, outsideNode));
        assertFalse(QuantumPhysicalConnection.blocksAdjacentCenters(outsideNode, legacy));
    }

    @Test
    public void wrenchValidationRequiresTheLiveSelectedPartAndItsActualSide() {
        PartQuartzFiber fiber = new PartQuartzFiber(new ItemStack(new Item()));
        FiberContainer container = new FiberContainer(fiber);
        SelectedPart hit = container.selectPart(Vec3.createVectorHelper(0.94, 0.50, 0.50));

        assertSame(fiber, hit.part);
        assertEquals(ForgeDirection.EAST, hit.side);
        assertTrue(QuantumNodeWrench.matchesSelection(new SelectedPart(fiber, ForgeDirection.EAST), hit));
        assertFalse(QuantumNodeWrench.matchesSelection(new SelectedPart(fiber, ForgeDirection.UNKNOWN), hit));
        assertFalse(QuantumNodeWrench.matchesSelection(new SelectedPart(fiber, ForgeDirection.WEST), hit));
        PartQuartzFiber other = new PartQuartzFiber(new ItemStack(new Item()));
        assertFalse(QuantumNodeWrench.matchesSelection(new SelectedPart(other, ForgeDirection.EAST), hit));
        assertFalse(QuantumNodeWrench.matchesSelection(hit, new SelectedPart()));
    }

    private static IGridNode installGrid(AENetworkProxy proxy, appeng.api.networking.IGridHost machine, IGrid grid)
        throws Exception {
        IGridNode node = node(machine, grid);
        field(AENetworkProxy.class, "node").set(proxy, node);
        return node;
    }

    private static IGridNode node(appeng.api.networking.IGridHost machine, IGrid grid) {
        return (IGridNode) Proxy.newProxyInstance(
            IGridNode.class.getClassLoader(),
            new Class<?>[] { IGridNode.class },
            (proxy, method, args) -> switch (method.getName()) {
            case "getGrid" -> grid;
            case "getMachine" -> machine;
            default -> throw new AssertionError(method);
            });
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static final class FiberContainer extends CableBusContainer {

        FiberContainer(PartQuartzFiber fiber) {
            super(null);
            setSide(ForgeDirection.EAST, fiber);
            fiber.setPartHostInfo(ForgeDirection.EAST, this, null);
        }
    }

    private static final class EnergyFixture {

        private double available;
        private final IEnergyGrid energy;
        private final IGrid grid;

        EnergyFixture(double available) {
            this.available = available;
            energy = (IEnergyGrid) Proxy.newProxyInstance(
                IEnergyGrid.class.getClassLoader(),
                new Class<?>[] { IEnergyGrid.class },
                (proxy, method, args) -> switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "extractAEPower" -> {
                assertEquals(3, args.length);
                assertTrue(args[2] instanceof Set);
                double taken = Math.min((Double) args[0], this.available);
                if (args[1] == Actionable.MODULATE) this.available -= taken;
                yield taken;
                }
                default -> throw new AssertionError(method);
                });
            grid = (IGrid) Proxy.newProxyInstance(
                IGrid.class.getClassLoader(),
                new Class<?>[] { IGrid.class },
                (proxy, method, args) -> {
                    assertEquals("getCache", method.getName());
                    assertEquals(IEnergyGrid.class, args[0]);
                    return energy;
                });
        }
    }
}
