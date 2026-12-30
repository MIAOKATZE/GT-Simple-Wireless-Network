// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

import java.util.UUID;

import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.widgets.Dialog;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.miaokatze.gtswn.client.DeviceTerminalClientCache;
import com.miaokatze.gtswn.client.DeviceTerminalNames;
import com.miaokatze.gtswn.common.device.DeviceTerminalNameRules;
import com.miaokatze.gtswn.common.device.DeviceTerminalTagRules;
import com.miaokatze.gtswn.common.gui.GtswnMuiTheme;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.network.GTSWNPacketHandler;
import com.miaokatze.gtswn.network.PacketDeviceTerminalVisualAction;
import com.miaokatze.gtswn.network.PacketSyncDeviceTerminalData.Entry;
import com.miaokatze.miaoui.widget.MiaoButton;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoCard;

import codegt.mui2.v7.modules.StatusFooterDock.DockTone;
import codegt.mui2.v7.modules.V8ControlSurfaces;

/** A native modal panel; focus, clipboard, key repeat and input routing belong to MUI2. */
final class GuiDeviceNameEditor {

    private static final int WIDTH = 340;
    private static final int HEIGHT = 196;
    private static final int[] COLORS = { 0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00,
        0xAAAAAA, 0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF };
    private final GuiDeviceInfoTerminal host;
    private final IPanelHandler handler;
    private UUID terminal;
    private Entry entry;
    private long authorizationEpoch;
    private String defaultPlainName = "";
    private TextFieldWidget name;
    private TextFieldWidget tags;
    private int color;
    private boolean bold;

    GuiDeviceNameEditor(GuiDeviceInfoTerminal host) {
        this.host = host;
        handler = IPanelHandler.simple(host.getMainPanel(), (parent, player) -> buildPanel(), true);
    }

    void open(UUID terminal, Entry entry) {
        this.terminal = terminal;
        this.entry = entry;
        this.authorizationEpoch = DeviceTerminalClientCache.authorizationEpoch(terminal);
        color = entry.nameColor;
        bold = entry.nameBold;
        defaultPlainName = EnumChatFormatting.getTextWithoutFormattingCodes(DeviceTerminalNames.defaultName(entry));
        handler.openPanel();
        String draft = DeviceTerminalNames.hasOverride(entry) ? entry.displayName : "";
        name.value(new StringValue(draft));
        name.setText(draft);
        tags.value(new StringValue(entry.tags));
        tags.setText(entry.tags);
        name.getContext()
            .focus(name);
    }

    void close() {
        clearSelection();
        handler.closePanel();
    }

    private void clearSelection() {
        entry = null;
        terminal = null;
        defaultPlainName = "";
        if (name != null) name.setText("");
        if (tags != null) tags.setText("");
    }

    void validateSelection() {
        if (entry != null && !host.entryCurrent(terminal, entry, authorizationEpoch)) close();
    }

    private ModularPanel buildPanel() {
        ModularPanel panel = GtswnMuiTheme.fit(GtswnV9.style(new Dialog<>("device_name_editor").size(WIDTH, HEIGHT)));
        panel.onCloseAction(this::clearSelection);
        MiaoCard card = GtswnV9.card("device.rename.title", () -> tr("title"), WIDTH, HEIGHT);
        panel.child(card);
        card.child(
            GtswnV9.label("device.rename.preview", this::preview, 12, 77, WIDTH - 24, 18)
                .background(GtswnV9.LIST_PANEL));
        name = new TextFieldWidget() {

            @Override
            public Result onKeyPressed(char character, int keyCode) {
                if (isFocused() && keyCode == Keyboard.KEY_ESCAPE) {
                    close();
                    return Result.SUCCESS;
                }
                if (isFocused() && (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER)) {
                    save(false);
                    return Result.SUCCESS;
                }
                return super.onKeyPressed(character, keyCode);
            }
        }.name("device.rename.name")
            .pos(12, 30)
            .size(208, 18)
            .value(new StringValue(""))
            .setMaxLength(DeviceTerminalNameRules.MAX_NAME_LENGTH)
            .autoUpdateOnChange(true)
            .setFocusOnGuiOpen(true);
        card.child(V8ControlSurfaces.skinInput(GtswnV9.SKIN, name));
        for (int i = 0; i < COLORS.length; i++) {
            final int selected = i;
            card.child(
                DeviceTerminalUi.button("device.rename.color." + i, "", 14 + i * 19, 56, 16, 16, () -> color = selected)
                    .background(
                        (context, x, y, w, h,
                            theme) -> (color == selected ? DeviceTerminalUi.SELECTED : DeviceTerminalUi.NORMAL)
                                .draw(context, x, y, w, h, theme))
                    .hoverBackground(
                        (context, x, y, w, h,
                            theme) -> (color == selected ? DeviceTerminalUi.SELECTED_HOVER : DeviceTerminalUi.HOVER)
                                .draw(context, x, y, w, h, theme))
                    .overlay(
                        (context, x, y, w, h, theme) -> GuiDraw
                            .drawRect(x + 4, y + 4, w - 8, h - 8, 0xFF000000 | COLORS[selected]))
                    .tooltip(tooltip -> tooltip.addLine(tr("color.hint"))));
        }
        card.child(
            GtswnV9.button("device.rename.bold", () -> tr(bold ? "style.bold" : "style.normal"), () -> bold = !bold)
                .selectedIf(() -> bold)
                .pos(227, 30)
                .size(101, 18)
                .tooltip(tooltip -> tooltip.addLine(tr("style.hint"))));
        card.child(
            GtswnV9.label(
                "device.rename.tags.label",
                () -> StatCollector.translateToLocal("gtswn.device.tags.input"),
                12,
                100,
                WIDTH - 24,
                14));
        tags = GtswnMuiWidgets
            .textField("device.rename.tags", "", 12, 116, WIDTH - 24, 18, DeviceTerminalTagRules.MAX_INPUT_LENGTH)
            .hintText(StatCollector.translateToLocal("gtswn.device.tags.input_placeholder"))
            .tooltip(t -> t.addLine(com.cleanroommc.modularui.api.drawable.IKey.lang("gtswn.device.tags.input_hint")));
        card.child(tags);
        card.child(
            GtswnV9.status("device.rename.status", () -> tr(hasInvalidDraft() ? "invalid" : "hint"))
                .tone(() -> hasInvalidDraft() ? DockTone.ERROR : DockTone.READY)
                .pos(12, 140)
                .size(WIDTH - 24, 18));
        card.child(
            action("save", () -> save(false)).variant(MiaoButton.Variant.PRIMARY)
                .pos(12, 168)
                .size(98, 20));
        card.child(
            action("reset", () -> save(true)).pos(121, 168)
                .size(98, 20));
        card.child(
            action("cancel", this::close).pos(230, 168)
                .size(98, 20));
        return panel;
    }

    private MiaoButton action(String key, Runnable handler) {
        return new MiaoButton(GtswnV9.SKIN).name("device.rename." + key)
            .label(() -> tr(key))
            .onMouseTapped(button -> {
                if (button != 0) return false;
                handler.run();
                return true;
            });
    }

    private String preview() {
        if (!host.entryCurrent(terminal, entry, authorizationEpoch)) return "";
        String value = DeviceTerminalNameRules.normalize(name.getText());
        if (value == null) return tr("invalid");
        return value.isEmpty() ? defaultPlainName : DeviceTerminalNames.styledName(value, color, bold);
    }

    private boolean hasInvalidDraft() {
        return DeviceTerminalNameRules.normalize(name.getText()) == null
            || DeviceTerminalTagRules.normalize(tags.getText()) == null;
    }

    private void save(boolean reset) {
        // Network receipts can replace authority between the last GUI tick and this input callback.
        if (!handler.isPanelOpen() || !host.entryCurrent(terminal, entry, authorizationEpoch)) {
            close();
            return;
        }
        String plain = reset ? "" : DeviceTerminalNameRules.normalize(name.getText());
        String labels = DeviceTerminalTagRules.normalize(tags.getText());
        if (plain == null || labels == null) return;
        GTSWNPacketHandler.NETWORK.sendToServer(
            PacketDeviceTerminalVisualAction.edit(
                terminal,
                entry.key,
                entry.metaTileId,
                plain,
                reset ? DeviceTerminalNameRules.DEFAULT_COLOR : color,
                !reset && bold,
                labels));
        host.refreshAfterEdit();
        close();
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("gtswn.device.rename." + key);
    }
}
