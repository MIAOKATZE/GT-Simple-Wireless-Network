// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.engineering;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.miaokatze.gtswn.network.PacketSyncDeviceTerminalData.Entry;

public class FactoryTextSearchTest {

    @Test
    public void literalDeviceNameComposesWithExistingCoordinatesAndSourceTerms() {
        Entry entry = new Entry("0:12:64:-7", "大型搅拌机", (byte) 1, (byte) 0, 0, 0, 0, 0, 0, 12, 64, -7, "", "");
        FactoryTextSearch search = new FactoryTextSearch();
        for (String value : new String[] { "搅拌机 12/64/-7 chest", "搅拌机 running", "搅拌机 chest" }) {
            search.value = value;
            assertTrue(value, search.matchesDevice(entry, "Chest terminal", true));
        }
        search.value = "jbj 12/64/-8";
        assertFalse(search.matchesDevice(entry, "Chest terminal", true));
        search.value = "jbj";
        assertFalse(search.matchesDevice(entry, "Chest terminal", true));
    }

    @Test
    public void termsCanCombineCaseInsensitiveNameCoordinatesAndSource() {
        FactoryTextSearch search = new FactoryTextSearch();
        search.value = "TURBINE 12, 64, -7 north";
        assertTrue(search.matches("Large Turbine DIM 0 12/64/-7 North terminal"));
        assertFalse(search.matches("Large Turbine DIM 0 12/64/-8 North terminal"));
        search.value = "  ";
        assertTrue(search.matches(null));
    }

    @Test
    public void machineSearchKeepsIdentityAndStateButIgnoresRetiredRecipeText() {
        Entry entry = new Entry(
            "0:12:64:-7",
            "Large Turbine",
            (byte) 1,
            (byte) 0,
            0,
            128,
            0,
            128,
            0,
            12,
            64,
            -7,
            "Steam",
            "Water",
            1,
            (byte) 0,
            (byte) 0,
            "North generator",
            (byte) 15,
            false,
            (byte) 2);
        FactoryTextSearch search = new FactoryTextSearch();
        search.value = "north running chest";
        assertTrue(search.matchesDevice(entry, "Chest terminal", true));
        assertFalse(search.matchesDevice(entry, "Chest terminal", false));
        search.value = "water 12/64/-7";
        assertFalse(search.matchesDevice(entry, "Inventory", true));
        search.value = "steam";
        assertFalse(search.matchesDevice(entry, "Inventory", true));
        search.value = "north 12/64/-7";
        assertTrue(search.matchesDevice(entry, "Inventory", true));
    }
}
