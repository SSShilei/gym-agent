package com.shilei.gym;

import static org.junit.Assert.*;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.room.Room;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.shilei.gym.data.*;
import com.shilei.gym.training.Training;
import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import org.junit.*;
import org.junit.runner.RunWith;

/** Instrumentation only. Inject an empty, transient store before creating the activity. */
@RunWith(AndroidJUnit4.class)
public class DeviceUiTest {
    private GymDatabase isolated;
    private Object previous;
    private Field singleton;
    private ActivityScenario<MainActivity> scenario;

    @Before public void before() throws Exception {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        isolated = Room.inMemoryDatabaseBuilder(context, GymDatabase.class).build();
        singleton = GymDatabase.class.getDeclaredField("instance");
        singleton.setAccessible(true);
        previous = singleton.get(null);
        singleton.set(null, isolated);
        assertSame(isolated, GymDatabase.open(context));
    }

    @After public void after() throws Exception {
        try {
            if (scenario != null) scenario.close();
        } finally {
            if (singleton != null && singleton.get(null) == isolated) singleton.set(null, previous);
            if (isolated != null) isolated.close();
        }
    }

    private void await(String description, Predicate<MainActivity> condition) {
        long deadline = SystemClock.elapsedRealtime() + 25000;
        AtomicBoolean ready = new AtomicBoolean();
        do {
            scenario.onActivity(a -> ready.set(condition.test(a)));
            if (ready.get()) return;
            SystemClock.sleep(80);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail(description);
    }

    private static TextView find(View v, String label) {
        if (!v.isShown()) return null;
        if (v instanceof TextView t && label.contentEquals(t.getText()) && t.isClickable()
                && t.isEnabled() && t.getGlobalVisibleRect(new android.graphics.Rect())) return t;
        if (v instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView hit = find(group.getChildAt(i), label);
            if (hit != null) return hit;
        }
        return null;
    }

    private void click(String label) {
        await(label, a -> {
            TextView v = find(a.getWindow().getDecorView(), label);
            return v != null && v.performClick();
        });
    }

    private void primary(int id, String expected) {
        await(expected, a -> {
            TextView action = a.findViewById(id);
            return action != null && action.isShown() && action.isLaidOut() && action.isEnabled()
                    && action.getText().toString().contains(expected) && action.performClick();
        });
    }

    private void destination(int id) {
        await("Destination " + id, a -> {
            NavHostFragment host = (NavHostFragment) a.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            var child = host.getChildFragmentManager().getPrimaryNavigationFragment();
            return host.getNavController().getCurrentDestination().getId() == id
                    && child != null && child.isResumed() && child.getView() != null && child.getView().isLaidOut();
        });
    }

    private static State state(MainActivity a) {
        return new ViewModelProvider(a).get(GymViewModel.class).state().getValue();
    }

    @Test public void navigateOfflineSections() {
        scenario = ActivityScenario.launch(MainActivity.class);
        await("empty test store", a -> state(a) != null && state(a).plans.isEmpty());
        destination(R.id.today);
        for (int id : new int[] {R.id.week, R.id.history, R.id.body, R.id.today}) {
            await("tab " + id, a -> {
                View tab = a.findViewById(id);
                return tab != null && tab.isShown() && tab.isLaidOut() && tab.isEnabled() && tab.performClick();
            });
            destination(id);
        }
        scenario.onActivity(a -> assertTrue(a.findViewById(R.id.settings).performClick()));
        destination(R.id.settings);
        scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
        destination(R.id.today);
        scenario.onActivity(a -> ((androidx.recyclerview.widget.RecyclerView) a.findViewById(R.id.list))
                .scrollToPosition(3));
        click("饮食日记");
        destination(R.id.diary);
        click("记一餐");
        scenario.onActivity(a -> assertTrue(state(a).meals.isEmpty()));
    }

    @androidx.annotation.RequiresApi(29)
    private void sheet(String label) {
        await("sheet " + label, a -> {
            for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                if (root == a.getWindow().getDecorView() || !root.hasWindowFocus()) continue;
                TextView button = find(root, label);
                if (button != null) return button.performClick();
            }
            return false;
        });
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void reviewSkipRestoreAndFinishDuringRest() {
        GymRepository repo = new GymRepository(isolated);
        State seed = repo.write(repo.read(), s -> {
            var plan = Training.editPlan(s, LocalDate.now().toString());
            plan.entries.add(Training.entry(s, "bench-press", 3, 60000, 8, 90));
            plan.entries.add(Training.entry(s, "push-up", 2, null, 10, 60));
            Training.start(s, Training.applyPlan(s, plan), Training.Time.now(
                    InstrumentationRegistry.getInstrumentation().getTargetContext()));
        });
        scenario = ActivityScenario.launch(MainActivity.class);
        destination(R.id.today);
        primary(R.id.primary, "继续训练");
        destination(R.id.workout);
        click("结束本场");
        sheet("返回训练");
        assertEquals(seed.version, repo.read().version);
        primary(R.id.record_set, "60 kg × 8 次");
        await("rest", a -> state(a).active().rest != null);
        await("scroll to skip", a -> {
            TextView skip = locate(a.findViewById(android.R.id.content), "跳过本动作剩余 2 组");
            if (skip == null || !skip.isLaidOut()) return false;
            skip.requestRectangleOnScreen(new android.graphics.Rect(0,0,skip.getWidth(),skip.getHeight()), true);
            return true;
        });
        click("跳过本动作剩余 2 组");
        sheet("跳过 2 组");
        await("focus next", a -> seed.active().entries.get(1).id.equals(state(a).active().focusEntryId));
        assertNotNull(repo.read().active().rest);
        click("切换动作");
        sheet("恢复 2 组");
        await("restored", a -> seed.active().entries.get(0).sets.get(1).id.equals(state(a).active().focusSetId));
        var rows = repo.read().active().entries.get(0).sets;
        assertEquals(Models.Status.DONE, rows.get(0).status);
        assertEquals(Models.Status.PENDING, rows.get(1).status);
        assertEquals(Models.Status.PENDING, rows.get(2).status);
        click("结束本场");
        assertNotNull(repo.read().active().rest);
        sheet("保存 1 组并结束");
        await("finished", a -> state(a).active() == null);
        State saved = repo.read();
        assertEquals(1, Training.history(saved).size());
        assertEquals(Models.Status.SKIPPED, saved.sessions.get(0).entries.get(0).sets.get(1).status);
        assertNull(saved.sessions.get(0).rest);
        assertEquals(Models.Status.PENDING, saved.plans.get(0).entries.get(0).sets.get(1).status);
    }

    private static TextView locate(View v, String label) {
        if (v instanceof TextView t && label.contentEquals(t.getText()) && t.isShown()) return t;
        if (v instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView match = locate(group.getChildAt(i), label);
            if (match != null) return match;
        }
        return null;
    }

    @Test public void workoutPersistsThroughRecreationAndMinimize() {
        GymRepository repo = new GymRepository(isolated);
        State saved = repo.write(repo.read(), s -> {
            var plan = Training.editPlan(s, LocalDate.now().toString());
            plan.entries.add(Training.entry(s, "bench-press", 2, 30000, 10, 90));
            Training.applyPlan(s, plan);
        });
        scenario = ActivityScenario.launch(MainActivity.class);
        await("isolated dataset", a -> state(a) != null && saved.dataset.equals(state(a).dataset));
        destination(R.id.today);
        primary(R.id.primary, "开始训练");
        destination(R.id.workout);
        await("first working set", a -> a.findViewById(R.id.count) != null);
        scenario.onActivity(a -> {
            assertFalse(a.findViewById(R.id.tabs).isShown());
            ((EditText) a.findViewById(R.id.weight)).setText("32.5");
            ((EditText) a.findViewById(R.id.count)).setText("8");
        });
        primary(R.id.record_set, "32.5 kg × 8 次");
        await("rest started", a -> state(a).active() != null && state(a).active().rest != null);
        var session = repo.read().active();
        var first = session.entries.get(0).sets.get(0);
        assertEquals(32500, (int) first.actualGrams);
        assertEquals(8, (int) first.actualCount);
        scenario.recreate();
        destination(R.id.workout);
        click("收起训练");
        destination(R.id.today);
        primary(R.id.primary, "继续训练");
        destination(R.id.workout);
        await("session restored", a -> state(a).active() != null && a.findViewById(R.id.rest) != null && a.findViewById(R.id.rest).isShown());
        assertEquals(session.id, repo.read().active().id);
        assertEquals(first.id, repo.read().active().rest.setId);
    }
}
