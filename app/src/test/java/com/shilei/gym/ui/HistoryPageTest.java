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
    @org.junit.Test public void shortSessionsUseOneDisplayMinuteAcrossHistoryAndReport() {
        assertEquals(1L,ReviewCard.displayedMinutes(0));
        assertEquals(1L,ReviewCard.displayedMinutes(0.1));
        assertEquals(1L,ReviewCard.displayedMinutes(1.1));
        assertEquals(2L,ReviewCard.displayedMinutes(1.5));
    }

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
        if (name.contentEquals(String.valueOf(view.getContentDescription()))) return view;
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

    @Test @Config(qualifiers="w320dp-h640dp-night")
    public void localEvidenceDrillsIntoOriginalSetAndInvalidatesAfterDeletion() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity=controller.get();
            GymViewModel gym=new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor("load",() -> gym.state().getValue()!=null);
            String day=LocalDate.now().toString();
            gym.write(gym.state().getValue(), s -> {
                Plan plan=Training.editPlan(s,day);
                plan.entries.add(Training.entry(s,"bench-press",1,60000,8,0));
                Session w=Training.start(s,Training.applyPlan(s,plan),Training.Time.now(activity));
                Training.complete(s,w.id,w.focusSetId,60000,8,Training.Time.now(activity));
                Training.finish(s,w.id,true,Training.Time.now(activity));
            });
            waitFor("save",() -> !Training.history(gym.state().getValue()).isEmpty());
            State before=gym.state().getValue();
            String session=Training.history(before).get(0).id;
            android.os.Bundle args=new android.os.Bundle();
            args.putString("dataset",before.dataset);
            args.putLong("version",before.version);
            args.putString("workoutId",session);
            EvidenceSheet panel=new EvidenceSheet();
            panel.setArguments(args);
            panel.showNow(activity.getSupportFragmentManager(),"local-evidence");
            root=panel.requireView();
            visible("指定场次 · "+day);
            assertTrue(visible("杠铃卧推 76.0 基线，查看估算依据").performClick());
            assertTrue(visible(day+" · 76.0 kg").performClick());
            visible("动作 1 · 第 1 组 · 60 kg × 8 次");
            assertEquals(before.version,gym.state().getValue().version);
            gym.write(before,s -> Training.deleteHistory(s,session));
            visible("相关记录已变更");
            assertNull(find(root,"动作 1 · 第 1 组"));
            assertNull(find(root,"查看该场实绩"));
        }
    }

    @Test public void localPeriodAndWeekSelectionRecomputeWithoutWriting() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity=controller.get();
            GymViewModel gym=new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor("load",() -> gym.state().getValue()!=null);
            State state=gym.state().getValue();
            android.os.Bundle args=new android.os.Bundle();
            args.putString("dataset",state.dataset);
            args.putLong("version",state.version);
            EvidenceSheet panel=new EvidenceSheet();
            panel.setArguments(args);
            panel.showNow(activity.getSupportFragmentManager(),"local-evidence");
            root=panel.requireView();
            assertTrue(visible("近四周").isSelected());
            assertTrue(((View)visible("第 4 周").getParent()).performClick());
            waitFor("week selected",() -> {
                View week=find(root,"第 4 周");
                return week!=null && ((View)week.getParent()).isSelected();
            });
            assertTrue(visible("近 7 天").performClick());
            waitFor("week bars hidden",() -> find(root,"每周工作组")==null);
            assertTrue(visible("近 7 天").isSelected());
            assertTrue(visible("近四周").performClick());
            visible("每周工作组");
            assertEquals(state.version,gym.state().getValue().version);
        }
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
            visible("教练分析最近四周");
            visible("近 7 天");
            assertTrue(visible("近 4 周").performClick());
            View bar = (View) visible("第 4 周").getParent();
            assertTrue(bar.performClick());
            visible("全部记录");
            assertTrue(((View)visible("第 4 周").getParent()).performClick());
            visible("复盘上次训练");
            assertTrue(visible("历史工具与四周复盘").performClick());
            visible("查看本机四周统计");
            assertTrue(visible("日历").performClick());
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
