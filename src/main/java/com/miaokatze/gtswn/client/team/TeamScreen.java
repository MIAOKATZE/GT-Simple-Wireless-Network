// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.team;

import java.util.UUID;

import net.minecraft.client.Minecraft;

import com.cleanroommc.modularui.factory.ClientGUI;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.team.TeamAction;
import com.miaokatze.gtswn.common.team.TeamOp;
import com.miaokatze.gtswn.common.team.TeamView;
import com.miaokatze.gtswn.network.GTSWNPacketHandler;
import com.miaokatze.gtswn.network.TeamPacket;

/** Client-only, no inventory container or held item required. Only replies to our latest action can open a page. */
public final class TeamScreen extends ModularScreen {

    private static int next;
    private static TeamOp waiting;
    private static long sentAt;
    private final TeamPanel panel;
    private final TeamView state;

    private TeamScreen(TeamView view, TeamPanel panel, ModularPanel content) {
        super("gtswn", content);
        this.panel = panel;
        state = view;
        pausesGame(false);
        useTheme(GtswnV9.THEME_ID);
    }

    public static void requestOpen() {
        send(TeamOp.OPEN, null, null, null);
    }

    static void send(TeamOp op, UUID target, String name, int[] icon) {
        send(op, target, name, icon, null);
    }

    static void send(TeamOp op, UUID target, String name, int[] icon, Integer color) {
        // The server coalesces requests per player. A double-click must not invalidate the first reply.
        long now = System.nanoTime();
        if (waiting != null && now - sentAt < 2_000_000_000L) return;
        TeamView v = getCurrent() instanceof TeamScreen current ? current.state : null;
        if (v == null && op != TeamOp.OPEN) return;
        if (op == TeamOp.CREATE && icon == null) icon = IconDraft.preset(0);
        TeamAction action = new TeamAction(
            op,
            v == null ? null : v.root,
            v == null ? 0 : v.revision,
            target,
            name,
            icon,
            color);
        waiting = op;
        sentAt = now;
        GTSWNPacketHandler.NETWORK.sendToServer(new TeamPacket.Request(++next, action));
    }

    public static void enqueue(TeamPacket.Reply reply, Object handler) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.func_152344_a(() -> {
            if (mc.thePlayer == null || handler != mc.getNetHandler() || waiting == null || reply.ticket != next)
                return;
            TeamOp op = waiting;
            waiting = null;
            TeamScreen previous = getCurrent() instanceof TeamScreen screen ? screen : null;
            if (previous == null && (mc.currentScreen != null || op != TeamOp.OPEN && op != TeamOp.ACK)) return;
            TeamShortcut.dismiss();
            show(reply.view, previous == null || op == TeamOp.OPEN || op == TeamOp.ACK ? null : previous.panel);
        });
    }

    private static void show(TeamView view, TeamPanel previous) {
        TeamPanel panel = new TeamPanel(view, previous);
        ClientGUI.open(new TeamScreen(view, panel, panel.build()));
    }

    static void editIcon() {
        if (getCurrent() instanceof TeamScreen screen) {
            TeamView view = screen.state;
            TeamIcon editor = new TeamIcon(view.icon, () -> show(view, screen.panel));
            ClientGUI.open(new TeamScreen(view, screen.panel, editor.build()));
        }
    }
}
