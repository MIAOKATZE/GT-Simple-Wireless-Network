// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.utils.Alignment;
import com.miaokatze.gtswn.common.resonance.ResonanceModel.Bond;
import com.miaokatze.gtswn.common.resonance.ResonanceModel.Material;
import com.miaokatze.gtswn.common.resonance.ResonanceModel.Trait;
import com.miaokatze.miaoui.core.UiBehaviors;

import codegt.mui2.v7.modules.V8ControlSurfaces;
import codegt.mui2.v7.modules.V8ControlSurfaces.Surface;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Responsive, virtualized material tray. Positions are in unscaled MUI coordinates. */
@SideOnly(Side.CLIENT)
final class ResonanceTray {

    static final int HELP = 1, PRESETS = 2, SCORE = 3, BILL = 4, EDIT = 5;
    private static final int F = 0xffeaf6ff, M = 0xff9ec4de, A = 0xffb3e4f4, OK = 0xffa1dc95, BAD = 0xffff8e7e;
    private static final int[] INK = { 0xff64e3dc, 0xfff6c36a, 0xffbeabfc, 0xff84ccff, 0xffef8a79, 0xffb1d98e,
        0xffe79dd6 };
    private static final String[] GRADES = { "LV", "MV", "HV", "EV", "IV", "LuV", "ZPM", "UV", "UHV", "UEV", "UIV",
        "UMV" };
    private static final String[][] TAGS = { { "Focus", "Pure", "Eddy", "Haze" }, { "Lock", "Quiet", "Drift", "Ring" },
        { "Boost", "Wide", "Jam", "Heat" } };
    private final ResonanceTerminal t;
    private final List<Integer> feed = new ArrayList<>();
    private final List<String> families = new ArrayList<>();
    private int left, extraWidth;
    private boolean[] partner;
    private int mode, page, grade = -1, family, top, bottom, pairs, scrollBill;
    private String search = "", typed = "";
    private int input = -1, slide = -1, scrollBar, pressed = -1, startX, startY;
    private int mx, my;
    private boolean moved;
    private String bondLabel, modifier;

    ResonanceTray(ResonanceTerminal terminal) {
        t = terminal;
        resize(0);
    }

    void resize(int extraWidth) {
        this.extraWidth = extraWidth;
        left = t.compact ? 330 : 506;
        if (!t.compact && page == EDIT) page = 0;
    }

    private int sliderWidth() {
        return (t.zh ? 50 : 42) + extraWidth;
    }

    private String tr(String zh, String en) {
        return t.tr(zh, en);
    }

    String title(int i) {
        return i == 0 ? tr("流体", "Fluids") : i == 1 ? tr("金属箔", "Foils") : tr("芯片", "Chips");
    }

    String unit(int i) {
        return i == 0 ? " L" : tr(i == 1 ? " 张" : " 枚", " pcs");
    }

    private Material[] materials() {
        return ResonanceModel.materials[t.tab];
    }

    private Trait[] extras() {
        return ResonanceModel.traits[t.tab];
    }

    private int[][] rows() {
        return t.plan.mix[t.tab];
    }

    private ResonanceResult.Blend mix() {
        return t.result.blend[t.tab];
    }

    private int index(int id) {
        for (int i = 0; i < rows().length; i++) if (rows()[i][0] == id) return i;
        return -1;
    }

    private static int limit(int n, int max) {
        return Math.max(0, Math.min(n, max));
    }

    private static String amount(int v) {
        return String.format(Locale.US, "%,d", v);
    }

    private static String percent(double share) {
        int tenths = (int) Math.round(share * 1000);
        if (tenths == 150 && share < .15) return "<15%";
        return tenths % 10 == 0 ? tenths / 10 + "%" : tenths / 10 + "." + tenths % 10 + "%";
    }

    private String tag(Material m) {
        return tr(m.tag, TAGS[t.tab][m.tagId]);
    }

    void switchTab() {
        blur();
        mode = family = top = bottom = 0;
        grade = -1;
        search = "";
        page = 0;
        refresh();
    }

    void refresh() {
        top = limit(top, rows().length - 3);
        families.clear();
        families.add(tr("分类", "Type"));
        feed.clear();
        String q = search.toLowerCase(Locale.ROOT);
        partner = new boolean[materials().length];
        pairs = 0;
        bondLabel = tr("未配对", "No pair");
        int b = 0;
        for (Bond link : ResonanceModel.bonds[t.tab]) {
            if (index(link.a) >= 0) partner[link.b] = true;
            if (index(link.b) >= 0) partner[link.a] = true;
            if (mix().bond[b] > 0) bondLabel = tr(link.name, "Pair") + " " + percent(mix().bond[b]);
            b++;
        }
        int suppressed = 0;
        for (int id : mix().active) if (mix().suppressed[id]) suppressed++;
        if (suppressed > 0) bondLabel = tr("已压制 " + suppressed + " 项", "Muted " + suppressed);
        for (int i = 0; i < materials().length; i++) {
            Material m = materials()[i];
            if (!families.contains(m.family)) families.add(m.family);
            if (partner[i]) pairs++;
            if (mode == 2 || mode == 1 && !partner[i] || grade >= 0 && grade != m.rank) continue;
            if (family > 0 && families.indexOf(m.family) != family) continue;
            if (!q.isEmpty()
                && !(m.name + " " + m.source + " " + m.family + " " + m.tag + " " + tag(m) + " " + t.name(t.tab, i))
                    .toLowerCase(Locale.ROOT)
                    .contains(q))
                continue;
            feed.add(i);
        }
        feed.sort(Comparator.comparingInt(i -> materials()[i].rank));
        if (mode == 2) for (int i = 1; i < extras().length; i++) feed.add(i);
        bottom = limit(bottom, feed.size() - 4);
        int k = t.plan.z[t.tab];
        modifier = k == 0 ? tr(t.tab == 0 ? "特殊流体 未选" : t.tab == 1 ? "特殊箔 未选" : "特殊元件 未选", "No modifier")
            : tr(extras()[k].tag, "Extra") + " " + amount((mix().n + 9) / 10 * extras()[k].unit) + unit(t.tab);
    }

    private void face(Surface surface, int x, int y, int w, int h) {
        V8ControlSurfaces.texture(t.s, surface)
            .draw(t.ctx, x, y, w, h, t.theme.getTheme());
    }

    private void text(String txt, int x, int y, int w, int c, Alignment align) {
        UiBehaviors.drawFittedSingleLine(txt, x, y, w, 12, c, false, align, true);
    }

    private void line(String txt, int x, int y, int w, int c) {
        text(txt, x, y, w, c, Alignment.CenterLeft);
    }

    private boolean over(int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void button(String label, int x, int y, int w, int h, boolean on) {
        face(
            on ? Surface.BUTTON_SELECTED : over(x, y, w, h) ? Surface.BUTTON_HOVER : Surface.BUTTON_NORMAL,
            x,
            y,
            w,
            h);
        if (!label.isEmpty()) text(label, x + 2, y + (h - 12) / 2, w - 4, F, Alignment.Center);
    }

    private void bar(int y, int h, int count, int visible, int offset) {
        if (count <= visible) return;
        int size = Math.max(12, h * visible / count), x = left + 157 + extraWidth;
        int pos = y + (h - size) * offset / (count - visible);
        face(Surface.SCROLLBAR_TRACK, x, y, 6, h);
        face(Surface.SCROLLBAR_THUMB, x, pos, 6, size);
    }

    private void badge(int id, int x, int y, int w) {
        Material m = materials()[id];
        boolean suppressed = mix().suppressed[id];
        boolean muted = m.tagId < 2 && mix().share[id] > 0 && mix().share[id] < .15;
        text(
            (suppressed ? "×" : muted ? "·" : m.tagId < 2 ? "+" : "-") + tag(m),
            x,
            y,
            w,
            suppressed ? 0xff7ad9ff : muted ? M : m.tagId < 2 ? OK : BAD,
            Alignment.CenterRight);
    }

    private String brief(int id) {
        String display = t.name(t.tab, id);
        return switch (display) {
            case "电路板（IC2）" -> "IC2 电路板";
            case "高级电路板（IC2）" -> "IC2 高级板";
            default -> display;
        };
    }

    private void basket() {
        int x = left, d = extraWidth;
        face(Surface.CARD, x, 0, 170 + d, 120);
        line(title(t.tab) + tr("配比", " mix"), x + 6, 3, 64, A);
        text(rows().length + " / 7", x + 69 + d / 2, 3, 34, M, Alignment.CenterRight);
        text(amount(t.totals[t.tab]) + unit(t.tab), x + 105 + d, 3, 58, F, Alignment.CenterRight);
        double l = 0;
        for (int i = 0; i < rows().length; i++) {
            double end = l + mix().share[rows()[i][0]] * (158 + d);
            GuiDraw.drawRect(
                x + 6 + Math.round(l),
                17,
                Math.max(1, Math.round(end) - Math.round(l) - (i + 1 == rows().length ? 0 : 1)),
                3,
                INK[i]);
            l = end;
        }
        face(Surface.INSET, x + 5, 21, 160 + d, 79);
        for (int i = top; i < Math.min(top + 3, rows().length); i++) {
            int y = 23 + 25 * (i - top), id = rows()[i][0], count = rows()[i][1];
            button("", x + 7, y, 148 + d, 24, false);
            face(t.tab == 0 && t.selected[t.tab] == i ? Surface.SLOT_SELECTED : Surface.SLOT, x + 8, y + 2, 20, 20);
            t.icon(t.tab, id, x + 10, y + 4, 16);
            int fill = mix().excess[id] > 0 ? BAD : INK[i];
            String label = brief(id);
            String value = t.tab == 0 ? amount(count * materials()[id].unit) + unit(t.tab) : percent(mix().share[id]);
            var font = Minecraft.getMinecraft().fontRenderer;
            int w = font.getStringWidth(value);
            boolean room = font.getStringWidth(label) + w <= 75 + d;
            line(label, x + 31, y + 1, room ? 77 + d - w : 80 + d, fill);
            if (room) text(value, x + 31, y + 1, 79 + d, M, Alignment.CenterRight);
            int length = sliderWidth();
            badge(id, x + 31 + length, y + 12, 80 + d - length);
            int n = (int) Math.round(mix().share[id] * length);
            GuiDraw.drawRect(x + 31, y + 16, length, 3, 0xff101f2e);
            if (n > 0) GuiDraw.drawRect(x + 31, y + 16, n, 3, fill);
            if (rows().length > 1) {
                GuiDraw.drawRect(x + 31 + Math.round((60 + mix().tier) * length / 100), y + 15, 1, 5, M);
                GuiDraw.drawRect(x + 30 + Math.max(1, Math.min(length - 1, n)), y + 15, 3, 5, fill);
            }
            face(input == i ? Surface.INPUT_FOCUS : Surface.INPUT, x + 113 + d, y + 4, 22, 17);
            text(input == i ? typed + "_" : "" + count, x + 113 + d, y + 6, 22, F, Alignment.Center);
            button("×", x + 137 + d, y + 4, 17, 17, false);
        }
        bar(23, 75, rows().length, 3, top);
        line(bondLabel, x + 6, 104, 81 + d / 2, 0xff7ad9ff);
        text(modifier, x + 87 + d / 2, 104, 76 + (d + 1) / 2, M, Alignment.CenterRight);
    }

    private void shelf() {
        int x = left, d = extraWidth;
        face(Surface.CARD, x, 122, 170 + d, 138);
        face(Surface.INSET, x + 5, 126, 160 + d, 19);
        int span = 156 + d;
        for (int i = 0; i < 3; i++) {
            int start = span * i / 3, width = span * (i + 1) / 3 - start;
            face(mode == i ? Surface.BUTTON_SELECTED : Surface.TAB_INACTIVE, x + 7 + start, 128, width, 15);
            String label = switch (i) {
                case 0 -> tr(t.tab == 1 && width < 62 ? "箔库 " : title(t.tab) + "库 ", "All ") + materials().length;
                case 1 -> tr("配对 ", "Pairs ") + pairs;
                default -> tr("特殊 ", "Extra ") + (extras().length - 1);
            };
            text(label, x + 7 + start, 130, width, F, Alignment.Center);
        }
        if (mode == 2) {
            button(tr("移除特殊用料", "Remove modifier"), x + 5, 148, 160 + d, 17, false);
        } else {
            face(input == -2 ? Surface.INPUT_FOCUS : Surface.INPUT, x + 5, 148, 83 + d, 17);
            line(
                input == -2 ? search + "_" : search.isEmpty() ? tr("名称或词条", "Find or filter") : search,
                x + 9,
                151,
                74 + d,
                M);
            button(families.get(family), x + 90 + d, 148, 37, 17, family > 0);
            button(grade < 0 ? tr("档位", "Tier") : GRADES[grade], x + 129 + d, 148, 36, 17, grade >= 0);
        }
        face(Surface.INSET, x + 5, 168, 160 + d, 88);
        for (int i = bottom; i < Math.min(bottom + 4, feed.size()); i++) {
            int id = feed.get(i), y = 170 + 21 * (i - bottom);
            boolean extra = mode == 2;
            Trait m = extra ? extras()[id] : materials()[id];
            int used = extra ? (t.plan.z[t.tab] == id ? 0 : -1) : index(id);
            button("", x + 7, y, 148 + d, 20, false);
            face(used < 0 ? Surface.SLOT : Surface.SLOT_SELECTED, x + 8, y, 20, 20);
            if (used < 0 && ("oxygen".equals(m.source) || "nitrogen".equals(m.source)))
                GuiDraw.drawRect(x + 9, y + 1, 18, 18, 0xff496579);
            t.icon(t.tab, m.source, x + 10, y + 2, 16);
            line(
                extra ? t.name(t.tab, m) : brief(id),
                x + 31,
                y + 4,
                d + (extra ? 87 : t.zh ? 66 : 60),
                used >= 0 ? INK[used] : !extra && partner[id] ? OK : F);
            if (!extra) badge(id, x + d + (t.zh ? 98 : 92), y + 4, t.zh ? 30 : 36);
            text(
                extra ? (mix().n + 9) / 10 * m.unit + unit(t.tab) : GRADES[materials()[id].rank],
                x + d + (extra ? 119 : 130),
                y + 4,
                extra ? 33 : 21,
                M,
                Alignment.CenterRight);
        }
        bar(170, 84, feed.size(), 4, bottom);
    }

    private void inspect(int id, boolean extra) {
        Trait m = extra ? extras()[id] : materials()[id];
        int x = left - 233, y = Math.min(139, Math.max(0, my - 35));
        face(Surface.PANEL_BODY, x, y, 230, 116);
        t.icon(t.tab, m.source, x + 8, y + 8, 18);
        line(t.name(t.tab, m), x + 31, y + 10, 187, F);
        line(tr(m.tag + "  ·  " + m.hint, extra ? "Special input" : tag(materials()[id])), x + 9, y + 31, 212, A);
        if (extra) {
            line(tr("每批用量 ", "Per batch ") + (mix().n + 9) / 10 * m.unit + unit(t.tab), x + 9, y + 51, 212, F);
            line(tr("点击装入，再次点击移除。", "Click to install or remove."), x + 9, y + 78, 212, M);
        } else {
            Material mat = materials()[id];
            String[] attrs = { tr("横位 / 纵位 / 扩散", "X / Y / spread"), tr("移相 / 增益 / 滤波", "Phase / gain / filter"),
                tr("带宽 / 时延 / 备用率", "Bandwidth / latency / reserve") };
            String a = t.tab == 2 ? ResonanceModel.bw(mat.grain[0]) : "" + (int) mat.grain[0];
            line(
                attrs[t.tab] + "   " + a + " / " + (int) mat.grain[1] + " / " + (int) mat.grain[2],
                x + 9,
                y + 48,
                212,
                F);
            String suffix = mix().suppressed[id] ? tr("压制来源 ", "Suppressed by ") + t.name(t.tab, mix().suppressor[id])
                : tr("每份 ", "Per portion ") + m.unit + unit(t.tab) + "    " + percent(mix().share[id]);
            line(suffix, x + 9, y + 65, 212, M);
            for (Bond link : ResonanceModel.bonds[t.tab]) {
                int other = link.a == id ? link.b : link.b == id ? link.a : -1;
                if (other < 0 || index(other) < 0) continue;
                line(
                    t.name(t.tab, other) + " · " + tr(link.name + "  " + link.hint, "Partner"),
                    x + 9,
                    y + 84,
                    212,
                    OK);
                break;
            }
        }
    }

    void toggle(int target) {
        blur();
        page = page == target ? 0 : target;
        scrollBill = 0;
    }

    boolean coversInstrument() {
        return page != 0;
    }

    private void details() {
        face(Surface.CARD, 0, 0, 500, 260);
        String[] names = { "", tr("调配说明", "Tuning"), tr("预设", "Presets"), tr("判分", "Score"), tr("每批用量", "Per batch"),
            tr("编辑配比", "Edit mix") };
        line(names[page], 10, 6, 260, A);
        button(tr("返回", "Back"), 433, 4, 61, 18, false);
        if (page == PRESETS) {
            for (int i = 0; i < ResonanceModel.presets.length; i++) {
                var p = ResonanceModel.presets[i];
                int y = 29 + i * 27;
                button(tr(p.name, p.name.split(" ")[0]), 9, y, 132, 24, false);
                line(tr(p.hint, "Load this ingredient mix and routing"), 149, y + 6, 340, M);
            }
        } else if (page == HELP) {
            String[][] help = {
                { tr("拖动喷口，切换分布形状。让蓝线贴近黄线。", "Move the inlets and change the pattern to match the gold line."),
                    tr(
                        "流体决定落点范围和目标比例。某区落点偏少，就把喷口往那里移。",
                        "The fluids set the spread and target. Aim at regions with too few hits."),
                    tr("湍流会把落点推散，凝聚能收窄分布。", "Turbulence spreads the dots. Focus narrows the cloud.") },
                { tr(
                    "换箔或调份数，让两条波形重合。旋钮会随配比转动。",
                    "Change foils or portions to align the traces. The dials follow the mix."),
                    tr("波峰左右错开时调整相移，高低不同时调整增益。", "Adjust phase for horizontal offsets and gain for height."),
                    tr("波形不稳时，试着用锁相箔压住漂移。", "If the trace drifts, pair the foil with a phase-locking foil.") },
                { tr(
                    "先接通三条主线，再逐条模拟断路，检查备用线路。",
                    "Connect all main lines, then test each failure with the backup routes."),
                    tr(
                        "带宽不足就无法开工。换更快的芯片，或把负载分给空闲端口。",
                        "Insufficient bandwidth blocks startup. Upgrade chips or spread the load."),
                    tr(
                        "同款芯片叠加的收益会递减。备用线送不完，次级减免就会受限。",
                        "Stacking has diminishing returns. Backup capacity limits secondary relief.") } };
            line(title(t.tab), 12, 33, 470, OK);
            for (int i = 0; i < 3; i++) line(help[t.tab][i], 12, 58 + 24 * i, 470, F);
            line(
                tr(
                    "每类至少两种主料各占 15%。点击库中原料加入，拖到已有行替换。",
                    "Use two inputs at 15% each. Click to add or drag onto a row to replace."),
                12,
                154,
                470,
                M);
            line(
                tr(
                    "滚轮调份数，点击数字直接输入。右键反向切换筛选项。",
                    "Scroll over a quantity or type it. Right-click filters to cycle backwards."),
                12,
                179,
                470,
                M);
            line(
                tr("每 600 秒按清单扣料，仓里可以多放。", "The array draws one batch every 600 s. Extra stock stays in place."),
                12,
                204,
                470,
                M);
        } else if (page == SCORE) {
            for (int i = 0; i < 3; i++) {
                int y = 34 + i * 44;
                line(title(i), 14, y, 105, F);
                line(t.result.score[i] + " / 100", 126, y, 80, A);
                line(tr("有效主料 ", "Active inputs ") + t.result.blend[i].effective.length, 225, y, 122, M);
                line(tr("配料品质 ", "Quality ") + t.result.quality[i], 353, y, 130, M);
                GuiDraw.drawRect(14, y + 19, 470, 3, 0xff101f2e);
                GuiDraw.drawRect(14, y + 19, t.result.score[i] * 4.7f, 3, INK[i]);
            }
            line(
                tr("普通减免上限 ", "Normal limit ") + t.result.normalCap
                    + "%      "
                    + tr("次级减免上限 ", "Secondary limit ")
                    + t.result.secondaryCap
                    + "%",
                14,
                173,
                470,
                F);
            line(
                tr("主线带宽 ", "Main bandwidth ") + ResonanceModel.bw(t.result.delivered)
                    + " / "
                    + ResonanceModel.bw(t.result.required),
                14,
                196,
                470,
                t.result.netOK ? OK : BAD);
            button(tr("查看每批用量", "Batch inputs"), 11, 224, 150, 23, false);
        } else if (page == BILL) {
            for (int i = scrollBill; i < Math.min(scrollBill + 20, t.bill.size()); i++) {
                var part = t.bill.get(i);
                int j = i - scrollBill, x = 8 + j / 10 * 244, y = 29 + j % 10 * 22;
                t.icon(part.category, part.source, x, y, 16);
                line(tr(part.name, part.source), x + 22, y + 2, 144, F);
                text(amount(part.amount) + unit(part.category), x + 168, y + 2, 65, A, Alignment.CenterRight);
            }
        } else if (page == EDIT) {
            line(tr("点击添加，拖动替换。", "Click to add or drag to replace."), 12, 39, 304, F);
            line(tr("点击用量输入份数，滚轮微调。", "Enter an amount or scroll to adjust it."), 12, 64, 304, M);
            button(tr("返回仪表", "Instruments"), 10, 213, 147, 24, false);
        }
    }

    void draw(int x, int y) {
        mx = x;
        my = y;
        if (page != 0) details();
        if (t.compact && page != EDIT) return;
        basket();
        shelf();
        if (moved && pressed >= 0) {
            t.icon(t.tab, pressed, x - 8, y - 8, 16);
        } else if (over(left + 7, 170, 148 + extraWidth, 84)) {
            int i = bottom + (y - 170) / 21;
            if (i < feed.size()) inspect(feed.get(i), mode == 2);
        } else if (over(left + 7, 23, 104 + extraWidth, 75) && slide < 0) {
            int i = top + (y - 23) / 25;
            if (i < rows().length) inspect(rows()[i][0], false);
        }
    }

    void blur() {
        if (input >= 0 && input < rows().length && !typed.isEmpty()) changeCount(input, Integer.parseInt(typed), false);
        input = -1;
        typed = "";
    }

    private void changeCount(int slot, int value, boolean preview) {
        int n = Math.max(1, Math.min(value, 99));
        if (rows()[slot][1] == n) return;
        t.preview(d -> d.mix[t.tab][slot][1] = n);
        if (!preview) t.commit();
    }

    private void add(int id, int target) {
        int slot = index(id);
        if (slot < 0) {
            if (target < 0 && rows().length >= 7) {
                t.hint(tr("已选满 7 种，拖到已有行替换。", "Seven selected. Drag onto a row to replace it."));
                return;
            }
            slot = target >= 0 ? target : rows().length;
            t.edit(d -> {
                if (target >= 0) d.mix[t.tab][target][0] = id;
                else {
                    int n = rows().length;
                    d.mix[t.tab] = Arrays.copyOf(d.mix[t.tab], n + 1);
                    d.mix[t.tab][n] = new int[] { id, 1 };
                }
            });
        }
        t.selected[t.tab] = slot;
        top = limit(Math.max(slot - 2, Math.min(top, slot)), rows().length - 3);
    }

    private void remove(int id) {
        if (rows().length == 1) {
            t.hint(tr("至少保留一种。拖入原料可替换。", "Drag another input here to replace the last one."));
            return;
        }
        t.edit(d -> {
            int[][] old = d.mix[t.tab];
            int[][] r = new int[old.length - 1][];
            System.arraycopy(old, 0, r, 0, id);
            System.arraycopy(old, id + 1, r, id, r.length - id);
            d.mix[t.tab] = r;
        });
    }

    private void filter() {
        bottom = 0;
        refresh();
    }

    void click(int x, int y, int button) {
        blur();
        if (page != 0 && (page == EDIT ? x < left : x < 500)) {
            if (y < 26 && x > 420 || page == EDIT && y > 205) page = 0;
            else if (page == PRESETS && y >= 29 && y < 245) {
                t.preset((y - 29) / 27);
                switchTab();
            } else if (page == SCORE && x < 170 && y >= 220) page = BILL;
            return;
        }
        x -= left;
        if (x < 0 || x >= 170 + extraWidth) return;
        if (y >= 23 && y < 98) {
            if (x >= 156 + extraWidth) {
                scrollBar = 1;
                drag(x + left, y);
                return;
            }
            int i = top + (y - 23) / 25;
            if (i >= rows().length) return;
            t.selected[t.tab] = i;
            if (x >= 137 + extraWidth) remove(i);
            else if (x >= 113 + extraWidth) input = i;
            else if (x >= 31 && x < 31 + sliderWidth() && (y - 23) % 25 >= 13) {
                slide = i;
                drag(x + left, y);
            }
        } else if (y >= 101 && y <= 119) {
            mode = x < 86 + extraWidth / 2 ? 1 : 2;
            filter();
        } else if (y >= 126 && y < 145) {
            mode = limit((x - 7) * 3 / (156 + extraWidth), 2);
            filter();
        } else if (y >= 148 && y < 166) {
            int step = button == 1 ? -1 : 1;
            if (mode == 2) t.edit(d -> d.z[t.tab] = 0);
            else if (x < 89 + extraWidth) {
                if (button == 1) search = "";
                input = -2;
            } else if (x < 128 + extraWidth) family = Math.floorMod(family + step, families.size());
            else grade = Math.floorMod(grade + 1 + step, GRADES.length + 1) - 1;
            filter();
        } else if (y >= 170 && y < 254) {
            if (x >= 156 + extraWidth) {
                scrollBar = 2;
                drag(x + left, y);
                return;
            }
            int i = bottom + (y - 170) / 21;
            if (i >= feed.size()) return;
            int id = feed.get(i);
            if (mode == 2) t.edit(d -> d.z[t.tab] = d.z[t.tab] == id ? 0 : id);
            else {
                pressed = id;
                startX = x + left;
                startY = y;
                moved = false;
            }
        }
    }

    void drag(int x, int y) {
        if (slide >= 0 && slide < rows().length) {
            int others = mix().n - rows()[slide][1];
            double f = limit(x - left - 31, sliderWidth() - 1) / (double) sliderWidth();
            changeCount(slide, (int) Math.round(others * f / (1 - f)), true);
        }
        if (pressed >= 0 && Math.abs(x - startX) + Math.abs(y - startY) > 3) moved = true;
        if (scrollBar == 1) top = limit((y - 23) * (rows().length - 3) / 67, rows().length - 3);
        if (scrollBar == 2) bottom = limit((y - 175) * (feed.size() - 4) / 72, feed.size() - 4);
    }

    void release(int x, int y) {
        if (pressed >= 0) {
            if (!moved) add(pressed, -1);
            else if (x >= left && x < left + 170 + extraWidth && y >= 23 && y < 98) {
                int slot = top + (y - 23) / 25;
                add(pressed, slot < rows().length ? slot : -1);
            }
        }
        if (slide >= 0) t.commit();
        slide = pressed = -1;
        scrollBar = 0;
        moved = false;
    }

    void scroll(int x, int y, int direction) {
        blur();
        if (page == BILL && x < 500) scrollBill = limit(scrollBill - direction, t.bill.size() - 20);
        if (x < left) return;
        if (y >= 23 && y < 98) {
            int i = top + (y - 23) / 25;
            if (x >= left + 111 + extraWidth && x < left + 137 + extraWidth && i < rows().length)
                changeCount(i, rows()[i][1] + direction, false);
            else top = limit(top - direction, rows().length - 3);
        } else if (y >= 168) bottom = limit(bottom - direction, feed.size() - 4);
    }

    boolean key(char c, int code) {
        if (input == -1) {
            if (code == Keyboard.KEY_ESCAPE && page != 0) {
                page = 0;
                return true;
            }
            return false;
        }
        if (code == Keyboard.KEY_ESCAPE) {
            input = -1;
            return true;
        }
        if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
            blur();
            return true;
        }
        if (input == -2) {
            if (code == Keyboard.KEY_BACK && !search.isEmpty()) search = search.substring(0, search.length() - 1);
            else if (GuiScreen.isCtrlKeyDown() && code == Keyboard.KEY_V) {
                String copy = GuiScreen.getClipboardString();
                if (copy != null) search = copy.substring(0, Math.min(30, copy.length()));
            } else if (c >= 32 && c != 127 && search.length() < 30) search += c;
            filter();
        } else if (code == Keyboard.KEY_BACK && !typed.isEmpty()) typed = typed.substring(0, typed.length() - 1);
        else if (c >= '0' && c <= '9' && typed.length() < 2) typed += c;
        return true;
    }
}
