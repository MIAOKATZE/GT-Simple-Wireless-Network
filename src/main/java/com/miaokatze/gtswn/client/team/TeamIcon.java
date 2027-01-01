// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.team;

import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Platform;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ColorPickerDialog;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.team.TeamOp;
import com.miaokatze.miaoui.widget.MiaoButton;
import com.miaokatze.miaoui.widget.MiaoControls.MiaoSwatchPicker;
import com.miaokatze.miaoui.widget.MiaoDraw;

/** Name colors and the 16 by 16 icon are local drafts until their respective dialogs are confirmed. */
final class TeamIcon {

    private final IconDraft draft;
    private final Runnable cancel;
    private final int[] palette = IconDraft.COLORS.clone();
    private final String[] names = new String[palette.length];
    private int selected;

    TeamIcon(int[] source, Runnable cancel) {
        draft = new IconDraft(source);
        this.cancel = cancel;
        for (int i = 0; i < palette.length; i++) names[i] = hex(palette[i]);
    }

    private static String hex(int color) {
        return String.format("#%06X", color & 0xffffff);
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("gtswn.team.paint." + key);
    }

    static void nameColor(ModularPanel panel, int[] rgb) {
        IPanelHandler picker = IPanelHandler.simple(
            panel,
            (parent, player) -> new ColorPickerDialog(
                value -> { if (value != null) rgb[0] = value & 0xffffff; },
                rgb[0] | 0xff000000,
                false),
            true);
        panel.child(
            new MiaoButton(GtswnV9.SKIN).name("team_color")
                .label(tr("color"))
                .pos(10, 74)
                .size(66, 18)
                .action(() -> {
                    picker.deleteCachedPanel();
                    picker.openPanel();
                }));
        panel.child(MiaoDraw.canvas((ctx, w, h, theme) -> {
            GuiDraw.drawRect(
                0,
                0,
                w,
                h,
                GtswnV9.SKIN.skin()
                    .palette()
                    .divider());
            GuiDraw.drawRect(1, 1, w - 2, h - 2, 0xff000000 | rgb[0]);
        })
            .name("team_swatch")
            .pos(81, 76)
            .size(14, 14));
    }

    static void draw(int[] pixels, int x, int y, int size) {
        if (pixels == null || pixels.length != 256) return;
        Platform.setupDrawColor();
        try {
            Platform.startDrawing(Platform.DrawMode.QUADS, Platform.VertexFormat.POS_COLOR, b -> {
                float s = size / 16f;
                for (int i = 0; i < 256; i++) {
                    if (pixels[i] >>> 24 == 0) continue;
                    float left = x + (i % 16) * s, top = y + (i / 16) * s;
                    GuiDraw.drawRectRaw(b, left, top, left + s, top + s, pixels[i]);
                }
            });
        } finally {
            Platform.endDrawColor();
        }
    }

    ModularPanel build() {
        ModularPanel p = GtswnV9.panel("team_icon", 306, 210);
        p.child(GtswnV9.label("title", () -> tr("title"), 10, 6, 126, 16));
        p.child(GtswnV9.label("presets", () -> tr("presets"), 148, 6, 128, 16));
        p.child(
            MiaoDraw.canvas((ctx, w, h, t) -> draw(draft.pixels, 0, 0, 16))
                .name("preview")
                .pos(280, 5)
                .size(16, 16));
        p.child(
            new Canvas().name("pixels")
                .pos(10, 25)
                .size(128, 128));
        for (int i = 0; i < 24; i++) {
            int[] glyph = IconDraft.preset(i);
            MiaoButton button = new MiaoButton(GtswnV9.SKIN) {

                @Override
                public void draw(ModularGuiContext ctx, WidgetThemeEntry<?> theme) {
                    super.draw(ctx, theme);
                    TeamIcon.draw(glyph, 4, 3, 16);
                }
            };
            p.child(
                button.name("preset" + i)
                    .pos(148 + i % 6 * 25, 25 + i / 6 * 23)
                    .size(24, 22)
                    .action(() -> draft.replace(glyph)));
        }
        p.child(
            new MiaoSwatchPicker(GtswnV9.SKIN, palette, names, () -> selected, n -> selected = n).name("palette")
                .pos(148, 119)
                .size(148, 18));
        IPanelHandler color = IPanelHandler.simple(p, (parent, player) -> new ColorPickerDialog(value -> {
            if (value != null) {
                palette[selected] = value | 0xff000000;
                names[selected] = hex(value);
            }
        }, palette[selected], false), true);
        p.child(GtswnV9.button("color", () -> tr("color"), () -> {
            color.deleteCachedPanel();
            color.openPanel();
        })
            .pos(148, 139)
            .size(92, 18));
        p.child(
            GtswnV9.button("clear", () -> tr("clear"), () -> draft.replace(new int[256]))
                .pos(243, 139)
                .size(53, 18));
        p.child(GtswnV9.label("help", () -> tr("help"), 10, 160, 286, 14));
        p.child(
            GtswnV9.button("undo", () -> tr("undo"), draft::undo)
                .availableIf(draft::canUndo)
                .pos(10, 179)
                .size(62, 21));
        p.child(
            GtswnV9.button("redo", () -> tr("redo"), draft::redo)
                .availableIf(draft::canRedo)
                .pos(76, 179)
                .size(62, 21));
        p.child(
            GtswnV9.button("cancel", () -> tr("cancel"), cancel)
                .pos(148, 179)
                .size(72, 21));
        p.child(
            GtswnV9
                .button("save", () -> tr("save"), () -> TeamScreen.send(TeamOp.ICON, null, null, draft.pixels.clone()))
                .variant(MiaoButton.Variant.PRIMARY)
                .pos(224, 179)
                .size(72, 21));
        return p;
    }

    private final class Canvas extends Widget<Canvas> implements Interactable {

        @Override
        public void draw(ModularGuiContext ctx, WidgetThemeEntry<?> theme) {
            GuiDraw.drawRect(0, 0, 128, 128, 0xff243347);
            TeamIcon.draw(draft.pixels, 0, 0, 128);
            for (int i = 0; i <= 128; i += 8) {
                GuiDraw.drawRect(i, 0, 1, 129, 0x50829fba);
                GuiDraw.drawRect(0, i, 129, 1, 0x50829fba);
            }
        }

        private int cell() {
            int x = getContext().getMouseX(), y = getContext().getMouseY();
            return x < 0 || y < 0 || x >= 128 || y >= 128 ? -1 : x / 8 + 16 * (y / 8);
        }

        @Override
        public Result onMousePressed(int button) {
            int i = cell();
            if (i < 0 || button < 0 || button > 2) return Result.IGNORE;
            if (button == 2) {
                if (draft.pixels[i] >>> 24 != 0) {
                    palette[selected] = draft.pixels[i];
                    names[selected] = hex(palette[selected]);
                }
            } else draft.paint(i, button == 0 ? palette[selected] : 0, true);
            return Result.SUCCESS;
        }

        @Override
        public void onMouseDrag(int button, long elapsed) {
            if (button == 0 || button == 1) draft.paint(cell(), button == 0 ? palette[selected] : 0, false);
        }
    }
}
