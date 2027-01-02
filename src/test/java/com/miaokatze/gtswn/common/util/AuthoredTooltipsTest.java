// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import static org.junit.Assert.*;

import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StringTranslate;

import org.junit.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.miaokatze.gtswn.client.DeviceTooltipHandler;
import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.api.enums.MetaTileEntityID;
import com.miaokatze.gtswn.common.items.GTSwnCoverDynamoWireless;
import com.miaokatze.gtswn.common.items.GTSwnCoverEnergyWireless;
import com.miaokatze.gtswn.common.items.WirelessEnergyTap;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.main.CommonProxy;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.miaokatzecore.api.tooltip.TooltipPages;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage;
import com.miaokatze.miaokatzecore.api.tooltip.component.TooltipInput;

import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.common.blocks.ItemMachines;

/** Exercise every authored page through the Core fallback bridge without a client renderer. */
public class AuthoredTooltipsTest {

    @Test
    @SuppressWarnings("unchecked")
    public void bilingualPagesCycleAllTiersAndKeepLiveStateAndForeignPrefix() throws Exception {
        Field instance = StringTranslate.class.getDeclaredField("instance");
        instance.setAccessible(true);
        Field languageList = StringTranslate.class.getDeclaredField("languageList");
        languageList.setAccessible(true);
        Map<String, String> original = new HashMap<>((Map<String, String>) languageList.get(instance.get(null)));
        Item item = new Item().setHasSubtypes(true);
        Method register = Item.itemRegistry.getClass()
            .getDeclaredMethod("addObjectRaw", int.class, String.class, Object.class);
        register.setAccessible(true);
        register.invoke(Item.itemRegistry, 31251, "gtswn_tooltip_test:authored", item);
        Item energy = new GTSwnCoverEnergyWireless(), power = new GTSwnCoverDynamoWireless();
        WirelessEnergyTap tap = new WirelessEnergyTap();
        register.invoke(Item.itemRegistry, 31255, "gtswn_tooltip_test:tap", tap);
        ItemMachines gt = new ItemMachines(null);
        register.invoke(Item.itemRegistry, 31252, "gtswn_tooltip_test:energy", energy);
        register.invoke(Item.itemRegistry, 31253, "gtswn_tooltip_test:power", power);
        register.invoke(Item.itemRegistry, 31254, "gtswn_tooltip_test:gt", gt);
        CommonProxy originalProxy = GTSimpleWirelessNetwork.proxy;
        try {
            GTSimpleWirelessNetwork.proxy = new CommonProxy() {

                @Override
                public WirelessStorageSettings displayedWirelessStorageSettings() {
                    return new WirelessStorageSettings(83, 1, 121, 141, 161, 5, 4, 607);
                }

                @Override
                public LinkLossRates displayedLinkLossRates() {
                    return new LinkLossRates(.175f, .325f, .0625f, 1.75f);
                }
            };
            for (String locale : new String[] { "zh_CN", "en_US" }) {
                Properties messages = new Properties();
                try (InputStreamReader reader = new InputStreamReader(
                    getClass().getResourceAsStream("/assets/gtswn/lang/" + locale + ".lang"),
                    StandardCharsets.UTF_8)) {
                    messages.load(reader);
                }
                Map<String, String> translations = new HashMap<>();
                for (String key : messages.stringPropertyNames()) translations.put(key, messages.getProperty(key));
                StringTranslate.replaceWith(translations);
                JsonObject catalog;
                try (InputStreamReader reader = new InputStreamReader(
                    getClass().getResourceAsStream("/assets/gtswn/tooltip/" + locale + ".json"),
                    StandardCharsets.UTF_8)) {
                    catalog = new JsonParser().parse(reader)
                        .getAsJsonObject();
                }
                assertEquals(
                    25,
                    catalog.getAsJsonArray("items")
                        .size());
                java.util.Set<String> ids = new java.util.HashSet<>();
                int meta = 0;
                for (JsonElement element : catalog.getAsJsonArray("items")) {
                    JsonObject definition = element.getAsJsonObject();
                    String id = definition.get("id")
                        .getAsString();
                    assertTrue(id, ids.add(id));
                    ItemStack stack = new ItemStack(item, 1, meta++);
                    int count = definition.getAsJsonObject("tiers")
                        .has("detail") ? 3 : 2;
                    for (int tier = 0; tier < count; tier++) {
                        String owner = "Owner: " + locale + "_" + tier;
                        List<String> lines = new ArrayList<>(Arrays.asList("Native title", "Other mod: charge 321 EU"));
                        NativeTooltipPage page = AuthoredTooltips
                            .page(stack, id, Arrays.asList(owner, "Binding: dimension -1 / 12, 34, 56"));
                        assertNotNull(id, page);
                        assertTrue(id, page.appendTo(stack, lines));
                        assertEquals("Native title", lines.get(0));
                        assertEquals("Other mod: charge 321 EU", lines.get(1));
                        if (id.endsWith("ENERGY_CELL") || id.endsWith("CAPACITOR_BANK")
                            || id.startsWith("GTswn_Cover_")
                            || id.equals("Wireless_Link_Dynamo_Hatch")) {
                            assertHintBelowLoss(id, lines);
                            assertWirelessDevice(id, lines, page.tier() == NativeTooltipPage.Tier.QUICK, locale);
                        } else {
                            assertEquals(id, DeviceTooltip.addedByLine(), lines.get(lines.size() - 1));
                            if (id.startsWith("Wireless_Energy_Tap")) assertTapLoss(id, lines, tap);
                        }
                        if (id.equals("Portable_Wireless_Network_Monitor") || id.equals("Device_Info_Terminal")
                            || id.equals("ME_Network_Quantum_Terminal")) {
                            assertTrue(id + " " + page.tier(), lines.contains(owner));
                            assertTrue(lines.contains("Binding: dimension -1 / 12, 34, 56"));
                            for (String line : lines) assertFalse(line.contains("屏幕 0/16"));
                        }
                        for (String line : lines) {
                            assertFalse(id, line.contains("[right:"));
                            assertFalse(id, line.contains("[left:"));
                            assertFalse(id, line.contains("[key"));
                        }
                        assertTrue(NativeTooltipPage.act(TooltipPages.identity(stack), NativeTooltipPage.Action.TIER));
                    }
                }
                assertTrue(ids.contains("Industrial_Dashboard"));
                assertTrue(ids.contains("Resonance_Array"));
                assertPendingConnection();
                assertForgeTooltip(new ItemStack(energy), "GTswn_Cover_Energy_Wireless", null);
                assertForgeTooltip(new ItemStack(power), "GTswn_Cover_Dynamo_Wireless", null);
                assertForgeHatchTooltip(gt);
            }
        } finally {
            GTSimpleWirelessNetwork.proxy = originalProxy;
            StringTranslate.replaceWith(original);
        }
    }

    private static void assertHintBelowLoss(String id, List<String> lines) {
        TooltipInput hint = TooltipInput.of(LinkLossTooltip.reliefHint());
        assertEquals(
            id,
            1,
            hint.runs()
                .stream()
                .filter(
                    run -> "gregtech:gt.blockmachines".equals(run.itemId)
                        && run.meta == MetaTileEntityID.RESONANCE_ARRAY.ID)
                .count());
        int loss = lines.indexOf(LinkLossTooltip.loss(id));
        assertTrue(id, loss >= 0);
        assertEquals(id, hint.plain(), lines.get(loss + 1));
        assertEquals(id, 1, java.util.Collections.frequency(lines, hint.plain()));
    }

    private static void assertTapLoss(String id, List<String> rich, WirelessEnergyTap tap) {
        List<String> plain = new ArrayList<>();
        boolean output = id.endsWith(":output");
        ItemStack stack = new ItemStack(tap);
        stack.stackTagCompound = new net.minecraft.nbt.NBTTagCompound();
        stack.stackTagCompound.setBoolean("OutputMode", output);
        tap.addInformation(stack, null, plain, false);
        assertHintBelowLoss(id, rich);
        assertHintBelowLoss(id, plain);
        String rate = LinkLossTooltip.loss(id);
        assertTrue(id, rate.contains(output ? "17.5%" : "32.5%"));
        assertEquals(id, 1, java.util.Collections.frequency(plain, rate));
        assertEquals(id, 1, java.util.Collections.frequency(rich, rate));
    }

    private static void assertWirelessDevice(String id, List<String> rich, boolean quick, String locale) {
        int ticks = switch (id) {
            case "ENERGY_CELL" -> 1;
            case "CAPACITOR_BANK" -> 121;
            case "VIBRANT_CAPACITOR_BANK" -> 141;
            case "DENSE_ENERGY_CELL" -> 161;
            case "Wireless_Link_Dynamo_Hatch" -> 83;
            default -> 607;
        };
        String percent = switch (id) {
            case "Wireless_Link_Dynamo_Hatch" -> "6.25%";
            case "GTswn_Cover_Energy_Wireless" -> "32.5%";
            case "GTswn_Cover_Dynamo_Wireless" -> "17.5%";
            default -> "175%";
        };
        String cycle = LinkLossTooltip.cycle(id, quick);
        String unit = locale.equals("zh_CN") || ticks == 1 ? "tick" : "ticks";
        assertTrue(cycle, cycle.contains("§e" + ticks + "§r " + unit));
        if (locale.equals("en_US") && ticks == 1) assertFalse(cycle, cycle.contains("ticks"));
        String rate = LinkLossTooltip.loss(id);
        assertTrue(rate, rate.contains(percent));
        assertTrue(id, rich.contains(cycle));
        assertTrue(
            id,
            rich.stream()
                .anyMatch(line -> line.contains(rate)));
        assertTrue(
            id,
            rich.stream()
                .anyMatch(line -> line.contains("Alt")));
    }

    private static void assertPendingConnection() {
        CommonProxy previous = GTSimpleWirelessNetwork.proxy;
        try {
            GTSimpleWirelessNetwork.proxy = new CommonProxy() {

                @Override
                public WirelessStorageSettings displayedWirelessStorageSettings() {
                    return null;
                }

                @Override
                public LinkLossRates displayedLinkLossRates() {
                    return null;
                }
            };
            for (String id : new String[] { "ENERGY_CELL", "Wireless_Link_Dynamo_Hatch", "GTswn_Cover_Energy_Wireless",
                "GTswn_Cover_Dynamo_Wireless" }) {
                assertTrue(
                    id,
                    LinkLossTooltip.loss(id)
                        .contains("…"));
                assertTrue(
                    id,
                    LinkLossTooltip.cycle(id, false)
                        .contains("…"));
            }
        } finally {
            GTSimpleWirelessNetwork.proxy = previous;
        }
    }

    private static boolean registeredMachine;

    private static void assertForgeHatchTooltip(ItemMachines gt) throws Exception {
        int meta = GregTechAPI.METATILEENTITIES.length - 1;
        ItemStack stack = new ItemStack(gt, 1, meta);
        GTSWNItemList entry = GTSWNItemList.Wireless_Link_Dynamo_Hatch;
        Field registered = GTSWNItemList.class.getDeclaredField("mStack");
        Field unset = GTSWNItemList.class.getDeclaredField("mHasNotBeenSet");
        registered.setAccessible(true);
        unset.setAccessible(true);
        Object oldStack = registered.get(entry);
        boolean oldUnset = unset.getBoolean(entry);
        IMetaTileEntity oldTile = GregTechAPI.METATILEENTITIES[meta];
        try {
            // Use the production description without registering a machine outside GT's load phase.
            Class<?> unsafe = Class.forName("sun.misc.Unsafe");
            Field field = unsafe.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            WirelessLinkDynamoHatch hatch = (WirelessLinkDynamoHatch) unsafe.getMethod("allocateInstance", Class.class)
                .invoke(field.get(null), WirelessLinkDynamoHatch.class);
            GregTechAPI.METATILEENTITIES[meta] = hatch;
            entry.set(stack);
            if (!registeredMachine) {
                DeviceTooltipHandler.register();
                registeredMachine = true;
            }
            assertForgeTooltip(stack, entry.name(), hatch);
        } finally {
            registered.set(entry, oldStack);
            unset.setBoolean(entry, oldUnset);
            GregTechAPI.METATILEENTITIES[meta] = oldTile;
        }
    }

    private static void assertForgeTooltip(ItemStack stack, String id, WirelessLinkDynamoHatch hatch) {
        for (int tier = 0; tier < 2; tier++) {
            List<String> lines = new ArrayList<>(Arrays.asList("Native item title", "Third-party prefix"));
            if (hatch == null) stack.getItem()
                .addInformation(stack, null, lines, false);
            else assertTrue(com.miaokatze.miaokatzecore.api.tooltip.MachineTooltipPages.write(stack, hatch, lines));
            lines.add("Native capacity: 9.22e18 EU");
            lines.add("Third-party suffix");
            String loss = LinkLossTooltip.loss(id);
            assertEquals(
                id + lines,
                1,
                lines.stream()
                    .filter(line -> line.contains(loss))
                    .count());
            assertTrue(id, lines.contains(LinkLossTooltip.cycle(id, tier == 1)));
            assertEquals("Native item title", lines.get(0));
            assertEquals("Third-party prefix", lines.get(1));
            assertTrue(id, lines.contains("Native capacity: 9.22e18 EU"));
            assertTrue(id, lines.contains("Third-party suffix"));
            assertTrue(id, NativeTooltipPage.act(TooltipPages.identity(stack), NativeTooltipPage.Action.TIER));
        }
    }
}
