// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage;
import com.miaokatze.miaokatzecore.api.tooltip.component.TooltipTable;

/** Authored copy is independent of the live stack state collected by the native item tooltip. */
public final class AuthoredTooltips {

    private static final Map<String, Map<String, JsonObject>> CATALOGS = new HashMap<>();

    private AuthoredTooltips() {}

    private static synchronized Map<String, JsonObject> catalog() {
        String locale = StatCollector.translateToLocal("gtswn.tooltip.authored_locale");
        if (!"zh_CN".equals(locale)) locale = "en_US";
        if (CATALOGS.containsKey(locale)) return CATALOGS.get(locale);
        String resource = "/assets/gtswn/tooltip/authored_" + locale + ".json";
        InputStream stream = AuthoredTooltips.class.getResourceAsStream(resource);
        if (stream == null) return null;
        try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            Map<String, JsonObject> result = new HashMap<>();
            JsonObject root = new JsonParser().parse(reader)
                .getAsJsonObject();
            for (JsonElement value : root.getAsJsonArray("items")) {
                JsonObject item = value.getAsJsonObject();
                result.put(
                    item.get("id")
                        .getAsString(),
                    item.getAsJsonObject("tiers"));
            }
            CATALOGS.put(locale, result);
            return result;
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Cannot read tooltip catalog: " + resource, e);
        }
    }

    public static NativeTooltipPage page(ItemStack stack, String id, List<String> liveState) {
        Map<String, JsonObject> catalog = catalog();
        if (catalog == null || !catalog.containsKey(id)) return null;
        NativeTooltipPage page = NativeTooltipPage.forItem(stack);
        populate(page, id, catalog.get(id), liveState, false);
        return page;
    }

    /** The prose and two-action table bind to separate text spans in the final inventory tooltip. */
    public static TooltipTable wirelessControls(String id, NativeTooltipPage prose) {
        Map<String, JsonObject> catalog = catalog();
        if (catalog == null || !catalog.containsKey(id)) return null;
        return populate(prose, id, catalog.get(id), Collections.emptyList(), true);
    }

    private static TooltipTable populate(NativeTooltipPage page, String id, JsonObject tiers, List<String> liveState,
        boolean separateControls) {
        TooltipTable controls = null;
        if (!tiers.has("detail")) page.twoTiers();
        String tier = page.tier()
            .name()
            .toLowerCase(java.util.Locale.ROOT);
        for (JsonElement value : tiers.getAsJsonArray(tier)) {
            JsonObject block = value.getAsJsonObject();
            if (block.has("role") && "credit".equals(
                block.get("role")
                    .getAsString())) {
                page.line(DeviceTooltip.addedByLine());
                continue;
            }
            switch (block.get("type")
                .getAsString()) {
                case "line":
                    page.input(
                        block.get("text")
                            .getAsString());
                    break;
                case "warning":
                    page.warning(
                        block.get("text")
                            .getAsString());
                    break;
                case "divider":
                    page.divider();
                    break;
                case "table":
                    List<List<String>> rows = new ArrayList<>();
                    for (JsonElement row : block.getAsJsonArray("rows")) rows.add(strings(row.getAsJsonArray()));
                    List<String> columns = strings(block.getAsJsonArray("columns"));
                    boolean lossHeader = block.has("headerBinding") && "link-loss".equals(
                        block.get("headerBinding")
                            .getAsString());
                    if (lossHeader) Collections.replaceAll(columns, "{loss}", LinkLossTooltip.loss(id));
                    TooltipTable table = TooltipTable.of("", columns, rows)
                        .withInputIcons();
                    for (int column = 0; column < table.headers()
                        .size(); column++) {
                        table = table.align(column, TooltipTable.Alignment.LEFT);
                    }
                    if (!lossHeader) page.block(table);
                    else if (separateControls) controls = table;
                    else {
                        page.line(columns.get(0));
                        for (List<String> row : rows) page.input(row.get(0));
                    }
                    break;
                case "dynamic":
                    String binding = block.get("binding")
                        .getAsString();
                    if ("link-loss".equals(binding) || "storage-loss".equals(binding))
                        page.line(LinkLossTooltip.loss(id));
                    else if ("wireless-cycle".equals(binding))
                        page.line(LinkLossTooltip.cycle(id, "quick".equals(tier)));
                    else if ("live-state".equals(binding)) {
                        for (String line : liveState) if (!line.isEmpty()) page.line(line);
                    } else throw new IllegalStateException("Unknown tooltip binding: " + block);
                    break;
                default:
                    throw new IllegalStateException("Unknown tooltip block: " + block);
            }
        }
        return controls;
    }

    private static List<String> strings(JsonArray array) {
        List<String> result = new ArrayList<>();
        for (JsonElement value : array) result.add(value.getAsString());
        return result;
    }
}
