package com.shilei.gym.coach;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.agent.AgentRunner.*;
import com.shilei.gym.agent.AssistCoordinator;
import com.shilei.gym.agent.AssistDecision;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.CoachFollow;
import com.shilei.gym.training.Training;
import okhttp3.sse.EventSource;
import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static com.shilei.gym.coach.Jsons.*;
import static org.junit.Assert.*;

public class AssistProtocolTest {
    private static final String DAY = "2026-04-08";
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-04-06T10:00:00Z"), ZoneOffset.UTC);
    private static final AgentRunner.Clock TIMER = new AgentRunner.Clock() {
        @Override public long now() { return NOW.millis(); }
        @Override public void pause(int ms) { fail("不应重试"); }
    };
    private static final String PRIVATE = "private-origin-only";
    private static final String CONVERT = "{\"kind\":\"CONVERT\",\"value\":\"135\",\"unit\":\"lb\"}";
    private static final String HISTORY = "entry_history";
    private static final String OVERVIEW = "training_overview";
    private final State state = new State();
    private final Plan plan = new Plan();
    private final List<Exercise> choices = new ArrayList<>();

    public AssistProtocolTest() {
        state.dataset = PRIVATE;
        plan.day = DAY;
        plan.title = PRIVATE;
        plan.venueId = PRIVATE;
        for (int n = 1; n <= 2; n++) {
            Exercise x = new Exercise();
            x.name = "候选" + n;
            x.instructions = PRIVATE;
            choices.add(x);
            Entry entry = new Entry();
            entry.id = "original-" + n;
            entry.name = "合成同名卧推";
            entry.exerciseId = "local-only";
            entry.load = Load.TOTAL;
            SetRow set = new SetRow();
            set.count = 8;
            set.note = PRIVATE;
            entry.sets.add(set);
            plan.entries.add(entry);
        }
        state.plans.add(plan);
    }

    @Test public void skillCeilingCoversEveryOfferedTool(){
        assertTrue(turn("本轮提问",false).withinTools(Set.of()));
        var query=turn("分析训练",true);
        assertFalse(query.withinTools(Set.of()));
        assertFalse(query.withinTools(Set.of(OVERVIEW)));
        assertFalse(query.withinTools(Set.of(HISTORY)));
        assertTrue(query.withinTools(Set.of(OVERVIEW,HISTORY)));
    }

    private AssistProtocol turn(String question, boolean multi) {
        return new AssistProtocol(state, DAY, plan, null, choices, question, "", multi, NOW);
    }
    private static Request first(boolean tools) {
        return new Request(List.of(), List.of(), tools, false, 1, NOW.millis() + 45000);
    }

    /** Synthetic SSE factory exercises body serialization and the actual frame assembler without a socket. */
    private static final class Wire {
        final List<String> sent = new ArrayList<>();
        final List<String> checkpoints = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        AssistCoordinator coordinator;

        AssistDecision run(AssistProtocol p, boolean multi, String answer, boolean fetch) {
            return run(p,multi,answer,fetch,"task","scope",true);
        }

        AssistDecision run(AssistProtocol p, boolean multi, String answer, boolean fetch,
                           String id, String scope, boolean authorized) {
            EventSource.Factory factory = (request, listener) -> {
                okio.Buffer buffer = new okio.Buffer();
                try { Objects.requireNonNull(request.body()).writeTo(buffer); }
                catch (java.io.IOException e) { throw new AssertionError(e); }
                sent.add(buffer.readUtf8());
                EventSource source = new EventSource() {
                    public okhttp3.Request request() { return request; }
                    public void cancel() {}
                };
                if (fetch && sent.size() == 1) {
                    listener.onEvent(source,null,null,packet("""
                        {"tool_calls":[{"index":1,"id":"history","function":{"name":"entry_history","arguments":"{\\"ref\\":"}},
                         {"index":0,"id":"overview","function":{"name":"training_overview","arguments":"{}"}}]}
                        """, null));
                    listener.onEvent(source,null,null,packet("""
                        {"tool_calls":[{"index":1,"function":{"arguments":"\\"e1\\"}"}}]}
                        """, "tool_calls"));
                } else {
                    JsonObject delta = new JsonObject();
                    delta.addProperty("content", answer);
                    listener.onEvent(source,null,null,packet(delta.toString(), "stop"));
                }
                listener.onEvent(source,null,null,"""
                    {"choices":[],"usage":{"prompt_tokens":70,"completion_tokens":30,
                    "prompt_cache_hit_tokens":50,"prompt_cache_miss_tokens":20}}
                    """);
                listener.onEvent(source,null,null,"[DONE]");
                return source;
            };
            coordinator = new AssistCoordinator(id, scope, multi,
                    new DeepSeek("offline", "test", p, factory), p, TIMER,
                    cp -> { if (cp != null) checkpoints.add(GSON.toJson(cp)); },
                    () -> authorized, event -> events.add(event.text()), null);
            return coordinator.run(p);
        }
        static String packet(String delta, String finish) {
            return "{\"choices\":[{\"index\":0,\"delta\":" + delta + ",\"finish_reason\":" + GSON.toJson(finish) + "}]}";
        }
    }

    @Test public void singleShotDecisionsRenderLocallyAndKeepOriginalPlanIntact() {
        List<String> answers = List.of(CONVERT, "{\"kind\":\"SELECT\",\"ref\":\"c2\"}",
                "{\"kind\":\"EDIT\",\"edits\":[{\"ref\":\"e2\",\"sets\":4}]}");
        List<String> questions = List.of("135 磅是多少公斤","选第二个","把第2项改成4组");
        for (int i = 0; i < answers.size(); i++) {
            Wire wire = new Wire();
            AssistProtocol protocol = turn(questions.get(i), false);
            AssistDecision result = wire.run(protocol, false, answers.get(i), false);
            assertEquals(1, wire.sent.size());
            assertFalse(parse(wire.sent.get(0)).has("tools"));
            assertFalse(wire.sent.get(0).contains(PRIVATE));
            assertFalse(wire.sent.get(0).contains(plan.id));
            assertFalse(wire.sent.get(0).contains(choices.get(0).id));
            assertTrue(protocol.preview().contains(questions.get(i)));
            if (i == 0) assertEquals("135 lb ≈ 61.235 kg", AssistProtocol.displayReply(answers.get(i)));
            if (i == 1) assertEquals(choices.get(1).id, protocol.choiceId(result.ref()));
            if (i == 2) {
                assertEquals(plan.entries.get(1).id, protocol.entryId(result.edits().get(0).ref()));
                assertEquals(Integer.valueOf(4), result.edits().get(0).sets());
                assertEquals(1, plan.entries.get(1).sets.size());
            }
        }
        assertEquals("普通回答", AssistProtocol.displayReply("普通回答"));
        assertEquals("{}", AssistProtocol.displayReply("{}"));
    }

    @Test public void previewMustMatchDateScopeAndChoiceOrdering() {
        AssistProtocol p = turn("选第二个", false);
        assertEquals("original-2", p.entryId("e2"));
        assertThrows(Invalid.class, () -> p.decode("{\"kind\":\"SELECT\",\"ref\":\"e2\"}"));
        Collections.reverse(choices);
        assertThrows(RuntimeException.class, () -> p.choiceId("c2"));
        Collections.reverse(choices);
        Collections.reverse(plan.entries);
        assertThrows(RuntimeException.class, () -> p.entryId("e2"));
        Collections.reverse(plan.entries);
        plan.day = "2026-04-09";
        assertThrows(RuntimeException.class, () -> p.decode(CONVERT));
        plan.day = DAY;
        state.version++;
        assertThrows(IllegalStateException.class, p::preview);
    }

    @Test public void directSelectionAndCompoundEditsUseTypedReferencesOrFailAsAWhole() {
        AssistProtocol p = new AssistProtocol(state, DAY, plan, null, List.of(),
                "周三用半小时，保留第二项，第一项少一组", null, false, NOW);
        assertEquals("e2", p.decode("{\"kind\":\"SELECT\",\"ref\":\"e2\"}").ref());
        var result = p.decode("""
                {"kind":"SHORTEN","minutes":30,"keep":["e2"],"edits":[{"ref":"e1","sets":2,"rest":90}]}
                """);
        assertEquals(30, result.minutes());
        assertEquals(List.of("e2"), result.keep());
        assertEquals(1, result.edits().size());
        for (String invalid : List.of(
                "{\"kind\":\"SELECT\",\"ref\":\"c2\"}",
                "{\"kind\":\"SHORTEN\",\"minutes\":30,\"day\":\"2026-04-15\"}",
                "{\"kind\":\"SHORTEN\",\"minutes\":30,\"keep\":[\"e1\"],\"edits\":[{\"ref\":\"e1\",\"sets\":1}]}",
                "{\"kind\":\"EDIT\",\"edits\":[{\"ref\":\"e2\",\"sets\":1},{\"ref\":\"e3\",\"rest\":60}]}",
                "{\"kind\":\"EDIT\",\"edits\":[{\"ref\":\"e2\",\"sets\":1},{\"ref\":\"e1\",\"weight\":60}]}",
                "{\"kind\":\"EDIT\",\"edits\":[{\"ref\":\"e2\",\"sets\":1,\"sets\":4}]}",
                "{\"kind\":\"EDIT\",\"edits\":[{\"ref\":\"e1\",\"sets\":0}]}",
                "{\"kind\":\"EDIT\",\"edits\":[{\"ref\":\"e1\",\"sets\":\"4\"}]}",
                "{\"kind\":\"CONVERT\",\"unit\":\"kg\",\"value\":\"1e3\"}",
                "{\"kind\":\"CONVERT\",\"unit\":\"other\",\"value\":\"250\"}",
                "{\"kind\":\"APPLY\"}")) {
            assertThrows(Invalid.class, () -> p.decode(invalid));
        }
        assertEquals(List.of("1","3","6"), p.decode("""
                {"kind":"WEEK","text":"增肌","value":"3","minutes":45,"keep":["1","3","6"]}
                """).keep());
    }

    private Session workout(String day, int grams) {
        Session w = new Session();
        w.phase = Phase.COMPLETED;
        w.day = day;
        w.note = PRIVATE;
        w.snapshot = plan;
        for (Entry source : plan.entries) {
            Entry actual = new Entry();
            actual.sourceId = source.id;
            actual.exerciseId = source.exerciseId;
            actual.load = source.load;
            SetRow set = new SetRow();
            set.sourceId = source.sets.get(0).id;
            set.actualCount = 8;
            set.actualGrams = grams;
            set.status = Status.DONE;
            actual.sets.add(set);
            w.entries.add(actual);
        }
        state.sessions.add(w);
        return w;
    }

    @Test public void extraSetCannotProveSkippedWorkAndMissingOrDuplicateSourcesAreNotComparable() {
        Session w = workout("2026-04-01",60000);
        var rows = w.entries.get(0).sets;
        SetRow planned = rows.get(0);
        planned.status = Status.SKIPPED;
        SetRow extra = new SetRow();
        extra.status = Status.DONE;
        extra.actualCount = 8;
        rows.add(extra);
        var stats = AssistEvidence.overview(state,java.time.LocalDate.now(NOW));
        assertEquals(0,stats.getAsJsonArray("lastTwoExercises").get(0).getAsJsonObject()
                .get("bothCompleted").getAsInt());
        extra.sourceId = planned.sourceId;
        stats = AssistEvidence.overview(state,java.time.LocalDate.now(NOW));
        assertTrue(stats.getAsJsonArray("lastTwoExercises").isEmpty());
        rows.remove(planned);
        extra.sourceId = null;
        stats = AssistEvidence.overview(state,java.time.LocalDate.now(NOW));
        assertTrue(stats.getAsJsonArray("lastTwoExercises").isEmpty());
    }

    @Test public void evenSingleTurnRejectsAChangedVenueOrStartedPlan() {
        var p = turn("修改第二项",false);
        plan.venueId = "changed";
        assertThrows(IllegalStateException.class, p::preview);
        plan.venueId = PRIVATE;
        var venue = new Venue();
        venue.active = true;
        state.venues.add(venue);
        assertThrows(IllegalStateException.class, () -> p.entryId("e2"));
        state.venues.clear();
        state.startedDays.add(DAY);
        assertThrows(IllegalStateException.class, () -> p.decode(CONVERT));
    }

    @Test public void queuedBodyIsNotWrittenWhenScopeExpiresBeforeNetworkDispatch() {
        for (boolean revoked : List.of(false,true)) {
            var p = turn("合成请求",false);
            var valid = new java.util.concurrent.atomic.AtomicBoolean(true);
            EventSource.Factory delayed = (request,listener) -> {
                if (revoked) valid.set(false);
                else state.version++;
                okio.Buffer sink = new okio.Buffer();
                assertThrows(java.io.IOException.class, () -> request.body().writeTo(sink));
                assertEquals(0,sink.size());
                throw new IllegalStateException("测试结束");
            };
            var client = new DeepSeek("offline","test",p,delayed);
            assertThrows(IllegalStateException.class, () -> client.complete(first(false), () -> {
                if (!valid.get()) throw new IllegalStateException("已撤权");
            }, ignored -> fail("不应接收输出")));
        }
    }

    @Test public void fourWeekCoverageExcludesFutureDatesAndCountsSameDayTrainingOnce() {
        var end=java.time.LocalDate.now(NOW);
        int n=0;
        for(int weeks=0;weeks<4;weeks++)for(int offset:List.of(5,4,2)){
            String date=end.minusWeeks(weeks).minusDays(offset).toString();
            Plan scheduled=new Plan();
            scheduled.day=date;
            scheduled.entries.addAll(plan.entries);
            state.plans.add(scheduled);
            if(offset==5){
                var w=workout(date,60000);
                if(weeks<3) w.entries.get(1).sets.get(0).status=Status.SKIPPED;
            } else if(n++<6)workout(date,60000);
        }
        workout(end.minusDays(2).toString(),60000);
        workout(end.minusDays(4).toString(),60000).phase=Phase.ABANDONED;
        var p=turn("最近练得怎么样",true);
        var data=parse(p.read(new Call("q",OVERVIEW,"{}")).result());
        assertEquals(12,data.get("pastScheduledDays").getAsInt());
        assertEquals(10,data.get("pastScheduledDaysWithWork").getAsInt());
        assertEquals(11,data.get("sessions").getAsInt());
        assertTrue(p.localOverview().contains("周三 · 末两项均完成 1/4 场"));
        assertFalse(data.toString().contains(PRIVATE));
        assertThrows(Invalid.class,()->turn("未授权",false).localOverview());
    }

    @Test public void reasonRepliesAreFixedAndOnlyForQuestions() {
        var p=turn("最近练得如何",true);
        String prompt="{\"kind\":\"QUESTION\",\"text\":\"是时间不够吗？\",\"questionType\":\"LIMIT\"}";
        assertEquals("LIMIT",p.decode(prompt).value());
        assertThrows(Invalid.class,()->p.decode(prompt.replace("LIMIT","EDIT")));
        assertThrows(Invalid.class,()->p.decode(prompt.replace("QUESTION","ANSWER")));
    }

    @Test public void twoIndependentFunctionsUseTwoHttpRequestsAndNoSensitiveCheckpoint() {
        workout("2026-04-01",61371).entries.get(1).sets.get(0).status = Status.SKIPPED;
        workout("2026-02-01",53451);
        workout("2026-04-03",53553).phase = Phase.ABANDONED;
        var p = new AssistProtocol(state, DAY, plan, "original-1", null,
                "分析这个动作，看看最近训练情况", null, true, NOW);
        Wire wire = new Wire();
        var result = wire.run(p, true, "{\"kind\":\"QUESTION\",\"text\":\"主要是时间不够吗？\"}", true);
        assertEquals(AssistDecision.Kind.QUESTION, result.kind());
        assertEquals(2, wire.sent.size());
        var stats = wire.coordinator.stats();
        assertEquals(2, stats.requests);
        assertEquals(1, stats.rounds);
        assertEquals(2, stats.calls);
        assertEquals(140, stats.promptTokens);
        assertEquals(100, stats.cacheHitTokens);
        assertEquals(40, stats.cacheMissTokens);
        assertEquals(60, stats.completionTokens);
        assertFalse(wire.sent.get(0).contains("61371"));
        assertEquals(2, parse(wire.sent.get(0)).getAsJsonArray("tools").size());
        JsonArray first = parse(wire.sent.get(0)).getAsJsonArray("messages");
        JsonArray next = parse(wire.sent.get(1)).getAsJsonArray("messages");
        for (int i = 0; i < first.size(); i++) assertEquals(first.get(i), next.get(i));
        JsonObject overview = next.get(first.size()+1).getAsJsonObject();
        JsonObject history = next.get(first.size()+2).getAsJsonObject();
        assertEquals("overview",overview.get("tool_call_id").getAsString());
        assertEquals("history",history.get("tool_call_id").getAsString());
        var tail = parse(overview.get("content").getAsString()).getAsJsonArray("lastTwoExercises").get(0).getAsJsonObject();
        assertEquals(3,tail.get("weekday").getAsInt());
        assertEquals(0,tail.get("bothCompleted").getAsInt());
        assertTrue(history.get("content").getAsString().contains("61371"));
        String traces = wire.checkpoints.toString() + wire.events;
        assertFalse(traces.contains("61371"));
        assertFalse(traces.contains("original-1"));
        for (String secret : List.of("53451", "53553", PRIVATE, "local-only"))
            assertFalse((traces + wire.sent).contains(secret));
        assertTrue(p.recoveryTag("entry_history:e1"));
        assertFalse(p.recoveryTag("entry_history:e2"));
        assertFalse(p.recoveryTag("entry_history:e1 61371"));
    }

    @Test public void singleAndAnonymousTurnsCannotCarryPriorResultsOrReadHistory() {
        workout("2026-04-01",61371);
        var old = turn("复盘", true);
        Call call = new Call("a", HISTORY, "{\"ref\":\"e1\"}");
        String result = old.read(call).result();
        assertTrue(result.contains("61371"));
        var foreign = new Request(List.of(), List.of(new Exchange(List.of(call),List.of(result))), false, false, 1, 0);
        var p = new AssistProtocol(state, DAY, null, null, List.of(), "问候", "", false, NOW);
        var wire = new DeepSeek("offline", "test", p);
        assertThrows(Invalid.class, () -> wire.body(foreign));
        assertThrows(Invalid.class, () -> wire.body(first(true)));
        assertThrows(Invalid.class, () -> p.read(call));
        assertThrows(Invalid.class, () -> p.decode("{\"kind\":\"OVERVIEW\"}"));
        assertThrows(Invalid.class, () -> p.decode("{\"kind\":\"TREND\",\"ref\":\"e1\"}"));
        String anonymous = wire.body(first(false));
        assertFalse(anonymous.contains("61371"));
        assertFalse(anonymous.contains("合成同名卧推"));
        assertFalse(anonymous.contains(DAY));
        assertFalse(parse(anonymous).has("tools"));
        assertFalse(p.recoveryTag(OVERVIEW));
        var newTurn = turn("另一次",true);
        assertThrows(Invalid.class, () -> newTurn.context(foreign));
        assertThrows(Invalid.class, () -> newTurn.validate(new Call("b",OVERVIEW,"{\"days\":90}")));
        assertThrows(Invalid.class, () -> newTurn.validate(new Call("c","save_plan","{}")));
        assertThrows(Invalid.class, () -> newTurn.validate(new Call("d",HISTORY,"{\"ref\":\"original-1\"}")));
        state.dataset = "changed";
        assertThrows(IllegalStateException.class, () -> old.context(foreign));
        assertThrows(IllegalStateException.class, () -> old.read(call));
    }

    @Test public void overviewAloneDoesNotExposeUnboundActions() {
        var p = new AssistProtocol(state, DAY, null, null, List.of(), "概况", "", true, NOW);
        assertEquals(1, p.definitions().size());
        assertThrows(Invalid.class, () -> p.read(new Call("a",HISTORY,"{\"ref\":\"e1\"}")));
        assertEquals(0, parse(p.read(new Call("b",OVERVIEW,"{}")).result()).get("sessions").getAsInt());
    }

    private Plan scheduled(String date,int benchGrams) {
        Plan p=Training.editPlan(state,date);
        p.entries.add(Training.entry(state,"bench-press",3,benchGrams,10,150));
        p.entries.add(Training.entry(state,"cable-row",3,40000,10,150));
        p.entries.add(Training.entry(state,"lateral-raise",3,5000,10,150));
        p.entries.add(Training.entry(state,"dumbbell-curl",3,8000,10,150));
        for(Entry entry:p.entries)entry.warmupEnabled=false;
        return Training.applyPlan(state,p);
    }

    @Test public void nextWeekReviewUsesFreshConsentAndOnlyThreeVerifiedFacts() {
        state.plans.remove(plan);
        Plan source=scheduled(DAY,60000);
        Plan next=scheduled("2026-04-15",65000);
        var old=new AssistProtocol(state,DAY,source,null,List.of(),"old_private_question","",true,NOW);
        Wire wire=new Wire();
        wire.run(old,true,"{\"kind\":\"ANSWER\",\"text\":\"old_private_reply\"}",true,
                "old_run","old_grant",true);
        assertEquals(2,wire.sent.size());
        assertTrue(wire.sent.get(1).contains("tool_call_id"));
        var trial=CoachFollow.preview(state,DAY,30,List.of(),List.of(),NOW);
        assertTrue(CoachFollow.reviews(state,NOW).isEmpty());
        var invented=new CoachFollow.Review(trial.id(),DAY,"unconfirmed_private",true,30,
                "not_a_workout",next.day,true);
        assertThrows(Invalid.class,()->new AssistProtocol(state,next.day,next,null,List.of(),
                "再试一次","",true,NOW,invented));
        CoachFollow.apply(state,trial,true,NOW);
        long start=NOW.millis()+2*86400000L;
        Training.Time at=new Training.Time(start,100,1,"UTC");
        Session logged=Training.start(state,state.plan(DAY),at);
        for(Entry e:logged.entries)for(SetRow row:e.sets)
            Training.complete(state,logged.id,row.id,row.grams,row.count,at);
        long elapsed=28*60000L;
        Training.finish(state,logged.id,false,new Training.Time(start+elapsed,100+elapsed,1,"UTC"));
        Clock nextWeek=Clock.offset(NOW,java.time.Duration.ofDays(7));
        var review=CoachFollow.reviews(state,nextWeek).get(0);
        assertTrue(review.canRetry());
        var retry=CoachFollow.retry(state,review.id(),nextWeek);
        assertEquals(Integer.valueOf(65000),retry.plan().entries.get(0).sets.get(0).grams);
        assertEquals(List.of(review),CoachFollow.reviews(state,nextWeek));
        assertEquals(2,wire.sent.size()); // Refresh, retry and discard make no request.
        assertSame(next,state.plan(next.day));
        assertNull(state.local(CoachFollow.RECEIPT,retry.id()));

        var tagged=new CoachFollow.Review(review.id(),review.day(),"local_private_summary",true,
                review.minutes(),review.sessionId(),review.nextDay(),true);
        var simple=new AssistProtocol(state,next.day,next,null,List.of(),"再试一次","",false,nextWeek,tagged);
        var simpleBody=new DeepSeek("offline","test",simple).body(first(false));
        assertFalse(simpleBody.contains("elapsedSeconds"));
        assertFalse(simple.preview().contains("1680"));
        var analysis=new AssistProtocol(state,next.day,next,null,List.of(),"进一步分析","",true,nextWeek,tagged);
        assertTrue(analysis.preview().contains("上次复查"));
        assertTrue(analysis.preview().contains("目标 30 分钟"));
        assertTrue(analysis.preview().contains("1680 秒"));
        assertTrue(analysis.preview().contains("重点工作组已完成"));
        var denied=new Wire();
        assertThrows(IllegalStateException.class,()->denied.run(analysis,true,CONVERT,false,
                "new_run","old_grant",false));
        assertEquals(0,denied.sent.size());
        var fresh=new Wire();
        fresh.run(analysis,true,"{\"kind\":\"ANSWER\",\"text\":\"只试过一次\"}",false,
                "new_run","new_grant",true);
        assertEquals(1,fresh.sent.size());
        assertEquals(1,fresh.coordinator.stats().requests);
        assertEquals(0,fresh.coordinator.stats().calls);
        var messages=parse(fresh.sent.get(0)).getAsJsonArray("messages");
        assertEquals(2,messages.size());
        JsonObject user=parse(messages.get(1).getAsJsonObject().get("content").getAsString());
        var facts=user.getAsJsonObject("review");
        assertEquals(Set.of("targetMinutes","elapsedSeconds","prioritiesCompleted"),facts.keySet());
        assertEquals(30,facts.get("targetMinutes").getAsInt());
        assertEquals(1680,facts.get("elapsedSeconds").getAsLong());
        assertTrue(facts.get("prioritiesCompleted").getAsBoolean());
        assertFalse(user.has("earlier"));
        String traces=fresh.sent.toString()+fresh.events+fresh.checkpoints+simpleBody+analysis.preview();
        for(String secret:List.of("old_private_question","old_private_reply","tool_call_id","old_grant",
                "old_run","new_grant","unconfirmed_private","local_private_summary",PRIVATE,
                logged.id,review.id(),retry.id(),review.summary(),source.id,next.id))
            assertFalse(secret,traces.contains(secret));
        assertFalse(fresh.checkpoints.toString().contains("elapsedSeconds"));
        assertSame(next,state.plan(next.day));
        assertEquals(List.of(review),CoachFollow.reviews(state,nextWeek));
        CoachFollow.pause(state,review.id(),true,nextWeek);
        assertThrows(Invalid.class,()->analysis.context(first(true)));
        assertThrows(Invalid.class,()->simple.decode("{\"kind\":\"RETRY\"}"));
        CoachFollow.pause(state,review.id(),false,nextWeek);
        var delayed=new DeepSeek("offline","test",analysis,(request,listener)->{
            CoachFollow.feedback(state,review.id(),"计时不准");
            var sink=new okio.Buffer();
            assertThrows(java.io.IOException.class,()->request.body().writeTo(sink));
            assertEquals(0,sink.size());
            throw new IllegalStateException("记录已更正");
        });
        assertThrows(IllegalStateException.class,()->delayed.complete(first(true),()->{},delta->fail()));
        assertThrows(Invalid.class,()->new AssistProtocol(state,next.day,next,null,List.of(),
                "再分析一次","",true,nextWeek,review));
    }

    @Test public void identicalStatisticsCannotReplayAnotherRunsCallIdOrInjectWeekHistory() {
        workout("2026-04-01",61371);
        AssistProtocol old=turn("先前核对",true), current=turn("新的分析",true);
        Call original=new Call("old_private_call",HISTORY,"{\"ref\":\"e1\"}");
        Call fresh=new Call("new_call",HISTORY,"{\"ref\":\"e1\"}");
        var earlier=old.read(original);
        var now=current.read(fresh);
        assertEquals(earlier.result(),now.result());
        var exchange=new Exchange(List.of(original),List.of(earlier.result()));
        var replay=new Request(List.of(),List.of(exchange),true,false,2,0);
        var wire=new DeepSeek("offline","test",current);
        assertThrows(Invalid.class,()->wire.body(replay));
        assertThrows(Invalid.class,()->new DeepSeek("offline","test",new JsonObject()).body(replay));
        var allowed=new Exchange(List.of(fresh),List.of(now.result()));
        assertThrows(Invalid.class,()->wire.body(new Request(List.of(),List.of(allowed,allowed),true,false,2,0)));
        String valid=wire.body(new Request(List.of(),List.of(allowed),true,false,2,0));
        assertTrue(valid.contains("new_call"));
        assertFalse(valid.contains("old_private_call"));
        // Cache hits still have their own validated immutable calls and IDs.
        Call hit=new Call("cached",HISTORY,"{ \"ref\" : \"e1\" }");
        current.validate(hit);
        var reused=new Exchange(List.of(hit),List.of(now.result()));
        assertTrue(wire.body(new Request(List.of(),List.of(allowed,reused),true,false,3,0)).contains("cached"));
    }

    @Test public void twoCompactionsKeepScopedEvidenceOutOfOtherTurnsAndRestoredTags() {
        workout("2026-04-01",61371);
        AssistProtocol p = turn("请核对",true);
        DeepSeek wire = new DeepSeek("offline","test",p);
        List<String> tags = new ArrayList<>();
        for (var call : List.of(new Call("a",HISTORY,"{\"ref\":\"e2\"}"),new Call("b",OVERVIEW,"{}"))) {
            tags.add(p.read(call).conclusion());
            Request compact = new Request(List.copyOf(tags),List.of(),false,false,tags.size()+1,0);
            assertTrue(wire.body(compact).contains("61371"));
            assertFalse(GSON.toJson(tags).contains("61371"));
            // Same tag, new protocol with no in-memory tool cache. It cannot invent the old figures.
            var fresh = new DeepSeek("offline","test",turn("重新核对",true));
            assertFalse(fresh.body(compact).contains("61371"));
            assertFalse(fresh.body(compact).contains("earlier"));
            var single = new DeepSeek("offline","test",turn("另一个任务",false));
            assertThrows(Invalid.class, () -> single.body(compact));
        }
        assertThrows(Invalid.class, () -> wire.body(new Request(
                List.of("entry_history:e2 61371"),List.of(),false,false,3,0)));
        state.version++;
        assertThrows(IllegalStateException.class, () ->
                wire.body(new Request(tags,List.of(),false,false,3,0)));
    }

    @Test public void onlyTheOriginalConversionIntentCanEnterNextDialogueHistory() {
        Coach.Input in = new Coach.Input();
        in.dialogue = in.review = true;
        in.instruction = "那换算一半呢？";
        in.dialogueHistory = List.of(new Coach.DialogueTurn("135 磅多少公斤？", CONVERT));
        assertEquals("135 lb ≈ 61.235 kg", AssistProtocol.displayReply(in.dialogueHistory.get(0).answer()));
        String next = new DeepSeek("offline", "test", new Contract(in,null)).body(first(false));
        assertFalse(next.contains("61.235"));
        assertFalse(parse(next).has("tools"));
    }

    private Plan future(String date) {
        Plan p = new Plan();
        p.day = date;
        p.title = PRIVATE;
        Entry other = new Entry();
        other.name = "另一日私有动作";
        p.entries.add(other);
        state.plans.add(p);
        return p;
    }

    @Test public void mondayCanPreviewOnlyTheTimeLimitOfAnAuthorizedWednesday() {
        plan.day = "2026-04-06";
        plan.venueId = null;
        Plan wednesday = future(DAY);
        future("2026-04-19"); // inclusive fourteenth day
        future("2026-04-20");
        future("2026-04-07").venueId = "other";
        future("2026-04-09");
        workout("2026-04-09", 61000);
        var p = new AssistProtocol(state, plan.day, plan, null, List.of(),
                "周三就半小时", null, true, NOW);
        Wire wire = new Wire();
        String change = "{\"kind\":\"SHORTEN\",\"day\":\"2026-04-08\",\"minutes\":30}";
        var proposal = wire.run(p, true, change, false);
        assertEquals(1, wire.sent.size());
        assertEquals(DAY, proposal.value());
        assertEquals(30, proposal.minutes());
        assertTrue(proposal.keep().isEmpty() && proposal.edits().isEmpty());
        assertTrue(p.preview().contains("2026-04-08 · 周三"));
        String sent = wire.sent.get(0);
        assertTrue(sent.contains(DAY));
        assertTrue(sent.contains("2026-04-19"));
        assertFalse(sent.contains(wednesday.id));
        assertFalse(sent.contains("另一日私有动作"));
        assertFalse(sent.contains(PRIVATE));
        for (String day : List.of("2026-04-20","2026-04-07","2026-04-09","2026-04-05")) {
            assertFalse(sent.contains(day));
            assertThrows(Invalid.class, () -> p.decode(change.replace(DAY,day)));
        }
        for (String extra : List.of("\"keep\":[]","\"edits\":[{\"ref\":\"e1\",\"sets\":3}]","\"ref\":\"c1\""))
            assertThrows(Invalid.class, () -> p.decode(change.substring(0,change.length()-1)+","+extra+"}"));
        for (var other : List.of(
                new AssistProtocol(state,plan.day,plan,null,List.of(),"问",null,false,NOW),
                new AssistProtocol(state,plan.day,plan,"original-1",List.of(),"问",null,true,NOW),
                new AssistProtocol(state,plan.day,plan,null,choices,"问",null,true,NOW))) {
            assertFalse(other.preview().contains(DAY));
            assertThrows(Invalid.class, () -> other.decode(change));
        }
        wednesday.revision++;
        assertThrows(IllegalStateException.class, () -> p.decode(change));
    }

    @Test public void twoWednesdaysAskForAConcreteDateAndStartingTrainingExpiresTheOffer() {
        plan.venueId = null;
        future("2026-04-15");
        var p = new AssistProtocol(state,"2026-04-06",null,null,null,"周三半小时",null,true,NOW);
        Wire wire = new Wire();
        var reply = wire.run(p, true,
                "{\"kind\":\"QUESTION\",\"text\":\"4 月 8 日还是 4 月 15 日？\"}",false);
        assertEquals(AssistDecision.Kind.QUESTION, reply.kind());
        assertTrue(wire.sent.get(0).contains("两个周三"));
        assertTrue(p.preview().contains("2026-04-08 · 周三"));
        assertTrue(p.preview().contains("2026-04-15 · 周三"));
        var locked = new Session();
        locked.day = DAY;
        state.sessions.add(locked);
        assertThrows(IllegalStateException.class, p::preview);
    }
}
