// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.gui;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Locale;

import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.widget.Widget;

import codegt.mui2.v7.modules.GtswnDynamoCrtTemplate;
import codegt.mui2.v7.modules.PixelMfdScreen;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.VoltageIndex;

/** One fixed instrument face. Both parts of the primary reading use the Core CRT at the same size. */
public final class DynamoRatedPowerFace extends Widget<DynamoRatedPowerFace> {

    private static final int RAISE = 12;
    private final DynamoSettingsDraft settings;
    private long displayed = -1;
    private Reading power;
    private String voltage;
    private String current;

    @SideOnly(Side.CLIENT)
    private PixelMfdScreen glass;
    @SideOnly(Side.CLIENT)
    private long measured;
    @SideOnly(Side.CLIENT)
    private int baseWidth, exponentWidth;

    DynamoRatedPowerFace(DynamoSettingsDraft settings) {
        this.settings = settings;
    }

    static final class Reading {

        private static final MathContext TWO_DIGITS = new MathContext(2, RoundingMode.HALF_UP);
        final String base;
        final String exponent;

        Reading(long value) {
            BigDecimal rounded = BigDecimal.valueOf(value)
                .round(TWO_DIGITS);
            int order = rounded.precision() - rounded.scale() - 1;
            base = rounded.movePointLeft(order)
                .setScale(1)
                .toPlainString() + " × 10";
            exponent = Integer.toString(order);
        }

        String text() {
            StringBuilder result = new StringBuilder(base);
            for (int i = 0; i < exponent.length(); i++) result.append("⁰¹²³⁴⁵⁶⁷⁸⁹".charAt(exponent.charAt(i) - '0'));
            return result.toString();
        }
    }

    private void updateReading() {
        if (displayed == settings.value()) return;
        displayed = settings.value();
        long volts = GTValues.V[settings.tier()];
        int amps = settings.amperage();
        power = new Reading(volts * amps);
        voltage = String.format(Locale.ROOT, "%,d V", volts);
        current = String.format(Locale.ROOT, "%,d A", amps);
    }

    public String primaryReading() {
        updateReading();
        return power.text();
    }

    public String voltageReading() {
        updateReading();
        return voltage;
    }

    public String currentReading() {
        updateReading();
        return current;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void draw(ModularGuiContext context, WidgetThemeEntry<?> theme) {
        if (glass == null) {
            glass = new PixelMfdScreen(GtswnV9.SKIN, "wireless_link_dynamo.crt.glass").readoutOnly()
                .header(() -> WirelessLinkDynamoGui.text("power") + " · " + GTValues.VN[settings.tier()])
                .primary(() -> "", () -> "");
        }
        int w = getArea().width;
        int h = getArea().height;
        glass.getArea()
            .setSize(w, h);
        glass.draw(context, theme);
        updateReading();
        if (displayed != measured) {
            measured = displayed;
            baseWidth = GtswnDynamoCrtTemplate.span(power.base);
            exponentWidth = GtswnDynamoCrtTemplate.span(power.exponent);
        }
        int separator = h - 38;
        int x = (w - baseWidth - exponentWidth) / 2;
        int top = 22 + (separator - 22 - GtswnDynamoCrtTemplate.HEIGHT - RAISE) / 2;
        GtswnDynamoCrtTemplate.reading(power.base, x, top + RAISE, baseWidth);
        GtswnDynamoCrtTemplate.reading(power.exponent, x + baseWidth, top, exponentWidth);
        int middle = w / 2;
        GuiDraw.drawRect(10, separator, w - 20, 1, 0x805C9DAF);
        GuiDraw.drawRect(middle, separator + 3, 1, 25, 0x70447986);
        GtswnDynamoCrtTemplate.channel(
            9,
            separator + 2,
            middle - 12,
            WirelessLinkDynamoGui.text("voltage"),
            voltage,
            settings.tier() / (double) VoltageIndex.MAX);
        GtswnDynamoCrtTemplate.channel(
            middle + 4,
            separator + 2,
            middle - 13,
            WirelessLinkDynamoGui.text("current"),
            current,
            DynamoSettingsDraft.sliderPosition(settings.amperage()));
    }
}
