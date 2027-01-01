// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.team;

import static com.miaokatze.miaoui.core.UiBehaviors.place;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.GuiDraw;
import com.cleanroommc.modularui.drawable.text.TextRenderer;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetTheme;
import com.cleanroommc.modularui.utils.Alignment;
import com.miaokatze.gtswn.common.gui.GtswnV9;
import com.miaokatze.gtswn.common.team.TeamOp;
import com.miaokatze.gtswn.common.team.TeamPresentation;
import com.miaokatze.gtswn.common.team.TeamView;
import com.miaokatze.gtswn.common.team.TeamView.Grid;
import com.miaokatze.gtswn.common.team.TeamView.Person;
import com.miaokatze.miaoui.core.UiBehaviors;
import com.miaokatze.miaoui.skin.UiSkin;
import com.miaokatze.miaoui.template.MiaoTemplates;
import com.miaokatze.miaoui.template.MiaoTemplates.FullscreenWorkbenchShell;
import com.miaokatze.miaoui.widget.MiaoButton;
import com.miaokatze.miaoui.widget.MiaoButton.Variant;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoBadge;
import com.miaokatze.miaoui.widget.MiaoDisplay.MiaoCard;
import com.miaokatze.miaoui.widget.MiaoDisplay.StatusTone;
import com.miaokatze.miaoui.widget.MiaoDraw;
import com.miaokatze.miaoui.widget.MiaoNavigation.MiaoFolderTabs;
import com.miaokatze.miaoui.widget.MiaoNavigation.MiaoScrollList;
import com.miaokatze.miaoui.widget.MiaoNavigation.MiaoTextField;

import cpw.mods.fml.common.Loader;

/** One immutable server snapshot per screen. Only navigation state survives a refresh. */
public final class TeamPanel {

    private static final int MEMBERS = 0, NETWORKS = 1, INVITE = 2, REQUESTS = 3;
    private static final int GOLD = 0xffffcc66, MINT = 0xff73e6ad, CYAN = 0xff6cdeff;
    private static final ResourceLocation STEVE = new ResourceLocation("textures/entity/steve.png");
    private static final boolean MODERN_SKINS = Loader.isModLoaded("simpleskinbackport");

    private final TeamView view;
    private final boolean leader, manager, canJoin;
    private final String network, online, inbox;
    private final UiSkin.Context skin = new UiSkin.Context(GtswnV9.SKIN.skin());
    private final UiSkin.UiPalette ink = skin.skin()
        .palette();
    private final FullscreenWorkbenchShell shell = new FullscreenWorkbenchShell("wireless", skin);
    private final UiBehaviors.ResponsivePane body = new UiBehaviors.ResponsivePane();
    private final MiaoScrollList list = new MiaoScrollList(skin);
    private final List<Runnable> positions = new ArrayList<>();
    private final List<Row> shown = new ArrayList<>();
    private final Map<UUID, ResourceLocation> faces = new HashMap<>();
    private final IPanelHandler dialog;
    private Supplier<ModularPanel> dialogBuilder;
    private MiaoTextField query;
    private int tab;
    private Row picked;
    private String search = "";
    private String feedback;

    private boolean small;
    private int w, h, top, height, left, right, side, head, row, actionH, first, second;

    public TeamPanel(TeamView view) {
        this(view, null);
    }

    public TeamPanel(TeamView view, TeamPanel previous) {
        this.view = view;
        this.leader = view.listed && view.self.equals(view.captain);
        this.manager = leader || view.listed && view.members.stream()
            .anyMatch(p -> p.admin && p.id.equals(view.self));
        this.canJoin = !view.listed && view.self.equals(view.root) && view.members.size() == 1;
        this.network = view.listed ? view.name : tr(view.members.size() > 1 ? "unlisted" : "personal");
        this.online = view.members.stream()
            .filter(p -> p.online)
            .count() + " / " + view.members.size() + " " + tr("online");
        this.inbox = tr("invites") + " "
            + view.grids.stream()
                .filter(g -> g.invited)
                .count()
            + (manager ? "   " + tr("requests") + " " + view.requests.size() : "");
        this.feedback = view.feedback.isEmpty() ? ""
            : StatCollector.translateToLocal("gtswn.team.feedback." + view.feedback);
        this.dialog = IPanelHandler.simple(shell, (parent, player) -> dialogBuilder.get(), true);
        UUID selected = view.self;
        if (previous != null && previous.view.acknowledged
            && view.self.equals(previous.view.self)
            && view.root.equals(previous.view.root)
            && (manager || previous.tab <= NETWORKS)) {
            tab = previous.tab;
            search = previous.search;
            if (previous.picked != null) selected = previous.picked.id;
        }
        filter(selected);
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("gtswn.team.ui." + key);
    }

    public ModularPanel build() {
        if (!view.acknowledged) return notice();
        // The Core shell reserves 34px for material bookmarks. This screen has no skin switcher.
        shell.left(5)
            .right(-29);
        MiaoFolderTabs tabs = new MiaoFolderTabs(skin, () -> tab, this::show).addTab("members", tr("members"), "shield")
            .addTab("networks", tr("networks"), "grid");
        if (manager) {
            tabs.addTab("invite", tr("invite"), "plus")
                .addTab("requests", tr("requests"), "bell");
        }
        shell.topTabsHost()
            .child(tabs);
        MiaoButton close = new MiaoButton(skin).variant(Variant.ICON)
            .icon("close")
            .name("close")
            .action(shell::closeIfOpen);
        MiaoButton refresh = new MiaoButton(skin).name("refresh")
            .label(tr("refresh"))
            .action(() -> send(TeamOp.REFRESH, null));
        shell.topToolsHost()
            .child(refresh)
            .child(close)
            .layout((width, high) -> {
                place(refresh, width - 69, 0, 51, high);
                place(close, width - 16, 0, 16, high);
            });
        shell.contentHost()
            .child(
                body.name("wireless_body")
                    .sizeRel(1f)
                    .layout(this::arrange));
        // Use only skins already loaded in the local client world, including the player's own.
        if (Minecraft.getMinecraft().theWorld != null) {
            for (Object player : Minecraft.getMinecraft().theWorld.playerEntities) {
                if (player instanceof AbstractClientPlayer) {
                    AbstractClientPlayer client = (AbstractClientPlayer) player;
                    faces.put(client.getUniqueID(), client.getLocationSkin());
                }
            }
        }
        masthead();
        roster();
        details();
        actions();
        footer();
        return shell;
    }

    private ModularPanel notice() {
        ModularPanel panel = MiaoTemplates.createConfirmDialog(
            skin,
            tr("notice"),
            tr("native"),
            tr("understood"),
            false,
            () -> send(TeamOp.ACK, null));
        panel.child(MiaoTemplates.labeledText(skin, tr("shared"), 10, 54, 216));
        return panel;
    }

    private void mount(IWidget widget, Supplier<int[]> area) {
        body.child(widget);
        positions.add(() -> {
            int[] box = area.get();
            place(widget, box[0], box[1], box[2], box[3]);
        });
    }

    private void arrange(int width, int available) {
        w = width;
        h = available;
        small = w < 390 || h < 207;
        top = small ? 23 : 30;
        height = h - top;
        side = small ? 123 : 158;
        right = w - side;
        left = right - (small ? 4 : 7);
        head = small ? 20 : 25;
        row = Math.max(18, (height - head - 6) / 6);
        list.getScrollArea()
            .getScrollY()
            .setScrollSpeed(row);
        for (IWidget line : list.getChildren()) line.getArea().height = row - 2;
        actionH = small ? 18 : 22;
        second = h - actionH - 7;
        first = second - actionH - 4;
        positions.forEach(Runnable::run);
    }

    private static void text(String value, int x, int y, int width, int color) {
        UiBehaviors.drawFittedSingleLine(value, x, y, width, 11, color, false, Alignment.CenterLeft);
    }

    private static void end(String value, int x, int y, int width, int color) {
        UiBehaviors.drawFittedSingleLine(value, x, y, width, 11, color, false, Alignment.CenterRight);
    }

    private static String player(UUID id, String raw, int width) {
        String full = id == null ? raw : TeamPresentation.display(id, raw);
        if (full.equals(raw) || TextRenderer.getFontRenderer()
            .getStringWidth(full) < width) return full;
        // Keep the actual account visible when the badge and team prefix would displace it.
        int name = full.lastIndexOf(raw);
        return name < 0 ? raw : full.substring(full.lastIndexOf(' ', name) + 1);
    }

    private static void teamName(String name, int x, int y, int width, int rgb, Alignment alignment) {
        int light = (rgb >> 16 & 255) * 299 + (rgb >> 8 & 255) * 587 + (rgb & 255) * 114;
        if (light < 120000) {
            UiBehaviors.drawOutlinedSingleLine(name, x, y, width, 11, 0xff000000 | rgb, 0xffe3efff, alignment);
        } else {
            UiBehaviors.drawFittedSingleLine(name, x, y, width, 11, 0xff000000 | rgb, false, alignment);
        }
    }

    private void icon(ModularGuiContext ctx, WidgetTheme theme, String key, int x, int y, int color) {
        MiaoDraw.drawTintedIcon(skin.skin(), ctx, key, x, y, 10, color, theme);
    }

    private void masthead() {
        mount(MiaoDraw.canvas((ctx, a, b, wt) -> {
            int y = (b - 11) / 2;
            int span = a < 241 ? 15 : a < 300 ? 35 : 46;
            text(tr("title"), 2, y, 60, ink.textTitle());
            GuiDraw.drawRect(64, y, 1, 10, ink.divider());
            if (view.listed) TeamIcon.draw(view.icon, 69, (b - 16) / 2, 16);
            int nameX = view.listed ? 88 : 69;
            int nameWidth = a - nameX - 3 * span - 4;
            if (view.listed) teamName(network, nameX, y, nameWidth, view.color, Alignment.CenterLeft);
            else text(network, nameX, y, nameWidth, CYAN);
            for (int k = 0; k < 3; k++) {
                int x = a - (3 - k) * span;
                String key = k == 0 ? "bolt" : k == 1 ? "grid" : "data";
                icon(ctx, wt, key, x, y, k == 0 ? GOLD : k == 1 ? CYAN : MINT);
                if (span > 15) text(tr(key), x + 11, y, span - 11, ink.textBody());
            }
        }), () -> new int[] { 0, 0, w - (small ? 96 : side) - 5, top - 5 });
        query = new MiaoTextField(skin, search, tr("search"), value -> {
            search = value;
            filter(null);
        });
        mount(
            query.name("search"),
            () -> new int[] { small ? w - 96 : right, 0, small ? 96 : side, top - (small ? 5 : 7) });
    }

    private static final class Row {

        final UUID id;
        final String name;
        final Grid grid;
        final Person person;

        Row(Grid grid) {
            this.id = grid.root;
            this.name = grid.name;
            this.grid = grid;
            this.person = null;
        }

        Row(Person person) {
            this.id = person.id;
            this.name = person.name;
            this.grid = null;
            this.person = person;
        }
    }

    private void show(int page) {
        tab = page;
        search = "";
        query.setTextSilent("");
        filter(page == MEMBERS ? view.self : null);
    }

    private void filter(UUID selected) {
        shown.clear();
        String key = search.trim()
            .toLowerCase(Locale.ROOT);
        if (tab == NETWORKS) {
            for (Grid g : view.grids) {
                if ((g.name + " " + g.captain).toLowerCase(Locale.ROOT)
                    .contains(key)) shown.add(new Row(g));
            }
        } else {
            List<Person> source = tab == MEMBERS ? view.members : tab == INVITE ? view.players : view.requests;
            for (Person p : source) {
                if (p.name.toLowerCase(Locale.ROOT)
                    .contains(key)) shown.add(new Row(p));
            }
        }
        picked = shown.isEmpty() ? null : shown.get(0);
        for (Row item : shown) {
            if (item.id.equals(selected)) picked = item;
        }
        if (list.getChildren()
            .isEmpty()) return;
        int i = 0;
        for (IWidget line : list.getChildren()) line.setEnabled(i++ < shown.size());
        list.postResize();
        list.getScrollArea()
            .getScrollY()
            .scrollTo(list.getScrollArea(), 0);
        feedback = "";
    }

    private String role(Row item) {
        if (tab == NETWORKS) {
            if (item.id.equals(view.root)) return tr("members");
            return tr(item.grid.invited ? "invited" : item.grid.applied ? "pending" : "open");
        }
        if (tab == INVITE) return tr(item.person.invited ? "sent" : "ready");
        if (tab == REQUESTS) return tr("pending");
        if (item.id.equals(view.captain)) return tr(view.listed ? "leader" : "owner");
        return tr(item.person.admin ? "admin" : "member");
    }

    private int roleColor(Row item) {
        if (tab != MEMBERS) return CYAN;
        if (item.id.equals(view.captain)) return GOLD;
        return item.person.admin ? CYAN : ink.textLabel();
    }

    private void avatar(Row item, int x, int y, int size) {
        if (item.grid != null) {
            TeamIcon.draw(item.grid.icon, x, y, size);
        } else {
            ResourceLocation skin = faces.getOrDefault(item.id, STEVE);
            // The backport supplies square skins. The offline vanilla fallback is still 64 by 32.
            float v = MODERN_SKINS && !STEVE.equals(skin) ? .125f : .25f;
            GuiDraw.drawTexture(skin, x, y, x + size, y + size, .125f, v, .25f, 2 * v);
            GuiDraw.drawTexture(skin, x, y, x + size, y + size, .625f, v, .75f, 2 * v, true);
        }
    }

    private void roster() {
        mount(new MiaoCard(skin), () -> new int[] { 0, top, left, height });
        mount(MiaoDraw.canvas((ctx, a, b, wt) -> {
            int y = small ? 5 : 8;
            text(tr(tab == NETWORKS ? "network" : "player"), 35, y, 85, ink.textLabel());
            text(
                tr(tab == NETWORKS ? "leader" : tab == MEMBERS ? "role" : "status"),
                middle(a - 16) + 5,
                y,
                44,
                ink.textLabel());
            if (!small || tab == NETWORKS)
                end(tr(tab == NETWORKS && !small ? "count" : "online"), a - 83, y, 65, ink.textLabel());
            GuiDraw.drawRect(6, b - 2, a - 12, 1, ink.divider());
        }), () -> new int[] { 0, top, left, head });
        int max = Math.max(view.members.size(), view.grids.size());
        if (manager) max = Math.max(max, Math.max(view.players.size(), view.requests.size()));
        for (int i = 0; i < max; i++) addRow(i);
        mount(
            list.name("roster"),
            () -> new int[] { 2, top + head, left - 4, Math.min(row * 6 + 6, height - head - 2) });
        mount(MiaoDraw.canvas((ctx, a, b, wt) -> {
            String key = !search.trim()
                .isEmpty() ? "noMatches"
                    : tab == NETWORKS ? "noTeams"
                        : tab == INVITE ? "noPlayers" : tab == REQUESTS ? "noRequests" : "noMembers";
            UiBehaviors.drawFittedSingleLine(tr(key), 0, b / 2 - 6, a, 12, ink.textLabel(), false, Alignment.Center);
        })
            .setEnabledIf(x -> shown.isEmpty()), () -> new int[] { 1, top + head, left - 2, height - head - 4 });
    }

    private int middle(int width) {
        return small ? width - (tab == NETWORKS ? 79 : 56) : width / 2 - 9;
    }

    private void addRow(int slot) {
        MiaoButton button = new MiaoButton(skin).variant(Variant.ROW)
            .name("row" + slot)
            .tooltipBuilder(t -> {
                if (slot >= shown.size()) return;
                Row item = shown.get(slot);
                if (item.grid == null) t.addLine(TeamPresentation.display(item.id, item.name));
                else {
                    t.addLine(item.name);
                    t.addLine(
                        item.grid.captainId == null ? item.grid.captain
                            : TeamPresentation.display(item.grid.captainId, item.grid.captain));
                }
            })
            .selectedIf(() -> slot < shown.size() && shown.get(slot) == picked)
            .action(() -> {
                if (slot < shown.size()) picked = shown.get(slot);
                feedback = "";
            });
        IWidget content = MiaoDraw.canvas((ctx, a, b, wt) -> {
            if (slot >= shown.size()) return;
            Row item = shown.get(slot);
            int y = (b - 11) / 2, x = middle(a);
            if (item == picked) GuiDraw.drawRect(1, 2, 2, b - 4, CYAN);
            avatar(item, 7, (b - 16) / 2, 16);
            if (item.grid != null) {
                Grid grid = item.grid;
                teamName(item.name, 29, y, x - 32, grid.color, Alignment.CenterLeft);
                int width = a - x - (small ? 34 : 45);
                text(player(grid.captainId, grid.captain, width), x, y, width, ink.textBody());
                end(grid.online + "/" + grid.count, a - (small ? 32 : 46), y, small ? 27 : 39, MINT);
            } else {
                text(player(item.id, item.name, x - 32), 29, y, x - 32, item == picked ? CYAN : ink.textBody());
                if (tab == MEMBERS && !small && a >= 195 && (item.id.equals(view.captain) || item.person.admin)) {
                    icon(ctx, wt, item.id.equals(view.captain) ? "star" : "shield", x, y, roleColor(item));
                    x += 13;
                }
                text(role(item), x, y, a - x - (small ? 15 : 48), roleColor(item));
                int color = item.person.online ? MINT : ink.textMuted();
                GuiDraw.drawRect(a - (small ? 10 : 45), y + 4, 3, 3, color);
                if (!small) end(tr(item.person.online ? "online" : "offline"), a - 41, y, 35, color);
            }
        });
        UiBehaviors.ResponsivePane line = new UiBehaviors.ResponsivePane().height(18)
            .child(button)
            .child(content)
            .layout((width, high) -> {
                place(button, 0, 0, width, high);
                place(content, 0, 0, width, high);
            });
        line.setEnabled(slot < shown.size());
        list.addRow(line);
    }

    private void details() {
        mount(
            new MiaoCard(skin)
                .title(
                    () -> tr(
                        tab == NETWORKS ? "networkDetails"
                            : tab == INVITE ? "invite" : tab == REQUESTS ? "requests" : "memberDetails"))
                .icon("info"),
            () -> new int[] { right, top, side, height });
        mount(MiaoDraw.canvas((ctx, a, b, wt) -> {
            if (picked == null) {
                text(tr("noSelection"), 10, 30, a - 18, ink.textMuted());
                return;
            }
            int d = small ? 24 : 32, y = small ? 23 : 29;
            avatar(picked, 10, y, d);
            int width = a - d - 24;
            if (picked.grid == null) text(player(picked.id, picked.name, width), 18 + d, y, width, ink.textTitle());
            else teamName(picked.name, 18 + d, y, width, picked.grid.color, Alignment.CenterLeft);
            text(role(picked), 18 + d, y + d - 11, a - d - 24, roleColor(picked));
            y += d + (small ? 6 : 10);
            GuiDraw.drawRect(8, y, a - 16, 1, ink.divider());
            int gap = small ? 14 : 19;
            y += small ? 5 : 8;
            Grid grid = picked.grid;
            text(tr(grid != null ? "leader" : "network"), 10, y, 40, ink.textLabel());
            if (grid != null) end(player(grid.captainId, grid.captain, a - 61), 51, y, a - 61, ink.textBody());
            else if (view.listed) teamName(network, 51, y, a - 61, view.color, Alignment.CenterRight);
            else end(network, 51, y, a - 61, ink.textBody());
            if (grid != null) {
                text(tr("online"), 10, y + gap, 40, ink.textLabel());
                end(grid.online + " / " + grid.count, 51, y + gap, a - 61, MINT);
                if (!picked.id.equals(view.root))
                    text(tr(canJoin ? "switch" : "leaveFirst"), 10, y + gap * 2, a - 20, GOLD);
            } else {
                boolean on = picked.person.online;
                text(tr("status"), 10, y + gap, 40, ink.textLabel());
                end(tr(on ? "online" : "offline"), 51, y + gap, a - 61, on ? MINT : ink.textMuted());
                if (tab == MEMBERS && picked.id.equals(view.root) && view.members.size() > 1) {
                    text(tr("anchor"), 10, y + gap * 2, a - 20, GOLD);
                }
            }
        }), () -> new int[] { right, top, side, first - top });
    }

    private void actions() {
        if (view.broken) return;
        Supplier<int[]> upper = () -> new int[] { right + 6, first, side - 12, actionH };
        Supplier<int[]> lower = () -> new int[] { right + 6, second, side - 12, actionH };
        Supplier<int[]> corner = () -> new int[] { right + side - 56, top + 3, 51, 15 };
        if (!view.listed && view.self.equals(view.root)) {
            action("create", Variant.PRIMARY, () -> tab == MEMBERS, () -> open(this::nameDialog), upper);
            action("browse", Variant.DEFAULT, () -> tab == MEMBERS, () -> show(NETWORKS), lower);
        }
        if (leader) {
            action("rename", Variant.DEFAULT, this::selectedSelf, () -> open(this::nameDialog), upper);
            action("icon", Variant.PRIMARY, this::selectedSelf, TeamScreen::editIcon, lower);
            if (view.members.size() == 1) {
                action("disband", Variant.DANGER, this::selectedSelf, () -> confirm(TeamOp.DISBAND), corner);
            }
            action(
                "promote",
                Variant.PRIMARY,
                () -> otherMember() && !picked.person.admin,
                () -> send(TeamOp.PROMOTE, picked.id),
                upper);
            action(
                "demote",
                Variant.DEFAULT,
                () -> otherMember() && picked.person.admin,
                () -> send(TeamOp.DEMOTE, picked.id),
                upper);
            action("transfer", Variant.DEFAULT, this::otherMember, () -> confirm(TeamOp.TRANSFER), lower);
        } else if (!view.self.equals(view.root)) {
            action("leave", Variant.DANGER, this::selectedSelf, () -> confirm(TeamOp.LEAVE), lower);
        }
        if (manager) {
            action(
                "kick",
                Variant.DANGER,
                () -> otherMember() && !view.root.equals(picked.id) && (leader || !picked.person.admin),
                () -> confirm(TeamOp.KICK),
                leader ? corner : lower);
            action(
                "send",
                Variant.PRIMARY,
                () -> tab == INVITE && picked != null && !picked.person.invited,
                () -> send(TeamOp.INVITE, picked.id),
                lower);
            action(
                "approve",
                Variant.SUCCESS,
                () -> tab == REQUESTS && picked != null,
                () -> send(TeamOp.APPROVE, picked.id),
                upper);
            action(
                "reject",
                Variant.DEFAULT,
                () -> tab == REQUESTS && picked != null,
                () -> send(TeamOp.REJECT, picked.id),
                lower);
        }
        action(
            "view",
            Variant.PRIMARY,
            () -> tab == NETWORKS && picked != null && picked.id.equals(view.root),
            () -> show(MEMBERS),
            lower);
        if (canJoin) {
            action(
                "accept",
                Variant.SUCCESS,
                () -> selectedGrid() && picked.grid.invited,
                () -> confirm(TeamOp.ACCEPT),
                upper);
            action(
                "decline",
                Variant.DEFAULT,
                () -> selectedGrid() && picked.grid.invited,
                () -> send(TeamOp.DECLINE, picked.id),
                lower);
            action(
                "cancel",
                Variant.DEFAULT,
                () -> selectedGrid() && picked.grid.applied,
                () -> send(TeamOp.CANCEL, picked.id),
                lower);
            action(
                "apply",
                Variant.PRIMARY,
                () -> selectedGrid() && !picked.grid.applied && !picked.grid.invited,
                () -> confirm(TeamOp.APPLY),
                lower);
        }
    }

    private boolean selectedSelf() {
        return tab == MEMBERS && picked != null && picked.id.equals(view.self);
    }

    private boolean otherMember() {
        return tab == MEMBERS && picked != null && !picked.id.equals(view.self) && !picked.id.equals(view.captain);
    }

    private boolean selectedGrid() {
        return tab == NETWORKS && picked != null && !picked.id.equals(view.root);
    }

    private void action(String key, Variant variant, java.util.function.BooleanSupplier visible, Runnable click,
        Supplier<int[]> position) {
        mount(
            new MiaoButton(skin).name(key)
                .variant(variant)
                .label(tr(key))
                .action(() -> { if (visible.getAsBoolean()) click.run(); })
                .setEnabledIf(button -> visible.getAsBoolean()),
            position);
    }

    private void open(Supplier<ModularPanel> builder) {
        dialogBuilder = builder;
        dialog.deleteCachedPanel();
        dialog.openPanel();
    }

    private void confirm(TeamOp op) {
        Row target = picked;
        String key = op.name()
            .toLowerCase(Locale.ROOT);
        boolean own = op == TeamOp.DISBAND || op == TeamOp.LEAVE;
        String title = tr(key) + "   " + (own ? network : target.name);
        open(
            () -> MiaoTemplates.createConfirmDialog(
                skin,
                title,
                tr(key + "Hint"),
                tr("confirm"),
                op != TeamOp.APPLY && op != TeamOp.ACCEPT,
                () -> send(op, own ? null : target.id)));
    }

    private ModularPanel nameDialog() {
        MiaoTextField input = new MiaoTextField(skin, view.name, "", null);
        input.setMaxLength(16)
            .setFocusOnGuiOpen(true)
            .name("team_name")
            .pos(10, 52)
            .size(216, 18);
        TeamOp op = view.listed ? TeamOp.RENAME : TeamOp.CREATE;
        int[] rgb = { view.color };
        ModularPanel panel = MiaoTemplates.createConfirmDialog(
            skin,
            tr(view.listed ? "rename" : "create"),
            tr("nameHint"),
            tr("confirm"),
            false,
            () -> TeamScreen.send(
                op,
                null,
                input.getText()
                    .trim(),
                null,
                rgb[0]));
        for (IWidget widget : panel.getChildren()) {
            if ("confirm_ok".equals(widget.getName()) && widget instanceof MiaoButton) {
                ((MiaoButton) widget).availableIf(
                    () -> !input.getText()
                        .trim()
                        .isEmpty());
            }
        }
        panel.child(input);
        TeamIcon.nameColor(panel, rgb);
        return panel;
    }

    private void send(TeamOp op, UUID target) {
        TeamScreen.send(op, target, "", null);
    }

    private void footer() {
        IWidget status = MiaoDraw.canvas((ctx, a, b, wt) -> {
            boolean error = view.broken || !feedback.isEmpty() && !"ok".equals(view.feedback);
            int color = error ? ink.statusError() : feedback.isEmpty() ? GOLD : MINT;
            icon(ctx, wt, error ? "warn" : feedback.isEmpty() ? "bell" : "check", 1, 2, color);
            String line = view.broken ? tr("broken") : feedback.isEmpty() ? inbox : feedback;
            text(line, 15, 2, a - 17, color);
        });
        MiaoBadge badge = new MiaoBadge(skin, () -> online, () -> StatusTone.ONLINE);
        shell.statusBar()
            .child(status)
            .child(badge)
            .layout((width, high) -> {
                place(status, 0, 0, width - 98, high);
                place(badge, width - 90, 0, 90, high);
            });
    }
}
