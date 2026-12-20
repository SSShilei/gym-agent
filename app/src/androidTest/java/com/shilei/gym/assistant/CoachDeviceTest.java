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
            Window window = switch(name) {
                case "coach-question","coach-edit","coach-confirm","coach-history-resume",
                        "coach-day","coach-sets","coach-prefill","coach-dates" -> panel(a).getWindow();
                case "coach-week-drill","coach-week-details","coach-review-seven" -> evidence(a).getWindow();
                case "coach-history","coach-daily-edit" -> history(a).getWindow();
                case "coach-reopened-decision" -> receipt(a).getWindow();
                case "coach-future-decision","coach-future-selection" -> decision(a).getWindow();
                default -> a.getWindow();
            };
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
        return draft(db,s,monday,false);
    }
    private static WeekSessions.View draft(GymDatabase db,State s,String monday,boolean repeat) {
        var clock=Clock.systemDefaultZone();
        var service=new WeekSessions(db,clock,()->-1L);
        var v=service.create(s);
        Answer days=new Answer(AVAILABILITY,"2");
        days.days.addAll(List.of(0,2,4));
        Answer equipment=new Answer(EQUIPMENT);
        equipment.items.add("徒手");
        if(repeat)equipment.items.add("哑铃");
        for(Answer answer:List.of(new Answer(WEEK,monday),new Answer(GOAL,"增肌"),
                new Answer(EXPERIENCE,"规律训练"),days,new Answer(DURATION,"45"),equipment,
                new Answer(STYLE,"全身"),new Answer(EXCLUSIONS))) {
            v=service.answer(v,s,answer,answer.key.prompt);
        }
        var planner=new WeekPlanner(s,v.survey(),clock);
        var d=planner.blank(v.header().answers,v.header().zone);
        d.selected.clear();
        for(int i : repeat ? new int[]{2,4} : new int[]{0,2}){
            d.selected.add(i);
            d.plans[i]=planner.newPlan(i);
            d.plans[i].entries.add(planner.entry(i,"push-up",3,8,10,60,null));
            if(repeat)d.plans[i].entries.add(planner.entry(i,"push-up",3,8,10,60,null));
        }
        planner.validate(d);
        return service.preview(v,d,"本机预览，尚未写入计划",null,()->true);
    }
    private static State data(GymRepository repo) {
        return repo.write(repo.read(),s->{
            LocalDate date=LocalDate.now();
            for(int offset:new int[]{26,19,18,13,10,8,5,2,0}) {
                LocalDate day=date.minusDays(offset);
                var plan=Training.editPlan(s,day.toString());
                plan.title=offset==2?null:"练胸日";
                for(String id:new String[]{"bench-press","push-up","pushdown"}) {
                    Integer grams=id.equals("push-up")?null:Integer.valueOf(id.equals("pushdown")?15000:offset<=2?60000:57500);
                    var e=Training.entry(s,id,3,grams,8,90);
                    e.slotId=id;
                    if(offset==0)e.progression="linear";
                    plan.entries.add(e);
                }
                var applied=Training.applyPlan(s,plan);
                if(offset==0)continue;
                var zone=java.time.ZoneId.systemDefault();
                var time=new Training.Time(day.atTime(10,0).atZone(zone).toInstant().toEpochMilli(),1000,1,zone.getId());
                var w=Training.start(s,applied,time);
                for(var e:w.entries)for(var r:e.sets)Training.complete(s,w.id,r.id,r.grams,r.count,time);
                Training.finish(s,w.id,false,new Training.Time(time.wall()+2400000L,2401000,1,time.zone()));
            }
        });
    }
    private static android.app.Dialog decision(MainActivity a) {
        var sheet=a.getSupportFragmentManager().findFragmentByTag("panel.suggestions");
        return sheet instanceof androidx.fragment.app.DialogFragment f ? f.getDialog() : null;
    }
    private static android.app.Dialog receipt(MainActivity a) {
        var sheet=a.getSupportFragmentManager().findFragmentByTag("panel.receipt");
        return sheet instanceof androidx.fragment.app.DialogFragment f && f.isResumed()?f.getDialog():null;
    }
    private static android.app.Dialog evidence(MainActivity a) {
        var sheet=a.getSupportFragmentManager().findFragmentByTag("review-drill");
        return sheet instanceof androidx.fragment.app.DialogFragment f && f.isResumed() ? f.getDialog() : null;
    }
    private static android.app.Dialog history(MainActivity a) {
        var coach=root(a);
        if(coach==null)return null;
        try {
            Field field=CoachFragment.class.getDeclaredField("menu");
            field.setAccessible(true);
            return (android.app.Dialog)field.get(coach);
        } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }
    private static View content(android.app.Dialog dialog) {
        return dialog==null || !dialog.isShowing()?null:dialog.getWindow().getDecorView();
    }
    private static boolean pressIn(View root,String prefix) {
        TextView node=match(root,prefix);
        if(node==null || !node.isLaidOut())return false;
        View target=node;
        while(!target.isClickable() && target!=root && target.getParent() instanceof View parent)
            target=parent;
        if(!target.isEnabled() || !target.isClickable())return false;
        target.requestRectangleOnScreen(new android.graphics.Rect(0,0,target.getWidth(),target.getHeight()),true);
        return target.performClick();
    }
    private void local(String prefix,boolean press) {
        waitUntil(prefix,a->{
            var d=decision(a);
            if(d==null || !d.isShowing())return false;
            TextView node=match(d.getWindow().getDecorView(),prefix);
            if(node==null || !node.isLaidOut())return false;
            if(!press)return true;
            if(!node.isEnabled() || !node.isClickable())return false;
            node.requestRectangleOnScreen(new android.graphics.Rect(0,0,node.getWidth(),node.getHeight()),true);
            if(node instanceof CompoundButton box){
                boolean before=box.isChecked();
                box.performClick();
                return before!=box.isChecked();
            }
            return node.performClick();
        });
    }
    @FunctionalInterface private interface Scene {
        void run(GymDatabase database,GymRepository repository,State source) throws Exception;
    }
    private void withCoach(boolean populate,Scene scene) throws Exception {
        var app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Field field=GymDatabase.class.getDeclaredField("instance");
        field.setAccessible(true);
        Object previous=field.get(null);
        GymDatabase db=Room.inMemoryDatabaseBuilder(app,GymDatabase.class).build();
        field.set(null,db);
        try {
            GymRepository repo=new GymRepository(db);
            State seed=populate?data(repo):repo.read();
            scenario=ActivityScenario.launch(MainActivity.class);
            scenario.onActivity(a->a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            waitUntil("合成训练记录",a->state(a)!=null && seed.dataset.equals(state(a).dataset));
            scenario.onActivity(a->a.findViewById(R.id.coach).performClick());
            view("今天想怎么练",false,false);
            scene.run(db,repo,seed);
        } finally {
            try {if(scenario!=null)scenario.close();}
            finally {field.set(null,previous);db.close();}
        }
    }

    @Test public void syntheticReplyReopensWithItsOwnFollowUp() throws Exception {
        withCoach(false,(db,repo,seed)->{
            String question="力量训练怎么做笔记？";
            String answer="可以从动作、组数和每组次数开始记录。";
            scenario.onActivity(a->{
                EditText input=a.findViewById(R.id.coach22_input);
                input.setText(question);
                a.findViewById(R.id.coach22_send).performClick();
            });
            view("本地模式 · 消息未发送",false,false);
            // UI fixture in a private in-memory DB. No key, provider, permission changes or model calls.
            var threads=new DailyThreads(db);
            CoachTask task=CoachTask.create(seed,-1,question,true,false,false,0,List.of());
            task.prepareDialogue(null,"deepseek-flash");
            threads.begin(seed,task,()->true);
            scenario.onActivity(a->new ViewModelProvider(a).get(CoachViewModel.class).screen.setValue(
                    new CoachViewModel.Screen(null,true,"可以从动作","")));
            view("可以从动作",false,false);
            assertTrue(new ConversationStore(db).list(seed.dataset).isEmpty());
            task.result=new com.shilei.gym.coach.Coach.Result();
            task.result.kind="chat";
            task.result.text=answer;
            threads.finish(seed,task,()->true);
            scenario.onActivity(a->new ViewModelProvider(a).get(CoachViewModel.class).screen.setValue(
                    new CoachViewModel.Screen(task,false,"","")));
            view(answer,false,false);
            scenario.onActivity(a->a.findViewById(R.id.coach22_new).performClick());
            view("今天想怎么练",false,false);
            scenario.onActivity(a->a.findViewById(R.id.coach22_history).performClick());
            waitUntil("重开完整问答",a->pressIn(content(history(a)),"训练问答 · "+question));
            view(question,false,false);
            view(answer,false,false);
            scenario.onActivity(a->{
                View screen=a.getWindow().getDecorView();
                for(String label:List.of("会话管理","修改名称","归档为只读","删除此会话","本机保存 ·"))
                    assertNull(label,match(screen,label));
                EditText input=a.findViewById(R.id.coach22_input);
                input.setText("30分钟");
                input.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
            });
            view("本地模式 · 消息未发送",false,false);
            view("30分钟",false,false);
            view(answer,false,false);
            capture("coach-follow-up");
            assertEquals(1,threads.read(repo.read(),task.id,-1).turns().size());
        });
    }

    @Test public void freeTextNeverOpensQuickQuestions() throws Exception {
        withCoach(false,(db,repo,seed)->{
            String question="卧推时如何保持稳定？给点动作建议";
            int action=android.view.inputmethod.EditorInfo.IME_ACTION_SEND;
            scenario.onActivity(a->{
                EditText input=a.findViewById(R.id.coach22_input);
                View send=a.findViewById(R.id.coach22_send);
                assertFalse(send.isEnabled());
                input.setText("   ");
                assertFalse(send.isEnabled());
                input.onEditorAction(action);
                assertNull(content(history(a)));
                input.setText(question);
                assertTrue(send.isEnabled());
                assertTrue(send.performClick());
            });
            view("本地模式 · 消息未发送",false,false);
            view(question,false,false);
            view("本地动作库 · 杠铃卧推",false,false);
            waitUntil("没有弹出快捷提问",a->content(history(a))==null && a.hasWindowFocus());
            capture("coach-free");
            view("重新编辑",false,true);
            String second="训练后想写复盘笔记，要记哪几件事？";
            scenario.onActivity(a->{
                EditText input=a.findViewById(R.id.coach22_input);
                assertEquals(question,input.getText().toString());
                input.setText(second);
                input.onEditorAction(action);
            });
            view(second,false,false);
            waitUntil("键盘发送后仍在会话中",a->content(history(a))==null && a.hasWindowFocus());
            scenario.onActivity(a->assertTrue(a.findViewById(R.id.coach22_more).performClick()));
            waitUntil("加号打开教练技能",a->match(content(history(a)),"教练技能")!=null);
            assertTrue(repo.read().plans.isEmpty());
        });
    }

    /** Exercise the same local editor with a synthetic pending result. No provider or credentials. */
    @Test public void dailyPreviewCanBeRevisedOffline() throws Exception {
        withCoach(false,(db,repo,seed)->{
            AtomicReference<CoachTask> proposal=new AtomicReference<>();
            scenario.onActivity(a->{
                var vm=new ViewModelProvider(a).get(CoachViewModel.class);
                proposal.set(CoachTask.create(seed,vm.vault.version(),"今天练胸",false,false,false,30,List.of()));
            });
            CoachTask task=proposal.get();
            var plan=Training.editPlan(seed,task.day);
            var entry=Training.entry(seed,"bench-press",3,null,10,60);
            plan.entries.add(entry);
            task.result=new com.shilei.gym.coach.Coach.Result();
            task.result.kind="draft";
            task.result.plan=plan;
            task.result.seconds=task.validate(seed,plan);
            repo.checkpoint(seed,task.record(),()->true);
            scenario.onActivity(a->{
                var vm=new ViewModelProvider(a).get(CoachViewModel.class);
                vm.screen.setValue(new CoachViewModel.Screen(task,false,"",""));
                try {
                    var open=CoachFragment.class.getDeclaredMethod("editTargets",CoachTask.class,Entry.class);
                    open.setAccessible(true);
                    open.invoke(root(a),task,entry);
                } catch(ReflectiveOperationException error) {throw new AssertionError(error);}
            });
            waitUntil("单日调整休息",a->pressIn(content(history(a)),"120 秒"));
            waitUntil("单日草案预览",a->match(content(history(a)),"工作组预览")!=null);
            capture("coach-daily-edit");
            waitUntil("更新单日草案",a->pressIn(content(history(a)),"更新草案"));
            waitUntil("仅保存候选",a->{
                var screen=new ViewModelProvider(a).get(CoachViewModel.class).screen.getValue();
                return screen!=null && screen.task()!=null && screen.task().preview==2;
            });
            State state=repo.read();
            assertTrue(state.plans.isEmpty());
            var saved=CoachTask.pending(state,task.consent,task.id);
            assertNotNull(saved);
            assertEquals(2,saved.preview);
            assertEquals(3,saved.result.plan.entries.get(0).sets.stream()
                    .filter(r->!r.warmup && r.restSeconds==120 && r.count==10).count());
        });
    }

    private void submitText(String question) {
        scenario.onActivity(a->{
            EditText input=a.findViewById(R.id.coach22_input);
            input.setText(question);
            assertTrue(a.findViewById(R.id.coach22_send).performClick());
        });
    }
    @Test public void followWeeklyDraftAcrossTwoDates() throws Exception {
        withCoach(false,(db,repo,seed)->{
            String monday=LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY)).toString();
            var candidate=draft(db,seed,monday,true);
            scenario.onActivity(a->Hub.coach(root(a),"week",monday,candidate.id(),null,candidate.draft().id));
            view("一键导入",false,false);
            submitText("周三只有30分钟");
            view("修改预览 · 仅调整草案",false,false);
            submitText("把第二个动作换成哑铃");
            view("候选 1 · ",false,false);
            capture("coach-week-options");
            submitText("就第一个");
            view("更新草案",false,false);
            submitText("周五也一样");
            waitUntil("输入提示跟随周五",a->((EditText)a.findViewById(R.id.coach22_input))
                    .getHint().toString().contains("周五"));
            capture("coach-week-repeat");
            assertTrue(repo.read().plans.isEmpty());
            view("更新草案",false,true);
            waitUntil("保存双日修改",a->{
                var d=week(a).current().draft();
                if(d.preview!=candidate.draft().preview+1)return false;
                for(int i:new int[]{2,4}) {
                    assertEquals("push-up",d.plans[i].entries.get(0).exerciseId);
                    assertEquals("哑铃",d.plans[i].entries.get(1).equipment);
                }
                return true;
            });
            assertTrue(repo.read().plans.isEmpty());
        });
    }

    @Test public void reviseDraftBeforeImport() throws Exception {
        withCoach(false,(db,repo,seed)->{
            String monday=LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY)).toString();
            var candidate=draft(db,seed,monday);
            scenario.onActivity(a->Hub.coach(root(a),"week",monday,candidate.id(),null,candidate.draft().id));
            view("一键导入",false,false);
            view("查看全部",false,true);
            view("周一",true,true);
            view("编辑周一",true,true);
            view("编辑第 1 项",true,false);
            capture("coach-day");
            view("编辑第 1 项",true,true);
            view("120 秒",true,true);
            view("工作组预览",true,false);
            capture("coach-sets");
            assertTrue(repo.read().plans.isEmpty());
            view("更新草案",true,true);
            waitUntil("草案休息时间已更新",a->week(a).current().draft().plans[0].entries.get(0).sets
                    .stream().filter(x->!x.warmup).allMatch(x->x.restSeconds==120));
            scenario.onActivity(a->{ if(panel(a)!=null)panel(a).dismiss(); });
            waitUntil("回到草案",a->content(panel(a))==null);
            assertTrue(repo.read().plans.isEmpty());
            scenario.onActivity(a->{
                EditText input=a.findViewById(R.id.coach22_input);
                input.setText("周一俯卧撑改成 4 组");
                assertTrue(a.findViewById(R.id.coach22_send).performClick());
            });
            view("工作组预览",true,false);
            capture("coach-prefill");
            view("更新草案",true,true);
            waitUntil("工作组已更新",a->week(a).current().draft().plans[0].entries.get(0).sets
                    .stream().filter(x->!x.warmup).count()==4);
            scenario.onActivity(a->{ if(panel(a)!=null)panel(a).dismiss(); });
            waitUntil("关闭编辑",a->content(panel(a))==null);
            assertTrue(repo.read().plans.isEmpty());
            capture("coach-revised");
            view("查看全部",false,true);
            view("确认新增",true,true);
            view("✓ 已导入",false,false);
            State after=repo.read();
            assertEquals(2,after.plans.size());
            var first=after.plan(monday).entries.get(0);
            assertEquals(4,first.sets.stream().filter(x->!x.warmup).count());
            assertTrue(first.sets.stream().filter(x->!x.warmup).allMatch(x->x.restSeconds==120));
            var other=after.plan(LocalDate.parse(monday).plusDays(2).toString()).entries.get(0);
            assertEquals(3,other.sets.stream().filter(x->!x.warmup).count());
            assertTrue(other.sets.stream().filter(x->!x.warmup).allMatch(x->x.restSeconds==60));
        });
    }

    @Test public void suggestionsExpireAfterConcurrentEdit() throws Exception {
        withCoach(true,(db,repo,seed)->{
            String today=LocalDate.now().toString();
            scenario.onActivity(a->a.findViewById(R.id.coach22_more).performClick());
            waitUntil("教练技能",a->pressIn(content(history(a)),"教练技能"));
            waitUntil("进阶建议",a->pressIn(content(history(a)),"下次怎么练"));
            view("杠铃卧推",false,false);
            scenario.onActivity(a->assertNull(match(a.getWindow().getDecorView(),"确认调整")));
            capture("coach-choice-empty");
            view("杠铃卧推",false,true);
            view("确认调整 1 项",false,false);
            AtomicReference<TextView> stale=new AtomicReference<>();
            scenario.onActivity(a->stale.set(match(a.getWindow().getDecorView(),"确认调整")));
            // An independent local editor changes the same plan while the old decision is open.
            State updated=repo.write(seed,s->{
                var plan=Training.editPlan(s,today);
                plan.title="调整后的练胸日";
                for(var row:plan.entries.get(0).sets)if(!row.warmup)row.restSeconds=120;
                Training.applyPlan(s,plan);
            });
            scenario.onActivity(a->new ViewModelProvider(a).get(GymViewModel.class).refresh());
            waitUntil("旧计划失效",a->state(a).version==updated.version && !stale.get().isAttachedToWindow());
            scenario.onActivity(a->{
                stale.get().performClick();
                assertNull(match(a.getWindow().getDecorView(),"确认调整"));
                assertNull(content(decision(a)));
            });
            capture("coach-expired");
            State saved=repo.read();
            assertEquals(updated.version,saved.version);
            assertEquals(updated.plan(today).revision,saved.plan(today).revision);
            assertEquals("调整后的练胸日",saved.plan(today).title);
            assertTrue(saved.plan(today).entries.get(0).sets.stream().filter(r->!r.warmup)
                    .allMatch(r->r.grams==60000 && r.restSeconds==120));
            assertFalse(saved.local.stream().anyMatch(l->com.shilei.gym.training.LocalChanges.KIND.equals(l.kind)));
        });
    }

    @Test public void changeSuggestionDayInPlaceWithoutCarryingSelection() throws Exception {
        withCoach(true,(db,repo,seed)->{
            LocalDate today=LocalDate.now();
            var next=today.plusDays(2);
            var updated=repo.write(seed,s->{
                var future=Training.editPlan(s,next.toString());
                future.title="轻松日";
                future.entries.add(Training.entry(s,"push-up",2,null,8,60));
                Training.applyPlan(s,future);
            });
            scenario.onActivity(a->new ViewModelProvider(a).get(GymViewModel.class).refresh());
            waitUntil("刷新训练日",a->state(a).version==updated.version);
            view("上次练得怎么样",false,true);
            view("下次训练建议",false,true);
            view("杠铃卧推",false,true);
            view("确认调整 1 项",false,false);
            var fmt=java.time.format.DateTimeFormatter.ofPattern("M月d日 E",java.util.Locale.CHINA);
            view(today.format(fmt),false,true);
            capture("coach-select-day");
            view(next.format(fmt),false,true);
            view("这天暂时无需调整",false,false);
            scenario.onActivity(a->{
                assertNull(match(a.getWindow().getDecorView(),"确认调整"));
                assertNull(content(decision(a)));
            });
            view(next.format(fmt),false,true);
            view(today.format(fmt),false,true);
            view("杠铃卧推",false,false);
            scenario.onActivity(a->assertNull(match(a.getWindow().getDecorView(),"确认调整")));
            assertEquals(updated.version,repo.read().version);
        });
    }

    @Test public void followUpUsesLocalReviewAndCanBeClosed() throws Exception {
        withCoach(true,(db,repo,seed)->{
            view("上次练得怎么样",false,true);
            view("下次训练建议",false,false);
            scenario.onActivity(a->assertNull(match(a.getWindow().getDecorView(),"正在讨论 · ")));
            scenario.onActivity(a->{
                EditText input=a.findViewById(R.id.coach22_input);
                input.setText("那下次呢？");
                input.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
            });
            view("仅本机 · 1 场有效训练",false,false);
            capture("coach-discussion");
            scenario.onActivity(a->a.findViewById(R.id.coach22_more).performClick());
            waitUntil("结束本次讨论",a->pressIn(content(history(a)),"结束本次讨论"));
            scenario.onActivity(a->{
                EditText input=a.findViewById(R.id.coach22_input);
                input.setText("那下次呢？");
                a.findViewById(R.id.coach22_send).performClick();
            });
            view("本地模式 · 消息未发送",false,false);
            assertTrue(new ConversationStore(db).list(seed.dataset).isEmpty());
        });
    }

    @Test public void reviewWeekChartAndExpandDetails() throws Exception {
        withCoach(true,(db,repo,seed)->{
            LocalDate today=LocalDate.now();
            view("最近有进步吗",false,true);
            waitUntil("点击第三周柱形",a->pressIn(a.getWindow().getDecorView(),"第 3 周"));
            waitUntil("第三周仅含三场训练",a->match(content(evidence(a)),"查看 3 场训练明细")!=null);
            scenario.onActivity(a->{
                View box=content(evidence(a));
                var selected=(View)match(box,"第 3 周").getParent();
                assertTrue(selected.isSelected());
                assertTrue(selected.getContentDescription().toString().contains(
                        today.minusDays(13)+" 至 "+today.minusDays(7)+"，27 组"));
                assertNull(match(box,today.minusDays(13)+" · "));
            });
            capture("coach-week-drill");
            waitUntil("展开筛选后的训练明细",a->pressIn(content(evidence(a)),"查看 3 场训练明细"));
            waitUntil("查看三场训练组次",a->{
                View box=content(evidence(a));
                var row=match(box,"杠铃卧推 · ");
                if(row==null || !row.isLaidOut())return false;
                assertTrue(row.getText().toString().contains("57.5"));
                for(int offset:new int[]{13,10,8})assertNotNull(match(box,today.minusDays(offset)+" · "));
                assertNull(match(box,today.minusDays(2)+" · "));
                row.requestRectangleOnScreen(new android.graphics.Rect(0,0,row.getWidth(),row.getHeight()),true);
                return row.getGlobalVisibleRect(new android.graphics.Rect());
            });
            capture("coach-week-details");
            waitUntil("切换至近七天",a->pressIn(content(evidence(a)),"近 7 天"));
            waitUntil("七天统计只有两场",a->match(content(evidence(a)),"查看 2 场训练明细")!=null);
            scenario.onActivity(a->{
                View box=content(evidence(a));
                assertTrue(match(box,"近 7 天").isSelected());
                assertNull(match(box,"每周工作组"));
                assertNull(match(box,today.minusDays(13)+" · "));
            });
            capture("coach-review-seven");
            waitUntil("切换回四周",a->pressIn(content(evidence(a)),"近四周"));
            waitUntil("回到全部八场训练",a->match(content(evidence(a)),"查看 8 场训练明细")!=null);
            assertEquals(seed.version,repo.read().version);
        });
    }

    @Test public void historyResumeAndStopStream() throws Exception {
        withCoach(false,(db,repo,seed)->{
            var service=new WeekSessions(db,Clock.systemDefaultZone(),()->-1);
            view("帮我安排训练",false,true);
            view("完整周排课",false,true);
            view("增肌",true,true);
            view(EXPERIENCE.prompt,true,false);
            var saved=service.list(seed.dataset);
            assertEquals(1,saved.size());
            String id=saved.get(0).id();
            scenario.onActivity(a->assertTrue(panel(a).findViewById(R.id.coach22_close).performClick()));
            waitUntil("收起问题",a->panel(a)==null);
            scenario.onActivity(a->assertTrue(a.findViewById(R.id.coach22_new).performClick()));
            view("今天想怎么练",false,false);
            scenario.onActivity(a->assertTrue(a.findViewById(R.id.coach22_history).performClick()));
            waitUntil("历史会话保留回答进度",a->{
                var row=match(content(history(a)),"安排一周");
                return row!=null && row.isLaidOut() && row.getContentDescription().toString().contains("第 3 题");
            });
            capture("coach-history");
            waitUntil("从历史会话继续",a->pressIn(content(history(a)),"安排一周"));
            view(EXPERIENCE.prompt,true,false);
            scenario.onActivity(a->assertEquals(id,week(a).current().id()));
            capture("coach-history-resume");
            view("规律训练",true,true);
            view(AVAILABILITY.prompt,true,false);
            capture("coach-dates");
            var resumed=service.open(seed.dataset,id);
            assertEquals("增肌",resumed.survey().value(GOAL));
            assertEquals("规律训练",resumed.survey().value(EXPERIENCE));
            assertEquals(1,service.list(seed.dataset).size());
            scenario.onActivity(a->assertTrue(panel(a).findViewById(R.id.coach22_close).performClick()));
            waitUntil("收起续答",a->panel(a)==null);
            scenario.onActivity(a->assertTrue(a.findViewById(R.id.coach22_new).performClick()));
            view("今天想怎么练",false,false);
            var stream=new com.shilei.gym.coach.ReviewFixture();
            StringBuilder visible=new StringBuilder();
            stream.frame("正在整理四周训练。",visible::append);
            scenario.onActivity(a->new ViewModelProvider(a).get(CoachViewModel.class).screen.setValue(
                    new CoachViewModel.Screen(null,true,visible.toString(),"正在接收复盘正文")));
            view("正在整理四周训练",false,false);
            scenario.onActivity(a->{
                View stop=a.findViewById(R.id.coach22_send);
                assertEquals("停止",stop.getContentDescription());
                assertTrue(stop.performClick());
            });
            view("本次任务已取消",false,false);
            scenario.onActivity(a->{
                assertEquals("发送",a.findViewById(R.id.coach22_send).getContentDescription());
                assertNull(match(a.getWindow().getDecorView(),"一键导入"));
            });
            capture("coach-stopped");
            assertTrue(repo.read().plans.isEmpty());
            assertEquals(resumed.revision(),service.open(seed.dataset,id).revision());
        });
    }
    @Test public void reportAndSelectiveDecisionInChat() throws Exception {
        var app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Field field=GymDatabase.class.getDeclaredField("instance");
        field.setAccessible(true);
        Object previous=field.get(null);
        GymDatabase db=Room.inMemoryDatabaseBuilder(app,GymDatabase.class).build();
        field.set(null,db);
        try {
            GymRepository repo=new GymRepository(db);
            var seed=data(repo);
            scenario=ActivityScenario.launch(MainActivity.class);
            scenario.onActivity(a->a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            waitUntil("fixture",a->state(a)!=null && seed.dataset.equals(state(a).dataset));
            scenario.onActivity(a->a.findViewById(R.id.coach).performClick());
            view("今天想怎么练",false,false);
            capture("coach-welcome-live");
            if(Build.VERSION.SDK_INT>=30) {
                waitUntil("window ready",a->a.hasWindowFocus());
                scenario.onActivity(a->{
                    EditText input=a.findViewById(R.id.coach22_input);
                    assertTrue(input.requestFocus());
                    input.setText("看看最近四周");
                    input.setSelection(input.length());
                    input.getWindowInsetsController().show(WindowInsets.Type.ime());
                });
                waitUntil("keyboard visible",a->a.getWindow().getDecorView().getRootWindowInsets()
                        .isVisible(WindowInsets.Type.ime()));
                capture("coach-keyboard");
                scenario.onActivity(a->{
                    EditText input=a.findViewById(R.id.coach22_input);
                    int[] pos=new int[2];
                    input.getLocationInWindow(pos);
                    View frame=a.getWindow().getDecorView();
                    int edge=frame.getHeight()-frame.getRootWindowInsets().getInsets(WindowInsets.Type.ime()).bottom;
                    assertTrue("composer remains reachable",pos[1]+input.getHeight()<=edge+1);
                    assertTrue(a.findViewById(R.id.coach22_send).performClick());
                });
                waitUntil("keyboard hidden",a->!a.getWindow().getDecorView().getRootWindowInsets()
                        .isVisible(WindowInsets.Type.ime()));
            } else view("最近有进步吗",false,true);
            view("第 4 周",false,false);
            capture("coach-report");
            scenario.onActivity(a->a.findViewById(R.id.coach22_more).performClick());
            waitUntil("教练技能",a->pressIn(content(history(a)),"教练技能"));
            waitUntil("上次练得怎么样",a->pressIn(content(history(a)),"上次练得怎么样"));
            view("训练场次",false,false);
            String day=LocalDate.now().minusDays(2).toString();
            view(day+" · 训练复盘",false,false);
            capture("coach-latest");
            scenario.onActivity(a->((EditText)a.findViewById(R.id.coach22_input)).setText("保留这条草稿"));
            view("下次训练建议",false,true);
            view("杠铃卧推",false,false);
            view("下次训练建议",false,true);
            scenario.onActivity(a->{
                View screen=a.getWindow().getDecorView();
                assertNotNull(match(screen,day+" · 训练复盘"));
                assertNull(match(screen,"杠铃卧推"));
                for(String old:List.of("逐项选择","换一天","正在讨论 ·","完整复盘","收起调整建议"))
                    assertNull(old,match(screen,old));
                assertNull(match(screen,"哪些地方可以调整"));
                EditText input=a.findViewById(R.id.coach22_input);
                assertEquals("保留这条草稿",input.getText().toString());
            });
            view("下次训练建议",false,true);
            view("杠铃卧推",false,false);
            capture("coach-ideas");
            view("杠铃卧推",false,true);
            view("俯卧撑",false,true);
            view("确认调整 2 项",false,false);
            scenario.onActivity(a->assertNull(content(decision(a))));
            assertEquals(seed.version,repo.read().version);
            capture("coach-choice");
            scenario.onActivity(a->{
                TextView apply=match(a.getWindow().getDecorView(),"确认调整 2 项");
                assertTrue(apply.performClick());
                assertFalse(apply.isEnabled());
                apply.performClick();
            });
            view("已应用选中的调整",false,false);
            view(day+" · 训练复盘",false,false);
            capture("coach-decision");
            State saved=repo.read();
            assertEquals(1,saved.local.stream().filter(l->com.shilei.gym.training.LocalChanges.KIND.equals(l.kind)).count());
            var entries=saved.plan(LocalDate.now().toString()).entries;
            assertTrue(entries.get(0).sets.stream().filter(r->!r.warmup).allMatch(r->r.grams==62500));
            assertEquals(9,(int)entries.get(1).sets.get(0).count);
            assertEquals(15000,(int)entries.get(2).sets.get(0).grams);
            view("查看决定",false,true);
            waitUntil("已处理的三项建议",a->{
                View details=content(receipt(a));
                return match(details,"1 · 杠铃卧推 · 已采纳")!=null &&
                        match(details,"2 · 俯卧撑 · 已采纳")!=null &&
                        match(details,"3 · 绳索下压 · 未采用")!=null;
            });
            capture("coach-reopened-decision");
            scenario.onActivity(a->assertNull(match(content(receipt(a)),"应用已选")));
            waitUntil("从回执查看当前计划",a->pressIn(content(receipt(a)),"查看当前计划"));
            view("开始训练 · 9 组",false,false);
            assertEquals(saved.version,repo.read().version);
        } finally {
            if(scenario!=null)scenario.close();
            field.set(null,previous);
            db.close();
        }
    }
    private void planOption(String prefix) {
        waitUntil(prefix,a->{
            var host=(NavHostFragment)a.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            var page=host.getChildFragmentManager().getPrimaryNavigationFragment();
            if(!(page instanceof com.shilei.gym.ui.WeekFragment))return false;
            try {
                var field=com.shilei.gym.ui.TrainingPage.class.getDeclaredField("dialogs");
                field.setAccessible(true);
                for(Object value:(List<?>)field.get(page)) {
                    var dialog=(android.app.Dialog)value;
                    TextView action=match(dialog.getWindow().getDecorView(),prefix);
                    if(action!=null && action.isLaidOut())return action.performClick();
                }
            } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
            return false;
        });
    }
    private void nextWeek() {
        LocalDate monday=LocalDate.now().with(DayOfWeek.MONDAY);
        view(monday.getMonthValue()+" 月 "+monday.getDayOfMonth()+" 日",false,true);
        planOption("下一周");
        view("下周 · ",false,false);
    }
    @Test public void todaySurveyImportAndReviewDecision() throws Exception {
        withCoach(true,(db,repo,seed)->{
            String monday=LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY)).toString();
            scenario.onActivity(a->assertTrue(a.findViewById(R.id.today).performClick()));
            waitUntil("今天的周历",a->root(a)==null && a.findViewById(R.id.coach22_input)==null);
            view("AI 排课",false,true);
            view("增肌",true,true);
            view("规律训练",true,true);
            view(AVAILABILITY.prompt,true,false);
            view("确定 · 已选",true,true);
            view("保存时长",true,true);
            view(EQUIPMENT.prompt,true,false);
            view("确定 · 已选",true,true);
            view("全身",true,true);
            view("没有排除项",true,true);
            view("核对条件与排课方式",false,false);
            var clock=Clock.systemDefaultZone();
            var service=new WeekSessions(db,clock,()->-1L);
            var threads=service.list(seed.dataset);
            assertEquals(1,threads.size());
            var session=service.open(seed.dataset,threads.get(0).id());
            assertEquals(monday,session.header().monday);
            assertNull(session.header().question);
            // Substitute an offline structured proposal for inference only. Preserve the real
            // questionnaire identity, preview checks, confirmation, write and navigation.
            var planner=new WeekPlanner(seed,session.survey(),clock);
            var proposed=planner.blank(session.header().answers,session.header().zone);
            proposed.selected.clear();
            for(int day:new int[]{0,2,4,6}){
                var plan=planner.newPlan(day);
                var exercise=planner.entry(day,"push-up",3,8,8,90,null);
                exercise.slotId="push-up";
                exercise.progression="linear";
                plan.entries.add(exercise);
                proposed.plans[day]=plan;
                proposed.selected.add(day);
            }
            planner.validate(proposed);
            scenario.onActivity(a->new ViewModelProvider(week(a)).get(WeekViewModel.class)
                    .save(session,planner,proposed,"本机预览，尚未写入计划"));
            view("一键导入 4 天",false,false);
            assertNull(repo.read().plan(monday));
            view("查看全部",false,true);
            view("确认新增 4 天",true,true);
            view("✓ 已导入",false,false);
            waitUntil("同步已导入训练周",a->state(a).plan(monday)!=null);
            var imported=repo.read();
            assertEquals(seed.plans.size()+4,imported.plans.size());
            assertTrue(service.open(seed.dataset,session.id()).draft().applied);
            view("查看计划",false,true);
            view("下周 · 星期一",false,false);
            view("1 个动作 · 3 个工作组",false,false);
            view("俯卧撑",false,false);
            capture("coach-import-plan");
            scenario.onActivity(a->{
                var host=(NavHostFragment)a.getSupportFragmentManager().findFragmentById(R.id.nav_host);
                com.shilei.gym.ui.LocalPanels.suggestions(host.getChildFragmentManager().getPrimaryNavigationFragment(),monday);
            });
            local("1 · 俯卧撑",true);
            local("应用已选 1 项",false);
            capture("coach-future-selection");
            local("应用已选 1 项",true);
            local("1 · 俯卧撑 · 已采纳",false);
            var saved=repo.read();
            assertEquals(9,(int)saved.plan(monday).entries.get(0).sets.get(0).count);
            assertEquals(8,(int)saved.plan(LocalDate.parse(monday).plusDays(2).toString()).entries.get(0).sets.get(0).count);
            local("×",true);
            waitUntil("关闭决定",a->decision(a)==null);
            scenario.onActivity(a->{
                var host=(NavHostFragment)a.getSupportFragmentManager().findFragmentById(R.id.nav_host);
                com.shilei.gym.ui.LocalPanels.suggestions(host.getChildFragmentManager().getPrimaryNavigationFragment(),monday);
            });
            local(monday+" · 查看当时决定",true);
            local("1 · 俯卧撑 · 已采纳",false);
            capture("coach-future-decision");
            local("查看当前计划",true);
            view("下周 · 星期一",false,false);
            assertEquals(saved.version,repo.read().version);
        });
    }
    @Test public void todayTwoAnswersResumeFromPlanForSameMonday() throws Exception {
        var app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Field field=GymDatabase.class.getDeclaredField("instance");
        field.setAccessible(true);
        Object previous=field.get(null);
        GymDatabase db=Room.inMemoryDatabaseBuilder(app,GymDatabase.class).build();
        field.set(null,db);
        try {
            var repo=new GymRepository(db);
            var s=repo.read();
            var service=new WeekSessions(db,Clock.systemDefaultZone(),()->-1);
            String monday=LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY)).toString();
            scenario=ActivityScenario.launch(MainActivity.class);
            scenario.onActivity(a->a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            waitUntil("今天",a->state(a)!=null && s.dataset.equals(state(a).dataset));
            view("AI 排课",false,true);
            view("增肌",true,true);
            view("规律训练",true,true);
            view(AVAILABILITY.prompt,true,false);
            var before=service.list(s.dataset);
            assertEquals(1,before.size());
            String id=before.get(0).id();
            var original=service.open(s.dataset,id);
            assertEquals(monday,original.header().monday);
            assertEquals("增肌",original.survey().value(GOAL));
            assertEquals("规律训练",original.survey().value(EXPERIENCE));
            assertSame(AVAILABILITY,original.header().question);
            scenario.onActivity(a->assertTrue(panel(a).findViewById(R.id.coach22_close).performClick()));
            waitUntil("收起周问卷",a->panel(a)==null);
            scenario.onActivity(a->assertTrue(a.findViewById(R.id.week).performClick()));
            waitUntil("进入计划页",a->root(a)==null && a.findViewById(R.id.coach22_input)==null);
            nextWeek();
            view("AI 排课",false,true);
            view(AVAILABILITY.prompt,true,false);
            waitUntil("同一对话",a->week(a)!=null && week(a).current()!=null && id.equals(week(a).current().id()));
            scenario.onActivity(a->{
                var restored=week(a).current();
                assertEquals(monday,restored.header().monday);
                assertEquals(original.revision(),restored.revision());
                assertEquals("增肌",restored.survey().value(GOAL));
                assertEquals("规律训练",restored.survey().value(EXPERIENCE));
                assertSame(AVAILABILITY,restored.header().question);
            });
            assertEquals(1,service.list(s.dataset).size());
            assertEquals(original.revision(),service.open(s.dataset,id).revision());
            assertTrue(repo.read().plans.isEmpty());
            scenario.onActivity(a->assertTrue(panel(a).findViewById(R.id.coach22_close).performClick()));
            waitUntil("查看已选答案",a->panel(a)==null);
            view("增肌",false,false);
            view("规律训练",false,false);
            capture("coach-cross");
        } finally {
            if(scenario!=null)scenario.close();
            field.set(null,previous);
            db.close();
        }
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
            scenario.onActivity(a->a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            waitUntil("fixture",a->state(a)!=null && s.dataset.equals(state(a).dataset));
            scenario.onActivity(a->a.findViewById(R.id.coach).performClick());
            view("今天想怎么练",false,false);
            capture("coach-welcome");
            view("帮我安排训练",false,true);
            view("完整周排课",false,true);
            view(GOAL.prompt,true,false);
            view("先选最重要的一项",true,false);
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
            AtomicReference<String> original=new AtomicReference<>();
            scenario.onActivity(a->{
                original.set(week(a).current().id());
                EditText draft=a.findViewById(R.id.coach22_input);
                draft.setText("保留未发消息");
                a.findViewById(R.id.today).performClick();
            });
            waitUntil("left coach",a->root(a)==null);
            scenario.onActivity(a->a.findViewById(R.id.coach).performClick());
            waitUntil("same session",a->week(a)!=null && week(a).current()!=null &&
                    original.get().equals(week(a).current().id()));
            view("提高力量",false,false);
            scenario.onActivity(a->{
                EditText draft=a.findViewById(R.id.coach22_input);
                assertEquals("保留未发消息",draft.getText().toString());
                draft.setText("");
                if(panel(a)!=null)panel(a).dismiss();
            });
            assertTrue(repo.read().plans.isEmpty());
            var candidate=draft(db,s,monday);
            scenario.onActivity(a->Hub.coach(root(a),"week",monday,candidate.id(),null,candidate.draft().id));
            view("一键导入",false,false);
            capture("coach-card");
            view("查看全部",false,true);
            view("确认新增",true,false);
            for(String dayName:List.of("周一","周二","周三","周四","周五","周六","周日"))
                view(dayName,true,false);
            capture("coach-confirm");
            view("周一",true,true);
            view("训练场地",true,false);
            view("编辑周一",true,false);
            view("周一",true,true);
            scenario.onActivity(a->assertNull(match(panel(a).getWindow().getDecorView(),"训练场地")));
            view("更多操作",true,true);
            view("暂不采用",true,false);
            view("返回核对并重做草案",true,false);
            view("更多操作",true,true);
            assertTrue(repo.read().plans.isEmpty());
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
