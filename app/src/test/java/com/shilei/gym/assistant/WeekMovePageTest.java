package com.shilei.gym.assistant;

import static com.shilei.gym.agent.WeekSurvey.Key.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.room.Room;
import com.shilei.gym.MainActivity;
import com.shilei.gym.R;
import com.shilei.gym.agent.WeekSurvey.Answer;
import com.shilei.gym.data.*;
import com.shilei.gym.training.Training;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w320dp-h640dp-night")
public class WeekMovePageTest {
    private GymDatabase db;
    private View root;

    @Before public void init() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GymDatabase.class)
                .allowMainThreadQueries().build();
        ReflectionHelpers.setStaticField(GymDatabase.class, "instance", db);
    }
    @After public void close() {
        ReflectionHelpers.setStaticField(GymDatabase.class, "instance", null);
        db.close();
    }
    private List<View> find(View v, String prefix) {
        List<View> result = new ArrayList<>();
        if (v instanceof TextView t && t.getText().toString().startsWith(prefix)) result.add(t);
        if (v instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) result.addAll(find(group.getChildAt(i), prefix));
        return result;
    }
    private View sheet() {
        var dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog();
        return dialog!=null && dialog.isShowing()?dialog.getWindow().getDecorView():null;
    }
    private static void await(BooleanSupplier ready, String description) throws Exception {
        for (int i = 0; i < 500; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if (ready.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail(description);
    }
    @Test public void targetCancelsAndSourceRestoresBothChangesWithNewPreviews() throws Exception {
        Clock clock = Clock.systemDefaultZone();
        LocalDate monday = LocalDate.now(clock).with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        String wed = monday.plusDays(2).toString(), fri = monday.plusDays(4).toString();
        GymRepository repo = new GymRepository(db);
        State state = repo.write(repo.read(), s -> {
            Models.Plan plan = Training.editPlan(s, wed);
            plan.entries.add(Training.entry(s, "push-up", 2, null, 10, 60));
            Training.applyPlan(s, plan);
        });
        WeekSessions sessions = new WeekSessions(db, clock, () -> -1);
        WeekSessions.View form = sessions.create(state);
        Answer days = new Answer(AVAILABILITY, "1");
        days.days.addAll(List.of(2, 4));
        Answer equipment = new Answer(EQUIPMENT);
        equipment.items.add("徒手");
        Answer move = new Answer(EXISTING);
        move.days.add(2);
        move.overrides.put(2, "4");
        for (Answer a : List.of(new Answer(WEEK, monday.toString()), new Answer(GOAL, "增肌"),
                new Answer(EXPERIENCE, "规律训练"), days, new Answer(DURATION, "45"), equipment,
                new Answer(STYLE, "全身"), new Answer(EXCLUSIONS), move))
            form = sessions.answer(form, state, a, a.key.prompt);
        WeekPlanner planner = new WeekPlanner(state, form.survey(), clock);
        var initial = sessions.preview(form, planner.blank(form.header().answers, form.header().zone), "本地", null, () -> true);

        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null, "数据");
            root = activity.getWindow().getDecorView();
            NavHostFragment host = (NavHostFragment) activity.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            var args=new android.os.Bundle();
            args.putString("sessionId",initial.id());
            host.getNavController().navigate(R.id.weekly,args);
            String cancel = "取消整项换日", restore = "恢复整项换日";
            await(() -> !find(root,"核对并导入").isEmpty(),"打开当前草案");
            assertEquals(R.id.coach,host.getNavController().getCurrentDestination().getId());
            assertTrue(find(root,"核对并导入").get(0).performClick());
            await(() -> find(sheet(), cancel).size() == 2, cancel);
            assertTrue(find(sheet(), cancel).get(1).performClick());
            await(() -> find(sheet(), restore).size() == 2, restore);
            var off = sessions.open(state.dataset, initial.id()).draft();
            assertTrue(off.preview > initial.draft().preview);
            assertFalse(off.selected.contains(2));
            assertFalse(off.selected.contains(4));
            assertTrue(find(sheet(), restore).get(0).performClick());
            await(() -> find(sheet(), cancel).size() == 2, cancel);
            var on = sessions.open(state.dataset, initial.id()).draft();
            assertTrue(on.preview > off.preview);
            assertTrue(on.selected.containsAll(List.of(2, 4)));
            assertNull(on.plans[2]);
            assertEquals(fri, on.plans[4].day);
            assertEquals("push-up", on.plans[4].entries.get(0).exerciseId);
            assertEquals(state.version, repo.read().version);
            assertNotNull(repo.read().plan(wed));
            assertNull(repo.read().plan(fri));
        }
    }
}
