// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.gui;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import com.cleanroommc.modularui.api.widget.IGuiAction;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.Widget;
import com.miaokatze.miaoui.core.UiBehaviors;
import com.miaokatze.miaoui.skin.UiSkin;

import codegt.mui2.v7.modules.V7ModuleSkinAssets;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.VoltageIndex;

/** Two physical cursors with one gesture receiver each. The fine trim springs back on release. */
public final class DynamoCursors {

    private DynamoCursors() {}

    static void thumb(int x, int y, V7ModuleSkinAssets.Tokens c) {
        GuiDraw.drawRect(x - 4, y - 5, 9, 3, c.outline);
        GuiDraw.drawRect(x - 3, y - 4, 7, 3, c.accentBright);
        GuiDraw.drawRect(x - 2, y - 1, 5, 2, c.accent);
        GuiDraw.drawRect(x - 1, y + 1, 3, 1, c.accentBright);
        GuiDraw.drawRect(x, y + 2, 1, 1, c.accentBright);
    }

    public static final class TierCursor extends Widget<TierCursor> implements Interactable {

        private final UiSkin.Context skin;
        private final IntSupplier tier;
        private final IntConsumer setter;
        private final int topTier;
        private int startY;
        private boolean held, dragged;
        private long releaseNanos;

        public TierCursor(UiSkin.Context skin, IntSupplier tier, IntConsumer setter, int topTier) {
            this.skin = skin;
            this.tier = tier;
            this.setter = setter;
            this.topTier = topTier;
            listenGuiAction((IGuiAction.MouseReleased) button -> {
                if (button != 0 || !held) return false;
                if (!dragged) {
                    int before = tier.getAsInt();
                    int delta = yAt(before) - startY;
                    if (Math.abs(delta) > 2)
                        setter.accept(Math.max(0, Math.min(topTier, before + Integer.signum(delta))));
                }
                held = false;
                releaseNanos = System.nanoTime();
                return true;
            });
        }

        private int travel() {
            return getArea().height - 12;
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void drawForeground(ModularGuiContext context) {
            if (!held && System.nanoTime() - releaseNanos >= 650000000L) super.drawForeground(context);
        }

        private int yAt(int value) {
            return 5 + Math.round(travel() * (topTier - value) / (float) topTier);
        }

        @Override
        public Result onMousePressed(int button) {
            if (button != 0) return Result.IGNORE;
            held = true;
            dragged = false;
            startY = getContext().getMouseY();
            return Result.SUCCESS;
        }

        @Override
        public void onMouseDrag(int button, long elapsed) {
            if (button != 0 || !held) return;
            int y = getContext().getMouseY();
            if (!dragged && Math.abs(y - startY) < 3) return;
            dragged = true;
            int value = topTier - Math.round(topTier * (y - 5) / (float) travel());
            setter.accept(Math.max(0, Math.min(topTier, value)));
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void draw(ModularGuiContext ctx, WidgetThemeEntry<?> theme) {
            V7ModuleSkinAssets.Tokens c = V7ModuleSkinAssets.tokens(skin);
            int x = 12;
            GuiDraw.drawRect(x - 1, 4, 3, travel() + 3, c.gridLine);
            GuiDraw.drawRect(x, 5, 1, travel() + 1, c.axisLine);
            for (int v = 0; v <= topTier; v++) {
                int yy = yAt(v);
                boolean major = v == topTier || v == VoltageIndex.ZPM || v == 0;
                GuiDraw.drawRect(x + 2, yy, major ? 9 : 5, 1, v == tier.getAsInt() ? c.accentBright : c.axisLine);
                if (major) {
                    String label = GTValues.VN[v];
                    UiBehaviors.drawFittedSingleLine(
                        label,
                        x + 14,
                        yy - 4,
                        getArea().width - x - 15,
                        8,
                        c.textMuted,
                        false,
                        Alignment.CenterLeft);
                }
            }
            int y = yAt(tier.getAsInt());
            GuiDraw.drawRect(1, y - 4, 5, 9, c.outline);
            GuiDraw.drawRect(2, y - 3, 4, 7, c.accentBright);
            GuiDraw.drawRect(6, y - 2, 2, 5, c.accent);
            GuiDraw.drawRect(8, y - 1, 2, 3, c.accentBright);
            GuiDraw.drawRect(10, y, 2, 1, c.accentBright);
        }
    }

    public static final class TrimCursor extends Widget<TrimCursor> implements Interactable {

        private final UiSkin.Context skin;
        private final IntConsumer step;
        private boolean held;
        private int direction;
        private long releaseNanos;

        public TrimCursor(UiSkin.Context skin, IntConsumer step) {
            this.skin = skin;
            this.step = step;
            listenGuiAction((IGuiAction.MouseReleased) button -> {
                if (button != 0 || !held) return false;
                if (direction != 0) step.accept(direction);
                held = false;
                direction = 0;
                releaseNanos = System.nanoTime();
                return true;
            });
        }

        public int position() {
            return direction;
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void drawForeground(ModularGuiContext context) {
            if (!held && System.nanoTime() - releaseNanos >= 650000000L) super.drawForeground(context);
        }

        private void followPointer() {
            int dx = getContext().getMouseX() - getArea().width / 2;
            direction = Math.abs(dx) < 5 ? 0 : Integer.signum(dx);
        }

        @Override
        public Result onMousePressed(int button) {
            if (button != 0) return Result.IGNORE;
            held = true;
            followPointer();
            return Result.SUCCESS;
        }

        @Override
        public void onMouseDrag(int button, long elapsed) {
            if (button == 0 && held) followPointer();
        }

        @Override
        @SideOnly(Side.CLIENT)
        public void draw(ModularGuiContext ctx, WidgetThemeEntry<?> theme) {
            V7ModuleSkinAssets.Tokens c = V7ModuleSkinAssets.tokens(skin);
            int center = getArea().width / 2, y = getArea().height / 2 + 2;
            int travel = Math.max(5, center - 17);
            int left = center - travel, right = center + travel;
            GuiDraw.drawRect(left, y - 1, right - left + 1, 3, c.gridLine);
            GuiDraw.drawRect(left, y, right - left + 1, 1, c.axisLine);
            for (int i = -1; i <= 1; i++) GuiDraw.drawRect(center + travel * i, y + 1, 1, 4, c.axisLine);
            GuiDraw.drawRect(4, y - 1, 6, 1, c.textMuted);
            GuiDraw.drawRect(getArea().width - 10, y - 1, 6, 1, c.textMuted);
            GuiDraw.drawRect(getArea().width - 8, y - 3, 1, 5, c.textMuted);
            thumb(center + direction * travel, y - 3, c);
        }
    }
}
