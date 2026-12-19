package com.shilei.gym.assistant;

import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.agent.AssistCoordinator;
import com.shilei.gym.agent.AssistDecision;
import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.coach.AssistProtocol;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.RunMetrics;
import com.shilei.gym.data.State;
import com.shilei.gym.training.CoachFollow;
import com.shilei.gym.training.PlanFill;
import com.shilei.gym.training.Training;
import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.Assert.*;

/** Replay complete structured responses through the production decoder, coordinator and editor. */
public class AssistIntegrationTest {
    private static final Clock MONDAY = Clock.fixed(Instant.parse("2026-12-14T08:00:00Z"), ZoneOffset.UTC);
    private static final String WED = "2026-12-16";
    private static final String NEXT = "2026-12-23";
    private static final String MARKER = "SYNTHETIC_TRAINING_ONLY_912";
    private final State state = new State();
    private final AssistSession session = new AssistSession(AssistSession.Scope.of(state, 7, MONDAY), WED);
    private final List<AgentRunner.Request> requests = new ArrayList<>();
    private final List<AgentRunner.Event> events = new ArrayList<>();
    private final List<AgentRunner.Checkpoint> checkpoints = new ArrayList<>();
    private boolean valid = true;

    private Plan plan(String day, boolean repeated) {
        Plan plan = Training.editPlan(state, day);
        plan.entries.add(Training.entry(state, "bench-press", 3, 60000, 10, 150));
        plan.entries.add(Training.entry(state, repeated ? "bench-press" : "cable-row", 3, 40000, 10, 150));
        plan.entries.add(Training.entry(state, "lateral-raise", 3, 5000, 10, 150));
        plan.entries.add(Training.entry(state, "dumbbell-curl", 3, 8000, 10, 150));
        for (Entry e : plan.entries) e.warmupEnabled = false;
        return Training.applyPlan(state, plan);
    }

    private AssistProtocol turn(String text, boolean multi) {
        return new AssistProtocol(state, WED, session.plan(state), session.focus, List.of(),
                text, session.context(state), multi, MONDAY);
    }

    private static AgentRunner.Reply reply(String text) {
        return new AgentRunner.Reply(text.replace('\'', '"'), List.of(), null);
    }

    private AssistCoordinator runner(AssistProtocol protocol, boolean multi, AgentRunner.Reply... script) {
        return runner(session,MONDAY,protocol,multi,script);
    }
    private AssistCoordinator runner(AssistSession task, Clock clock, AssistProtocol protocol,
                                     boolean multi, AgentRunner.Reply... script) {
        Deque<AgentRunner.Reply> queue = new ArrayDeque<>(Arrays.asList(script));
        AgentRunner.Model fake = new AgentRunner.Model() {
            @Override public void cancel() {}
            @Override public int estimate(AgentRunner.Request r) { return 1700; }
            @Override public AgentRunner.Reply complete(AgentRunner.Request r, Runnable guard, Consumer<String> delta) {
                guard.run();
                requests.add(r);
                return queue.removeFirst();
            }
        };
        AgentRunner.Clock timer = new AgentRunner.Clock() {
            @Override public long now() { return clock.millis(); }
            @Override public void pause(int ms) { fail("Unexpected retry"); }
        };
        return new AssistCoordinator(com.shilei.gym.data.Models.id(), task.scope+"|"+task.day+"|"+task.revision+"|"+multi, multi, fake,
                protocol, timer, cp -> { if (cp != null) checkpoints.add(cp); }, () -> valid, events::add, null);
    }

    private void single(String text, String json) {
        AssistProtocol protocol = turn(text, false);
        int before = requests.size();
        AssistDecision decision = runner(protocol, false, reply(json)).run(protocol);
        session.accept(state, decision, protocol, text, false, MONDAY);
        assertEquals(before + 1, requests.size());
        assertFalse(requests.get(before).tools());
    }

    @Test public void sameNameClarificationInterruptionSelectionAndLocalEditor() {
        Plan original = plan(WED, true);
        single("卧推改四组", "{'kind':'QUESTION','text':'两项卧推，改哪一项？'}");
        String pending = session.context();
        assertTrue(pending.contains("卧推改四组"));
        assertTrue(pending.contains("两项卧推，改哪一项？"));
        single("135 磅换算", "{'kind':'CONVERT','value':'135','unit':'lb'}");
        assertEquals("135 lb ≈ 61.235 kg", session.turns().get(1).reply());
        assertEquals(pending, session.context());
        assertFalse(turn("第二个", false).preview().contains("61.235"));
        single("选第二个", "{'kind':'SELECT','ref':'e2'}");
        assertEquals(original.entries.get(1).id, session.focus);
        single("第一个别动，第二个改四组", "{'kind':'EDIT','edits':[{'ref':'e2','sets':4}]}");
        assertEquals(3, PlanFill.groupCount(session.plan(state).entries.get(0)));
        assertEquals(4, PlanFill.groupCount(session.plan(state).entries.get(1)));
        assertEquals(3, PlanFill.groupCount(state.plan(WED).entries.get(1)));
        single("不要再加组了", "{'kind':'ANSWER','text':'保留当前预览。'}");
        assertEquals(4, PlanFill.groupCount(session.plan(state).entries.get(1)));

        int count = requests.size();
        session.select(state, original.entries.get(1).id);
        session.stage(session.propose(state, 0, List.of(new CoachFollow.Edit(session.focus, 5, null, null)),
                List.of(), MONDAY));
        assertEquals(5, PlanFill.groupCount(session.plan(state).entries.get(1)));
        assertEquals("135 lb ≈ 61.235 kg", AssistSession.convert("135", "lb"));
        session.previous();
        assertEquals(count, requests.size());
        assertEquals(4, PlanFill.groupCount(session.plan(state).entries.get(1)));
        single("回到修改前", "{'kind':'PREVIOUS'}");
        assertNull(session.preview());
        assertSame(original, state.plan(WED));
    }

    @Test public void latestExplicitObjectReplacesOldFocusAndQuestionFreezesPreview() {
        var original=plan(WED,false);
        single("第二项","{'kind':'SELECT','ref':'e2'}");
        single("第一项调成四组","{'kind':'EDIT','edits':[{'ref':'e1','sets':4}]}");
        assertEquals(original.entries.get(0).id,session.focus);
        single("再改成八","{'kind':'QUESTION','text':'每组八次，还是八组？'}");
        assertTrue(session.blocked);
        single("每组八次","{'kind':'EDIT','edits':[{'ref':'e1','reps':8}]}");
        assertFalse(session.blocked);
        assertEquals(4,PlanFill.groupCount(session.preview().plan().entries.get(0)));
        assertEquals(3,PlanFill.groupCount(original.entries.get(0)));
    }

    @Test public void invalidSecondClauseNeverStagesFirstOrOverwritesPreview() {
        Plan original = plan(WED, false);
        single("弯举减一组", "{'kind':'EDIT','edits':[{'ref':'e4','sets':2}]}");
        var before = session.preview();
        assertThrows(AgentRunner.Invalid.class, () -> single("两个动作一起改",
                "{'kind':'EDIT','edits':[{'ref':'e2','sets':4},{'ref':'e9','reps':12}]}"));
        assertThrows(IllegalArgumentException.class, () -> single("保留卧推和划船，压到一分钟",
                "{'kind':'SHORTEN','minutes':1,'keep':['e1','e2']}"));
        assertSame(before, session.preview());
        assertSame(original, state.plan(WED));
        assertTrue(state.local.isEmpty());
    }

    @Test public void staleCandidateOrderDateVenueAndDatasetAreRejected() {
        Plan original = plan(WED, true);
        var candidates = new ArrayList<>(Training.search(state, "", "", "哑铃"));
        String second = candidates.get(1).id;
        AssistProtocol list = new AssistProtocol(state, WED, original, null, candidates, "第二项", "", false, MONDAY);
        var selected = runner(list, false, reply("{'kind':'SELECT','ref':'c2'}")).run(list);
        assertEquals(second, list.choiceId(selected.ref()));
        Collections.swap(candidates, 0, 1);
        assertThrows(IllegalArgumentException.class, () -> list.choiceId(selected.ref()));
        AssistProtocol entries = turn("第二个动作", false);
        Collections.swap(original.entries, 0, 1);
        assertThrows(IllegalArgumentException.class, () -> entries.entryId("e2"));
        Collections.swap(original.entries, 0, 1);

        single("限时半小时", "{'kind':'SHORTEN','minutes':30,'keep':['e1','e2']}");
        var p = session.preview();
        Clock tomorrow = Clock.offset(MONDAY, java.time.Duration.ofDays(1));
        assertThrows(IllegalArgumentException.class, () -> CoachFollow.apply(state, p, true, tomorrow));
        Venue changed = new Venue();
        changed.active = true;
        state.venues.add(changed);
        assertThrows(IllegalArgumentException.class, () -> CoachFollow.apply(state, p, true, MONDAY));
        state.dataset = "restored";
        assertThrows(IllegalStateException.class, entries::preview);
        assertThrows(IllegalArgumentException.class, () -> CoachFollow.apply(state, p, true, MONDAY));
        assertSame(original, state.plan(WED));
        assertTrue(state.local.isEmpty());
    }

    @Test public void scopedReadPairCannotLeakIntoNextTurnOrLocalDiagnostics() throws Exception {
        plan(WED, false);
        session.select(state, state.plan(WED).entries.get(1).id);
        String prompt = "这个动作近几周怎么样？";
        AssistProtocol protocol = turn(prompt, true);
        var a = new AgentRunner.Call("a", "training_overview", "{}");
        var b = new AgentRunner.Call("b", "entry_history", "{\"ref\":\"e2\"}");
        var run = runner(protocol, true, new AgentRunner.Reply("", List.of(a, b), null),
                reply("{'kind':'QUESTION','text':'" + MARKER + "'}"));
        AssistDecision decision = run.run(protocol);
        session.accept(state, decision, protocol, prompt, true, MONDAY);
        assertEquals(2, requests.size());
        assertEquals(1, run.stats().completedRounds);
        assertEquals(2, run.stats().calls);
        var exchange = requests.get(1).history().get(0);
        assertEquals(List.of(a,b), exchange.calls());
        assertEquals(2, exchange.results().size());
        assertFalse(turn("插问", false).preview().contains(MARKER));
        assertFalse(events.toString().contains(MARKER));
        RunMetrics metrics = new RunMetrics(RunMetrics.Operation.REACT);
        metrics.collect(run.stats());
        String diagnostic = new com.google.gson.Gson().toJson(metrics);
        String backup = new String(BackupCodec.encode(state), java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(diagnostic.contains(MARKER));
        assertFalse(backup.contains(MARKER));
        assertFalse(backup.contains(prompt));
        for (String result : exchange.results()) {
            assertFalse(diagnostic.contains(result));
            assertFalse(backup.contains(result));
        }
        for (var cp : checkpoints) {
            assertFalse(cp.summaries.toString().contains(MARKER));
            for (var result : exchange.results()) assertFalse(cp.summaries.toString().contains(result));
        }
        valid = false;
        assertThrows(IllegalStateException.class, () -> runner(protocol, true, reply("{}")).run(protocol));
        assertEquals(2, requests.size());
    }

    @Test public void planOnlyAndImpossibleAmendmentDisableOldConfirmation() {
        plan(WED,false);
        single("30 分钟，不跟进","{'kind':'SHORTEN','minutes':30,'planOnly':true}");
        assertTrue(session.planOnly);
        assertTrue(turn("恢复原来组数",false).preview().contains("e4=3"));
        assertThrows(IllegalArgumentException.class,()->single("只剩一分钟","{'kind':'SHORTEN','minutes':1}"));
        assertTrue(session.blocked);
        single("改成29分钟","{'kind':'SHORTEN','minutes':29}");
        assertFalse(session.blocked);
        assertTrue(session.planOnly);
        assertThrows(AgentRunner.Invalid.class,()->turn("重试",false).decode("{\"kind\":\"RETRY\"}"));
        assertTrue(state.local.isEmpty());
    }

    @Test public void mondayToNextWeekKeepsConfirmedPlanAndActualsSeparate() {
        Plan original = plan(WED, false);
        plan(NEXT, false);
        single("周三就半小时，保留卧推和划船", "{'kind':'SHORTEN','minutes':30,'keep':['e1','e2']}");
        assertSame(original, state.plan(WED));
        assertTrue(session.preview().changed());
        single("侧平举别减，弯举只留一组",
                "{'kind':'EDIT','edits':[{'ref':'e3','sets':3},{'ref':'e4','sets':1}]}");
        var accepted = session.preview();
        assertEquals(30, accepted.minutes());
        assertEquals(3, PlanFill.groupCount(accepted.plan().entries.get(2)));
        assertEquals(1, PlanFill.groupCount(accepted.plan().entries.get(3)));
        assertEquals(2, requests.size());
        CoachFollow.apply(state, accepted, true, MONDAY);
        CoachFollow.apply(state, accepted, true, MONDAY);
        assertEquals(1, CoachFollow.reviews(state, MONDAY).size());
        assertEquals(original.revision + 1, state.plan(WED).revision);
        long start = MONDAY.millis() + 2 * 86400000L;
        Training.Time now = new Training.Time(start, 1, 1, "UTC");
        Session logged = Training.start(state, state.plan(WED), now);
        for (Entry entry : logged.entries) for (SetRow row : entry.sets)
            Training.complete(state, logged.id, row.id, row.grams, row.count, now);
        long elapsed = 28 * 60000L;
        Training.finish(state, logged.id, false, new Training.Time(start + elapsed, elapsed + 1, 1, "UTC"));
        Clock nextWeek = Clock.offset(MONDAY, java.time.Duration.ofDays(7));
        var manual=Training.editPlan(state,NEXT);
        for(var row:manual.entries.get(0).sets)row.grams=62500;
        Plan next=Training.applyPlan(state,manual);
        var review = CoachFollow.reviews(state, nextWeek).get(0);
        var report=CoachFollow.reviewsFor(state,WED,nextWeek).get(0);
        assertEquals(accepted.id(),report.id());
        assertEquals(logged.id,report.sessionId());
        assertTrue(review.summary().startsWith(report.summary()));
        assertTrue(review.ready());
        assertTrue(review.summary().contains("28 分钟"));
        var proposed = CoachFollow.retry(state, review.id(), nextWeek);
        assertEquals(NEXT, proposed.day());
        assertSame(next, state.plan(NEXT));
        assertTrue(proposed.changed());
        assertEquals(Integer.valueOf(60000), logged.entries.get(0).sets.get(0).actualGrams);
        assertEquals(2, requests.size());
        assertEquals(Integer.valueOf(62500),proposed.plan().entries.get(0).sets.get(0).grams);
        var trial=new AssistSession(AssistSession.Scope.of(state,7,nextWeek),NEXT);
        trial.stage(proposed);
        trial.previous();
        assertNull(trial.preview());
        assertEquals(List.of(review),CoachFollow.reviews(state,nextWeek));
        var analysis=new AssistSession(AssistSession.Scope.of(state,8,nextWeek),NEXT);
        var prompt=new AssistProtocol(state,NEXT,next,null,List.of(),"请深入分析这次复查",
                analysis.context(state),true,nextWeek,review);
        assertTrue(prompt.preview().contains("上次复查"));
        assertEquals(2,requests.size());
        var fresh=runner(analysis,nextWeek,prompt,true,reply("{'kind':'ANSWER','text':'本次在时限内完成重点。'}"));
        assertEquals(AssistDecision.Kind.ANSWER,fresh.run(prompt).kind());
        assertEquals(1,requests.get(2).attempt());
        assertTrue(requests.get(2).history().isEmpty() && requests.get(2).summaries().isEmpty());
        assertEquals(3,events.stream().map(AgentRunner.Event::taskId).distinct().count());
        var retry = new AssistProtocol(state,NEXT,next,null,List.of(),"再试一次","",false,nextWeek,review);
        assertFalse(retry.preview().contains(review.id()));
        var follow = new AssistSession(AssistSession.Scope.of(state,8,nextWeek),NEXT);
        follow.accept(state,runner(follow,nextWeek,retry,false,reply("{'kind':'RETRY'}")).run(retry),
                retry,"再试一次",false,nextWeek);
        assertEquals(4,requests.size());
        assertEquals(List.of(review),CoachFollow.reviews(state,nextWeek));
        assertEquals(1,state.local.stream().filter(l->CoachFollow.RECEIPT.equals(l.kind)).count());
        assertEquals(review.id(),follow.retryId);
        assertEquals(proposed.summary(),follow.preview().summary());
        assertSame(next,state.plan(NEXT));
    }
}
