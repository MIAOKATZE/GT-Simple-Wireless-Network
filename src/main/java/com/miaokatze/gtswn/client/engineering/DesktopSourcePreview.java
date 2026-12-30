// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.engineering;

import net.minecraft.client.gui.FontRenderer;

import org.lwjgl.opengl.GL11;

import com.cleanroommc.modularui.drawable.FluidDrawable;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.screen.viewport.GuiContext;
import com.cleanroommc.modularui.theme.WidgetTheme;
import com.miaokatze.gtswn.client.PortableMonitorClientCache;
import com.miaokatze.gtswn.client.engineering.desktop.DashboardTheme;
import com.miaokatze.gtswn.client.engineering.desktop.ResourceBinding;
import com.miaokatze.gtswn.client.engineering.desktop.ScreenBinding;
import com.miaokatze.gtswn.client.engineering.desktop.WidgetResources;
import com.miaokatze.gtswn.common.util.FormatUtil;
import com.miaokatze.gtswn.network.PacketSyncPortableMonitor.Panel;
import com.miaokatze.gtswn.network.PacketSyncPortableMonitor.Row;
import com.miaokatze.miaokatzecore.api.ui.component.UiRect;
import com.miaokatze.miaokatzecore.api.ui.component.UiRenderer;
import com.miaokatze.miaokatzecore.client.render.GlScope;

/** Selector previews read the existing authorized cache, without guessing item identities. */
final class DesktopSourcePreview {

    private static final ItemDrawable ITEM = new ItemDrawable();
    private static final FluidDrawable FLUID = new FluidDrawable();
    private static final WidgetTheme ICON_THEME = WidgetTheme.whiteTextShadow(16, 16, null);

    private static DashboardTheme theme = DashboardTheme.STANDARD;

    private DesktopSourcePreview() {}

    static void theme(DashboardTheme value) {
        theme = value;
    }

    static String screenTitle(ScreenBinding binding) {
        int index = WidgetResources.screenChoices()
            .indexOf(binding);
        return FactoryDesktop.tr("binding.screen.entry") + " " + (index < 0 ? "?" : index + 1);
    }

    static boolean category(ScreenBinding binding, int category) {
        if (category == 0) return true;
        Panel panel = WidgetResources.readScreen(binding).panel;
        return panel != null && (category == 1 ? panel.aeConnected : !panel.currentEnergy.isEmpty());
    }

    static String screenSummary(ScreenBinding binding) {
        WidgetResources.ScreenReading reading = WidgetResources.readScreen(binding);
        Panel panel = reading.panel;
        if (panel == null) return FactoryDesktop.tr("binding.screen.state." + reading.reason);
        int items = 0, fluids = 0;
        for (Row row : panel.rows) {
            if (row.kind == 1) items++;
            if (row.kind == 2) fluids++;
        }
        return (panel.currentEnergy.isEmpty() ? "" : "EU · ") + (panel.aeConnected
            ? "AE · " + FactoryDesktop
                .tr("resource.items") + " " + items + " · " + FactoryDesktop.tr("resource.fluids") + " " + fluids
            : FactoryDesktop.tr("binding.screen.ae.offline"));
    }

    static void screen(FontRenderer font, UiRenderer renderer, UiRect bounds, ScreenBinding binding) {
        line(font, renderer, screenTitle(binding) + " · " + screenSummary(binding), bounds, 5, 4, theme.text);
        Panel panel = WidgetResources.readScreen(binding).panel;
        StringBuilder preview = new StringBuilder();
        if (panel != null) for (Row row : panel.rows) {
            if (row.kind != 1 && row.kind != 2) continue;
            if (preview.length() > 0) preview.append(" · ");
            preview.append(PortableMonitorClientCache.displayName(row))
                .append(" × ")
                .append(row.amount);
            if (preview.length() > 100) break;
        }
        if (preview.length() == 0) preview.append(FactoryDesktop.tr("binding.screen.content.empty"));
        line(font, renderer, preview.toString(), bounds, 5, 17, theme.accent);
        line(font, renderer, WidgetResources.screenLabel(binding), bounds, 5, 30, theme.muted);
    }

    static void resource(FontRenderer font, UiRenderer renderer, UiRect bounds, ResourceBinding binding) {
        WidgetResources.Reading reading = WidgetResources.read(binding);
        Row row = reading.row;
        int x = (int) bounds.x + 4, y = (int) bounds.y + 8;
        try (GlScope ignored = new GlScope()) {
            GL11.glColor4f(1, 1, 1, 1);
            if (row != null && row.icon != null && row.kind == 1 && row.icon.item != null) ITEM.setItem(row.icon.item)
                .draw(GuiContext.getDefault(), x, y, 16, 16, ICON_THEME);
            else if (row != null && row.icon != null && row.kind == 2 && row.icon.fluid != null)
                FLUID.setFluid(row.icon.fluid)
                    .draw(GuiContext.getDefault(), x, y, 16, 16, ICON_THEME);
            else renderer.text("?", x + 5, y + 4, theme.muted);
        }
        line(
            font,
            renderer,
            row == null ? binding.name : PortableMonitorClientCache.displayName(row),
            bounds,
            24,
            4,
            theme.text);
        String amount = row == null ? "—" : row.amount + (row.kind == 2 ? " mB" : "");
        String rate = WidgetResources.rateKnown(reading.panel, row)
            ? FormatUtil.formatMetricDouble(row.rate) + (row.kind == 2 ? " mB/min" : "/min")
            : "—";
        line(font, renderer, amount + " · " + rate, bounds, 24, 17, theme.accent);
    }

    static void line(FontRenderer font, UiRenderer renderer, String text, UiRect bounds, int x, int y, int color) {
        int width = Math.max(0, (int) bounds.width - x - 5);
        String clipped = com.miaokatze.gtswn.client.gui.GuiLayoutMath.ellipsis(text, width, "…", font::getStringWidth);
        renderer.text(clipped, bounds.x + x, bounds.y + y, color);
    }
}
