// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

import net.minecraft.client.Minecraft;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.miaokatze.miaoui.skin.UiSkin;
import com.miaokatze.miaoui.template.MiaoTemplates;
import com.miaokatze.miaoui.widget.MiaoButton;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoCard;
import com.miaokatze.miaoui.widget.MiaoNavigation.MiaoFolderTabs;
import com.miaokatze.miaoui.widget.MiaoNavigation.MiaoScrollList;
import com.miaokatze.miaoui.widget.MiaoNavigation.MiaoTextField;

import codegt.mui2.v7.modules.ConsequenceTelemetryBar;
import codegt.mui2.v7.modules.InspectorPropertyGrid;
import codegt.mui2.v7.modules.StatusFooterDock;

/** Profile list contract prepared from the vanilla screen's action and selection groups. */
final class MonitorProfilesList {

    public interface Binding {

        int rowCount();

        String rowLabel(int index);

        String title();

        String details();

        String status();

        StatusFooterDock.DockTone statusTone();

        String hint();

        String notice(int line);

        String profileName();

        String sources();

        String readers();

        String savedInterval();

        String savedFlag(boolean offline);

        String readerPreview();

        boolean canCycleReader();

        void cycleReader();

        String help(String key);

        String rowHint(int row);

        String interval();

        void interval(String value);

        String reader();

        void reader(String value);

        int selected();

        void select(int row);

        String label(String name);

        boolean allowed(String action);

        void send(String action);
    }

    private final UiSkin.Context skin;
    private final Binding binding;
    private final Function<String, String> text;

    MonitorProfilesList(ModularPanel panel, UiSkin.Context skin, Function<String, String> text, Binding binding,
        int viewportWidth, int viewportHeight) {
        this.skin = skin;
        this.binding = binding;
        this.text = text;
        boolean wide = viewportWidth >= 520 && viewportHeight >= 290;
        int width = viewportWidth, height = viewportHeight;
        int inset = wide ? 12 : 6;
        int gutter = wide ? 10 : 0;
        int left = wide ? (width - 2 * inset - gutter) * 43 / 100 : width - 2 * inset;
        int right = wide ? width - 2 * inset - gutter - left : left;
        MiaoCard card = new MiaoCard(skin).title(binding::title)
            .name("profiles.title")
            .size(width, height);
        panel.child(card);
        int listY = wide ? 26 : 20;
        int visibleRows = Math.max(2, Math.min(5, (height - 286) / 19));
        int listHeight = wide ? 4 + 19 * Math.max(2, Math.min(visibleRows, binding.rowCount())) : 42;
        MiaoScrollList list = new MiaoScrollList(skin);
        list.name("profiles.rows")
            .pos(inset, listY)
            .size(left, listHeight);
        for (int i = 0; i < 5; i++) {
            int row = i;
            list.child(
                new MiaoButton(skin).name("profiles.row." + i)
                    .variant(MiaoButton.Variant.ROW)
                    .setEnabledIf(w -> row < binding.rowCount())
                    .label(() -> row < binding.rowCount() ? binding.rowLabel(row) : "")
                    .tooltipBuilder(t -> { if (row < binding.rowCount()) t.addLine(binding.rowHint(row)); })
                    .tooltipAutoUpdate(true)
                    .selectedIf(() -> binding.selected() == row)
                    .action(() -> binding.select(row))
                    .pos(3, 2 + row * 19)
                    .size(left - 12, 18));
        }
        card.child(list);
        int y = listY + listHeight + 2;
        int nav = 20, actionSpace = left - 2 * nav - 6;
        int refreshWidth = Math.max(42, actionSpace / 3);
        card.child(
            stateAction("refresh").pos(inset, y)
                .size(refreshWidth, 17));
        card.child(
            action("import").pos(inset + refreshWidth + 2, y)
                .size(actionSpace - refreshWidth, 17));
        card.child(
            button("prev", "‹", () -> binding.allowed("prev")).pos(inset + left - nav * 2 - 2, y)
                .size(nav, 17));
        card.child(
            button("next", "›", () -> binding.allowed("next")).pos(inset + left - nav, y)
                .size(nav, 17));
        int x = wide ? inset + left + gutter : inset, detailY = wide ? listY : y + 20;
        card.child(
            IKey.dynamic(
                () -> wide ? Minecraft.getMinecraft().fontRenderer.trimStringToWidth(binding.profileName(), right - 74)
                    : binding.details())
                .asWidget()
                .name("profiles.details")
                .alignment(Alignment.CenterLeft)
                .tooltipBuilder(t -> t.addLine(binding.profileName()))
                .tooltipAutoUpdate(true)
                .pos(x, detailY)
                .size(right - 70, 15));
        card.child(
            action("rename").pos(x + right - 66, detailY)
                .size(66, 15));
        final int[] tab = { 0 };
        int formY = detailY + 38;
        ParentWidget<?> access = new ParentWidget<>().pos(x, formY)
            .size(right, 67)
            .setEnabledIf(w -> wide || tab[0] == 0);
        MiaoTextField reader = input("reader", text.apply("uuid"), binding.reader(), 36);
        reader.value(new StringValue.Dynamic(binding::reader, binding::reader));
        reader.tooltipBuilder(t -> t.addLine(binding.help("readerHint")));
        access.child(
            reader.pos(0, 0)
                .size(right, 18));
        int halfAction = (right - 2) / 2;
        access.child(
            action("share").pos(0, 21)
                .size(halfAction, 18));
        access.child(
            action("revoke").pos(halfAction + 2, 21)
                .size(right - halfAction - 2, 18));
        access.child(action("recover").tooltipBuilder(t -> {
            t.addLine(binding.help("recoverNativePairing"));
            t.addLine(binding.help("recoverNativeBinding"));
            t.addLine(binding.help("recoverCharging"));
        })
            .pos(0, 42)
            .size(right, 18));
        card.child(access);
        int samplingY = wide ? formY + 89 : formY;
        ParentWidget<?> sampling = new ParentWidget<>().pos(x, samplingY)
            .size(right, 67)
            .setEnabledIf(w -> wide || tab[0] == 1);
        sampling.child(
            MiaoTemplates.labeledText(skin, text.apply("ticks"), 0, 3, right - 84)
                .name("profiles.interval-label"));
        MiaoTextField interval = input("interval", "", binding.interval(), 5);
        interval.value(new StringValue.Dynamic(binding::interval, binding::interval));
        sampling.child(
            interval.pos(right - 80, 0)
                .size(80, 18));
        sampling.child(
            stateAction("offline").pos(0, 21)
                .size(right, 18));
        sampling.child(
            stateAction("web").pos(0, 42)
                .size(right, 18));
        card.child(sampling);
        if (wide) {
            card.child(
                fieldHeading("access", "accessTab", reader).pos(x, detailY + 18)
                    .size(right, 17));
            card.child(
                fieldHeading("sampling", "samplingTab", interval).pos(x, samplingY - 20)
                    .size(right, 17));
            card.child(
                new InspectorPropertyGrid(skin, "profiles.summary").title(() -> text.apply("savedSettings"))
                    .addRow(() -> text.apply("sources"), binding::sources)
                    .addRow(() -> text.apply("readers"), binding::readers)
                    .addRow(() -> text.apply("ticks"), binding::savedInterval)
                    .addRow(() -> text.apply("offlineLabel"), () -> binding.savedFlag(true))
                    .addRow(() -> text.apply("webLabel"), () -> binding.savedFlag(false))
                    .pos(inset, y + 24)
                    .size(left, 106));
            MiaoCard readers = new MiaoCard(skin).title(text.apply("currentReaders"))
                .name("profiles.readers")
                .pos(inset, y + 135)
                .size(left, 55);
            readers.child(
                IKey.dynamic(binding::readerPreview)
                    .asWidget()
                    .alignment(Alignment.CenterLeft)
                    .tooltipBuilder(t -> t.addLine(binding.readerPreview()))
                    .tooltipAutoUpdate(true)
                    .pos(7, 16)
                    .size(left - 14, 16));
            readers.child(
                new MiaoButton(skin).name("profiles.next-reader")
                    .label(text.apply("nextReader"))
                    .availableIf(binding::canCycleReader)
                    .action(binding::cycleReader)
                    .pos(6, 33)
                    .size(left - 12, 17));
            if (y + 190 <= height - 62) card.child(readers);
            int helpY = samplingY + 65;
            MiaoCard pairing = new MiaoCard(skin).title(text.apply("quantumPairing"))
                .name("profiles.pairing")
                .pos(x, helpY)
                .size(right, 65);
            pairing.child(
                IKey.dynamic(() -> binding.help("recoverNativePairing"))
                    .asWidget()
                    .alignment(Alignment.CenterLeft)
                    .pos(7, 16)
                    .size(right - 14, 22));
            pairing.child(
                IKey.dynamic(() -> binding.help("recoverNativeBinding"))
                    .asWidget()
                    .alignment(Alignment.CenterLeft)
                    .pos(7, 38)
                    .size(right - 14, 23));
            if (helpY + 65 <= height - 63) card.child(pairing);
        } else {
            card.child(
                new MiaoFolderTabs(skin, () -> tab[0], index -> tab[0] = index)
                    .addTab("profiles.access", text.apply("accessTab"), null)
                    .addTab("profiles.sampling", text.apply("samplingTab"), null)
                    .pos(x, detailY + 18)
                    .size(right, 17));
        }
        int noticeY = height - (wide ? 38 : 36);
        card.child(
            new StatusFooterDock(skin, "profiles.revoke-hint").message(binding::status)
                .tone(binding::statusTone)
                .setEnabledIf(
                    w -> !binding.status()
                        .isEmpty())
                .tooltipBuilder(t -> t.addLine(binding.status()))
                .tooltipAutoUpdate(true)
                .pos(inset, noticeY - 23)
                .size(width - 2 * inset, 20));
        card.child(
            new ConsequenceTelemetryBar(skin, "profiles.recover-hint").primaryTag(() -> binding.notice(0))
                .consequence(() -> binding.notice(1))
                .detailTooltip(binding::hint)
                .pos(inset, noticeY)
                .size(width - 2 * inset, 30));
    }

    private MiaoButton fieldHeading(String name, String label, MiaoTextField input) {
        return new MiaoButton(skin).name("profiles." + name)
            .variant(MiaoButton.Variant.ROW)
            .label(text.apply(label))
            .selectedIf(input::isFocused)
            .action(
                () -> input.getContext()
                    .focus(input));
    }

    private MiaoTextField input(String name, String hint, String value, int max) {
        MiaoTextField input = new MiaoTextField(skin, value, hint, null);
        input.setMaxLength(max)
            .name("profiles." + name);
        return input;
    }

    private MiaoButton action(String name) {
        return button(name, text.apply(name), () -> binding.allowed(name));
    }

    private MiaoButton stateAction(String name) {
        return button(name, "", () -> binding.allowed(name)).label(() -> binding.label(name));
    }

    private MiaoButton button(String name, String caption, BooleanSupplier allowed) {
        return new MiaoButton(skin).name("profiles." + name)
            .label(caption)
            .availableIf(allowed)
            .onMouseTapped(button -> {
                if (button != 0 || !allowed.getAsBoolean()) return false;
                binding.send(name);
                return true;
            });
    }
}
