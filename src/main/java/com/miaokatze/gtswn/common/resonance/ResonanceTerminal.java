// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.resonance;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.cleanroommc.modularui.api.UpOrDown;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.drawable.FluidDrawable;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.util.LinkLossRates;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;
import com.miaokatze.miaoui.core.UiBehaviors;
import com.miaokatze.miaoui.skin.UiSkin;
import com.miaokatze.miaoui.widget.MiaoButton;
import com.miaokatze.miaoui.widget.MiaoControls;
import com.miaokatze.miaoui.widget.MiaoDisplay;

import codegt.mui2.v7.modules.StatusFooterDock;
import codegt.mui2.v7.modules.V7ModuleSkinAssets;
import codegt.mui2.v7.modules.VfdSegmentDisplay;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
final class ResonanceTerminal {

    final UiSkin.Context s = GtswnV9.SKIN;
    final V7ModuleSkinAssets.Tokens colors = V7ModuleSkinAssets.tokens(s);
    final boolean zh = Minecraft.getMinecraft().gameSettings.language.startsWith("zh");
    boolean compact;
    private final ParentWidget<?> body = new ParentWidget<>();
    private int extra, spareHeight;
    private float zoom;
    final ModularPanel panel;
    final int[] selected = new int[3];
    private final PanelSyncManager sync;
    private final StringSyncValue shortage;
    private final IntSyncValue status;
    private final Map<String, IDrawable> icons = new HashMap<>();
    private final Map<String, String> names = new HashMap<>();
    private final Deque<String> undo = new ArrayDeque<>();
    private final Deque<String> inFlight = new ArrayDeque<>();
    private final String[][] percentages = new String[2][4];
    final int[] totals = new int[3];
    private final ResonanceInstruments instruments;
    private final ResonanceTray tray;
    private String initial, applied, guidance = "";
    private long hintUntil;
    int tab;
    ResonancePlan plan;
    ResonanceResult result;
    ModularGuiContext ctx;
    WidgetThemeEntry<?> theme;
    List<ResonanceModel.Requirement> bill;

    ResonanceTerminal(PanelSyncManager sync, StringSyncValue value, StringSyncValue shortage, IntSyncValue status) {
        this.sync = sync;
        this.shortage = shortage;
        this.status = status;
        Minecraft mc = Minecraft.getMinecraft();
        compact = mc.displayWidth < mc.displayHeight * 1.4;
        panel = GtswnV9.style(new ModularPanel(ResonanceGui.PANEL) {

            @Override
            public void beforeResize(boolean onOpen) {
                super.beforeResize(onOpen);
                layoutTerminal(getParentArea().w(), getParentArea().h());
            }
        }.sizeRel(1f)
            .pos(0, 0));
        body.pos(0, 0)
            .transform((widget, stack) -> stack.scale(zoom, zoom));
        instruments = new ResonanceInstruments(this);
        tray = new ResonanceTray(this);
        load(value.getStringValue());
        value.setChangeListener(() -> {
            String v = value.getStringValue();
            if (inFlight.contains(v)) {
                while (!inFlight.isEmpty() && !inFlight.remove()
                    .equals(v)) {}
                if (inFlight.isEmpty() && !v.equals(applied)) load(v);
            } else if (!v.equals(applied)) {
                inFlight.clear();
                undo.clear();
                initial = null;
                load(v);
            }
        });
    }

    String tr(String cn, String en) {
        return zh ? cn : en;
    }

    private void load(String value) {
        ResonancePlan incoming = ResonancePlan.decode(value);
        plan = incoming == null ? ResonancePlan.preset(0) : incoming;
        applied = plan.encode();
        if (initial == null) initial = applied;
        refresh();
    }

    private void refresh() {
        result = ResonanceModel.calc(plan);
        bill = ResonanceModel.requirements(plan);
        Arrays.fill(totals, 0);
        for (ResonanceModel.Requirement part : bill) totals[part.category] += part.amount;
        for (int i = 0; i < 3; i++) selected[i] = Math.max(0, Math.min(selected[i], plan.mix[i].length - 1));
        LinkLossRates rates = GTSimpleWirelessNetwork.proxy.displayedLinkLossRates();
        if (rates == null) rates = LinkLossRates.configured();
        float[] base = { rates.uplink, rates.downlink, rates.secondaryUplink, rates.secondaryDownlink };
        for (int i = 0; i < 4; i++) {
            BigDecimal n = new BigDecimal(Float.toString(base[i]));
            percentages[0][i] = n.movePointRight(2)
                .stripTrailingZeros()
                .toPlainString() + "%";
            percentages[1][i] = n.multiply(BigDecimal.valueOf(100 - reduction(i / 2)))
                .stripTrailingZeros()
                .toPlainString() + "%";
        }
        tray.refresh();
    }

    int reduction(int row) {
        return result.canStart ? (row == 0 ? result.R : result.S) : 0;
    }

    void preview(Consumer<ResonancePlan> change) {
        ResonancePlan candidate = plan.copy();
        change.accept(candidate);
        if (!candidate.valid()) return;
        plan = candidate;
        refresh();
    }

    void edit(Consumer<ResonancePlan> change) {
        preview(change);
        commit();
    }

    void commit() {
        String next = plan.encode();
        if (applied.equals(next)) return;
        if (undo.size() == 64) undo.removeLast();
        undo.push(applied);
        send(next);
    }

    private void send(String value) {
        applied = value;
        if (inFlight.size() == 64) inFlight.remove();
        inFlight.add(value);
        sync.callSyncedAction(ResonanceGui.APPLY, b -> b.writeBytes(value.getBytes(StandardCharsets.US_ASCII)));
    }

    void preset(int index) {
        Arrays.fill(selected, 0);
        plan = ResonancePlan.preset(index);
        refresh();
        commit();
    }

    void hint(String message) {
        guidance = message;
        hintUntil = System.currentTimeMillis() + 3500;
    }

    String name(int column, int id) {
        return name(column, ResonanceModel.materials[column][id]);
    }

    String name(int column, ResonanceModel.Trait part) {
        if (zh) return part.name;
        if (part.source.isEmpty()) return "None";
        return names.computeIfAbsent(part.source, key -> {
            if (column == 0) {
                FluidStack fluid = FluidRegistry.getFluidStack(key, 1);
                if (fluid != null) return fluid.getLocalizedName();
            } else {
                ItemStack stack = ResonanceInputs.stack(key);
                if (stack != null) return stack.getDisplayName();
            }
            return key;
        });
    }

    void icon(int column, int id, int x, int y, int size) {
        icon(column, ResonanceModel.materials[column][id].source, x, y, size);
    }

    void icon(int column, String source, int x, int y, int size) {
        if (source.isEmpty()) return;
        IDrawable icon = icons.computeIfAbsent(
            source,
            key -> column == 0 ? new FluidDrawable(FluidRegistry.getFluidStack(key, 1))
                : new ItemDrawable(ResonanceInputs.stack(key)));
        icon.draw(ctx, x, y, size, size, theme.getTheme());
    }

    private MiaoButton button(String label, int x, int y, int w, int h, Runnable action) {
        MiaoButton button = new MiaoButton(s).label(label)
            .action(action)
            .name("b" + x + "_" + y)
            .pos(x, y)
            .size(w, h);
        body.child(button);
        return button;
    }

    private void text(Supplier<String> txt, int x, int y, int w, int color) {
        body.child(
            new ParentWidget<>().pos(x, y)
                .size(w, 13)
                .background(
                    (context, l, t, width, h, skin) -> UiBehaviors
                        .drawFittedSingleLine(txt.get(), l, t, width, h, color, false, Alignment.CenterLeft)));
    }

    private void ledger(int x, int y, int row) {
        boolean main = row == 0;
        int accent = main ? colors.seriesPrimary : colors.seriesSecondary;
        body.child(
            new VfdSegmentDisplay(s, "relief" + row).value(() -> Integer.toString(reduction(row)))
                .unit(() -> "%")
                .caption(() -> main ? tr("普通损耗减免", "Normal relief") : tr("次级损耗减免", "Secondary relief"))
                .phosphorColor(() -> accent)
                .pos(x, y)
                .size(108, 50));
        int left = x + 111;
        int stretch = compact ? 0 : (extra + row) / 2;
        body.child(
            new MiaoDisplay.MiaoCard(s).pos(left, y)
                .size(224 + stretch, 50));
        String[] headings = { tr("方向", "Link"), tr("固定值", "Base"), tr("降低比例", "Relief"), tr("降低后", "Net") };
        int[] pos = { 7, 50 + stretch / 4, 103 + stretch / 2, 161 + stretch * 3 / 4 };
        for (int i = 0; i < 4; i++) {
            String label = headings[i];
            text(() -> label, left + pos[i], y + 3, i == 3 ? 57 : 44, colors.textMuted);
        }
        for (int i = 0; i < 2; i++) {
            int top = y + 17 + i * 14;
            int index = row * 2 + i;
            String direction = i == 0 ? tr("上行", "Up") : tr("下行", "Down");
            text(() -> direction, left + 7, top, 40, colors.textPrimary);
            text(() -> percentages[0][index], left + pos[1], top, 47, colors.textPrimary);
            text(() -> reduction(row) + "%", left + pos[2], top, 48, accent);
            text(() -> percentages[1][index], left + pos[3], top, 57, 0xff7adbb8);
        }
    }

    private String coach() {
        if (System.currentTimeMillis() < hintUntil) return guidance;
        if (!result.canStart) return tr(
            result.blockReason,
            result.netOK ? "Use two ingredients at 15% or more in each mix." : "Check route capacity and chip shares.");
        if (status.getIntValue() == -2)
            return tr("结构未成形，检查外壳、输入仓和输入总线。", "Check the casings, fluid hatches and input buses.");
        if (status.getIntValue() == -1) return tr("已停机，用软锤启用阵列。", "Use a soft mallet to enable the array.");
        if (status.getIntValue() > 0) return tr("本批剩余 ", "Remaining ") + status.getIntValue()
            + tr(" 秒，改动从下一批生效。", " s. Changes apply to the next batch.");
        for (ResonanceModel.Requirement part : bill) {
            if (part.source.equals(shortage.getStringValue()))
                return tr("缺少" + part.name + "，每批需要 ", "Needs " + part.source + " × ") + part.amount
                    + tray.unit(part.category);
        }
        String suggestion = instruments.suggestion();
        if (!suggestion.isEmpty()) return suggestion;
        return tr("等待投料。点击判分查看目标和每批用量。", "Waiting for inputs. Open Score for quantities and goals.");
    }

    private void top() {
        int d = compact ? 18 : 20, end = (compact ? 320 : 437) + extra, start = (compact ? 346 : 465) + extra,
            w = compact ? 51 : 70;
        body.child(
            new MiaoDisplay.MiaoCard(s).pos(7, 7)
                .size(end - 7, d));
        text(() -> tr("无线驻波补偿阵列", "Wave Compensator"), 13, compact ? 9 : 10, 135, colors.accentBright);
        body.child(
            new ParentWidget<>().pos(end - 111, 7)
                .size(104, d)
                .background(
                    (context, l, y, width, h, skin) -> UiBehaviors.drawFittedSingleLine(
                        "0 EU/t · 600 s",
                        l,
                        y,
                        width,
                        h,
                        colors.textMuted,
                        false,
                        Alignment.CenterRight)));
        button("?", end + 4, 7, d, d, () -> tray.toggle(ResonanceTray.HELP));
        button(tr("预设", "Presets"), start, 7, w, d, () -> tray.toggle(ResonanceTray.PRESETS));
        button(tr("撤销", "Undo"), start + w + 4, 7, w, d, () -> {
            if (!undo.isEmpty()) {
                load(undo.pop());
                send(applied);
            }
        }).availableIf(() -> !undo.isEmpty());
        button(tr("还原", "Reset"), start + 2 * (w + 4), 7, w, d, () -> {
            plan = ResonancePlan.decode(initial);
            refresh();
            commit();
        });
        ledger(7, (compact ? 28 : 31) + spareHeight / 4, 0);
        ledger(compact ? 7 : 348 + extra / 2, (compact ? 81 : 31) + spareHeight / 4, 1);
    }

    ModularPanel build() {
        panel.child(body);
        return panel;
    }

    // The panel covers the viewport. Only its content is scaled, with the same matrix for input and drawing.
    private void layoutTerminal(int width, int height) {
        if (width < 1 || height < 1) return;
        boolean narrow = width < height * 1.4;
        int baseWidth = narrow ? 514 : 690, baseHeight = narrow ? 450 : 410;
        zoom = Math.min((float) width / baseWidth, (float) height / baseHeight);
        int dx = Math.max(0, Math.round(width / zoom) - baseWidth);
        int dy = Math.max(0, Math.round(height / zoom) - baseHeight);
        if (!body.getChildren()
            .isEmpty() && compact == narrow && dx == extra && dy == spareHeight) return;
        body.removeAll();
        compact = narrow;
        extra = dx;
        spareHeight = dy;
        body.size(baseWidth + dx, baseHeight + dy);
        tray.resize(compact ? 0 : dx);
        top();
        if (compact) {
            body.child(
                new MiaoDisplay.MiaoCard(s).title(tr("每批用量", "Per batch"))
                    .icon("layers")
                    .pos(346, 28 + dy / 4)
                    .size(161 + dx, 103));
            for (int i = 0; i < 3; i++) {
                int k = i;
                text(() -> tray.title(k), 355, 52 + dy / 4 + 16 * i, 60, colors.textMuted);
                text(() -> totals[k] + tray.unit(k), 411 + dx / 2, 52 + dy / 4 + 16 * i, 86, 0xff7adbb8);
            }
            button(tr("编辑配比", "Edit mix"), 352, 106 + dy / 4, 149 + dx, 18, () -> tray.toggle(ResonanceTray.EDIT))
                .icon("edit");
        }
        String[] labels = compact ? new String[] { tr("函数拟合", "Curve fit"), tr("相位控制", "Phase"), tr("网络控制", "Network") }
            : new String[] { tr("函数拟合  ·  流体", "Curve fit  /  Fluids"), tr("相位控制  ·  金属箔", "Phase  /  Foils"),
                tr("网络控制  ·  芯片", "Network  /  Chips") };
        String[] icons = { "lab", "magnet", "grid" };
        MiaoControls.MiaoSegmentedControl pages = new MiaoControls.MiaoSegmentedControl(s, () -> tab, i -> {
            tray.blur();
            tab = i;
            tray.switchTab();
        });
        for (int i = 0; i < 3; i++) {
            int k = i;
            pages.dynamicOption(
                "page" + i,
                () -> labels[k] + (compact ? "   " : "    ") + result.score[k] + (compact ? "/100" : " / 100"),
                icons[i]);
        }
        body.child(
            pages.pos(7, (compact ? 135 : 85) + dy / 2)
                .size((compact ? 500 : 676) + dx, compact ? 22 : 23));
        int y = (compact ? 425 : 378) + dy, h = compact ? 20 : 24;
        body.child(
            new StatusFooterDock(s, "feedback")
                .tone(
                    () -> !result.canStart ? StatusFooterDock.DockTone.ERROR
                        : status.getIntValue() > 0 ? StatusFooterDock.DockTone.READY : StatusFooterDock.DockTone.DIRTY)
                .message(this::coach)
                .pos(7, y)
                .size((compact ? 393 : 614) + dx, h));
        if (compact) button(tr("用料", "Items"), 403 + dx, y, 47, h, () -> tray.toggle(ResonanceTray.BILL));
        MiaoButton score = button(
            tr("判分", "Score"),
            (compact ? 453 : 624) + dx,
            y,
            compact ? 54 : 59,
            h,
            () -> tray.toggle(ResonanceTray.SCORE));
        if (!compact) score.icon("info");
        body.child(
            new Workspace().name("controls")
                .pos(7 + (compact ? dx / 2 : 0), (compact ? 162 : 113) + dy * 2 / 3)
                .size(compact ? 500 : 676 + dx, 260));
    }

    private final class Workspace extends Widget<Workspace> implements Interactable {

        private boolean trayDrag;

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> widgetTheme) {
            ctx = context;
            theme = widgetTheme;
            int x = context.getMouseX(), y = context.getMouseY();
            if (!tray.coversInstrument()) instruments.draw(x, y);
            tray.draw(x, y);
        }

        @Override
        public Result onMousePressed(int button) {
            int x = getContext().getMouseX(), y = getContext().getMouseY();
            trayDrag = tray.coversInstrument() || x >= 500;
            if (trayDrag) tray.click(x, y, button);
            else {
                tray.blur();
                instruments.click(x, y, button);
            }
            return Result.SUCCESS;
        }

        @Override
        public void onMouseDrag(int button, long elapsed) {
            int x = getContext().getMouseX(), y = getContext().getMouseY();
            if (trayDrag) tray.drag(x, y);
            else instruments.drag(x, y);
        }

        @Override
        public boolean onMouseRelease(int button) {
            int x = getContext().getMouseX(), y = getContext().getMouseY();
            if (trayDrag) tray.release(x, y);
            else instruments.release(x, y);
            return true;
        }

        @Override
        public boolean onMouseScroll(UpOrDown direction, int amount) {
            int x = getContext().getMouseX(), y = getContext().getMouseY();
            if (tray.coversInstrument() || x >= 500) tray.scroll(x, y, direction.modifier);
            else instruments.scroll(x, y, direction.modifier);
            return true;
        }

        @Override
        public Result onKeyPressed(char key, int code) {
            if (tray.key(key, code)) return Result.SUCCESS;
            return !tray.coversInstrument() && instruments.key(code) ? Result.SUCCESS : Result.IGNORE;
        }
    }
}
