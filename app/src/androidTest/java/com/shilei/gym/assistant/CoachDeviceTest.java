package com.shilei.gym.assistant;

import com.shilei.gym.R;
import com.shilei.gym.Hub;
import com.shilei.gym.MainActivity;
import com.shilei.gym.agent.WeekSurvey.Answer;
import static com.shilei.gym.agent.WeekSurvey.Key.*;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.temporal.TemporalAdjusters;
import androidx.navigation.fragment.NavHostFragment;
import java.util.List;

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
public class CoachDeviceTest {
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
            Window window = name.equals("coach-question") || name.equals("coach-edit") || name.equals("coach-confirm")
                    ? panel(a).getWindow() : a.getWindow();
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


    private static CoachFragment root(MainActivity a) {
        var host=(NavHostFragment)a.getSupportFragmentManager().findFragmentById(R.id.nav_host);
        var fragment=host.getChildFragmentManager().getPrimaryNavigationFragment();
        return fragment instanceof CoachFragment c ? c : null;
    }
    private static WeekFragment week(MainActivity a) {
        var c=root(a);
        return c==null?null:(WeekFragment)c.getChildFragmentManager().findFragmentById(R.id.coach22_week);
    }
    private static android.app.Dialog panel(MainActivity a) {
        WeekFragment w=week(a);
        if(w==null)return null;
        try {
            var field=WeekFragment.class.getDeclaredField("sheet");
            field.setAccessible(true);
            return (android.app.Dialog)field.get(w);
        } catch(ReflectiveOperationException bad) { throw new AssertionError(bad); }
    }
    private static TextView match(View v,String prefix) {
        if(v==null || !v.isShown())return null;
        if(v instanceof TextView t && t.getText().toString().startsWith(prefix)) return t;
        if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            var found=match(group.getChildAt(i),prefix);
            if(found!=null)return found;
        }
        return null;
    }
    private void view(String prefix,boolean sheet,boolean press) {
        waitUntil(prefix,a->{
            var d=panel(a);
            View target=sheet ? (d==null?null:d.getWindow().getDecorView()) : a.getWindow().getDecorView();
            TextView node=match(target,prefix);
            if(node==null || !node.isLaidOut())return false;
            if(!press)return true;
            if(!node.isEnabled() || !node.isClickable())return false;
            node.requestRectangleOnScreen(new android.graphics.Rect(0,0,node.getWidth(),node.getHeight()),true);
            return node.performClick();
        });
    }
    private static WeekSessions.View draft(GymDatabase db,State s,String monday) {
        var clock=Clock.systemDefaultZone();
        var service=new WeekSessions(db,clock,()->-1L);
        var v=service.create(s);
        Answer days=new Answer(AVAILABILITY,"2");
        days.days.addAll(List.of(0,2,4));
        Answer equipment=new Answer(EQUIPMENT);
        equipment.items.add("徒手");
        for(Answer answer:List.of(new Answer(WEEK,monday),new Answer(GOAL,"增肌"),
                new Answer(EXPERIENCE,"规律训练"),days,new Answer(DURATION,"45"),equipment,
                new Answer(STYLE,"全身"),new Answer(EXCLUSIONS))) {
            v=service.answer(v,s,answer,answer.key.prompt);
        }
        var planner=new WeekPlanner(s,v.survey(),clock);
        var d=planner.blank(v.header().answers,v.header().zone);
        d.selected.clear();
        for(int i : new int[]{0,2}){
            d.selected.add(i);
            d.plans[i]=planner.newPlan(i);
            d.plans[i].entries.add(planner.entry(i,"push-up",3,8,10,60,null));
        }
        planner.validate(d);
        return service.preview(v,d,"本机预览，尚未写入计划",null,()->true);
    }
    @Test public void answerEditAdoptReceiptAndInterruptedStream() throws Exception {
        var app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Field field=GymDatabase.class.getDeclaredField("instance");
        field.setAccessible(true);
        Object previous=field.get(null);
        GymDatabase db=Room.inMemoryDatabaseBuilder(app,GymDatabase.class).build();
        field.set(null,db);
        try {
            GymRepository repo=new GymRepository(db);
            State s=repo.read();
            String monday=LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY)).toString();
            scenario=ActivityScenario.launch(MainActivity.class);
            waitUntil("fixture",a->state(a)!=null && s.dataset.equals(state(a).dataset));
            scenario.onActivity(a->a.findViewById(R.id.coach).performClick());
            view("今天想怎么练",false,false);
            capture("coach-welcome");
            view("AI 排课",false,true);
            view("增肌",true,false);
            capture("coach-question");
            view("增肌",true,true);
            view("规律训练",true,false);
            scenario.onActivity(a->assertTrue(panel(a).findViewById(R.id.coach22_close).performClick()));
            waitUntil("question dismissed",a->panel(a)==null);
            view("增肌",false,true);
            view("原答案",true,false);
            capture("coach-edit");
            view("提高力量",true,true);
            view("规律训练",true,false);
            scenario.onActivity(a->assertTrue(panel(a).findViewById(R.id.coach22_close).performClick()));
            waitUntil("editor dismissed",a->panel(a)==null);
            assertTrue(repo.read().plans.isEmpty());
            var candidate=draft(db,s,monday);
            scenario.onActivity(a->Hub.coach(root(a),"week",monday,candidate.id(),null,candidate.draft().id));
            view("一键导入",false,false);
            capture("coach-card");
            view("查看全部",false,true);
            view("确认新增",true,false);
            capture("coach-confirm");
            view("确认新增",true,true);
            view("✓ 已导入",false,false);
            capture("coach-receipt");
            assertEquals(2,repo.read().plans.size());
            State after=repo.read();
            String later=LocalDate.parse(monday).plusWeeks(1).toString();
            var next=draft(db,after,later);
            waitUntil("after first import",a->state(a).version==after.version);
            scenario.onActivity(a->Hub.coach(root(a),"week",later,next.id(),null,next.draft().id));
            view("一键导入",false,true);
            view("✓ 已导入",false,false);
            assertEquals(4,repo.read().plans.size());
            scenario.recreate();
            view("✓ 已导入",false,false);
            assertEquals(4,repo.read().plans.size());
            scenario.onActivity(a->assertTrue(a.findViewById(R.id.coach22_new).performClick()));
            view("今天想怎么练",false,false);
            // Synthetic transport uses the production stream assembler, never a model key.
            var stream=new com.shilei.gym.coach.ReviewFixture();
            StringBuilder visible=new StringBuilder();
            stream.frame("本次有效训练共 4 组。",visible::append);
            stream.frame("前两组保持了相同负荷。",visible::append);
            scenario.onActivity(a->new ViewModelProvider(a).get(CoachViewModel.class).screen.setValue(
                    new CoachViewModel.Screen(null,true,visible.toString(),"正在接收复盘正文")));
            view("本次有效训练",false,false);
            capture("coach-stream");
            scenario.onActivity(a->new ViewModelProvider(a).get(CoachViewModel.class).screen.setValue(
                    new CoachViewModel.Screen(null,false,"未完成 · 复盘连接已中断，请核对后重试","")));
            view("未完成",false,false);
            capture("coach-interrupt");
            assertEquals(4,repo.read().plans.size());
        } finally {
            if(scenario!=null)scenario.close();
            field.set(null,previous);
            db.close();
        }
    }
}
