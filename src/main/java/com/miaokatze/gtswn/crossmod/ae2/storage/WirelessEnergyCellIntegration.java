// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import net.minecraft.block.Block;

import appeng.block.networking.BlockEnergyCell;
import appeng.core.CommonHelper;
import appeng.core.features.ActivityState;
import appeng.core.features.BlockStackSrc;
import appeng.tile.AEBaseTile;
import cpw.mods.fml.common.registry.GameRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public final class WirelessEnergyCellIntegration {

    private static final String NAME = "wireless_link_energy_cell";
    private static final String DENSE_NAME = "wireless_link_dense_energy_cell";
    private static WirelessEnergyCellBlock block;
    private static WirelessDenseEnergyCellBlock denseBlock;

    private WirelessEnergyCellIntegration() {}

    public static Block register() {
        block = new WirelessEnergyCellBlock();
        register(block, WirelessEnergyCellTile.class, NAME);
        return block;
    }

    public static Block registerDense() {
        WirelessDenseEnergyCellBlock dense = new WirelessDenseEnergyCellBlock();
        if (!dense.handler()
            .isFeatureAvailable()) return null;
        register(dense, WirelessDenseEnergyCellTile.class, DENSE_NAME);
        denseBlock = dense;
        return dense;
    }

    private static void register(BlockEnergyCell cell, Class<? extends AEBaseTile> tileType, String name) {
        // AE's feature constructor already created the chargeable ItemBlock, including its inventory renderer.
        GameRegistry.registerBlock(cell, null, name);
        GameRegistry.registerItem(
            cell.handler()
                .getDefinition()
                .maybeItem()
                .get(),
            name);
        GameRegistry.registerTileEntity(tileType, "gtswn." + name);
        AEBaseTile.registerTileItem(tileType, new BlockStackSrc(cell, 0, ActivityState.Enabled));
    }

    @SideOnly(Side.CLIENT)
    public static void registerClient() {
        CommonHelper.proxy.bindTileEntitySpecialRenderer(WirelessEnergyCellTile.class, block);
        if (denseBlock != null)
            CommonHelper.proxy.bindTileEntitySpecialRenderer(WirelessDenseEnergyCellTile.class, denseBlock);
    }
}
