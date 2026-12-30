// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

import java.util.Locale;

import net.minecraft.client.gui.ScaledResolution;

import com.cleanroommc.modularui.factory.ClientGUI;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.SecondaryPanel;
import com.cleanroommc.modularui.widgets.Dialog;
import com.miaokatze.gtswn.common.device.DeviceTerminalTeleport.PaymentSource;
import com.miaokatze.gtswn.common.device.KeyFormat;
import com.miaokatze.gtswn.common.gui.GtswnMuiTheme;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.network.GTSWNPacketHandler;
import com.miaokatze.gtswn.network.PacketDeviceTeleportRequest;
import com.miaokatze.gtswn.network.PacketSyncDeviceTeleportQuote;

/** One native modal shared by the list, world marker and any existing caller of the server travel service. */
public final class GuiDeviceTeleportConfirmation extends GtswnMuiScreen {

    private static State active;

    private GuiDeviceTeleportConfirmation(State state) {
        super("device_teleport_confirmation", 320, 174);
        useV9();
        state.owner = this;
        var viewport = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        populate(getMainPanel(), state, viewport.getScaledWidth());
    }

    /** Called on the client thread, after the proxy verifies the receiving world is still current. */
    public static void open(PacketSyncDeviceTeleportQuote quote) {
        if (!quote.valid() || KeyFormat.parse(quote.targetKey) == null) return;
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
                populate(
                    panel,
                    state,
                    current.getScreenArea()
                        .w());
                return panel;
            }, true);
            state.modal.openPanel();
            current.registerFrameUpdateListener(state.panel, state::update, true);
        }
    }

    public static void clear() {
        active = null;
    }

    @Override
    public void onResize(int width, int height) {
        if (active != null && active.owner == this) active.fit(width);
        super.onResize(width, height);
    }

    private static void populate(ModularPanel panel, State state, int width) {
        state.panel = panel;
        state.fittedWidth = 0;
        state.fit(width);
        panel.onCloseAction(() -> state.submit(false, null));
    }

    private static final class State {

        PacketSyncDeviceTeleportQuote quote;
        PacketSyncDeviceTeleportQuote pendingQuote;
        ModularScreen owner;
        ModularPanel panel;
        SecondaryPanel modal;
        boolean submitted;
        private int fittedWidth;
        private PacketSyncDeviceTeleportQuote shownQuote;
        private DeviceTeleportLayout.Offer shownOffer;

        State(PacketSyncDeviceTeleportQuote quote) {
            this.quote = quote;
        }

        void fit(int viewportWidth) {
            int width = DeviceTeleportLayout.panelWidth(viewportWidth);
            if (fittedWidth == width) return;
            fittedWidth = width;
            DeviceTeleportLayout.mount(
                panel,
                GtswnV9.SKIN,
                viewportWidth,
                this::offer,
                () -> submitted,
                accept -> submit(accept, panel));
        }

        DeviceTeleportLayout.Offer offer() {
            if (shownQuote != quote) {
                int[] position = KeyFormat.parse(quote.targetKey);
                String source = DeviceTeleportLayout.tr(
                    "source." + quote.source.name()
                        .toLowerCase(Locale.ROOT));
                String costKey = quote.source == PaymentSource.EXPERIENCE ? "experience"
                    : quote.source == PaymentSource.FREE ? "free" : "anchor";
                shownOffer = new DeviceTeleportLayout.Offer(
                    Integer.toString(position[0]),
                    new String[] { signed(position[1]), signed(position[2]), signed(position[3]) },
                    source,
                    DeviceTeleportLayout.tr("cost." + costKey, quote.amount),
                    quote.changed);
                shownQuote = quote;
            }
            return shownOffer;
        }

        private static String signed(int coordinate) {
            return coordinate >= 0 ? "+" + coordinate : Integer.toString(coordinate);
        }

        void submit(boolean accepted, ModularPanel panel) {
            if (submitted) return;
            submitted = true;
            GTSWNPacketHandler.NETWORK.sendToServer(PacketDeviceTeleportRequest.confirm(quote.token, accepted));
            if (!accepted && panel != null) panel.closeIfOpen();
        }

        void update() {
            if (panel.isOpen()) fit(
                owner.getScreenArea()
                    .w());
            if (pendingQuote == null || panel.isOpen()) return;
            quote = pendingQuote;
            pendingQuote = null;
            submitted = false;
            modal.openPanel();
        }
    }
}
