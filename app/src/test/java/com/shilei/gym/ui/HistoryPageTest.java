package com.shilei.gym.ui;

import static org.junit.Assert.*;
import android.os.Looper;
import android.view.*;
import android.widget.TextView;
import androidx.lifecycle.ViewModelProvider;
import com.shilei.gym.MainActivity;
import com.shilei.gym.R;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import java.time.LocalDate;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w390dp-h900dp")
public class HistoryPageTest {
    private View root;
    private GymDatabase database;
    @Before public void isolate() {
        database = androidx.room.Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GymDatabase.class).build();
        org.robolectric.util.ReflectionHelpers.setStaticField(GymDatabase.class,"instance",database);
    }
    @After public void release() {
        database.close();
        org.robolectric.util.ReflectionHelpers.setStaticField(GymDatabase.class,"instance",null);
    }

    private static void waitFor(String label, BooleanSupplier ready) throws Exception {
        for (int n=0; n<100 && !ready.getAsBoolean(); n++) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS);
            Thread.sleep(20);
        }
        assertTrue(label,ready.getAsBoolean());
    }

    private static View find(View view, String name) {
        if (view.getVisibility()!=View.VISIBLE) return null;
        if (view instanceof TextView text && text.getText().toString().startsWith(name)) return text;
        if (view instanceof HistoryChart && name.equals("chart")) return view;
        if (view instanceof ViewGroup group) {
            for (int i=0; i<group.getChildCount(); i++) {
                View found = find(group.getChildAt(i),name);
                if (found != null) return found;
            }
        }
        return null;
    }
    private View visible(String prefix) throws Exception {
        waitFor(prefix,() -> find(root,prefix) != null);
        return find(root,prefix);
    }

    @Test public void calendarAndReportsReachExactTrainingDetails() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            root = activity.getWindow().getDecorView();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor("load",() -> gym.state().getValue()!=null);
            String day = LocalDate.now().toString();
            gym.write(gym.state().getValue(), s -> {
                Plan plan = Training.editPlan(s, day);
                plan.entries.add(Training.entry(s,"bench-press",1,60000,8,0));
                Session w = Training.start(s,Training.applyPlan(s,plan),Training.Time.now(activity));
                Training.complete(s,w.id,w.entries.get(0).sets.get(0).id,60000,8,Training.Time.now(activity));
                Training.finish(s,w.id,true,Training.Time.now(activity));
            });
            waitFor("save",() -> !Training.history(gym.state().getValue()).isEmpty());
            assertTrue(activity.findViewById(R.id.history).performClick());
            visible("本月 1 天 · 1 组");
            assertTrue(visible("报告").performClick());
            visible("1 天 · 1 场 · 1 组");
            visible("排课完成 1/1");
            assertTrue(visible("动作").performClick());
            visible("最近一次  480 kg·次");
            assertTrue(visible("估算力量").performClick());
            visible("估算 e1RM 76 kg");
            assertTrue(visible("chart").performClick());
            visible("训练详情");
            visible("纠错");
        }
    }
}
