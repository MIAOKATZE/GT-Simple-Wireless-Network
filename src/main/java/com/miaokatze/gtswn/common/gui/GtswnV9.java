// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.gui;

import java.util.function.Supplier;

import net.minecraft.util.EnumChatFormatting;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.miaokatze.miaoui.core.UiBehaviors;
import com.miaokatze.miaoui.skin.BuiltinSkins;
import com.miaokatze.miaoui.skin.UiSkin;
import com.miaokatze.miaoui.skin.V8Skins;
import com.miaokatze.miaoui.widget.MiaoButton;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoCard;

import codegt.mui2.v7.modules.StatusFooterDock;
import codegt.mui2.v7.modules.V7ModuleSkinAssets;
import codegt.mui2.v7.modules.V8ControlSurfaces;
import codegt.mui2.v7.modules.V8ControlSurfaces.Surface;
import codegt.mui2.v7.modules.VfdSegmentDisplay;

/** MiaoUI surfaces shared by the GTSWN terminal windows and their native container factories. */
public final class GtswnV9 {

    public static final String THEME_ID = "miaoui:v8_scifi";
    public static final UiSkin.Context SKIN = new UiSkin.Context(V8Skins.of(BuiltinSkins.SCIFI));

    public static final IDrawable PANEL = SKIN.skin()
        .surfaces()
        .panelBackground();
    public static final IDrawable LIST_PANEL = V8ControlSurfaces.texture(SKIN, Surface.INSET);
    public static final IDrawable BUTTON = V8ControlSurfaces.texture(SKIN, Surface.BUTTON_NORMAL);
    public static final IDrawable BUTTON_HOVER = V8ControlSurfaces.texture(SKIN, Surface.BUTTON_HOVER);
    public static final IDrawable BUTTON_DISABLED = V8ControlSurfaces.texture(SKIN, Surface.BUTTON_DISABLED);
    public static final IDrawable TAB_ACTIVE = V8ControlSurfaces.texture(SKIN, Surface.TAB_ACTIVE);
    public static final IDrawable TAB_INACTIVE = V8ControlSurfaces.texture(SKIN, Surface.TAB_INACTIVE);
    public static final IDrawable SLOT = V8ControlSurfaces.texture(SKIN, Surface.SLOT);
    public static final IDrawable ROW_HOVER = V8ControlSurfaces.texture(SKIN, Surface.ITEM_CELL_HOVER);

    private GtswnV9() {}

    public static <P extends ModularPanel> P style(P panel) {
        panel.themeOverride(THEME_ID)
            .disableThemeBackground(true)
            .background(PANEL);
        return panel;
    }

    public static ModularPanel panel(String name, int width, int height) {
        return GtswnMuiTheme.fit(style(new ModularPanel(name).size(width, height)));
    }

    public static MiaoCard card(String name, Supplier<String> title, int width, int height) {
        return new MiaoCard(SKIN).name(name)
            .title(title)
            .size(width, height);
    }

    public static ParentWidget<?> band(String name, int x, int y, int width, int height) {
        return new ParentWidget<>().name(name)
            .pos(x, y)
            .size(width, height)
            .background(V8ControlSurfaces.texture(SKIN, Surface.INSET));
    }

    public static Widget<?> label(String name, Supplier<String> value, int x, int y, int width, int height) {
        IDrawable text = (context, left, top, w, h, theme) -> {
            V7ModuleSkinAssets.Tokens tokens = V7ModuleSkinAssets.tokens(SKIN);
            UiBehaviors.drawFittedSingleLine(
                value.get(),
                left,
                top,
                w,
                h,
                tokens.textPrimary,
                !tokens.light,
                Alignment.CenterLeft);
        };
        return text.asWidget()
            .name(name)
            .pos(x, y)
            .size(width, height);
    }

    public static MiaoButton button(String name, Supplier<String> label, Runnable action) {
        return new MiaoButton(SKIN).name(name)
            .label(label)
            .action(action);
    }

    public static StatusFooterDock status(String name, Supplier<String> message) {
        return new StatusFooterDock(SKIN, name).message(message);
    }

    /** Shared for live energy readings and counters. Empty values leave the glass dark and show the live status. */
    public static ParentWidget<?> readout(String name, Supplier<String> number, String unit, Supplier<String> caption,
        int width, int height) {
        return readout(name, number, unit, caption, width, height, false);
    }

    public static ParentWidget<?> readout(String name, Supplier<String> number, String unit, Supplier<String> caption,
        int width, int height, boolean faceTooltip) {
        ParentWidget<?> result = new ParentWidget<>().name(name)
            .size(width, height);
        VfdSegmentDisplay display = new VfdSegmentDisplay(SKIN, name + ".value").value(number)
            .unit(() -> unit)
            .size(width, height)
            .setEnabledIf(
                widget -> !number.get()
                    .isEmpty());
        if (faceTooltip) display.tooltip(tooltip -> tooltip.addLine(IKey.dynamic(caption)))
            .tooltipAutoUpdate(true);
        result.child(display);
        result.child(
            label(name + ".status", caption, 1, 0, width - 2, height)
                .background(V8ControlSurfaces.texture(SKIN, Surface.INSET))
                .setEnabledIf(
                    widget -> number.get()
                        .isEmpty()));
        return result.tooltip(tooltip -> tooltip.addLine(IKey.dynamic(caption)))
            .tooltipAutoUpdate(true);
    }

    public static String plain(String value) {
        return EnumChatFormatting.getTextWithoutFormattingCodes(value);
    }
}
