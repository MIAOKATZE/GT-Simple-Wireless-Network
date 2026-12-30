// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.engineering;

import static com.miaokatze.gtswn.common.tile.screen.ScreenStructureUtil.*;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.opengl.GL11;

import com.miaokatze.gtswn.client.engineering.WorkbenchLayout.Rect;
import com.miaokatze.gtswn.client.engineering.desktop.DashboardTheme;
import com.miaokatze.gtswn.client.engineering.desktop.WidgetEffects;
import com.miaokatze.gtswn.client.engineering.desktop.WidgetPresentation;
import com.miaokatze.gtswn.common.dashboard.Board;
import com.miaokatze.gtswn.network.DashboardPacket;
import com.miaokatze.miaokatzecore.client.render.GlScope;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** One retained drawing per wall, never a special renderer on each tile. */
public final class WallRenderer {

    private final Map<UUID, Display> displays = new HashMap<>();
    private int tick;

    private static final class Display {

        int expires, list;
        DashboardPacket pos;
        Board data;

        void release() {
            if (list != 0) GL11.glDeleteLists(list, 1);
            list = 0;
        }
    }

    void clear() {
        displays.values()
            .forEach(Display::release);
        displays.clear();
    }

    void tick() {
        tick++;
        displays.values()
            .removeIf(d -> {
                if (tick < d.expires) return false;
                d.release();
                return true;
            });
    }

    void receive(DashboardPacket p) {
        if (p.w < 1 || p.h < 1 || p.w > 64 || p.h > 64 || p.face > 5) return;
        Display d = displays.get(p.id);
        if (p.action == DashboardPacket.DISPLAY) {
            Board board = Board.decode(p.data, false);
            if (board == null) return;
            if (d == null) {
                if (displays.size() >= 128) return;
                displays.put(p.id, d = new Display());
            }
            d.release();
            d.data = board;
        }
        if (d == null) return;
        if (d.pos != null && (d.pos.w != p.w || d.pos.h != p.h)) d.release();
        d.pos = p;
        d.expires = tick + 65;
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        if (displays.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        Entity e = mc.renderViewEntity;
        if (e == null) return;
        double x = e.lastTickPosX + (e.posX - e.lastTickPosX) * event.partialTicks,
            y = e.lastTickPosY + (e.posY - e.lastTickPosY) * event.partialTicks,
            z = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * event.partialTicks;
        Frustrum frustum = new Frustrum();
        frustum.setPosition(x, y, z);
        int builds = 2;
        for (Display d : displays.values()) {
            DashboardPacket p = d.pos;
            int f = p.face;
            ForgeDirection normal = ForgeDirection.getOrientation(f);
            double a = p.x + .5 + (p.w - 1) * RIGHT_X[f] * .5, b = p.y + .5 + (p.h - 1) * DOWN_Y[f] * .5,
                c = p.z + .5 + ((p.w - 1) * RIGHT_Z[f] + (p.h - 1) * DOWN_Z[f]) * .5;
            if ((x - a) * normal.offsetX + (y - b) * normal.offsetY + (z - c) * normal.offsetZ <= .5) continue;
            double dx = (f < 4 ? p.w : 1) * .5, dy = (f < 2 ? 1 : p.h) * .5, dz = (f < 2 ? p.h : f < 4 ? 1 : p.w) * .5;
            if (!frustum
                .isBoundingBoxInFrustum(AxisAlignedBB.getBoundingBox(a - dx, b - dy, c - dz, a + dx, b + dy, c + dz)))
                continue;
            if (d.list == 0 && builds-- <= 0) continue;
            try (GlScope ignored = new GlScope()) {
                GL11.glTranslated(a - x, b - y, c - z);
                if (f < 2) GL11.glRotated(f == 0 ? 90 : -90, 1, 0, 0);
                else GL11.glRotated(f == 2 ? 180 : f == 4 ? -90 : f == 5 ? 90 : 0, 0, 1, 0);
                GL11.glTranslated(0, 0, .503);
                GL11.glScaled(1. / 128, -1. / 128, -1. / 128);
                GL11.glDisable(GL11.GL_LIGHTING);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glEnable(GL11.GL_DEPTH_TEST);
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
                if (d.list == 0) {
                    d.list = GL11.glGenLists(1);
                    if (d.list == 0) continue;
                    GL11.glNewList(d.list, GL11.GL_COMPILE);
                    try {
                        paint(mc.fontRenderer, d.data, p.w * 128 - 32, p.h * 128 - 32);
                    } finally {
                        GL11.glEndList();
                    }
                }
                GL11.glCallList(d.list);
            }
        }
    }

    static void paint(FontRenderer font, Board board, int width, int height) {
        DashboardTheme t = DashboardTheme.values()[board.theme];
        GL11.glDepthMask(false);
        Gui.drawRect(-width / 2, -height / 2, width / 2, height / 2, t.background);
        int left = Integer.MAX_VALUE, top = left, right = Integer.MIN_VALUE, bottom = right;
        for (Board.Card c : board.cards) {
            left = Math.min(left, c.x);
            top = Math.min(top, c.y);
            right = Math.max(right, c.x + c.w);
            bottom = Math.max(bottom, c.y + c.h);
        }
        double scale = Math.min(width / (64. * (right - left)), height / (64. * (bottom - top)));
        GL11.glScaled(scale, scale, 1);
        FactoryDashboardArt.theme(t);
        int detail = 0;
        for (Board.Card c : board.cards) {
            int x = 32 * (2 * c.x - left - right) + 3, y = 32 * (2 * c.y - top - bottom) + 3, w = c.w * 64 - 6,
                h = c.h * 64 - 6;
            Rect rect = new Rect(x, y, w, h);
            WidgetEffects effects = new WidgetEffects(
                WidgetEffects.Style.values()[c.style],
                false,
                c.accent,
                0,
                c.intensity,
                c.glow);
            WidgetPresentation form = WidgetPresentation.values()[c.form];
            int accent = c.cached ? t.warning : FactoryDashboardArt.readableAccent(effects.accentColor);
            boolean full = detail++ < 64 && w <= 1024 && h <= 768;
            if (full) FactoryDashboardArt.card(rect, effects, .25);
            else Gui.drawRect(x, y, x + w, y + h, t.cardTop);
            Gui.drawRect(x + 1, y + 1, x + w - 1, y + 22, t.header);
            Gui.drawRect(x + 1, y + 1, x + 28, y + 2, c.color);
            Gui.drawRect(x + 1, y + 22, x + w - 1, y + 23, c.color);
            label(
                font,
                (c.cached ? DashboardClient.tr("cached") + " " : "") + c.title,
                x + 7,
                y + 7,
                w - 14,
                1,
                t.text);
            String[] lines = c.value.split("\n", 8);
            int row = y + 31;
            if (full && form == WidgetPresentation.GAUGE && h >= 156 && w >= 120) {
                int radius = Math.min(w - 34, h - 59) / 2, cx = x + w / 2, cy = y + 38 + radius;
                if (c.stock) FactoryDashboardArt
                    .stockDial(cx, cy, radius, c.fraction >= 0 || !c.value.equals("—"), .25, effects, accent);
                else FactoryDashboardArt.dial(cx, cy, radius, c.fraction < 0 ? null : c.fraction, accent, effects);
                int maxWidth = radius * 2 - 32;
                float size = Math.min(2f, maxWidth / (float) Math.max(1, font.getStringWidth(lines[0])));
                label(
                    font,
                    lines[0],
                    cx - (int) (Math.min(maxWidth, font.getStringWidth(lines[0]) * Math.max(.65f, size)) / 2),
                    cy - 12,
                    maxWidth,
                    size,
                    accent);
                if (!c.caption.isEmpty()) label(
                    font,
                    c.caption,
                    cx - Math.min(maxWidth, font.getStringWidth(c.caption)) / 2,
                    cy + 11,
                    maxWidth,
                    1,
                    t.text);
                if (!c.detail.isEmpty()) label(font, c.detail, x + 10, y + h - 14, w - 20, .88f, t.muted);
                continue;
            }
            if (full && form == WidgetPresentation.CLOCK_FACE && h >= 176) {
                ClockFaceLayout clock = new ClockFaceLayout(new Rect(x + (w - 122) / 2, y, 122, h), 1, 0);
                DashboardClockDrawing.draw(clock, c.seconds < 0 ? null : new DashboardClock(c.seconds), t, effects);
                row = clock.source.y;
            }
            if (form == WidgetPresentation.BAR && h > 90) FactoryDashboardArt
                .bar(new Rect(x + 11, y + h - 22, w - 22, 5), c.fraction < 0 ? null : c.fraction, accent);
            float size = Math.min(2.1f, (y + h - row - 4) / (float) (lines.length * 12));
            for (String line : lines) {
                if (row + 9 > y + h) break;
                label(font, line, x + 10, row, w - 20, size, row == y + 31 ? accent : t.text);
                row += Math.ceil(12 * Math.max(.75f, size));
                size = Math.min(size, 1.2f);
            }
            if (!c.caption.isEmpty() && row + 12 <= y + h) {
                label(font, c.caption, x + 11, row, w - 22, 1, t.muted);
                row += 18;
            }
            if (!c.detail.isEmpty() && row + 12 <= y + h) label(font, c.detail, x + 11, row, w - 22, 1, t.muted);
            if (!c.foot.isEmpty() && row + 30 <= y + h) label(font, c.foot, x + 11, y + h - 15, w - 22, .9f, t.muted);
            if (c.trend.length > 1 && row < y + h - 10) {
                double min = Arrays.stream(c.trend)
                    .min()
                    .getAsDouble(),
                    max = Arrays.stream(c.trend)
                        .max()
                        .getAsDouble();
                double[] values = new double[c.trend.length];
                long[] ticks = new long[values.length];
                for (int i = 0; i < values.length; i++) {
                    ticks[i] = i;
                    values[i] = min == max ? .5 : (c.trend[i] - min) / (max - min);
                }
                Rect plot = new Rect(x + 10, row, w - 20, y + h - row - 8);
                if (form == WidgetPresentation.BARS || form == WidgetPresentation.COMBO) FactoryDashboardArt
                    .bars(plot, values, ticks, 0, accent, form == WidgetPresentation.COMBO, .25, effects);
                if (form != WidgetPresentation.BARS) FactoryDashboardArt.trend(plot, values, ticks, accent, effects);
            }
        }
    }

    private static void label(FontRenderer font, String value, int x, int y, int width, float desired, int color) {
        float scale = Math.min(desired, Math.max(.65f, width / (float) Math.max(1, font.getStringWidth(value))));
        GL11.glPushMatrix();
        GL11.glTranslated(x, y, 0);
        GL11.glScalef(scale, scale, 1);
        font.drawString(font.trimStringToWidth(value, (int) (width / scale)), 0, 0, color);
        GL11.glPopMatrix();
    }
}
