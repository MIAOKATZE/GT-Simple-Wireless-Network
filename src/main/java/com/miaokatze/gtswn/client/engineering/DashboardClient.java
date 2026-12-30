// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.engineering;

import static com.miaokatze.gtswn.network.DashboardPacket.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.MinecraftForge;

import com.cleanroommc.modularui.factory.ClientGUI;
import com.miaokatze.gtswn.client.engineering.board.PortableSuperDashboard;
import com.miaokatze.gtswn.client.engineering.desktop.DesktopDeviceSources;
import com.miaokatze.gtswn.client.engineering.desktop.DesktopLayout;
import com.miaokatze.gtswn.client.engineering.desktop.DeviceBinding;
import com.miaokatze.gtswn.client.engineering.desktop.WidgetSpec;
import com.miaokatze.gtswn.client.engineering.terminal.EngineeringTerminalHudSnapshot;
import com.miaokatze.gtswn.client.gui.GtswnMuiScreen;
import com.miaokatze.gtswn.common.dashboard.Board;
import com.miaokatze.gtswn.common.gui.GtswnV9;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

public final class DashboardClient {

    private static final Minecraft mc = Minecraft.getMinecraft();
    private static final ArrayBlockingQueue<Runnable> incoming = new ArrayBlockingQueue<>(128);
    private static final Set<UUID> requests = new LinkedHashSet<>();
    private static final Map<UUID, byte[]> sent = new LinkedHashMap<>();
    private static final WallRenderer renderer = new WallRenderer();
    private static Object world, connection;
    private static String link = "";
    private static int lease;
    private static UUID web;

    public static void register() {
        FMLCommonHandler.instance()
            .bus()
            .register(new DashboardClient());
        MinecraftForge.EVENT_BUS.register(renderer);
    }

    public static void enqueue(Reply reply, Object handler) {
        incoming.offer(() -> {
            if (mc.thePlayer == null || handler != mc.getNetHandler()) return;
            if (reply.action == LINK) {
                link = reply.text;
                web = reply.id;
                FactoryDisplayPreferences.text(scope() + "web", web.toString());
                FactoryDisplayPreferences.save();
                if (EngineeringModeController.dashboardHostVisible()) copy();
                else feedback("started");
            } else if (reply.action == STATUS) {
                if ("revoked".equals(reply.text)) {
                    FactoryDisplayPreferences.text(scope() + "web", "");
                    FactoryDisplayPreferences.save();
                    link = "";
                    web = null;
                }
                feedback(reply.text);
            } else if (reply.dim == mc.thePlayer.dimension) {
                if (reply.action == OPEN) ClientGUI.open(new Picker(reply));
                else if (reply.action == DEMAND) {
                    if (!grant(reply.id).isEmpty() && requests.size() < 64) requests.add(reply.id);
                } else renderer.receive(reply);
            }
        });
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (connection != mc.getNetHandler() || world != mc.theWorld) {
            if (connection != mc.getNetHandler()) {
                link = "";
                web = null;
            }
            connection = mc.getNetHandler();
            world = mc.theWorld;
            renderer.clear();
            requests.clear();
            sent.clear();
            lease = 0;
        }
        for (int i = 0; i < 16; i++) {
            Runnable next = incoming.poll();
            if (next == null) break;
            next.run();
        }
        renderer.tick();
        if (mc.thePlayer == null || mc.theWorld == null) return;
        if (!requests.isEmpty()) {
            UUID id = requests.iterator()
                .next();
            requests.remove(id);
            String selected = grant(id);
            if (selected.isEmpty()) return;
            lease = 65;
            DesktopLayout layout = FactoryDesktop.publishedLayout();
            List<DeviceBinding> devices = new ArrayList<>();
            for (WidgetSpec w : layout.widgets())
                if (selected.equals("*") || w.id.equals(selected)) if (w.device != null) devices.add(w.device);
            if (!EngineeringModeController.dashboardHostVisible()) DesktopDeviceSources.setVisibleBindings(devices);
            Request r = new Request(UPDATE, id);
            if (capture(r, layout, selected)) {
                if (sent.size() >= 128) sent.clear();
                if (Arrays.equals(sent.put(id, r.data), r.data) && mc.thePlayer.ticksExisted % 200 < 160)
                    r.data = new byte[0];
                r.send();
            }
        }
        if (lease > 0) {
            boolean host = EngineeringModeController.dashboardHostVisible();
            if (!host) {
                PortableSuperDashboard.factoryScreens(true);
                if (!EngineeringModeController.isActive()) EngineeringTerminalHudSnapshot.tick(true);
                DesktopDeviceSources.tick();
            }
            if (--lease == 0 && !host) {
                PortableSuperDashboard.factoryScreens(false);
                DesktopDeviceSources.setVisibleBindings(null);
                if (!EngineeringModeController.isActive()) EngineeringTerminalHudSnapshot.close();
            }
        }
    }

    static boolean reading() {
        return lease > 0;
    }

    private static String scope() {
        return "wall_" + FactoryDisplayPreferences.currentSliceProfile() + "_";
    }

    private static String grant(UUID id) {
        if (id.equals(web) || id.toString()
            .equals(FactoryDisplayPreferences.text(scope() + "web"))) return "*";
        return FactoryDisplayPreferences.text(scope() + id);
    }

    static boolean offline() {
        return !"0".equals(FactoryDisplayPreferences.text(scope() + "offline"));
    }

    static void toggleOffline() {
        FactoryDisplayPreferences.text(scope() + "offline", offline() ? "0" : "1");
        Request preference = new Request(OFFLINE, new UUID(0, 0));
        preference.dim = mc.thePlayer.dimension;
        preference.w = offline() ? 1 : 0;
        preference.send();
        FactoryDisplayPreferences.save();
    }

    static String tr(String key) {
        return StatCollector.translateToLocal("gtswn.wall." + key);
    }

    private static void feedback(String key) {
        FactoryDesktop.webNotice(tr(key));
        mc.thePlayer.addChatMessage(new ChatComponentText(tr(key)));
    }

    private static boolean capture(Request request, DesktopLayout layout, String selected) {
        Board board = BoardProjection.capture(layout, selected, offline());
        if (board.cards.isEmpty()) {
            if (request.action != UPDATE) feedback("empty");
            return false;
        }
        try {
            request.data = board.encode(true);
            return true;
        } catch (IllegalArgumentException oversized) {
            if (request.action != UPDATE) feedback("large");
            return false;
        }
    }

    static void share(boolean local) {
        Request r = new Request(local ? LOCAL : SHARE, UUID.randomUUID());
        if (capture(r, FactoryDesktop.publishedLayout(), "*")) r.send();
    }

    static void revoke() {
        new Request(REVOKE, new UUID(0, 0)).send();
    }

    static void copy() {
        if (!link.isEmpty()) GuiScreen.setClipboardString(link);
        feedback(link.isEmpty() ? "none" : "copied");
    }

    private static final class Picker extends GtswnMuiScreen {

        final Reply pos;
        final DesktopLayout layout;
        int page;

        Picker(Reply pos) {
            super("industrial_dashboard", 282, 210);
            useV9();
            this.pos = pos;
            boolean edit = "choose".equals(pos.text);
            layout = edit ? FactoryDesktop.publishedLayout() : new DesktopLayout();
            getMainPanel().child(GtswnV9.band("header", 7, 6, 268, 21))
                .child(
                    GtswnV9.label(
                        "title",
                        () -> StatCollector.translateToLocal("tile.IndustrialDashboard_GTswn.name")
                            + (pos.w > 0 ? "    " + pos.w + " × " + pos.h : ""),
                        13,
                        6,
                        248,
                        21))
                .child(GtswnV9.label("status", () -> tr(pos.text), 11, 29, 261, 16));
            if (!edit) return;
            getMainPanel().child(
                GtswnV9.button("all", () -> tr("all"), () -> apply("*"))
                    .pos(9, 47)
                    .size(180, 22))
                .child(
                    GtswnV9.button("clear", () -> tr("clear"), () -> apply(""))
                        .pos(192, 47)
                        .size(81, 22));
            for (int i = 0; i < 4; i++) {
                final int index = i;
                getMainPanel().child(
                    GtswnV9
                        .button("widget" + i, () -> label(index), () -> { if (at(index) != null) apply(at(index).id); })
                        .pos(9, 72 + 23 * i)
                        .size(264, 21)
                        .setEnabledIf(b -> at(index) != null));
            }
            getMainPanel().child(
                GtswnV9.button("prev", () -> "<", () -> page = Math.max(0, page - 1))
                    .pos(9, 166)
                    .size(38, 20))
                .child(GtswnV9.label("page", () -> (page + 1) + " / " + pages(), 55, 166, 47, 20))
                .child(
                    GtswnV9.button("next", () -> ">", () -> page = Math.min(pages() - 1, page + 1))
                        .pos(101, 166)
                        .size(38, 20))
                .child(
                    GtswnV9
                        .button(
                            "offline",
                            () -> FactoryDesktop.tr(offline() ? "web.on" : "web.off"),
                            DashboardClient::toggleOffline)
                        .pos(142, 166)
                        .size(131, 20))
                .child(GtswnV9.label("warning", () -> tr("warning"), 10, 188, 262, 16));
        }

        int pages() {
            return Math.max(
                1,
                (layout.widgets()
                    .size() + 3) / 4);
        }

        WidgetSpec at(int i) {
            int n = page * 4 + i;
            return n < layout.widgets()
                .size() ? layout.widgets()
                    .get(n) : null;
        }

        String label(int i) {
            WidgetSpec w = at(i);
            return w == null ? ""
                : (page * 4 + i + 1) + "   " + FactoryDesktop.label(w) + "   (" + w.column + ", " + w.row + ")";
        }

        void apply(String selected) {
            Request r = new Request(selected.isEmpty() ? CLEAR : MOUNT, UUID.randomUUID());
            r.dim = pos.dim;
            r.x = pos.x;
            r.y = pos.y;
            r.z = pos.z;
            if (!selected.isEmpty() && !capture(r, layout, selected)) return;
            FactoryDisplayPreferences.text(scope() + pos.id, "");
            if (!selected.isEmpty()) FactoryDisplayPreferences.text(scope() + r.id, selected);
            FactoryDisplayPreferences.save();
            r.send();
            mc.displayGuiScreen(null);
        }
    }
}
