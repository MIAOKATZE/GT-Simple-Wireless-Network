// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.miaokatze.gtswn.client.PortableMonitorClientCache;
import com.miaokatze.gtswn.client.PortableMonitorSelection;
import com.miaokatze.gtswn.client.PortablePanelView;
import com.miaokatze.gtswn.common.gui.EnergyReadoutFormat;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.hud.MonitorBindings;
import com.miaokatze.gtswn.common.items.PortableWirelessNetworkMonitor;
import com.miaokatze.gtswn.config.Config;
import com.miaokatze.gtswn.network.PacketSyncPortableMonitor;
import com.miaokatze.miaoui.widget.MiaoButton;

import codegt.mui2.v7.modules.EmptyTelemetryState;
import codegt.mui2.v7.modules.EquipmentMaterialRow;
import codegt.mui2.v7.modules.EquipmentMaterialRow.StatusTone;
import codegt.mui2.v7.modules.VfdSegmentDisplay;

/** Remote content viewer plus all client HUD preferences. Shared screen configuration stays on site. */
public final class GuiPortableMonitor extends GtswnMuiScreen {

    private ItemStack stack;
    private boolean settings;
    private int settingsPage;
    private String[] numericEdits;
    private int selected, page, tab;
    private static final int VISIBLE_ROWS = 8;
    private int viewportWidth = 640, viewportHeight = 436;
    private int panelWidth, panelHeight;
    private final ParentWidget<?> content = new ParentWidget<>().name("portable.body");
    private String notice = "";
    private final List<TextFieldWidget> fields = new ArrayList<>();
    private final List<PacketSyncPortableMonitor.Row> shownRows = new ArrayList<>();
    private PacketSyncPortableMonitor lastSnapshot, selectionSnapshot, presentedSnapshot;
    private UUID presentedPanel;
    private boolean lastStale;
    private final PortableMonitorHistory history = new PortableMonitorHistory();
    private String sourceCaption = "", presentedStatus = "";
    private String selectedMaterial;
    private boolean manualTab, pinManager;
    private UUID viewedPanel;
    private boolean rebuildPending;
    private long controlsRevision;
    private String pendingRemoval;

    public GuiPortableMonitor(ItemStack stack) {
        this(stack, false);
    }

    public GuiPortableMonitor(ItemStack stack, boolean settings) {
        super("portable_monitor", 640, 420);
        useV9();
        this.stack = stack;
        this.settings = settings;
        getMainPanel().child(content);
        buildPanel();
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("gtswn.monitor." + key);
    }

    @Override
    public void onResize(int width, int height) {
        if (width != viewportWidth || height != viewportHeight) {
            viewportWidth = width;
            viewportHeight = height;
            rememberEdits();
            buildPanel();
        }
        super.onResize(width, height);
    }

    private void add(int id, int x, int y, int w, String label) {
        final long revision = controlsRevision;
        MiaoButton button = GtswnV9.button(buttonName(id), () -> label, controlAction(id))
            .availableIf(() -> revision == controlsRevision && buttonAvailable(id))
            .pos(x, y)
            .size(w, 18);
        if (id >= 6 && id <= 8) button.selectedIf(() -> buttonAvailable(id) && tab == id - 6);
        if (id == 30) button.variant(MiaoButton.Variant.PRIMARY);
        if (id == 4) button.tooltipBuilder(t -> t.addLine(tr("remove.current")));
        if (id >= 41 && id <= 43) button.tooltipBuilder(t -> t.addLine(tr("graph.zoom." + id)));
        content.child(button);
    }

    private boolean buttonAvailable(int id) {
        if (id == 4 || id == 5)
            return PortableMonitorClientCache.canMutate(stack) && PortableMonitorClientCache.mutationStatus(stack) != 4
                && (id == 5 || panel() != null);
        if (!pinManager && id >= 6 && id <= 8) {
            PacketSyncPortableMonitor data = PortableMonitorClientCache.snapshot(stack);
            return data != null && PortableMonitorSelection.sourceIndex(data.panels, selected, id - 6) >= 0;
        }
        return true;
    }

    private static String buttonName(int id) {
        switch (id) {
            case 2:
                return "portable.settings";
            case 3:
                return "portable.close";
            case 6:
                return "portable.tab.eu";
            case 7:
                return "portable.tab.ae";
            case 8:
                return "portable.tab.list";
            case 31:
                return "portable.settings.effects";
            case 45:
                return "portable.pins";
            default:
                return "portable.action." + id;
        }
    }

    private void rebuild() {
        controlsRevision++;
        rebuildPending = true;
    }

    private void buildPanel() {
        controlsRevision++;
        presentedSnapshot = PortableMonitorClientCache.snapshot(stack);
        PacketSyncPortableMonitor.Panel presented = panel();
        followPanel(presented);
        presentedPanel = presented == null ? null : presented.binding.panelId;
        boolean bound = presented != null || presentedSnapshot == null && !MonitorBindings.read(stack)
            .isEmpty();
        sourceCaption = sourceCaption(presented, bound);
        presentedStatus = statusText();
        boolean showStatus = !presentedStatus.isEmpty();
        panelWidth = settings ? 640 : Math.min(bound ? 624 : 420, Math.max(344, viewportWidth - 16));
        panelHeight = settings ? 420
            : Math.min(bound ? 420 : showStatus ? 198 : 180, Math.max(224, viewportHeight - 16));
        getMainPanel().size(panelWidth, panelHeight);
        content.size(panelWidth, panelHeight);
        content.removeAll();
        int footer = panelHeight - 27;
        if (settings) {
            content.child(GtswnV9.band("portable.heading", 8, 5, panelWidth - 16, 24));
            content.child(GtswnV9.band("portable.actions", 8, panelHeight - 30, panelWidth - 16, 24));
        } else {
            content.child(GtswnV9.band("portable.heading", 10, 8, panelWidth - 20, 20));
            content.child(GtswnV9.band("portable.actions", 10, footer, panelWidth - 20, 20));
        }
        if (!settings) {
            content.child(GtswnV9.band("portable.source", 10, 33, panelWidth - 20, 19));
            content.child(GtswnV9.band("portable.tabs", 10, 57, panelWidth - 20, 20));
        }
        content.child(
            GtswnMuiWidgets.canvas(
                "portable.content",
                0,
                0,
                panelWidth,
                panelHeight,
                (context, mouseX, mouseY, partialTicks) -> drawCanvas(mouseX, mouseY, partialTicks)));
        if (showStatus) content.child(
            GtswnV9.status("portable.status", () -> presentedStatus)
                .pos(12, panelHeight - 50)
                .size(panelWidth - 24, 18)
                .tooltipBuilder(
                    tooltip -> tooltip.addLine(
                        presentedStatus.equals(tr("graph.readonly")) ? tr("action.readonly") : presentedStatus)));
        fields.clear();
        if (settings) {
            add(3, panelWidth - 58, 7, 50, tr("close"));
            add(2, panelWidth - 135, 7, 70, tr("viewer"));
            String[] values = { Integer.toString(Config.hudXOffset), Integer.toString(Config.hudYOffset),
                Float.toString(Config.hudScale), Integer.toString(Config.hudPanelWidth),
                Integer.toString(Config.hudPinnedRows), Integer.toString(Config.hudRotationSeconds),
                Integer.toString(Config.hudUpdateInterval) };
            if (numericEdits == null) numericEdits = values;
            if (settingsPage == 0) for (int i = 0; i < values.length; i++) {
                int col = i / 4, row = i % 4;
                TextFieldWidget field = GtswnMuiWidgets.textField(
                    "portable.field." + i,
                    numericEdits[i],
                    100 + col * (panelWidth / 2),
                    43 + row * 25,
                    Math.max(32, panelWidth / 2 - 116),
                    18,
                    8);
                content.child(field);
                fields.add(field);
            }
            String[] labels = { "charge", "eu", "instant", "average", "compact", "tier", "amount", "rate" };
            boolean[] switches = { Config.hudChargeEnabled, Config.hudEUEnabled, Config.hudInstantEnabled,
                Config.hudAverageEnabled, Config.hudCompact, Config.hudTierEnabled, Config.hudAEAmountEnabled,
                Config.hudAERateEnabled };
            if (settingsPage == 1) {
                for (int i = 0; i < labels.length; i++) add(
                    20 + i,
                    12 + (i % 2) * (panelWidth / 2),
                    43 + (i / 2) * 22,
                    panelWidth / 2 - 18,
                    (switches[i] ? "\u2611 " : "\u2610 ") + tr("field." + labels[i]));
                add(28, 12, 139, panelWidth / 2 - 18, tr("render." + Config.hudRenderMode));
                add(29, panelWidth / 2 + 12, 139, panelWidth / 2 - 24, tr("pins.clear"));
            }
            add(
                31,
                12,
                panelHeight - 28,
                panelWidth / 2 - 18,
                tr(settingsPage == 0 ? "settings.display" : "settings.layout"));
            add(30, panelWidth / 2 + 12, panelHeight - 28, panelWidth / 2 - 24, tr("save"));
            if (content.isValid()) content.scheduleResize();
            return;
        }
        add(3, panelWidth - 59, 9, 48, tr("close"));
        add(2, panelWidth - 149, 9, 85, tr("settings"));
        add(0, 12, 34, 26, "<");
        add(1, panelWidth - 38, 34, 26, ">");
        int tabWidth = (panelWidth - 145) / 3;
        add(6, 12, 58, tabWidth, "EU");
        add(7, 15 + tabWidth, 58, tabWidth, tr("graph.ae"));
        add(8, 18 + tabWidth * 2, 58, tabWidth, tr("ae.list"));
        add(4, panelWidth - 122, 58, 110, tr("graph.unbind"));
        add(5, 12, footer + 1, 88, tr(currentMode() == 0 ? "hud.off" : "hud.on"));
        int bodyBottom = showStatus ? panelHeight - 52 : footer - 4;
        if (pinManager) {
            add(9, panelWidth - 62, footer + 1, 23, "<");
            add(10, panelWidth - 36, footer + 1, 23, ">");
            add(45, 10, 82, panelWidth - 20, tr("graph.native"));
            buildRows(bodyBottom);
        } else {
            add(45, 105, footer + 1, Math.min(163, panelWidth - 205), tr("graph.manage"));
            buildViewer(presented, bound, bodyBottom);
        }
        if (content.isValid()) content.scheduleResize();
    }

    private void buildViewer(PacketSyncPortableMonitor.Panel source, boolean bound, int bodyBottom) {
        int inner = panelWidth - 20;
        if (!bound) {
            content.child(
                new EmptyTelemetryState(GtswnV9.SKIN, "portable.bind-hint").title(() -> tr("empty"))
                    .subtitle(() -> tr("bind.hint"))
                    .pos(10, 82)
                    .size(inner, bodyBottom - 82));
            return;
        }
        boolean stale = source != null && source.state == 0
            && source.detail
            && source.render != null
            && PortableMonitorClientCache.stale(stack);
        PortablePanelView view = source == null ? null : PortableMonitorClientCache.view(stack, selected);
        if (tab == 2) {
            buildStock(source, view, stale, inner, bodyBottom);
            return;
        }

        int footer = panelHeight - 27;
        add(41, panelWidth - 98, footer + 1, 26, "−");
        add(42, panelWidth - 69, footer + 1, 26, "+");
        add(43, panelWidth - 40, footer + 1, 26, "1:1");
        int chartTop = buildHistoryReadout(source, view, stale, inner);
        content.child(
            history.refresh(source, view, tab, stale)
                .pos(10, chartTop)
                .size(inner, bodyBottom - chartTop));
    }

    private int buildHistoryReadout(PacketSyncPortableMonitor.Panel source, PortablePanelView view, boolean stale,
        int inner) {
        if (view != null && !stale) {
            for (PacketSyncPortableMonitor.Row row : source.rows) {
                if (tab == 0 && row.kind == 0) {
                    boolean storage = view.isShowBriefEnergy();
                    boolean rates = view.isShowBriefStatus();
                    if (storage || rates) return energyReadouts(source, row, storage, rates, inner);
                    break;
                }
                if (tab == 1 && (row.kind == 1 || row.kind == 2) && row.key.equals(source.chartKey)) {
                    aeReadouts(source, row, inner);
                    return 102;
                }
            }
        }
        String caption = tr("graph.history");
        ParentWidget<?> strip = GtswnV9.band("portable.readout", 10, 82, inner, 17);
        strip.child(
            GtswnV9.label("portable.summary", () -> caption, 4, 0, inner - 8, 17)
                .tooltip(t -> {
                    t.addLine(IKey.str(caption));
                    if (source != null) t.addLine(IKey.lang("gtswn.network_info.screen.history", source.window));
                }));
        content.child(strip);
        return 102;
    }

    private int energyReadouts(PacketSyncPortableMonitor.Panel source, PacketSyncPortableMonitor.Row row,
        boolean storage, boolean rates, int inner) {
        int count = (storage ? 1 : 0) + (rates ? 2 : 0);
        int gap = inner < 448 ? 4 : 6;
        int width = (inner - (count - 1) * gap) / count;
        int x = (inner - count * width - (count - 1) * gap) / 2;
        ParentWidget<?> strip = new ParentWidget<>().name("portable.energy-readouts")
            .pos(10, 82)
            .size(inner, 36);
        if (storage) {
            String exact = source.currentEnergy.isEmpty() ? row.amount : source.currentEnergy;
            energyMeter(
                strip,
                "energy",
                tr("readout.storage"),
                PortableMonitorClientCache.amount(exact, source.displayMode),
                exact,
                x,
                width);
            x += width + gap;
        }
        if (rates) {
            String instant = rateNumber(row.rate, source.displayMode);
            String average = rateNumber(row.average, source.displayMode);
            energyMeter(strip, "instant", tr("readout.instant_eu"), instant, instant, x, width);
            energyMeter(strip, "average", tr("readout.average_eu"), average, average, x + width + gap, width);
        }
        content.child(strip);
        return 121;
    }

    private static void energyMeter(ParentWidget<?> strip, String slot, String label, String amount, String exact,
        int x, int width) {
        String name = "portable.eu." + slot;
        strip.child(GtswnV9.label(name + ".label", () -> label, x + 2, 0, width - 4, 11));
        String face = EnergyReadoutFormat.numeric(amount, "", width, 24);
        strip.child(
            new VfdSegmentDisplay(GtswnV9.SKIN, name).value(() -> face)
                .unit(() -> "")
                .pos(x, 12)
                .size(width, 24)
                .tooltip(t -> t.addLine(IKey.str(label + "  " + exact)))
                .tooltipAutoUpdate(true));
    }

    private void aeReadouts(PacketSyncPortableMonitor.Panel source, PacketSyncPortableMonitor.Row row, int inner) {
        ParentWidget<?> strip = GtswnV9.band("portable.ae-readouts", 10, 79, inner, 22);
        int meterWidth = Math.min(144, inner / 4);
        int labelWidth = Math.min(54, inner / 8);
        int groupWidth = labelWidth + 2 + meterWidth;
        int start = inner - 9 - 2 * groupWidth;
        boolean fluid = row.kind == 2;
        String unit = fluid ? "mB/min" : tr("readout.items_per_minute");
        boolean sampled = !row.amount.isEmpty() && !row.amount.equals("...");
        String stock = sampled
            ? PortableMonitorClientCache.amount(row.amount, source.displayMode) + " "
                + (fluid ? "mB" : tr("readout.items"))
            : tr("readout.sampling");
        strip.child(
            GtswnV9
                .label("portable.ae.material", () -> PortableMonitorClientCache.displayName(row), 5, 0, start - 9, 11)
                .tooltip(t -> t.addLine(IKey.str(PortableMonitorClientCache.displayName(row)))));
        strip.child(
            GtswnV9.label("portable.ae.stock", () -> stock, 5, 11, start - 9, 11)
                .tooltip(t -> t.addLine(IKey.str(stock))));
        aeMeter(
            strip,
            "instant",
            tr("graph.instant"),
            tr("readout.net_now"),
            unit,
            sampled,
            row.rate,
            source.displayMode,
            start,
            labelWidth,
            meterWidth);
        aeMeter(
            strip,
            "average",
            tr("readout.average_short"),
            tr("readout.net_average"),
            unit,
            sampled,
            row.average,
            source.displayMode,
            start + groupWidth + 6,
            labelWidth,
            meterWidth);
        content.child(strip);
    }

    private static void aeMeter(ParentWidget<?> strip, String slot, String title, String detail, String unit,
        boolean sampled, double value, int mode, int x, int labelWidth, int meterWidth) {
        String name = "portable.ae." + slot;
        String face = sampled ? EnergyReadoutFormat.numeric(rateNumber(value, mode), "", meterWidth, 22) : "--";
        String exact = sampled && Double.isFinite(value) ? (value > 0 ? "+" : "") + java.math.BigDecimal.valueOf(value)
            .stripTrailingZeros()
            .toPlainString() : "--";
        strip.child(GtswnV9.label(name + ".label", () -> title, x, 0, labelWidth, 11));
        strip.child(GtswnV9.label(name + ".unit", () -> unit, x, 11, labelWidth, 11));
        strip.child(
            new VfdSegmentDisplay(GtswnV9.SKIN, name).value(() -> face)
                .unit(() -> "")
                .pos(x + labelWidth + 2, 0)
                .size(meterWidth, 22)
                .tooltip(t -> t.addLine(IKey.str(detail + "  " + exact + " " + unit)))
                .tooltipAutoUpdate(true));
    }

    private static String rateNumber(double value, int mode) {
        return Double.isFinite(value) ? GtswnV9.plain(PortableMonitorClientCache.rate(value, "", mode))
            .trim() : "--";
    }

    private void buildStock(PacketSyncPortableMonitor.Panel source, PortablePanelView view, boolean stale, int inner,
        int bodyBottom) {
        ParentWidget<?> stock = GtswnV9.band("portable.stock", 10, 82, inner, bodyBottom - 82);
        if (view != null) {
            ListWidget<IWidget, ?> materials = new ListWidget<>().name("portable.materials")
                .pos(3, 18)
                .size(inner - 6, bodyBottom - 104);
            for (PacketSyncPortableMonitor.Row row : source.rows) {
                if ((row.kind != 1 && row.kind != 2) || !row.monitored) continue;
                String identity = row.key;
                boolean fluid = row.kind == 2;
                String unit = fluid ? "mB/min" : tr("graph.items_per_min");
                String amount = PortableMonitorClientCache.amount(row.amount, source.displayMode)
                    + (fluid ? " mB" : " " + tr("graph.items"));
                String instant = PortableMonitorClientCache.rate(row.rate, unit, source.displayMode);
                String average = PortableMonitorClientCache.rate(row.average, unit, source.displayMode);
                materials.child(
                    new EquipmentMaterialRow(
                        GtswnV9.SKIN,
                        "portable.material." + materials.getChildren()
                            .size(),
                        identity).item(() -> row.icon == null ? null : row.icon.item)
                            .fluid(() -> row.icon == null ? null : row.icon.fluid)
                            .title(() -> PortableMonitorClientCache.displayName(row))
                            .metric(() -> amount)
                            .subBadge(() -> instant + "  §r|  " + tr("graph.avg_5m") + " " + average)
                            .tone(() -> source.aeConnected ? StatusTone.OK : StatusTone.WARN)
                            .selectedIf(() -> identity.equals(selectedMaterial))
                            .onSelect(() -> selectedMaterial = identity)
                            .withAutoTooltip()
                            .widthRel(1f));
            }
            if (!materials.getChildren()
                .isEmpty()) {
                stock.child(
                    GtswnV9.label(
                        "portable.material-status",
                        () -> tr(source.aeConnected ? "connected" : "disconnected"),
                        6,
                        2,
                        inner - 12,
                        14));
                stock.child(materials);
                content.child(stock);
                return;
            }
        }
        String status = view == null ? PortableMonitorHistory.unavailable(source, stale) : tr("graph.no_stock");
        stock.child(
            new EmptyTelemetryState(GtswnV9.SKIN, "portable.empty-stock").title(() -> status)
                .subtitle(() -> view == null ? "" : tr("graph.track_material"))
                .pos(3, 3)
                .size(inner - 6, bodyBottom - 88));
        content.child(stock);
    }

    private int currentMode() {
        PacketSyncPortableMonitor data = PortableMonitorClientCache.snapshot(stack);
        return data == null ? PortableWirelessNetworkMonitor.getHudMode(stack) : data.hudMode;
    }

    private PacketSyncPortableMonitor.Panel panel() {
        PacketSyncPortableMonitor data = PortableMonitorClientCache.snapshot(stack);
        if (data == null || data.panels.isEmpty()) return null;
        if (data != selectionSnapshot) {
            selected = PortableMonitorSelection.retainIndex(data.panels, selected, viewedPanel);
            selectionSnapshot = data;
        }
        selected = Math.max(0, Math.min(selected, data.panels.size() - 1));
        return data.panels.get(selected);
    }

    private boolean followPanel(PacketSyncPortableMonitor.Panel current) {
        if (current == null || current.binding.panelId.equals(viewedPanel)) return false;
        viewedPanel = current.binding.panelId;
        manualTab = false;
        page = 0;
        history.reset();
        selectedMaterial = null;
        tab = current.tab;
        return true;
    }

    private void buildRows(int bodyBottom) {
        shownRows.clear();
        PacketSyncPortableMonitor.Panel current = panel();
        PacketSyncPortableMonitor snapshot = PortableMonitorClientCache.snapshot(stack);
        if (current == null || snapshot == null || !pinManager) return;
        List<PacketSyncPortableMonitor.Row> rows = PortableMonitorClientCache.managementRows(
            snapshot.terminalId,
            current,
            Config.hudPinnedEntries,
            !PortableMonitorClientCache.stale(stack),
            tr("pins.unavailable"),
            tab);
        int pages = Math.max(1, (rows.size() + VISIBLE_ROWS - 1) / VISIBLE_ROWS);
        page = Math.min(page, pages - 1);
        ListWidget<IWidget, ?> list = new ListWidget<>().name("portable.pin.entries")
            .pos(12, 132)
            .size(panelWidth - 24, bodyBottom - 134)
            .background(GtswnV9.LIST_PANEL);
        for (int i = page * VISIBLE_ROWS; i < Math.min(rows.size(), (page + 1) * VISIBLE_ROWS); i++) {
            PacketSyncPortableMonitor.Row entry = rows.get(i);
            shownRows.add(entry);
            int index = shownRows.size() - 1;
            ParentWidget<?> row = new ParentWidget<>().widthRel(1f)
                .height(20)
                .background(IDrawable.EMPTY);
            int count = entry.kind == 1 || entry.kind == 2 ? 2 : 1;
            int fieldWidth = count == 2 ? (panelWidth - 40) / 2 : panelWidth - 36;
            for (int field = 0; field < count; field++) {
                int id = 100 + index * 2 + field;
                boolean pinned = count == 2
                    ? PortableMonitorClientCache.stockPinned(snapshot.terminalId, current, entry, field == 1)
                    : PortableMonitorClientCache.pinned(snapshot.terminalId, current, entry);
                String label = (pinned ? "\u2611 " : "\u2610 ") + (count == 2
                    ? tr("pin.stock." + (field == 0 ? "instant" : "average")) + " | "
                        + PortableMonitorClientCache.displayName(entry)
                    : entry.kind == 3 ? PortableMonitorClientCache.displayName(entry)
                        : PortableMonitorClientCache.viewerRowText(entry, current.displayMode));
                ButtonWidget<?> button = GtswnMuiWidgets.v9Button(
                    "portable.pin." + id,
                    fontRendererObj.trimStringToWidth(label, fieldWidth - 8),
                    field * (fieldWidth + 4),
                    0,
                    fieldWidth,
                    18,
                    controlAction(id));
                button.tooltipBuilder(t -> { for (String line : rowTooltip(entry)) t.addLine(line); });
                row.child(button);
            }
            list.child(row);
        }
        content.child(list);
    }

    private List<String> rowTooltip(PacketSyncPortableMonitor.Row row) {
        if (row.kind == 3)
            return java.util.Arrays.asList(PortableMonitorClientCache.displayName(row), tr("pin.components.hint"));
        String unit = row.kind == 0 ? "EU/t" : row.kind == 2 ? "mB/min" : "/min";
        List<String> tooltip = new ArrayList<>();
        tooltip.add(
            PortableMonitorClientCache.displayName(row) + ": "
                + row.amount
                + (row.kind == 2 ? " mB" : row.kind == 0 ? " EU" : ""));
        tooltip.add(tr("field.instant") + ": " + PortableMonitorClientCache.rate(row.rate, unit));
        tooltip.add(
            tr(row.kind == 0 ? "field.average" : "pin.stock.average") + ": "
                + PortableMonitorClientCache.rate(row.average, unit));
        if (row.kind == 0 && panel() != null)
            tooltip.add(tr("grid.status") + ": " + PortableMonitorClientCache.gridStatus(panel(), row));
        tooltip.add(tr(row.kind == 0 ? "pin.hint" : "pin.stock.hint"));
        return tooltip;
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (rebuildPending) {
            rebuildPending = false;
            buildPanel();
        }
        stack = PortableMonitorClientCache.currentStack(stack);
        if (!PortableWirelessNetworkMonitor.isMonitorBound(stack) || mc.thePlayer == null) {
            mc.displayGuiScreen(null);
            return;
        }
        panel(); // Reconcile source identity before selecting the next requested detail page.
        PortableMonitorClientCache.viewing(stack, selected);
        PortableMonitorClientCache.poll(stack);
        PacketSyncPortableMonitor data = PortableMonitorClientCache.snapshot(stack);
        boolean stale = PortableMonitorClientCache.stale(stack);
        PacketSyncPortableMonitor.Panel current = panel();
        boolean panelChanged = followPanel(current);
        if (!pinManager && current != null) tab = current.tab;
        int mutation = PortableMonitorClientCache.mutationStatus(stack);
        PacketSyncPortableMonitor ack = PortableMonitorClientCache.mutationResponse(stack);
        if (pendingRemoval != null && (mutation == 1 || mutation == 3) && ack != null) {
            notice = StatCollector
                .translateToLocalFormatted("gtswn.monitor.remove.done", pendingRemoval, ack.panels.size());
            pendingRemoval = null;
        } else if (pendingRemoval != null && mutation == 2) pendingRemoval = null;
        if (data != null && data.panels.isEmpty()) viewedPanel = null;
        if (data != lastSnapshot || stale != lastStale || panelChanged) {
            lastSnapshot = data;
            lastStale = stale;
            if (!manualTab && !pinManager && current != null) tab = current.tab;
            if (!settings) rebuild();
        }
        if (!presentedStatus.equals(statusText())) rebuild();
    }

    /** Removed native widgets must not resolve their numeric ids against a replacement panel/row array. */
    private Runnable controlAction(int id) {
        final long revision = controlsRevision;
        return () -> { if (revision == controlsRevision && isActive()) action(id); };
    }

    private void action(int id) {
        stack = PortableMonitorClientCache.currentStack(stack);
        if (id == 3) {
            mc.displayGuiScreen(null);
            return;
        }
        if (id == 2) {
            rememberEdits();
            settings = !settings;
            notice = "";
            rebuild();
            return;
        }
        if (settings) {
            settingsAction(id);
            return;
        }
        PacketSyncPortableMonitor snapshot = PortableMonitorClientCache.snapshot(stack);
        PacketSyncPortableMonitor.Panel panel = panel();
        if ((id == 4 || id >= 100)
            && !PortableMonitorSelection.currentView(presentedSnapshot, presentedPanel, snapshot, panel)) {
            rebuild();
            return;
        }
        if (id == 0 || id == 1) {
            if (snapshot != null && !snapshot.panels.isEmpty())
                selected = Math.floorMod(selected + (id == 0 ? -1 : 1), snapshot.panels.size());
            followPanel(panel());
        } else if (id >= 6 && id <= 8) {
            if (pinManager) {
                tab = id - 6;
                manualTab = true;
            } else if (snapshot != null) {
                int source = PortableMonitorSelection.sourceIndex(snapshot.panels, selected, id - 6);
                if (source < 0) return;
                selected = source;
                followPanel(panel());
                tab = panel().tab;
                manualTab = false;
                PortableMonitorClientCache.viewing(stack, selected);
                PortableMonitorClientCache.poll(stack);
            }
            page = 0;
        } else if (id == 4 && panel != null) {
            if (PortableMonitorClientCache.action(stack, 1, selected)) {
                pendingRemoval = sourceLabel(panel);
                notice = "";
            }
        } else if (id == 5) PortableMonitorClientCache.action(stack, 2, currentMode() == 0 ? 1 : 0);
        else if (id == 9) page = Math.max(0, page - 1);
        else if (id == 10) page++;
        else if (id >= 41 && id <= 43) {
            if (id == 43) history.resetView();
            else history.zoomBy(id == 41 ? 1 / 1.25f : 1.25f);
            return;
        } else if (id == 45) {
            pinManager = !pinManager;
            if (!pinManager && panel != null) {
                tab = panel.tab;
                manualTab = false;
            }
            page = 0;
        } else if (id >= 100 && id < 100 + shownRows.size() * 2 && panel != null && snapshot != null) {
            PacketSyncPortableMonitor.Row row = shownRows.get((id - 100) / 2);
            boolean saved = row.kind == 1 || row.kind == 2
                ? PortableMonitorClientCache.toggleStockPin(snapshot.terminalId, panel, row, (id - 100) % 2 == 1)
                : PortableMonitorClientCache.togglePin(snapshot.terminalId, panel, row);
            notice = saved ? "" : tr("save.failed");
            enablePinnedHud();
        }
        rebuild();
    }

    private void enablePinnedHud() {
        if (currentMode() != 0 || !PortableMonitorClientCache.canMutate(stack)) return;
        String prefix = MonitorBindings.id(stack) + "/";
        for (String pin : Config.hudPinnedEntries) if (pin.startsWith(prefix)) {
            PortableMonitorClientCache.action(stack, 2, 1);
            break;
        }
    }

    @Override
    public void onClose() {
        controlsRevision++;
        rememberEdits();
        PortableMonitorClientCache.viewing(stack, -1);
        super.onClose();
    }

    private void settingsAction(int id) {
        if (id == 31) {
            rememberEdits();
            settingsPage = 1 - settingsPage;
            rebuild();
            return;
        }
        if (id == 30) {
            saveFields();
            return;
        }
        rememberEdits();
        switch (id) {
            case 20:
                Config.hudChargeEnabled = !Config.hudChargeEnabled;
                break;
            case 21:
                Config.hudEUEnabled = !Config.hudEUEnabled;
                break;
            case 22:
                Config.hudInstantEnabled = !Config.hudInstantEnabled;
                break;
            case 23:
                Config.hudAverageEnabled = !Config.hudAverageEnabled;
                break;
            case 24:
                Config.hudCompact = !Config.hudCompact;
                break;
            case 25:
                Config.hudTierEnabled = !Config.hudTierEnabled;
                break;
            case 26:
                Config.hudAEAmountEnabled = !Config.hudAEAmountEnabled;
                break;
            case 27:
                Config.hudAERateEnabled = !Config.hudAERateEnabled;
                break;
            case 28:
                Config.hudRenderMode = (Config.hudRenderMode + 1) % 3;
                break;
            case 29:
                String prefix = MonitorBindings.id(stack) + "/";
                Config.hudPinnedEntries = java.util.Arrays.stream(Config.hudPinnedEntries)
                    .filter(pin -> !pin.startsWith(prefix))
                    .toArray(String[]::new);
                break;
            default:
                return;
        }
        notice = Config.saveHudConfiguration() ? tr("saved") : tr("save.failed");
        rebuild();
    }

    private void saveFields() {
        rememberEdits();
        try {
            int x = integer(0, -500, 500), y = integer(1, -500, 500);
            float scale = Float.parseFloat(numericEdits[2]);
            if (!Float.isFinite(scale) || scale < .2 || scale > 5) throw new IllegalArgumentException();
            int w = integer(3, 100, 600), rows = integer(4, 1, 16), seconds = integer(5, 1, 120),
                interval = integer(6, 1, 600);
            Config.hudXOffset = x;
            Config.hudYOffset = y;
            Config.hudScale = scale;
            Config.hudPanelWidth = w;
            Config.hudPinnedRows = rows;
            Config.hudRotationSeconds = seconds;
            Config.hudUpdateInterval = interval;
            notice = Config.saveHudConfiguration() ? tr("saved") : tr("save.failed");
        } catch (IllegalArgumentException invalid) {
            notice = tr("invalid");
        }
        rebuild();
    }

    private int integer(int index, int min, int max) {
        int value = Integer.parseInt(numericEdits[index]);
        if (value < min || value > max) throw new IllegalArgumentException();
        return value;
    }

    private void rememberEdits() {
        if (fields.size() == 7) for (int i = 0; i < fields.size(); i++) numericEdits[i] = fields.get(i)
            .getText();
    }

    @Override
    public boolean onKeyPressed(char character, int key) {
        if (!getContext().isFocused() && key == PortableMonitorClientCache.keyCode()) {
            mc.displayGuiScreen(null);
            return true;
        }
        return super.onKeyPressed(character, key);
    }

    private static String sourceLabel(PacketSyncPortableMonitor.Panel panel) {
        String type = panel.tab == 0 ? "EU" : tr(panel.tab == 1 ? "ae.chart" : "ae.list");
        return type + " · " + panel.binding.label();
    }

    private String sourceCaption(PacketSyncPortableMonitor.Panel panel, boolean bound) {
        if (panel == null) return bound ? PortableMonitorHistory.unavailable(null, false) : tr("empty");
        String title = sourceLabel(panel);
        int total = presentedSnapshot.panels.size();
        return total == 1 ? title : "[" + (selected + 1) + "/" + total + "] " + title;
    }

    private void drawCanvas(int mouseX, int mouseY, float partialTicks) {
        fontRendererObj.drawString(
            fontRendererObj.trimStringToWidth(tr("title"), panelWidth - 169),
            15,
            14,
            GtswnGuiPalette.TEXT_TITLE);
        if (settings) {
            String[] labels = { "x", "y", "scale", "width", "rows", "rotation", "interval" };
            for (int i = 0; i < fields.size(); i++) {
                fontRendererObj.drawString(
                    fontRendererObj.trimStringToWidth(tr("field." + labels[i]), 84),
                    12 + (i / 4) * (panelWidth / 2),
                    48 + (i % 4) * 25,
                    0xffffff);

            }
        } else {
            drawCenteredString(
                fontRendererObj,
                fontRendererObj.trimStringToWidth(sourceCaption, panelWidth - 110),
                panelWidth / 2,
                39,
                GtswnGuiPalette.TEXT_BODY);
            if (pinManager) {
                fontRendererObj.drawSplitString(
                    tr(shownRows.isEmpty() ? "pins.empty" : "pin.hint"),
                    12,
                    107,
                    panelWidth - 24,
                    GtswnGuiPalette.TEXT_BODY);
                fontRendererObj.drawString(tr("page") + " " + (page + 1), panelWidth - 132, panelHeight - 21, 0xaaaaaa);
            }
        }
    }

    private String statusText() {
        int mutation = PortableMonitorClientCache.mutationStatus(stack);
        return !notice.isEmpty() ? notice
            : !settings && mutation != 0 ? tr("action." + mutation)
                : !settings && !PortableMonitorClientCache.canMutate(stack) ? tr("graph.readonly") : "";
    }

    private static void drawCenteredString(net.minecraft.client.gui.FontRenderer font, String text, int x, int y,
        int color) {
        font.drawStringWithShadow(text, x - font.getStringWidth(text) / 2, y, color);
    }

}
