package com.shilei.gym;

import static org.junit.Assert.*;
import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.Training.*;
import android.content.Context;
import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.body.Body;
import com.shilei.gym.data.*;
import com.shilei.gym.nutrition.Nutrition;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.*;
import org.junit.runner.RunWith;

/** Runs against a dedicated, newly named test database, never the user's database. */
@RunWith(AndroidJUnit4.class)
public class OfflineFlowTest {
    private static final String DAY = "2026-05-02";
    private static final long WALL = Instant.parse("2026-05-02T15:58:00Z").toEpochMilli();
    private final String name = "test-" + Models.id();
    private Context context;
    private GymDatabase db;
    private GymRepository repo;

    @Before public void open() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        db = Room.databaseBuilder(context, GymDatabase.class, name).allowMainThreadQueries().build();
        repo = new GymRepository(db);
    }
    @After public void cleanTestDatabase() {
        db.close();
        context.deleteDatabase(name);
    }
    private void reopen() { db.close(); open(); }

    private State exercise() {
        Time now = new Time(WALL, 15000, 1, "Asia/Shanghai");
        State running = repo.write(repo.read(), s -> {
            Plan p = editPlan(s, DAY);
            p.entries.add(entry(s, "bench-press", 2, 30000, 8, 90));
            p.entries.add(entry(s, "bench-press", 2, 40000, 8, 90));
            Session w = start(s, applyPlan(s,p), now);
            Entry target = w.entries.get(1);
            complete(s, w.id, target.sets.get(0).id, 40000, 7, now);
            swap(s, w.id, target.id, "leg-press", 10);
        });
        reopen();
        State recovered = repo.read();
        Session restored = recovered.active();
        assertEquals(running.active().id, restored.id);
        assertEquals(2, restored.entries.get(0).sets.size());
        assertEquals(7, (int) restored.entries.get(1).sets.get(0).actualCount);
        assertEquals(60, remaining(restored.rest, new Time(WALL + 30000, 5000, 2, "Asia/Shanghai")));
        assertNull(restored.entries.get(2).sets.get(0).grams);
        Time after = new Time(WALL + 200000, 175000, 2, "Asia/Shanghai");
        return repo.write(recovered, s -> {
            complete(s, restored.id, restored.entries.get(2).sets.get(0).id, 45000, 10, after);
            finish(s, restored.id, true, after);
            finish(s, restored.id, true, after);
        });
    }

    @Test public void workoutAndPrivateBackupRoundTrip() throws Exception {
        State completed = exercise();
        assertEquals(1, history(completed).size());
        assertEquals(DAY, completed.sessions.get(0).day);
        assertEquals(1, repo.recent(completed, "bench-press", 0).size());
        Meal meal = Nutrition.draft(DAY, "午餐");
        meal.portions.add(Nutrition.portion(Nutrition.search(completed, "白米饭").get(0),
                new BigDecimal("150"), "g", false));
        State saved = repo.confirm(completed, Nutrition.RECEIPT, meal.id,
                s -> Nutrition.confirm(s, meal, null, 0));
        State retry = repo.confirm(completed, Nutrition.RECEIPT, meal.id, s -> fail("replayed"));
        assertEquals(saved.version, retry.version);
        State archive = repo.write(retry, s -> {
            Body.save(s, Body.create("体重", DAY, new BigDecimal("68.5"), WALL));
            Local secret = new Local();
            secret.kind = "private";
            secret.payload = "never-export-this";
            s.local.add(secret);
            start(s, s.plan(DAY), new Time(WALL, 1, 1, "Asia/Shanghai"));
        });
        byte[] data = BackupCodec.encode(archive);
        assertFalse(new String(data, StandardCharsets.UTF_8).contains("never-export-this"));
        State preview = BackupCodec.decode(new ByteArrayInputStream(data));
        assertEquals(1, preview.sessions.size());
        assertTrue(preview.local.isEmpty());
        assertThrows(IllegalStateException.class, () -> repo.replace(archive, preview));
        State edited = repo.write(archive, s -> {
            abandon(s, s.active().id, new Time(WALL, 1, 1, "Asia/Shanghai"));
            s.meals.clear();
        });
        assertThrows(IllegalStateException.class, () -> repo.replace(archive, preview));
        repo.replace(edited, preview);
        reopen();
        State restored = repo.read();
        assertNotEquals(edited.dataset, restored.dataset);
        assertEquals(1, restored.sessions.size());
        assertEquals("195 千卡", Nutrition.total(restored, DAY, null).label());
        assertEquals(68500, restored.measurements.get(0).value);
        assertThrows(IllegalStateException.class, () -> repo.write(edited, s -> s.meals.clear()));
    }

    @Test public void malformedImportsCannotReplaceData() throws Exception {
        State completed = exercise();
        String good = new String(BackupCodec.encode(completed), StandardCharsets.UTF_8);
        for (String broken : new String[]{good.replace("\"format\":3", "\"format\":4"),
                good.replace("\"format\":3", "\"format\":3,\"format\":3"),
                good.replace("\"foods\":[],", ""), good.replace("\"count\":8", "\"count\":-1"),
                good.substring(0, good.length() / 2)}) {
            assertNotEquals(good, broken);
            assertThrows(IOException.class, () -> BackupCodec.decode(new ByteArrayInputStream(
                    broken.getBytes(StandardCharsets.UTF_8))));
        }
        reopen();
        assertEquals(completed.version, repo.read().version);
        assertEquals(1, repo.read().sessions.size());
    }
}
