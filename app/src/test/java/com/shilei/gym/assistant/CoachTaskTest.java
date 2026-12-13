package com.shilei.gym.assistant;

import static com.shilei.gym.data.Models.*;
import static org.junit.Assert.*;
import androidx.room.Room;
import com.shilei.gym.coach.Coach;
import com.shilei.gym.data.*;
import com.shilei.gym.training.Training;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class CoachTaskTest {
    GymDatabase db;
    GymRepository repo;
    State initial;

    @Before public void setup() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GymDatabase.class)
                .allowMainThreadQueries().build();
        repo = new GymRepository(db);
        initial = repo.read();
    }
    @After public void close() { db.close(); }

    private CoachTask reply(DailyThreads.Card previous, String question, String answer) {
        CoachTask task=CoachTask.ask(initial,7,question,previous);
        task.result=new Coach.Result();
        task.result.kind="chat";
        task.result.text=answer;
        return task;
    }
    @Test public void followUpsKeepOnlyAuthorizedContextWithoutNeedingWorkoutHistory() {
        var threads=new DailyThreads(db);
        var first=reply(null,"俯卧撑怎么练？","目前能做几个？");
        var request=first.input(initial);
        assertEquals(Boolean.TRUE,request.dialogue);
        assertTrue(request.review);
        assertTrue(request.context.isEmpty());
        assertTrue(request.exercises.isEmpty());
        assertFalse(request.react || request.allowWeight);
        assertNull(request.plan);
        threads.begin(initial,first,()->true);
        assertNull(new ConversationStore(db).read(initial.dataset,first.id));
        threads.finish(initial,first,()->true);
        var second=reply(first.reply,"现在能做三个","可以尝试上斜俯卧撑。");
        assertNotEquals(first.id,second.id);
        assertEquals(first.id,second.threadId);
        assertEquals("用户：俯卧撑怎么练？\n教练：目前能做几个？\n",second.input(initial).context);
        assertEquals("现在能做三个",second.input(initial).instruction);
        threads.begin(initial,second,()->true);
        assertThrows(IllegalArgumentException.class,()->threads.finish(initial,second,()->false));
        assertEquals(1,threads.read(initial,first.id,7).turns().size());
        threads.finish(initial,second,()->true);
        assertThrows(IllegalStateException.class,()->threads.finish(initial,second,()->true));
        var card=threads.read(initial,first.id,7);
        assertEquals(2,card.turns().size());
        assertEquals(second.goal,card.turns().get(1).question());
        assertEquals(second.result.text,card.turns().get(1).answer());
        assertEquals(initial.version,repo.read().version);
        assertTrue(repo.read().plans.isEmpty());
        assertEquals(1,new ConversationStore(db).list(initial.dataset).size());
        assertTrue(threads.read(initial,first.id,8).turns().isEmpty());
        assertThrows(IllegalStateException.class,()->CoachTask.ask(initial,8,"继续",card));
        var late=reply(card,"还有其他选择吗","迟到结果");
        threads.begin(initial,late,()->true);
        threads.manage(initial,card,"archive",null);
        assertThrows(IllegalStateException.class,()->threads.finish(initial,late,()->true));
        var archived=threads.read(initial,first.id,7);
        assertThrows(IllegalStateException.class,()->CoachTask.ask(initial,7,"继续",archived));
        threads.manage(initial,archived,"archive",null);
        assertEquals(card.turns(),threads.read(initial,first.id,7).turns());
        WeekSessions.revoke(db,8);
        assertTrue(new ConversationStore(db).read(initial.dataset,first.id).messages.isEmpty());
        assertThrows(IllegalArgumentException.class,()->threads.begin(initial,late,()->true));
    }
    @Test public void dialogueExcerptIsBoundedAndOnlyContainsTheLastThreeTurns() {
        List<DailyThreads.Turn> turns=new ArrayList<>();
        turns.add(new DailyThreads.Turn("最早","不再发送"));
        for(int i=0;i<3;i++) turns.add(new DailyThreads.Turn("问".repeat(160),"答".repeat(399)+"💪"));
        String excerpt=DailyThreads.context(turns);
        assertFalse(excerpt.contains("最早"));
        assertFalse(excerpt.contains("不再发送"));
        assertTrue(excerpt.length()<=1800);
        assertFalse(excerpt.contains("\uD83D"));
        assertEquals(3,excerpt.chars().filter(c->c=='…').count());
    }
    @Test public void shortcutLabelsAndTypedQuestionsReachTheSameTask() {
        for(var prompt:CoachFragment.Prompt.values()) {
            assertEquals(prompt.mode,CoachFragment.intent(prompt.title));
            assertEquals(prompt.mode,CoachFragment.intent(prompt.shortText));
        }
        assertNull(CoachFragment.intent("上次练得如何才能避免肩膀不舒服？"));
    }

    @Test public void naturalQuestionsAreNotCapturedByShortcutKeywords() {
        assertNull(CoachFragment.intent("卧推时如何保持稳定？给点动作建议"));
        assertNull(CoachFragment.intent("训练后想写复盘笔记，要记哪几件事？"));
        assertNull(CoachFragment.intent("一周做多少次比较好？"));
        assertNull(CoachFragment.intent("每组休息 2 分钟够吗？"));
        assertNull(CoachFragment.intent("上次训练后酸痛，怎么改进？"));
        assertNull(CoachFragment.intent("30 分钟",true));
        assertEquals("duration",CoachFragment.intent("我今天只有 30 分钟"));
        assertEquals("week",CoachFragment.intent("帮我安排下周的训练计划"));
        for (String command:List.of("安排这周训练","帮我安排本周训练")) {
            assertEquals("week",CoachFragment.intent(command));
            assertTrue(CoachFragment.currentWeek(command));
        }
        assertFalse(CoachFragment.currentWeek("安排下周训练"));
        assertEquals("review",CoachFragment.intent("复盘上次训练"));
        assertEquals("four",CoachFragment.intent("看看最近四周"));
        assertEquals("duration",CoachFragment.intent("今天只有 30 分钟"));
        assertEquals("today",CoachFragment.intent("今天怎么练？"));
        assertEquals("suggestions",CoachFragment.intent("本地进阶建议"));
        assertEquals("import",CoachFragment.intent("一键导入"));
        assertEquals("杠铃卧推",CoachFragment.localExample("卧推时如何保持稳定？").name);
        assertEquals("哑铃卧推",CoachFragment.localExample("哑铃卧推怎么做？").name);
        assertNull(CoachFragment.localExample("卧推后疼怎么办？"));
    }

    private CoachTask proposal() {
        CoachTask task = CoachTask.create(initial, 7, "今天练胸", false, false, false,
                20, Collections.emptyList());
        Coach.Result result = new Coach.Result();
        result.kind = "draft";
        Plan p = Training.editPlan(initial, task.day);
        p.entries.add(Training.entry(initial, "bench-press", 3, null, 10, 60));
        result.plan = p;
        result.seconds = task.validate(initial, p);
        task.result = result;
        repo.checkpoint(initial, task.record(), () -> true);
        return task;
    }
    private State confirm(CoachTask task) {
        return repo.confirm(initial, CoachTask.RECEIPT, task.id, s -> task.apply(s, 7));
    }

    @Test public void cancellationAndTeardownKeepTheLastDailyPreview() throws Exception {
        Class<?> dbType=GymDatabase.class;
        var field=dbType.getDeclaredField("instance");
        field.setAccessible(true);
        Object previous=field.get(null);
        field.set(null,db);
        try {
            for(boolean cancel:new boolean[]{false,true}) {
                CoachTask task=proposal();
                var vm=new CoachViewModel(RuntimeEnvironment.getApplication());
                org.robolectric.util.ReflectionHelpers.setField(vm,"seen",initial);
                org.robolectric.util.ReflectionHelpers.setField(vm,"taskId",task.id);
                java.util.concurrent.ExecutorService worker=org.robolectric.util.ReflectionHelpers.getField(vm,"io");
                var gate=new java.util.concurrent.CountDownLatch(1);
                worker.submit(()->{gate.await();return null;});
                try {
                    vm.revise(task.withTargets(initial,task.result.plan.entries.get(0).id,4,null,8,90));
                    assertTrue(vm.revising());
                    if(cancel)vm.cancel();
                } finally {
                    vm.onCleared();
                    gate.countDown();
                }
                assertTrue(worker.awaitTermination(5,java.util.concurrent.TimeUnit.SECONDS));
                assertEquals(1,CoachTask.pending(repo.read(),7,task.id).preview);
            }
        } finally {field.set(null,previous);}
    }

    @Test public void dailyTargetsStayLocalUntilRecheckedAndConfirmed() {
        CoachTask task=proposal();
        Entry entry=task.result.plan.entries.get(0);
        String original=CoachTask.JSON.toJson(task);
        CoachTask revised=task.withTargets(initial,entry.id,4,null,8,90);
        assertEquals(original,CoachTask.JSON.toJson(task));
        assertEquals(task.result.plan.source,revised.result.plan.source);
        assertTrue(repo.read().plans.isEmpty());
        assertThrows(IllegalArgumentException.class,()->task.withTargets(initial,entry.id,20,null,10,3600));
        assertThrows(IllegalStateException.class,()->confirm(revised));
        revised.preview++;
        repo.checkpoint(initial,revised.record(),()->true);
        assertThrows(IllegalStateException.class,()->confirm(task));
        State saved=confirm(revised);
        Entry edited=saved.plan(task.day).entries.get(0);
        assertEquals(entry.id,edited.id);
        assertEquals(4,edited.sets.stream().filter(r->!r.warmup && r.count==8 && r.restSeconds==90).count());
    }

    @Test public void idempotentPlanNeverCommitsPreferenceOrReplaysAfterDeletion() {
        CoachTask task = proposal();
        Preference p = new Preference();
        p.key = "minutes"; p.value = "30"; p.scope = "all"; p.fromDay = task.day; p.source = "coach";
        task.result.candidates.add(p);
        repo.checkpoint(initial, task.record(), () -> true);
        State saved = confirm(task);
        assertTrue(saved.preferences.isEmpty());
        assertNotNull(saved.local("preferenceCandidate", p.id));
        assertNull(saved.local("coachTask", task.id));
        assertEquals(1, confirm(task).plans.size());
        repo.write(saved, s -> Training.deletePlan(s, task.day));
        assertTrue(confirm(task).plans.isEmpty());
    }

    @Test public void staleAuthorizationPreviewOrNewManualPlanCannotBeOverwritten() {
        CoachTask task = proposal();
        assertThrows(IllegalStateException.class, () -> repo.write(initial, s -> task.apply(s, 8)));
        task.preview++;
        assertThrows(IllegalStateException.class, () -> confirm(task));
        task.preview--;
        repo.write(initial, s -> {
            Plan manual = Training.editPlan(s, task.day);
            manual.entries.add(Training.entry(s, "leg-press", 2, 50000, 10, 90));
            Training.applyPlan(s, manual);
        });
        assertThrows(IllegalStateException.class, () -> confirm(task));
        assertEquals("leg-press", repo.read().plan(task.day).entries.get(0).exerciseId);
        assertNull(CoachTask.pending(repo.read(), 7));
    }

    @Test public void checkpointCannotResurrectAfterRestoreOrCancellation() {
        CoachTask task = proposal();
        repo.clearCheckpoint(initial, "older-task");
        assertNotNull(CoachTask.pending(repo.read(), 7));
        assertThrows(IllegalStateException.class, () -> repo.checkpoint(initial, task.record(), () -> false));
        assertThrows(IllegalStateException.class, () -> repo.replace(initial, com.shilei.gym.ValidArchive.empty()));
        repo.replace(repo.read(), com.shilei.gym.ValidArchive.empty());
        assertThrows(IllegalStateException.class, () -> repo.checkpoint(initial, task.record(), () -> true));
        assertThrows(IllegalStateException.class, () -> confirm(task));
        assertTrue(repo.read().plans.isEmpty());
    }
    @Test public void restExceptionAndPrivatePlanBlockSingleDayReplacement() {
        String today = java.time.LocalDate.now().toString();
        com.shilei.gym.training.Planning.rest(initial, today);
        assertThrows(IllegalStateException.class, this::proposal);
        initial.restDays.clear();
        Exercise custom = Training.exercises(initial).get(0);
        custom.id = com.shilei.gym.data.Models.id();
        Training.saveExercise(initial, custom);
        Plan privatePlan = Training.editPlan(initial, today);
        privatePlan.entries.add(Training.entry(initial, custom.id, 1, null, 10, 60));
        Training.applyPlan(initial, privatePlan);
        assertThrows(IllegalStateException.class, this::proposal);
        assertEquals(custom.id, initial.plan(today).entries.get(0).exerciseId);
    }

    @Test public void restAndFuturePreferenceDoNotBecomeTodaysDurationCap() {
        CoachTask t = CoachTask.create(initial, 1, "组间休息 2 分钟，今天有 45 分钟，以后工作日半小时",
                false, false, false, 0, Collections.emptyList());
        assertEquals(45, t.minutes);
    }

    @Test public void dailyTerminalMessagesDoNotInvalidateTheirOwnEvidenceOrResubmitAfterReceipt() {
        var threads = new DailyThreads(db);
        var task = proposal();
        task.result.text = "已核对目标";
        threads.begin(initial,task,()->true);
        var preview=repo.read();
        assertEquals("未完成",threads.read(preview,task.id,7).header().status);
        threads.finish(initial,task,()->true);
        assertEquals(initial.version,repo.read().version);
        assertTrue(preview.protection < repo.read().protection);
        assertThrows(IllegalStateException.class,()->repo.replace(preview,com.shilei.gym.ValidArchive.empty()));
        assertTrue(new WeekSessions(db,java.time.Clock.systemUTC(),()->7).list(initial.dataset).isEmpty());
        State applied = confirm(task);
        var card = new DailyThreads(db).read(applied,task.id,7);
        assertEquals("已导入",card.header().status);
        assertEquals("已核对目标",card.body());
        assertEquals(applied.version,confirm(task).version);
        threads.manage(applied,card,"archive",null);
        var archived=threads.read(applied,task.id,7);
        assertTrue(archived.header().archived);
        assertThrows(IllegalArgumentException.class,()->threads.manage(applied,archived,"rename","错误"));
        WeekSessions.revoke(db,8);
        var removed=threads.read(applied,task.id,8);
        assertTrue(removed.body().isEmpty());
        assertEquals("已导入",removed.header().status);
        threads.manage(applied,removed,"delete",null);
        assertEquals(1,repo.read().plans.size());
        assertThrows(IllegalArgumentException.class,()->threads.finish(initial,task,()->true));
    }
    @Test public void cancelledAndDeletedDailyMessagesCannotRevive() {
        var threads=new DailyThreads(db);
        var task=proposal();
        assertThrows(IllegalArgumentException.class,()->threads.begin(initial,task,()->false));
        threads.begin(initial,task,()->true);
        assertThrows(IllegalArgumentException.class,()->threads.finish(initial,task,()->false));
        var card=threads.read(initial,task.id,7);
        assertTrue(card.body().isEmpty());
        threads.manage(initial,card,"delete",null);
        assertNull(CoachTask.pending(repo.read(),7));
        assertThrows(IllegalArgumentException.class,()->threads.finish(initial,task,()->true));
        assertThrows(IllegalStateException.class,()->confirm(task));
    }
    @Test public void selectedReviewUsesOnlyItsOwnWorkoutAndExpiresOnCorrection() {
        String day=java.time.LocalDate.now().toString();
        for(int i=1;i<=2;i++) {
            Session w=new Session();
            w.phase=Phase.COMPLETED;
            w.day=day;
            w.endedAt=System.currentTimeMillis()-10000L+i*1000;
            Entry e=Training.entry(initial,"bench-press",1,60000,8,60);
            SetRow row=e.sets.get(0);
            row.status=Status.DONE;
            row.actualCount=8;
            row.actualGrams=i*30000;
            w.entries.add(e);
            initial.sessions.add(w);
        }
        State s=repo.write(repo.read(),x->x.sessions.addAll(initial.sessions));
        CoachTask task=CoachTask.create(s,7,"复盘",true,false,false,0,Collections.emptyList());
        task.workoutId=s.sessions.get(0).id;
        String selected=task.input(s).context;
        assertTrue(selected.contains("30000"));
        assertFalse(selected.contains("60000"));
        var threads=new DailyThreads(db);
        threads.begin(s,task,()->true);
        task.result=new Coach.Result();
        task.result.text="复盘正文";
        threads.finish(s,task,()->true);
        State changed=repo.write(s,x->Training.deleteHistory(x,task.workoutId));
        assertThrows(IllegalStateException.class,()->task.input(changed));
        var stale=threads.read(changed,task.id,7);
        assertEquals("相关记录已变更",stale.header().status);
        assertEquals("",stale.body());
    }

    @Test public void fourWeekAnswerKeepsOriginalWindowWhenTimeOrSourceChanges() {
        var threads=new DailyThreads(db);
        CoachTask task=CoachTask.create(initial,7,"复盘四周",true,false,false,0,Collections.emptyList());
        task.fourWeeks=true;
        threads.begin(initial,task,()->true);
        task.result=new Coach.Result();
        task.result.text="当时的复盘正文";
        threads.finish(initial,task,()->true);
        var h=threads.read(initial,task.id,7).header();
        var end=java.time.LocalDate.parse(h.day);
        var same=CoachFragment.period(h.day,true,h.sourceVersion,initial,end);
        assertEquals("原复盘时段 · "+end.minusDays(27)+" 至 "+end,same.label());
        assertTrue(same.current());
        var tomorrow=CoachFragment.period(h.day,true,h.sourceVersion,initial,end.plusDays(1));
        assertFalse(tomorrow.current());
        assertEquals(same.label(),tomorrow.label());
        var changed=repo.write(initial,s->{
            var plan=Training.editPlan(s,task.day);
            plan.entries.add(Training.entry(s,"push-up",3,null,8,60));
            Training.applyPlan(s,plan);
        });
        var reread=threads.read(changed,task.id,7);
        assertEquals("当时的复盘正文",reread.body());
        assertFalse(CoachFragment.period(h.day,true,reread.header().sourceVersion,changed,end).current());
        assertFalse(CoachFragment.period(null,true,h.sourceVersion,initial,end).current());
    }

    @Test public void weightIsOptInAndExclusionsAndTimeLimitsAreEnforced() {
        Measurement measure = new Measurement();
        measure.metric = "体重"; measure.value = 71357; measure.day = "2026-05-02";
        initial.measurements.add(measure);
        CoachTask t = CoachTask.create(initial, 1, "今天只有 1 分钟", false, true, false, 20,
                Collections.singletonList("leg-press"));
        Coach.Input in = t.input(initial);
        assertFalse(in.context.contains("71357"));
        assertFalse(in.allowWeight);
        assertTrue(in.exercises.stream().noneMatch(e -> e.id.equals("leg-press")));
        Plan p = Training.editPlan(initial, t.day);
        p.entries.add(Training.entry(initial, "bench-press", 3, null, 10, 60));
        assertThrows(IllegalArgumentException.class, () -> t.validate(initial, p));
        p.entries.clear();
        p.entries.add(Training.entry(initial, "leg-press", 1, null, 5, 0));
        assertThrows(IllegalArgumentException.class, () -> t.validate(initial, p));
        assertThrows(IllegalStateException.class, () -> CoachTask.create(initial, 1, "复盘", true,
                false, false, 0, Collections.emptyList()).input(initial));
    }
}
