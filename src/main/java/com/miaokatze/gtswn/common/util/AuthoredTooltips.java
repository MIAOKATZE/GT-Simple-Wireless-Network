// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.util;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage;
import com.miaokatze.miaokatzecore.api.tooltip.component.TooltipCatalog;

/** Authored copy is independent of the live stack state collected by the native item tooltip. */
public final class AuthoredTooltips {

    private static final TooltipCatalog PAGES = new TooltipCatalog("gtswn");

    private AuthoredTooltips() {}

    public static NativeTooltipPage page(ItemStack stack, String id, List<String> liveState) {
        return PAGES.page(stack, StatCollector.translateToLocal("gtswn.tooltip.authored_locale"), id, (block, page) -> {
            if (block.has("headerBinding")) {
                JsonObject resolved = new JsonObject();
                resolved.add("type", block.get("type"));
                JsonArray rows = new JsonArray();
                JsonArray hint = new JsonArray();
                hint.add(new com.google.gson.JsonPrimitive(LinkLossTooltip.reliefHint()));
                rows.add(hint);
                rows.addAll(block.getAsJsonArray("rows"));
                resolved.add("rows", rows);
                JsonArray columns = new JsonArray();
                for (com.google.gson.JsonElement col : block.getAsJsonArray("columns")) columns.add(
                    "{loss}".equals(col.getAsString()) ? new com.google.gson.JsonPrimitive(LinkLossTooltip.loss(id))
                        : col);
                resolved.add("columns", columns);
                com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipBlocks.append(page, resolved);
                return;
            }
            String binding = block.get("binding")
                .getAsString();
            if ("credit".equals(binding)) page.line(DeviceTooltip.addedByLine());
            else if ("link-loss".equals(binding) || "storage-loss".equals(binding)) {
                page.line(LinkLossTooltip.loss(id));
                page.input(LinkLossTooltip.reliefHint());
            } else if ("wireless-cycle".equals(binding))
                page.line(LinkLossTooltip.cycle(id, page.tier() == NativeTooltipPage.Tier.QUICK));
            else if ("live-state".equals(binding)) {
                for (String line : liveState) if (!line.isEmpty()) page.line(line);
            } else throw new IllegalArgumentException("Unknown wireless binding: " + binding);
        });
    }
}
