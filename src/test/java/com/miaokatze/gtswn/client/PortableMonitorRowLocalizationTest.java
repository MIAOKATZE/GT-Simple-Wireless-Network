// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.miaokatze.gtswn.network.PacketSyncPortableMonitor;

public class PortableMonitorRowLocalizationTest {

    @Test
    void displayNameReturnsEmptyForNullRow() {
        assertEquals("", PortableMonitorClientCache.displayName(null));
    }

    @Test
    void displayNameFallsBackToRowNameWhenIconIsNull() {
        PacketSyncPortableMonitor.Row row = new PacketSyncPortableMonitor.Row();
        row.kind = 1;
        row.key = "item:minecraft:iron_ingot:0";
        row.name = "Iron Ingot";
        row.icon = null;

        assertEquals("Iron Ingot", PortableMonitorClientCache.displayName(row));
    }

    @Test
    void displayNameFallsBackToRowKeyWhenNameIsEmptyOrNull() {
        PacketSyncPortableMonitor.Row emptyName = new PacketSyncPortableMonitor.Row();
        emptyName.kind = 2;
        emptyName.key = "fluid:water";
        emptyName.name = "";
        assertEquals("fluid:water", PortableMonitorClientCache.displayName(emptyName));

        PacketSyncPortableMonitor.Row nullName = new PacketSyncPortableMonitor.Row();
        nullName.kind = 1;
        nullName.key = "item:minecraft:stone:0";
        nullName.name = null;
        assertEquals("item:minecraft:stone:0", PortableMonitorClientCache.displayName(nullName));

        PacketSyncPortableMonitor.Row allMissing = new PacketSyncPortableMonitor.Row();
        allMissing.name = "";
        allMissing.key = null;
        assertEquals("", PortableMonitorClientCache.displayName(allMissing));
    }

    @Test
    void resolveDisplayNamePrioritizesItemOverFluidAndFallback() {
        assertEquals(
            "铁锭",
            PortableMonitorClientCache.resolveDisplayName(
                () -> "铁锭",
                () -> "熔融铁",
                "Iron Ingot",
                "item:minecraft:iron_ingot:0"));
    }

    @Test
    void resolveDisplayNameUsesFluidWhenItemAbsentEmptyOrThrows() {
        assertEquals(
            "熔融铁",
            PortableMonitorClientCache.resolveDisplayName(
                null,
                () -> "熔融铁",
                "Molten Iron",
                "fluid:molten.iron"));

        assertEquals(
            "熔融铁",
            PortableMonitorClientCache.resolveDisplayName(
                () -> "",
                () -> "熔融铁",
                "Molten Iron",
                "fluid:molten.iron"));

        assertEquals(
            "熔融铁",
            PortableMonitorClientCache.resolveDisplayName(
                () -> {
                    throw new IllegalStateException("uninitialized item");
                },
                () -> "熔融铁",
                "Molten Iron",
                "fluid:molten.iron"));
    }

    @Test
    void resolveDisplayNameFallsBackToNameThenKeyWhenIconResolversFail() {
        assertEquals(
            "Server Fallback Name",
            PortableMonitorClientCache.resolveDisplayName(
                () -> {
                    throw new RuntimeException("item fail");
                },
                () -> {
                    throw new RuntimeException("fluid fail");
                },
                "Server Fallback Name",
                "item:gt:dust:1"));

        assertEquals(
            "item:gt:dust:1",
            PortableMonitorClientCache.resolveDisplayName(() -> null, () -> "", "", "item:gt:dust:1"));

        assertEquals("", PortableMonitorClientCache.resolveDisplayName(null, null, null, null));
    }

    @Test
    void rowFormattersUseDisplayNameFallbackWithoutIcon() {
        PacketSyncPortableMonitor.Row row = new PacketSyncPortableMonitor.Row();
        row.kind = 1;
        row.key = "item:minecraft:diamond:0";
        row.name = "";
        row.amount = "42";
        row.rate = 0;

        String viewer = PortableMonitorClientCache.viewerRowText(row, 0);
        String pinned = PortableMonitorClientCache.pinnedStockText(row, 0, true, false, false);
        assertTrue(viewer.startsWith("\u00a7bitem:minecraft:diamond:0: "));
        assertTrue(pinned.startsWith("\u00a7bitem:minecraft:diamond:0: "));
    }
}
