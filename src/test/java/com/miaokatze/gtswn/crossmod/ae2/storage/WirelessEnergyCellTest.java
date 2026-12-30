// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.miaokatze.gtswn.common.storage.WirelessStorageKind;

import appeng.api.config.AccessRestriction;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.tile.networking.TileDenseEnergyCell;
import appeng.tile.networking.TileEnergyCell;
import appeng.util.SettingsFrom;

public class WirelessEnergyCellTest {

    @Test
    public void nativeWorldReadRestoresThePayerButWrenchItemOnlyCarriesPaidPowerAndDeadline() {
        WirelessEnergyCellTile cell = new WirelessEnergyCellTile();
        NBTTagCompound saved = new NBTTagCompound();
        saved.setDouble("internalCurrentPower", 199.25);
        saved.setLong("gtswnWirelessOwnerMost", 23);
        saved.setLong("gtswnWirelessOwnerLeast", 41);
        saved.setLong("gtswnWirelessNextRefill", 3978);
        cell.readFromNBT(saved);

        NBTTagCompound world = new NBTTagCompound();
        cell.writeWirelessState(world);
        assertEquals(23, world.getLong("gtswnWirelessOwnerMost"));
        assertEquals(41, world.getLong("gtswnWirelessOwnerLeast"));
        NBTTagCompound portable = cell.downloadSettings(SettingsFrom.DISMANTLE_ITEM);
        assertEquals(199.25, portable.getDouble("internalCurrentPower"), 0);
        assertEquals(cell.getAEMaxPower(), portable.getDouble("internalMaxPower"), 0);
        assertEquals(3978, portable.getLong("gtswnWirelessNextRefill"));
        assertFalse(portable.hasKey("gtswnWirelessOwnerMost"));
        assertFalse(portable.hasKey("gtswnWirelessOwnerLeast"));
    }

    @Test
    public void chargeIsBoundedOnRestoreAndAnInstalledCellCannotReapplyAnItem() {
        WirelessEnergyCellTile cell = new WirelessEnergyCellTile();
        NBTTagCompound data = new NBTTagCompound();
        data.setDouble("internalCurrentPower", Double.MAX_VALUE);
        cell.readFromNBT(data);
        assertEquals(cell.getAEMaxPower(), cell.getAECurrentPower(), 0);
        data.setDouble("internalCurrentPower", 10);
        cell.uploadSettings(SettingsFrom.DISMANTLE_ITEM, data);
        assertEquals(cell.getAEMaxPower(), cell.getAECurrentPower(), 0);
        data.setDouble("internalCurrentPower", Double.NaN);
        cell.readFromNBT(data);
        assertEquals(0, cell.getAECurrentPower(), 0);
        assertEquals(AccessRestriction.READ, cell.getPowerFlow());
    }

    @Test
    public void paidPermitAdmitsExactlyOneMatchingRealInjectionBeforeAnyReentrantCall() throws Exception {
        for (WirelessEnergyCell cell : new WirelessEnergyCell[] { new WirelessEnergyCellTile(),
            new WirelessDenseEnergyCellTile() }) {
            assertFalse(cell.consumeWirelessDeposit(200, Actionable.MODULATE));
            Field permit = WirelessEnergyCellState.class.getDeclaredField("permittedDeposit");
            permit.setAccessible(true);
            permit.setDouble(cell.wirelessState(), 200);
            assertFalse(cell.consumeWirelessDeposit(200, Actionable.SIMULATE));
            assertFalse(cell.consumeWirelessDeposit(201, Actionable.MODULATE));
            assertTrue(cell.consumeWirelessDeposit(200, Actionable.MODULATE));
            assertFalse(cell.consumeWirelessDeposit(200, Actionable.MODULATE));
        }
    }

    @Test
    public void denseAndStandardCellsRetainTheirNativeLimitsInWorldAndDismantledNbt() {
        double previous = PowerMultiplier.CONFIG.multiplier;
        try {
            PowerMultiplier.CONFIG.multiplier = 10; // 2.9.2-SH UsageMultiplier
            WirelessEnergyCellTile standard = new WirelessEnergyCellTile();
            WirelessDenseEnergyCellTile dense = new WirelessDenseEnergyCellTile();
            assertEquals(WirelessStorageKind.ENERGY_CELL, standard.wirelessKind());
            assertEquals(WirelessStorageKind.DENSE_ENERGY_CELL, dense.wirelessKind());
            assertEquals(new TileEnergyCell().getAEMaxPower(), standard.getAEMaxPower(), 0);
            assertEquals(new TileDenseEnergyCell().getAEMaxPower(), dense.getAEMaxPower(), 0);
            assertEquals(
                2_000_000,
                standard.wirelessCapacity()
                    .doubleValue(),
                0);
            assertEquals(
                16_000_000,
                dense.wirelessCapacity()
                    .doubleValue(),
                0);

            NBTTagCompound saved = new NBTTagCompound();
            saved.setDouble("internalCurrentPower", 15_999_999.5);
            dense.readFromNBT(saved);
            NBTTagCompound drop = dense.downloadSettings(SettingsFrom.DISMANTLE_ITEM);
            assertEquals(15_999_999.5, drop.getDouble("internalCurrentPower"), 0);
            assertEquals(16_000_000, drop.getDouble("internalMaxPower"), 0);
            standard.readFromNBT(drop);
            assertEquals(2_000_000, standard.getAECurrentPower(), 0);
            assertEquals(15_999_999.5, dense.getAECurrentPower(), 0);

            saved.setDouble("internalCurrentPower", 30_000_000);
            dense.readFromNBT(saved);
            assertEquals(16_000_000, dense.getAECurrentPower(), 0);
            assertEquals(AccessRestriction.READ, dense.getPowerFlow());
        } finally {
            PowerMultiplier.CONFIG.multiplier = previous;
        }
    }
}
