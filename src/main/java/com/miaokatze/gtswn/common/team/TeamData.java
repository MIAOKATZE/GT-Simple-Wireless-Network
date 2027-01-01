// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.team;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.util.Constants;

/** Overworld directory keyed by native GT account. Membership and balances live exclusively in GT. */
public final class TeamData extends WorldSavedData {

    static final String KEY = "gtswn_wireless_teams";
    static final int MAX_GRIDS = 1024;
    static final int MAX_ROWS = 4096;
    static final int PIXELS = 16 * 16;

    final Set<UUID> readers = new LinkedHashSet<>();
    final Map<UUID, Grid> grids = new LinkedHashMap<>();
    long sequence;
    long directoryVersion;

    static final class Grid {

        final UUID root;
        UUID captain;
        final Set<UUID> admins = new LinkedHashSet<>();
        final Set<UUID> invites = new LinkedHashSet<>();
        final Set<UUID> requests = new LinkedHashSet<>();
        String name;
        int color = TeamView.DEFAULT_COLOR;
        int[] icon;
        long version;

        Grid(UUID root, String name, int[] icon) {
            this.root = root;
            this.captain = root;
            this.name = name;
            this.icon = icon.clone();
        }

        void transfer(UUID next) {
            captain = next;
            admins.clear();
            invites.clear();
            requests.clear();
        }
    }

    public TeamData(String name) {
        super(name);
    }

    void changed(Grid grid, boolean directory) {
        grid.version = ++sequence;
        if (directory) directoryVersion = sequence;
        markDirty();
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        tag.setLong("Sequence", sequence);
        tag.setLong("Directory", directoryVersion);
        writeIds(tag, "Readers", readers);
        NBTTagList list = new NBTTagList();
        for (Grid grid : grids.values()) {
            NBTTagCompound row = new NBTTagCompound();
            row.setString("Root", grid.root.toString());
            row.setString("Captain", grid.captain.toString());
            row.setString("Name", grid.name);
            row.setInteger("Color", grid.color);
            row.setIntArray("Icon", grid.icon.clone());
            row.setLong("Version", grid.version);
            writeIds(row, "Admins", grid.admins);
            writeIds(row, "Invites", grid.invites);
            writeIds(row, "Requests", grid.requests);
            list.appendTag(row);
        }
        tag.setTag("Grids", list);
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        readers.clear();
        grids.clear();
        sequence = tag.getLong("Sequence");
        directoryVersion = tag.getLong("Directory");
        readIds(tag, "Readers", readers, Integer.MAX_VALUE);
        NBTTagList list = tag.getTagList("Grids", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount() && grids.size() < MAX_GRIDS; i++) {
            NBTTagCompound row = list.getCompoundTagAt(i);
            UUID root = parse(row.getString("Root"));
            String name = row.getString("Name");
            if (root == null || !TeamService.validName(name) || grids.containsKey(root)) continue;
            int[] icon = row.getIntArray("Icon");
            Grid grid = new Grid(root, name, icon.length == PIXELS ? icon : new int[PIXELS]);
            if (row.hasKey("Color", Constants.NBT.TAG_INT) && TeamView.validColor(row.getInteger("Color")))
                grid.color = row.getInteger("Color");
            grid.version = row.getLong("Version");
            UUID captain = parse(row.getString("Captain"));
            if (captain != null) {
                grid.captain = captain;
                readIds(row, "Admins", grid.admins, MAX_ROWS);
                readIds(row, "Invites", grid.invites, MAX_ROWS);
                readIds(row, "Requests", grid.requests, MAX_ROWS);
            }
            grids.put(root, grid);
        }
    }

    private static void writeIds(NBTTagCompound tag, String key, Set<UUID> ids) {
        NBTTagList list = new NBTTagList();
        for (UUID id : ids) list.appendTag(new NBTTagString(id.toString()));
        tag.setTag(key, list);
    }

    private static void readIds(NBTTagCompound tag, String key, Set<UUID> ids, int limit) {
        NBTTagList list = tag.getTagList(key, Constants.NBT.TAG_STRING);
        for (int i = 0; i < list.tagCount() && ids.size() < limit; i++) {
            UUID id = parse(list.getStringTagAt(i));
            if (id != null) ids.add(id);
        }
    }

    private static UUID parse(String value) {
        if (value.length() != 36) return null;
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }
}
