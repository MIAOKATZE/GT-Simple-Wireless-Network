// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import static com.miaokatze.gtswn.client.testworld.WirelessStorageClientScenario.check;
import static com.miaokatze.gtswn.common.testworld.WirelessStorageClientRoute.*;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage.Tier;

/** Independent approved workbench text, including the parent mod's half-charged item lines. */
enum WirelessTooltipReview {

    CELL(CHARGED_STORAGE_SLOT, 41, "50%"),
    DENSE(CHARGED_STORAGE_SLOT + 1, 23, "50%"),
    BANK(CHARGED_STORAGE_SLOT + 2, 61, "50%"),
    VIBRANT(CHARGED_STORAGE_SLOT + 3, 83, "50%"),
    HATCH(4, REVIEW_HATCH_TICKS, "12.5%"),
    ENERGY(ENERGY_COVER_SLOT, REVIEW_NODE_TICKS, "37.5%"),
    POWER(POWER_COVER_SLOT, REVIEW_NODE_TICKS, "25%");

    private static final Pattern AMOUNT = Pattern.compile("\\d[\\d,.]*\\s*(?:AE|RF)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern EU = Pattern.compile("\\d[\\d,.]*\\s*EU\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SECONDS = Pattern
        .compile("\\d[.,\\d]*\\s*(?:秒|seconds?\\b|s\\b)", Pattern.CASE_INSENSITIVE);
    private static final JsonObject PAGES = load();
    final int slot, ticks;
    final String loss;

    WirelessTooltipReview(int slot, int ticks, String loss) {
        this.slot = slot;
        this.ticks = ticks;
        this.loss = loss;
    }

    private static JsonObject load() {
        try (
            InputStream stream = WirelessTooltipReview.class
                .getResourceAsStream("/testlab/gtswn/wireless_tooltips_r7.json");
            InputStreamReader reader = new InputStreamReader(
                java.util.Objects.requireNonNull(stream),
                StandardCharsets.UTF_8)) {
            return new JsonParser().parse(reader)
                .getAsJsonObject()
                .getAsJsonObject("pages");
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Cannot read approved wireless tooltips", failure);
        }
    }

    static List<String> read(Minecraft mc, ItemStack stack) {
        List<String> lines = new ArrayList<>();
        for (Object line : stack.getTooltip(mc.thePlayer, false))
            lines.add(EnumChatFormatting.getTextWithoutFormattingCodes(String.valueOf(line)));
        return lines;
    }

    static String plain(String text) {
        return text.replace("[", "")
            .replace("]", "")
            .replace('＋', '+')
            .replace('’', '\'')
            .replaceAll("[\\s\\p{Z}]+", "")
            .toLowerCase(Locale.ROOT);
    }

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    void verify(String language, Tier tier, List<String> actual) {
        String page = id() + "-"
            + tier.name()
                .toLowerCase(Locale.ROOT);
        String joined = plain(String.join(" ", actual));
        for (JsonElement element : PAGES.getAsJsonObject(language)
            .getAsJsonArray(page)) {
            String template = element.getAsString();
            String expected = template.replace("{ticks}", Integer.toString(ticks))
                .replace("{loss}", loss);
            check(
                joined.contains(plain(expected)),
                "Missing " + language + "/" + page + " row: " + expected + " in " + actual);
            if (template.contains("{loss}") || template.startsWith("空手")
                || template.startsWith("Empty hand:")
                || this == HATCH && template.contains("9.22e18")) {
                String normalized = plain(expected);
                int occurrences = 0;
                for (String line : actual) {
                    String observed = plain(line);
                    if (!observed.contains(normalized)) continue;
                    check(
                        observed.equals(normalized),
                        "Expected a standalone " + language + "/" + page + " row: " + expected + ", found: " + line);
                    occurrences++;
                }
                check(
                    occurrences == 1,
                    "Expected one " + language + "/" + page + " row: " + expected + " in " + actual);
            }
        }
        for (String line : actual) {
            check(
                !(AMOUNT.matcher(line)
                    .find()
                    && EU.matcher(line)
                        .find()),
                "Unexpected conversion example: " + line);
            check(
                !SECONDS.matcher(line)
                    .find(),
                "Unexpected interval in seconds: " + line);
        }
    }
}
