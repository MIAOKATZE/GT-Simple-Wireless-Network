// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.testworld;

import static com.miaokatze.gtswn.client.testworld.WirelessStorageClientScenario.check;

import java.awt.Dimension;
import java.awt.Point;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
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
import net.minecraftforge.client.event.GuiScreenEvent.DrawScreenEvent;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.BufferUtils;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.miaokatze.miaokatzecore.api.tooltip.TooltipPages;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage;
import com.miaokatze.miaokatzecore.api.tooltip.component.NativeTooltipPage.Tier;
import com.miaokatze.miaokatzecore.api.tooltip.component.TooltipPageBody;
import com.miaokatze.miaokatzecore.client.tooltip.TooltipPinning;

import codechicken.nei.guihook.GuiContainerManager;
import codechicken.nei.guihook.IContainerTooltipHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.ReflectionHelper;

/** Reads real registered stacks using each installed language, and captures the inventory under the cursor. */
public final class WirelessStorageItemCheck implements IContainerTooltipHandler {

    private final WirelessTooltipReview[] items;
    private final int hatchTicks;

    WirelessStorageItemCheck() {
        this(WirelessTooltipReview.values(), WirelessTooltipReview.HATCH.ticks);
    }

    WirelessStorageItemCheck(WirelessTooltipReview[] items, int hatchTicks) {
        this.items = items;
        this.hatchTicks = hatchTicks;
    }

    private final Map<String, Object> report = new LinkedHashMap<>();
    private final Map<String, Object> painted = new LinkedHashMap<>();
    private final Map<String, Object> observations = new LinkedHashMap<>();
    private final Map<ItemStack, Tier> originalTiers = new LinkedHashMap<>();
    private Language language;
    private String option;
    private boolean unicode, bidi;
    private int stage, delay, cursorX, cursorY, originalLatestX, originalLatestY, slotX, slotY;
    private GuiInventory gui;
    private Field latestX, latestY, eventX, eventY, contextField, frameTime, tooltipMouse;
    private Object tooltipCache;
    private Method position, vanillaSlot, renderedDocument;
    private Tier expectedTier;
    private TooltipPageBody expectedPage;
    private ByteBuffer beforePixels, afterPixels;
    private Slot targetSlot;
    private boolean sampled, sampledInNei;
    private long stageStarted;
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
            latestX = ReflectionHelper.findField(mouse, "latestX");
            latestY = ReflectionHelper.findField(mouse, "latestY");
            originalLatestX = latestX.getInt(null);
            originalLatestY = latestY.getInt(null);
            cursorX = Mouse.getX();
            cursorY = Mouse.getY();
            eventX = ReflectionHelper.findField(DrawScreenEvent.class, "mouseX");
            eventY = ReflectionHelper.findField(DrawScreenEvent.class, "mouseY");
            Class<?> chromatic = Class.forName("com.slprime.chromatictooltips.TooltipHandler");
            tooltipCache = ReflectionHelper.findField(chromatic, "tooltipCache")
                .get(null);
            contextField = ReflectionHelper.findField(tooltipCache.getClass(), "context");
            frameTime = ReflectionHelper.findField(tooltipCache.getClass(), "lastFrameTime");
            tooltipMouse = ReflectionHelper.findField(chromatic, "lastMousePosition");
            Class<?> tooltipContext = Class.forName("com.slprime.chromatictooltips.api.TooltipContext");
            position = tooltipContext.getDeclaredMethod("prepareTooltipPosition", int.class, int.class);
            position.setAccessible(true);
            renderedDocument = Class.forName("com.miaokatze.miaokatzecore.client.tooltip.NativeTooltipClient")
                .getDeclaredMethod("document", tooltipContext);
            renderedDocument.setAccessible(true);
            gui = new GuiInventory(mc.thePlayer);
            mc.displayGuiScreen(gui);
            vanillaSlot = ReflectionHelper.findMethod(
                GuiContainer.class,
                gui,
                new String[] { "getSlotAtPosition", "func_146975_c" },
                int.class,
                int.class);
            GuiContainerManager.getManager(gui).instanceTooltipHandlers.add(this);
            MinecraftForge.EVENT_BUS.register(this);
        }
        if (stage == 4 * items.length) {
            restore(mc);
            return true;
        }
        check(mc.currentScreen == gui, "Inventory preview closed");
        String lang = stage < 2 * items.length ? "zh_CN" : "en_US";
        WirelessTooltipReview item = items[stage / 2 % items.length];
        expectedTier = stage % 2 == 0 ? Tier.COMMON : Tier.QUICK;
        int slot = item.slot;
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
                targetSlot = nativeSlot;
                target = nativeSlot.getStack();
                break;
            }
        }
        check(target != null, "Missing native slot " + slot);
        pending = "inventory-" + lang
            + "-"
            + item.id()
            + "-"
            + expectedTier.name()
                .toLowerCase(java.util.Locale.ROOT);
        if (delay == 0) {
            stageStarted = System.currentTimeMillis();
            expectedPage = null;
            originalTiers.putIfAbsent(
                target,
                NativeTooltipPage.forItem(target)
                    .twoTiers()
                    .tier());
            setTier(mc, target, expectedTier);
        }
        positionPointer(mc);
        if (++delay < 3) return false;
        String name = pending;
        if (!report.containsKey(name)) {
            List<String> lines = WirelessTooltipReview.read(mc, target);
            report.put(name, lines);
            item.verify(lang, expectedTier, lines, item == WirelessTooltipReview.HATCH ? hatchTicks : item.ticks);
            expectedPage = NativeTooltipPage.document(TooltipPages.identity(target));
            check(
                expectedPage != null && expectedPage.compact && expectedPage.tier == expectedTier,
                "Expected an actual two-tier Core page for " + name);
        }
        if (shot.test(name) || delay >= 28) {
            stage++;
            delay = 0;
        }
        return false;
    }

    private static void setTier(Minecraft mc, ItemStack stack, Tier tier) {
        if (NativeTooltipPage.forItem(stack)
            .twoTiers()
            .tier() == tier) return;
        stack.getTooltip(mc.thePlayer, false);
        check(
            NativeTooltipPage.act(TooltipPages.identity(stack), NativeTooltipPage.Action.TIER)
                && NativeTooltipPage.forItem(stack)
                    .twoTiers()
                    .tier() == tier,
            "Cannot select " + tier + " for " + stack);
        TooltipPinning.refresh();
    }

    /** Keep the game cursor at the actual slot through the SDL poll, Minecraft HUD and NEI draw. */
    private void positionPointer(Minecraft mc) throws IllegalAccessException {
        pointerOwned = true;
        latestX.setInt(null, slotX * mc.displayWidth / gui.width);
        latestY.setInt(null, (gui.height - slotY - 1) * mc.displayHeight / gui.height);
        Mouse.poll();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void before(DrawScreenEvent.Pre event) {
        if (event.gui != gui || target == null) return;
        rendered = null;
        sampled = false;
        sampledInNei = false;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            positionPointer(mc);
            eventX.setInt(event, slotX);
            eventY.setInt(event, slotY);
            if (delay >= 3 && !painted.containsKey(pending)) {
                int bytes = mc.displayWidth * mc.displayHeight * 4;
                if (beforePixels == null || beforePixels.capacity() != bytes) {
                    beforePixels = BufferUtils.createByteBuffer(bytes);
                    afterPixels = BufferUtils.createByteBuffer(bytes);
                }
                sampled = vanillaSlot.invoke(gui, slotX, slotY) == targetSlot;
                observations.put(pending, "Vanilla slot match=" + sampled + " at " + slotX + "," + slotY);
                if (sampled) readFrame(mc, beforePixels);
            }
        } catch (ReflectiveOperationException failure) {
            renderFailure = new IllegalStateException("Native inventory pointer", failure);
        }
    }

    /** Observe the real NEI call, directly before Chromatic decides whether to draw its inventory tooltip. */
    @Override
    public List<String> handleTooltip(GuiContainer window, int x, int y, List<String> current) {
        if (window != gui || pending == null || delay < 3 || painted.containsKey(pending)) return current;
        Slot actual = GuiContainerManager.getSlotMouseOver(gui);
        boolean visible = GuiContainerManager.shouldShowTooltip(gui);
        boolean match = actual == targetSlot && actual.getStack() == target;
        observations.put(
            pending,
            "NEI hover " + x
                + ","
                + y
                + " expected "
                + slotX
                + ","
                + slotY
                + " slot "
                + (actual == null ? -1 : actual.getSlotIndex())
                + " show="
                + visible
                + " matching="
                + match);
        if (visible && match && sampled) {
            Minecraft mc = Minecraft.getMinecraft();
            readFrame(mc, beforePixels);
            sampledInNei = true;
        }
        return current;
    }

    private static void readFrame(Minecraft mc, ByteBuffer pixels) {
        pixels.clear();
        GL11.glReadPixels(0, 0, mc.displayWidth, mc.displayHeight, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
    }

    /** Read back pixels after the normal Chromatic Post handler has painted the NEI-requested item. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void after(DrawScreenEvent.Post event) {
        if (event.gui != gui || !sampled || expectedPage == null) return;
        try {
            Object context = contextField.get(tooltipCache);
            Point cursor = (Point) tooltipMouse.get(null);
            if (cursor == null || Math.abs(cursor.x - slotX) > 2
                || Math.abs(cursor.y - slotY) > 2
                || frameTime.getLong(tooltipCache) < stageStarted) {
                observations
                    .put(pending, "No fresh native request under the slot, cursor=" + cursor + " NEI=" + sampledInNei);
                return;
            }
            if (context == null) {
                observations.put(pending, "NEI matched; Chromatic has no active context");
                return;
            }
            Class<?> type = context.getClass();
            TooltipPageBody body = (TooltipPageBody) renderedDocument.invoke(null, context);
            if (body == null || body.tier != expectedTier
                || !expectedPage.key.equals(body.key)
                || !expectedPage.fallbackLines()
                    .equals(body.fallbackLines())) {
                observations
                    .put(pending, "Chromatic target has no matching current localized " + expectedTier + " page");
                return;
            }
            ItemStack shown = (ItemStack) type.getMethod("getItem")
                .invoke(context);
            if (shown == null || !target.isItemEqual(shown) || !ItemStack.areItemStackTagsEqual(target, shown)) {
                observations.put(
                    pending,
                    "NEI matched; Chromatic rendered " + (shown == null ? "no item" : shown.getDisplayName()));
                return;
            }
            Dimension size = (Dimension) type.getMethod("getTooltipSize")
                .invoke(context);
            if (size == null || size.width < 32 || size.height < 20) return;
            Point at = (Point) position.invoke(context, slotX, slotY);
            Minecraft mc = Minecraft.getMinecraft();
            readFrame(mc, afterPixels);
            int left = Math.max(0, at.x * mc.displayWidth / gui.width);
            int right = Math.min(mc.displayWidth, (at.x + size.width) * mc.displayWidth / gui.width);
            int lower = Math.max(0, mc.displayHeight - (at.y + size.height) * mc.displayHeight / gui.height);
            int upper = Math.min(mc.displayHeight, mc.displayHeight - at.y * mc.displayHeight / gui.height);
            int changed = 0, lettering = 0;
            for (int y = lower; y < upper; y += 2) for (int x = left; x < right; x += 2) {
                int i = 4 * (y * mc.displayWidth + x);
                int delta = 0, bright = 0;
                for (int channel = 0; channel < 3; channel++) {
                    int now = afterPixels.get(i + channel) & 255;
                    delta += Math.abs(now - (beforePixels.get(i + channel) & 255));
                    bright = Math.max(bright, now);
                }
                if (delta > 60) {
                    changed++;
                    if (bright > 170) lettering++;
                }
            }
            observations.put(
                pending,
                "Native inventory slot and Chromatic request matched; NEI=" + sampledInNei
                    + ", changed pixels="
                    + changed
                    + ", bright="
                    + lettering);
            if (changed < 48 || lettering < 10) return;
            rendered = pending;
            painted.put(pending, Arrays.asList(at.x, at.y, size.width, size.height));
        } catch (ReflectiveOperationException failure) {
            renderFailure = new IllegalStateException("Native tooltip framebuffer", failure);
        }
    }

    boolean rendered(String name) {
        return name.equals(rendered);
    }

    boolean allRendered() {
        return painted.size() == 4 * items.length && report.size() == 4 * items.length;
    }

    Map<String, Object> renderedBounds() {
        return painted;
    }

    Map<String, Object> hoverTrace() {
        return observations;
    }

    private void restorePointer() {
        if (!pointerOwned) return;
        try {
            latestX.setInt(null, cursorX);
            latestY.setInt(null, cursorY);
            Mouse.poll();
            latestX.setInt(null, originalLatestX);
            latestY.setInt(null, originalLatestY);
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
        if (gui != null) GuiContainerManager.getManager(gui).instanceTooltipHandlers.remove(this);
        MinecraftForge.EVENT_BUS.unregister(this);
        restorePointer();
        for (Map.Entry<ItemStack, Tier> entry : originalTiers.entrySet()) setTier(mc, entry.getKey(), entry.getValue());
        originalTiers.clear();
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
