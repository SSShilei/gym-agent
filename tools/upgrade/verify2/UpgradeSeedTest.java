package com.shilei.gym;
import static org.junit.Assert.*;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.shilei.gym.data.*;
import com.shilei.gym.training.Training;
import java.time.LocalDate;
import org.junit.Test;
import org.junit.runner.RunWith;
@RunWith(AndroidJUnit4.class)
public class UpgradeSeedTest {
    @Test public void isolatedSeed() {
        var app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.shilei.gym.v2verify", app.getPackageName());
        var repo = new GymRepository(GymDatabase.open(app));
        State empty = repo.read();
        assertTrue(empty.sessions.isEmpty() && empty.plans.isEmpty() && empty.meals.isEmpty());
        State saved = repo.write(empty, s -> {
            var p = Training.editPlan(s, LocalDate.now().toString());
            p.entries.add(Training.entry(s, "bench-press", 3, 60000, 8, 90));
            p.entries.add(Training.entry(s, "push-up", 3, null, 10, 90));
            p.entries.add(Training.entry(s, "pushdown", 2, 15000, 12, 60));
            var w = Training.start(s, Training.applyPlan(s, p), Training.Time.now(app));
            Training.complete(s, w.id, w.entries.get(0).sets.get(0).id, 60000, 8, Training.Time.now(app));
        });
        assertNotNull(saved.active().rest);
    }
}
