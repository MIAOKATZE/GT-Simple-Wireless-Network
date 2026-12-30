// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.implementations.parts.IPartCable;
import appeng.api.parts.BusSupport;
import appeng.api.parts.IPart;
import appeng.tile.networking.TileCableBus;
import appeng.tile.networking.TileController;

/** Shared placement order for the terminal, its preview and network requests. */
public final class QuantumBusTarget {

    public final int x;
    public final int y;
    public final int z;
    public final TileCableBus bus;

    private QuantumBusTarget(int x, int y, int z, TileCableBus bus) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.bus = bus;
    }

    public static QuantumBusTarget resolve(IBlockAccess world, int x, int y, int z, int side) {
        return resolve(world, x, y, z, side, false);
    }

    public static QuantumBusTarget resolvePlacement(World world, int x, int y, int z, int side) {
        return resolve(world, x, y, z, side, true);
    }

    private static QuantumBusTarget resolve(IBlockAccess world, int x, int y, int z, int side, boolean allowNewHost) {
        if (side < 0 || side >= ForgeDirection.VALID_DIRECTIONS.length) {
            return null;
        }
        if (world instanceof World actualWorld && !actualWorld.blockExists(x, y, z)) return null;
        TileEntity clicked = world.getTileEntity(x, y, z);
        // A repeat click on an installed core must not redirect to another host with a free center.
        if (clicked instanceof TileController || QuantumNodePart.find(clicked) != null) {
            return null;
        }
        QuantumBusTarget target = at(clicked, x, y, z);
        if (target != null) {
            return target;
        }
        ForgeDirection face = ForgeDirection.getOrientation(side);
        // An ordinary cable can support a neighboring node only through a free face.
        if (clicked instanceof TileCableBus bus
            && (bus.isInvalid() || !(bus.getPart(ForgeDirection.UNKNOWN) instanceof IPartCable)
                || bus.getPart(face) != null
                || bus.getFacadeContainer()
                    .getFacade(face) != null
                || bus.isBlocked(face)))
            return null;
        int nx = x + face.offsetX;
        int ny = y + face.offsetY;
        int nz = z + face.offsetZ;
        if (world instanceof World actualWorld && !actualWorld.blockExists(nx, ny, nz)) return null;
        TileEntity adjacent = world.getTileEntity(nx, ny, nz);
        target = at(adjacent, nx, ny, nz);
        if (target != null) return target;
        return allowNewHost && adjacent == null
            && world.getBlock(nx, ny, nz)
                .isReplaceable(world, nx, ny, nz) ? new QuantumBusTarget(nx, ny, nz, null) : null;
    }

    private static QuantumBusTarget at(TileEntity tile, int x, int y, int z) {
        if (!(tile instanceof TileCableBus bus) || bus.isInvalid() || bus.getPart(ForgeDirection.UNKNOWN) != null) {
            return null;
        }
        return new QuantumBusTarget(x, y, z, bus);
    }

    public boolean canEdit(EntityPlayer player, int side, ItemStack held) {
        return player.worldObj.canMineBlock(player, x, y, z) && player.canPlayerEdit(x, y, z, side, held);
    }

    public boolean supportsCenter() {
        if (bus == null) return true;
        // Check the same support level as PartCable without allocating a part for every preview frame.
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            IPart part = bus.getPart(direction);
            if (part != null && !part.canBePlacedOn(BusSupport.CABLE)) return false;
        }
        return true;
    }
}
