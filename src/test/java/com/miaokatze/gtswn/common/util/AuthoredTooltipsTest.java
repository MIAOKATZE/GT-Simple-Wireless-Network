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
import com.miaokatze.gtswn.common.items.WirelessEnergyTap;
import com.miaokatze.gtswn.common.storage.WirelessStorageSettings;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.main.CommonProxy;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.miaokatzecore.api.tooltip.TooltipPages;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage;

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
        LinkLossRates originalRates = LinkLossRates.configured();
        CommonProxy originalProxy = GTSimpleWirelessNetwork.proxy;
        try {
            GTSimpleWirelessNetwork.proxy = new CommonProxy() {

                @Override
                public WirelessStorageSettings displayedWirelessStorageSettings() {
                    return new WirelessStorageSettings(80, 100, 120, 140, 160, 5, 4);
                }
            };
            Config.uplinkLossEU = 0.175f;
            Config.downlinkLossEU = 0.325f;
            Config.secondaryUplinkLossEU = 0.0625f;
            Config.secondaryDownlinkLossEU = 1.75f;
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
                    getClass().getResourceAsStream("/assets/gtswn/tooltip/authored_" + locale + ".json"),
                    StandardCharsets.UTF_8)) {
                    catalog = new JsonParser().parse(reader)
                        .getAsJsonObject();
                }
                assertEquals(
                    23,
                    catalog.getAsJsonArray("items")
                        .size());
                int meta = 0;
                for (JsonElement element : catalog.getAsJsonArray("items")) {
                    JsonObject definition = element.getAsJsonObject();
                    String id = definition.get("id")
                        .getAsString();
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
                        assertEquals(id, DeviceTooltip.addedByLine(), lines.get(lines.size() - 1));
                        if (id.startsWith("Wireless_Energy_Tap") || id.equals("Wireless_Link_Dynamo_Hatch")) {
                            assertDisplayedLoss(id, lines);
                        }
                        if (id.endsWith("ENERGY_CELL") || id.endsWith("CAPACITOR_BANK")) {
                            assertTrue(id, lines.contains(LinkLossTooltip.secondaryDownlink()));
                            boolean zh = "zh_CN".equals(locale);
                            boolean cell = id.endsWith("ENERGY_CELL");
                            String placement = zh ? "放下时从你的无线电网补满" : "on placement, then every";
                            String drop = zh ? cell ? "带走剩余 AE" : "分得的 RF"
                                : cell ? "keeps its remaining AE" : "keeps its share of the stored RF";
                            assertTrue(
                                id,
                                lines.stream()
                                    .anyMatch(line -> line.contains(placement)));
                            assertTrue(
                                id,
                                lines.stream()
                                    .anyMatch(line -> line.contains(drop)));
                            assertTrue(
                                id,
                                LinkLossTooltip.secondaryDownlink()
                                    .contains("175%"));
                            String cost = id.endsWith("ENERGY_CELL") ? "110 EU" : "248 EU";
                            assertTrue(
                                id,
                                lines.stream()
                                    .anyMatch(line -> line.contains(cost)));
                            assertTrue(
                                id,
                                lines.stream()
                                    .anyMatch(line -> line.contains("Alt")));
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
            }
        } finally {
            GTSimpleWirelessNetwork.proxy = originalProxy;
            Config.uplinkLossEU = originalRates.uplink;
            Config.downlinkLossEU = originalRates.downlink;
            Config.secondaryUplinkLossEU = originalRates.secondaryUplink;
            Config.secondaryDownlinkLossEU = originalRates.secondaryDownlink;
            StringTranslate.replaceWith(original);
        }
    }

    private static void assertDisplayedLoss(String id, List<String> rich) {
        List<String> plain = new ArrayList<>();
        String percent;
        if (id.equals("Wireless_Link_Dynamo_Hatch")) {
            plain.addAll(Arrays.asList(LinkLossTooltip.hatchDescription()));
            percent = "6.25%";
        } else {
            boolean output = id.endsWith(":output");
            WirelessEnergyTap tap = new WirelessEnergyTap();
            ItemStack stack = new ItemStack(tap);
            stack.stackTagCompound = new net.minecraft.nbt.NBTTagCompound();
            stack.stackTagCompound.setBoolean("OutputMode", output);
            tap.addInformation(stack, null, plain, false);
            percent = output ? "17.5%" : "32.5%";
        }
        String rate = LinkLossTooltip.forPage(id);
        assertTrue(id, rate.contains(percent));
        assertEquals(id, 1, java.util.Collections.frequency(plain, rate));
        assertEquals(id, 1, java.util.Collections.frequency(rich, rate));
    }
}
