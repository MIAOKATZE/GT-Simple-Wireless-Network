// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import static org.junit.Assert.*;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.implementations.parts.IPartCable;
import appeng.api.parts.IPart;
import appeng.tile.networking.TileCableBus;

public class QuantumBusTargetTest {

    private static class Bus extends TileCableBus {

        boolean center;
        ForgeDirection attachment;
        IPart part = (IPart) Proxy.newProxyInstance(
            IPart.class.getClassLoader(),
            new Class<?>[] { IPartCable.class },
            (proxy, method, args) -> null);

        @Override
        public IPart getPart(ForgeDirection side) {
            return (side == ForgeDirection.UNKNOWN ? center : side == attachment) ? part : null;
        }

    }

    private static IBlockAccess world(Map<String, TileEntity> tiles) {
        return (IBlockAccess) Proxy.newProxyInstance(
            IBlockAccess.class.getClassLoader(),
            new Class<?>[] { IBlockAccess.class },
            (proxy, method, args) -> {
                if (method.getName()
                    .equals("getTileEntity")) return tiles.get(args[0] + "," + args[1] + "," + args[2]);
                throw new AssertionError("Unexpected world query: " + method.getName());
            });
    }

    @Test
    public void clickedBareHostHasPriorityWithoutAnySelectedPartRequirement() {
        Map<String, TileEntity> tiles = new HashMap<>();
        Bus clicked = new Bus();
        Bus adjacent = new Bus();
        tiles.put("4,5,6", clicked);
        tiles.put("5,5,6", adjacent);
        QuantumBusTarget target = QuantumBusTarget.resolve(world(tiles), 4, 5, 6, ForgeDirection.EAST.ordinal());
        assertSame(clicked, target.bus);
        assertEquals(4, target.x);
        assertEquals(5, target.y);
        assertEquals(6, target.z);
    }

    @Test
    public void supportingBlockFindsBareHostOnEachClickedFace() {
        for (ForgeDirection face : ForgeDirection.VALID_DIRECTIONS) {
            Map<String, TileEntity> tiles = new HashMap<>();
            Bus adjacent = new Bus();
            tiles.put(face.offsetX + "," + face.offsetY + "," + face.offsetZ, adjacent);
            QuantumBusTarget target = QuantumBusTarget.resolve(world(tiles), 0, 0, 0, face.ordinal());
            assertSame(adjacent, target.bus);
            assertEquals(face.offsetX, target.x);
            assertEquals(face.offsetY, target.y);
            assertEquals(face.offsetZ, target.z);
        }
    }

    @Test
    public void cableOnlySupportsPlacementThroughTheClickedFreeFace() {
        for (ForgeDirection face : ForgeDirection.VALID_DIRECTIONS) {
            Map<String, TileEntity> tiles = new HashMap<>();
            Bus cable = new Bus();
            cable.center = true;
            Bus adjacent = new Bus();
            tiles.put("0,0,0", cable);
            tiles.put(face.offsetX + "," + face.offsetY + "," + face.offsetZ, adjacent);
            for (ForgeDirection attachment : ForgeDirection.VALID_DIRECTIONS) {
                cable.attachment = attachment;
                QuantumBusTarget result = QuantumBusTarget.resolve(world(tiles), 0, 0, 0, face.ordinal());
                if (face == attachment) assertNull(result);
                else assertSame(adjacent, result.bus);
                assertSame(cable.part, cable.getPart(ForgeDirection.UNKNOWN));
                assertSame(cable.part, cable.getPart(attachment));
            }
        }
    }

    @Test
    public void rejectsOccupiedCenterAndInvalidFaces() {
        Map<String, TileEntity> tiles = new HashMap<>();
        Bus bus = new Bus();
        tiles.put("0,0,0", bus);
        bus.center = true;
        assertNull(QuantumBusTarget.resolve(world(tiles), 0, 0, 0, 1));
        for (int invalid : new int[] { -1, 6, 47 }) {
            assertNull(QuantumBusTarget.resolve(world(tiles), 0, 0, 0, invalid));
        }
    }

    @Test
    public void doesNotRedirectAnExistingQuantumNodeToAnAdjacentBus() {
        Map<String, TileEntity> tiles = new HashMap<>();
        tiles.put("0,0,0", new TileEntityNetworkQuantumNode());
        tiles.put("1,0,0", new Bus());
        assertNull(QuantumBusTarget.resolve(world(tiles), 0, 0, 0, ForgeDirection.EAST.ordinal()));
    }
}
