// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import static com.miaokatze.gtswn.client.testworld.WirelessStorageClientScenario.check;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.resources.Language;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.GuiScreenEvent.DrawScreenEvent;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.input.Mouse;

import codechicken.nei.guihook.GuiContainerManager;
import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.ReflectionHelper;

/** Reads real registered stacks using each installed language, and captures the inventory under the cursor. */
public final class WirelessStorageItemCheck {

    private static final int[] SLOTS = { 1, 7, 2, 3, 4 };

    private final Map<String, Object> report = new LinkedHashMap<>();
    private final Map<String, Object> painted = new LinkedHashMap<>();
    private Language language;
    private String option;
    private boolean unicode, bidi;
    private int stage, delay, cursorX, cursorY, slotX, slotY;
    private GuiInventory gui;
    private Field mouseX, mouseY, eventX, eventY;
    private boolean pointerOwned;
    private String pending, rendered;
    private ItemStack target;
    private RuntimeException renderFailure;

    boolean tick(Minecraft mc, Predicate<String> shot) throws Exception {
        if (renderFailure != null) throw renderFailure;
        if (language == null) {
            language = mc.getLanguageManager()
                .getCurrentLanguage();
            option = mc.gameSettings.language;
            unicode = mc.fontRenderer.getUnicodeFlag();
            bidi = mc.fontRenderer.getBidiFlag();
            Class<?> mouse = Class.forName("org.lwjglx.input.Mouse");
            mouseX = ReflectionHelper.findField(mouse, "x");
            mouseY = ReflectionHelper.findField(mouse, "y");
            eventX = ReflectionHelper.findField(DrawScreenEvent.class, "mouseX");
            eventY = ReflectionHelper.findField(DrawScreenEvent.class, "mouseY");
            gui = new GuiInventory(mc.thePlayer);
            mc.displayGuiScreen(gui);
            MinecraftForge.EVENT_BUS.register(this);
        }
        if (stage == 2 * SLOTS.length) {
            restore(mc);
            return true;
        }
        check(mc.currentScreen == gui, "Inventory preview closed");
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
        target = null;
        for (Object entry : gui.inventorySlots.inventorySlots) {
            Slot nativeSlot = (Slot) entry;
            if (nativeSlot.inventory == mc.thePlayer.inventory && nativeSlot.getSlotIndex() == slot) {
                int left = ReflectionHelper.findField(GuiContainer.class, "guiLeft", "field_147003_i")
                    .getInt(gui);
                int top = ReflectionHelper.findField(GuiContainer.class, "guiTop", "field_147009_r")
                    .getInt(gui);
                slotX = left + nativeSlot.xDisplayPosition + 8;
                slotY = top + nativeSlot.yDisplayPosition + 8;
                target = nativeSlot.getStack();
                break;
            }
        }
        check(target != null, "Missing native slot " + slot);
        pending = "inventory-" + lang + "-" + slot;
        if (++delay < 3) return false;
        String name = pending;
        ItemStack stack = target;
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

    /** As in Core's inventory fixture, both Minecraft and NEI read the slot center during this draw only. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void before(DrawScreenEvent.Pre event) {
        if (event.gui != gui || target == null) return;
        rendered = null;
        try {
            restorePointer();
            cursorX = Mouse.getX();
            cursorY = Mouse.getY();
            pointerOwned = true;
            Minecraft mc = Minecraft.getMinecraft();
            eventX.setInt(event, slotX);
            eventY.setInt(event, slotY);
            mouseX.setInt(null, slotX * mc.displayWidth / gui.width);
            mouseY.setInt(null, (gui.height - slotY - 1) * mc.displayHeight / gui.height);
        } catch (ReflectiveOperationException failure) {
            renderFailure = new IllegalStateException("Native inventory pointer", failure);
        }
    }

    /** Chromatic emits this event after it has drawn the non-empty page into the current framebuffer. */
    @SubscribeEvent
    public void painted(Event event) {
        if (!pointerOwned || !event.getClass()
            .getName()
            .equals("com.slprime.chromatictooltips.event.RenderTooltipEvent")) return;
        try {
            Class<?> type = event.getClass();
            Object context = type.getField("context")
                .get(event);
            ItemStack item = (ItemStack) context.getClass()
                .getMethod("getItem")
                .invoke(context);
            Slot actual = GuiContainerManager.getSlotMouseOver(gui);
            if (actual == null || actual.getStack() != target || !ItemStack.areItemStacksEqual(target, item)) return;
            int x = type.getField("x")
                .getInt(event),
                y = type.getField("y")
                    .getInt(event);
            int w = type.getField("width")
                .getInt(event),
                h = type.getField("height")
                    .getInt(event);
            if (w < 32 || h < 20 || x >= gui.width || y >= gui.height || x + w <= 0 || y + h <= 0) return;
            rendered = pending;
            painted.put(pending, Arrays.asList(x, y, w, h));
        } catch (ReflectiveOperationException failure) {
            renderFailure = new IllegalStateException("Native tooltip draw event", failure);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void after(DrawScreenEvent.Post event) {
        if (event.gui == gui) restorePointer();
    }

    boolean rendered(String name) {
        return name.equals(rendered);
    }

    Map<String, Object> renderedBounds() {
        return painted;
    }

    private void restorePointer() {
        if (!pointerOwned) return;
        try {
            mouseX.setInt(null, cursorX);
            mouseY.setInt(null, cursorY);
            pointerOwned = false;
        } catch (IllegalAccessException failure) {
            renderFailure = new IllegalStateException("Restore inventory pointer", failure);
        }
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
        MinecraftForge.EVENT_BUS.unregister(this);
        restorePointer();
        setLanguage(mc, language);
        mc.gameSettings.language = option;
        mc.fontRenderer.setUnicodeFlag(unicode);
        mc.fontRenderer.setBidiFlag(bidi);
        if (mc.currentScreen instanceof GuiInventory && mc.thePlayer != null) mc.thePlayer.closeScreen();
        gui = null;
        target = null;
        language = null;
    }
}
