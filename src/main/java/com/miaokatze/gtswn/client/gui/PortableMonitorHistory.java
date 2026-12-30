// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

import java.util.List;

import net.minecraft.util.StatCollector;

import com.miaokatze.gtswn.client.PortableMonitorClientCache;
import com.miaokatze.gtswn.client.PortablePanelView;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.panel.AEMonitorSample;
import com.miaokatze.gtswn.common.panel.NetworkInfoSample;
import com.miaokatze.gtswn.common.panel.WindowLabel;
import com.miaokatze.gtswn.network.PacketSyncPortableMonitor.Panel;

import codegt.mui2.v7.modules.DualAxisHistoryChart;
import codegt.mui2.v7.modules.DualAxisHistoryChart.AxisSpec;
import codegt.mui2.v7.modules.DualAxisHistoryChart.DataState;

/** Binds the foreground viewer to the accepted history and its two independent axes. */
final class PortableMonitorHistory {

    private final DualAxisHistoryChart chart = new DualAxisHistoryChart(GtswnV9.SKIN, null, null, null)
        .name("portable.chart")
        .showTimelineTicks()
        .setScrollScale(1.15f);
    private PortablePanelView displayedView;
    private int displayedTab;

    DualAxisHistoryChart refresh(Panel source, PortablePanelView view, int tab, boolean stale) {
        if (view == null) {
            // Retain an already displayed history while a refresh is due, with the chart's stale overlay.
            if (!stale) clear();
            return chart.setStateText(unavailable(source, stale), "", tr("stale"))
                .setDataState(stale ? DataState.STALE : DataState.NO_DATA);
        }
        if (view != displayedView || tab != displayedTab) {
            displayedView = view;
            displayedTab = tab;
            applySeries(source, view, tab == 0);
        }
        return chart.setDataState(DataState.NORMAL);
    }

    void reset() {
        clear();
        resetView();
    }

    void resetView() {
        chart.resetView();
    }

    void zoomBy(float factor) {
        chart.setZoom(chart.zoom() * factor);
    }

    private void clear() {
        displayedView = null;
        chart.setAxes(null, null)
            .setTimeline(null, null);
    }

    private void applySeries(Panel source, PortablePanelView view, boolean energy) {
        List<NetworkInfoSample> eu = view.getCachedSamples();
        List<AEMonitorSample> ae = view.getAEChartSamples();
        int count = energy ? eu.size() : ae.size();
        long[] ticks = new long[count];
        double[] amounts = new double[count];
        double[] rates = new double[count];
        for (int i = 0; i < count; i++) {
            if (energy) {
                NetworkInfoSample sample = eu.get(i);
                ticks[i] = sample.tick;
                amounts[i] = sample.eu.doubleValue();
                rates[i] = sample.eut;
            } else {
                AEMonitorSample sample = ae.get(i);
                ticks[i] = sample.tick;
                amounts[i] = sample.amount;
                rates[i] = sample.rate;
            }
        }

        boolean fluid = !energy && (view.getChartFluid() != null || source.chartKey.startsWith("v2:fluid:")
            || source.chartKey.startsWith("fluid:"));
        boolean showAmount = energy ? view.isShowChartEnergy() : view.isShowAEChartAmount();
        boolean showRate = energy ? view.isShowChartStatus() : view.isShowAEChartRate();
        String amountUnit = energy ? "EU" : fluid ? "mB" : tr("items");
        String rateUnit = energy ? "EU/t" : fluid ? "mB/min" : tr("items_per_min");
        AxisSpec left = showAmount
            ? axis(
                tr(energy ? "energy" : "stock"),
                amountUnit,
                amounts,
                energy ? view.getEnergyAxisMin() : view.getAEAxisMin(),
                energy ? view.getEnergyAxisMax() : view.getAEAxisMax())
            : null;
        AxisSpec right = showRate
            ? axis(
                tr("rate"),
                rateUnit,
                rates,
                energy ? view.getEutAxisMin() : view.getAEAxisMin(),
                energy ? view.getEutAxisMax() : view.getAEAxisMax())
            : null;
        String emptyText = count < 2 ? tr("collecting") : tr("no_series");
        if (!energy && source.chartKey.isEmpty()) {
            emptyText = StatCollector.translateToLocal("gtswn.network_info.screen.ae_chart_empty");
        } else if (energy && !view.energySeriesAvailable() && right == null) {
            emptyText = tr("precision");
        }
        chart.setAxes(left, right)
            .setTimeline(ticks, elapsed -> elapsed == 0 ? tr("latest") : "-" + WindowLabel.formatSpan(elapsed))
            .setStateText(emptyText, "", tr("stale"));
    }

    private static AxisSpec axis(String label, String unit, double[] values, Double lower, Double upper) {
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (double value : values) {
            if (!Double.isFinite(value)) continue;
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        if (!Double.isFinite(min)) return null;

        double padding = Math.max(.01, max * .1 - min * .1);
        double bottom = lower == null ? Math.max(-Double.MAX_VALUE, min - padding) : lower;
        double top = upper == null ? Math.min(Double.MAX_VALUE, max + padding) : upper;
        if (!Double.isFinite(bottom) || !Double.isFinite(top)) return null;
        if (bottom >= top) {
            if (lower == null) {
                bottom = Math.nextDown(top);
            } else if (upper == null) {
                top = Math.nextUp(bottom);
            } else if (bottom > top) {
                double swap = bottom;
                bottom = top;
                top = swap;
            } else {
                top = Math.nextUp(bottom);
                if (!Double.isFinite(top)) {
                    top = bottom;
                    bottom = Math.nextDown(bottom);
                }
            }
        }
        return Double.isFinite(bottom) && Double.isFinite(top) && bottom < top && Double.isFinite(top - bottom)
            ? new AxisSpec(label, unit, bottom, top, values)
            : null;
    }

    static String unavailable(Panel source, boolean stale) {
        if (source != null && source.state != 0) return PortableMonitorClientCache.stateText(source.state);
        return tr(stale ? "stale" : "waiting");
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("gtswn.monitor.graph." + key);
    }
}
