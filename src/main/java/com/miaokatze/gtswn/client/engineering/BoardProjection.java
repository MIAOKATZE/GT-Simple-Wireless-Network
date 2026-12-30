// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.engineering;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.util.EnumChatFormatting;

import com.miaokatze.gtswn.client.PortableMonitorClientCache;
import com.miaokatze.gtswn.client.engineering.board.PortableSuperDashboard;
import com.miaokatze.gtswn.client.engineering.desktop.DashboardTheme;
import com.miaokatze.gtswn.client.engineering.desktop.DesktopDeviceSources;
import com.miaokatze.gtswn.client.engineering.desktop.DesktopLayout;
import com.miaokatze.gtswn.client.engineering.desktop.WidgetEffects;
import com.miaokatze.gtswn.client.engineering.desktop.WidgetKind;
import com.miaokatze.gtswn.client.engineering.desktop.WidgetResources;
import com.miaokatze.gtswn.client.engineering.desktop.WidgetSpec;
import com.miaokatze.gtswn.client.engineering.terminal.EngineeringTerminalHudSnapshot;
import com.miaokatze.gtswn.common.dashboard.Board;
import com.miaokatze.gtswn.common.engineering.EngineeringSnapshot;
import com.miaokatze.gtswn.network.PacketSyncPortableMonitor.Row;

/** Project only selected, saved cards. Never export the desktop file, item NBT or terminal credentials. */
final class BoardProjection {

    private BoardProjection() {}

    static String clean(String text, int max) {
        if (text == null) return "";
        String value = EnumChatFormatting.getTextWithoutFormattingCodes(text)
            .replaceAll("[\\p{Cntrl}&&[^\n]]|§", "");
        return value.substring(0, Math.min(value.length(), max));
    }

    static Board capture(DesktopLayout layout, String selected, boolean offline) {
        Board board = new Board();
        board.offline = offline;
        board.theme = layout.theme()
            .ordinal();
        EngineeringTerminalHudSnapshot snapshot = EngineeringTerminalHudSnapshot
            .capture(Minecraft.getMinecraft().thePlayer);
        FactoryDashboard.refreshReadings(snapshot);
        EngineeringSnapshot power = EngineeringDashboardCache.displaySnapshot();
        WirelessGridReading grid = WirelessGridReading.readTerminal();
        for (WidgetSpec widget : layout.widgets()) {
            if (!selected.equals("*") && !selected.equals(widget.id)) continue;
            Board.Card c = new Board.Card();
            c.x = widget.column;
            c.y = widget.row;
            c.w = widget.columns;
            c.h = widget.rows;
            DashboardTheme palette = layout.theme();
            c.color = widget.borderColor == WidgetSpec.DEFAULT_BORDER_COLOR ? palette.edge : widget.borderColor;
            c.accent = widget.effects.accentColor == WidgetEffects.DEFAULT.accentColor ? palette.accent
                : widget.effects.accentColor;
            c.form = widget.presentation.ordinal();
            c.style = widget.effects.style.ordinal();
            c.columns = widget.displayColumns;
            c.speed = widget.effects.animated ? (float) widget.effects.speed : 0;
            c.intensity = (float) widget.effects.intensity;
            c.glow = (float) widget.effects.glow;
            c.target = widget.userTarget == null ? 0 : widget.userTarget;
            c.stock = widget.kind == WidgetKind.WIRELESS && c.target == 0;
            if (widget.kind == WidgetKind.MACHINES) {
                if (snapshot.device.terminalId != null) c.source = snapshot.device.terminalId.toString();
                if (c.target == 0) c.fraction = FactoryDashboard.runningFraction();
            }
            c.title = clean(FactoryDesktop.label(widget), 96);
            if (widget.kind == WidgetKind.MACHINES) {
                c.caption = clean(FactoryDesktop.tr("metric." + widget.metricField), 64);
                if (snapshot.device.fresh) c.detail = clean(FactoryDashboard.deviceCountFoot(), 128);
                c.foot = clean(FactoryDashboard.sourceQuality(snapshot.device), 96);
            }
            c.kind = widget.kind.name();
            c.metric = widget.metricField == null ? "" : widget.metricField;
            if (widget.device != null) {
                c.source = widget.device.source.toString();
                c.key = widget.device.key;
                c.cached = !DesktopDeviceSources.read(widget.device)
                    .live();
            }
            List<String> values = new ArrayList<>();
            if (widget.kind.isInformation()) {
                if (widget.kind == WidgetKind.CLOCK) {
                    DashboardClock clock = DashboardInformation.clock(widget.clockSourceField());
                    if (clock != null) c.seconds = clock.hour * 43200;
                    List<String> fields = widget.informationFields();
                    if (!fields.isEmpty() && fields.stream()
                        .allMatch(f -> f.equals("gameTime") || f.equals("gameDay")))
                        c.metric = String.join(",", fields);
                }
                for (String field : widget.informationFields()) {
                    String value = DashboardInformation.value(field);
                    if (value != null && !value.isEmpty()) {
                        boolean labeled = field.equals("health") || field.equals("food")
                            || field.equals("level")
                            || field.equals("gameDay");
                        values.add(labeled ? FactoryDesktop.tr("field." + field) + " " + value : value);
                    }
                }
            } else if (widget.kind == WidgetKind.RESOURCES) {
                if (widget.resource != null) {
                    WidgetResources.Reading r = WidgetResources.display(widget.resource);
                    c.source = widget.resource.source.toString();
                    c.key = widget.resource.key;
                    c.panel = widget.resource.screen.toString();
                    if (r.row != null) values.add(row(r.row));
                    c.cached = !PortableSuperDashboard.available(r.panel);
                } else if (!widget.singleResource) {
                    WidgetResources.ScreenReading r = WidgetResources.displayScreen(widget.screen);
                    c.cached = !PortableSuperDashboard.available(r.panel);
                    if (r.panel != null) for (Row row : r.panel.rows) {
                        if (values.size() >= 6) break;
                        values.add(row(row));
                    }
                }
            } else if (widget.kind == WidgetKind.HISTORY || widget.kind == WidgetKind.WIRELESS) {
                boolean rate = "netRate".equals(c.metric);
                BigDecimal value = rate ? grid.rate(widget.averageRate, widget.averageWindowSeconds) : grid.stored;
                if (value != null && c.target > 0)
                    c.fraction = Math.min(1, Math.max(0, value.doubleValue() / c.target));
                if (value != null) values.add(widget.numberFormat.format(value) + (rate ? " EU/t" : " EU"));
                if (widget.kind == WidgetKind.HISTORY) c.trend = grid.history.stream()
                    .skip(Math.max(0, grid.history.size() - 48))
                    .mapToDouble(s -> s.eu.doubleValue())
                    .filter(Double::isFinite)
                    .toArray();
                c.cached = !grid.fresh;
            } else if (widget.kind == WidgetKind.ATTENTION) {
                for (com.miaokatze.gtswn.network.PacketSyncDeviceTerminalData.Entry entry : snapshot.device.devices) {
                    if (FactoryMachineFilter.ATTENTION
                        .matches(entry, true, com.miaokatze.gtswn.client.DevicePowerFilter.ALL))
                        values.add(com.miaokatze.gtswn.client.DeviceTerminalNames.plainName(entry));
                    if (values.size() == 6) break;
                }
                if (values.isEmpty() && snapshot.device.fresh) values.add("0");
                c.cached = !snapshot.device.fresh;
            } else {
                BigDecimal value = FactoryDashboard.metric(widget, power, snapshot);
                if (value != null) {
                    if (c.target > 0) c.fraction = Math.min(1, Math.max(0, value.doubleValue() / c.target));
                    values.add(FactoryDashboard.numeric(value) + (widget.device == null ? "" : " EU/t"));
                }
                if (widget.kind == WidgetKind.MACHINES) c.cached = !snapshot.device.fresh;
                if (widget.kind == WidgetKind.REGION) c.cached = !EngineeringDashboardCache.fresh();
                if (widget.fieldsConfigured || values.isEmpty()) {
                    for (String field : widget.fields) {
                        String line = FactoryDashboard.fieldValue(
                            field,
                            widget,
                            widget.device == null ? null : DesktopDeviceSources.read(widget.device).entry,
                            power,
                            snapshot);
                        if (line != null && !line.isEmpty()) values.add(line);
                    }
                }
            }
            c.value = clean(values.isEmpty() ? "—" : String.join("\n", values), 384);
            board.cards.add(c);
        }
        return board;
    }

    private static String row(Row row) {
        return PortableMonitorClientCache.displayName(row) + "  " + row.amount;
    }
}
