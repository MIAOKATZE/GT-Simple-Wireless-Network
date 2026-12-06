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
import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage.Tier;

import appeng.api.implementations.items.IAEItemPowerStorage;
import cofh.api.energy.IEnergyContainerItem;
import cpw.mods.fml.common.registry.GameRegistry;

/** Independent approved workbench text, including the parent mod's half-charged item lines. */
enum WirelessTooltipReview {

    CELL(reviewStorageSlot(0), 41, "50%"),
    DENSE(reviewStorageSlot(1), 23, "50%"),
    BANK(reviewStorageSlot(2), 61, "50%"),
    VIBRANT(reviewStorageSlot(3), 83, "50%"),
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

    static String identity(ItemStack stack) {
        return stack == null ? "empty"
            : GameRegistry.findUniqueIdentifierFor(stack.getItem()) + "@" + stack.getItemDamage();
    }

    void verifySample(ItemStack stack) {
        GTSWNItemList entry = switch (this) {
            case CELL -> GTSWNItemList.Wireless_Link_Energy_Cell;
            case DENSE -> GTSWNItemList.Wireless_Link_Dense_Energy_Cell;
            case BANK -> GTSWNItemList.Wireless_Link_Capacitor_Bank;
            case VIBRANT -> GTSWNItemList.Wireless_Link_Vibrant_Capacitor_Bank;
            case HATCH -> GTSWNItemList.Wireless_Link_Dynamo_Hatch;
            case ENERGY -> GTSWNItemList.GTswn_Cover_Energy_Wireless;
            case POWER -> GTSWNItemList.GTswn_Cover_Dynamo_Wireless;
        };
        check(
            stack != null && stack.stackSize == 1 && stack.isItemEqual(entry.get(1)),
            "Review slot " + slot + " expected " + identity(entry.get(1)) + ", got " + identity(stack));
        if (this == CELL || this == DENSE) check(
            stack.hasTagCompound() && stack.getItem() instanceof IAEItemPowerStorage ae
                && ae.getAECurrentPower(stack) == (this == CELL ? 1_000_000 : 8_000_000),
            "Client half-charged AE stack in slot " + slot + ": " + stack.getTagCompound());
        else if (this == BANK || this == VIBRANT) check(
            stack.hasTagCompound() && stack.getItem() instanceof IEnergyContainerItem rf
                && rf.getEnergyStored(stack) == (this == BANK ? 2_500_000 : 12_500_000),
            "Client half-charged RF stack in slot " + slot + ": " + stack.getTagCompound());
    }

    void verify(String language, Tier tier, List<String> actual) {
        verify(language, tier, actual, ticks);
    }

    void verify(String language, Tier tier, List<String> actual, int intervalTicks) {
        String page = id() + "-"
            + tier.name()
                .toLowerCase(Locale.ROOT);
        String joined = plain(String.join(" ", actual));
        for (JsonElement element : PAGES.getAsJsonObject(language)
            .getAsJsonArray(page)) {
            String template = element.getAsString();
            String expected = template.replace("{ticks}", Integer.toString(intervalTicks))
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
