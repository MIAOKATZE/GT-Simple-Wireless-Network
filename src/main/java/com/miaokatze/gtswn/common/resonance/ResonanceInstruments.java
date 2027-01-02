// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import static com.miaokatze.gtswn.common.resonance.ResonanceModel.bw;
import static com.miaokatze.gtswn.common.resonance.ResonanceModel.sum;
import static com.miaokatze.gtswn.common.resonance.ResonanceModel.voltage;

import java.util.Locale;

import net.minecraft.client.gui.GuiScreen;

import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.utils.Alignment;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Run;
import com.miaokatze.gtswn.common.resonance.ResonanceResult.Scope;
import com.miaokatze.miaoui.core.UiBehaviors;
import com.miaokatze.miaoui.fx.UiShaders;

import codegt.mui2.v7.modules.CircuitBoard;
import codegt.mui2.v7.modules.DistributionProfile;
import codegt.mui2.v7.modules.DualTraceScope;
import codegt.mui2.v7.modules.PixelDial;
import codegt.mui2.v7.modules.ScatterPlot;
import codegt.mui2.v7.modules.V8ControlSurfaces;
import codegt.mui2.v7.modules.V8ControlSurfaces.Surface;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Local instrument state. Only mix edits leave this canvas, never sweep, cursor, or test-fault state. */
@SideOnly(Side.CLIENT)
final class ResonanceInstruments {

    private static final int WHITE = 0xffeaf6ff, MUTED = 0xff9ec4de, CYAN = 0xff7ad9ff, GOLD = 0xffffc86b;
    private static final int ACCENT = 0xffb3e4f4, AXIS = 0xff9acce8, WARN = 0xffff9885;
    private static final String[] AREAS = { "A", "B", "C", "D", "E" };
    private static final double[][] REGIONS = { { 4, 92 }, { 96, 92 }, { 50, 92 }, { 4, 8 }, { 96, 8 } };
    private static final double[][][] ZONES = { { { 43.5, 0 }, { 34, 50 }, { 43.5, 100 } },
        { { 56.5, 0 }, { 66, 50 }, { 56.5, 100 } }, { { 0, 50 }, { 34, 50 } }, { { 66, 50 }, { 100, 50 } } };
    private static final String[] MODES_ZH = { "基态", "横双峰", "纵双峰", "环态", "四瓣" };
    private static final String[] MODES_EN = { "Ground", "Twin X", "Twin Y", "Ring", "Clover" };
    private static final String[] PORTS = { "I", "II", "III" };
    private static final int[] TINT = { CYAN, GOLD, 0xffc2abff };
    private static final int[] COLUMNS = { 11, 223, 435 };
    private static final int[] MIN = { -90, 70, 0, 0 }, MAX = { 90, 130, 4, 3 }, MARKS = { 12, 12, 4, 3 };

    private final ResonanceTerminal t;
    private int mx, my;
    private ScatterPlot.Layout plot;
    private ResonanceResult beforeDrag;
    private int nozzle, anchorX, anchorY, previousX, previousY;
    private double startX, startY;
    private Scope held, sampled;
    private int heldMs, sampledMs, trigger = 1, sampledTrigger, cursor, moving = -1;
    private boolean showCursor, xy, sampledXY;
    private final double[] cursors = { .25, .75 };
    private final double[][] samples = new double[289][];
    private double[][] envelope;
    private final double[] hand = new double[4];
    private long lastScope, lastPacket, packetTime;
    private double sweep = .64;
    private boolean spare, probe, paused;
    private int focus, fault = -1, wire = -1, relay = -1, probeX = 132, probeY = 78;
    private int dragX, dragY;
    private boolean moved;
    private ResonanceResult previewSource, previewResult;
    private ResonancePlan previewPlan;
    private int previewKey = -1;
    private ResonanceResult sampleSource, sampleResult;
    private int sampleKey = -1;
    private double oldCursor;
    private boolean oldXY, oldCursorVisible;
    private ResonanceResult adviceSource;
    private int adviceTab;
    private String advice;
    private double[] guide;

    private static final class Trial {

        final ResonanceResult source;
        final int tab;
        ResonanceResult next;
        int row, axis, target;
        double merit;

        Trial(ResonanceResult source, int tab) {
            this.source = source;
            this.tab = tab;
        }

        void offer(ResonancePlan d, int row, int axis, int target) {
            ResonanceResult e = ResonanceModel.calc(d);
            if (!e.valid || source.canStart && !e.canStart || e.R < source.R || e.S < source.S) return;
            double gain;
            if (tab != 2) {
                if (e.score[tab] < source.score[tab]) return;
                gain = source.raw[tab] - e.raw[tab];
            } else if (source.netOK) {
                gain = e.score[2] + e.reserve - source.score[2] - source.reserve;
            } else {
                gain = (e.netOK ? 2 : 0) + e.delivered / Math.max(1e-9, e.required)
                    - source.delivered / Math.max(1e-9, source.required);
            }
            double value = 100 * (e.S + e.R - source.S - source.R) + gain;
            if (gain <= .001 || value <= merit) return;
            merit = value;
            next = e;
            this.row = row;
            this.axis = axis;
            this.target = target;
        }

        void search(ResonancePlan d) {
            if (tab == 2) {
                int[][] routes = { d.via, d.r, d.spare };
                for (int i = 0; i < 3; i++) {
                    for (int j = 0; j < 3; j++) {
                        int old = routes[i][j];
                        for (int k = 0; k < 3; k++) {
                            if (old == k || i != 1 && routes[2 - i][j] == k) continue;
                            routes[i][j] = k;
                            offer(d, j, i, k);
                        }
                        routes[i][j] = old;
                    }
                }
                return;
            }
            for (int j = 0; j < d.mix[tab].length; j++) {
                int[] values = tab == 0 ? d.nozzle[d.mix[0][j][0]] : d.mix[1][j];
                for (int i = 1; i >= tab; i--) {
                    int old = values[i];
                    for (int k = 0; k < 2; k++) {
                        int step = k == tab ? 1 : -1;
                        values[i] = old + step;
                        if (tab == 0 ? Math.abs(values[i]) <= 5 : values[i] > 0 && values[i] < 100) {
                            offer(d, j, i, values[i]);
                        }
                    }
                    values[i] = old;
                }
            }
        }
    }

    /** Evaluate adjacent moves once for a committed draft. A move must preserve both loss reductions. */
    String suggestion() {
        if (beforeDrag != null || t.result == null || !t.result.valid) return "";
        if (adviceSource == t.result && adviceTab == t.tab) return advice;
        adviceSource = t.result;
        adviceTab = t.tab;
        guide = null;
        advice = propose();
        return advice;
    }

    private String propose() {
        ResonanceResult e = t.result;
        int i = t.tab;
        if (e.blend[i].effective.length < 2) {
            return tr("至少混合两种主料，每种占比达到 15%。", "Use two ingredients with at least 15% each.");
        }
        if (i == 2 && e.required > e.bandwidth) {
            return reason(e.netReason) + tr("，换用高带宽芯片", ". Use a faster chip.");
        }
        if (e.score[i] == 100 && (i != 2 || e.reserve == 100)) return "";
        Trial best = new Trial(e, i);
        best.search(t.plan.copy());
        if (best.next == null) {
            if (i == 0 && e.fitLimit < 100)
                return tr("换用高档流体，提高落点分辨率。", "Use higher-tier fluids for finer resolution.");
            if (i == 1 && e.phaseLimit < 100) return tr("换用高档金属箔，降低波形抖动。", "Use higher-tier foils to reduce jitter.");
            if (i == 2 && e.lineLimit < 100)
                return tr("主线再提高一分需要 ", "Next point requires ") + bw(ResonanceModel.streamRequired(e.lineLimit + 1));
            return "";
        }
        int j = best.row, target = best.target;
        if (i == 2) {
            String lane = PORTS[j];
            if (best.axis == 1) return tr("把 " + lane + " 路接到出口 ", "Route " + lane + " to output ") + AREAS[target];
            String channel = best.axis == 0 ? tr("主线", "main") : tr("备用线", "spare");
            return tr("把 " + lane + " 路" + channel + "接到 M", "Route " + lane + " " + channel + " to M") + (target + 1);
        }
        int id = t.plan.mix[i][j][0];
        String change = tr("，偏差 ", "   Error ") + pct(e.raw[i]) + " → " + pct(best.next.raw[i]);
        if (i == 1)
            return tr("把", "Set ") + t.name(1, id) + tr("调到 ", " to ") + target + tr(" 份", " portions") + change;
        int delta = target - t.plan.nozzle[id][best.axis];
        guide = new double[] { j, best.axis == 0 ? delta : 0, best.axis == 1 ? delta : 0 };
        String direction = best.axis == 0 ? (delta > 0 ? tr("右", "right") : tr("左", "left"))
            : (delta > 0 ? tr("上", "up") : tr("下", "down"));
        return tr("把 " + (j + 1) + " 号喷口向" + direction + "移一格", "Move jet " + (j + 1) + " one step " + direction)
            + change;
    }

    ResonanceInstruments(ResonanceTerminal terminal) {
        t = terminal;
    }

    void draw(int x, int y) {
        mx = x;
        my = y;
        if (t.result == null || !t.result.valid) return;
        switch (t.tab) {
            case 0 -> fluid();
            case 1 -> phase();
            case 2 -> network();
        }
    }

    private String tr(String zh, String en) {
        return t.tr(zh, en);
    }

    private static double clip(double n, double min, double max) {
        return Math.max(min, Math.min(max, n));
    }

    private static String number(double n) {
        long v = Math.round(10 * n);
        return v % 10 == 0 ? Long.toString(v / 10) : Double.toString(v / 10d);
    }

    private static String pct(double n) {
        return number(n) + "%";
    }

    private static String signed(double n) {
        return (Math.round(10 * n) > 0 ? "+" : "") + number(n);
    }

    private boolean hit(int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    private static void text(int x, int y, int w, String label, int ink) {
        UiBehaviors.drawFittedSingleLine(label, x, y, w, 12, ink, false, Alignment.CenterLeft, true);
    }

    private static void mid(int x, int y, int w, String label, int ink) {
        UiBehaviors.drawFittedSingleLine(label, x, y, w, 12, ink, false, Alignment.Center, false);
    }

    private static void right(int x, int y, int w, String label, int ink) {
        UiBehaviors.drawFittedSingleLine(label, x, y, w, 12, ink, false, Alignment.CenterRight, true);
    }

    private void card(int x, int y, int w, int h) {
        t.s.skin()
            .surfaces()
            .card()
            .draw(t.ctx, x, y, w, h, t.theme.getTheme());
    }

    private void surface(Surface face, int x, int y, int w, int h) {
        V8ControlSurfaces.texture(t.s, face)
            .draw(t.ctx, x, y, w, h, t.theme.getTheme());
    }

    private void button(int x, int y, int w, int h, String label, boolean selected) {
        face(x, y, w, h, label, selected, false, false);
    }

    private void face(int x, int y, int w, int h, String label, boolean selected, boolean ghost, boolean disabled) {
        boolean hover = hit(x, y, w, h);
        Surface state;
        if (disabled) state = Surface.BUTTON_DISABLED;
        else if (selected) state = hover ? Surface.BUTTON_SELECTED_HOVER : Surface.BUTTON_SELECTED;
        else if (ghost) state = hover ? Surface.ITEM_CELL_HOVER : Surface.ITEM_CELL;
        else state = hover ? Surface.BUTTON_HOVER : Surface.BUTTON_NORMAL;
        surface(state, x, y, w, h);
        var pal = t.s.skin()
            .palette();
        int ink = disabled ? pal.textDisabled()
            : ghost ? (selected ? pal.textTitle() : pal.textBody()) : pal.textOnButton();
        boolean shadow = !disabled && (ghost ? pal.textShadowOnSurface() : pal.textShadowOnButton());
        UiBehaviors.drawFittedSingleLine(label, x + 4, selected ? y : y - 1, w - 8, h, ink, shadow, Alignment.Center);
    }

    private void segment(int x, int y, int w, int h, int selected, String... labels) {
        var skin = t.s.skin();
        skin.surfaces()
            .inset()
            .draw(t.ctx, x, y, w, h, t.theme.getTheme());
        int step = (w - 4) / labels.length;
        int u = x + 2 + Math.round((w - 4f) * selected / labels.length), sw = Math.round((w - 4f) / labels.length);
        skin.surfaces()
            .buttonSelected()
            .draw(t.ctx, u, y + 2, sw, h - 4, t.theme.getTheme());
        UiShaders.drawTabIndicator(u + 3, y + h - 4, sw - 6, 2, true, skin);
        for (int j = 0; j < labels.length; j++) {
            int width = j + 1 == labels.length ? w - 4 - j * step : step;
            face(x + 2 + j * step, y + 2, width, h - 4, labels[j], selected == j, true, false);
        }
    }

    private int cell(int x, int w, int count) {
        return (int) clip((mx - x - 2) / ((w - 4) / count), 0, count - 1);
    }

    private int active() {
        return (int) clip(t.selected[0], 0, t.plan.mix[0].length - 1);
    }

    private int material() {
        return t.plan.mix[0][active()][0];
    }

    private int pick() {
        if (plot == null) return -1;
        int index = -1;
        double best = 7.01;
        for (int j = 0; j < Math.min(plot.handles.length, t.plan.mix[0].length); j++) {
            double distance = Math.hypot(plot.handles[j][0] - mx, plot.handles[j][1] - my);
            if (distance >= best) continue;
            best = distance;
            index = j;
        }
        return index;
    }

    private ResonanceResult testSpray(int id, int mode, int x, int y) {
        int key = ((id * 5 + mode) * 11 + x + 5) * 11 + y + 5;
        if (sampleKey == key && sampleSource == t.result) return sampleResult;
        sampleKey = key;
        sampleSource = t.result;
        ResonancePlan plan = t.plan.copy();
        plan.wave[id] = mode;
        plan.nozzle[id] = new int[] { x, y };
        sampleResult = ResonanceModel.calc(plan);
        return sampleResult;
    }

    private void change(String title, ResonanceResult from, ResonanceResult to) {
        int j = 0;
        for (int i = 1; i < 5; i++) {
            if (Math.abs(from.dist[i] - to.dist[i]) > Math.abs(from.dist[j] - to.dist[j])) j = i;
        }
        text(6, 239, 169, title, CYAN);
        right(177, 239, 134, AREAS[j] + "  " + pct(from.dist[j]) + " → " + pct(to.dist[j]), MUTED);
    }

    private void fluid() {
        suggestion();
        ResonanceResult e = t.result;
        int[][] mix = t.plan.mix[0];
        int id = material(), n = 2 * e.resolution + 1;
        card(0, 0, 318, 260);
        text(6, 4, 55, tr("落点分布", "Scatter"), ACCENT);
        text(65, 4, 119, tr("分辨率  ", "Grid  ") + n + " × " + n, MUTED);
        right(187, 4, 124, tr("拟合上限  ", "Fit limit  ") + e.fitLimit + tr(" 分", ""), CYAN);
        text(6, 23, 22, tr("喷口", "Jet"), MUTED);
        double[][] handles = new double[mix.length][3];
        String[] labels = new String[mix.length];
        for (int j = 0; j < mix.length; j++) {
            int key = mix[j][0];
            labels[j] = Integer.toString(j + 1);
            handles[j][0] = key;
            handles[j][1] = e.centers[key][0];
            handles[j][2] = e.centers[key][1];
        }
        segment(29, 18, 116, 21, active(), labels);
        t.icon(0, id, 149, 20, 16);
        text(168, 23, 105, t.name(0, id), WHITE);
        int[] offset = t.plan.nozzle[id];
        face(275, 20, 37, 17, tr("归位", "Reset"), false, false, offset[0] == 0 && offset[1] == 0);
        segment(5, 214, 308, 21, t.plan.wave[id], t.zh ? MODES_ZH : MODES_EN);
        surface(Surface.INSET, 5, 43, 308, 168);
        int hover = pick(), hot = -1;
        double[] c = e.centers[id], aim = null;
        int a = offset[0], b = offset[1];
        if (hit(330, 167, 162, 85)) hot = (my - 167) / 17;
        else if (hit(343, 22, 147, 82)) hot = (int) Math.round((mx - 351) / 33d);
        else if (hit(26, 55, 275, 139) && hover < 0 && beforeDrag == null) {
            hot = ResonanceModel.field((mx - 26) * 100d / 274, (193 - my) * 100d / 138);
            a = (int) clip(Math.round(((mx - 26) * 100d / 274 - c[4]) / 5), -5, 5);
            b = (int) clip(Math.round(((193 - my) * 100d / 138 - c[5]) / 5), -5, 5);
            if (a != offset[0] || b != offset[1]) aim = new double[] { a, b };
        }
        double[] origin = beforeDrag != null || hover == active() || aim != null ? new double[] { c[4], c[5], 5, 5 }
            : null;
        plot = ScatterPlot.draw(
            26,
            55,
            274,
            138,
            e.points,
            ZONES,
            AREAS,
            REGIONS,
            handles,
            id,
            hot,
            hover,
            beforeDrag == null ? guide : null,
            origin,
            aim);
        if (beforeDrag != null) {
            change(tr("松开确认  ", "Release  ") + beforeDrag.score[0] + " → " + e.score[0] + tr(" 分", ""), beforeDrag, e);
        } else if (aim != null) {
            ResonanceResult next = testSpray(id, t.plan.wave[id], a, b);
            int dx = a - offset[0], dy = b - offset[1];
            String horizontal = dx == 0 ? "" : (dx > 0 ? tr("右 ", "R ") : tr("左 ", "L ")) + Math.abs(dx) + "  ";
            String vertical = dy == 0 ? "" : (dy > 0 ? tr("上 ", "U ") : tr("下 ", "D ")) + Math.abs(dy) + "  ";
            change(horizontal + vertical + tr("试算 ", "Score ") + next.score[0] + tr(" 分", ""), e, next);
        } else if (hit(5, 214, 308, 21)) {
            int mode = cell(5, 308, 5);
            ResonanceResult next = testSpray(id, mode, a, b);
            change(
                (t.zh ? MODES_ZH : MODES_EN)[mode] + tr("  预计 ", "  Score ") + next.score[0] + tr(" 分", ""),
                e,
                next);
        } else if (hot >= 0) {
            text(6, 239, 115, AREAS[hot] + tr(" 区共 ", "   ") + e.counts[hot] + tr(" 点", " hits"), CYAN);
            right(
                123,
                239,
                188,
                tr("喷口 ", "Jet ") + (active() + 1) + tr(" 贡献 ", "   ") + e.byType[id][hot] + tr(" 点", " hits"),
                MUTED);
        } else if (hover >= 0) {
            text(6, 239, 135, tr("喷口 ", "Jet ") + (hover + 1) + "  " + t.name(0, mix[hover][0]), MUTED);
            right(145, 239, 166, tr("滚轮上下，Shift + 滚轮左右", "Wheel Y, Shift + wheel X"), MUTED);
        } else if (sum(e.blend[0].excess) > .01) {
            double[] excess = e.blend[0].excess;
            int j = 0;
            for (int i = 1; i < mix.length; i++) if (excess[mix[i][0]] > excess[mix[j][0]]) j = i;
            text(6, 239, 132, tr("喷口 ", "Jet ") + (j + 1) + tr(" 占比过高", " dominates"), GOLD);
            right(140, 239, 171, tr("减少用量或混入其他流体", "Reduce it or mix in fluids"), MUTED);
        } else {
            text(6, 239, 115, "X  " + number(c[0]) + "    Y  " + number(c[1]), CYAN);
            right(123, 239, 188, tr("拖动准星，方向键微调，每步 5 格", "Drag or use arrows in steps of 5"), MUTED);
        }
        breakdown(e, hot);
    }

    private void breakdown(ResonanceResult e, int hot) {
        card(322, 0, 178, 124);
        surface(Surface.INSET, 327, 18, 168, 101);
        text(328, 4, 72, tr("分区占比", "Shares"), ACCENT);
        right(401, 4, 93, tr("偏差  ", "Error  ") + pct(e.raw[0]), MUTED);
        DistributionProfile.draw(351, 26, 132, 59, AREAS, e.goals, e.dist, hot);
        GuiDraw.drawRect(361, 106, 5, 4, GOLD);
        GuiDraw.drawRect(426, 106, 5, 4, CYAN);
        text(370, 102, 37, tr("目标", "Goal"), GOLD);
        text(435, 102, 37, tr("实测", "Actual"), CYAN);
        card(322, 128, 178, 132);
        surface(Surface.INSET, 327, 146, 168, 109);
        text(328, 132, 78, tr("各区落点", "Zone hits"), ACCENT);
        right(406, 132, 88, tr("容差  ", "Tol  ") + pct(e.band[0]), MUTED);
        mid(331, 150, 22, tr("区域", "ID"), MUTED);
        right(356, 150, 40, tr("目标", "Goal"), GOLD);
        right(400, 150, 44, tr("实测", "Actual"), CYAN);
        right(448, 150, 38, tr("点数", "Hits"), MUTED);
        GuiDraw.drawRect(331, 164, 160, 1, 0xff486982);
        for (int j = 0; j < AREAS.length; j++) {
            int y = 169 + 17 * j;
            if (hot == j) GuiDraw.drawRect(330, y - 2, 162, 16, 0xff233f57);
            mid(331, y, 22, AREAS[j], hot == j ? GOLD : WHITE);
            right(356, y, 40, pct(e.goals[j]), GOLD);
            right(400, y, 44, pct(e.dist[j]), CYAN);
            right(448, y, 38, Integer.toString(e.counts[j]), WHITE);
        }
    }

    private void point(int x, int y, boolean preview) {
        int id = preview ? nozzle : material();
        int a = (int) clip(x, -5, 5), b = (int) clip(y, -5, 5);
        if (a == t.plan.nozzle[id][0] && b == t.plan.nozzle[id][1]) return;
        if (preview) t.preview(d -> d.nozzle[id] = new int[] { a, b });
        else t.edit(d -> d.nozzle[id] = new int[] { a, b });
    }

    private void fluidClick() {
        if (hit(29, 18, 116, 21)) {
            t.selected[0] = cell(29, 116, t.plan.mix[0].length);
        } else if (hit(5, 214, 308, 21)) {
            int mode = cell(5, 308, 5), id = material();
            if (mode != t.plan.wave[id]) t.edit(d -> d.wave[id] = mode);
        } else if (hit(275, 20, 37, 17)) {
            point(0, 0, false);
        } else if (hit(26, 55, 275, 139)) {
            int index = pick();
            if (index < 0 && plot != null
                && plot.arrow != null
                && guide != null
                && adviceSource == t.result
                && Math.hypot(plot.arrow[0] - mx, plot.arrow[1] - my) < 7) {
                t.selected[0] = (int) guide[0];
                int[] at = t.plan.nozzle[material()];
                point(at[0] + (int) guide[1], at[1] + (int) guide[2], false);
                return;
            }
            if (index >= 0) t.selected[0] = index;
            beforeDrag = t.result;
            nozzle = material();
            previousX = t.plan.nozzle[nozzle][0];
            previousY = t.plan.nozzle[nozzle][1];
            anchorX = mx;
            anchorY = my;
            double[] center = t.result.centers[nozzle];
            startX = index >= 0 ? t.plan.nozzle[nozzle][0] : ((mx - 26) * 100d / 274 - center[4]) / 5;
            startY = index >= 0 ? t.plan.nozzle[nozzle][1] : ((193 - my) * 100d / 138 - center[5]) / 5;
            drag(mx, my);
        }
    }

    private static String volts(double value) {
        return String.format(Locale.ROOT, "%.2f V", value);
    }

    private double sampleTime(double t, int ms) {
        return (trigger == 1 ? 0d : 10d) + (t - .5) * (xy ? 20 : 10 * ms);
    }

    private void traces(Scope s, int ms) {
        if (sampled != s || sampledMs != ms || sampledTrigger != trigger || sampledXY != xy) {
            sampled = s;
            sampledMs = ms;
            sampledTrigger = trigger;
            sampledXY = xy;
            envelope = s.jitter < .8 ? null : new double[2][samples.length];
            for (int k = 0; k < samples.length; k++) {
                double time = sampleTime(k / (samples.length - 1d), ms);
                samples[k] = voltage(s, time);
                if (envelope != null) {
                    envelope[0][k] = voltage(s, time, -s.jitter)[1];
                    envelope[1][k] = voltage(s, time, s.jitter)[1];
                }
            }
        }
        boolean measuring = !xy && showCursor;
        String first, second;
        if (xy) {
            first = tr("目标   X = Y", "Goal   X = Y");
            second = tr("实测轨迹", "Measured");
        } else if (measuring) {
            first = "A    " + volts(voltage(s, sampleTime(cursors[0], ms))[0]);
            second = "B    " + volts(voltage(s, sampleTime(cursors[1], ms))[1]);
        } else {
            first = "CH1   " + tr("基准", "Ref") + "  " + volts(s.ref);
            second = "CH2   " + tr("实测", "Signal") + "  " + volts(s.volt);
        }
        surface(Surface.INSET, 5, 19, 352, 180);
        DualTraceScope.draw(
            5,
            19,
            352,
            180,
            samples,
            envelope,
            ms,
            trigger,
            held != null,
            xy,
            sweep,
            measuring ? cursors : null,
            s.ref,
            first,
            second);
    }

    private void phase() {
        ResonanceResult e = t.result;
        boolean hold = held != null;
        Scope s = hold ? held : e.scope;
        int ms = hold ? heldMs : e.dials[3];
        long now = System.nanoTime() / 1_000_000;
        long elapsed = Math.min(100, Math.max(0, now - lastScope));
        if (!hold && lastScope != 0) sweep = (sweep + elapsed / (xy ? 1350d : 1050d + 165 * ms)) % 1;
        card(0, 0, 362, 260);
        text(8, 4, 102, xy ? tr("相位图", "Phase plot") : tr("双踪示波器", "Dual trace"), ACCENT);
        text(111, 4, 52, hold ? tr("已冻结", "Hold") : "50 Hz", hold ? GOLD : MUTED);
        right(160, 4, 99, tr("偏差 ", "Error ") + pct(e.raw[1]), MUTED);
        right(266, 4, 86, tr("容差 ", "Tol ") + pct(e.band[1]), MUTED);
        traces(s, ms);
        text(9, 206, 109, tr("相差  ", "Phase  ") + signed(s.phi) + "°", CYAN);
        mid(120, 206, 117, tr("抖动  ±", "Jitter  ±") + number(s.jitter) + "°", WHITE);
        right(241, 206, 111, tr("相位上限  ", "Limit  ") + s.limit, WHITE);
        button(7, 228, 84, 24, hold ? tr("继续", "Run") : tr("冻结", "Hold"), hold);
        button(95, 228, 84, 24, trigger > 0 ? tr("上升沿", "Rise") : tr("下降沿", "Fall"), trigger < 0);
        button(183, 228, 84, 24, tr("游标", "Cursors"), showCursor && !xy);
        button(271, 228, 84, 24, xy ? tr("双踪", "Dual trace") : tr("X-Y 相位图", "X-Y plot"), xy);
        card(367, 0, 133, 260);
        for (int i = 0; i < 4; i++) {
            int y = 34 + 64 * i;
            if (i > 0) GuiDraw.drawRect(375, y - 32.5f, 116, 1, 0xff35536b);
            int value = e.dials[i], goal = i == 3 ? Integer.numberOfTrailingZeros(value) : value;
            if (lastScope == 0 || Math.abs(goal - hand[i]) < .002) hand[i] = goal;
            else hand[i] += (goal - hand[i]) * (1 - Math.exp(-elapsed / 55d));
            boolean turning = hand[i] != goal;
            PixelDial.draw(399, y, 27, MIN[i], MAX[i], hand[i], MARKS[i], turning);
            String label = switch (i) {
                case 0 -> tr("移相", "Phase");
                case 1 -> tr("增益", "Gain");
                case 2 -> tr("滤波", "Filter");
                default -> tr("时基", "Time/div");
            };
            String reading = switch (i) {
                case 0 -> signed(value) + "°";
                case 1 -> value + "%";
                case 2 -> value + tr(" 档", "");
                default -> value + " ms";
            };
            mid(428, y - 16, 65, label, ACCENT);
            mid(428, y + 4, 65, reading, turning ? GOLD : WHITE);
        }
        lastScope = now;
    }

    private void phaseClick() {
        if (hit(7, 228, 84, 24)) {
            held = held == null ? t.result.scope : null;
            heldMs = t.result.dials[3];
        } else if (hit(95, 228, 84, 24)) {
            trigger = -trigger;
        } else if (hit(183, 228, 84, 24)) {
            showCursor = xy || !showCursor;
            xy = false;
        } else if (hit(271, 228, 84, 24)) {
            xy = !xy;
        } else if (hit(37, 43, 289, 133)) {
            oldXY = xy;
            oldCursorVisible = showCursor;
            xy = false;
            double time = (mx - 37) / 288d;
            int near = Math.abs(time - cursors[0]) < Math.abs(time - cursors[1]) ? 0 : 1;
            if (showCursor && Math.abs(time - cursors[near]) < .041) cursor = near;
            showCursor = true;
            moving = cursor;
            oldCursor = cursors[moving];
            drag(mx, my);
        } else if (hit(367, 0, 133, 260)) {
            t.hint(tr("更换金属箔或调整用量，旋钮会随之转动。", "Change the metal foils or their amounts to turn the dials."));
        }
    }

    private final String[][] readings = new String[9][2];
    private Run displayed;
    private String total, demand, bus;
    private final String[] lag = new String[3];

    private void readings(ResonanceResult e, Run run) {
        if (displayed == run) return;
        displayed = run;
        total = bw(sum(run.tx));
        demand = bw(e.required);
        bus = bw(e.bandwidth);
        for (int j = 0; j < 3; j++) {
            lag[j] = number(run.lag[j]) + " ms";
            String a = bw(e.load[j]), b = bw(run.tx[j]);
            readings[j][0] = a;
            readings[j][1] = e.load[j] > run.tx[j] && a.equals(b) ? "<" + b : b;
            if (j == run.fault) {
                readings[j + 3][0] = tr("断开", "Offline");
                readings[j + 3][1] = "";
            } else pair(j + 3, run.used[j], run.lanes[j]);
            pair(j + 6, run.offered[j], run.cap[j]);
        }
    }

    private void pair(int index, double value, double limit) {
        String a = bw(value), b = bw(limit);
        readings[index][0] = value > limit && a.equals(b) ? ">" + a : a;
        readings[index][1] = b;
    }

    private void pin(int column, int row, String label, boolean selected, double ratio, boolean hot, int tint) {
        int x = COLUMNS[column], y = 77 + row * 56, color = hot ? WARN : tint;
        String[] reading = readings[column * 3 + row];
        button(x, y - 20, 54, 17, label, selected);
        mid(x - 1, y - 3, 56, reading[0], column == 0 ? tint : color);
        mid(x - 1, y + 8, 56, reading[1], column == 0 ? color : MUTED);
        GuiDraw.drawRect(x + 2, y + 21, 50, 2, 0xff294459);
        int n = (int) Math.round(50 * clip(ratio, 0, 1));
        if (n > 0) GuiDraw.drawRect(x + 2, y + 21, n, 2, color);
    }

    private void network() {
        ResonanceResult e = t.result;
        ResonancePlan d = t.plan;
        Run run = e.runs[fault + 1];
        readings(e, run);
        long now = System.nanoTime() / 1_000_000;
        if (!paused && lastPacket != 0) packetTime += Math.min(90, Math.max(0, now - lastPacket));
        lastPacket = now;
        card(0, 0, 500, 260);
        segment(5, 5, 118, 22, spare ? 1 : 0, tr("主线 ", "Main ") + e.score[2], tr("备用 ", "Spare ") + e.reserve);
        mid(126, 10, 45, tr("断路测试", "Fault"), MUTED);
        segment(174, 5, 124, 22, fault + 1, tr("正常", "OK"), "M1", "M2", "M3");
        mid(301, 10, 107, tr("总线 ", "Bus ") + bus, e.required > e.bandwidth ? WARN : CYAN);
        button(410, 6, 40, 20, tr("探针", "Probe"), probe);
        button(454, 6, 40, 20, paused ? tr("继续", "Run") : tr("暂停", "Pause"), paused);
        surface(Surface.INSET, 5, 31, 490, 189);
        mid(8, 35, 61, tr("请求 / 送达", "In / Sent"), MUTED);
        mid(219, 35, 62, tr("通道 / 上限", "Link / Max"), MUTED);
        mid(430, 35, 62, tr("输出 / 上限", "Out / Max"), MUTED);
        CircuitBoard.draw(
            5,
            31,
            d.via,
            d.spare,
            d.r,
            focus,
            spare,
            fault,
            packetTime,
            e.load,
            run.tx,
            run.lag,
            run.moved,
            run.lanes);
        int link = spare ? d.spare[focus] : d.via[focus];
        for (int j = 0; j < 3; j++) {
            pin(
                0,
                j,
                tr("输入 ", "In ") + PORTS[j],
                j == focus,
                e.load[j] > 0 ? run.tx[j] / e.load[j] : 0,
                e.load[j] > run.tx[j],
                TINT[j]);
            pin(
                1,
                j,
                "M" + (j + 1),
                j == link,
                run.lanes[j] > 0 ? run.used[j] / run.lanes[j] : 0,
                j == fault || run.used[j] > run.lanes[j],
                run.via[focus] == j ? TINT[focus] : AXIS);
            pin(
                2,
                j,
                tr("输出 ", "Out ") + AREAS[j],
                d.r[focus] == j,
                run.cap[j] > 0 ? run.offered[j] / run.cap[j] : 0,
                run.offered[j] > run.cap[j],
                d.r[focus] == j ? TINT[focus] : AXIS);
        }
        int port = port();
        if (!probe && port >= 3) previewRoute(port);
        if (wire >= 0 && moved) {
            if (port >= 3 && previewPlan != null) {
                CircuitBoard
                    .preview(5, 31, spare ? previewPlan.spare : previewPlan.via, previewPlan.r, wire, 0xfffff1ae);
            } else CircuitBoard.drag(5, 31, wire, relay, mx, my);
        }
        int k = probe ? probe(run) : focus;
        int m = run.via[k], output = d.r[k];
        boolean main = m == d.via[k];
        text(10, 223, 69, PORTS[k] + " → M" + (m + 1) + " → " + AREAS[output], TINT[k]);
        text(81, 223, 78, tr("时延 ", "Lag ") + lag[k], run.lag[k] > 7 ? WARN : MUTED);
        text(161, 223, 77, main ? tr("主线传输", "Main") : tr("备用传输", "Spare"), main ? AXIS : GOLD);
        text(
            222,
            223,
            59,
            (main ? tr("备用 ", "Spare ") : tr("主线 ", "Main ")) + "M" + ((main ? d.spare[k] : d.via[k]) + 1),
            MUTED);
        right(296, 223, 89, tr("需求 ", "Need ") + demand, WHITE);
        right(390, 223, 100, tr("送达 ", "Sent ") + total, run.ok ? CYAN : WARN);
        guidance(port, e, run);
        String limit = spare ? tr("备用上限 ", "Spare limit ") + e.spareLimit : tr("主线上限 ", "Main limit ") + e.lineLimit;
        right(
            360,
            241,
            130,
            e.netOK ? limit + tr(" 分", "") : tr("主线不足", "Main overloaded"),
            !e.netOK ? WARN : e.reserveOK ? CYAN : GOLD);
    }

    private int probe(Run run) {
        if (hit(5, 50, 490, 167)) {
            probeX = mx;
            probeY = my;
        }
        CircuitBoard.Probe p = CircuitBoard.nearest(5, 31, run.via, t.plan.r, focus, probeX, probeY);
        int x = (int) Math.round(p.x), y = (int) Math.round(p.y), k = p.k;
        int m = run.via[k], out = t.plan.r[k], color = TINT[k];
        int l = (int) clip(x - 61, 13, 364), top = y < 135 ? y + 16 : y - 68;
        double used = p.side == 0 ? run.used[m] : run.offered[out];
        double max = p.side == 0 ? run.lanes[m] : run.cap[out];
        for (int i = -1; i <= 1; i += 2) {
            GuiDraw.drawRect(x - 9, y + 9 * i, 18, 1, color);
            GuiDraw.drawRect(x + 9 * i, y - 9, 1, 18, color);
            GuiDraw.drawRect(x - 1, y + i * 11 - 2, 2, 4, WHITE);
            GuiDraw.drawRect(x + i * 11 - 2, y - 1, 4, 2, WHITE);
        }
        card(l, top, 123, 51);
        String channel = "M" + (m + 1);
        text(l + 5, top + 4, 49, p.side == 0 ? PORTS[k] + " → " + channel : channel + " → " + AREAS[out], color);
        right(l + 54, top + 4, 64, bw(p.side == 0 ? t.result.load[k] : run.moved[k]), WHITE);
        text(l + 5, top + 19, 49, p.side == 0 ? tr("通道占用", "Used") : tr("输出占用", "Out"), MUTED);
        right(l + 54, top + 19, 64, bw(used), used > max ? WARN : color);
        text(l + 5, top + 34, 49, used > max ? tr("缺少带宽", "Short") : tr("剩余带宽", "Free"), MUTED);
        right(l + 54, top + 34, 64, bw(Math.abs(max - used)), used > max ? WARN : color);
        return k;
    }

    private int port() {
        for (int j = 0; j < 3; j++) {
            for (int k = 0; k < 3; k++) {
                if (hit(COLUMNS[j], 57 + 56 * k, 54, 43)) return 3 * j + k;
            }
        }
        return -1;
    }

    private boolean assign(ResonancePlan plan, int k, int m, int out) {
        if (m >= 0) {
            if (spare && plan.via[k] == m) return false;
            if (spare) plan.spare[k] = m;
            else {
                if (plan.spare[k] == m) plan.spare[k] = plan.via[k];
                plan.via[k] = m;
            }
        }
        if (out >= 0) plan.r[k] = out;
        return true;
    }

    private void previewRoute(int port) {
        int k = wire >= 0 ? wire : focus;
        int m = port < 6 ? port - 3 : relay;
        int out = port < 6 ? -1 : port - 6;
        int key = ((k * 4 + m + 1) * 4 + out + 1) * 2 + (spare ? 1 : 0);
        if (previewSource == t.result && previewKey == key) return;
        previewSource = t.result;
        previewKey = key;
        ResonancePlan next = t.plan.copy();
        previewPlan = assign(next, k, m, out) ? next : null;
        previewResult = previewPlan == null ? null : ResonanceModel.calc(next);
    }

    private String reason(String reason) {
        return t.zh ? reason
            : reason.replace("总线缺 ", "Bus short by ")
                .replace(" 口缺 ", " short by ")
                .replace(" 缺 ", " short by ");
    }

    private void guidance(int port, ResonanceResult e, Run run) {
        int color = WHITE;
        String tip;
        if (probe) {
            tip = tr("移动探针，查看走线负载。再次点探针退出", "Move to inspect load. Click Probe to exit.");
        } else if (port >= 3 && previewPlan == null) {
            tip = tr("这里已接主线，请选另一条通道", "Select a different relay for the spare.");
            color = WARN;
        } else if (port >= 3 && !previewResult.netOK) {
            tip = reason(previewResult.netReason) + tr("，无法开工", ". Cannot start.");
            color = WARN;
        } else if (port >= 3 && !e.netOK) {
            tip = tr("改接后主线带宽充足", "This route meets the bandwidth requirement.");
            color = CYAN;
        } else if (port >= 3) {
            tip = tr("主线 ", "Main ") + e.score[2]
                + " → "
                + previewResult.score[2]
                + tr("    备用 ", "    Spare ")
                + e.reserve
                + " → "
                + previewResult.reserve;
            if (e.score[2] > previewResult.score[2] || e.reserve > previewResult.reserve) color = GOLD;
        } else if (wire >= 0) {
            tip = relay < 0 ? tr("拖到中间通道或右侧输出", "Drag to a relay or output.")
                : tr("拖到右侧输出，同时接通两段线路", "Drag to an output to connect both segments.");
        } else if (!e.netOK) {
            tip = reason(e.netReason) + (e.required > e.bandwidth ? tr("，换用高带宽芯片", ". Use a faster chip.")
                : tr("，分散走线或更换芯片", ". Reroute or change chips."));
            color = WARN;
        } else if (!run.ok) {
            tip = "M" + (fault + 1)
                + tr(" 断开后，", " offline. ")
                + reason(run.reason)
                + tr("。调整备用线", ". Reroute the spare.");
            color = WARN;
        } else if (fault >= 0) {
            tip = "M" + (fault + 1) + tr(" 已断开，三路仍能全部送达", " offline. All three streams delivered.");
        } else if (spare) {
            tip = tr("点中间通道改备用线，虚线表示待命", "Pick a relay. Dashed lines show standby routes.");
        } else if (run.empty > 0) {
            tip = tr("还有 ", "Idle outputs  ") + run.empty + tr(" 个输出闲置", "");
            color = GOLD;
        } else {
            tip = tr("先选输入，再点通道和输出。也可以直接拖线", "Pick an input, then a relay and output, or drag a wire.");
        }
        text(10, 241, 348, tip, color);
    }

    private void selectLane(int lane) {
        focus = lane;
        if (spare) fault = t.plan.via[lane];
    }

    private void networkClick() {
        if (hit(5, 5, 118, 22)) {
            spare = cell(5, 118, 2) == 1;
            fault = spare ? t.plan.via[focus] : -1;
        } else if (hit(174, 5, 124, 22)) {
            fault = cell(174, 124, 4) - 1;
        } else if (hit(410, 6, 40, 20)) {
            probe = !probe;
            probeY = 77 + focus * 56;
        } else if (hit(454, 6, 40, 20)) {
            paused = !paused;
        } else if (hit(5, 50, 490, 167)) {
            int port = port();
            if (port < 0) {
                if (!probe) {
                    CircuitBoard.Probe p = CircuitBoard
                        .nearest(5, 31, t.result.runs[fault + 1].via, t.plan.r, focus, mx, my);
                    if (p.d < 7) selectLane(p.k);
                }
                return;
            }
            probe = false;
            if (port >= 6) {
                t.edit(d -> d.r[focus] = port - 6);
                return;
            }
            if (port < 3) selectLane(port);
            wire = focus;
            relay = port >= 3 ? port - 3 : -1;
            dragX = mx;
            dragY = my;
            moved = false;
        }
    }

    void click(int x, int y, int button) {
        if (button != 0 || !t.result.valid) return;
        mx = x;
        my = y;
        switch (t.tab) {
            case 0 -> fluidClick();
            case 1 -> phaseClick();
            case 2 -> networkClick();
        }
    }

    void drag(int x, int y) {
        mx = x;
        my = y;
        if (beforeDrag != null) {
            point(
                (int) Math.round(startX + (x - anchorX) * 20d / 274),
                (int) Math.round(startY - (y - anchorY) * 20d / 138),
                true);
        } else if (moving >= 0) {
            cursors[moving] = clip((x - 37) / 288d, 0, 1);
        } else if (wire >= 0) {
            moved |= Math.hypot(x - dragX, y - dragY) > 4;
        }
    }

    void release(int x, int y) {
        drag(x, y);
        if (beforeDrag != null) {
            beforeDrag = null;
            t.commit();
        } else if (moving >= 0) {
            cursor = 1 - moving;
            moving = -1;
        } else if (wire >= 0) {
            int port = moved ? port() : relay >= 0 ? 3 + relay : -1;
            int k = wire, m = port < 6 ? port - 3 : relay, out = port >= 6 ? port - 6 : -1;
            wire = relay = -1;
            if (port < 3) return;
            if (spare && t.plan.via[k] == m) {
                t.hint(tr("备用线要避开这条主线。", "Choose a relay other than the main relay."));
                return;
            }
            t.edit(d -> assign(d, k, m, out));
        }
    }

    boolean key(int code) {
        if (code == Keyboard.KEY_ESCAPE) {
            if (beforeDrag != null) {
                point(previousX, previousY, true);
                beforeDrag = null;
                return true;
            }
            if (probe && t.tab == 2) {
                probe = false;
                return true;
            }
            if (moving >= 0) {
                xy = oldXY;
                showCursor = oldCursorVisible;
                cursors[moving] = oldCursor;
            }
            if (wire >= 0 || moving >= 0) {
                wire = relay = moving = -1;
                return true;
            }
        }
        if (t.tab == 0 && beforeDrag == null) {
            int j = code - Keyboard.KEY_1;
            if (j >= 0 && j < t.plan.mix[0].length) {
                t.selected[0] = j;
                return true;
            }
            int[] p = t.plan.nozzle[material()];
            switch (code) {
                case Keyboard.KEY_LEFT -> point(p[0] - 1, p[1], false);
                case Keyboard.KEY_RIGHT -> point(p[0] + 1, p[1], false);
                case Keyboard.KEY_UP -> point(p[0], p[1] + 1, false);
                case Keyboard.KEY_DOWN -> point(p[0], p[1] - 1, false);
                default -> {
                    return false;
                }
            }
            return true;
        }
        if (t.tab == 1 && showCursor && !xy && (code == Keyboard.KEY_LEFT || code == Keyboard.KEY_RIGHT)) {
            cursors[cursor] = clip(cursors[cursor] + (code == Keyboard.KEY_LEFT ? -.01 : .01), 0, 1);
            return true;
        }
        return false;
    }

    void scroll(int x, int y, int direction) {
        mx = x;
        my = y;
        if (t.tab != 0 || beforeDrag != null || !hit(26, 55, 275, 139)) return;
        int i = pick();
        if (i >= 0) t.selected[0] = i;
        int[] p = t.plan.nozzle[material()];
        if (GuiScreen.isShiftKeyDown()) point(p[0] + direction, p[1], false);
        else point(p[0], p[1] + direction, false);
    }
}
