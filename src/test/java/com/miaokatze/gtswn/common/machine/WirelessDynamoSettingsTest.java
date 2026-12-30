// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.machine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import gregtech.api.enums.VoltageIndex;

public class WirelessDynamoSettingsTest {

    @Test
    public void acceptsOnlyAValidPairIncludingBothEndpoints() {
        assertTrue(WirelessDynamoSettings.accepts(VoltageIndex.ULV, 1));
        assertTrue(WirelessDynamoSettings.accepts(VoltageIndex.MAX, Integer.MAX_VALUE));
        assertFalse(WirelessDynamoSettings.accepts(-1, 1));
        assertFalse(WirelessDynamoSettings.accepts(VoltageIndex.MAX + 1, 1));
        assertFalse(WirelessDynamoSettings.accepts(VoltageIndex.LV, 0));
        assertFalse(WirelessDynamoSettings.accepts(VoltageIndex.LV, -1));
    }

    @Test
    public void existingAmperageOnlySavesKeepTheirCurrentAtMaxVoltage() {
        NBTTagCompound tag = new NBTTagCompound();
        assertEquals(new WirelessDynamoSettings(VoltageIndex.MAX, Integer.MAX_VALUE), WirelessDynamoSettings.read(tag));
        tag.setInteger("gtswnWorkingAmperage", 37);
        WirelessDynamoSettings migrated = new WirelessDynamoSettings(VoltageIndex.MAX, 37);
        assertEquals(migrated, WirelessDynamoSettings.read(tag));
        tag.setInteger("gtswnWorkingVoltageTier", VoltageIndex.MAX + 1);
        assertEquals(migrated, WirelessDynamoSettings.read(tag));
        tag.setString("gtswnWorkingVoltageTier", "0");
        assertEquals(migrated, WirelessDynamoSettings.read(tag));
        tag.setInteger("gtswnWorkingAmperage", -3);
        assertEquals(
            1,
            WirelessDynamoSettings.read(tag)
                .amperage());
    }

    @Test
    public void worldAndDropRoundTripUlvAndPreserveUnrelatedNbt() {
        NBTTagCompound world = new NBTTagCompound();
        world.setLong("mStoredEnergy", 12345);
        NBTTagCompound drop = new NBTTagCompound();
        drop.setString("customLabel", "hatch");
        WirelessDynamoSettings selected = new WirelessDynamoSettings(VoltageIndex.ULV, 2);
        selected.write(world, false);
        assertTrue(world.hasKey("gtswnWorkingVoltageTier", 3));
        assertEquals(0, world.getInteger("gtswnWorkingVoltageTier"));
        assertEquals(12345L, world.getLong("mStoredEnergy"));
        WirelessDynamoSettings.read(world)
            .write(drop, true);
        assertEquals(selected, WirelessDynamoSettings.read(drop));
        assertEquals("hatch", drop.getString("customLabel"));

        WirelessDynamoSettings defaults = new WirelessDynamoSettings(VoltageIndex.MAX, Integer.MAX_VALUE);
        defaults.write(drop, true);
        assertFalse(drop.hasKey("gtswnWorkingVoltageTier"));
        assertFalse(drop.hasKey("gtswnWorkingAmperage"));
        assertEquals(defaults, WirelessDynamoSettings.read(drop));
    }
}
