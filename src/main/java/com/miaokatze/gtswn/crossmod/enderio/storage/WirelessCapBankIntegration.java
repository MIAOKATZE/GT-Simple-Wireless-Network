// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.enderio.storage;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraftforge.client.MinecraftForgeClient;

import cpw.mods.fml.common.registry.GameRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import crazypants.enderio.machine.capbank.render.CapBankRenderer;

public final class WirelessCapBankIntegration {

    static final String REGISTRY_NAME = "wireless_link_capacitor_bank";
    private static WirelessCapBankBlock block;

    private WirelessCapBankIntegration() {}

    public static Block register() {
        block = new WirelessCapBankBlock();
        GameRegistry.registerBlock(block, WirelessCapBankItem.class, REGISTRY_NAME);
        GameRegistry.registerTileEntity(WirelessCapBankTile.class, "gtswn." + REGISTRY_NAME);
        return block;
    }

    @SideOnly(Side.CLIENT)
    public static void registerClient() {
        MinecraftForgeClient.registerItemRenderer(Item.getItemFromBlock(block), new CapBankRenderer());
    }
}
