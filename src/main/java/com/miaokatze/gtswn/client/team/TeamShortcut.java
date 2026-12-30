// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.team;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;

import com.miaokatze.gtswn.client.TerminalKeyNames;
import com.miaokatze.gtswn.client.engineering.EngineeringModeController;
import com.miaokatze.gtswn.client.engineering.FactoryEntryHint;
import com.miaokatze.gtswn.client.engineering.FactoryEntryHintLayout;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** The server owns discovery counts. Resolve the local key at display time, including mouse and unbound inputs. */
@SideOnly(Side.CLIENT)
public final class TeamShortcut {

    public static final KeyBinding OPEN = new KeyBinding(
        "key.gtswn.team",
        Keyboard.KEY_RBRACKET,
        "gtswn.monitor.key.category");
    private static Object connection;
    private static int ticks;

    private TeamShortcut() {}

    public static void register() {
        ClientRegistry.registerKeyBinding(OPEN);
    }

    public static void press() {
        if (!OPEN.isPressed()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (OPEN.getKeyCode() != 0 && mc.thePlayer != null
            && mc.theWorld != null
            && mc.currentScreen == null
            && !EngineeringModeController.isActive()) TeamScreen.requestOpen();
    }

    public static void acquired(Minecraft mc) {
        connection = mc.getNetHandler();
        ticks = 8 * 20;
    }

    public static void dismiss() {
        connection = null;
        ticks = 0;
    }

    public static void tick(Minecraft mc) {
        if (ticks == 0) return;
        if (mc.thePlayer == null || mc.theWorld == null || mc.getNetHandler() != connection) {
            dismiss();
        } else if (mc.currentScreen == null && !mc.gameSettings.hideGUI
            && !EngineeringModeController.isActive()
            && --ticks == 0) dismiss();
    }

    private static String action() {
        int key = OPEN.getKeyCode();
        return key == 0 ? StatCollector.translateToLocal("gtswn.team_hint.command")
            : StatCollector.translateToLocalFormatted("gtswn.team_hint.key", TerminalKeyNames.name(key));
    }

    public static void linked(Minecraft mc, int remaining) {
        mc.thePlayer.addChatMessage(new ChatComponentTranslation("gtswn.chat.tap.bind_notify", action(), remaining));
    }

    public static boolean draw(Minecraft mc, FactoryEntryHintLayout.Bounds terminal) {
        if (ticks == 0 || mc.getNetHandler() != connection) return false;
        FactoryEntryHint.drawLeft(mc, terminal, StatCollector.translateToLocal("gtswn.team_hint.title"), action());
        return true;
    }
}
