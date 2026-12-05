// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import static com.miaokatze.gtswn.client.testworld.WirelessStorageClientScenario.check;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.resources.Language;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;

import org.lwjgl.input.Mouse;

import cpw.mods.fml.relauncher.ReflectionHelper;

/** Reads real registered stacks using each installed language, and captures the inventory under the cursor. */
final class WirelessStorageItemCheck {

    private static final int[] SLOTS = { 1, 7, 2, 3, 4 };

    private final Map<String, Object> report = new LinkedHashMap<>();
    private Language language;
    private String option;
    private boolean unicode, bidi;
    private int stage, delay, cursorX, cursorY;

    boolean tick(Minecraft mc, Predicate<String> shot) throws Exception {
        if (language == null) {
            language = mc.getLanguageManager()
                .getCurrentLanguage();
            option = mc.gameSettings.language;
            unicode = mc.fontRenderer.getUnicodeFlag();
            bidi = mc.fontRenderer.getBidiFlag();
            cursorX = Mouse.getX();
            cursorY = Mouse.getY();
            mc.displayGuiScreen(new GuiInventory(mc.thePlayer));
        }
        if (stage == 2 * SLOTS.length) {
            restore(mc);
            return true;
        }
        check(mc.currentScreen instanceof GuiInventory, "Inventory preview closed");
        String lang = stage < SLOTS.length ? "zh_CN" : "en_US";
        int slot = SLOTS[stage % SLOTS.length];
        if (!lang.equals(
            mc.getLanguageManager()
                .getCurrentLanguage()
                .getLanguageCode())) {
            for (Language candidate : mc.getLanguageManager()
                .getLanguages())
                if (candidate.getLanguageCode()
                    .equals(lang)) {
                        setLanguage(mc, candidate);
                        break;
                    }
            check(
                lang.equals(
                    mc.getLanguageManager()
                        .getCurrentLanguage()
                        .getLanguageCode()),
                "Missing " + lang);
        }
        GuiInventory gui = (GuiInventory) mc.currentScreen;
        for (Object entry : gui.inventorySlots.inventorySlots) {
            Slot nativeSlot = (Slot) entry;
            if (nativeSlot.inventory == mc.thePlayer.inventory && nativeSlot.getSlotIndex() == slot) {
                int left = ReflectionHelper.findField(GuiContainer.class, "guiLeft", "field_147003_i")
                    .getInt(gui);
                int top = ReflectionHelper.findField(GuiContainer.class, "guiTop", "field_147009_r")
                    .getInt(gui);
                ScaledResolution scaled = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
                int px = (left + nativeSlot.xDisplayPosition + 8) * mc.displayWidth / scaled.getScaledWidth();
                int py = mc.displayHeight - 1
                    - (top + nativeSlot.yDisplayPosition + 8) * mc.displayHeight / scaled.getScaledHeight();
                Mouse.setCursorPosition(px, py);
                break;
            }
        }
        if (++delay < 3) return false;
        String name = "inventory-" + lang + "-" + slot;
        ItemStack stack = mc.thePlayer.inventory.mainInventory[slot];
        check(stack != null, "Missing item " + slot);
        List<String> lines = new ArrayList<>();
        for (Object entry : stack.getTooltip(mc.thePlayer, false))
            lines.add(EnumChatFormatting.getTextWithoutFormattingCodes(String.valueOf(entry)));
        String text = String.join(" ", lines);
        check(
            text.contains("Alt") && text.contains(slot == 4 ? "12.5%" : "50%"),
            "Server tooltip " + name + ": " + lines);
        if (slot != 4) {
            check(
                text.contains("150 EU") && text.contains(slot == 1 || slot == 7 ? "200 AE" : "360 RF"),
                "Server cost " + lines);
            check(
                text.contains(slot == 7 ? "1.15" : slot == 1 ? "2.05" : slot == 2 ? "3.05" : "4.15"),
                "Server interval " + lines);
        }
        report.put(name, lines);
        if (shot.test(name)) {
            stage++;
            delay = 0;
        }
        return false;
    }

    private void setLanguage(Minecraft mc, Language selected) {
        mc.getLanguageManager()
            .setCurrentLanguage(selected);
        mc.gameSettings.language = selected.getLanguageCode();
        mc.getLanguageManager()
            .onResourceManagerReload(mc.getResourceManager());
        mc.fontRenderer.setUnicodeFlag(
            mc.getLanguageManager()
                .isCurrentLocaleUnicode() || mc.gameSettings.forceUnicodeFont);
        mc.fontRenderer.setBidiFlag(
            mc.getLanguageManager()
                .isCurrentLanguageBidirectional());
    }

    Map<String, Object> observations() {
        return report;
    }

    void restore(Minecraft mc) {
        if (language == null) return;
        setLanguage(mc, language);
        mc.gameSettings.language = option;
        mc.fontRenderer.setUnicodeFlag(unicode);
        mc.fontRenderer.setBidiFlag(bidi);
        if (mc.currentScreen instanceof GuiInventory && mc.thePlayer != null) mc.thePlayer.closeScreen();
        Mouse.setCursorPosition(cursorX, cursorY);
        language = null;
    }
}
