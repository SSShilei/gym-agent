package com.shilei.gym;

import static org.junit.Assert.*;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.lifecycle.ViewModelProvider;
import androidx.room.Room;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import java.io.*;
import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Predicate;
import org.junit.*;
import org.junit.runner.RunWith;

/** No interaction with the user's database. PixelCopy captures only this synthetic activity window. */
@RunWith(AndroidJUnit4.class)
public class WorkoutDeviceTest {
    private ActivityScenario<MainActivity> scenario;
    private static State state(MainActivity a) {
        return new ViewModelProvider(a).get(GymViewModel.class).state().getValue();
    }
    private void waitUntil(String message, Predicate<MainActivity> condition) {
        AtomicBoolean ready = new AtomicBoolean();
        long end = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < end) {
            scenario.onActivity(a -> ready.set(condition.test(a)));
            if (ready.get()) return;
            SystemClock.sleep(80);
        }
        fail(message);
    }

    private void capture(String name) throws Exception {
        if (Build.VERSION.SDK_INT < 26 || !"true".equals(InstrumentationRegistry.getArguments().getString("workoutShots"))) return;
        SystemClock.sleep(550);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Bitmap> screenshot = new AtomicReference<>();
        AtomicInteger status = new AtomicInteger(-1);
        scenario.onActivity(a -> {
            Window window = a.getWindow();
            View root = window.getDecorView();
            Bitmap pixels = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            screenshot.set(pixels);
            PixelCopy.request(window, pixels, result -> {
                status.set(result);
                done.countDown();
            }, new Handler(Looper.getMainLooper()));
        });
        assertTrue(done.await(4, TimeUnit.SECONDS));
        assertEquals(PixelCopy.SUCCESS, status.get());
        try (FileOutputStream out = InstrumentationRegistry.getInstrumentation().getTargetContext()
                .openFileOutput(name + ".png", 0)) {
            assertTrue(screenshot.get().compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally { screenshot.get().recycle(); }
    }

    private void ready(int id) {
        waitUntil("control " + id, a -> {
            View v = a.findViewById(id);
            return v != null && v.isShown() && v.isEnabled() && v.isLaidOut();
        });
    }

    @Test public void rapidRecordRestAdjustUndoAndRecreate() throws Exception {
        var app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Field field = GymDatabase.class.getDeclaredField("instance");
        field.setAccessible(true);
        Object prior = field.get(null);
        GymDatabase db = Room.inMemoryDatabaseBuilder(app, GymDatabase.class).build();
        field.set(null, db);
        try {
            GymRepository repo = new GymRepository(db);
            State seed = repo.write(repo.read(), s -> {
                Plan p = Training.editPlan(s, LocalDate.now().toString());
                p.entries.add(Training.entry(s, "bench-press", 3, 60000, 8, 90));
                p.entries.add(Training.entry(s, "push-up", 3, null, 10, 90));
                p.entries.add(Training.entry(s, "pushdown", 2, 15000, 12, 60));
                Training.start(s, Training.applyPlan(s, p), Training.Time.now(app));
            });
            scenario = ActivityScenario.launch(MainActivity.class);
            waitUntil("fixture", a -> state(a) != null && seed.dataset.equals(state(a).dataset));
            ready(R.id.primary);
            scenario.onActivity(a -> a.findViewById(R.id.primary).performClick());
            ready(R.id.record_set);
            ready(R.id.weight);
            capture("workout-ready");
            scenario.onActivity(a -> {
                View record = a.findViewById(R.id.record_set);
                assertTrue(record.performClick());
                record.performClick();
            });
            ready(R.id.skip_rest);
            ready(R.id.undo_record);
            assertEquals(Status.PENDING, repo.read().active().entries.get(0).sets.get(1).status);
            capture("workout-rest");
            scenario.onActivity(a -> {
                ((EditText) a.findViewById(R.id.weight)).setText("62.5");
                assertTrue(a.findViewById(R.id.plus).performClick());
            });
            waitUntil("adjust", a -> state(a).active().rest != null && state(a).active().rest.seconds > 90);
            scenario.recreate();
            ready(R.id.undo_record);
            ready(R.id.weight);
            scenario.onActivity(a -> {
                assertEquals("62.5", ((EditText)a.findViewById(R.id.weight)).getText().toString());
                assertTrue(a.findViewById(R.id.undo_record).performClick());
            });
            ready(R.id.record_set);
            Session current = repo.read().active();
            assertNull(current.rest);
            assertEquals(seed.active().focusSetId, current.focusSetId);
            assertEquals(Status.PENDING, current.entries.get(0).sets.get(0).status);
        } finally {
            if (scenario != null) scenario.close();
            field.set(null, prior);
            db.close();
        }
    }
}
