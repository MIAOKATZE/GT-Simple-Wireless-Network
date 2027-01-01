// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.team;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A single player's snapshot. Membership is read from GT, never persisted here. */
public final class TeamView {

    public static final int DEFAULT_COLOR = 0x6cdeff;

    public static boolean validColor(int color) {
        return (color & 0xff000000) == 0;
    }

    public UUID self, root, captain;
    public long revision;
    public boolean acknowledged, broken, listed;
    public String name = "", feedback = "";
    public int color = DEFAULT_COLOR;
    public int[] icon = new int[256];
    public final List<Person> members = new ArrayList<>(), players = new ArrayList<>(), requests = new ArrayList<>();
    public final List<Grid> grids = new ArrayList<>();

    public static final class Person {

        public final UUID id;
        public final String name;
        public final boolean online, admin, invited;

        public Person(UUID id, String name, boolean online, boolean admin, boolean invited) {
            this.id = id;
            this.name = name;
            this.online = online;
            this.admin = admin;
            this.invited = invited;
        }
    }

    public static final class Grid {

        public final UUID root, captainId;
        public final String name, captain;
        public final int count, online, color;
        public final boolean invited, applied;
        public final int[] icon;

        public Grid(UUID root, String name, String captain, int count, int online, boolean invited, boolean applied,
            int[] icon) {
            this(root, name, captain, count, online, invited, applied, icon, null, DEFAULT_COLOR);
        }

        public Grid(UUID root, String name, String captain, int count, int online, boolean invited, boolean applied,
            int[] icon, UUID captainId, int color) {
            this.root = root;
            this.captainId = captainId;
            this.color = color;
            this.name = name;
            this.captain = captain;
            this.count = count;
            this.online = online;
            this.invited = invited;
            this.applied = applied;
            this.icon = icon;
        }
    }
}
