// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.miaokatze.gtswn.client.ResonanceRenderer;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.common.render.IMTERenderer;

/** The GT controller owns the TESR. No extra world tile, scans or per-tick animation packets. */
interface ResonanceProjector extends IMTERenderer {

    ExtendedFacing getExtendedFacing();

    byte getUpdateData();

    // The controller occupies [12,1,25] in the south-facing model. Its 24-block field is centred at [13,20,13].
    static double offset(int a, int c) {
        return .5 + .5 * a + 12.5 * c;
    }

    @Override
    @SideOnly(Side.CLIENT)
    default void renderTESR(double x, double y, double z, float partialTicks) {
        int data = getUpdateData();
        if (data <= 0) return;
        ForgeDirection a = getExtendedFacing().getRelativeLeftInWorld();
        ForgeDirection c = getExtendedFacing().getRelativeBackInWorld();
        ResonanceRenderer.draw(
            x + offset(a.offsetX, c.offsetX),
            y + 19,
            z + offset(a.offsetZ, c.offsetZ),
            partialTicks,
            Math.min(100, data - 1) / 100.0);
    }

    @Override
    default AxisAlignedBB getRenderBoundingBox(int x, int y, int z) {
        if (getUpdateData() <= 0) return IMTERenderer.super.getRenderBoundingBox(x, y, z);
        ForgeDirection a = getExtendedFacing().getRelativeLeftInWorld();
        ForgeDirection c = getExtendedFacing().getRelativeBackInWorld();
        double cx = x + offset(a.offsetX, c.offsetX), cz = z + offset(a.offsetZ, c.offsetZ);
        return AxisAlignedBB.getBoundingBox(cx - 14, y, cz - 14, cx + 14, y + 33, cz + 14);
    }

    @Override
    default double getMaxRenderDistanceSquared() {
        return 128 * 128;
    }
}
