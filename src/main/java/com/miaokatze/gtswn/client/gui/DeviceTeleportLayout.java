// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.miaokatze.miaoui.core.MiaoI18n;
import com.miaokatze.miaoui.core.UiBehaviors;
import com.miaokatze.miaoui.skin.UiSkin;
import com.miaokatze.miaoui.widget.MiaoButton;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoCalloutBanner;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoCard;
import com.miaokatze.miaoui.widget.MiaoDisplay.StatusTone;

import codegt.mui2.v7.modules.NixieTubeDisplay;
import codegt.mui2.v7.modules.StatusFooterDock;

/** Gives each coordinate its own glass while retaining the dialog's original state and close path. */
final class DeviceTeleportLayout {

    private static final String AXES = "XYZ";
    private static final String COORDINATE_SLOTS = "\u2007\u2007\u2007\u2007\u2007\u2007\u2007\u2007\u2007";
    private static final int WIDE_WIDTH = 584;
    private static final int SIDE = 12;
    private static final int GUTTER = 6;
    private static final int RACK_GAP = 4;
    private static final int CONTROLS_WIDTH = 132;

    private DeviceTeleportLayout() {}

    static final class Offer {

        private final String dimension;
        private final String[] axes;
        private final String[] tubeValues;
        private final String source;
        private final String cost;
        private final boolean repriced;

        public Offer(String dimension, String[] axes, String source, String cost, boolean repriced) {
            this.dimension = dimension;
            this.axes = axes;
            this.tubeValues = new String[axes.length];
            for (int axis = 0; axis < axes.length; axis++) {
                String value = axes[axis];
                int blanks = Math.max(0, COORDINATE_SLOTS.length() - value.length());
                tubeValues[axis] = COORDINATE_SLOTS.substring(0, blanks) + value;
            }
            this.source = source;
            this.cost = cost;
            this.repriced = repriced;
        }
    }

    static int panelWidth(int viewportWidth) {
        return viewportWidth >= WIDE_WIDTH + 40 ? WIDE_WIDTH : Math.min(344, Math.max(298, viewportWidth - 16));
    }

    public static void mount(ModularPanel panel, UiSkin.Context skin, int viewportWidth, Supplier<Offer> offer,
        BooleanSupplier submitted, Consumer<Boolean> reply) {
        int width = panelWidth(viewportWidth);
        boolean wide = width == WIDE_WIDTH;
        int height = wide ? 174 : 194;
        int bodyTop = 25;
        int bodyHeight = height - bodyTop - 10;
        int controlsX = width - SIDE - CONTROLS_WIDTH;
        int racksWidth = controlsX - SIDE - GUTTER;
        panel.removeAll();
        panel.size(width, height)
            .themeOverride(
                skin.skin()
                    .themeId())
            .background(
                skin.skin()
                    .surfaces()
                    .panelBackground());
        MiaoCard card = new MiaoCard(skin).title(tr("title"))
            .name("device.teleport.title")
            .size(width, height);
        panel.child(card);

        ParentWidget<?> racks = new ParentWidget<>().name("device.teleport.coordinates")
            .pos(SIDE, bodyTop)
            .size(racksWidth, bodyHeight);
        card.child(racks);
        mountAxes(racks, skin, wide, racksWidth, bodyHeight, offer);

        MiaoCard controls = new MiaoCard(skin).name("device.teleport.controls")
            .pos(controlsX, bodyTop)
            .size(CONTROLS_WIDTH, bodyHeight);
        card.child(controls);
        mountControls(controls, skin, bodyHeight, offer, submitted, reply);
        panel.scheduleResize();
    }

    private static void mountControls(MiaoCard controls, UiSkin.Context skin, int height, Supplier<Offer> offer,
        BooleanSupplier submitted, Consumer<Boolean> reply) {
        int x = 5;
        int width = CONTROLS_WIDTH - 2 * x;
        int y = (height - 132) / 2;
        controls.child(
            fact(skin, "dimension", () -> tr("dimension", offer.get().dimension), false).pos(x, y)
                .size(width, 16));
        controls.child(
            fact(skin, "source", () -> offer.get().source, false).pos(x, y + 20)
                .size(width, 18));
        controls.child(
            fact(skin, "cost", () -> offer.get().cost, true).pos(x, y + 41)
                .size(width, 18));
        controls.child(
            new MiaoCalloutBanner(skin, "warn", () -> tr("changed"), StatusTone.WARN).name("device.teleport.changed")
                .pos(x, y + 63)
                .size(width, 18)
                .setEnabledIf(widget -> offer.get().repriced && !submitted.getAsBoolean()));
        controls.child(
            new StatusFooterDock(skin, "device.teleport.pending").message(() -> tr("pending"))
                .tone(() -> StatusFooterDock.DockTone.PENDING)
                .pos(x, y + 63)
                .size(width, 18)
                .setEnabledIf(widget -> submitted.getAsBoolean()));
        controls.child(
            button(skin, submitted, reply, true)
                .label(() -> tr(offer.get().repriced && !submitted.getAsBoolean() ? "confirm_again" : "confirm"))
                .pos(x, y + 87)
                .size(width, 20));
        controls.child(
            button(skin, submitted, reply, false).pos(x, y + 111)
                .size(width, 20));
    }

    private static Widget<?> fact(UiSkin.Context skin, String name, Supplier<String> text, boolean emphasize) {
        IDrawable face = (context, x, y, width, height, theme) -> {
            UiSkin current = skin.skin();
            current.surfaces()
                .inset()
                .draw(context, x, y, width, height, theme);
            GuiDraw.drawRect(
                x + 2,
                y + 2,
                2,
                height - 4,
                emphasize ? current.palette()
                    .iconTintAccent()
                    : current.palette()
                        .statusInfo());
            UiBehaviors.drawFittedSingleLine(
                text.get(),
                x + 8,
                y,
                width - 12,
                height,
                current.palette()
                    .textBody(),
                current.palette()
                    .textShadowOnSurface(),
                Alignment.CenterLeft,
                false);
        };
        return face.asWidget()
            .name("device.teleport." + name);
    }

    private static void mountAxes(ParentWidget<?> racks, UiSkin.Context skin, boolean wide, int width, int height,
        Supplier<Offer> offer) {
        int rackWidth = wide ? (width - 2 * RACK_GAP) / AXES.length() : width;
        int rackHeight = wide ? 70 : (height - 2 * GUTTER) / AXES.length();
        int top = wide ? (height - rackHeight) / 2 : (height - 3 * rackHeight - 2 * GUTTER) / 2;
        for (int i = 0; i < AXES.length(); i++) {
            int axis = i;
            char label = AXES.charAt(axis);
            String name = "device.teleport.axis." + Character.toLowerCase(label);
            NixieTubeDisplay display = new NixieTubeDisplay(skin, name).themedHousing()
                .fieldLabel(label)
                .value(() -> offer.get().tubeValues[axis]);
            display.tooltip(tooltip -> tooltip.addLine(IKey.dynamic(() -> label + ": " + offer.get().axes[axis])))
                .tooltipAutoUpdate(true);
            int x = wide ? axis * (rackWidth + RACK_GAP) : 0;
            int y = wide ? top : top + axis * (rackHeight + GUTTER);
            racks.child(
                display.pos(x, y)
                    .size(rackWidth, rackHeight));
        }
    }

    private static MiaoButton button(UiSkin.Context skin, BooleanSupplier submitted, Consumer<Boolean> reply,
        boolean confirm) {
        String action = confirm ? "confirm" : "cancel";
        return new MiaoButton(skin).name("device.teleport." + action)
            .label(() -> tr(action))
            .variant(confirm ? MiaoButton.Variant.PRIMARY : MiaoButton.Variant.DEFAULT)
            .availableIf(() -> !submitted.getAsBoolean())
            .onMouseTapped(mouse -> {
                if (mouse != 0 || submitted.getAsBoolean()) return false;
                reply.accept(confirm);
                return true;
            });
    }

    public static String tr(String key, Object... args) {
        return MiaoI18n.tr("gtswn.device.teleport.v10." + key, args);
    }
}
