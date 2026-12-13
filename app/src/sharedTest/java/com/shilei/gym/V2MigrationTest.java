package com.shilei.gym;

import static org.junit.Assert.*;
import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.Training.*;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.gson.Gson;
import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.body.Body;
import com.shilei.gym.data.*;
import com.shilei.gym.nutrition.Nutrition;
import com.shilei.gym.nutrition.Nutrients;
import com.shilei.gym.training.*;
import java.io.*;
import java.math.BigDecimal;
import java.time.*;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class V2MigrationTest {
    private final String name = "v2-test-" + Models.id();
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private GymDatabase db;
    private final String day = "2026-05-02";
    private final Time time = new Time(Instant.parse("2026-05-02T23:59:45Z").toEpochMilli(), 25000, 2, "UTC");

    private GymRepository open() {
        db = Room.databaseBuilder(app, GymDatabase.class, name).allowMainThreadQueries()
                .addMigrations(GymDatabase.MIGRATION_1_2).build();
        return new GymRepository(db);
    }
    @After public void close() {
        if (db != null) db.close();
        app.deleteDatabase(name);
    }

    private void save(SQLiteDatabase old, String kind, Item item, String date, String slot) {
        old.execSQL("INSERT INTO records VALUES (?,?,?,?,?)",
                new Object[]{kind, item.id, new Gson().toJson(item), date, slot});
    }

    @Test public void optionalWaistTargetKeepsExistingGoalTimelinesAcrossUpgradeAndRestore() throws Exception {
        GymRepository repo=open();
        State original=repo.write(repo.read(),s -> {
            Goal weight=new Goal();
            weight.day=day;
            weight.weightGrams=70000;
            Nutrients.saveGoal(s,weight);
            Goal food=new Goal();
            food.day=day;
            food.kcal=BigDecimal.valueOf(2200);
            Nutrients.saveGoal(s,food);
        });
        State legacy=BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(original)));
        assertNull(Nutrients.waistGoal(legacy,day));
        State edited=repo.write(original,s -> {
            Goal waist=new Goal();
            waist.day=day;
            waist.waistMillimeters=810;
            Nutrients.saveGoal(s,waist);
            waist.waistMillimeters=805;
            Nutrients.saveGoal(s,waist);
            waist.day="2026-05-03";
            waist.waistMillimeters=800;
            Nutrients.saveGoal(s,waist);
            waist.weightGrams=69000;
            assertThrows(IllegalArgumentException.class,()->Nutrients.saveGoal(s,waist));
        });
        assertEquals(4,edited.goals.size());
        db.close();
        repo=open();
        State kept=repo.read();
        State imported=repo.replace(kept,BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(kept))));
        assertEquals(805,(int)Nutrients.waistGoal(imported,day).waistMillimeters);
        assertEquals(800,(int)Nutrients.waistGoal(imported,"2026-05-04").waistMillimeters);
        assertEquals(70000,(int)Nutrients.goal(imported,day,true).weightGrams);
        assertEquals(2200,Nutrients.goal(imported,day,false).kcal.intValueExact());
    }

    @Test public void upgradeFromExportedSchemaRetainsActiveAndPrivateBusinessData() {
        State s = new State();
        Plan p = editPlan(s, day);
        p.entries.add(entry(s, "bench-press", 2, 30000, 8, 90));
        Session w = start(s, applyPlan(s, p), time);
        complete(s, w.id, w.focusSetId, null, 8, time);
        w.frozenProfile = null;
        w.focusSetId = w.focusEntryId = w.lastSetId = null;
        w.timerVersion = w.undoRevision = null;
        try (SQLiteDatabase old = app.openOrCreateDatabase(name, 0, null)) {
            // Exact v1 DDL and identity from app/schemas.
            old.execSQL("CREATE TABLE IF NOT EXISTS `records` (`kind` TEXT NOT NULL, `id` TEXT NOT NULL, `json` TEXT NOT NULL, `day` TEXT, `slot` TEXT, PRIMARY KEY(`kind`, `id`))");
            old.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_records_slot` ON `records` (`slot`)");
            old.execSQL("CREATE INDEX IF NOT EXISTS `index_records_kind_day` ON `records` (`kind`, `day`)");
            old.execSQL("CREATE TABLE IF NOT EXISTS `work` (`setId` TEXT NOT NULL, `sessionId` TEXT, `exerciseId` TEXT, `load` TEXT, `timed` INTEGER NOT NULL, `endedAt` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `count` INTEGER NOT NULL, `grams` INTEGER, PRIMARY KEY(`setId`))");
            old.execSQL("CREATE INDEX IF NOT EXISTS `index_work_exerciseId_endedAt` ON `work` (`exerciseId`, `endedAt`)");
            old.execSQL("CREATE INDEX IF NOT EXISTS `index_work_sessionId` ON `work` (`sessionId`)");
            old.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)");
            old.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'e4262e0896bdb9d39311b77babf3a7b9')");
            old.setVersion(1);
            old.execSQL("INSERT INTO records VALUES ('dataset',?,'42',null,'dataset')", new Object[]{s.dataset});
            save(old, "plan", p, day, "plan/" + day);
            save(old, "session", w, day, "active");
            for (boolean warm : new boolean[]{true, false}) {
                Session past = historical(warm);
                save(old, "session", past, past.day, null);
                save(old, "local/started", started(past.day), past.day, null);
            }
            save(old, "local/started", s.local("started", day), day, null);
            save(old, "local/coachTask", new Local(), null, null);
            for (int i = 0; i < 2; i++)
                save(old, "measurement", Body.create("腰围", day, new BigDecimal(76 + i), time.wall() + i), day, null);
            Meal meal = Nutrition.draft(day, "午餐");
            meal.portions.add(Nutrition.portion(Nutrition.search(s, "白米饭").get(0), BigDecimal.TEN, "g", false));
            save(old, "meal", meal, day, null);
            Exercise custom = exercises(s).get(0);
            custom.id = Models.id();
            save(old, "exercise", custom, null, null);
            Preference preference = new Preference();
            preference.key = "minutes";
            preference.value = "45";
            preference.fromDay = day;
            preference.scope = "all";
            preference.source = "manual";
            save(old, "preference", preference, null, null);
        }
        GymRepository repo = open();
        State result = repo.read();
        assertEquals(42, result.version);
        assertEquals(s.dataset, result.dataset);
        assertEquals(w.id, result.active().id);
        assertEquals(p.id, result.plan(day).id);
        assertNull(result.active().entries.get(0).sets.get(0).actualGrams);
        assertEquals(60, remaining(result.active().rest, new Time(time.wall() + 30000, 55000, 2, "UTC")));
        assertEquals(3, result.local.size());
        assertMixedHistory(result);
        assertNotNull(result.local("started", day));
        assertEquals(2, result.measurements.size());
        assertEquals(1, result.meals.size());
        assertEquals(1, result.exercises.size());
        assertEquals("45", result.preferences.get(0).value);
        repo.write(result, data -> finish(data, w.id, true, new Time(time.wall() + 60000, 85000, 2, "UTC")));
        db.close();
        State reopened = open().read();
        assertEquals(3, reopened.sessions.size());
        try {
            State reexported = BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(reopened)));
            assertEquals(3, reexported.sessions.size());
            assertMixedHistory(reexported);
        } catch (IOException error) { throw new AssertionError(error); }
    }

    private static Local started(String date) {
        Local marker = new Local();
        marker.kind = "started";
        marker.id = marker.day = date;
        return marker;
    }

    private Session historical(boolean warm) {
        State past = new State();
        Time date = new Time(time.wall() - (warm ? 2L : 1L) * 86400000L, 1000, 2, "UTC");
        Plan p = editPlan(past, date.day());
        Entry e = entry(past, "bench-press", 1, 30000, 8, 60);
        if (warm) e.sets.add(0, target(20000, 5, 30, true));
        p.entries.add(e);
        Session w = start(past, applyPlan(past, p), date);
        complete(past, w.id, w.focusSetId, warm ? 20000 : 30000, warm ? 5 : 8, date);
        if (warm) w.entries.get(0).sets.get(1).status = Status.SKIPPED;
        w.phase = Phase.COMPLETED;
        w.endedAt = date.wall() + 30000;
        w.rest = null;
        w.frozenProfile = null;
        w.focusSetId = w.focusEntryId = w.lastSetId = null;
        w.timerVersion = w.undoRevision = null;
        return w;
    }

    private void assertMixedHistory(State result) {
        var report = com.shilei.gym.stats.TrainingStats.report(result,
                new com.shilei.gym.stats.TrainingStats.Range("2026-04-30", "2026-05-01"), "2026-05-01");
        assertEquals(1, report.sessions);
        assertEquals(1, report.groups);
        assertFalse(report.heat.containsKey("2026-04-30"));
        assertTrue(report.records.isEmpty());
        assertEquals(240000, report.volumes.get(Load.TOTAL).gramReps);
    }

    @Test public void restoreGuardTracksMessageAnswerAndMediaWithoutInvalidatingOwnEvidence() {
        GymRepository repo = open();
        ConversationStore store = new ConversationStore(db);
        State original = repo.read();
        String dataset = original.dataset;
        store.edit(dataset, "session", 0, c -> c.answers.add(new Conversation.AnswerRow()));
        State preview = repo.read();
        assertEquals(original.version, preview.version);
        store.edit(dataset, "session", 1, c -> c.messages.add(new Conversation.MessageRow()));
        assertThrows(IllegalStateException.class, () -> repo.replace(preview, com.shilei.gym.ValidArchive.empty()));
        State second = repo.read();
        store.edit(dataset, "session", 2, c -> c.answers.get(0).payload = "updated");
        assertThrows(IllegalStateException.class, () -> repo.replace(second, com.shilei.gym.ValidArchive.empty()));
        State photo = repo.write(repo.read(), s -> {
            Local image = new Local();
            image.kind = "media";
            image.payload = "old";
            s.local.add(image);
        });
        State changed = repo.write(photo, s -> s.local.get(0).payload = "new");
        assertThrows(IllegalStateException.class, () -> repo.replace(photo, com.shilei.gym.ValidArchive.empty()));
        db.close();
        GymRepository reopened = open();
        assertEquals("updated", new ConversationStore(db).read(dataset, "session").answers.get(0).payload);
        assertEquals("new", reopened.read().local.get(0).payload);
        State fresh = reopened.replace(changed, com.shilei.gym.ValidArchive.empty());
        ConversationStore after = new ConversationStore(db);
        assertTrue(after.list(dataset).isEmpty());
        assertThrows(IllegalStateException.class, () -> after.edit(dataset, "session", 0, c -> fail()));
        assertNotEquals(dataset, fresh.dataset);
    }

    @Test public void weekTransactionRollbackReceiptAndStaleDataset() {
        GymRepository repo = open();
        ConversationStore store = new ConversationStore(db);
        State original = repo.read();
        store.edit(original.dataset, "session", 0, c -> c.thread.payload = "draft");
        assertThrows(IllegalStateException.class, () -> store.applyWeek(original, "session", 1, "receipt", "A",
                (s, c) -> {
                    s.plans.add(editPlan(s, day));
                    c.thread.payload = "changed";
                    throw new IllegalStateException("冲突");
                }));
        assertTrue(repo.read().plans.isEmpty());
        assertEquals("draft", store.read(original.dataset, "session").thread.payload);
        State result = store.applyWeek(original, "session", 1, "receipt", "A",
                (s, c) -> { s.plans.add(editPlan(s, day)); c.thread.payload = "applied"; });
        State retry = store.applyWeek(original, "session", 1, "receipt", "A", (s, c) -> fail());
        assertEquals(result.version, retry.version);
        assertThrows(IllegalStateException.class, () ->
                store.applyWeek(original, "session", 1, "receipt", "B", (s, c) -> fail()));
        repo.replace(retry, com.shilei.gym.ValidArchive.empty());
        assertThrows(IllegalStateException.class, () ->
                store.applyWeek(original, "session", 1, "receipt", "A", (s, c) -> fail()));
    }

    @Test public void nonEmptyLegacyArchiveKeepsWarmupsAndUnknownNutrition() throws Exception {
        State data = new State();
        Plan p = editPlan(data, day);
        Entry e = entry(data, "bench-press", 1, 30000, 8, 60);
        e.sets.add(0, target(20000, 5, 30, true));
        p.entries.add(e);
        Session w = start(data, applyPlan(data, p), time);
        complete(data, w.id, w.focusSetId, 20000, 5, time);
        w.entries.get(0).sets.get(1).status = Status.SKIPPED;
        w.phase = Phase.COMPLETED;
        w.endedAt = time.wall() + 30000;
        w.rest = null;
        w.frozenProfile = null;
        w.focusSetId = w.focusEntryId = w.lastSetId = null;
        w.timerVersion = w.undoRevision = null;
        Meal meal = Nutrition.draft(day, "午餐");
        Food rice = Nutrition.search(data, "白米饭").get(0);
        rice.protein = rice.carbs = rice.fat = null;
        meal.portions.add(Nutrition.portion(rice, BigDecimal.TEN, "g", false));
        data.meals.add(meal);
        Gson gson = new Gson();
        com.google.gson.JsonObject old = new com.google.gson.JsonObject();
        old.addProperty("format", 1);
        old.addProperty("exerciseLibrary", 1);
        old.addProperty("foodLibrary", 1);
        for (String key : new String[]{"profiles", "foods", "preferences", "measurements", "exercises"})
            old.add(key, new com.google.gson.JsonArray());
        data.sessions.add(historical(true));
        data.sessions.add(historical(false));
        old.add("sessions", gson.toJsonTree(data.sessions));
        old.add("plans", gson.toJsonTree(data.plans));
        old.add("meals", gson.toJsonTree(data.meals));
        State restored = BackupCodec.decode(new ByteArrayInputStream(gson.toJson(old).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertMixedHistory(restored);
        assertMixedHistory(BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(restored))));
        assertEquals(w.id, restored.sessions.get(0).id);
        assertTrue(restored.sessions.get(0).entries.get(0).sets.get(0).warmup);
        assertNull(restored.meals.get(0).portions.get(0).food.protein);
        assertTrue(restored.startedDays.contains(day));
    }

    @Test public void independentLongTermChoicesRoundTripAndRejectBrokenVenue() throws Exception {
        State data = new State();
        Venue venue = new Venue();
        venue.name = "测试场地";
        venue.profile = profile(data);
        Equipment.save(data, venue);
        for (String key : new String[]{"minutes", "venue", "goal", "goal"}) {
            Preference p = new Preference();
            p.key = key;
            p.scope = "all";
            p.source = "manual";
            p.fromDay = day;
            p.value = "minutes".equals(key) ? "45" : "venue".equals(key) ? venue.id
                    : data.preferences.size() == 3 ? "提高力量" : "增肌";
            com.shilei.gym.security.CloudFragment.remember(data, p);
        }
        State restored = BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(data)));
        assertEquals(3, restored.preferences.size());
        assertEquals("45", restored.preferences.get(0).value);
        assertEquals(venue.id, restored.preferences.get(1).value);
        assertEquals("提高力量", restored.preferences.get(2).value);
        restored.venues.clear();
        assertThrows(IOException.class, () -> BackupCodec.encode(restored));
    }

    @Test public void legacyAndCurrentBackupsRetainOnlyConfirmedDataAndStartedDays() throws Exception {
        String old = "{\"format\":1,\"exerciseLibrary\":1,\"foodLibrary\":1,\"exercises\":[],"
                + "\"profiles\":[],\"plans\":[],\"sessions\":[],\"measurements\":[],\"foods\":[],\"meals\":[],\"preferences\":[]}";
        State restored = BackupCodec.decode(new ByteArrayInputStream(old.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertTrue(restored.legacyBackup);
        assertTrue(restored.startedDays.contains(LocalDate.now().toString()));
        State data = new State();
        Split free = Splits.get(data, "free");
        assertTrue(free.selected.isEmpty());
        free.selected.add("plank");
        free.selected.add("bench-press");
        Splits.save(data, free);
        Session active = Splits.start(data, "free", time, null);
        abandon(data, active.id, time);
        Local media = new Local();
        media.kind = "media";
        media.payload = "private-media-name";
        data.local.add(media);
        byte[] bytes = BackupCodec.encode(data);
        assertFalse(new String(bytes, java.nio.charset.StandardCharsets.UTF_8).contains(media.payload));
        GymRepository repo = open();
        State saved = repo.replace(repo.read(), BackupCodec.decode(new ByteArrayInputStream(bytes)));
        assertTrue(saved.sessions.isEmpty());
        assertNotNull(saved.local("started", day));
        assertEquals(free.selected, Splits.get(saved, "free").selected);
    }
}
