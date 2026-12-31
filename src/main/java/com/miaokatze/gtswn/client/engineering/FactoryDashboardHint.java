// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.engineering;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.config.Configuration;

import com.miaokatze.gtswn.client.TerminalHudCard;
import com.miaokatze.gtswn.client.TerminalKeyNames;
import com.miaokatze.miaokatzecore.api.ui.component.UiRect;
import com.miaokatze.miaokatzecore.api.ui.hud.MiaoTopHUD;
import com.miaokatze.miaokatzecore.client.ui.hud.MinecraftTopHudRenderer;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Mod-owned onboarding and persistence; Core draws passive cards without capturing any input. */
@SideOnly(Side.CLIENT)
public final class FactoryDashboardHint {

    private static final TerminalHudCard.Cue CUE = new TerminalHudCard.Cue();
    private static final long START = System.nanoTime();
    private static final Map<UUID, FactoryDashboardHintState> PLAYERS = new HashMap<>();
    private static Configuration preferences;
    private static UUID playerId;
    private static Object connection;
    private static FactoryDashboardHintState state;

    private FactoryDashboardHint() {}

    static void resetSession() {
        playerId = null;
        connection = null;
        state = null;
    }

    public static void tick(Minecraft mc) {
        if (ensure(mc)) state.observeFactory(EngineeringModeController.isActive(), now());
    }

    public static MiaoTopHUD.Card discovery(Minecraft mc) {
        if (!ensure(mc) || !state.discoveryVisible(now())) return null;
        int code = EngineeringModeController.isActive() ? FactoryShortcuts.dashboardKeyCode() : 0;
        if (code == 0) code = EngineeringModeController.DASHBOARD.getKeyCode();
        String detail = code == 0 ? text("click") : text("key", MiaoTopHUD.Tone.KEY.paint(TerminalKeyNames.name(code)));
        return CUE.get(text("title"), detail);
    }

    /** Acknowledge the theme cue only after it actually fitted below the dashboard's toolbar. */
    static void dashboard(Minecraft mc, WorkbenchLayout.Rect canvas) {
        if (!ensure(mc)) return;
        if (state.dashboardOpened()) save("opened");
        if (mc.gameSettings.hideGUI || !state.themePending() && !state.themeVisible(now())) return;
        MiaoTopHUD.Card cue = CUE.get(text("theme.title"), text("theme.detail"));
        if (draw(mc, canvas, cue) && state.showTheme(now())) save("theme_shown");
    }

    static boolean draw(Minecraft mc, WorkbenchLayout.Rect canvas, MiaoTopHUD.Card cue) {
        if (cue == null || canvas.w < 32 || canvas.h < 32) return false;
        UiRect viewport = new UiRect(canvas.x + 4, canvas.y + 4, canvas.w - 8, Math.min(60, canvas.h - 8));
        return MinecraftTopHudRenderer.draw(mc.fontRenderer, cue, viewport) != null;
    }

    /** Host cleanup must not erase the pending five-second normal-world reminder. */
    public static void close() {
        tick(Minecraft.getMinecraft());
    }

    private static boolean ensure(Minecraft mc) {
        if (mc.thePlayer == null || mc.theWorld == null || mc.thePlayer.isDead || mc.thePlayer.getHealth() <= 0) {
            disconnect();
            return false;
        }
        UUID id = mc.thePlayer.getUniqueID();
        if (id.equals(playerId) && connection == mc.getNetHandler()) return true;
        disconnect();
        if (preferences == null) {
            preferences = new Configuration(
                new File(
                    Loader.instance()
                        .getConfigDir(),
                    "gtswn/factory_dashboard_client.cfg"));
            preferences.load();
        }
        playerId = id;
        connection = mc.getNetHandler();
        state = PLAYERS.computeIfAbsent(
            id,
            key -> new FactoryDashboardHintState(
                preferences.get("opened", key.toString(), false)
                    .getBoolean(false),
                preferences.get("theme_shown", key.toString(), false)
                    .getBoolean(false)));
        return true;
    }

    private static void disconnect() {
        if (state != null) state.disconnect();
        playerId = null;
        connection = null;
        state = null;
    }

    private static void save(String category) {
        preferences.get(category, playerId.toString(), false)
            .set(true);
        preferences.save();
    }

    private static String text(String suffix, Object... args) {
        return StatCollector.translateToLocalFormatted("gtswn.factory_dashboard_hint." + suffix, args);
    }

    private static long now() {
        return (System.nanoTime() - START) / 1_000_000;
    }
}
