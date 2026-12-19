package com.shilei.gym.assistant;

import static com.shilei.gym.data.Models.*;
import static org.junit.Assert.*;
import androidx.room.Room;
import com.shilei.gym.coach.Coach;
import com.shilei.gym.agent.DialogueMemory;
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

    private CoachTask ask(long consent, String question, DailyThreads.Card previous) {
        return CoachTask.ask(initial, consent, question, previous, "deepseek-flash");
    }

    private CoachTask reply(DailyThreads.Card previous, String question, String answer) {
        CoachTask task=ask(7,question,previous);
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
        assertTrue(request.dialogueHistory.isEmpty());
        assertTrue(request.exercises.isEmpty());
        assertFalse(request.react || request.allowWeight);
        assertNull(request.plan);
        threads.begin(initial,first,()->true);
        assertNull(new ConversationStore(db).read(initial.dataset,first.id));
        threads.finish(initial,first,()->true);
        var second=reply(first.reply,"现在能做三个","可以尝试上斜俯卧撑。");
        assertNotEquals(first.id,second.id);
        assertEquals(first.id,second.threadId);
        assertEquals(List.of(new Coach.DialogueTurn("俯卧撑怎么练？","目前能做几个？")),
                second.input(initial).dialogueHistory);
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
        assertThrows(IllegalStateException.class,()->ask(8,"继续",card));
        var late=reply(card,"还有其他选择吗","迟到结果");
        threads.begin(initial,late,()->true);
        threads.manage(initial,card,"archive",null);
        assertThrows(IllegalStateException.class,()->threads.finish(initial,late,()->true));
        var archived=threads.read(initial,first.id,7);
        assertThrows(IllegalStateException.class,()->ask(7,"继续",archived));
        threads.manage(initial,archived,"archive",null);
        assertEquals(card.turns(),threads.read(initial,first.id,7).turns());
        WeekSessions.revoke(db,8);
        assertTrue(new ConversationStore(db).read(initial.dataset,first.id).messages.isEmpty());
        assertThrows(IllegalArgumentException.class,()->threads.begin(initial,late,()->true));
    }
    @Test public void tenShortTurnsRetainTheFirstConstraintsAndLateOptions() {
        var threads=new DailyThreads(db);
        DailyThreads.Card card=null;
        String[] questions={"增肌，每周四天","45 分钟","只有哑铃","加强胸部"};
        String answer="答".repeat(399)+"💪\n① 8 次 × 4 组\n② 12 次 × 3 组\n你选择哪个？";
        for (int i=0;i<10;i++) {
            var task=reply(card,i<questions.length?questions[i]:"继续 "+i,i==9?answer:"收到");
            threads.begin(initial,task,()->true);
            threads.finish(initial,task,()->true);
            card=task.reply;
        }
        var next=ask(7,"第二个",card);
        var history=next.input(initial).dialogueHistory;
        assertEquals(10,history.size());
        for (int i=0;i<questions.length;i++) assertEquals(questions[i],history.get(i).question());
        assertEquals(answer,history.get(9).answer());
    }
    @Test public void baselineThreeTurnWindowDropsEarlierQuestionAndTruncatesOptionsSafely() {
        List<DailyThreads.Turn> turns=new ArrayList<>();
        turns.add(new DailyThreads.Turn("最早","不再发送"));
        for(int i=0;i<3;i++) turns.add(new DailyThreads.Turn("问".repeat(160),"答".repeat(399)+"💪"));
        List<Coach.DialogueTurn> excerpt=new ArrayList<>();
        for (var turn:turns.subList(turns.size()-3,turns.size())) {
            String raw=turn.answer();
            int end=Character.isHighSurrogate(raw.charAt(399))?399:400;
            excerpt.add(new Coach.DialogueTurn(turn.question(),raw.substring(0,end)+"…"));
        }
        assertEquals(3,excerpt.size());
        for (Coach.DialogueTurn turn : excerpt) {
            assertEquals("问".repeat(160),turn.question());
            assertEquals("答".repeat(399)+"…",turn.answer());
        }
        assertEquals("答".repeat(399)+"💪",turns.get(3).answer());
    }
    @Test public void segmentedChatAdvancesOnlyWithSuccessfulRepliesAndPreservesEveryBoundary() {
        var threads=new DailyThreads(db);
        DailyThreads.Card card=null;
        int compressions=0,covered=0;
        String[] constraints={"增肌，每周四天","45 分钟","只有哑铃","加强胸部"};
        String answer="训练".repeat(425)+"\nA. 10 次 × 4 组\nB. 30 秒 × 3 组 💪\n选哪个？";
        for (int i=0;i<16;i++) {
            var task=reply(card,i<constraints.length ? constraints[i] : "继续 "+i,answer);
            var input=task.input(initial);
            assertEquals(i+1,task.dialogueRound);
            assertEquals(i,task.covered()+input.dialogueHistory.size());
            assertEquals(task.dialogueAfter,Coach.estimateDialogue("deepseek-flash",task.goal,
                    input.dialogueSummary,input.dialogueHistory));
            assertTrue(task.dialogueAfter<=6000);
            if (i>0) assertEquals(answer,input.dialogueHistory.get(input.dialogueHistory.size()-1).answer());
            if (i>=4) for(String constraint:constraints)
                for(String clause:constraint.split("，")) assertTrue(task.dialoguePreview().contains(clause));
            if (task.dialogueCompressed) {
                assertTrue(task.dialogueBefore>=4800);
                assertTrue(task.dialogueAfter<=3600);
                assertTrue(task.covered()>covered);
                compressions++;
                var current=card;
                threads.begin(initial,task,()->true);
                assertThrows(IllegalArgumentException.class,()->threads.finish(initial,task,()->false));
                assertEquals(covered,threads.read(initial,current.id(),7).header().covered);
            }
            threads.begin(initial,task,()->true);
            threads.finish(initial,task,()->true);
            covered=task.covered();
            card=new DailyThreads(db).read(initial,task.threadId,7);
            assertEquals(covered,card.header().covered);
            assertEquals(i+1,card.turns().size());
            assertEquals(answer,card.turns().get(i).answer());
        }
        assertTrue(compressions>=2);
        assertEquals(initial.version,repo.read().version);
    }

    @Test public void correctedAndExpiredConditionsAreRebuiltWithoutReusingOldDeadlines() {
        var monday=java.time.LocalDate.parse("2026-12-07");
        String zone="Asia/Shanghai";
        List<DialogueMemory.Turn> turns=List.of(
                new DialogueMemory.Turn("增肌，每周四天","回答甲",monday.toString(),zone),
                new DialogueMemory.Turn("这周三天","回答乙",monday.toString(),zone),
                new DialogueMemory.Turn("今天只有 30 分钟","回答丙",monday.toString(),zone),
                new DialogueMemory.Turn("45 分钟","回答丁",monday.minusDays(1).toString(),zone),
                new DialogueMemory.Turn("以后每次 50 分钟","不应成为约束",monday.toString(),zone),
                new DialogueMemory.Turn("继续","只有教练建议 60 分钟",monday.toString(),zone));
        DialogueMemory.Estimate count=(summary,recent)->100;
        var now=DialogueMemory.select(turns,5,"继续",monday,zone,count);
        assertTrue(now.summary().contains("增肌"));
        assertTrue(now.summary().contains("这周三天"));
        assertFalse(now.summary().contains("每周四天"));
        assertTrue(now.summary().contains("30 分钟"));
        assertFalse(now.summary().contains("45 分钟"));
        assertFalse(now.summary().contains("50 分钟"));
        assertFalse(now.summary().contains("60 分钟"));
        var tomorrow=DialogueMemory.select(turns,5,"继续",monday.plusDays(1),zone,count);
        assertTrue(tomorrow.summary().contains("这周三天"));
        assertFalse(tomorrow.summary().contains("30 分钟"));
        assertTrue(tomorrow.summary().contains("45 分钟"));
        var next=DialogueMemory.select(turns,5,"继续",monday.plusWeeks(1),zone,count);
        assertTrue(next.summary().contains("每周四天"));
        assertFalse(next.summary().contains("这周三天"));
        var moved=DialogueMemory.select(turns,5,"继续",monday,"Europe/Paris",count);
        assertFalse(moved.summary().contains("30 分钟"));
        assertFalse(moved.summary().contains("这周三天"));
        var corrected=DialogueMemory.select(turns,5,"改成 20 分钟",monday.plusWeeks(1),zone,count);
        assertFalse(corrected.summary().contains("45 分钟"));
    }

    @Test public void oldRowsFallbackAndOversizedQuestionsDoNotRewriteHistory() {
        var first=reply(null,"增肌","旧回答");
        var threads=new DailyThreads(db);
        threads.begin(initial,first,()->true);
        threads.finish(initial,first,()->true);
        var store=new ConversationStore(db);
        store.edit(initial.dataset,first.id,first.reply.revision(),c->{
            var json=com.google.gson.JsonParser.parseString(c.thread.payload).getAsJsonObject();
            json.remove("memoryFormat");
            json.remove("covered");
            c.thread.payload=json.toString();
            c.messages.get(0).payload="{\"question\":\"增肌\",\"answer\":\"旧回答\"}";
        });
        var previous=threads.read(initial,first.id,7);
        var longText="练".repeat(998)+"💪";
        var task=ask(7,longText,previous);
        assertEquals(longText,task.input(initial).instruction);
        assertTrue(task.dialoguePreview().contains("旧回答"));
        assertThrows(IllegalArgumentException.class,()->ask(7,longText+"多",previous));
        task.goal="确认后被替换的问题";
        assertThrows(IllegalArgumentException.class,()->threads.begin(initial,task,()->true));
        var oversized=reply(previous,"继续","很".repeat(6100));
        threads.begin(initial,oversized,()->true);
        threads.finish(initial,oversized,()->true);
        assertThrows(IllegalArgumentException.class,()->ask(7,"第二个",oversized.reply));
        assertEquals(2,threads.read(initial,first.id,7).turns().size());
    }
    @Test public void earlierPendingCandidatesAndTheirOriginalOrderSurviveACompression() {
        var day=java.time.LocalDate.of(2026,12,10);
        var zone="Asia/Shanghai";
        String options="说明".repeat(300)+"\n① 8 次 × 4 组\n② 10 次 × 3 组 💪\n想选哪个？";
        var turns=List.of(
                new DialogueMemory.Turn("增肌，每周四天","了解",day.toString(),zone),
                new DialogueMemory.Turn("列出选择",options,day.toString(),zone),
                new DialogueMemory.Turn("两者有什么区别？","动作数量相同，目标不同。",day.toString(),zone));
        var window=DialogueMemory.select(turns,0,"第二个",day,zone,(summary,recent)->recent.size()*1700);
        assertTrue(window.compressed());
        assertEquals(1,window.covered());
        assertEquals(options,window.recent().get(0).answer());
        assertTrue(window.summary().contains("增肌"));
        assertTrue(window.summary().contains("每周四天"));
        assertThrows(IllegalArgumentException.class,()->DialogueMemory.select(turns,0,"第二个",day,zone,
                (summary,recent)->recent.size()*3100));
    }

    @Test public void discomfortAndSessionDurationSurviveIndependentCorrectionsInBothRounds() {
        var date=java.time.LocalDate.of(2026,12,7);
        String zone="Asia/Shanghai";
        for (String[] pair:new String[][]{{"肩膀疼","想练胸"},{"每次只有30分钟","组间休息2分钟"}}) {
            var first=new DialogueMemory.Turn(pair[0],"了解",date.toString(),zone);
            var second=new DialogueMemory.Turn(pair[1],"继续",date.toString(),zone);
            var onFollowUp=DialogueMemory.select(List.of(first),0,pair[1],date,zone,(s,r)->100);
            assertEquals(List.of(first),onFollowUp.recent());
            var after=DialogueMemory.select(List.of(first,second),2,"那怎么安排？",date,zone,(s,r)->100);
            assertTrue(after.summary().contains(pair[0]));
            assertTrue(after.summary().contains(pair[1]));
        }
    }
    @Test public void tomorrowAndNextWeekHaveFixedTargetsOnImmediateAndLaterFollowUps() {
        var monday=java.time.LocalDate.of(2026,12,7);
        String zone="Asia/Shanghai";
        for (var phrase:List.of("明天只能徒手","下周只有哑铃")) {
            boolean next=phrase.startsWith("下周");
            var target=monday.plusDays(next?7:1);
            var end=target.plusDays(next?6:0);
            var first=new DialogueMemory.Turn(phrase,"收到",monday.toString(),zone);
            var second=new DialogueMemory.Turn("需要调整吗？","可以讨论",monday.toString(),zone);
            var immediate=DialogueMemory.select(List.of(first),0,second.question(),monday,zone,(s,r)->100);
            assertTrue(immediate.summary().contains(target.toString()));
            assertTrue(immediate.summary().contains(phrase.substring(2)));
            if(next) assertTrue(immediate.summary().contains(end.toString()));
            for (var date:List.of(monday,target,end)) {
                var later=DialogueMemory.select(List.of(first,second),immediate.covered(),"怎么练？",date,zone,(s,r)->100);
                assertEquals(immediate.summary(),later.summary());
                assertEquals(List.of(second),later.recent());
            }
            var expired=DialogueMemory.select(List.of(first,second),immediate.covered(),"怎么练？",
                    end.plusDays(1),zone,(s,r)->100);
            assertTrue(expired.summary().isEmpty());
            assertEquals(List.of(second),expired.recent());
        }
    }
    @Test public void correctingDurationKeepsUnansweredOptionsAcrossTheNewBoundary() {
        var day=java.time.LocalDate.of(2026,12,7);
        String zone="Asia/Shanghai";
        String options="① 8 次 × 4 组\n② 10 次 × 3 组 💪\n选哪个？";
        var first=new DialogueMemory.Turn("每次30分钟","原本30分钟\n"+options,day.toString(),zone);
        var second=new DialogueMemory.Turn("改成45分钟","可以",day.toString(),zone);
        var correction=DialogueMemory.select(List.of(first),0,second.question(),day,zone,(s,r)->100);
        assertTrue(correction.summary().contains(options));
        assertFalse(correction.summary().contains("30分钟"));
        var followUp=DialogueMemory.select(List.of(first,second),correction.covered(),"第二个",day,zone,(s,r)->100);
        assertEquals(correction.summary(),followUp.summary());
        assertEquals(List.of(second),followUp.recent());
        var decision=new DialogueMemory.Turn("第二个","已选择",day.toString(),zone);
        var resolved=DialogueMemory.select(List.of(first,second,decision),2,"然后呢？",day,zone,(s,r)->100);
        assertFalse(resolved.summary().contains(options));
        assertTrue(resolved.summary().contains("45分钟"));
    }

    @Test public void correctionInheritsTheOriginalFieldDeadlineEvenWhenRebuiltAfterExpiry() {
        var day=java.time.LocalDate.of(2026,12,7);
        String zone="Asia/Shanghai";
        DialogueMemory.Estimate count=(s,r)->100;
        var first=new DialogueMemory.Turn("今天只有45分钟","了解",day.toString(),zone);
        var correction=new DialogueMemory.Turn("改成20分钟","更新本次限制",day.toString(),zone);
        var now=DialogueMemory.select(List.of(first),0,correction.question(),day,zone,count);
        assertTrue(now.summary().contains(day.toString()));
        assertFalse(now.summary().contains("45分钟"));
        var turns=List.of(first,correction);
        var next=DialogueMemory.select(turns,now.covered(),"继续",day,zone,count);
        assertTrue(next.summary().contains("20分钟"));
        assertFalse(next.summary().contains("45分钟"));
        assertTrue(next.recent().isEmpty());
        for (int boundary:new int[]{0,now.covered(),next.covered()}) {
            var expired=DialogueMemory.select(turns,boundary,"继续",day.plusDays(1),zone,count);
            assertTrue(expired.summary().isEmpty());
            assertTrue(expired.recent().isEmpty());
        }
        var defaults=new DialogueMemory.Turn("每次60分钟","平时",day.toString(),zone);
        var rest=new DialogueMemory.Turn("组间休息2分钟","了解",day.toString(),zone);
        var chain=List.of(defaults,first,rest,correction);
        var today=DialogueMemory.select(chain,0,"继续",day,zone,count);
        assertTrue(today.summary().contains("20分钟"));
        assertTrue(today.summary().contains("组间休息2分钟"));
        var tomorrow=DialogueMemory.select(chain,today.covered(),"继续",day.plusDays(1),zone,count);
        assertTrue(tomorrow.summary().contains("60分钟"));
        assertTrue(tomorrow.summary().contains("组间休息2分钟"));
        assertFalse(tomorrow.summary().contains("20分钟"));
        assertFalse(tomorrow.summary().contains("45分钟"));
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
