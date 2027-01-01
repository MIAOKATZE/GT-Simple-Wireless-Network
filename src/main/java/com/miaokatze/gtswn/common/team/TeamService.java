// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.team;

import static com.miaokatze.gtswn.common.team.TeamData.MAX_GRIDS;
import static com.miaokatze.gtswn.common.team.TeamData.MAX_ROWS;
import static com.miaokatze.gtswn.common.team.TeamData.PIXELS;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import com.miaokatze.gtswn.common.team.TeamData.Grid;
import com.miaokatze.gtswn.common.util.SavedDataUtil;

import gregtech.common.misc.spaceprojects.SpaceProjectManager;

/** One server-thread transaction. Never walk a native chain, and never move an account or its assets. */
@SuppressWarnings("deprecation")
public final class TeamService {

    private final TeamData data;
    private final UUID self;
    private final Map<UUID, String> online;
    private final Function<UUID, String> offlineName;
    private final Map<UUID, List<UUID>> rosters = new HashMap<>();
    private final Set<UUID> broken = new HashSet<>();
    private final UUID root;
    private final Grid own;

    public static TeamView handle(EntityPlayerMP player, TeamAction action) {
        MinecraftServer server = MinecraftServer.getServer();
        World overworld = server.worldServerForDimension(0);
        TeamData data = SavedDataUtil.loadOrCreate(overworld, TeamData.KEY, TeamData.class, TeamData::new);
        Map<UUID, String> online = new HashMap<>();
        Map<UUID, String> hidden = new HashMap<>();
        for (Object object : server.getConfigurationManager().playerEntityList) {
            if (object instanceof EntityPlayerMP p) {
                Map<UUID, String> names = TeamPresentation.visible(player, p) ? online : hidden;
                names.put(p.getUniqueID(), p.getCommandSenderName());
            }
        }
        // Hidden members still belong to the roster, even if the offline profile cache lacks their name.
        return handle(
            data,
            player.getUniqueID(),
            action,
            online,
            id -> hidden.containsKey(id) ? hidden.get(id) : SpaceProjectManager.getPlayerNameFromUUID(id));
    }

    /** Called after a live GT reassignment. A leave followed by an immediate rejoin must not restore privileges. */
    public static void nativeChanged(UUID member, UUID previousRoot) {
        World overworld = DimensionManager.getWorld(0);
        if (overworld == null || overworld.perWorldStorage == null || overworld.isRemote) return;
        TeamData data = (TeamData) overworld.perWorldStorage.loadData(TeamData.class, TeamData.KEY);
        if (data != null) nativeChanged(data, member, previousRoot);
    }

    static void nativeChanged(TeamData data, UUID member, UUID previousRoot) {
        if (member == null) return;
        UUID next = account(member);
        if (next.equals(previousRoot == null ? member : previousRoot)) return;
        // A live GT command moved the last player away. Keep a broken account reserved while anyone still uses it.
        if (data.grids.containsKey(previousRoot) && !SpaceProjectManager.spaceTeams.containsValue(previousRoot)) {
            data.changed(data.grids.remove(previousRoot), true);
        }
        for (Grid grid : data.grids.values()) {
            boolean departed = grid.root.equals(previousRoot);
            boolean arrived = grid.root.equals(next);
            boolean changed = grid.invites.remove(member);
            changed |= grid.requests.remove(member);
            if (departed && (member.equals(grid.captain) || member.equals(grid.root))) {
                grid.transfer(grid.root);
                data.changed(grid, true);
            } else if (changed || departed || arrived) {
                if (departed) grid.admins.remove(member);
                data.changed(grid, false);
            }
        }
    }

    static TeamView handle(TeamData data, UUID self, TeamAction action, Map<UUID, String> online,
        Function<UUID, String> offlineName) {
        TeamService service = new TeamService(data, self, online, offlineName);
        String result = service.apply(action);
        // Native membership or the directory may have changed during the action.
        if ("ok".equals(result)) service = new TeamService(data, self, online, offlineName);
        return service.view(result);
    }

    private TeamService(TeamData data, UUID self, Map<UUID, String> online, Function<UUID, String> offlineName) {
        this.data = data;
        this.self = self;
        this.online = online;
        this.offlineName = offlineName;
        root = account(self);
        own = data.grids.get(root);
        SpaceProjectManager.spaceTeams.forEach((member, leader) -> {
            if (member == null || leader == null) {
                broken.add(member);
                broken.add(leader);
                return;
            }
            rosters.computeIfAbsent(leader, ignored -> new ArrayList<>())
                .add(member);
            if (!leader.equals(SpaceProjectManager.spaceTeams.get(leader))) {
                broken.add(leader);
                broken.add(account(leader));
            }
        });
        for (Grid grid : data.grids.values()) {
            if (!grid.root.equals(SpaceProjectManager.spaceTeams.get(grid.root))) broken.add(grid.root);
        }
        for (Grid grid : data.grids.values()) reconcile(grid);
    }

    /** Also catches externally edited saves and direct writes bypassing GT's command methods. */
    private void reconcile(Grid grid) {
        if (broken.contains(grid.root)) return;
        if (!account(grid.captain).equals(grid.root)) {
            grid.transfer(grid.root);
            data.changed(grid, true);
            return;
        }
        boolean changed = grid.admins.removeIf(id -> id.equals(grid.captain) || !account(id).equals(grid.root));
        changed |= grid.invites.removeIf(id -> !solo(id));
        changed |= grid.requests.removeIf(id -> !solo(id));
        if (changed) data.changed(grid, false);
    }

    private static UUID account(UUID member) {
        UUID id = SpaceProjectManager.spaceTeams.get(member);
        return id == null ? member : id;
    }

    private List<UUID> members(UUID id) {
        return rosters.getOrDefault(id, Collections.singletonList(id));
    }

    private boolean solo(UUID id) {
        return id != null && !broken.contains(id)
            && id.equals(account(id))
            && !data.grids.containsKey(id)
            && members(id).size() == 1;
    }

    private boolean captain() {
        return own != null && own.captain.equals(self);
    }

    private boolean manager() {
        return captain() || own != null && own.admins.contains(self);
    }

    private long revision() {
        if (own != null) return own.version;
        long version = data.directoryVersion;
        for (Grid grid : data.grids.values()) {
            if (grid.invites.contains(self) || grid.requests.contains(self)) version = Math.max(version, grid.version);
        }
        return version;
    }

    private String apply(TeamAction a) {
        if (a == null || a.op == null) return "denied";
        if (a.color != null && (a.op != TeamOp.CREATE && a.op != TeamOp.RENAME || !TeamView.validColor(a.color)))
            return "denied";
        switch (a.op) {
            case OPEN, REFRESH -> {
                return "";
            }
            case ACK -> {
                if (data.readers.add(self)) data.markDirty();
                return "";
            }
            default -> {}
        }
        if (!data.readers.contains(self)) return "read_first";
        if (broken.contains(root)) return "broken";
        if (!root.equals(a.root) || a.revision != revision()) return "stale";
        UUID target = a.target;
        switch (a.op) {
            case CREATE, RENAME -> {
                return nameGrid(a);
            }
            case APPLY, ACCEPT, DECLINE, CANCEL -> {
                return respond(a.op, target);
            }
            case LEAVE -> {
                if (root.equals(self)) return "anchored";
                if (captain()) return "transfer_first";
                return move(self, self);
            }
            case DISBAND -> {
                if (!captain()) return "denied";
                if (members(root).size() != 1) return "solo_required";
                data.grids.remove(root);
                data.changed(own, true);
                return "ok";
            }
            case ICON -> {
                if (!captain()) return "denied";
                if (a.icon == null || a.icon.length != PIXELS) return "invalid_icon";
                own.icon = a.icon.clone();
                data.changed(own, false);
                return "ok";
            }
            default -> {
                if (!manager() || target == null || self.equals(target)) return "denied";
                return manage(a.op, target);
            }
        }
    }

    static boolean validName(String name) {
        return name != null && !name.isEmpty()
            && name.length() <= 16
            && name.codePoints()
                .anyMatch(Character::isLetterOrDigit)
            && name.codePoints()
                .allMatch(c -> Character.isLetterOrDigit(c) || " -_·".indexOf(c) >= 0);
    }

    private String nameGrid(TeamAction action) {
        boolean create = action.op == TeamOp.CREATE;
        if (create ? own != null || !self.equals(root) : !captain()) return "denied";
        String name = action.name == null ? "" : action.name.trim();
        if (!validName(name)) return "invalid_name";
        for (Grid grid : data.grids.values()) {
            if (grid != own && name.equalsIgnoreCase(grid.name)) return "duplicate_name";
        }
        Grid grid = own;
        if (create) {
            if (data.grids.size() >= MAX_GRIDS || members(root).size() > MAX_ROWS) return "full";
            if (action.icon != null && action.icon.length != PIXELS) return "invalid_icon";
            SpaceProjectManager.checkOrCreateTeam(root); // putInTeam assumes an initialized root
            grid = new Grid(root, name, action.icon == null ? new int[PIXELS] : action.icon);
            data.grids.put(root, grid);
        } else {
            grid.name = name;
        }
        if (action.color != null) grid.color = action.color;
        data.changed(grid, true);
        return "ok";
    }

    private String respond(TeamOp op, UUID target) {
        Grid grid = data.grids.get(target);
        if (grid == null || broken.contains(target)) return "unavailable";
        if (!solo(self)) return "solo_required";
        switch (op) {
            case APPLY -> {
                if (grid.requests.size() >= MAX_ROWS || members(target).size() >= MAX_ROWS) return "full";
                if (grid.invites.contains(self) || !grid.requests.add(self)) return "unavailable";
            }
            case CANCEL -> {
                if (!grid.requests.remove(self)) return "unavailable";
            }
            case ACCEPT -> {
                if (!grid.invites.contains(self)) return "unavailable";
                return move(self, target);
            }
            case DECLINE -> {
                if (!grid.invites.remove(self)) return "unavailable";
            }
            default -> {
                return "denied";
            }
        }
        data.changed(grid, false);
        return "ok";
    }

    private String manage(TeamOp op, UUID target) {
        switch (op) {
            case INVITE -> {
                if (!solo(target) || !online.containsKey(target)) return "unavailable";
                if (own.invites.size() >= MAX_ROWS || members(root).size() >= MAX_ROWS) return "full";
                if (own.requests.contains(target) || !own.invites.add(target)) return "unavailable";
            }
            case APPROVE -> {
                if (!own.requests.contains(target) || !solo(target)) return "unavailable";
                return move(target, root);
            }
            case REJECT -> {
                if (!own.requests.remove(target)) return "unavailable";
            }
            default -> {
                if (!account(target).equals(root) || target.equals(own.captain)) return "denied";
                if (op == TeamOp.KICK) {
                    if (root.equals(target)) return "anchored";
                    if (!captain() && own.admins.contains(target)) return "denied";
                    return move(target, target);
                }
                if (!captain()) return "denied";
                switch (op) {
                    case PROMOTE -> {
                        if (own.admins.size() >= MAX_ROWS) return "full";
                        if (!own.admins.add(target)) return "unavailable";
                    }
                    case DEMOTE -> {
                        if (!own.admins.remove(target)) return "unavailable";
                    }
                    case TRANSFER -> own.transfer(target);
                    default -> {
                        return "denied";
                    }
                }
            }
        }
        data.changed(own, op == TeamOp.TRANSFER);
        return "ok";
    }

    private String move(UUID member, UUID destination) {
        if (!member.equals(destination) && members(destination).size() >= MAX_ROWS) return "full";
        UUID previous = account(member);
        long sequence = data.sequence;
        SpaceProjectManager.putInTeam(member, destination);
        // Keep our own changes correct even if GT command observation is unavailable.
        if (sequence == data.sequence) nativeChanged(data, member, previous);
        return "ok";
    }

    private String name(UUID id) {
        String name = online.get(id);
        if (name == null) name = offlineName.apply(id);
        if (name == null || name.isEmpty() || "ERROR_NULL_PROFILE".equals(name)) return id.toString()
            .substring(0, 8);
        return name;
    }

    private TeamView.Person person(UUID id) {
        return new TeamView.Person(
            id,
            name(id),
            online.containsKey(id),
            own != null && own.admins.contains(id),
            own != null && own.invites.contains(id));
    }

    private TeamView view(String feedback) {
        TeamView view = new TeamView();
        view.self = self;
        view.root = root;
        view.captain = own == null ? root : own.captain;
        view.acknowledged = data.readers.contains(self);
        view.broken = broken.contains(root);
        view.listed = own != null;
        view.feedback = feedback.isEmpty() && view.broken ? "broken" : feedback;
        view.revision = revision();
        if (own != null) {
            view.name = own.name;
            view.color = own.color;
            view.icon = own.icon.clone();
        }
        for (UUID id : members(root)) {
            if (view.members.size() == MAX_ROWS) break;
            view.members.add(person(id));
        }
        Comparator<TeamView.Person> byName = Comparator.comparing(p -> p.name, String.CASE_INSENSITIVE_ORDER);
        view.members.sort(
            Comparator.<TeamView.Person>comparingInt(p -> p.id.equals(view.captain) ? 0 : p.admin ? 1 : 2)
                .thenComparing(byName));
        if (manager() && !view.broken) {
            for (UUID id : own.requests) view.requests.add(person(id));
            for (UUID id : online.keySet()) {
                if (view.players.size() == MAX_ROWS) break;
                if (solo(id) && !own.requests.contains(id)) view.players.add(person(id));
            }
            view.players.sort(byName);
        }
        for (Grid grid : data.grids.values()) {
            if (broken.contains(grid.root)) continue;
            List<UUID> people = members(grid.root);
            int active = 0;
            for (UUID id : people) if (online.containsKey(id)) active++;
            view.grids.add(
                new TeamView.Grid(
                    grid.root,
                    grid.name,
                    name(grid.captain),
                    people.size(),
                    active,
                    grid.invites.contains(self),
                    grid.requests.contains(self),
                    grid.icon.clone(),
                    grid.captain,
                    grid.color));
        }
        view.grids.sort(
            Comparator.<TeamView.Grid>comparingInt(g -> g.invited ? 0 : g.root.equals(root) ? 1 : 2)
                .thenComparing(g -> g.name, String.CASE_INSENSITIVE_ORDER));
        return view;
    }
}
