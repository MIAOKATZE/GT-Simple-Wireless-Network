// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;

import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.register.BlockRegistrar;

import appeng.block.AEBaseTileBlock;
import appeng.block.networking.BlockCableBus;
import appeng.tile.networking.TileCableBus;

/** Apply the legacy quantum block's resistance only to a cable bus with its quantum center installed. */
@Mixin(value = BlockCableBus.class, remap = false)
public abstract class QuantumCableBusResistanceMixin extends AEBaseTileBlock {

    protected QuantumCableBusResistanceMixin(Material material) {
        super(material);
    }

    @Override
    public float getExplosionResistance(Entity entity, World world, int x, int y, int z, double explosionX,
        double explosionY, double explosionZ) {
        TileEntity tile = world.getTileEntity(x, y, z);
        Block legacy = BlockRegistrar.networkQuantumNode;
        if (legacy != null && tile instanceof TileCableBus && QuantumNodePart.centerOf(tile) != null)
            return legacy.getExplosionResistance(entity, world, x, y, z, explosionX, explosionY, explosionZ);
        return super.getExplosionResistance(entity, world, x, y, z, explosionX, explosionY, explosionZ);
    }
}
