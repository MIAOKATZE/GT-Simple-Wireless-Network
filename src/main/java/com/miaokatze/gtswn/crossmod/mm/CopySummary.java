// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.mm;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;

/** Server-thread MM batch receipts keyed by real task identity. No MM classes are linked from this helper. */
public final class CopySummary {

    private static final Tracker<EntityPlayer, Object> TRACKER = new Tracker<>(new WeakHashMap<>());

    private CopySummary() {}

    public static Batch begin(EntityPlayer player, Object task) {
        if (!isServerPlayer(player) || task == null) return null;
        return TRACKER.begin(player, task, player::addChatMessage);
    }

    public static void finish(EntityPlayer player, Object task, boolean completed) {
        if (player == null || task == null) return;
        TRACKER.finish(player, task, completed, isServerPlayer(player) ? player::addChatMessage : null);
    }

    public static void clear() {
        TRACKER.clear();
    }

    public static int activeCount() {
        return TRACKER.activeCount();
    }

    public static void linkInstalled(EntityPlayer player, TileEntity target, int side, int tubesConsumed) {
        Batch batch = TRACKER.active(player);
        if (batch != null && target != null) batch.installed(key(target, side), false, tubesConsumed);
    }

    public static void linkFailed(EntityPlayer player, TileEntity target, int side, boolean missingMaterial) {
        Batch batch = TRACKER.active(player);
        if (batch != null && target != null) batch.failed(key(target, side), false, missingMaterial);
    }

    public static void incorporationInstalled(EntityPlayer player, TileEntity target, int anchorsConsumed) {
        Batch batch = TRACKER.active(player);
        if (batch != null && target != null) batch.installed(key(target, -1), true, anchorsConsumed);
    }

    public static void incorporationFailed(EntityPlayer player, TileEntity target, boolean missingMaterial) {
        Batch batch = TRACKER.active(player);
        if (batch != null && target != null) batch.failed(key(target, -1), true, missingMaterial);
    }

    public static void refillDeferred(EntityPlayer player, TileEntity target, int side) {
        Batch batch = TRACKER.active(player);
        if (batch != null && target != null) batch.deferred(key(target, side));
    }

    public static void refillCompleted(EntityPlayer player, TileEntity target, int side) {
        Batch batch = TRACKER.active(player);
        if (batch != null && target != null) batch.refilled(key(target, side));
    }

    public static void quantumNodeRestored(EntityPlayer player, TileEntity target) {
        Batch batch = TRACKER.active(player);
        if (batch != null && target != null) batch.nodeRestored(key(target, -1));
    }

    public static void coverConfigured(EntityPlayer player, TileEntity target, int side) {
        Batch batch = TRACKER.active(player);
        if (batch != null && target != null) batch.configured(key(target, side));
    }

    /** Task-identity-scoped batch lifecycle tracker shared by direct PendingBuild and scheduled FSMBuild routes. */
    static final class Tracker<P, T> {

        private final Map<P, Active<T>> active;

        Tracker(Map<P, Active<T>> active) {
            this.active = active;
        }

        Batch begin(P player, T task, Consumer<IChatComponent> sink) {
            if (player == null || task == null) return null;
            Active<T> previous = active.get(player);
            if (previous != null) {
                if (previous.task == task) return previous.batch;
                active.remove(player);
                emit(previous.batch, false, sink);
            }
            Batch batch = new Batch();
            active.put(player, new Active<>(task, batch));
            return batch;
        }

        boolean finish(P player, T task, boolean completed, Consumer<IChatComponent> sink) {
            if (player == null || task == null) return false;
            Active<T> current = active.get(player);
            if (current == null || current.task != task) return false;
            active.remove(player);
            emit(current.batch, completed, sink);
            return true;
        }

        Batch active(P player) {
            Active<T> current = player == null ? null : active.get(player);
            return current == null ? null : current.batch;
        }

        void clear() {
            active.clear();
        }

        int activeCount() {
            return active.size();
        }

        private static void emit(Batch batch, boolean completed, Consumer<IChatComponent> sink) {
            IChatComponent receipt = batch.finish(completed);
            if (receipt != null && sink != null) sink.accept(receipt);
        }

        static final class Active<T> {

            final T task;
            final Batch batch;

            Active(T task, Batch batch) {
                this.task = task;
                this.batch = batch;
            }
        }
    }

    private static boolean isServerPlayer(EntityPlayer player) {
        return player != null && player.worldObj != null && !player.worldObj.isRemote;
    }

    private static Target key(TileEntity tile, int side) {
        int dimension = tile.getWorldObj() == null ? 0 : tile.getWorldObj().provider.dimensionId;
        return new Target(dimension, tile.xCoord, tile.yCoord, tile.zCoord, side);
    }

    /** Pure receipt ledger; repeated apply attempts never count another purchase or another error. */
    public static final class Batch {

        private final Map<Target, Result> links = new HashMap<>();
        private final Map<Target, Result> incorporations = new HashMap<>();
        private final Set<Target> deferred = new HashSet<>();
        private final Set<Target> nodes = new HashSet<>();
        private final Set<Target> configurations = new HashSet<>();
        private boolean finished;

        void installed(Target target, boolean incorporation, int consumed) {
            if (finished) return;
            Map<Target, Result> results = incorporation ? incorporations : links;
            Result old = results.get(target);
            if (old == null || !old.success) results.put(target, new Result(true, false, Math.max(0, consumed)));
        }

        void failed(Target target, boolean incorporation, boolean missingMaterial) {
            if (finished) return;
            Map<Target, Result> results = incorporation ? incorporations : links;
            Result old = results.get(target);
            if (old == null || !old.success) results.put(target, new Result(false, missingMaterial, 0));
        }

        void deferred(Target target) {
            if (!finished) deferred.add(target);
        }

        void refilled(Target target) {
            if (!finished) deferred.remove(target);
        }

        void nodeRestored(Target target) {
            if (!finished) nodes.add(target);
        }

        void configured(Target target) {
            if (!finished) configurations.add(target);
        }

        Counts counts() {
            Counts counts = new Counts();
            for (Result result : links.values()) {
                if (result.success) {
                    counts.links++;
                    counts.tubes += result.consumed;
                } else if (result.missingMaterial) counts.missingTubes++;
                else counts.linkFailures++;
            }
            for (Result result : incorporations.values()) {
                if (result.success) {
                    counts.incorporations++;
                    counts.anchors += result.consumed;
                } else if (result.missingMaterial) counts.missingAnchors++;
                else counts.incorporationFailures++;
            }
            counts.deferred = deferred.size();
            counts.nodes = nodes.size();
            for (Target target : configurations) {
                Result link = links.get(target);
                if (link == null || !link.success) counts.configurations++;
            }
            return counts;
        }

        IChatComponent finish(boolean completed) {
            if (finished) return null;
            finished = true;
            Counts counts = counts();
            if (links.isEmpty() && incorporations.isEmpty()
                && deferred.isEmpty()
                && nodes.isEmpty()
                && configurations.isEmpty()) return null;
            IChatComponent message = new ChatComponentTranslation(
                completed ? "gtswn.chat.mm.processed" : "gtswn.chat.mm.stopped");
            if (counts.links > 0) append(message, "links", counts.links, counts.tubes);
            if (counts.incorporations > 0) append(message, "incorporations", counts.incorporations, counts.anchors);
            if (counts.nodes > 0) append(message, "nodes", counts.nodes);
            if (counts.configurations > 0) append(message, "configured", counts.configurations);
            if (counts.missingTubes > 0) append(message, "missing_tubes", counts.missingTubes);
            if (counts.missingAnchors > 0) append(message, "missing_anchors", counts.missingAnchors);
            if (counts.linkFailures > 0) append(message, "link_failed", counts.linkFailures);
            if (counts.incorporationFailures > 0) append(message, "incorporation_failed", counts.incorporationFailures);
            if (counts.deferred > 0) append(message, "refill_deferred", counts.deferred);
            return message;
        }

        private static void append(IChatComponent message, String suffix, Object... args) {
            message.appendSibling(new ChatComponentTranslation("gtswn.chat.mm." + suffix, args));
        }
    }

    static final class Counts {

        int links, tubes, incorporations, anchors, missingTubes, missingAnchors, linkFailures, incorporationFailures,
            deferred, nodes, configurations;
    }

    private static final class Result {

        final boolean success, missingMaterial;
        final int consumed;

        Result(boolean success, boolean missingMaterial, int consumed) {
            this.success = success;
            this.missingMaterial = missingMaterial;
            this.consumed = consumed;
        }
    }

    static final class Target {

        final int dimension, x, y, z, side;

        Target(int dimension, int x, int y, int z, int side) {
            this.dimension = dimension;
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Target target)) return false;
            return dimension == target.dimension && x == target.x
                && y == target.y
                && z == target.z
                && side == target.side;
        }

        @Override
        public int hashCode() {
            return ((((dimension * 31 + x) * 31 + y) * 31 + z) * 31 + side);
        }
    }
}
