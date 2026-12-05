// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.testworld;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import com.miaokatze.gtswn.common.storage.WirelessStorageStatus;
import com.miaokatze.gtswn.config.Config;

import appeng.api.AEApi;
import appeng.api.config.PowerUnits;
import appeng.api.implementations.items.IAEItemPowerStorage;
import cofh.api.energy.IEnergyContainerItem;
import cpw.mods.fml.common.registry.GameRegistry;
import crazypants.enderio.machine.capbank.BlockItemCapBank;
import gregtech.api.GregTechAPI;
import gregtech.common.misc.WirelessNetworkManager;

final class WirelessStorageFixtures {

    static final int[] TYPES = { 0, 2, 3, 1 };
    static final int Y = TestWorldFixtures.Y;

    private WirelessStorageFixtures() {}

    static ItemStack wireless(int type) {
        String name = type == 0 ? "wireless_link_energy_cell"
            : type == 1 ? "wireless_link_dense_energy_cell" : "wireless_link_capacitor_bank";
        return new ItemStack(GameRegistry.findBlock("gtswn", name), 1, type < 2 ? 0 : type);
    }

    static ItemStack original(int type, int energy) {
        if (type >= 2) return BlockItemCapBank.createItemStackWithPower(type, energy);
        var blocks = AEApi.instance()
            .definitions()
            .blocks();
        ItemStack stack = (type == 0 ? blocks.energyCell() : blocks.energyCellDense()).maybeStack(1)
            .get();
        if (energy != 0) ((IAEItemPowerStorage) stack.getItem()).injectAEPower(stack, energy);
        return stack;
    }

    static double itemEnergy(ItemStack item) {
        if (item.getItem() instanceof IAEItemPowerStorage ae) return ae.getAECurrentPower(item);
        return ((IEnergyContainerItem) item.getItem()).getEnergyStored(item);
    }

    static TileEntity place(TestContext ctx, int x, int y, int z, ItemStack stack, EntityPlayer player) {
        return TestWorldFixtures.aeOwnedBlock(ctx.world(), x, y, z, stack, player);
    }

    static long energy(TileEntity tile) {
        return ((WirelessStorageStatus) tile).wirelessStored()
            .longValue();
    }

    static long capacity(TileEntity tile) {
        return ((WirelessStorageStatus) tile).wirelessCapacity()
            .longValue();
    }

    static BigInteger cost(int type, long missing) {
        double ratio = type < 2 ? PowerUnits.EU.convertTo(PowerUnits.AE, 1) : GregTechAPI.mEUtoRF / 100d;
        return BigDecimal.valueOf(missing)
            .multiply(BigDecimal.ONE.add(new BigDecimal(Float.toString(Config.secondaryDownlinkLossEU))))
            .divide(BigDecimal.valueOf(ratio), 0, RoundingMode.CEILING)
            .toBigIntegerExact();
    }

    static BigInteger balance(UUID owner) {
        return WirelessNetworkManager.getUserEU(owner);
    }

    static void fund(UUID owner, BigInteger value) {
        WirelessNetworkManager.setUserEU(owner, value);
    }
}
