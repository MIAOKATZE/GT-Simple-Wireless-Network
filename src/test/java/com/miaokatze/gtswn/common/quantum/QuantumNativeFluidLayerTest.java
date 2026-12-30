// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;

import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTank;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;

import org.junit.Test;

import com.miaokatze.gtswn.test.FluidRegistryTestBootstrap;

import appeng.api.parts.IPart;
import appeng.parts.CableBusContainer;
import appeng.parts.layers.LayerIFluidHandler;
import appeng.tile.networking.TileCableBus;

public class QuantumNativeFluidLayerTest {

    private static final ForgeDirection FACE = ForgeDirection.EAST;

    private final FluidTank tank = new FluidTank(1000);
    private final FixtureBus bus = new FixtureBus();

    // In Forge, AE combines the layer with the tile at startup. Supply only that lookup here.
    private final IFluidHandler layer = new LayerIFluidHandler() {

        @Override
        public IPart getPart(ForgeDirection side) {
            return bus.getPart(side);
        }
    };

    @Test
    public void mountedFaceDelegatesFillAndBothDrainOverloadsWithoutMutatingOnSimulation() {
        FluidStack water = FluidRegistryTestBootstrap.water(700);
        bus.parts.mount(fluidPart());

        assertTrue(layer.canFill(FACE, water.getFluid()));
        assertEquals(1000, layer.getTankInfo(FACE)[0].capacity);
        assertEquals(700, layer.fill(FACE, water, false));
        assertEquals(0, tank.getFluidAmount());
        assertEquals(700, layer.fill(FACE, water, true));
        assertEquals(700, layer.getTankInfo(FACE)[0].fluid.amount);
        assertTrue(layer.canDrain(FACE, water.getFluid()));

        FluidStack request = FluidRegistryTestBootstrap.water(400);
        assertEquals(400, layer.drain(FACE, request, false).amount);
        assertEquals(700, tank.getFluidAmount());
        assertEquals(400, layer.drain(FACE, request, true).amount);
        assertEquals(300, tank.getFluidAmount());
        assertEquals(300, layer.drain(FACE, 600, false).amount);
        assertEquals(300, tank.getFluidAmount());
        assertEquals(300, layer.drain(FACE, 600, true).amount);
        assertEquals(0, tank.getFluidAmount());
    }

    @Test
    public void oppositeFaceAndRemovedPartDoNotExposeTheTank() {
        FluidStack water = FluidRegistryTestBootstrap.water(700);
        tank.fill(water, true);

        assertClosed(FACE, water);
        bus.parts.mount(fluidPart());
        assertClosed(FACE.getOpposite(), water);
        bus.parts.mount(null);
        assertClosed(FACE, water);
    }

    private void assertClosed(ForgeDirection side, FluidStack water) {
        assertFalse(layer.canFill(side, water.getFluid()));
        assertFalse(layer.canDrain(side, water.getFluid()));
        assertEquals(0, layer.getTankInfo(side).length);
        assertEquals(0, layer.fill(side, water, true));
        assertNull(layer.drain(side, water, true));
        assertNull(layer.drain(side, water.amount, true));
        assertEquals(water.amount, tank.getFluidAmount());
    }

    private IPart fluidPart() {
        return (IPart) Proxy.newProxyInstance(
            IPart.class.getClassLoader(),
            new Class<?>[] { IPart.class, IFluidHandler.class },
            (proxy, method, args) -> {
                assertEquals(FACE, args[0]);
                return switch (method.getName()) {
                    case "canFill" -> tank.getFluidAmount() < tank.getCapacity();
                    case "canDrain" -> tank.getFluidAmount() > 0;
                    case "getTankInfo" -> new FluidTankInfo[] { tank.getInfo() };
                    case "fill" -> tank.fill((FluidStack) args[1], (boolean) args[2]);
                    case "drain" -> {
                        if (args[1] instanceof FluidStack request) {
                            yield request.isFluidEqual(tank.getFluid()) ? tank.drain(request.amount, (boolean) args[2])
                                : null;
                        }
                        yield tank.drain((int) args[1], (boolean) args[2]);
                    }
                    default -> throw new AssertionError(method);
                };
            });
    }

    private static final class FixtureBus extends TileCableBus {

        private final FixtureParts parts = new FixtureParts(this);

        @Override
        public CableBusContainer getCableBus() {
            return parts;
        }
    }

    private static final class FixtureParts extends CableBusContainer {

        FixtureParts(TileCableBus bus) {
            super(bus);
        }

        void mount(IPart part) {
            setSide(FACE, part);
        }
    }
}
