package com.shilei.gym.ui;

import static org.junit.Assert.*;
import android.app.Dialog;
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
            waitFor(() -> find(root,"更多训练操作") != null);
            click("更多训练操作");
            record();
            waitFor(() -> gym.state().getValue().active().rest != null);
            Session before = gym.state().getValue().active();
            click("调整本场");
            assertNull(find(sheet(),"添加动作"));
            assertNull(find(sheet(),"本场备注"));
            sheetClick("替换剩余工作组");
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
            if (find(root,"全表")==null) click("更多训练操作");
            click("全表");
            click("返回专注");
            record();
            waitFor(() -> gym.state().getValue().active().lastSetId!=null);
            click("跳过本动作剩余 1 组");
            sheetClick("跳过 1 组");
            waitFor(() -> find(root,"恢复 1 组")!=null);
            click("恢复 1 组");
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
            waitFor(() -> find(root, "核对预计安排") != null);
            assertNull(find(root,"安排"));
            click("核对预计安排");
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
            waitFor(() -> find(root,"AI 排课")!=null);
            assertTrue(activity.findViewById(R.id.plan22_more).performClick());
            draw();
            Dialog more=ShadowDialog.getLatestDialog();
            View menu=more.getWindow().getDecorView();
            assertNotNull(find(menu,"设为休息"));
            assertNull(find(menu,"周期排课与轮换"));
            for (String unused:List.of("交换两天","复制上次训练","只改当天","选用模板","同步模板","取消休息"))
                assertNull(unused,find(menu,unused));
            more.dismiss();
            click("模板");
            assertNull(find(root,"按部位选择训练"));
            click("编辑副本");
            var draft=ShadowDialog.getLatestDialog();
            View contents=draft.getWindow().getDecorView();
            for (String old:List.of("适用场地","增组","减组","组合","沿用目标","备选 0"))
                assertNull(old,find(contents,old));
            editTemplateBench(draft,3);
            sheetClick("＋");
            sheetClick("更新模板动作");
            assertTrue(draft.isShowing());
            draft.dismiss();
            draw();
            click("预览排课");
            assertTrue(gym.state().getValue().templates.isEmpty());
            assertNull(gym.state().getValue().plan(LocalDate.now().toString()));
            sheetClick("确认排课");
            waitFor(() -> gym.state().getValue().plan(LocalDate.now().toString())!=null);
            waitFor(() -> find(root,"AI 排课")!=null);
            assertEquals(3,gym.state().getValue().plans.get(0).entries.get(0).sets.size());
            click("动作库");
            click("胸部");
            click("收藏");
            assertNotNull(find(root,"暂无匹配动作"));
            click("重置筛选");
            var list=(androidx.recyclerview.widget.RecyclerView)root.findViewById(com.shilei.gym.R.id.list);
            assertTrue(find(list.getChildAt(2),"收藏").performClick());
            waitFor(() -> gym.state().getValue().favorites.size()==1);
            click("收藏");
            assertNotNull(find(root,"已收藏"));
            click("杠铃卧推\n胸部 · 杠铃");
            sheetClick("设置目标 · 加入 "+LocalDate.now());
            sheetClick("加入计划");
            waitFor(() -> find(root,"AI 排课")!=null && gym.state().getValue().plans.get(0).entries.size()==5);
            var entries=gym.state().getValue().plans.get(0).entries;
            assertEquals(entries.get(0).exerciseId,entries.get(4).exerciseId);
            assertNotEquals(entries.get(0).id,entries.get(4).id);
        }
    }

    @Test public void emptyDayAndRestDayOfferOnlyApplicableScheduleActions() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();
            root=activity.getWindow().getDecorView();
            var gym=new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor(() -> gym.state().getValue()!=null);
            activity.findViewById(R.id.week).performClick();
            waitFor(() -> activity.findViewById(R.id.plan22_more)!=null);
            assertTrue(activity.findViewById(R.id.plan22_more).performClick());
            assertNull(find(sheet(),"周期排课与轮换"));
            sheetClick("设为休息");
            sheetClick("确认调整");
            waitFor(() -> find(root,"休息日")!=null);
            assertTrue(activity.findViewById(R.id.plan22_more).performClick());
            assertNull(find(sheet(),"调整日程"));
            assertNull(find(sheet(),"设为休息"));
            assertNull(find(sheet(),"顺延一天，选择空白终点"));
            sheetClick("取消休息");
            sheetClick("确认调整");
            waitFor(() -> find(root,"尚未安排")!=null);
            assertTrue(gym.state().getValue().restDays.isEmpty());
            assertTrue(gym.state().getValue().plans.isEmpty());
        }
    }

    private void editTemplateBench(Dialog editor,int groups) {
        var content=editor.getWindow().getDecorView();
        String label="杠铃卧推\n"+groups+" 组 · — kg × 10 次 · 90 秒";
        assertNotNull(label,find(content,label));
        assertTrue(find(content,label).performClick());
        draw();
        assertNotNull(find(sheet(),"工作组数"));
        assertNotNull(find(sheet(),"逐组微调"));
    }

    @Test public void templateCopyAndReplacementRequireSeparateConfirmations() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();
            root=activity.getWindow().getDecorView();
            var gym=new ViewModelProvider(activity).get(GymViewModel.class);
            String today=LocalDate.now().toString();
            waitFor(() -> gym.state().getValue()!=null);
            gym.write(gym.state().getValue(),s -> {
                var original=Training.editPlan(s,today);
                original.entries.add(Training.entry(s,"push-up",1,null,8,60));
                Training.applyPlan(s,original);
            });
            waitFor(() -> gym.state().getValue().plan(today)!=null);
            activity.findViewById(R.id.week).performClick();
            waitFor(() -> find(root,"模板")!=null);
            click("模板");
            click("编辑副本");
            var editor=ShadowDialog.getLatestDialog();
            editTemplateBench(editor,3);
            sheetClick("＋");
            sheetClick("更新模板动作");
            assertTrue(editor.isShowing());
            editTemplateBench(editor,4);
            sheetClick("下移");
            assertTrue(find(editor.getWindow().getDecorView(),"保存模板").performClick());
            waitFor(() -> !gym.state().getValue().templates.isEmpty() && find(root,"编辑")!=null);
            var copy=gym.state().getValue().templates.get(0);
            assertFalse(copy.id.startsWith("seed-"));
            assertEquals("bench-press",copy.entries.get(1).exerciseId);
            assertEquals(4,copy.entries.get(1).sets.size());
            click("预览排课");
            var preview=ShadowDialog.getLatestDialog();
            assertNotNull(find(preview.getWindow().getDecorView(),"确认替换"));
            preview.cancel();
            draw();
            assertEquals(1,gym.state().getValue().plan(today).entries.size());
            click("预览排课");
            sheetClick("确认替换");
            waitFor(() -> copy.id.equals(gym.state().getValue().plan(today).templateId) && find(root,"模板")!=null);
            assertEquals(4,gym.state().getValue().plan(today).entries.get(1).sets.size());
            click("模板");
            click("编辑");
            var savedEditor=ShadowDialog.getLatestDialog();
            editTemplateBench(savedEditor,4);
            sheetClick("−");
            sheetClick("更新模板动作");
            sheetClick("确认减少");
            assertTrue(find(savedEditor.getWindow().getDecorView(),"保存模板").performClick());
            waitFor(() -> gym.state().getValue().templates.get(0).entries.get(1).sets.size()==3);
            assertFalse(ShadowDialog.getLatestDialog().isShowing());
            assertEquals(4,gym.state().getValue().plan(today).entries.get(1).sets.size());
            assertNotNull(find(root,"同步已排日期"));
        }
    }

    @Test @Config(qualifiers="w320dp-h720dp-night")
    public void lockedDayAndReadOnlyDatesNeverOfferTemplateOverwrite() throws Exception {
        try(var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();
            root=activity.getWindow().getDecorView();
            var gym=new ViewModelProvider(activity).get(GymViewModel.class);
            String today=LocalDate.now().toString();
            waitFor(() -> gym.state().getValue()!=null);
            gym.write(gym.state().getValue(),s -> {
                Plan p=Training.editPlan(s,today);
                p.entries.add(Training.entry(s,"push-up",1,null,8,30));
                Training.start(s,Training.applyPlan(s,p),Training.Time.now(activity));
            });
            waitFor(() -> gym.state().getValue().active()!=null);
            activity.findViewById(R.id.week).performClick();
            waitFor(() -> find(root,"模板")!=null);
            click("模板");
            assertNull(find(root,"预览排课"));
            assertNotNull(find(root,"选择可排日期"));
            assertNull(find(root,"继续本场训练"));
            activity.getOnBackPressedDispatcher().onBackPressed();
            draw();
            assertTrue(activity.findViewById(R.id.plan22_more).performClick());
            draw();
            Dialog menu=ShadowDialog.getLatestDialog();
            assertNull(find(menu.getWindow().getDecorView(),"调整日程"));
            assertNull(find(menu.getWindow().getDecorView(),"设为休息"));
            menu.dismiss();
            var host=(androidx.navigation.fragment.NavHostFragment)activity.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            var week=(WeekFragment)host.getChildFragmentManager().getPrimaryNavigationFragment();
            com.shilei.gym.Hub.plan(week,LocalDate.now().minusDays(1).toString());
            draw();
            click("动作库");
            assertNotNull(find(root,"过去的日期只读"));
            click("杠铃卧推\n胸部 · 杠铃");
            assertNotNull(find(ShadowDialog.getLatestDialog().getWindow().getDecorView(),"过去的日期只读，请返回更换日期"));
            assertEquals(1,gym.state().getValue().plans.size());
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

    private GymViewModel startBench(MainActivity activity,int sets,int rest) throws Exception {
        root=activity.getWindow().getDecorView();
        GymViewModel gym=new ViewModelProvider(activity).get(GymViewModel.class);
        waitFor(() -> gym.state().getValue()!=null);
        String day=LocalDate.now().toString();
        gym.write(gym.state().getValue(),s -> {
            Plan p=Training.editPlan(s,day);
            p.entries.add(Training.entry(s,"bench-press",sets,60000,8,rest));
            p.entries.add(Training.entry(s,"bench-press",2,40000,12,rest));
            Training.applyPlan(s,p);
        });
        waitFor(() -> gym.state().getValue().plan(day)!=null);
        click("开始训练");
        waitFor(() -> find(root,"记录第 1 组    60 kg × 8 次")!=null);
        return gym;
    }
    @Test public void workoutAndCorrectionUseCountersAndKeepActualsSeparate() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var gym=startBench(controller.get(),2,0);
            String date=LocalDate.now().toString();
            click("更多训练操作");
            click("调整本组目标");
            assertNull(find(sheet(),"工作组数"));
            assertTrue(find(sheet(),"不计时").isSelected());
            sheetClick("＋");
            sheetClick("60 秒");
            sheetClick("确认目标");
            waitFor(() -> gym.state().getValue().active().entries.get(0).sets.get(0).restSeconds==60);
            var target=gym.state().getValue().active().entries.get(0).sets.get(0);
            assertEquals(62500,(int)target.grams);
            assertEquals(60000,(int)gym.state().getValue().plan(date).entries.get(0).sets.get(0).grams);
            record();
            waitFor(() -> find(root,"已完成 1 组")!=null);
            click("已完成 1 组");
            click("纠错");
            assertNull(find(sheet(),"休息（秒）"));
            assertNull(find(sheet(),"不计时"));
            var actual=gym.state().getValue().active().entries.get(0).sets.get(0);
            sheetClick("＋");
            sheetClick("保存更正");
            waitFor(() -> !actual.actualGrams.equals(gym.state().getValue().active().entries.get(0).sets.get(0).actualGrams));
            var corrected=gym.state().getValue().active().entries.get(0).sets.get(0);
            assertEquals(target.grams,corrected.grams);
            assertEquals(target.id,corrected.id);
            assertEquals(60,corrected.restSeconds);
            assertEquals(Status.DONE,corrected.status);
        }
    }

    @Test public void calculatorOnlyFillsTheCurrentDraftOnConfirmation() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var gym=startBench(controller.get(),2,0);
            long version=gym.state().getValue().version;
            click("本组设置");
            click("重量换算");
            var weight=(TextView)root.findViewById(R.id.weight);
            find(sheet(),"132.277").setText("135");
            assertNotNull(find(sheet(),"61.235"));
            assertEquals("60",weight.getText().toString());
            sheetClick("填回本组 · kg");
            assertEquals("61.235",weight.getText().toString());
            assertEquals(version,gym.state().getValue().version);
            assertEquals(0,TrainingPage.sum(gym.state().getValue().active().entries,Status.DONE));
        }
    }
    @Test public void switchingWorkoutUnitsPreservesDraftRestAndOriginalTargets() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var gym=startBench(controller.get(),2,90);
            long version=gym.state().getValue().version;
            var field=(TextView)root.findViewById(R.id.weight);
            field.setText("2.");
            click("重量 kg ⇄");
            assertEquals("2.",field.getText().toString());
            field.setText("2.5");
            click("重量 kg ⇄");
            waitFor(() -> find(root,"记录第 1 组    5.512 lb × 8 次")!=null);
            assertEquals(version,gym.state().getValue().version);
            assertEquals(com.shilei.gym.training.MassUnit.KG,Units.training());
            ((TextView)root.findViewById(R.id.weight)).setText("0.5");
            controller.recreate();
            root=controller.get().getWindow().getDecorView();
            waitFor(() -> find(root,"记录第 1 组    0.5 lb × 8 次")!=null);
            record();
            waitFor(() -> gym.state().getValue().active().rest!=null);
            var session=gym.state().getValue().active();
            var first=session.entries.get(0).sets.get(0);
            assertEquals(Integer.valueOf(227),first.actualGrams);
            assertEquals(Integer.valueOf(60000),first.grams);
            assertEquals(Integer.valueOf(60000),session.snapshot.entries.get(0).sets.get(0).grams);
            long after=gym.state().getValue().version;
            click("重量 lb ⇄");
            waitFor(() -> find(root,"重量 kg ⇄")!=null);
            assertEquals(after,gym.state().getValue().version);
            assertNotNull(gym.state().getValue().active().rest);
            assertEquals(1,TrainingPage.sum(session.entries,Status.DONE));
        }
    }

    private static View sheet() {
        return ShadowDialog.getLatestDialog().getWindow().getDecorView();
    }
    @Test public void copyDraftToNextKeepsTargetsAndFocusAndRequiresExplicitRecord() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var gym=startBench(controller.get(),2,0);
            ((TextView)root.findViewById(R.id.weight)).setText("62.5");
            ((TextView)root.findViewById(R.id.count)).setText("7");
            click("本组设置");
            long version=gym.state().getValue().version;
            click("复制到下一组");
            sheetClick("复制");
            assertEquals(version,gym.state().getValue().version);
            assertEquals(0,TrainingPage.sum(gym.state().getValue().active().entries,Status.DONE));
            record();
            waitFor(() -> find(root,"记录第 2 组    62.5 kg × 7 次")!=null);
            var second=gym.state().getValue().active().entries.get(0).sets.get(1);
            assertEquals(60000,(int)second.grams);
            assertEquals(8,(int)second.count);
            assertNull(second.actualGrams);
            assertNull(second.actualCount);
        }
    }
    @Test public void trainingPreviewAndTipsUseTheSameBenchIllustration() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            startBench(controller.get(),2,90);
            var tips=find(root,"查看要点 ›");
            assertNotNull(tips);
            assertBenchDiagram(root);
            assertTrue(((View)tips.getParent()).performClick());
            draw();
            assertBenchDiagram(ShadowDialog.getLatestDialog().getWindow().getDecorView());
            sheetClick("返回训练");
            assertNotNull(find(root,"查看要点 ›"));
        }
    }

    private static void assertBenchDiagram(View root) {
        var matches=new ArrayList<View>();
        root.findViewsWithText(matches,"动作示范",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertEquals(1,matches.size());
        var image=(android.widget.ImageView)matches.get(0);
        var expected=(android.graphics.drawable.BitmapDrawable)image.getContext()
                .getDrawable(R.drawable.gymbells_demo_barbell_bench_press);
        var actual=(android.graphics.drawable.BitmapDrawable)image.getDrawable();
        assertTrue(expected.getBitmap().sameAs(actual.getBitmap()));
    }

    @Test public void foldedToolsAndLastTenSecondsPreserveInputUntilExplicitRecord() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            android.provider.Settings.Global.putInt(controller.get().getContentResolver(),android.provider.Settings.Global.BOOT_COUNT,2);
            var gym=startBench(controller.get(),2,9);
            assertNull(find(root,"全表"));
            assertNull(find(root,"上次  暂无可比记录"));
            assertNotNull(find(root,"查看要点 ›"));
            assertNull(find(root,"移除此组"));
            click("本组设置");
            assertNotNull(find(root,"移除此组"));
            assertNotNull(find(root,"RIR / RPE"));
            click("本组设置");
            assertNull(find(root,"移除此组"));
            record();
            waitFor(() -> find(root,"即将结束 · 准备好")!=null);
            assertTrue(((TextView)root.findViewById(R.id.clock)).getText().toString().matches("00:0[1-9]"));
            assertNull(find(root,"查看要点 ›"));
            assertTrue(root.findViewById(R.id.rest_glyph).isShown());
            assertNull(find(root,"纠错"));
            click("已完成 1 组");
            assertNotNull(find(root,"纠错"));
            ((TextView)root.findViewById(R.id.weight)).setText("64");
            click("更多训练操作");
            assertNotNull(find(root,"跳过本动作剩余 1 组"));
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(10,TimeUnit.SECONDS);
            assertTrue(find(root,"休息结束，可以继续训练").isShown());
            assertNotNull(find(root,"查看要点 ›"));
            assertNotNull(find(root,"记录第 2 组    64 kg × 8 次"));
            assertTrue(find(root,"全表").isShown());
            assertEquals(1,TrainingPage.sum(gym.state().getValue().active().entries,Status.DONE));
        }
    }
    @Test public void reviewCanCancelAbandonOrRejectConcurrentChange() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var gym=startBench(controller.get(),1,90);
            long before=gym.state().getValue().version;
            click("结束本场");
            assertNotNull(find(sheet(),"还没有记录工作组"));
            sheetClick("返回训练");
            assertEquals(before,gym.state().getValue().version);
            click("结束本场");
            var stale=find(sheet(),"放弃本场");
            var w=gym.state().getValue().active();
            gym.write(gym.state().getValue(),s -> Training.complete(s,w.id,w.entries.get(0).sets.get(0).id,
                    62500,8,Training.Time.now(controller.get())));
            waitFor(() -> gym.state().getValue().active().rest!=null);
            stale.performClick();
            draw();
            assertNotNull(gym.state().getValue().active());
            click("结束本场");
            assertNotNull(find(sheet(),"已完成 1 个工作组"));
            assertNotNull(find(sheet(),"总重实际容量 500 kg·次"));
            assertNotNull(find(sheet(),"将跳过 第 1 组、第 2 组"));
            assertNull(find(sheet(),"放弃本场"));
            sheetClick("返回训练");
            assertTrue(root.findViewById(R.id.skip_rest).isShown());
            click("撤销记录");
            waitFor(() -> gym.state().getValue().active().lastSetId==null);
            click("结束本场");
            sheetClick("放弃本场");
            waitFor(() -> gym.state().getValue().active()==null);
            assertTrue(Training.history(gym.state().getValue()).isEmpty());
        }
    }
    private View awaitRedrawnAction(int id) throws Exception {
        // Drain callbacks without advancing the simulated monotonic clock.
        for (int retry=0; retry<200; retry++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            View action=root.findViewById(id);
            if (action!=null && action.isShown() && action.isEnabled()) return action;
            Thread.sleep(10);
        }
        throw new AssertionError("Missing primary action " + id);
    }

    @Test public void doubleTapAcrossRecordAndSkipRestCannotTriggerOppositeAction() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var gym=startBench(controller.get(),3,90);
            assertTrue(awaitRedrawnAction(R.id.record_set).performClick());
            View skip=awaitRedrawnAction(R.id.skip_rest);
            assertTrue(skip.performClick());
            assertNotNull(gym.state().getValue().active().rest);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
            assertNotNull(gym.state().getValue().active().rest);
            assertSame(skip,root.findViewById(R.id.skip_rest));
            assertTrue(skip.performClick());
            View next=awaitRedrawnAction(R.id.record_set);
            assertTrue(next.performClick());
            assertTrue(next.isEnabled());
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
            assertNull(gym.state().getValue().active().rest);
            assertEquals(1,TrainingPage.sum(gym.state().getValue().active().entries,Status.DONE));
            assertTrue(next.performClick());
            waitFor(() -> TrainingPage.sum(gym.state().getValue().active().entries,Status.DONE)==2);
        }
    }

    @Test public void duplicateExercisesKeepDraftRestAndLatestUndoAcrossManualFocus() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var gym=startBench(controller.get(),1,90);
            ((TextView)root.findViewById(R.id.weight)).setText("62.5");
            TextView save=find(root,"记录第 1 组    62.5 kg × 8 次");
            save.performClick();
            save.performClick();
            waitFor(() -> find(root,"已记录 · 动作 1 · 杠铃卧推 第 1 组")!=null);
            var oldUndo=root.findViewById(R.id.undo_record);
            assertFalse(root.findViewById(R.id.record_set).isShown());
            assertEquals("40",((TextView)root.findViewById(R.id.weight)).getText().toString());
            ((TextView)root.findViewById(R.id.weight)).setText("43");
            click("＋15 秒");
            waitFor(() -> gym.state().getValue().active().rest.seconds>90);
            click("切换动作");
            sheetClick("1 · 杠铃卧推\n已记 1 组 · 待练 0 组 · 跳过 0 组");
            waitFor(() -> find(root,"该动作已完成")!=null);
            assertTrue(root.findViewById(R.id.skip_rest).isShown());
            click("跳过休息");
            waitFor(() -> gym.state().getValue().active().rest==null);
            click("继续练 · 杠铃卧推");
            waitFor(() -> find(root,"记录第 1 组    43 kg × 12 次")!=null);
            record();
            waitFor(() -> find(root,"已记录 · 动作 2 · 杠铃卧推 第 1 组")!=null);
            oldUndo.performClick();
            draw();
            assertEquals(2,TrainingPage.sum(gym.state().getValue().active().entries,Status.DONE));
            click("撤销记录");
            waitFor(() -> find(root,"记录第 1 组    43 kg × 12 次")!=null);
            assertNull(gym.state().getValue().active().rest);
            assertEquals(1,TrainingPage.sum(gym.state().getValue().active().entries,Status.DONE));
        }
    }
    @Test public void zeroRestAndSkipRestoreDoNotCountSkippedGroupsOrTransferDrafts() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var gym=startBench(controller.get(),3,0);
            record();
            waitFor(() -> find(root,"本场 1/5 组")!=null);
            assertNotNull(find(root,"撤销记录"));
            assertTrue(root.findViewById(R.id.record_set).isShown());
            ((TextView)root.findViewById(R.id.count)).setText("7");
            click("更多训练操作");
            click("跳过本动作剩余 2 组");
            sheetClick("跳过 2 组");
            waitFor(() -> find(root,"记录第 1 组    40 kg × 12 次")!=null);
            assertNull(find(root,"撤销记录"));
            assertNotNull(find(root,"本场 1/5 组"));
            click("切换动作");
            sheetClick("恢复 2 组");
            waitFor(() -> find(root,"记录第 2 组    60 kg × 7 次")!=null);
            var active=gym.state().getValue().active();
            assertEquals(1,TrainingPage.sum(active.entries,Status.DONE));
            assertEquals(4,TrainingPage.sum(active.entries,Status.PENDING));
            if (find(root,"全表")==null) click("更多训练操作");
            click("全表");
            var before=new ViewModelProvider(controller.get()).get(WorkoutFragment.Inputs.class);
            var saved=new androidx.lifecycle.SavedStateHandle();
            saved.set("draft",before.save());
            var restored=new WorkoutFragment.Inputs(saved);
            restored.bind(gym.state().getValue());
            assertTrue(restored.table);
            assertTrue(restored.rows.values().stream().anyMatch(values -> values[1].equals("7")));
            State swapped=new State();
            swapped.sessions.add(active);
            restored.bind(swapped);
            assertTrue(restored.rows.isEmpty());
            assertFalse(restored.table);
        }
    }

    @Test @Config(qualifiers="w320dp-h680dp-night")
    public void recreatedOwnerRestoresLargeTextDraftAndTimerExpiryNeverRecords() throws Exception {
        android.os.Bundle state=new android.os.Bundle();
        float original=RuntimeEnvironment.getFontScale();
        RuntimeEnvironment.setFontScale(1.45f);
        try {
            var first=Robolectric.buildActivity(MainActivity.class).setup();
            android.provider.Settings.Global.putInt(first.get().getContentResolver(),android.provider.Settings.Global.BOOT_COUNT,2);
            startBench(first.get(),3,15);
            record();
            waitFor(() -> find(root,"跳过休息")!=null);
            ((TextView)root.findViewById(R.id.weight)).setText("61.5");
            first.pause().saveInstanceState(state).stop().destroy();
            try (var second=Robolectric.buildActivity(MainActivity.class).setup(state)) {
                root=second.get().getWindow().getDecorView();
                waitFor(() -> root.findViewById(R.id.weight)!=null);
                assertEquals("61.5",((TextView)root.findViewById(R.id.weight)).getText().toString());
                click("结束本场");
                var review=ShadowDialog.getLatestDialog();
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(18,TimeUnit.SECONDS);
                assertTrue(review.isShowing());
                sheetClick("返回训练");
                var primary=find(root,"记录第 2 组    61.5 kg × 8 次");
                assertNotNull(primary);
                assertTrue(primary.isShown());
                assertTrue(primary.getGlobalVisibleRect(new android.graphics.Rect()));
                var restored=new ViewModelProvider(second.get()).get(GymViewModel.class);
                assertEquals(1,TrainingPage.sum(restored.state().getValue().active().entries,Status.DONE));
                assertTrue(find(root,"撤销记录").isShown());
            }
        } finally {
            RuntimeEnvironment.setFontScale(original);
        }
    }
}
