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
import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.security.Vault;
import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.training.CoachFollow;
import com.shilei.gym.training.LocalChanges;
import com.shilei.gym.training.Training;
import com.shilei.gym.training.PlanFill;
import com.shilei.gym.nutrition.Nutrition;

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
                if(action instanceof android.widget.CheckBox option){
                    if(!option.isChecked())option.performClick();
                    return option.isChecked();
                }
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
        followUp(scene,text);
        dialogButton(scene,"确认发送");
    }
    private static void followUp(ActivityScenario<MainActivity> scene,String text){
        scene.onActivity(a->{
            coach(a).composeText(text);
            assertTrue(a.findViewById(R.id.coach22_send).performClick());
        });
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
                                yield "{'kind':'QUESTION','questionType':'LIMIT','text':'近 4 周有 12 个计划日，你练了 10 天。卧推可以先照旧。4 次同类训练里，侧平举和弯举只有 1 次都做完了。\\n\\n末两项没做完是时间不够吗？'}";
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
                        adjust(scene);
                        visible(scene,"等待训练结果");
                        button(scene,"在计划页手动编辑");
                    } else {
                        visible(scene,"帮我安排训练");
                        scene.onActivity(a->{
                            try {client.set(new ViewModelProvider(coach(a)).get(AssistViewModel.class),fake);}
                            catch(IllegalAccessException e){throw new AssertionError(e);}
                        });
                        scene.onActivity(a->{
                            coach(a).composeText("最近练得怎么样，卧推和后两项有什么需要调整的？");
                            a.findViewById(R.id.coach22_send).performClick();
                        });
                        capture(scene,"first-send");
                        dialogButton(scene,"本次对话沿用此范围");
                        capture(scene,"scope");
                        assertEquals(0,calls.get());
                        dialogButton(scene,"确认发送");
                        visible(scene,"末两项没做完是时间不够吗");
                        scene.onActivity(a->{
                            var view=a.getWindow().getDecorView();
                            assertNull(find(view,"试排 30 分钟",false));
                            assertNull(find(view,"本机 · 训练概况",false));
                            assertTrue(new ViewModelProvider(coach(a)).get(AssistViewModel.class).granted());
                        });
                        capture(scene,"answer");
                        button(scene,"已核对 2 项依据  ›");
                        visible(scene,"本机 · 训练概况");
                        capture(scene,"evidence");
                        button(scene,"已核对 2 项依据  ▴");
                        button(scene,"时间不够");
                        scene.onActivity(a->assertEquals("时间不够",coach(a).typed()));
                        assertEquals(2,calls.get());
                        followUp(scene,"时间不够，今天只有半小时，卧推和划船保留");
                        visible(scene,"调整预览");
                        followUp(scene,"侧平举恢复三组，弯举只做一组");
                        visible(scene,"3 → 1 组");
                        capture(scene,"difference");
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
                button(scene,day+" · 上次调整复查 ›");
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
                adjust(scene);
                button(scene,"试排 30 分钟");
                button(scene,"更多调整");
                dialogButton(scene,"只观察原计划");
                dialogButton(scene,"返回预览");
                visible(scene,"只改 "+day);
                assertEquals(start.version,repo.read().version);
                button(scene,"更多调整");
                dialogButton(scene,"只观察原计划");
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

    @androidx.annotation.RequiresApi(29)
    private static void adjust(ActivityScenario<MainActivity> scene){
        visible(scene,"帮我安排训练");
        scene.onActivity(a->a.findViewById(R.id.coach22_more).performClick());
        dialogButton(scene,"教练技能  ›");
        dialogButton(scene,"调整训练");
    }

    @Test @SdkSuppress(minSdkVersion=29)
    public void previewConfirmAndReopenOneFollowUp() throws Exception {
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
                adjust(scene);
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
                adjust(reopened);
                visible(reopened, "等待训练结果");
                assertEquals(reviewId, verifyApplied(repo.read(), initial));
            }
        } finally {
            instance.set(null, previous);
            db.close();
        }
    }

    private static void tab(ActivityScenario<MainActivity> scene,int id){
        scene.onActivity(a->assertTrue(a.findViewById(id).performClick()));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    // Opt-in capture only on the isolated verification package while the test owns focus.
    @androidx.annotation.RequiresApi(29)
    private static void capture(ActivityScenario<MainActivity> scene,String name)throws Exception{
        if(!"yes".equals(InstrumentationRegistry.getArguments().getString("screens")))return;
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        var app=instrumentation.getTargetContext();
        assertEquals("com.shilei.gym.v22verify",app.getPackageName());
        SystemClock.sleep(520);
        instrumentation.waitForIdleSync();
        Rect area=new Rect();
        scene.onActivity(a->{
            boolean focus=false;
            for(View w:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                if(w.hasWindowFocus() && w.getContext().getPackageName().equals(app.getPackageName()))focus=true;
            }
            assertTrue(focus);
            a.getWindow().getDecorView().getWindowVisibleDisplayFrame(area);
        });
        var screen=instrumentation.getUiAutomation().takeScreenshot();
        assertNotNull(screen);
        var crop=android.graphics.Bitmap.createBitmap(screen,area.left,area.top,area.width(),area.height());
        try(var out=app.openFileOutput("skills-"+name+".png",0)){
            assertTrue(crop.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));
        } finally {crop.recycle();screen.recycle();}
    }

    @Test @SdkSuppress(minSdkVersion=29)
    public void noContinuationAfterBackgroundDuringFirstRequest()throws Exception{
        interruptFirstRequest("background");
    }
    @Test @SdkSuppress(minSdkVersion=29)
    public void lateReplyAfterRevocation()throws Exception{
        interruptFirstRequest("revoke");
    }
    @Test @SdkSuppress(minSdkVersion=29)
    public void lateReplyAfterReplacingDataset()throws Exception{
        interruptFirstRequest("replace");
    }
    @androidx.annotation.RequiresApi(29)
    private void interruptFirstRequest(String cause)throws Exception{
        var app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assumeTrue("com.shilei.gym.v22verify".equals(app.getPackageName()));
        assertFalse(new Vault(app).hasKey());
        var prefs=app.getSharedPreferences("private_cloud",0);
        var db=Room.inMemoryDatabaseBuilder(app,GymDatabase.class).build();
        var field=GymDatabase.class.getDeclaredField("instance");
        field.setAccessible(true);
        var old=field.get(null);
        var sent=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var count=new AtomicInteger();
        try{
            field.set(null,db);
            var repo=new GymRepository(db);
            var start=repo.write(repo.read(),s->seed(s,LocalDate.now(CLOCK).toString()));
            assertTrue(prefs.edit().putString("cipher","test-marker").putBoolean("enabled",true)
                    .putLong("version",9).commit());
            AssistViewModel.Client fake=(protocol,model)->new AgentRunner.Model(){
                public int estimate(AgentRunner.Request r){return 1000;}
                public void cancel(){release.countDown();}
                public AgentRunner.Reply complete(AgentRunner.Request r,Runnable guard,java.util.function.Consumer<String> delta){
                    guard.run();
                    count.incrementAndGet();
                    sent.countDown();
                    try{assertTrue(release.await(10,java.util.concurrent.TimeUnit.SECONDS));}
                    catch(InterruptedException e){throw new IllegalStateException(e);}
                    if(!cause.equals("background"))
                        return new AgentRunner.Reply("{\"kind\":\"SHORTEN\",\"minutes\":30}",List.of(),null);
                    return new AgentRunner.Reply("",List.of(new AgentRunner.Call("q","training_overview","{}")),null);
                }
            };
            var client=AssistViewModel.class.getDeclaredField("client");
            client.setAccessible(true);
            try(var scene=ActivityScenario.launch(MainActivity.class)){
                openCoach(scene,start.dataset);
                adjust(scene);
                visible(scene,"试排 30 分钟");
                scene.onActivity(a->{
                    try{client.set(new ViewModelProvider(coach(a)).get(AssistViewModel.class),fake);}
                    catch(IllegalAccessException e){throw new AssertionError(e);}
                    coach(a).composeText("帮我分析最近的训练");
                    a.findViewById(R.id.coach22_send).performClick();
                });
                dialogButton(scene,"允许查记录");
                dialogButton(scene,"确认发送");
                assertTrue(sent.await(5,java.util.concurrent.TimeUnit.SECONDS));
                if(cause.equals("background")){
                    scene.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                    assertFalse(com.shilei.gym.CoachForeground.ticket()>0);
                }else if(cause.equals("revoke")){
                    assertTrue(prefs.edit().putLong("version",10).putBoolean("enabled",false).commit());
                }else{
                    repo.replace(start,BackupCodec.decode(new java.io.ByteArrayInputStream(BackupCodec.encode(start))));
                    assertNotEquals(start.dataset,repo.read().dataset);
                }
                release.countDown();
                if(cause.equals("background"))scene.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
                await(scene,cause,a->{
                    var vm=new ViewModelProvider(coach(a)).get(AssistViewModel.class);
                    return !vm.busy && !vm.paused && !vm.hasResult()
                            && (vm.session==null || vm.session.preview()==null && vm.session.turns().isEmpty())
                            && (!cause.equals("background") || vm.status.contains("未自动续发"));
                });
                assertEquals(1,count.get());
                assertTrue(CoachFollow.reviews(repo.read(),CLOCK).isEmpty());
                if(!cause.equals("replace"))assertEquals(start.version,repo.read().version);
            }
        }finally{
            release.countDown();
            prefs.edit().remove("cipher").remove("enabled").remove("version").commit();
            field.set(null,old);
            db.close();
        }
    }

    @Test @SdkSuppress(minSdkVersion=29)
    public void inlineAndReferenceScreens()throws Exception{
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
            var date=LocalDate.now(CLOCK);
            // Keep next week's three days free. A future seed on a weekend can occupy Monday.
            String day=date.toString();
            var start=repo.write(repo.read(),s->{seedHistory(s,date);seed(s,day);});
            try(var scene=ActivityScenario.launch(MainActivity.class)){
                openCoach(scene,start.dataset);
                visible(scene,"上次练得怎么样");
                visible(scene,"帮我安排训练");
                visible(scene,"最近有进步吗");
                capture(scene,"home");
                tab(scene,R.id.coach22_more);
                capture(scene,"plus");
                dialogButton(scene,"引用计划");
                dialogButton(scene,day+" · 4 项");
                scene.onActivity(a->coach(a).composeText("想调整这次"));
                tab(scene,R.id.coach22_more);
                dialogButton(scene,"选择动作");
                visible(scene,day+" 计划");
                await(scene,"first action",a->{
                    for(View w:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                        if(!w.hasWindowFocus() || w==a.getWindow().getDecorView())continue;
                        View label=find(w,"1 · ",false);
                        if(label!=null && label.isClickable())return label.performClick();
                    }
                    return false;
                });
                tab(scene,R.id.history);
                tab(scene,R.id.coach);
                visible(scene,"第 1 项");
                scene.onActivity(a->assertEquals("想调整这次",coach(a).typed()));
                button(scene,day+" 计划  ×");
                scene.onActivity(a->coach(a).composeText(""));
                button(scene,"帮我安排训练");
                button(scene,"下周");
                visible(scene,"下周想练几天");
                scene.onActivity(a->{
                    coach(a).composeText("3 天，主要想增肌");
                    a.findViewById(R.id.coach22_send).performClick();
                });
                visible(scene,"每次不一样");
                capture(scene,"single");
                button(scene,"45 分钟");
                visible(scene,"下周哪几天方便");
                for(String choice:List.of("一","三","五"))button(scene,choice);
                visible(scene,"确认这 3 天");
                capture(scene,"multi");
                scene.onActivity(a->coach(a).composeText("还想再补充"));
                tab(scene,R.id.week);
                tab(scene,R.id.history);
                tab(scene,R.id.coach);
                visible(scene,"确认这 3 天");
                scene.recreate();
                visible(scene,"确认这 3 天");
                scene.onActivity(a->assertEquals("还想再补充",coach(a).typed()));
                tab(scene,R.id.coach22_history);
                await(scene,"drawer owns focus",a->{
                    for(View w:android.view.inspector.WindowInspector.getGlobalWindowViews())
                        if(w.hasWindowFocus() && find(w,"目标与复查",true)!=null)return true;
                    return false;
                });
                capture(scene,"drawer");
                InstrumentationRegistry.getInstrumentation().getUiAutomation().performGlobalAction(
                        android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
                await(scene,"drawer dismissed",MainActivity::hasWindowFocus);
                button(scene,"确认这 3 天");
                capture(scene,"ready");
                visible(scene,"核对条件与排课方式");
                assertEquals(start.version,repo.read().version);
            }
        } finally {field.set(null,old);db.close();}
    }

    @Test @SdkSuppress(minSdkVersion=29)
    public void mealManualRebaseAndReceiptAfterTabSwitch()throws Exception{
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
            var start=repo.write(repo.read(),s->seed(s,day));
            try(var scene=ActivityScenario.launch(MainActivity.class)){
                openCoach(scene,start.dataset);
                adjust(scene);
                button(scene,"试排 30 分钟");
                visible(scene,"调整预览");
                var preview=new java.util.concurrent.atomic.AtomicReference<CoachFollow.Preview>();
                scene.onActivity(a->{
                    var vm=new ViewModelProvider(coach(a)).get(AssistViewModel.class);
                    preview.set(vm.session.preview());
                    coach(a).composeText("还有半句");
                });
                tab(scene,R.id.today);
                scene.onActivity(a->{
                    var gym=gym(a);
                    var state=gym.state().getValue();
                    var meal=Nutrition.draft(LocalDate.now(CLOCK).toString(),"午餐");
                    meal.portions.add(Nutrition.portion(Nutrition.search(state,"白米饭").get(0),
                            new java.math.BigDecimal("150"),"g",false));
                    gym.confirm(state,Nutrition.RECEIPT,meal.id,s->Nutrition.confirm(s,meal,null,0),null);
                });
                await(scene,"meal saved",a->gym(a).state().getValue().meals.size()==1);
                tab(scene,R.id.coach);
                visible(scene,"调整预览");
                scene.onActivity(a->{
                    var proposal=new ViewModelProvider(coach(a)).get(AssistViewModel.class).session.preview();
                    assertNotEquals(preview.get().id(),proposal.id());
                    assertEquals(preview.get().summary(),proposal.summary());
                    assertEquals("还有半句",coach(a).typed());
                });
                tab(scene,R.id.week);
                scene.onActivity(a->{
                    var gym=gym(a);
                    gym.write(gym.state().getValue(),s->{
                        Plan p=s.plan(day);
                        var edit=new PlanFill.Draft(s,p,p.entries.get(0).id);
                        edit.fill(PlanFill.Field.WEIGHT,65000);
                        edit.preview().apply(s);
                    });
                });
                await(scene,"manual weight",a->gym(a).state().getValue().plan(day).revision==2);
                tab(scene,R.id.coach);
                visible(scene,"已改为 65 kg");
                scene.onActivity(a->assertNull(find(a.getWindow().getDecorView(),"只改 "+day,true)));
                button(scene,"保留新重量重新试排");
                button(scene,"应用 "+day+" 并复查一次");
                tab(scene,R.id.history);
                await(scene,"applied off tab",a->gym(a).state().getValue().plan(day).revision==3);
                tab(scene,R.id.coach);
                visible(scene,"操作回执");
                var end=repo.read();
                assertEquals(1,CoachFollow.reviews(end,CLOCK).size());
                assertEquals(1,end.local.stream().filter(l->CoachFollow.RECEIPT.equals(l.kind)).count());
                assertEquals(65000,(int)end.plan(day).entries.get(0).sets.get(0).grams);
                assertEquals(1,end.meals.size());
            }
        } finally {field.set(null,old);db.close();}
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
