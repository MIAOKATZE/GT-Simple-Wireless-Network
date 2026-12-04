// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.gui;

import java.util.Locale;

import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.factory.ClientGUI;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.SecondaryPanel;
import com.cleanroommc.modularui.widgets.Dialog;
import com.miaokatze.gtswn.common.device.DeviceTerminalTeleport.PaymentSource;
import com.miaokatze.gtswn.common.gui.GtswnMuiTheme;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.network.GTSWNPacketHandler;
import com.miaokatze.gtswn.network.PacketDeviceTeleportRequest;
import com.miaokatze.gtswn.network.PacketSyncDeviceTeleportQuote;
import com.miaokatze.miaoui.widget.MiaoButton;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoCalloutBanner;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoCard;
import com.miaokatze.miaoui.widget.MiaoDisplay.StatusTone;

import codegt.mui2.v7.modules.StatusFooterDock.DockTone;

/** One native modal shared by the list, world marker and any existing caller of the server travel service. */
public final class GuiDeviceTeleportConfirmation extends GtswnMuiScreen {

    private static State active;

    private GuiDeviceTeleportConfirmation(State state) {
        super("device_teleport_confirmation", 320, 174);
        useV9();
        state.owner = this;
        populate(getMainPanel(), state);
    }

    /** Called on the client thread, after the proxy verifies the receiving world is still current. */
    public static void open(PacketSyncDeviceTeleportQuote quote) {
        if (!quote.valid()) return;
        if (quote.finished) {
            if (active != null && active.quote.token == quote.token && active.panel != null) active.panel.closeIfOpen();
            return;
        }
        ModularScreen current = ModularScreen.getCurrent();
        if (active != null && active.owner == current) {
            if (active.quote.token == quote.token) return;
            if (active.panel != null && active.panel.isClosing()) {
                active.pendingQuote = quote;
                return;
            }
            active.quote = quote;
            active.submitted = false;
            if (active.modal != null) active.modal.openPanel();
            return;
        }
        State state = new State(quote);
        active = state;
        if (current == null) ClientGUI.open(new GuiDeviceTeleportConfirmation(state));
        else {
            state.owner = current;
            state.modal = new SecondaryPanel(current.getMainPanel(), (parent, player) -> {
                ModularPanel panel = GtswnMuiTheme
                    .fit(GtswnV9.style(new Dialog<>("device_teleport_confirmation").size(320, 174)));
                populate(panel, state);
                return panel;
            }, true);
            state.modal.openPanel();
            current.registerFrameUpdateListener(state.panel, state::update, true);
        }
    }

    public static void clear() {
        active = null;
    }

    private static void populate(ModularPanel panel, State state) {
        state.panel = panel;
        MiaoCard body = GtswnV9.card("device.teleport.title", () -> tr("title"), 320, 174);
        panel.child(body);
        body.child(
            GtswnV9.label(
                "device.teleport.target",
                () -> StatCollector
                    .translateToLocalFormatted("gtswn.device.teleport.confirm.target", state.quote.targetKey),
                12,
                29,
                296,
                16));
        body.child(
            GtswnV9.label(
                "device.teleport.source",
                () -> tr(
                    "source." + state.quote.source.name()
                        .toLowerCase(Locale.ROOT)),
                12,
                49,
                296,
                16));
        body.child(
            new MiaoCalloutBanner(
                GtswnV9.SKIN,
                "info",
                () -> StatCollector.translateToLocalFormatted(
                    "gtswn.device.teleport.confirm.amount."
                        + (state.quote.source == PaymentSource.EXPERIENCE ? "experience"
                            : state.quote.source == PaymentSource.FREE ? "free" : "anchor"),
                    state.quote.amount),
                StatusTone.ACCENT).name("device.teleport.cost")
                    .pos(10, 70)
                    .size(300, 20));
        body.child(
            new MiaoCalloutBanner(GtswnV9.SKIN, "warn", () -> tr("changed"), StatusTone.WARN)
                .name("device.teleport.changed")
                .pos(10, 96)
                .size(300, 20)
                .setEnabledIf(widget -> state.quote.changed));
        body.child(
            GtswnV9.status("device.teleport.pending", () -> tr("pending"))
                .tone(() -> DockTone.PENDING)
                .pos(10, 122)
                .size(300, 17)
                .setEnabledIf(widget -> state.submitted));
        // Close on release so the cached panel has already processed the matching press.
        body.child(
            quoteButton("confirm", "gui.yes", state, panel, true).variant(MiaoButton.Variant.PRIMARY)
                .pos(10, 146)
                .size(146, 19));
        body.child(
            quoteButton("cancel", "gui.cancel", state, panel, false).pos(164, 146)
                .size(146, 19));
        panel.onCloseAction(() -> state.submit(false, null));
    }

    private static MiaoButton quoteButton(String name, String key, State state, ModularPanel panel, boolean accept) {
        return new MiaoButton(GtswnV9.SKIN).name("device.teleport." + name)
            .label(() -> StatCollector.translateToLocal(key))
            .availableIf(() -> !state.submitted)
            .onMouseTapped(button -> {
                if (button != 0 || state.submitted) return false;
                state.submit(accept, panel);
                return true;
            });
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("gtswn.device.teleport.confirm." + key);
    }

    private static final class State {

        PacketSyncDeviceTeleportQuote quote;
        PacketSyncDeviceTeleportQuote pendingQuote;
        ModularScreen owner;
        ModularPanel panel;
        SecondaryPanel modal;
        boolean submitted;

        State(PacketSyncDeviceTeleportQuote quote) {
            this.quote = quote;
        }

        void submit(boolean accepted, ModularPanel panel) {
            if (submitted) return;
            submitted = true;
            GTSWNPacketHandler.NETWORK.sendToServer(PacketDeviceTeleportRequest.confirm(quote.token, accepted));
            if (!accepted && panel != null) panel.closeIfOpen();
        }

        void update() {
            if (pendingQuote == null || panel.isOpen()) return;
            quote = pendingQuote;
            pendingQuote = null;
            submitted = false;
            modal.openPanel();
        }
    }
}
