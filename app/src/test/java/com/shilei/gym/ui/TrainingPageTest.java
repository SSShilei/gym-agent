package com.shilei.gym.ui;

import static org.junit.Assert.*;
import android.app.Dialog;
import android.os.Looper;
import android.view.*;
import android.widget.TextView;
import androidx.lifecycle.ViewModelProvider;
import com.shilei.gym.MainActivity;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w390dp-h900dp")
public class TrainingPageTest {
    private View root;
    private GymDatabase database;
    @org.junit.Before public void isolate() {
        database = androidx.room.Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GymDatabase.class).build();
        org.robolectric.util.ReflectionHelpers.setStaticField(GymDatabase.class,"instance",database);
    }
    @org.junit.After public void release() {
        database.close();
        org.robolectric.util.ReflectionHelpers.setStaticField(GymDatabase.class,"instance",null);
    }
    private static void draw() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS);
    }
    private static void waitFor(BooleanSupplier ready) throws Exception {
        for (int n=0; n<100 && !ready.getAsBoolean(); n++) {
            draw();
            Thread.sleep(20);
        }
        draw();
        assertTrue("页面或数据未更新", ready.getAsBoolean());
    }
    private static TextView find(View view, String name) {
        if (view.getVisibility()!=View.VISIBLE) return null;
        if (view instanceof TextView text && name.contentEquals(text.getText())) return text;
        if (view instanceof ViewGroup group) {
            for (int i=0; i<group.getChildCount(); i++) {
                TextView found = find(group.getChildAt(i),name);
                if (found != null) return found;
            }
        }
        return null;
    }
    private void click(String name) {
        TextView view = find(root,name);
        assertNotNull(name,view);
        assertTrue(name,view.performClick());
        draw();
    }
    private void record() {
        View record=root.findViewById(com.shilei.gym.R.id.record_set);
        assertNotNull(record);
        assertTrue(record.isShown());
        assertTrue(record.performClick());
        draw();
    }
    @Test public void workoutSurvivesMinimizeAndSavesHistory() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            root = activity.getWindow().getDecorView();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor(() -> gym.state().getValue()!=null);
            String day = LocalDate.now().toString();
            State initial = gym.state().getValue();
            gym.write(initial, s -> {
                Plan plan = Training.editPlan(s, day);
                Exercise e = Training.exercises(s).get(0);
                plan.entries.add(Training.entry(s,e.id,2,null,10,90));
                plan.entries.add(Training.entry(s,e.id,1,null,10,90));
                Training.applyPlan(s,plan);
            });
            waitFor(() -> gym.state().getValue().plan(day)!=null && find(root,"开始训练") != null);
            click("开始训练");
            waitFor(() -> find(root,"收起训练") != null);
            record();
            waitFor(() -> gym.state().getValue().active().rest != null);
            String session = gym.state().getValue().active().id;
            android.widget.EditText weight = root.findViewById(com.shilei.gym.R.id.weight);
            assertNotNull(weight);
            weight.setText("42.5");
            long version = gym.state().getValue().version;
            click("＋15 秒");
            waitFor(() -> gym.state().getValue().version > version);
            android.widget.EditText rebound = root.findViewById(com.shilei.gym.R.id.weight);
            assertEquals("42.5", rebound.getText().toString());
            click("收起训练");
            click("继续训练");
            assertEquals(session,gym.state().getValue().active().id);
            assertEquals("42.5", ((android.widget.EditText)root.findViewById(com.shilei.gym.R.id.weight)).getText().toString());
            click("结束本场");
            Dialog dialog = ShadowDialog.getLatestDialog();
            assertTrue(dialog.isShowing());
            assertTrue(find(dialog.getWindow().getDecorView(),"保存 1 组并结束").performClick());
            waitFor(() -> find(root,"查看本次训练") != null);
            assertNotNull(find(root,"训练报告"));
            assertEquals(1,Training.history(gym.state().getValue()).size());
            click("查看本次训练");
            assertNotNull(find(root,"训练详情"));
            assertNull(find(root,"完成"));
            assertNotNull(find(root,"纠错"));
        }
    }

    @Test public void createPlanFromPickerThenAdjustOnlyUnfinishedWork() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            root = activity.getWindow().getDecorView();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor(() -> find(root,"建立计划") != null);
            click("建立计划");
            click("＋ 添加动作");
            Dialog picker = ShadowDialog.getLatestDialog();
            String day = LocalDate.now().toString();
            View content = picker.getWindow().getDecorView();
            assertTrue(find(content, "＋ 添加").performClick());
            waitFor(() -> gym.state().getValue().plan(day) != null);
            assertTrue(picker.isShowing());
            assertTrue(find(content, "＋ 添加").performClick());
            waitFor(() -> gym.state().getValue().plan(day).entries.size() == 2);
            picker.dismiss();
            draw();
            click("开始训练");
            waitFor(() -> find(root,"调整本场") != null);
            record();
            waitFor(() -> gym.state().getValue().active().rest != null);
            Session before = gym.state().getValue().active();
            click("调整本场");
            Dialog options = ShadowDialog.getLatestDialog();
            android.widget.ListView menu = ((androidx.appcompat.app.AlertDialog) options).getListView();
            menu.performItemClick(menu.getChildAt(0),0,menu.getItemIdAtPosition(0));
            draw();
            Exercise replacement = Training.search(gym.state().getValue(), "", "", "").get(1);
            String label = replacement.name + "\n" + replacement.equipment + " · " + replacement.muscle;
            View choices = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            assertTrue(find(choices,label).performClick());
            draw();
            View replace = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            assertTrue(find(replace,"确认替换").performClick());
            waitFor(() -> gym.state().getValue().active().entries.size() == 3);
            Session after = gym.state().getValue().active();
            assertEquals(before.rest.setId, after.rest.setId);
            assertEquals(before.entries.get(1).id,after.entries.get(2).id);
            assertEquals(Status.DONE, after.entries.get(0).sets.get(0).status);
            assertEquals(replacement.id, after.entries.get(1).exerciseId);
            assertEquals(2,after.entries.get(1).sets.size());
        }
    }
    private void sheetClick(String name) {
        Dialog dialog=ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        TextView option=find(dialog.getWindow().getDecorView(),name);
        assertNotNull(name,option);
        assertTrue(name,option.performClick());
        draw();
    }

    @Test @Config(qualifiers="w320dp-h680dp-night")
    public void emptyFreeTabPersistsAndSupportsUndoAndEarlyFinish() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity=controller.get();
            root=activity.getWindow().getDecorView();
            GymViewModel gym=new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor(() -> find(root,"开始训练")!=null);
            click("开始训练");
            click("其他");
            assertFalse(find(root,"下一步 · 0 项").isEnabled());
            click("核心");
            click("添加");
            waitFor(() -> find(root,"下一步 · 1 项")!=null);
            click("练背日");
            assertNotNull(find(root,"下一步 · 4 项"));
            click("其他");
            click("下一步 · 1 项");
            click("开始训练");
            waitFor(() -> gym.state().getValue().active()!=null && root.findViewById(com.shilei.gym.R.id.record_set)!=null);
            assertTrue(gym.state().getValue().plans.isEmpty());
            assertEquals("自由训练",gym.state().getValue().active().snapshot.title);
            record();
            waitFor(() -> gym.state().getValue().active().lastSetId!=null);
            click("撤销记录");
            waitFor(() -> gym.state().getValue().active().lastSetId==null);
            assertNull(gym.state().getValue().active().rest);
            click("全表");
            click("返回专注");
            record();
            waitFor(() -> gym.state().getValue().active().lastSetId!=null);
            click("跳过本动作剩余 2 组");
            sheetClick("跳过 2 组");
            waitFor(() -> find(root,"恢复 2 组")!=null);
            click("恢复 2 组");
            waitFor(() -> root.findViewById(com.shilei.gym.R.id.record_set)!=null);
            click("结束本场");
            sheetClick("保存 1 组并结束");
            waitFor(() -> find(root,"训练报告")!=null);
            Session w=Training.history(gym.state().getValue()).get(0);
            assertEquals(Status.DONE,w.entries.get(0).sets.get(0).status);
            assertEquals(Status.SKIPPED,w.entries.get(0).sets.get(1).status);
        }
    }

    @Test public void unavailableForecastOffersSettingsInsteadOfCrashing() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            root = activity.getWindow().getDecorView();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor(() -> gym.state().getValue() != null);
            gym.write(gym.state().getValue(), s -> {
                Schedule schedule = new Schedule();
                schedule.startDay = LocalDate.now().minusWeeks(2).toString();
                schedule.mode = "fixed";
                schedule.enabled = true;
                for (int i = 0; i < 7; i++) {
                    Slot slot = new Slot();
                    slot.templateId = "seed-five";
                    schedule.slots.add(slot);
                }
                com.shilei.gym.training.Planning.save(s, schedule);
                Profile profile = Training.profile(s);
                profile.gear.stream().filter(g -> "杠铃".equals(g.name)).forEach(g -> g.enabled = false);
                Training.saveProfile(s, profile);
            });
            waitFor(() -> !gym.state().getValue().schedules.isEmpty());
            activity.findViewById(com.shilei.gym.R.id.week).performClick();
            waitFor(() -> find(root, "查看预计安排") != null);
            click("安排");
            var menu = (androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog();
            var list = menu.getListView();
            assertEquals("查看预计安排", list.getItemAtPosition(2));
            list.performItemClick(list.getChildAt(2), 2, 2);
            draw();
            assertNotNull(find(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "前往设置"));
            assertTrue(gym.state().getValue().plans.isEmpty());
        }
    }

    @Test public void planTabsAndFavoriteWorkOffline() throws Exception {
        try(var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity=controller.get();
            root=activity.getWindow().getDecorView();
            GymViewModel gym=new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor(() -> gym.state().getValue()!=null);
            activity.findViewById(com.shilei.gym.R.id.week).performClick();
            waitFor(() -> find(root,"周期排课")!=null);
            click("模板");
            click("预览排课");
            sheetClick("确认排课");
            waitFor(() -> gym.state().getValue().plan(LocalDate.now().toString())!=null);
            click("动作库");
            click("胸部");
            click("收藏");
            assertNotNull(find(root,"无匹配动作，请检查筛选或器械设置。"));
            click("收藏");
            var list=(androidx.recyclerview.widget.RecyclerView)root.findViewById(com.shilei.gym.R.id.list);
            assertTrue(find(list.getChildAt(2),"收藏").performClick());
            waitFor(() -> gym.state().getValue().favorites.size()==1);
            click("收藏");
            assertNotNull(find(root,"已收藏"));
        }
    }

    @Test public void comparisonRequiresMatchingLoadAndExcludesWarmups() {
        State s = new State();
        String exercise = Training.exercises(s).get(0).id;
        Entry target = Training.entry(s,exercise,1,null,8,0);
        Session current = new Session(), past = new Session();
        current.startedAt = 20;
        past.endedAt = 10;
        Entry original = Training.entry(s,exercise,3,null,10,0);
        past.entries.add(original);
        original.sets.get(0).warmup = true;
        original.sets.get(0).status = original.sets.get(1).status = Status.DONE;
        original.sets.get(2).status = Status.SKIPPED;
        List<Session> history = Collections.singletonList(past);
        assertEquals(1,WorkoutFragment.previous(history,current,target).size());
        target.load = original.load == Load.TOTAL ? Load.EACH : Load.TOTAL;
        assertTrue(WorkoutFragment.previous(history,current,target).isEmpty());
    }
}
