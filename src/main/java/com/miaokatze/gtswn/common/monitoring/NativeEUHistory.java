// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.monitoring;

import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.miaokatze.gtswn.common.util.EUDataSet;

/** MTE local-rate history provenance. Preserves old/legacy windows instead of joining different accounts. */
public final class NativeEUHistory {

    public static final int MAX_ARCHIVES = 64;
    private String source = "";
    private NBTTagList archives = new NBTTagList();
    private boolean continuityPaused;

    /** False means the preservation quota is full: caller must not append a new source to the old window. */
    public boolean bind(String token, EUDataSet active) {
        if (continuityPaused || token == null || token.isEmpty()) return false;
        if (token.equals(source)) return true;
        if (!active.isEmpty()) {
            if (archives.tagCount() >= MAX_ARCHIVES) return false;
            NBTTagCompound archive = new NBTTagCompound();
            archive.setString("source", source.isEmpty() ? "legacy-unverified" : source);
            active.saveToNBT(archive, "history");
            archives.appendTag(archive);
        }
        active.clear();
        source = token;
        return true;
    }

    /** Persistent realm/account identity, deliberately independent of the HUD/cache runtime epoch. */
    public boolean bindDurable(UUID realm, UUID account, EUDataSet active) {
        return realm != null && account != null && bind("account:" + realm + ":" + account, active);
    }

    /** A genuine clock rollback preserves the old window in a bounded FIFO ring without bricking continuity. */
    public boolean breakClockContinuity(EUDataSet active) {
        continuityPaused = false;
        if (active == null) return false;
        if (!active.isEmpty()) {
            while (archives.tagCount() >= MAX_ARCHIVES) {
                archives.removeTag(0);
            }
            NBTTagCompound archive = new NBTTagCompound();
            archive.setString("source", source.isEmpty() ? "legacy-unverified" : source);
            archive.setString("boundary", "clock-rollback");
            active.saveToNBT(archive, "history");
            archives.appendTag(archive);
        }
        active.clear();
        return true;
    }

    public void write(NBTTagCompound tag) {
        tag.setString("nativeEUSource", source);
        tag.setBoolean("nativeEUContinuityPaused", continuityPaused);
        tag.setTag("nativeEUHistoryArchives", archives.copy());
    }

    public void read(NBTTagCompound tag) {
        source = tag.getString("nativeEUSource");
        // Legacy saves that hit the old archive cap may have persisted nativeEUContinuityPaused=true; self-heal.
        continuityPaused = false;
        archives = (NBTTagList) tag.getTagList("nativeEUHistoryArchives", 10)
            .copy();
        while (archives.tagCount() > MAX_ARCHIVES) {
            archives.removeTag(0);
        }
    }

    public String source() {
        return source;
    }

    public int archiveCount() {
        return archives.tagCount();
    }
}
