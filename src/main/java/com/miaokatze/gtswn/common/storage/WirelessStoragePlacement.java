// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.storage;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/** Commit the native buffer only after Forge accepts the placement and keeps the very same tile. */
public final class WirelessStoragePlacement {

    public interface Item {
    }

    private static final ThreadLocal<WirelessStoragePlacement> ACTIVE = new ThreadLocal<>();

    private final World world;
    private final WirelessStoragePlacement previous;
    private TileEntity tile;
    private Runnable commit;

    private WirelessStoragePlacement(World world) {
        this.world = world;
        previous = ACTIVE.get();
        ACTIVE.set(this);
    }

    public static WirelessStoragePlacement begin(World world) {
        return new WirelessStoragePlacement(world);
    }

    /** Merges two member deadlines without overwriting a valid deadline with an uninitialized (-1) sentinel. */
    public static long mergeNextRefill(long joining, long representative) {
        if (joining < 0L) return representative;
        if (representative < 0L) return joining;
        return Math.min(joining, representative);
    }

    public static void afterNativePlacement(TileEntity tile, Runnable commit) {
        World world = tile.getWorldObj();
        if (world == null || world.isRemote || world.restoringBlockSnapshots) return;
        WirelessStoragePlacement active = ACTIVE.get();
        if (active != null && active.world == world) {
            // Calls made by a PlaceEvent listener are outside the original item's snapshot capture.
            if (world.captureBlockSnapshots && active.tile == null) {
                active.tile = tile;
                active.commit = commit;
            }
        } else if (!world.captureBlockSnapshots && stillPresent(world, tile)) {
            // Direct ItemBlock.placeBlockAt has no enclosing Forge transaction.
            commit.run();
        }
    }

    public void finish(boolean accepted) {
        if (previous == null) ACTIVE.remove();
        else ACTIVE.set(previous);
        if (accepted && tile != null && !world.restoringBlockSnapshots && stillPresent(world, tile)) commit.run();
    }

    private static boolean stillPresent(World world, TileEntity tile) {
        return !tile.isInvalid() && tile.getWorldObj() == world
            && world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
            && world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile;
    }
}
