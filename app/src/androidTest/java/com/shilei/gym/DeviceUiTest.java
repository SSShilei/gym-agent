package com.shilei.gym;

import static org.junit.Assert.*;

import android.os.*;
import android.graphics.Bitmap;
import android.view.Window;
import android.view.PixelCopy;
import java.io.FileOutputStream;
import java.math.BigDecimal;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import com.shilei.gym.body.Body;
import com.shilei.gym.nutrition.*;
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
import com.shilei.gym.training.Planning;
import com.shilei.gym.training.Training;
import java.lang.reflect.Field;
import java.time.LocalDate;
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
        long deadline = SystemClock.elapsedRealtime() + 12000;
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

    private Window screenshotWindow(MainActivity a) {
        var fm = a.getSupportFragmentManager();
        for (var f : fm.getFragments()) if (f instanceof androidx.fragment.app.DialogFragment d
                && d.getDialog()!=null && d.requireDialog().getWindow().getDecorView().hasWindowFocus())
            return d.requireDialog().getWindow();
        var host = (NavHostFragment) fm.findFragmentById(R.id.nav_host);
        var page = host.getChildFragmentManager().getPrimaryNavigationFragment();
        if (page instanceof com.shilei.gym.ui.BodyFragment || page instanceof com.shilei.gym.ui.DiaryFragment) try {
            var field = Class.forName("com.shilei.gym.ui.HealthPage").getDeclaredField("dialogs");
            field.setAccessible(true);
            for (Object value : (java.util.Set<?>)field.get(page)) {
                var dialog = (android.app.Dialog)value;
                if (dialog.isShowing() && dialog.getWindow().getDecorView().hasWindowFocus()) return dialog.getWindow();
            }
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
        if (page instanceof com.shilei.gym.ui.TrainingPage) try {
            var field = com.shilei.gym.ui.TrainingPage.class.getDeclaredField("dialogs");
            field.setAccessible(true);
            for (Object value : (java.util.List<?>)field.get(page)) {
                var dialog=(android.app.Dialog)value;
                if (dialog.isShowing() && dialog.getWindow().getDecorView().hasWindowFocus()) return dialog.getWindow();
            }
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
        return a.getWindow();
    }

    private void capture(String name) throws Exception {
        if (Build.VERSION.SDK_INT < 26 || !"true".equals(InstrumentationRegistry.getArguments().getString("workoutShots"))) return;
        SystemClock.sleep(550);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Bitmap> screenshot = new AtomicReference<>();
        AtomicInteger status = new AtomicInteger(-1);
        scenario.onActivity(a -> {
            Window window = screenshotWindow(a);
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

    private static void reveal(View item) {
        item.requestRectangleOnScreen(new android.graphics.Rect(0,0,item.getWidth(),item.getHeight()),true);
    }

    private void scrollClick(String label) {
        await(label, a -> {
            TextView v=locate(a.findViewById(android.R.id.content),label);
            if (v==null) {
                androidx.recyclerview.widget.RecyclerView list = a.findViewById(R.id.list);
                if (list!=null) list.scrollBy(0,Math.max(1,list.getHeight()/2));
                return false;
            }
            if (!v.isLaidOut()) return false;
            if (!v.getGlobalVisibleRect(new android.graphics.Rect())) { reveal(v); return false; }
            View target=v;
            while(!target.isClickable() && target.getParent() instanceof View parent) target=parent;
            return target.isEnabled() && target.performClick();
        });
    }

    private void tab(int id) {
        scenario.onActivity(a -> assertTrue(a.findViewById(id).performClick()));
        destination(id);
    }

    private static void history(State s, LocalDate date, int grams) {
        var time= new Training.Time(date.atTime(10,0).atZone(java.time.ZoneId.systemDefault())
                .toInstant().toEpochMilli(), 1000,1,java.time.ZoneId.systemDefault().getId());
        var plan=Training.editPlan(s,date.toString());
        for (String id : new String[]{"bench-press","push-up","pushdown"}) {
            var e=Training.entry(s,id,3,id.equals("push-up")?null:Integer.valueOf(id.equals("pushdown")?15000:grams),8,90);
            e.slotId=id;
            plan.entries.add(e);
        }
        var active=Training.start(s,Training.applyPlan(s,plan),time);
        for(var e:active.entries) for(var row:e.sets)
            Training.complete(s,active.id,row.id,row.grams,row.count,time);
        Training.finish(s,active.id,false,new Training.Time(time.wall()+2400000L,2401000,1,time.zone()));
    }

    private void dashboard(int rest) {
        dashboard(rest,true);
    }

    private void dashboard(int rest,boolean scheduledToday) {
        dashboard(rest,scheduledToday,false);
    }

    private void dashboard(int rest,boolean scheduledToday,boolean visualSample) {
        GymRepository repo = new GymRepository(isolated);
        LocalDate date = LocalDate.now();
        State seed=repo.write(repo.read(),s -> {
            history(s,date.minusDays(5),57500);
            history(s,date.minusDays(2),60000);
            if (scheduledToday) {
                var plan=Training.editPlan(s,date.toString());
                plan.title="练胸日";
                if (visualSample) {
                    plan.entries.add(Training.entry(s,"bench-press",3,60000,8,90));
                    plan.entries.add(Training.entry(s,"incline-dumbbell",5,20000,10,90));
                    plan.entries.add(Training.entry(s,"pec-deck",2,35000,12,60));
                } else for(String id:new String[]{"bench-press","push-up","pushdown"}) {
                    var e=Training.entry(s,id,3,id.equals("push-up")?null:Integer.valueOf(id.equals("pushdown")?15000:60000),8,rest);
                    e.progression="linear";
                    e.slotId=id;
                    plan.entries.add(e);
                }
                Training.applyPlan(s,plan);
            }
            for(int i=0;i<7;i++) {
                LocalDate d=date.minusDays(i);
                long at=d.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
                Body.save(s,Body.create("体重",d.toString(),BigDecimal.valueOf(new int[]{725,728,726,728,731,729,731}[i],1),at));
                Body.save(s,Body.create("腰围",d.toString(),BigDecimal.valueOf(new int[]{805,807,810,812,811,815,814}[i],1),at));
            }
            var weight=new Models.Goal();
            weight.day=date.minusDays(5).toString();
            weight.weightGrams=70000;
            Nutrients.saveGoal(s,weight);
            var waist=new Models.Goal();
            waist.day=weight.day;
            waist.waistMillimeters=780;
            Nutrients.saveGoal(s,waist);
            var goal=new Models.Goal();
            goal.day=date.toString();
            goal.kcal=BigDecimal.valueOf(2200);
            goal.protein=BigDecimal.valueOf(130);
            goal.carbs=BigDecimal.valueOf(240);
            goal.fat=BigDecimal.valueOf(75);
            Nutrients.saveGoal(s,goal);
            int[][] macros={{430,22,54,14},{735,52,89,19},{165,12,18,5}};
            for(int i=0;i<macros.length;i++) {
                var meal=Nutrition.draft(date.toString(),new String[]{"早餐","午餐","加餐"}[i]);
                var food=new Models.Food();
                food.name=new String[]{"燕麦牛奶","鸡肉饭","原味酸奶"}[i];
                food.basis=BigDecimal.ONE;
                food.unit="份";
                food.energy=BigDecimal.valueOf(macros[i][0]);
                food.protein=BigDecimal.valueOf(macros[i][1]);
                food.carbs=BigDecimal.valueOf(macros[i][2]);
                food.fat=BigDecimal.valueOf(macros[i][3]);
                meal.whole=true;
                meal.portions.add(Nutrition.portion(food,BigDecimal.ONE,"份",false));
                Nutrition.confirm(s,meal,null,0);
            }
        });
        scenario=ActivityScenario.launch(MainActivity.class);
        destination(R.id.today);
        scenario.onActivity(a->a.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        await("fixture loaded",a -> state(a)!=null && seed.dataset.equals(state(a).dataset)
                && a.findViewById(R.id.primary)!=null && a.findViewById(R.id.primary).isLaidOut());
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void emptyAndRestDayDashboard() throws Exception {
        dashboard(90,false);
        String today=LocalDate.now().toString();
        await("unplanned day",a -> state(a).plan(today)==null && !Planning.resting(state(a),today)
                && locate(a.findViewById(android.R.id.content),"今天还没排课")!=null);
        capture("today-empty");
        tab(R.id.week);
        await("open plan menu",a -> a.findViewById(R.id.plan22_more)!=null
                && a.findViewById(R.id.plan22_more).performClick());
        sheet("设为休息");
        sheet("确认调整");
        await("explicit rest day saved",a -> Planning.resting(state(a),today));
        tab(R.id.today);
        await("rest day",a -> locate(a.findViewById(android.R.id.content),"今日休息")!=null
                && find(a.findViewById(android.R.id.content),"安排训练")!=null
                && find(a.findViewById(android.R.id.content),"选模板")!=null);
        capture("today-rest-day");
        click("安排训练");
        destination(R.id.week);
        State restored=new GymRepository(isolated).read();
        assertTrue(Planning.resting(restored,today));
        assertNull(restored.plan(today));
        assertNull(restored.active());
    }

    @Test public void activeDashboardAndUndo() throws Exception {
        dashboard(90);
        primary(R.id.primary,"开始训练");
        destination(R.id.workout);
        await("first set",a -> a.findViewById(R.id.count)!=null);
        GymRepository repo=new GymRepository(isolated);
        var active=repo.read().active();
        var first=active.entries.get(0).sets.get(0);
        click("收起训练");
        destination(R.id.today);
        await("active without rest",a -> find(a.findViewById(android.R.id.content),"继续训练")!=null
                && a.findViewById(R.id.timer)!=null && !a.findViewById(R.id.timer).isShown()
                && state(a).active().rest==null);
        capture("today-active");
        primary(R.id.primary,"继续训练");
        destination(R.id.workout);
        await("count input",a -> a.findViewById(R.id.count)!=null);
        scenario.onActivity(a -> ((EditText)a.findViewById(R.id.count)).setText("9"));
        primary(R.id.record_set,"60 kg × 9 次");
        await("receipt for the first set",a -> state(a).active().rest!=null
                && first.id.equals(state(a).active().rest.setId) && a.findViewById(R.id.undo_record)!=null);
        click("撤销记录");
        await("undo restores actual input and stops rest",a -> state(a).active().rest==null
                && first.id.equals(state(a).active().focusSetId)
                && a.findViewById(R.id.count) instanceof EditText count && "9".contentEquals(count.getText())
                && a.findViewById(R.id.record_set) instanceof TextView action && action.isShown()
                && action.getText().toString().contains("60 kg × 9 次")
                && locate(a.findViewById(android.R.id.content),"撤销记录")==null);
        capture("training-undo");
        var resumed=repo.read().active();
        assertEquals(active.id,resumed.id);
        assertEquals(active.entries.get(0).id,resumed.focusEntryId);
        assertEquals(first.id,resumed.focusSetId);
        assertNull(resumed.rest);
        assertNull(resumed.lastSetId);
        assertEquals(Models.Status.PENDING,resumed.entries.get(0).sets.get(0).status);
        assertNull(resumed.entries.get(0).sets.get(0).actualCount);
        assertEquals(8,(int)resumed.entries.get(0).sets.get(0).count);
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void durationPreviewStaysOnPlanAndCanRetry() throws Exception {
        dashboard(90);
        var repo=new GymRepository(isolated);
        long version=repo.read().version;
        tab(R.id.week);
        scrollClick("调整训练");
        await("duration controls",a->locate(screenshotWindow(a).getDecorView(),"预览时长调整")!=null);
        capture("duration-picker");
        sheet("15 分钟");
        sheet("＋");
        await("five minute step",a->locate(screenshotWindow(a).getDecorView(),"20")!=null);
        scenario.onActivity(a->((android.widget.EditText)locate(screenshotWindow(a).getDecorView(),"20")).setText("1"));
        sheet("预览时长调整");
        await("retry without navigation",a->{
            var panel=screenshotWindow(a).getDecorView();
            return locate(panel,"预览时长调整")!=null && locate(panel,"1")!=null && locate(panel,"去计划页")==null;
        });
        sheet("45 分钟");
        sheet("预览时长调整");
        await("same panel",a->locate(screenshotWindow(a).getDecorView(),"修改时长")!=null);
        sheet("×");
        destination(R.id.week);
        assertEquals(version,repo.read().version);
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void inlinePlanAndWholeDayRest() throws Exception {
        dashboard(90);
        String today=LocalDate.now().toString();
        var repo=new GymRepository(isolated);
        var original=repo.read().plan(today);
        tab(R.id.week);
        scrollClick("杠铃卧推");
        sheet("逐组微调");
        await("inline grid",a -> {
            View root=screenshotWindow(a).getDecorView();
            var below=locate(root,"按第 1 个普通组填充其余组");
            if (below==null || !below.isLaidOut()) return false;
            reveal(below);
            return locate(root,"保存 3 组")!=null;
        });
        scenario.onActivity(a -> {
            var fields=new java.util.ArrayList<View>();
            screenshotWindow(a).getDecorView().findViewsWithText(fields,"第 2 组次数",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals(1,fields.size());
            var count=(EditText)fields.get(0);
            assertEquals("8",count.getText().toString());
            count.setText("7");
        });
        capture("plan-each");
        sheet("保存 3 组");
        await("one override saved",a -> state(a).plan(today).entries.get(0).sets.get(1).count==7
                && a.getWindow().getDecorView().hasWindowFocus());
        scrollClick("统一休息");
        sheet("120 秒");
        capture("plan-rest");
        sheet("一键填充休息时间");
        await("all rest periods saved",a -> state(a).plan(today).entries.stream()
                .flatMap(e -> e.sets.stream()).allMatch(r -> r.restSeconds==120));
        var edited=repo.read().plan(today);
        for (int i=0;i<original.entries.size();i++) {
            var entry=edited.entries.get(i);
            assertEquals(original.entries.get(i).id,entry.id);
            for (int j=0;j<entry.sets.size();j++) {
                var before=original.entries.get(i).sets.get(j);
                var after=entry.sets.get(j);
                assertEquals(before.id,after.id);
                assertEquals(before.grams,after.grams);
                assertEquals(i==0 && j==1?7:8,(int)after.count);
                assertEquals(120,after.restSeconds);
            }
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void planToHistoryWithLocalReview() throws Exception {
        dashboard(90);
        String day=LocalDate.now().toString();
        var repo=new GymRepository(isolated);
        tab(R.id.week);
        scrollClick("杠铃卧推");
        sheet("120 秒");
        sheet("一键填充 3 个工作组");
        await("updated plan ready to start",a -> a.getWindow().getDecorView().hasWindowFocus()
                && state(a).plan(day).entries.get(0).sets.stream().allMatch(r -> r.restSeconds==120));
        click("开始训练 · 9 组");
        destination(R.id.workout);
        primary(R.id.record_set,"60 kg × 8 次");
        await("recorded first set with new rest duration",a -> state(a).active().rest!=null
                && state(a).active().rest.seconds==120 && a.findViewById(R.id.skip_rest).isShown());
        var running=repo.read().active();
        assertEquals(running.entries.get(0).sets.get(0).id,running.rest.setId);
        click("收起训练");
        destination(R.id.today);
        await("countdown on dashboard",a -> a.findViewById(R.id.timer)!=null && a.findViewById(R.id.timer).isShown());
        primary(R.id.primary,"继续训练");
        destination(R.id.workout);
        await("same rest after resuming",a -> a.findViewById(R.id.skip_rest)!=null
                && a.findViewById(R.id.skip_rest).isShown());
        var resumed=repo.read().active();
        assertEquals(running.id,resumed.id);
        assertEquals(running.rest.elapsedEnd,resumed.rest.elapsedEnd);
        click("结束本场");
        sheet("保存 1 组并结束");
        destination(R.id.report);
        assertNull(repo.read().active());
        click("看历史");
        destination(R.id.history);
        await("select today's single work set",a -> {
            var bars=new java.util.ArrayList<View>();
            a.findViewById(android.R.id.content).findViewsWithText(bars,day+"，1 个工作组",
                    View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            return bars.size()==1 && bars.get(0).getGlobalVisibleRect(new android.graphics.Rect())
                    && bars.get(0).performClick();
        });
        await("filtered session visible",a -> locate(a.findViewById(android.R.id.content),"全部记录")!=null
                && locate(a.findViewById(android.R.id.content),"练胸日 · 1 个工作组")!=null);
        capture("history-day");
        scrollClick("练胸日");
        destination(R.id.report);
        scenario.onActivity(a -> {
            var host=(NavHostFragment)a.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            assertEquals(running.id,host.getChildFragmentManager().getPrimaryNavigationFragment()
                    .requireArguments().getString("id"));
        });
        await("one group report",a -> locate(a.findViewById(android.R.id.content),"完成 1 个工作组")!=null);
        capture("history-report");
        scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
        destination(R.id.history);
        scrollClick("日历、动作及训练报告  ›");
        click("查看本机四周统计");
        await("local review chart",a -> locate(screenshotWindow(a).getDecorView(),"每周工作组")!=null);
        capture("history-review");
        await("select last weekly bucket",a -> {
            var caption=locate(screenshotWindow(a).getDecorView(),"第 4 周");
            if (caption==null || !caption.isLaidOut()) return false;
            if (!caption.getGlobalVisibleRect(new android.graphics.Rect())) { reveal(caption); return false; }
            return caption.getParent() instanceof View bar && bar.performClick();
        });
        await("selected week includes all three sessions",a -> {
            View root=screenshotWindow(a).getDecorView();
            var caption=locate(root,"第 4 周");
            return caption!=null && caption.getParent() instanceof View bar && bar.isSelected()
                    && locate(root,"查看 3 场训练明细  ﹀")!=null;
        });
        capture("history-week");
        sheet("查看 3 场训练明细  ﹀");
        await("detail for just saved workout",a -> {
            View root=screenshotWindow(a).getDecorView();
            var row=locate(root,day+" · 练胸日");
            var actual=locate(root,"杠铃卧推 · 总重 · 60 kg × 8 次");
            if (row==null || actual==null || !actual.isLaidOut()) return false;
            reveal(actual);
            return row.getGlobalVisibleRect(new android.graphics.Rect())
                    && actual.getGlobalVisibleRect(new android.graphics.Rect());
        });
        capture("history-details");
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void trainingAcrossRootsAndLastTenSeconds() throws Exception {
        dashboard(10);
        capture("today-before-session");
        primary(R.id.primary,"开始训练");
        destination(R.id.workout);
        await("ready",a -> a.findViewById(R.id.weight)!=null);
        capture("training-collapsed");
        scrollClick("更多训练操作");
        await("open",a->a.findViewById(R.id.skip_remaining)!=null);
        scenario.onActivity(a->reveal(a.findViewById(R.id.skip_remaining)));
        capture("training-expanded");
        scrollClick("更多训练操作");
        primary(R.id.record_set,"60 kg");
        await("last seconds",a-> state(a).active().rest!=null && a.findViewById(R.id.skip_rest).isShown());
        capture("rest-ten");
        scenario.onActivity(a -> a.findViewById(R.id.plus).performClick());
        await("plus",a->state(a).active().rest.seconds>10);
        capture("rest-normal");
        long deadline=new GymRepository(isolated).read().active().rest.elapsedEnd;
        click("收起训练");
        destination(R.id.today);
        await("resume",a-> a.findViewById(R.id.primary)!=null && a.findViewById(R.id.primary).isShown());
        capture("today-rest");
        tab(R.id.history);
        await("return bar",a->a.findViewById(R.id.resume_workout).isShown());
        capture("history-resume");
        scenario.onActivity(a->a.findViewById(R.id.resume_workout).performClick());
        destination(R.id.workout);
        assertEquals(deadline,new GymRepository(isolated).read().active().rest.elapsedEnd);
        click("结束本场");
        capture("finish-review");
        sheet("返回训练");
        assertEquals(Models.Status.PENDING,new GymRepository(isolated).read().active().entries.get(0).sets.get(1).status);
        click("结束本场");
        sheet("保存 1 组并结束");
        destination(R.id.report);
        capture("workout-report");
        scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
        destination(R.id.history);
        tab(R.id.today);
        await("saved",a -> locate(a.findViewById(android.R.id.content),"查看报告")!=null);
        capture("today-complete");
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void templateCardOpensCountersAndSavesOnlyTheCopy() throws Exception {
        dashboard(90);
        String day=LocalDate.now().toString();
        tab(R.id.week);
        click("模板");
        click("编辑副本");
        await("simplified template",a -> {
            View panel=screenshotWindow(a).getDecorView();
            var exercise=locate(panel,"杠铃卧推");
            if (exercise==null || !exercise.isLaidOut() || locate(panel,"保存模板")==null) return false;
            assertNull(locate(panel,"组合"));
            assertNull(locate(panel,"增组"));
            return exercise.performClick();
        });
        sheet("＋");
        sheet("120 秒");
        sheet("更新模板动作");
        sheet("保存模板");
        await("saved template copy",a -> !state(a).templates.isEmpty());
        var saved=new GymRepository(isolated).read();
        var rows=saved.templates.get(0).entries.get(0).sets;
        assertEquals(4,rows.size());
        assertTrue(rows.stream().allMatch(r -> r.restSeconds==120));
        assertEquals(3,saved.plan(day).entries.get(0).sets.size());
        assertEquals(90,saved.plan(day).entries.get(0).sets.get(0).restSeconds);
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void editPlanViewEvidenceAndApplyTwoOfThree() throws Exception {
        dashboard(90);
        tab(R.id.week);
        capture("plan");
        scrollClick("杠铃卧推");
        await("edit",a -> locate(screenshotWindow(a).getDecorView(),"120 秒")!=null);
        capture("edit");
        sheet("120 秒");
        capture("fill");
        sheet("一键填充 3 个工作组");
        String today=LocalDate.now().toString();
        await("fill saved",a->state(a).plan(today).entries.get(0).sets.get(0).restSeconds==120);
        capture("filled");
        scenario.onActivity(a -> assertTrue(a.findViewById(R.id.plan22_more).performClick()));
        await("four day actions",a -> {
            View menu=screenshotWindow(a).getDecorView();
            var edit=locate(menu,"编辑当天计划");
            if (edit==null) return false;
            ViewGroup options=(ViewGroup)edit.getParent();
            assertEquals(4,options.getChildCount());
            String[] names={"本周计划工作组","编辑当天计划","另存模板","设为休息"};
            for (int i=0;i<names.length;i++) assertEquals(names[i],((TextView)options.getChildAt(i)).getText().toString());
            return true;
        });
        sheet("编辑当天计划");
        destination(R.id.plan);
        click("明细");
        scrollClick("第 1 组    60 kg × 8 次    休 120 秒");
        sheet("60 秒");
        sheet("确认目标");
        await("only selected set changed",a -> {
            var sets=state(a).plan(today).entries.get(0).sets;
            return sets.get(0).restSeconds==60 && sets.get(1).restSeconds==120 && sets.get(2).restSeconds==120;
        });
        scrollClick("第 1 组    60 kg × 8 次    休 60 秒");
        sheet("120 秒");
        sheet("确认目标");
        await("rest restored",a -> state(a).plan(today).entries.get(0).sets.get(0).restSeconds==120);
        scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
        destination(R.id.week);
        scenario.onActivity(a -> {
            var host=(NavHostFragment)a.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            com.shilei.gym.ui.LocalPanels.suggestions(host.getChildFragmentManager().getPrimaryNavigationFragment(),today);
        });
        await("options",a->locate(screenshotWindow(a).getDecorView(),"1 · 杠铃卧推")!=null);
        capture("choices-empty");
        scenario.onActivity(a -> assertFalse(screenshotWindow(a).findViewById(R.id.apply).isEnabled()));
        sheet("1 · 杠铃卧推");
        sheet("2 · 俯卧撑");
        capture("choices");
        sheet("2 · 俯卧撑");
        sheet("1 · 杠铃卧推");
        scenario.onActivity(a -> assertFalse(screenshotWindow(a).findViewById(R.id.apply).isEnabled()));
        sheet("1 · 杠铃卧推");
        sheet("2 · 俯卧撑");
        for(int i=0;i<20;i++) {
            sheet("图表依据");
            await("evidence",a->locate(screenshotWindow(a).getDecorView(),"建议依据")!=null);
            if(i==0) capture("evidence");
            sheet("×");
            await("retained",a->locate(screenshotWindow(a).getDecorView(),"应用已选 2 项")!=null);
        }
        sheet("应用已选 2 项");
        await("receipt",a->locate(screenshotWindow(a).getDecorView(),"本地调整回执")!=null);
        capture("decision");
        State saved=new GymRepository(isolated).read();
        var entries=saved.plan(today).entries;
        assertTrue(entries.get(0).sets.stream().filter(r->!r.warmup).allMatch(r->r.grams==62500 && r.restSeconds==120));
        assertEquals(9,(int)entries.get(1).sets.get(0).count);
        assertEquals(15000,(int)entries.get(2).sets.get(0).grams);
    }

    private static void dragInsideDialog(android.graphics.Rect frame,float from,float to) {
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        long start=SystemClock.uptimeMillis();
        for(int i=0;i<=24;i++) {
            int action=i==0?android.view.MotionEvent.ACTION_DOWN:i==24?android.view.MotionEvent.ACTION_UP:
                    android.view.MotionEvent.ACTION_MOVE;
            var event=android.view.MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,
                    frame.centerX(),frame.top+frame.height()*(from+(to-from)*i/24f),0);
            event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            try { instrumentation.sendPointerSync(event); }
            finally { event.recycle(); }
            SystemClock.sleep(i==23?160:16);
        }
        SystemClock.sleep(650);
    }

    private static EditText firstField(View item) {
        if(item instanceof EditText edit) return edit;
        if(item instanceof ViewGroup box) for(int i=0;i<box.getChildCount();i++) {
            var child=firstField(box.getChildAt(i));
            if(child!=null) return child;
        }
        return null;
    }

    private android.graphics.Rect pickerBounds() {
        var bounds=new android.graphics.Rect();
        scenario.onActivity(a -> {
            var sheet=screenshotWindow(a).findViewById(com.google.android.material.R.id.design_bottom_sheet);
            assertNotNull("picker present",sheet);
            assertTrue(sheet.getGlobalVisibleRect(bounds));
        });
        return bounds;
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void pickerRestoresFullHeightAfterPullAndFiltering() throws Exception {
        dashboard(90);
        tab(R.id.week);
        scrollClick("从动作库添加");
        await("picker open",a -> locate(screenshotWindow(a).getDecorView(),"添加动作")!=null);
        capture("picker");
        var original=pickerBounds();
        dragInsideDialog(original,original.top==0?.09f:.035f,.21f);
        capture("picker-restored");
        assertEquals("partial downward drag",original,pickerBounds());
        dragInsideDialog(original,.81f,.42f);
        await("search remains visible while scrolling",a -> firstField(screenshotWindow(a).getDecorView())
                .getGlobalVisibleRect(new android.graphics.Rect()));
        dragInsideDialog(original,.38f,.81f);
        assertEquals("list returns without collapsing",original,pickerBounds());
        scenario.onActivity(a -> firstField(screenshotWindow(a).getDecorView()).setText("不存在的动作"));
        await("empty",a -> locate(screenshotWindow(a).getDecorView(),"没有匹配项，可在设置中管理器械和动作。")!=null);
        assertEquals("empty search",original,pickerBounds());
        scenario.onActivity(a -> firstField(screenshotWindow(a).getDecorView()).setText("杠铃卧推"));
        capture("picker-filter");
        assertEquals("filtered search",original,pickerBounds());
        if (Build.VERSION.SDK_INT>=30) {
            scenario.onActivity(a -> {
                var input=firstField(screenshotWindow(a).getDecorView());
                assertTrue(input.requestFocus());
                input.getWindowInsetsController().show(android.view.WindowInsets.Type.ime());
            });
            await("picker IME",a->screenshotWindow(a).getDecorView().getRootWindowInsets()
                    .isVisible(android.view.WindowInsets.Type.ime()));
            capture("picker-keyboard");
            scenario.onActivity(a -> firstField(screenshotWindow(a).getDecorView()).getWindowInsetsController()
                    .hide(android.view.WindowInsets.Type.ime()));
            await("hide IME",a->!screenshotWindow(a).getDecorView().getRootWindowInsets()
                    .isVisible(android.view.WindowInsets.Type.ime()));
            SystemClock.sleep(450);
            assertEquals("after IME",original,pickerBounds());
        }
        scenario.onActivity(a -> {
            var buttons=new java.util.ArrayList<View>();
            screenshotWindow(a).getDecorView().findViewsWithText(buttons,"清空搜索",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals(1,buttons.size());
            assertTrue(buttons.get(0).performClick());
        });
        await("results restored",a->locate(screenshotWindow(a).getDecorView(),"杠铃卧推\n杠铃 · 胸部")!=null);
        sheet("杠铃卧推\n杠铃 · 胸部");
        await("configuration",a->locate(screenshotWindow(a).getDecorView(),"加入计划")!=null);
        capture("picker-configure");
        sheet("加入计划");
        await("added once",a->state(a).plan(LocalDate.now().toString()).entries.size()==4);
    }

    @Test public void profileAndMealDashboard() throws Exception {
        dashboard(90,true,true);
        capture("today");
        tab(R.id.history);
        capture("history");
        tab(R.id.body);
        capture("body");
        click("腰围");
        await("waist",a->locate(a.findViewById(android.R.id.content),"目标 78 cm ›")!=null);
        capture("waist");
        tab(R.id.today);
        scrollClick("饮食");
        destination(R.id.diary);
        capture("diary");
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void bodyTrendEditingAndOtherMetrics() throws Exception {
        dashboard(90);
        tab(R.id.body);
        await("trend",a -> {
            var charts=new java.util.ArrayList<View>();
            a.getWindow().getDecorView().findViewsWithText(charts,"点按查看对应日期",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            if(charts.isEmpty()) return false;
            return charts.get(0).performClick();
        });
        await("first sample",a -> locate(a.getWindow().getDecorView(),LocalDate.now().minusDays(6).toString())!=null);
        capture("body-point");
        tapTrendAtCenter();
        await("middle sample",a -> locate(a.getWindow().getDecorView(),LocalDate.now().minusDays(3).toString())!=null);
        tapTrendAtCenter();
        await("return to mean",a -> locate(a.getWindow().getDecorView(),"7 日均值")!=null);
        click("＋  记录今天的体重");
        sheet("上次 72.5 kg");
        sheet("−");
        scenario.onActivity(a -> assertEquals("72.4",firstField(screenshotWindow(a).getDecorView()).getText().toString()));
        sheet("保存");
        await("additional sample",a -> state(a).measurements.size()==15);
        capture("body-same-day");
        await("open newest measurement",a -> {
            var rows=new java.util.ArrayList<View>();
            a.getWindow().getDecorView().findViewsWithText(rows,"72.4 kg，点按更正",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            if (rows.size()!=1) return false;
            reveal(rows.get(0));
            return rows.get(0).performClick();
        });
        await("edit measurement",a->locate(screenshotWindow(a).getDecorView(),"删除这次测量")!=null);
        capture("body-correct");
        sheet("＋");
        sheet("保存");
        await("corrected only",a->state(a).measurements.size()==15 &&
                Body.history(state(a),"体重").get(0).revision==2 && Body.history(state(a),"体重").get(0).value==72500);
        scrollClick("变化趋势");
        capture("body-extended");
        scrollClick("其他围度 ›");
        capture("body-metrics");
        sheet("上臂围");
        await("other metric",a->locate(a.getWindow().getDecorView(),"＋  记录今天的上臂围")!=null);
        capture("body-other");
        click("腰围");
        await("waist",a->locate(a.getWindow().getDecorView(),"目标 78 cm ›")!=null);
        assertEquals(15,new GymRepository(isolated).read().measurements.size());
    }

    private void tapTrendAtCenter() {
        var bounds=new android.graphics.Rect();
        scenario.onActivity(a->{
            var charts=new java.util.ArrayList<View>();
            a.getWindow().getDecorView().findViewsWithText(charts,"点按查看对应日期",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals(1,charts.size());
            assertTrue(charts.get(0).getGlobalVisibleRect(bounds));
        });
        long start=SystemClock.uptimeMillis();
        for(int action:new int[]{android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP}) {
            var event=android.view.MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,
                    bounds.centerX(),bounds.centerY(),0);
            event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            try { InstrumentationRegistry.getInstrumentation().sendPointerSync(event); }
            finally { event.recycle(); }
        }
    }

    @Test public void olderMeasurementsRemainInteractiveAfterQuietWeek() {
        GymRepository repo=new GymRepository(isolated);
        LocalDate day=LocalDate.now().minusDays(15);
        repo.write(repo.read(),s->Body.save(s,Body.create("体重",day.toString(),BigDecimal.valueOf(71),
                day.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())));
        scenario=ActivityScenario.launch(MainActivity.class);
        destination(R.id.today);
        tab(R.id.body);
        scrollClick("变化趋势");
        await("older trend",a->locate(a.getWindow().getDecorView(),"点图看数值")!=null);
        tapTrendAtCenter();
        await("historical sample",a->locate(a.getWindow().getDecorView(),day.toString())!=null);
        assertEquals(1,repo.read().measurements.size());
    }

    private void healthFields(String... fields) {
        await("health sheet",a -> {
            Window window = screenshotWindow(a);
            if (window == a.getWindow()) return false;
            View root=window.getDecorView();
            for (int i=0;i<fields.length;i+=2) {
                var label=locate(root,fields[i]);
                // Switchable body mass labels include the unit toggle, e.g. "目标体重 kg ⇄".
                if(label==null && fields[i].endsWith(" kg"))
                    label=locate(root,a.getString(R.string.weight_switch,fields[i]));
                if (label==null) return false;
                ((EditText)root.findViewById(label.getLabelFor())).setText(fields[i+1]);
            }
            return true;
        });
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test public void measurementAndMealUpdateToday() throws Exception {
        dashboard(90);
        tab(R.id.body);
        click("目标 70 kg ›");
        healthFields("目标体重 kg","70.5");
        capture("body-goal");
        sheet("保存");
        await("goal",a->locate(a.getWindow().getDecorView(),"目标 70.5 kg ›")!=null);
        click("＋  记录今天的体重");
        healthFields("体重 · kg","72.4");
        capture("body-measure");
        sheet("保存");
        await("weight",a->state(a).measurements.size()==15);
        tab(R.id.today);
        scrollClick("饮食");
        destination(R.id.diary);
        click("记一餐");
        healthFields("餐次名称","鸡蛋面","热量 · 千卡","520","蛋白质 · g","24","碳水 · g","70","脂肪 · g","16");
        capture("diary-add");
        sheet("保存餐次");
        await("meal",a->state(a).meals.size()==4);
        capture("diary-saved");
        scenario.onActivity(a->a.getOnBackPressedDispatcher().onBackPressed());
        destination(R.id.today);
        await("summary",a->locate(a.getWindow().getDecorView(),"72.4")!=null
                && locate(a.getWindow().getDecorView(),"1,850")!=null);
        capture("today-updated");
    }

    @Test public void declinePreservesOtherEvidenceAndBlocksStaleRestore() {
        GymRepository repo=new GymRepository(isolated);
        String day=LocalDate.now().toString();
        State source=repo.write(repo.read(),s -> {
            history(s,LocalDate.now().minusDays(1),60000);
            var p=Training.editPlan(s,day);
            var e=Training.entry(s,"bench-press",3,60000,8,90);
            e.progression="linear";
            e.slotId="bench-press";
            p.entries.add(e);
            Training.applyPlan(s,p);
        });
        var preview=com.shilei.gym.training.LocalChanges.preview(source,day,0,java.time.Clock.systemDefaultZone());
        assertEquals(1,preview.changes().size());
        var declined=repo.declineTargets(source,preview,"local-decline");
        assertEquals(source.version,declined.version);
        assertEquals(source.protection+1,declined.protection);
        assertThrows(IllegalStateException.class,() -> repo.replace(source,ValidArchive.empty()));
        assertEquals(declined.protection,repo.declineTargets(source,preview,"local-decline").protection);
        assertEquals(60000,(int)repo.read().plan(day).entries.get(0).sets.get(0).grams);
        assertNotNull(declined.local(com.shilei.gym.training.LocalChanges.KIND,"local-decline"));
    }

    @SuppressWarnings("deprecation")
    @Test public void largeTextInVerificationWindow() throws Exception {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        org.junit.Assume.assumeTrue(context.getPackageName().endsWith(".v22verify"));
        dashboard(90);
        var original=new android.content.res.Configuration(context.getResources().getConfiguration());
        try {
            scenario.onActivity(a -> {
                var res=a.getResources();
                var scaled=new android.content.res.Configuration(res.getConfiguration());
                scaled.fontScale=1.45f;
                res.updateConfiguration(scaled,res.getDisplayMetrics());
            });
            tab(R.id.history);
            tab(R.id.today);
            await("large font",a -> a.findViewById(R.id.primary) instanceof TextView t
                    && t.getResources().getConfiguration().fontScale>1.4f && t.isLaidOut()
                    && t.getTextSize()>19*a.getResources().getDisplayMetrics().density);
            capture("large-today");
            tab(R.id.body);
            capture("body-large");
            tab(R.id.today);
            primary(R.id.primary,"开始训练");
            destination(R.id.workout);
            await("record available",a->a.findViewById(R.id.record_set)!=null
                    && a.findViewById(R.id.record_set).getGlobalVisibleRect(new android.graphics.Rect()));
            capture("large-training");
            scrollClick("更多训练操作");
            await("large scroll",a->a.findViewById(R.id.skip_remaining)!=null);
        } finally {
            scenario.onActivity(a -> a.getResources().updateConfiguration(original,a.getResources().getDisplayMetrics()));
        }
    }

    @Test public void rotateWorkoutKeepsEditedTargetAndFocus() throws Exception {
        dashboard(90);
        primary(R.id.primary,"开始训练");
        destination(R.id.workout);
        await("count visible",a -> a.findViewById(R.id.count)!=null);
        String focus=new GymRepository(isolated).read().active().focusSetId;
        scenario.onActivity(a->{
            ((EditText)a.findViewById(R.id.count)).setText("9");
            a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        });
        try {
            await("landscape",a -> a.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
                    && a.findViewById(R.id.record_set) instanceof TextView button && button.isLaidOut()
                    && button.getText().toString().contains("9 次"));
            capture("landscape");
        } finally {
            scenario.onActivity(a->a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
        }
        await("portrait",a -> a.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT
                && a.findViewById(R.id.count) instanceof TextView count && "9".contentEquals(count.getText()));
        assertEquals(focus,new GymRepository(isolated).read().active().focusSetId);
    }

    @Test public void compactDarkWindow() throws Exception {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        org.junit.Assume.assumeTrue("Uses isolated verification settings",context.getPackageName().endsWith(".v22verify"));
        var prefs=context.getSharedPreferences("appearance",0);
        int old=prefs.getInt("mode",-1);
        try {
            assertTrue(prefs.edit().putInt("mode",androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES).commit());
            compactWindow();
        } finally {
            assertTrue(prefs.edit().putInt("mode",old).commit());
        }
    }

    private void compactWindow() throws Exception {
        dashboard(90);
        destination(R.id.today);
        scenario.onActivity(a -> a.getWindow().setLayout(Math.round(320*a.getResources().getDisplayMetrics().density),
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        await("compact",a -> a.findViewById(R.id.primary)!=null && a.findViewById(R.id.primary).isShown()
                && a.getWindow().getDecorView().getWidth() == Math.round(320*a.getResources().getDisplayMetrics().density)
                && (a.getResources().getConfiguration().uiMode & 48)==32);
        capture("dark-320");
        tab(R.id.body);
        capture("body-compact");
        tab(R.id.today);
        primary(R.id.primary,"开始训练");
        destination(R.id.workout);
        await("ready",a->a.findViewById(R.id.record_set)!=null && a.findViewById(R.id.record_set).isShown());
        capture("dark-training");
    }

    @Test public void navigateOfflineSections() {
        scenario = ActivityScenario.launch(MainActivity.class);
        await("empty test store", a -> state(a) != null && state(a).plans.isEmpty());
        destination(R.id.today);
        for (int id : new int[] {R.id.week, R.id.coach, R.id.history, R.id.body, R.id.today}) {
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
        scrollClick("饮食");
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
                if(button instanceof android.widget.CompoundButton check) {
                    boolean previous=check.isChecked();
                    check.performClick();
                    return previous!=check.isChecked();
                }
                if (button != null) return button.performClick();
                TextView offscreen=locate(root,label);
                if(offscreen!=null && offscreen.isLaidOut()) reveal(offscreen);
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
        scrollClick("更多训练操作");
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
        if (v instanceof TextView t && (label.contentEquals(t.getText()) || t.getText().toString().startsWith(label+"\n")) && t.isShown()) return t;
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
