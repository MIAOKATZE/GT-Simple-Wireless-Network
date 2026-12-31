package com.miaokatze.gtswn.crossmod.bq;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import betterquesting.api.questing.IQuestLine;
import betterquesting.api.properties.NativeProps;
import betterquesting.api.storage.BQ_Settings;
import betterquesting.api.utils.NBTConverter;
import betterquesting.handlers.SaveLoadHandler;
import betterquesting.questing.QuestDatabase;
import betterquesting.questing.QuestInstance;
import betterquesting.questing.QuestLine;
import betterquesting.questing.QuestLineDatabase;
import betterquesting.questing.QuestLineEntry;
import betterquesting.questing.tasks.TaskRegistry;
import bq_standard.tasks.TaskCheckbox;
import bq_standard.tasks.factory.FactoryTaskCheckbox;

/** Native BQ completion/claim/task recovery through the complete production inject entry point. */
public final class BqProgressRecoveryRegression {

    private static final long HIGH = 0x4754574e00000000L;
    private static final UUID QUEST = new UUID(HIGH, 1);
    private static final UUID UNLISTED = new UUID(HIGH, 99);
    private static final UUID FOREIGN = new UUID(12, 34);
    private static final UUID PLAYER = new UUID(123, 456);
    private static final String STAMP = "gtswn-injected.json";
    private static final String JOURNAL = "gtswn-definition-commit.json";
    private static final String DATABASE = "QuestDatabase.json";
    private static final String CHAPTER_NAME = "§3Wireless grid§r";
    private static final String CHAPTER_DESCRIPTION = "Place a monitor first.";
    private static final int ENTRY_X = 96;
    private static Path work;
    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        work = Paths.get(args[0]);
        try {
            net.minecraft.init.Bootstrap.func_151354_b();
            TaskRegistry.INSTANCE.register(FactoryTaskCheckbox.INSTANCE);
            TaskRegistry.INSTANCE.register(bq_standard.tasks.factory.FactoryTaskRetrieval.INSTANCE);
            TaskRegistry.INSTANCE.register(bq_standard.tasks.factory.FactoryTaskCrafting.INSTANCE);
            // The fixture runs the real verifier explicitly after native saveConfig completes.
            setInjectorField("verifierRegistered", true);
            BqCompat.detect();
            writeResources();
            recreate(false);
            recreate(true);
            precedence(false);
            precedence(true);
            retained(false, false);
            retained(true, false);
            retained(false, true);
            retained(true, true);
            unrelated(FOREIGN, false);
            unrelated(FOREIGN, true);
            unrelated(UNLISTED, false);
            mixedUnknown();
            fresh();
            chapterOrder();
            sameVersionDefinitionUpgrade();
            packSafety();
            recoverySummary();
            migration(true);
            migration(false);
            partialOnly("checkbox");
            partialOnly("retrieval");
            partialOnly("crafting");
            check("server-start injection never broadcasts, including skip and recovery passes",
                betterquesting.network.handlers.NetSettingSync.sends == 0
                    && betterquesting.network.handlers.NetQuestSync.sends == 0
                    && betterquesting.network.handlers.NetChapterSync.sends == 0);
            System.out.println("RESULT checks=" + checks + " failures=" + failures);
            if (failures != 0) throw new AssertionError(failures + " recovery contract failures");
        } finally {
            betterquesting.api2.utils.BQThreadedIO.INSTANCE.shutdown();
            betterquesting.api2.utils.BQThreadedIO.DISK_IO.shutdown();
        }
    }

    private static void recoverySummary() throws Exception {
        reset("summary-no-records"); QuestDatabase.INSTANCE.put(QUEST, definition());
        java.util.Set<UUID> targets = java.util.Collections.singleton(QUEST);
        com.miaokatze.miaokatzecore.api.bq.QuestProgressRecovery.Summary stats =
            com.miaokatze.miaokatzecore.api.bq.QuestProgressRecovery.restore(BQ_Settings.curWorldDir, targets);
        check("new world summary has no missing-file failures", stats.rebuiltQuests == 1 && stats.scannedFiles() == 0
            && stats.matchedRecords() == 0 && stats.restoredUsers() == 0 && stats.parseFailures() == 0);
        seed(QUEST, true); writeProgress("QuestProgress.backup.json"); current().resetUser(PLAYER, true);
        stats = com.miaokatze.miaokatzecore.api.bq.QuestProgressRecovery.restore(BQ_Settings.curWorldDir, targets);
        check("stale backup is never a recovery source", !current().isComplete(PLAYER) && stats.scannedFiles() == 0);
        writeWorld(playerFile(), "{malformed"); Map<Path, byte[]> disk = snapshotDisk();
        stats = com.miaokatze.miaokatzecore.api.bq.QuestProgressRecovery.restore(BQ_Settings.curWorldDir, targets);
        check("parse failure appears once in summary and files stay untouched", stats.scannedFiles() == 1 && stats.parseFailures() == 1 && diskEquals(disk));
        seed(QUEST, true); writeProgress(playerFile()); current().resetUser(PLAYER, true);
        stats = com.miaokatze.miaokatzecore.api.bq.QuestProgressRecovery.restore(BQ_Settings.curWorldDir, targets);
        check("native typed UUID progress yields exact recovery summary", stats.scannedFiles() == 1 && stats.matchedRecords() == 1
            && stats.restoredUsers() == 1 && stats.parseFailures() == 0 && completeAndClaimed(current()));
        NBTTagCompound root = new NBTTagCompound();
        NBTTagList entries = QuestDatabase.INSTANCE.writeProgressToNBT(new NBTTagList(), null);
        NBTTagCompound unrelated = new NBTTagCompound(); unrelated.setInteger("questID", 42); entries.appendTag(unrelated);
        root.setTag("questProgress", entries);
        writeWorld(playerFile(), NBTConverter.NBTtoJSON_Compound(root, new JsonObject(), true).toString()); current().resetUser(PLAYER, true);
        stats = com.miaokatze.miaokatzecore.api.bq.QuestProgressRecovery.restore(BQ_Settings.curWorldDir, targets);
        check("unrelated legacy integer record does not block native UUID recovery", completeAndClaimed(current())
            && stats.matchedRecords() == 1 && stats.parseFailures() == 0);
    }

    private static void packSafety() throws Exception {
        for (String missing : new String[] { "quest.json", "entry.json", "line.json" }) {
            reset("missing-" + missing); writeResources(); seed(QUEST, true);
            betterquesting.questing.QuestLine line = new betterquesting.questing.QuestLine();
            line.put(QUEST, new betterquesting.questing.QuestLineEntry(new NBTTagCompound()));
            QuestLineDatabase.INSTANCE.put(new UUID(HIGH, 1), line);
            QuestInstance prior = current();
            writeWorld("gtswn-injected.json", "{\"version\":\"older\"}");
            Files.delete(work.resolve("resources/" + missing));
            BqQuestInjector.inject();
            check("missing " + missing + " leaves quest, line and old stamp intact", current() == prior
                && line.get(QUEST) != null && !stampCurrent());
        }
        writeResources(); reset("foreign-entry"); seed(QUEST, true); QuestInstance foreign = seed(FOREIGN, true);
        betterquesting.questing.QuestLine line = new betterquesting.questing.QuestLine();
        line.put(FOREIGN, new betterquesting.questing.QuestLineEntry(new NBTTagCompound()));
        QuestLineDatabase.INSTANCE.put(new UUID(HIGH, 1), line); BqQuestInjector.inject();
        check("foreign quest and entry survive owned-line pruning", QuestDatabase.INSTANCE.get(FOREIGN) == foreign && line.get(FOREIGN) != null);
        reset("cross-line"); seed(QUEST, true); QuestInstance shared = seed(UNLISTED, true);
        line = new betterquesting.questing.QuestLine(); line.put(UNLISTED, new betterquesting.questing.QuestLineEntry(new NBTTagCompound()));
        QuestLineDatabase.INSTANCE.put(new UUID(HIGH, 1), line);
        betterquesting.questing.QuestLine other = new betterquesting.questing.QuestLine();
        other.put(UNLISTED, new betterquesting.questing.QuestLineEntry(new NBTTagCompound()));
        QuestLineDatabase.INSTANCE.put(FOREIGN, other); BqQuestInjector.inject();
        check("cross-line reference preserves global quest and progress", QuestDatabase.INSTANCE.get(UNLISTED) == shared
            && shared.isComplete(PLAYER) && line.get(UNLISTED) == null && other.get(UNLISTED) != null);
        writeResources();
    }

    private static void recreate(boolean legacy) throws Exception {
        String name = legacy ? "aggregate-only" : "per-player";
        reset(name);
        seed(QUEST, true);
        writeProgress(legacy ? "QuestProgress.json" : playerFile());
        current().resetUser(PLAYER, true);
        nativeLoadProgress();
        // BQ 3.8.96 loads per-player files on demand. Core migrates aggregate files during injection.
        check(name + " initial native completion and claim", completeAndClaimed(current()) == !legacy);
        check(name + " initial native checkbox progress", checkbox(current()).isComplete(PLAYER) == !legacy);
        nativeDefaultReload(false);
        check(name + " definition really absent during defaults window", QuestDatabase.INSTANCE.get(QUEST) == null);
        Map<Path, byte[]> disk = snapshotDisk();
        BqQuestInjector.inject();
        check(name + " recovered completion and serialized claim", completeAndClaimed(current()));
        check(name + " recovered native checkbox progress", checkbox(current()).isComplete(PLAYER));
        check(name + " same-version stamp and all progress bytes unchanged", diskEquals(disk));
        QuestInstance same = current();
        same.resetUser(PLAYER, true);
        BqQuestInjector.inject();
        check(name + " second inject keeps same definition and newer live reset", current() == same && !same.isComplete(PLAYER));
        check(name + " second inject does not rewrite saved files", diskEquals(disk));
    }

    private static void precedence(boolean perPlayerClaimed) throws Exception {
        reset("precedence-" + perPlayerClaimed);
        seed(QUEST, !perPlayerClaimed);
        writeProgress("QuestProgress.json");
        seed(QUEST, perPlayerClaimed);
        writeProgress(playerFile());
        current().resetUser(PLAYER, true);
        nativeLoadProgress();
        check("native per-player precedence " + perPlayerClaimed, claimed(current()) == perPlayerClaimed);
        nativeDefaultReload(false);
        Map<Path, byte[]> disk = snapshotDisk();
        BqQuestInjector.inject();
        check("recovery matches native per-player precedence " + perPlayerClaimed,
            current().isComplete(PLAYER) && claimed(current()) == perPlayerClaimed);
        check("precedence preserves saved files " + perPlayerClaimed, diskEquals(disk));
    }

    /** Native default reload retains its in-memory snapshot; stale disk is not authoritative afterward. */
    private static void retained(boolean reset, boolean refresh) throws Exception {
        String name = "retained-" + (reset ? "reset" : "claim") + "-refresh-" + refresh;
        reset(name);
        seed(QUEST, reset);
        writeProgress(playerFile());
        nativeLoadProgress();
        if (reset) current().resetUser(PLAYER, true);
        else current().setClaimed(PLAYER, 999);
        nativeDefaultReload(true);
        QuestInstance live = current();
        NBTTagCompound before = live.writeProgressToNBT(new NBTTagCompound(), null);
        if (refresh) writeWorld("gtswn-injected.json", "{\"version\":\"older\"}");
        Map<Path, byte[]> disk = snapshotProgressDisk();
        check(name + " native reload retained latest memory state", reset ? !live.isComplete(PLAYER) : claimed(live));
        BqQuestInjector.inject();
        check(name + " inject preserves exact live progress and identity",
            current() == live && before.equals(live.writeProgressToNBT(new NBTTagCompound(), null)));
        check(name + " progress files unchanged", sameBytes(disk, snapshotProgressDisk()));
        if (refresh) {
            nativeSaveDefinitions();
            verifySavedDefinitions();
        }
        check(name + " final stamp current", stampCurrent());
    }

    /** Keep recovery active by removing the listed quest, while a distinct definition survives native reload. */
    private static void unrelated(UUID id, boolean reset) throws Exception {
        String name = "unrelated-" + id + "-reset-" + reset;
        reset(name);
        seed(QUEST, true);
        seed(id, reset);
        writeProgress(playerFile());
        nativeLoadProgress();
        QuestInstance other = (QuestInstance) QuestDatabase.INSTANCE.get(id);
        if (reset) other.resetUser(PLAYER, true);
        else other.setClaimed(PLAYER, 999);
        nativeDefaultReload(false);
        other = (QuestInstance) QuestDatabase.INSTANCE.get(id);
        NBTTagCompound before = other.writeProgressToNBT(new NBTTagCompound(), null);
        Map<Path, byte[]> disk = snapshotDisk();
        BqQuestInjector.inject();
        check(name + " owned recovery still works", completeAndClaimed(current()));
        check(name + " unrelated definition and live progress unchanged",
            QuestDatabase.INSTANCE.get(id) == other && before.equals(other.writeProgressToNBT(new NBTTagCompound(), null)));
        check(name + " saved files unchanged", diskEquals(disk));
    }

    private static void mixedUnknown() throws Exception {
        reset("mixed-unknown");
        seed(QUEST, true);
        seed(FOREIGN, true);
        writeProgress(playerFile());
        QuestDatabase.INSTANCE.clear();
        writeWorld("QuestProgress/ignore.txt", "untouched non-JSON file");
        writeWorld("QuestProgress/broken.json", "not valid JSON");
        Map<Path, byte[]> disk = snapshotDisk();
        BqQuestInjector.inject();
        check("valid per-player progress survives malformed sibling", completeAndClaimed(current()));
        check("foreign saved record does not create a definition", QuestDatabase.INSTANCE.get(FOREIGN) == null);
        check("malformed and unknown files are not rewritten or deleted", diskEquals(disk));
    }

    private static void fresh() throws Exception {
        reset("fresh");
        Files.delete(worldFile(STAMP));
        BqQuestInjector.inject();
        check("fresh no-progress world creates quest without completion", current() != null && !current().isComplete(PLAYER));
        verifySavedDefinitions();
        check("fresh world does not stamp before the native save", !Files.exists(worldFile(STAMP)));
        nativeSaveDefinitions();
        verifySavedDefinitions();
        check("fresh no-progress world publishes current stamp", stampCurrent());
    }

    private static void chapterOrder() throws Exception {
        reset("misplaced-chapters");
        writeWorld(STAMP, "{\"version\":\"test-old\"}");
        QuestInstance retained = seed(QUEST, true);
        UUID research = new UUID(0x4754535200000000L, 1);
        UUID blueprint = new UUID(0x47544d4200000000L, 1);
        UUID other = new UUID(13, 35);
        QuestLineDatabase db = QuestLineDatabase.INSTANCE;
        for (UUID id : Arrays.asList(FOREIGN, blueprint, other, QUEST)) {
            db.put(id, new QuestLine());
            db.getOrderIndex(id);
        }
        IQuestLine foreignLine = db.get(FOREIGN);
        IQuestLine blueprintLine = db.get(blueprint);
        writeProgress(playerFile());
        Map<Path, byte[]> progress = snapshotProgressDisk();
        for (int pass = 1; pass <= 2; pass++) {
            BqQuestInjector.inject();
            int start = pass == 1 ? 0 : 1;
            check("Core orders wireless before blueprint and preserves unrelated chapter order, pass " + pass,
                db.getOrderIndex(QUEST) == start && db.getOrderIndex(blueprint) == start + 1
                    && db.getOrderIndex(FOREIGN) == start + 2 && db.getOrderIndex(other) == start + 3);
            if (pass == 1) {
                // Simulate GTSR joining the front after GTSWN took its definition snapshot.
                db.put(research, new QuestLine());
                db.setOrderIndex(research, 0);
                check("later GTSR load shifts wireless before save", db.getOrderIndex(QUEST) == 1);
            }
            check("chapter ordering preserves foreign definitions, progress and reward claim, pass " + pass,
                db.get(FOREIGN) == foreignLine && db.get(blueprint) == blueprintLine && current() == retained
                    && completeAndClaimed(retained) && checkbox(retained).isComplete(PLAYER)
                    && sameBytes(progress, snapshotProgressDisk()));
            nativeSaveDefinitions();
            verifySavedDefinitions();
            check("chapter ordering does not prevent definition commits, pass " + pass,
                stampCurrent() && "COMMITTED".equals(readWorldJson(JOURNAL).get("status").getAsString()));
        }
        reloadSavedWorld();
        check("reopened native save retains chapter order, player progress and claim",
            db.getOrderIndex(research) == 0 && db.getOrderIndex(QUEST) == 1 && db.getOrderIndex(blueprint) == 2
                && db.getOrderIndex(FOREIGN) == 3 && db.getOrderIndex(other) == 4
                && completeAndClaimed(current()) && checkbox(current()).isComplete(PLAYER));
    }

    private static void sameVersionDefinitionUpgrade() throws Exception {
        reset("same-version-definition-revision");
        String legacyStamp = "{\"version\":\"test-same\"}";
        writeWorld(STAMP, legacyStamp);
        QuestInstance oldQuest = seed(QUEST, true);
        oldQuest.setProperty(NativeProps.NAME, "old quest");
        QuestLine oldChapter = new QuestLine();
        oldChapter.setProperty(NativeProps.NAME, "old chapter");
        oldChapter.setProperty(NativeProps.DESC, "old introduction");
        oldChapter.put(QUEST, new QuestLineEntry(48, 72));
        QuestLineDatabase.INSTANCE.put(QUEST, oldChapter);
        writeProgress(playerFile());
        nativeSaveDefinitions();
        byte[] oldDatabase = Files.readAllBytes(worldFile(DATABASE));

        BqQuestInjector.inject();
        check("legacy same-version stamp refreshes definitions, chapter copy and coordinates",
            current() == oldQuest && candidateDefinitions());
        check("same-version refresh retains completion, claim and checkbox progress",
            completeAndClaimed(current()) && checkbox(current()).isComplete(PLAYER));
        verifySavedDefinitions();
        check("stale definitions on disk leave the old stamp and pending journal",
            legacyStamp.equals(readWorld(STAMP)) && "PENDING".equals(readWorldJson(JOURNAL).get("status").getAsString()));

        // BQ's native writer uses this exact temporary path and reports errors without publishing.
        Path blocked = Files.createDirectory(worldFile(DATABASE + ".tmp"));
        Path sentinel = Files.write(blocked.resolve("block-native-save"), new byte[] { 1 });
        nativeSaveDefinitions();
        verifySavedDefinitions();
        check("native save failure cannot acknowledge unsaved revision",
            Arrays.equals(oldDatabase, Files.readAllBytes(worldFile(DATABASE))) && legacyStamp.equals(readWorld(STAMP)));
        Files.delete(sentinel);
        Files.delete(blocked);

        reloadSavedWorld();
        check("restart before successful save sees old definitions and native progress",
            "old quest".equals(current().getProperty(NativeProps.NAME)) && completeAndClaimed(current()));
        BqQuestInjector.inject();
        check("pending journal replays the same revision without losing the native claim",
            candidateDefinitions() && completeAndClaimed(current()) && legacyStamp.equals(readWorld(STAMP)));
        nativeSaveDefinitions();
        verifySavedDefinitions();
        check("native database save commits same-version revision 1 with verified chapter and coordinates",
            stampCurrent() && "COMMITTED".equals(readWorldJson(JOURNAL).get("status").getAsString()));

        reloadSavedWorld();
        check("reopened database contains candidate chapter copy, coordinates and native player progress",
            candidateDefinitions() && completeAndClaimed(current()) && checkbox(current()).isComplete(PLAYER));
        current().setProperty(NativeProps.NAME, "editor name");
        QuestLineDatabase.INSTANCE.get(QUEST).get(QUEST).setPosition(192, 72);
        byte[] committedJournal = Files.readAllBytes(worldFile(JOURNAL));
        BqQuestInjector.inject();
        check("repeated startup on current revision preserves editor changes and player progress",
            "editor name".equals(current().getProperty(NativeProps.NAME))
                && QuestLineDatabase.INSTANCE.get(QUEST).get(QUEST).getPosX() == 192 && completeAndClaimed(current())
                && Arrays.equals(committedJournal, Files.readAllBytes(worldFile(JOURNAL))) && stampCurrent());
    }

    private static boolean candidateDefinitions() {
        IQuestLine chapter = QuestLineDatabase.INSTANCE.get(QUEST);
        return "progress fixture".equals(current().getProperty(NativeProps.NAME))
            && CHAPTER_NAME.equals(chapter.getProperty(NativeProps.NAME))
            && CHAPTER_DESCRIPTION.equals(chapter.getProperty(NativeProps.DESC))
            && chapter.get(QUEST).getPosX() == ENTRY_X;
    }

    private static void nativeSaveDefinitions() throws Exception {
        SaveLoadHandler handler = SaveLoadHandler.INSTANCE;
        Field file = SaveLoadHandler.class.getDeclaredField("fileDatabase");
        file.setAccessible(true);
        file.set(handler, worldFile(DATABASE).toFile());
        Method save = SaveLoadHandler.class.getDeclaredMethod("saveConfig");
        save.setAccessible(true);
        Future<?> written;
        cpw.mods.fml.common.Loader.savingBq = true;
        try {
            written = (Future<?>) save.invoke(handler);
        } finally {
            cpw.mods.fml.common.Loader.savingBq = false;
        }
        written.get(10, TimeUnit.SECONDS);
    }

    private static void verifySavedDefinitions() throws Exception {
        Method verify = BqQuestInjector.class.getDeclaredMethod("verifyCommit");
        verify.setAccessible(true);
        verify.invoke(null);
    }

    private static void reloadSavedWorld() throws Exception {
        clearPendingCommit();
        NBTTagCompound saved = NBTConverter.JSONtoNBT_Object(readWorldJson(DATABASE), new NBTTagCompound(), true);
        QuestDatabase.INSTANCE.readFromNBT(saved.getTagList("questDatabase", 10), false);
        QuestLineDatabase.INSTANCE.readFromNBT(saved.getTagList("questLines", 10), false);
        nativeLoadProgress();
    }

    private static void clearPendingCommit() throws Exception {
        setInjectorField("pendingCommit", null);
        setInjectorField("pendingWorld", null);
    }

    private static void setInjectorField(String name, Object value) throws Exception {
        Field field = BqQuestInjector.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    @SuppressWarnings("unchecked")
    private static void partialOnly(String family) throws Exception {
        String name = "partial-only-" + family;
        reset(name);
        QuestInstance quest = new QuestInstance();
        betterquesting.api.questing.tasks.ITask task;
        if (family.equals("checkbox")) {
            task = new TaskCheckbox();
            quest.getTasks().add(1, new TaskCheckbox()); // One of two done: genuinely incomplete quest.
        } else if (family.equals("retrieval")) {
            bq_standard.tasks.TaskRetrieval retrieval = new bq_standard.tasks.TaskRetrieval();
            retrieval.requiredItems.add(new betterquesting.api.utils.BigItemStack(net.minecraft.init.Items.apple, 2));
            task = retrieval;
        } else {
            bq_standard.tasks.TaskCrafting crafting = new bq_standard.tasks.TaskCrafting();
            crafting.requiredItems.add(new betterquesting.api.utils.BigItemStack(net.minecraft.init.Items.apple, 2));
            task = crafting;
        }
        quest.getTasks().add(0, task);
        NBTTagCompound definition = quest.writeToNBT(new NBTTagCompound());
        NBTConverter.UuidValueType.QUEST.writeId(QUEST, definition);
        write(work.resolve("resources/quest.json"), NBTConverter.NBTtoJSON_Compound(definition, new JsonObject(), true).toString());
        if (family.equals("checkbox")) task.setComplete(PLAYER);
        else {
            NBTTagCompound user = new NBTTagCompound();
            user.setString("uuid", PLAYER.toString());
            user.setIntArray("data", new int[] { 1 }); // Native 1-of-2 item progress, without task completion.
            NBTTagList users = new NBTTagList(); users.appendTag(user);
            NBTTagCompound progress = new NBTTagCompound(); progress.setTag("userProgress", users);
            task.readProgressFromNBT(progress, false);
        }
        QuestDatabase.INSTANCE.put(QUEST, quest);
        writeProgress("QuestProgress.json");
        quest.resetUser(PLAYER, true);
        SaveLoadHandler handler = nativeLoadProgress();
        Field dirty = SaveLoadHandler.class.getDeclaredField("dirtyPlayers"); dirty.setAccessible(true);
        java.util.Set<UUID> dirtyUsers = (java.util.Set<UUID>) dirty.get(handler);
        check(name + " legacy partial progress awaits migration", !partialState(family));
        check(name + " native initial legacy migration does not discover task-only user", !dirtyUsers.contains(PLAYER));
        nativeDefaultReload(false);
        Map<Path, byte[]> disk = snapshotDisk();
        BqQuestInjector.inject();
        check(name + " injection restores exact partial state without completing quest", partialState(family));
        check(name + " recovered partial-only user queued by known native envelope", dirtyUsers.contains(PLAYER));
        check(name + " injector does not mutate progress files", diskEquals(disk));
        Method save = SaveLoadHandler.class.getDeclaredMethod("saveProgress"); save.setAccessible(true);
        for (java.util.concurrent.Future<Void> future : (java.util.List<java.util.concurrent.Future<Void>>) save.invoke(handler)) future.get();
        check(name + " native save writes offline per-player file", Files.isRegularFile(BQ_Settings.curWorldDir.toPath().resolve(playerFile())));
        QuestDatabase.INSTANCE.clear();
        quest = new QuestInstance(); quest.readFromNBT(definition); QuestDatabase.INSTANCE.put(QUEST, quest);
        nativeLoadProgress();
        check(name + " native reload retains partial progress and no completion entry", partialState(family));
        writeResources();
    }

    private static boolean partialState(String family) {
        QuestInstance quest = current();
        if (quest == null || quest.isComplete(PLAYER) || quest.getCompletionInfo(PLAYER) != null) return false;
        betterquesting.api.questing.tasks.ITask task = quest.getTasks().getValue(0);
        if (family.equals("checkbox")) return task.isComplete(PLAYER) && !quest.getTasks().getValue(1).isComplete(PLAYER);
        if (family.equals("retrieval")) return !task.isComplete(PLAYER) && ((bq_standard.tasks.TaskRetrieval) task).getUsersProgress(PLAYER)[0] == 1;
        return !task.isComplete(PLAYER) && ((bq_standard.tasks.TaskCrafting) task).getUsersProgress(PLAYER)[0] == 1;
    }

    @SuppressWarnings("unchecked")
    private static void migration(boolean definitionAtInitialLoad) throws Exception {
        String name = "offline-native-migration-initial-definition-" + definitionAtInitialLoad;
        reset(name);
        seed(QUEST, true);
        writeProgress("QuestProgress.json");
        if (definitionAtInitialLoad) current().resetUser(PLAYER, true);
        else QuestDatabase.INSTANCE.clear();
        SaveLoadHandler handler = nativeLoadProgress();
        Field dirty = SaveLoadHandler.class.getDeclaredField("dirtyPlayers");
        dirty.setAccessible(true);
        java.util.Set<UUID> dirtyUsers = (java.util.Set<UUID>) dirty.get(handler);
        check(name + " legacy aggregate awaits injection", !dirtyUsers.contains(PLAYER));
        UUID alreadyDirty = new UUID(901, 902);
        handler.addDirtyPlayers(alreadyDirty);
        nativeDefaultReload(false);
        Map<Path, byte[]> disk = snapshotDisk();
        BqQuestInjector.inject();
        check(name + " completion and claim restored before save", completeAndClaimed(current()));
        check(name + " recovered user queued without replacing existing dirty set",
            dirtyUsers.contains(PLAYER) && dirtyUsers.contains(alreadyDirty));
        check(name + " injector itself leaves every input byte unchanged", diskEquals(disk));
        Method save = SaveLoadHandler.class.getDeclaredMethod("saveProgress");
        save.setAccessible(true);
        java.util.List<java.util.concurrent.Future<Void>> futures =
            (java.util.List<java.util.concurrent.Future<Void>>) save.invoke(handler);
        for (java.util.concurrent.Future<Void> future : futures) future.get();
        Path perPlayer = BQ_Settings.curWorldDir.toPath().resolve(playerFile());
        check(name + " native save creates offline per-player file", Files.isRegularFile(perPlayer));
        QuestDatabase.INSTANCE.clear();
        QuestDatabase.INSTANCE.put(QUEST, definition());
        nativeLoadProgress();
        check(name + " next native load retains serialized completion and claim", completeAndClaimed(current()));
        check(name + " next native load retains native checkbox progress", checkbox(current()).isComplete(PLAYER));
    }

    private static SaveLoadHandler nativeLoadProgress() throws Exception {
        SaveLoadHandler handler = new SaveLoadHandler();
        SaveLoadHandler.INSTANCE = handler;
        Field dir = SaveLoadHandler.class.getDeclaredField("dirProgress");
        dir.setAccessible(true);
        dir.set(handler, new File(BQ_Settings.curWorldDir, "QuestProgress"));
        check("native player file is readable", handler.ensurePlayerProgressLoaded(PLAYER));
        return handler;
    }

    /** Same native snapshot/reload/restore operations used by QuestCommandDefaults. */
    private static void nativeDefaultReload(boolean retainOwned) {
        NBTTagList definitions = QuestDatabase.INSTANCE.writeToNBT(new NBTTagList(), null);
        NBTTagList selected = new NBTTagList();
        for (int i = 0; i < definitions.tagCount(); i++) {
            NBTTagCompound entry = definitions.getCompoundTagAt(i);
            if (retainOwned || !QUEST.equals(NBTConverter.UuidValueType.QUEST.readId(entry))) selected.appendTag(entry);
        }
        NBTTagList progress = QuestDatabase.INSTANCE.writeProgressToNBT(new NBTTagList(), null);
        QuestDatabase.INSTANCE.readFromNBT(selected, false);
        QuestDatabase.INSTANCE.readProgressFromNBT(progress, false);
        QuestLineDatabase.INSTANCE.clear();
    }

    private static void reset(String name) throws Exception {
        clearPendingCommit();
        SaveLoadHandler.INSTANCE = new SaveLoadHandler();
        QuestDatabase.INSTANCE.clear();
        QuestLineDatabase.INSTANCE.clear();
        Path worlds = work.resolve("worlds");
        Files.createDirectories(worlds);
        BQ_Settings.curWorldDir = Files.createTempDirectory(worlds, name + "-").toFile();
        writeWorld(STAMP, "{\"version\":\"test-same\",\"definitionRevision\":1}");
    }

    private static QuestInstance seed(UUID id, boolean claim) {
        QuestInstance quest = definition();
        quest.setComplete(PLAYER, 123);
        if (claim) quest.setClaimed(PLAYER, 124);
        checkbox(quest).setComplete(PLAYER);
        QuestDatabase.INSTANCE.put(id, quest);
        return quest;
    }

    private static QuestInstance definition() {
        QuestInstance quest = new QuestInstance();
        quest.setProperty(NativeProps.NAME, "progress fixture");
        quest.getTasks().add(0, new TaskCheckbox());
        return quest;
    }

    private static TaskCheckbox checkbox(QuestInstance quest) {
        return (TaskCheckbox) quest.getTasks().getValue(0);
    }

    private static QuestInstance current() {
        return (QuestInstance) QuestDatabase.INSTANCE.get(QUEST);
    }

    /** Deliberately inspect the persisted bit, not hasClaimed's zero-reward shortcut. */
    private static boolean claimed(QuestInstance quest) {
        return quest.getCompletionInfo(PLAYER) != null && quest.getCompletionInfo(PLAYER).getBoolean("claimed");
    }

    private static boolean completeAndClaimed(QuestInstance quest) {
        return quest != null && quest.isComplete(PLAYER) && claimed(quest);
    }

    private static void writeProgress(String file) throws Exception {
        NBTTagCompound root = new NBTTagCompound();
        root.setTag("questProgress", QuestDatabase.INSTANCE.writeProgressToNBT(new NBTTagList(), null));
        writeWorld(file, NBTConverter.NBTtoJSON_Compound(root, new JsonObject(), true).toString());
    }

    private static String playerFile() {
        return "QuestProgress/" + PLAYER + ".json";
    }

    private static void writeWorld(String file, String contents) throws Exception {
        write(worldFile(file), contents);
    }

    private static Path worldFile(String file) {
        return BQ_Settings.curWorldDir.toPath().resolve(file);
    }

    private static String readWorld(String file) throws Exception {
        return new String(Files.readAllBytes(worldFile(file)), StandardCharsets.UTF_8);
    }

    private static JsonObject readWorldJson(String file) throws Exception {
        return new JsonParser().parse(readWorld(file)).getAsJsonObject();
    }

    private static void write(Path file, String contents) throws Exception {
        Files.createDirectories(file.getParent());
        Files.write(file, contents.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean stampCurrent() throws Exception {
        if (!Files.isRegularFile(worldFile(STAMP))) return false;
        JsonObject stamp = readWorldJson(STAMP);
        return "test-same".equals(stamp.get("version").getAsString()) && stamp.has("definitionRevision")
            && stamp.getAsJsonPrimitive("definitionRevision").isNumber()
            && stamp.get("definitionRevision").getAsInt() == 1;
    }

    private static Map<Path, byte[]> snapshotProgressDisk() throws Exception {
        Map<Path, byte[]> files = snapshotDisk();
        files.remove(worldFile(STAMP));
        files.remove(worldFile(JOURNAL));
        files.remove(worldFile(DATABASE));
        return files;
    }

    private static Map<Path, byte[]> snapshotDisk() throws Exception {
        Map<Path, byte[]> files = new LinkedHashMap<>();
        try (Stream<Path> paths = Files.walk(BQ_Settings.curWorldDir.toPath())) {
            for (Path path : (Iterable<Path>) paths.filter(Files::isRegularFile)::iterator) files.put(path, Files.readAllBytes(path));
        }
        return files;
    }

    private static boolean diskEquals(Map<Path, byte[]> expected) throws Exception {
        return sameBytes(expected, snapshotDisk());
    }

    private static boolean sameBytes(Map<Path, byte[]> expected, Map<Path, byte[]> current) {
        if (!current.keySet().equals(expected.keySet())) return false;
        for (Path path : expected.keySet()) if (!Arrays.equals(expected.get(path), current.get(path))) return false;
        return true;
    }

    private static void writeResources() throws Exception {
        Path resources = work.resolve("resources");
        NBTTagCompound quest = definition().writeToNBT(new NBTTagCompound());
        NBTConverter.UuidValueType.QUEST.writeId(QUEST, quest);
        write(resources.resolve("quest.json"), NBTConverter.NBTtoJSON_Compound(quest, new JsonObject(), true).toString());
        NBTTagCompound layout = new QuestLineEntry(ENTRY_X, 72).writeToNBT(new NBTTagCompound());
        NBTConverter.UuidValueType.QUEST.writeId(QUEST, layout);
        write(resources.resolve("entry.json"), NBTConverter.NBTtoJSON_Compound(layout, new JsonObject(), true).toString());
        QuestLine chapter = new QuestLine();
        chapter.setProperty(NativeProps.NAME, CHAPTER_NAME);
        chapter.setProperty(NativeProps.DESC, CHAPTER_DESCRIPTION);
        NBTTagCompound chapterData = chapter.writeToNBT(new NBTTagCompound());
        NBTConverter.UuidValueType.QUEST_LINE.writeId(QUEST, chapterData);
        write(resources.resolve("line.json"), NBTConverter.NBTtoJSON_Compound(chapterData, new JsonObject(), true).toString());
        JsonObject entry = new JsonObject();
        entry.addProperty("questFile", "quest.json");
        entry.addProperty("entryFile", "entry.json");
        JsonArray entries = new JsonArray();
        entries.add(entry);
        JsonObject line = new JsonObject();
        line.addProperty("idHigh", HIGH);
        line.addProperty("idLow", 1);
        line.addProperty("orderIndex", 910);
        line.addProperty("lineFile", "line.json");
        line.add("entries", entries);
        JsonArray lines = new JsonArray();
        lines.add(line);
        JsonObject index = new JsonObject();
        index.add("questLines", lines);
        write(resources.resolve("assets/gtswn/bqquests/index.json"), index.toString());
    }

    private static void check(String name, boolean passed) {
        checks++;
        if (!passed) failures++;
        System.out.println((passed ? "PASS " : "FAIL ") + name);
    }
}
