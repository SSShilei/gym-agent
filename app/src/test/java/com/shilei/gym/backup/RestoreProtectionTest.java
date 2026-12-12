package com.shilei.gym.backup;

import static org.junit.Assert.*;
import static com.shilei.gym.data.Models.*;
import androidx.room.Room;
import com.shilei.gym.data.*;
import com.shilei.gym.nutrition.*;
import com.shilei.gym.training.*;
import java.io.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class RestoreProtectionTest {
    private GymDatabase db;
    private GymRepository repo;
    @Before public void before() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GymDatabase.class)
                .allowMainThreadQueries().build();
        repo = new GymRepository(db);
    }
    @After public void after() { db.close(); }
    private State archive(State s) throws Exception {
        return BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(s)));
    }

    @Test public void validatedInputIsSealedAndCreationAndDeletionInvalidateRestore() throws Exception {
        State before = repo.read();
        assertThrows(IllegalStateException.class, () -> repo.replace(before, new State()));
        assertEquals(before.dataset, repo.read().dataset);
        State imported = archive(before);
        ConversationStore store = new ConversationStore(db);
        store.edit(before.dataset, "first", 0, c -> c.thread.payload = "synthetic");
        assertThrows(IllegalStateException.class, () -> repo.replace(before, imported));
        State middle = repo.read();
        store.delete(before.dataset, "first", 1);
        assertThrows(IllegalStateException.class, () -> repo.replace(middle, imported));
        assertThrows(IllegalStateException.class, () -> repo.replace(before, imported));
        assertEquals(before.version, repo.read().version);
        State last = repo.read();
        imported.startedDays.add("2022-01-01");
        assertThrows(IllegalStateException.class, () -> repo.replace(last, imported));
        assertEquals(before.dataset, repo.read().dataset);
        assertNotEquals(before.dataset, repo.replace(last, archive(before)).dataset);
    }

    @Test public void legacyMidnightOrZoneChangeRequiresFreshSelection() throws Exception {
        String old = "{\"format\":1,\"exerciseLibrary\":1,\"foodLibrary\":1,\"exercises\":[],"
                + "\"profiles\":[],\"plans\":[],\"sessions\":[],\"measurements\":[],\"foods\":[],\"meals\":[],\"preferences\":[]}";
        Clock now = Clock.fixed(Instant.parse("2025-05-31T23:59:59Z"), ZoneOffset.UTC);
        State data = BackupCodec.decode(new ByteArrayInputStream(old.getBytes(java.nio.charset.StandardCharsets.UTF_8)), now);
        data.importSeal.verify(data, now);
        assertTrue(data.startedDays.contains("2025-05-31"));
        assertThrows(IllegalStateException.class, () -> data.importSeal.verify(data, Clock.offset(now, Duration.ofSeconds(2))));
        assertThrows(IllegalStateException.class, () -> data.importSeal.verify(data, now.withZone(ZoneId.of("Europe/London"))));
        assertThrows(IllegalStateException.class, () -> repo.replace(repo.read(), data));
    }

    @Test public void allSavedChoicesGoalsAndLinkedRecordsSurviveReplacement() throws Exception {
        State s = new State();
        Equipment.favorite(s, "push-up");
        int number = 1;
        for (String key : Splits.KEYS) {
            Split d = Splits.get(s, key);
            if (key.equals("free")) d.selected.addAll(Arrays.asList("plank", "push-up", "bench-press"));
            Collections.reverse(d.selected);
            Splits.put(d, Training.entry(s, "bench-press", number++, 50000, 8, 75));
            Splits.save(s,d);
        }
        for (int n = 1; n <= 2; n++) {
            Goal weight = new Goal(), nutrients = new Goal();
            weight.day = nutrients.day = "2026-07-0" + n;
            weight.weightGrams = 61000 + n * 1000;
            nutrients.protein = BigDecimal.valueOf(80 + n);
            Nutrients.saveGoal(s, weight);
            Nutrients.saveGoal(s, nutrients);
        }
        Venue venue = new Venue();
        venue.name = "测试场地";
        venue.profile = Training.profile(s);
        venue.plates.put(5000, 4);
        Equipment.save(s, venue);
        Equipment.activate(s, venue.id);
        Plan day = Planning.preview(s, "seed-full", "2026-07-01");
        Template t = Planning.fromPlan(day, "测试模板");
        Planning.save(s, t);
        Schedule schedule = new Schedule();
        schedule.mode = "rotation";
        schedule.startDay = day.day;
        schedule.pointer = 1;
        schedule.enabled = true;
        for (String id : Arrays.asList(t.id, "seed-upper", t.id)) {
            Slot slot = new Slot();
            slot.templateId = id;
            schedule.slots.add(slot);
        }
        Planning.save(s, schedule);
        Planning.rest(s, "2026-07-03");
        Food f = new Food();
        f.name = "合成口粮";
        f.basis = BigDecimal.valueOf(100);
        f.energy = BigDecimal.valueOf(128);
        Nutrition.saveFood(s, f);
        Kitchen.bind(s, "036000291452", f.id);
        Meal meal = Nutrition.draft(day.day, "午餐");
        meal.portions.add(Nutrition.portion(f, BigDecimal.valueOf(100), "g", false));
        Kitchen.save(s, Kitchen.recipe(meal, "测试食谱", BigDecimal.valueOf(2), null));
        State restored = repo.replace(repo.read(), archive(s));
        assertEquals("push-up", restored.favorites.get(0).exerciseId);
        for (String key : Splits.KEYS) {
            Split expected = Splits.get(s, key), result = Splits.get(restored, key);
            assertEquals(expected.selected, result.selected);
            assertEquals(new com.google.gson.Gson().toJson(expected.targets), new com.google.gson.Gson().toJson(result.targets));
        }
        assertEquals(4, restored.goals.size());
        for (int n = 1; n <= 2; n++) {
            String date = "2026-07-0" + n;
            assertEquals(61000 + n * 1000, (int)Nutrients.goal(restored, date, true).weightGrams);
            assertEquals(BigDecimal.valueOf(80 + n), Nutrients.goal(restored, date, false).protein);
            assertNull(Nutrients.goal(restored, date, false).fat);
        }
        assertEquals(4, (int)State.require(restored.venues, venue.id).plates.get(5000));
        assertEquals(1, restored.schedules.get(0).pointer);
        assertEquals(t.id, restored.schedules.get(0).slots.get(2).templateId);
        assertEquals(t.id, restored.templates.get(0).id);
        assertTrue(Planning.resting(restored, "2026-07-03"));
        assertEquals(f.id, Kitchen.lookup(restored, "036000291452").id);
        assertEquals(64, Nutrition.kcal(Kitchen.serving(restored.recipes.get(0), BigDecimal.ONE)).intValueExact());
        assertEquals(5, archive(repo.read()).splits.size());
    }
}
