package com.shilei.gym.assistant;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.filters.SdkSuppress;
import androidx.room.Room;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.shilei.gym.MainActivity;
import com.shilei.gym.R;
import com.shilei.gym.data.GymDatabase;
import com.shilei.gym.data.GymRepository;
import com.shilei.gym.data.GymViewModel;
import com.shilei.gym.data.Models.Plan;
import com.shilei.gym.data.State;
import com.shilei.gym.security.Vault;
import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.training.CoachFollow;
import com.shilei.gym.training.LocalChanges;
import com.shilei.gym.training.Training;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Click production controls with an isolated Room database and a scripted model. No sockets. */
@RunWith(AndroidJUnit4.class)
public class AssistDeviceTest {
    private static final Clock CLOCK = Clock.systemDefaultZone();

    private static void seed(State s,String day) {
        seed(s,day,60000);
    }

    private static void seed(State s,String day,int benchGrams) {
        Plan plan = Training.editPlan(s, day);
        plan.entries.add(Training.entry(s, "bench-press", 3, benchGrams, 10, 150));
        plan.entries.add(Training.entry(s, "cable-row", 3, 40000, 10, 150));
        plan.entries.add(Training.entry(s, "lateral-raise", 3, 5000, 10, 150));
        plan.entries.add(Training.entry(s, "dumbbell-curl", 3, 8000, 10, 150));
        for (var entry : plan.entries) entry.warmupEnabled = false;
        Training.applyPlan(s, plan);
    }

    private static GymViewModel gym(MainActivity activity) {
        return new ViewModelProvider(activity).get(GymViewModel.class);
    }

    private static void seedHistory(State s,LocalDate today) {
        for (int week=3;week>=0;week--) for (int offset:List.of(5,3,1)) {
            LocalDate day=today.minusWeeks(week).minusDays(offset);
            seed(s,day.toString());
            if(week==3 && offset!=5)continue;
            long start=day.atTime(10,0).atZone(CLOCK.getZone()).toInstant().toEpochMilli();
            var then=new Training.Time(start,1,1,CLOCK.getZone().getId());
            var w=Training.start(s,s.plan(day.toString()),then);
            for (int i=0;i<w.entries.size();i++) {
                if(offset==5 && week<3 && i>=2)continue;
                for (var r:w.entries.get(i).sets)Training.complete(s,w.id,r.id,r.grams,r.count,then);
            }
            Training.finish(s,w.id,true,new Training.Time(start+1800000,1800001,1,then.zone()));
        }
    }

    @androidx.annotation.RequiresApi(29)
    private static void dialogButton(ActivityScenario<MainActivity> scene, String name) {
        await(scene, name, activity -> {
            for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                if(root == activity.getWindow().getDecorView() || !root.hasWindowFocus()) continue;
                View action=find(root,name,true);
                if(action!=null)return action.performClick();
            }
            return false;
        });
    }

    private static CoachFragment coach(MainActivity activity){
        var host=(NavHostFragment)activity.getSupportFragmentManager().findFragmentById(R.id.nav_host);
        return (CoachFragment)host.getChildFragmentManager().getPrimaryNavigationFragment();
    }

    @androidx.annotation.RequiresApi(29)
    private static void say(ActivityScenario<MainActivity> scene,String text){
        scene.onActivity(a->{
            coach(a).composeText(text);
            assertTrue(a.findViewById(R.id.coach22_send).performClick());
        });
        dialogButton(scene,"确认发送");
    }

    /** Optional commit, workout and reopen invocations share one unique isolated test database. */
    @Test @SdkSuppress(minSdkVersion=29)
    public void roundTripThroughWorkoutReportAndNextWeek() throws Exception {
        var app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assumeTrue("com.shilei.gym.v22verify".equals(app.getPackageName()));
        var arguments=InstrumentationRegistry.getArguments();
        String token=arguments.getString("followDb");
        boolean reopen="yes".equals(arguments.getString("reopen"));
        String stage=arguments.getString("stage","");
        boolean afterCommit=stage.equals("workout");
        boolean commitOnly=stage.equals("commit");
        if(token!=null)assertTrue(token.matches("[a-zA-Z0-9]{1,32}"));
        if(reopen || afterCommit || commitOnly)assertNotNull(token);
        var prefs=app.getSharedPreferences("private_cloud",0);
        assertFalse(new Vault(app).hasKey());
        var db=token==null?Room.inMemoryDatabaseBuilder(app,GymDatabase.class).build()
                :Room.databaseBuilder(app,GymDatabase.class,"test-follow-"+token+".db").build();
        var field=GymDatabase.class.getDeclaredField("instance");
        field.setAccessible(true);
        var old=field.get(null);
        String day=LocalDate.now(CLOCK).toString(),next=LocalDate.now(CLOCK).plusWeeks(1).toString();
        try {
            field.set(null,db);
            var repo=new GymRepository(db);
            if(!reopen){
                State source=repo.read();
                if(!afterCommit)assertTrue(source.plans.isEmpty());
                var initial=afterCommit ? source : repo.write(source,s->{
                    seedHistory(s,LocalDate.parse(day));seed(s,day);seed(s,next,62500);
                });
                assertTrue(prefs.edit().putString("cipher","test-marker").putBoolean("enabled",true)
                        .putLong("version",9).commit());
                var calls=new AtomicInteger();
                int initialCalls=afterCommit ? 0 : 4;
                AssistViewModel.Client fake=(protocol,model)->new AgentRunner.Model(){
                    public int estimate(AgentRunner.Request req){return 1200;}
                    public void cancel(){}
                    public AgentRunner.Reply complete(AgentRunner.Request req,Runnable guard,java.util.function.Consumer<String> delta){
                        guard.run();
                        int call=calls.incrementAndGet()+(afterCommit ? 4 : 0);
                        if(call==1){
                            assertTrue(req.tools());
                            return new AgentRunner.Reply("",List.of(
                                    new AgentRunner.Call("overview","training_overview","{}"),
                                    new AgentRunner.Call("history","entry_history","{\"ref\":\"e1\"}")),null);
                        }
                        String answer=switch(call){
                            case 2 -> {
                                var results=req.history().get(0).results();
                                assertEquals(2,results.size());
                                assertTrue(results.get(0).contains("\"pastScheduledDays\":12"));
                                assertTrue(results.get(0).contains("\"pastScheduledDaysWithWork\":10"));
                                assertTrue(results.get(0).contains("\"comparable\":4,\"bothCompleted\":1"));
                                yield "{'kind':'QUESTION','text':'12 个计划日有 10 天训练，末两项没做完是时间不够吗？'}";
                            }
                            case 3 -> "{'kind':'SHORTEN','minutes':30,'keep':['e1','e2']}";
                            case 4 -> "{'kind':'EDIT','edits':[{'ref':'e3','sets':3},{'ref':'e4','sets':1}]}";
                            case 5 -> {
                                assertTrue(protocol.preview().contains("上次复查 · 仅发送目标 30 分钟"));
                                assertTrue(req.tools());
                                assertEquals(1,req.attempt());
                                assertTrue(req.history().isEmpty());
                                assertTrue(req.summaries().isEmpty());
                                yield "{'kind':'ANSWER','text':'本次重点做完了，可以继续观察。'}";
                            }
                            case 6 -> {
                                assertFalse(protocol.preview().contains("上次复查 · 仅发送目标"));
                                assertFalse(req.tools());
                                yield "{'kind':'RETRY'}";
                            }
                            default -> throw new AssertionError("unexpected model request");
                        };
                        return new AgentRunner.Reply(answer.replace((char)39,(char)34),List.of(),null);
                    }
                };
                var client=AssistViewModel.class.getDeclaredField("client");
                client.setAccessible(true);
                try(var scene=ActivityScenario.launch(MainActivity.class)){
                    openCoach(scene,initial.dataset);
                    if(afterCommit){
                        assertEquals(2,source.plan(day).revision);
                        var only=CoachFollow.reviews(source,CLOCK);
                        assertEquals(1,only.size());
                        assertFalse(only.get(0).ready());
                        assertFalse(CoachFollow.receipt(source,only.get(0).id()).isBlank());
                        button(scene,"查看跟进");
                        visible(scene,"等待训练结果");
                        button(scene,"在计划页手动编辑");
                    } else {
                        button(scene,"训练协助");
                        visible(scene,"试排 30 分钟");
                        scene.onActivity(a->{
                            try {client.set(new ViewModelProvider(coach(a)).get(AssistViewModel.class),fake);}
                            catch(IllegalAccessException e){throw new AssertionError(e);}
                        });
                        scene.onActivity(a->{
                            coach(a).composeText("最近练得怎么样，卧推和后两项有什么需要调整的？");
                            a.findViewById(R.id.coach22_send).performClick();
                        });
                        dialogButton(scene,"允许查记录");
                        assertEquals(0,calls.get());
                        dialogButton(scene,"确认发送");
                        visible(scene,"末两项没做完是时间不够吗");
                        assertEquals(2,calls.get());
                        say(scene,"时间不够，今天只有半小时，卧推和划船保留");
                        visible(scene,"调整预览");
                        say(scene,"侧平举恢复三组，弯举只做一组");
                        visible(scene,"3 → 1 组");
                        assertEquals(initial.plan(day).revision,repo.read().plan(day).revision);
                        button(scene,"应用 "+day+" 并复查一次");
                        visible(scene,"操作回执");
                        assertEquals(4,calls.get());
                        if(commitOnly){
                            assertEquals(1,CoachFollow.reviews(repo.read(),CLOCK).size());
                            assertEquals(2,repo.read().plan(day).revision);
                            return;
                        }
                        button(scene,"查看 "+day+" 计划");
                    }
                    button(scene,"开始训练 · 10 组");
                    visible(scene,"等待训练结果");
                    // Exercise the real training service without spending 28 minutes on a device.
                    scene.onActivity(a->{
                        var gym=gym(a);
                        var time=Training.Time.now(a);
                        gym.write(gym.state().getValue(),s->{
                            var w=s.active();
                            w.startedAt=time.wall()-28*60000L;
                            for(var entry:w.entries)for(var row:entry.sets)
                                Training.complete(s,w.id,row.id,row.grams,row.count,time);
                        });
                    });
                    await(scene,"10 completed groups",a->com.shilei.gym.stats.TrainingStats.completedGroups(
                            gym(a).state().getValue().active())==10);
                    button(scene,"结束本场");
                    dialogButton(scene,"保存 10 组并结束");
                    visible(scene,"记录用时 28 分钟");
                    button(scene,"查看跟进或反馈");
                    visible(scene,"再试一次 · 看差异");
                    assertEquals(initialCalls,calls.get());
                    var beforeRetry=repo.read();
                    var observed=CoachFollow.reviews(beforeRetry,CLOCK).get(0);
                    assertTrue(observed.canRetry());
                    scene.onActivity(a->{
                        try {client.set(new ViewModelProvider(coach(a)).get(AssistViewModel.class),fake);}
                        catch(IllegalAccessException e){throw new AssertionError(e);}
                    });
                    button(scene,"再试一次 · 看差异");
                    visible(scene,"应用 "+next+" 并复查一次");
                    scene.onActivity(a->{
                        var vm=new ViewModelProvider(coach(a)).get(AssistViewModel.class);
                        var preview=vm.session.preview();
                        assertEquals(62500,(int)preview.plan().entries.get(0).sets.get(0).grams);
                        assertEquals(observed.id(),vm.session.retryId);
                        assertFalse(vm.busy || vm.paused || vm.multi || WeekSessions.BUSY.get());
                    });
                    button(scene,"放弃预览");
                    visible(scene,"再试一次 · 看差异");
                    assertEquals(beforeRetry.version,repo.read().version);
                    assertEquals(List.of(observed),CoachFollow.reviews(repo.read(),CLOCK));
                    scene.onActivity(a->{
                        var vm=new ViewModelProvider(coach(a)).get(AssistViewModel.class);
                        assertNull(vm.session.preview());
                        assertNull(vm.session.retryId);
                        assertTrue(vm.session.context().isEmpty());
                        coach(a).composeText("请深入分析这次复查，下周需要改吗？");
                        a.findViewById(R.id.coach22_send).performClick();
                    });
                    dialogButton(scene,"允许查记录");
                    dialogButton(scene,"保留输入");
                    assertEquals(initialCalls,calls.get());
                    button(scene,"范围 · 只发本日计划 ›");
                    dialogButton(scene,"受限查询 · 允许查近四周汇总及可比记录");
                    scene.onActivity(a->a.findViewById(R.id.coach22_send).performClick());
                    dialogButton(scene,"确认发送");
                    visible(scene,"本次重点做完了，可以继续观察。");
                    assertEquals(initialCalls+1,calls.get());
                    say(scene,"再试一次，先别记成习惯");
                    visible(scene,"应用 "+next+" 并复查一次");
                    assertEquals(initialCalls+2,calls.get());
                    assertEquals(List.of(observed),CoachFollow.reviews(repo.read(),CLOCK));
                    assertEquals(1,repo.read().local.stream().filter(l->CoachFollow.RECEIPT.equals(l.kind)).count());
                    assertEquals(1,repo.read().plan(next).revision);
                    assertTrue(repo.read().preferences.isEmpty());
                } finally {
                    prefs.edit().remove("cipher").remove("enabled").remove("version").commit();
                }
            }
            State saved=repo.read();
            assertEquals(11,saved.sessions.size());
            assertEquals(1,CoachFollow.reviews(saved,CLOCK).size());
            assertEquals(1,saved.plan(next).revision);
            try(var scene=ActivityScenario.launch(MainActivity.class)){
                openCoach(scene,saved.dataset);
                button(scene,"查看跟进");
                visible(scene,"记录用时 28 分钟");
                button(scene,"在计划页手动编辑");
                visible(scene,"上次调整复查");
                button(scene,"查看跟进");
                visible(scene,"记录用时 28 分钟");
                button(scene,"再试一次 · 看差异");
                visible(scene,"应用 "+next+" 并复查一次");
                scene.recreate();
                visible(scene,"只改 "+next);
                assertEquals(saved.version,repo.read().version);
                if(reopen){
                    button(scene,"只改 "+next);
                    visible(scene,"操作回执");
                    State applied=repo.read();
                    assertEquals(2,applied.plan(next).revision);
                    assertTrue(CoachFollow.reviews(applied,CLOCK).isEmpty());
                    assertEquals(10,com.shilei.gym.stats.TrainingStats.completedGroups(Training.history(applied).get(0)));
                }
            }
        } finally {
            field.set(null,old);
            db.close();
        }
    }

    @Test @SdkSuppress(minSdkVersion=29)
    public void observeFromChangedPreviewPauseResumeAndEndWithoutEditingPlan() throws Exception {
        var app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assumeTrue("com.shilei.gym.v22verify".equals(app.getPackageName()));
        assertFalse(new Vault(app).enabled());
        var field=GymDatabase.class.getDeclaredField("instance");
        field.setAccessible(true);
        var old=field.get(null);
        var db=Room.inMemoryDatabaseBuilder(app,GymDatabase.class).build();
        try {
            field.set(null,db);
            var repo=new GymRepository(db);
            String day=LocalDate.now(CLOCK).plusDays(2).toString();
            State start=repo.write(repo.read(),s->seed(s,day));
            try(var scene=ActivityScenario.launch(MainActivity.class)){
                openCoach(scene,start.dataset);
                button(scene,"训练协助");
                button(scene,"试排 30 分钟");
                button(scene,"只观察原计划");
                dialogButton(scene,"返回预览");
                visible(scene,"只改 "+day);
                assertEquals(start.version,repo.read().version);
                button(scene,"只观察原计划");
                dialogButton(scene,"保留原计划，仅复查一次");
                visible(scene,"操作回执");
                visible(scene,"等待训练结果");
                var saved=repo.read();
                var reviews=CoachFollow.reviews(saved,CLOCK);
                assertEquals(1,reviews.size());
                assertEquals(start.plan(day).revision,saved.plan(day).revision);
                assertEquals(1,saved.local.stream().filter(l->CoachFollow.RECEIPT.equals(l.kind)).count());
                button(scene,"管理本次复查");
                dialogButton(scene,"暂停复查 · 可在本周目标与复查中恢复");
                visible(scene,"本周目标");
                assertEquals(day,CoachFollow.paused(repo.read(),CLOCK).get(reviews.get(0).id()));
                button(scene,"本周目标");
                dialogButton(scene,day+" · 已暂停复查");
                dialogButton(scene,"恢复一次复查 · 原期限不变");
                button(scene,"管理本次复查");
                assertEquals(reviews,CoachFollow.reviews(repo.read(),CLOCK));
                dialogButton(scene,"结束本次复查 · 保留计划");
                visible(scene,"本周目标");
                var ended=repo.read();
                assertTrue(CoachFollow.reviews(ended,CLOCK).isEmpty());
                assertTrue(CoachFollow.paused(ended,CLOCK).isEmpty());
                assertEquals(start.plan(day).revision,ended.plan(day).revision);
                assertTrue(ended.sessions.isEmpty());
            }
        } finally {
            field.set(null,old);
            db.close();
        }
    }

    @Test public void previewConfirmAndReopenOneFollowUp() throws Exception {
        var app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assumeTrue("仅运行于独立验证包", "com.shilei.gym.v22verify".equals(app.getPackageName()));
        assertFalse("验证环境必须关闭在线教练", new Vault(app).enabled());
        Field instance = GymDatabase.class.getDeclaredField("instance");
        instance.setAccessible(true);
        Object previous = instance.get(null);
        GymDatabase db = Room.inMemoryDatabaseBuilder(app, GymDatabase.class).build();
        try {
            instance.set(null, db);
            GymRepository repo = new GymRepository(db);
            String day = LocalDate.now(CLOCK).plusDays(1).toString();
            State seed = repo.write(repo.read(), s -> seed(s,day));
            Plan initial = seed.plan(day);
            assertTrue(LocalChanges.coachSeconds(seed, initial) > 1800);
            String reviewId;
            try (var scene = ActivityScenario.launch(MainActivity.class)) {
                openCoach(scene, seed.dataset);
                button(scene, "训练协助");
                button(scene, "试排 30 分钟");
                visible(scene, "调整预览");
                State preview = repo.read();
                assertEquals(initial.revision, preview.plan(day).revision);
                assertTrue(LocalChanges.coachSeconds(preview, preview.plan(day)) > 1800);
                assertTrue(CoachFollow.reviews(preview, CLOCK).isEmpty());
                button(scene, "应用 " + day + " 并复查一次");
                visible(scene, "操作回执");
                reviewId = verifyApplied(repo.read(), initial);
            }
            try (var reopened = ActivityScenario.launch(MainActivity.class)) {
                openCoach(reopened, seed.dataset);
                visible(reopened, day + " · 跟进中");
                button(reopened, "查看跟进");
                visible(reopened, "等待训练结果");
                assertEquals(reviewId, verifyApplied(repo.read(), initial));
            }
        } finally {
            instance.set(null, previous);
            db.close();
        }
    }

    private static String verifyApplied(State state, Plan initial) {
        Plan saved = state.plan(initial.day);
        assertEquals(initial.id, saved.id);
        assertEquals(initial.revision + 1, saved.revision);
        assertTrue(LocalChanges.coachSeconds(state, saved) <= 1800);
        assertTrue(state.sessions.isEmpty());
        assertEquals(1, state.local.stream().filter(l -> CoachFollow.RECEIPT.equals(l.kind)).count());
        var reviews = CoachFollow.reviews(state, CLOCK);
        assertEquals(1, reviews.size());
        var review = reviews.get(0);
        assertEquals(initial.day, review.day());
        assertEquals(30, review.minutes());
        assertFalse(review.ready());
        return review.id();
    }

    private static void openCoach(ActivityScenario<MainActivity> scene, String dataset) {
        await(scene, "载入合成计划", a -> {
            State state = new ViewModelProvider(a).get(GymViewModel.class).state().getValue();
            return state != null && dataset.equals(state.dataset);
        });
        scene.onActivity(a -> a.findViewById(R.id.coach).performClick());
    }

    private static void visible(ActivityScenario<MainActivity> scene, String label) {
        await(scene, label, a -> find(a.getWindow().getDecorView(), label, false) != null);
    }

    private static void button(ActivityScenario<MainActivity> scene, String label) {
        await(scene, label, a -> {
            View target = find(a.getWindow().getDecorView(), label, true);
            if (target == null) return false;
            target.requestRectangleOnScreen(new Rect(0, 0, target.getWidth(), target.getHeight()), true);
            return target.performClick();
        });
    }

    private static View find(View view, String label, boolean button) {
        if (!view.isShown()) return null;
        if (view instanceof TextView text) {
            String value = text.getText().toString();
            if (button ? view.isEnabled() && view.isClickable() && value.equals(label)
                    : value.contains(label)) return view;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = find(group.getChildAt(i), label, button);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static void await(ActivityScenario<MainActivity> scene, String label, Predicate<MainActivity> check) {
        long end = SystemClock.elapsedRealtime() + 10000;
        AtomicBoolean ready = new AtomicBoolean();
        while (SystemClock.elapsedRealtime() < end) {
            scene.onActivity(a -> ready.set(check.test(a)));
            if (ready.get()) return;
            SystemClock.sleep(80);
        }
        fail("等待超时 " + label);
    }
}
