package com.shilei.gym.agent;

import com.shilei.gym.agent.AgentRunner.*;
import com.shilei.gym.agent.AssistCoordinator.Phase;
import com.shilei.gym.agent.AssistDecision.Edit;
import com.shilei.gym.agent.AssistDecision.Kind;
import org.junit.Test;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.Assert.*;

public class AssistCoordinatorTest {
    private static final String SENTINEL = "SYNTHETIC_PRIVATE_MARKER_912";
    private static final String SCOPE = "dataset-A/day-1/grant-v1/" + SENTINEL;
    private static final Reply DONE = new Reply("final", List.of(), new Usage(120, 11, 15, 105));
    private static final AssistDecision ANSWER = new AssistDecision(Kind.ANSWER, "答复", null, null,
            null, 0, null, null);

    private static Reply calls(Call... batch) {
        return new Reply("", List.of(batch), new Usage(90, 7, 0, 90));
    }

    private static Call query(int index) {
        return new Call(SENTINEL + index, "history", "e" + index);
    }

    private static final class Session implements Model, Tools, Clock {
        final List<Request> requests = new ArrayList<>();
        final List<Event> events = new ArrayList<>();
        final List<Checkpoint> saves = new ArrayList<>();
        long time = 500;
        boolean valid = true, oversized, cancelled;
        int reads;
        Checkpoint persisted;
        AssistCoordinator task;
        Consumer<String> late;
        Function<Request,Reply> model = request -> DONE;
        @Override public long now() { return time; }
        @Override public void pause(int ms) { time += ms; }
        @Override public void cancel() { cancelled = true; }
        @Override public int estimate(Request request) {
            return oversized && !request.history().isEmpty() ? 6700 : 1200;
        }
        @Override public Reply complete(Request request, Runnable guard, Consumer<String> delta) {
            requests.add(request);
            late = delta;
            delta.accept(SENTINEL);
            return model.apply(request);
        }
        @Override public void validate(Call call) {
            if (!"history".equals(call.name()) && !"overview".equals(call.name())) throw new Invalid();
        }
        @Override public boolean recoveryTag(String tag) {
            return "history:e1".equals(tag) || "history:e2".equals(tag);
        }
        @Override public Evidence read(Call call) {
            reads++;
            String tag = call.name().equals("history") ? "history:" + call.arguments() : SENTINEL;
            return new Evidence(SENTINEL + reads, tag, "已核对");
        }
        void save(Checkpoint c) {
            persisted = c;
            if (c == null) return;
            assertFalse(c.binding.contains(SENTINEL));
            assertFalse(c.usedCallIds.toString().contains(SENTINEL));
            assertFalse(c.summaries.toString().contains(SENTINEL));
            saves.add(c);
        }
        AssistCoordinator start(boolean multi, String scope, Checkpoint cp) {
            return start("task", multi, scope, cp);
        }
        AssistCoordinator start(String id, boolean multi, String scope, Checkpoint cp) {
            return task = new AssistCoordinator(id, scope, multi, this, this, this,
                    this::save, () -> valid, events::add, cp);
        }
        AssistDecision run() { return task.run(body -> ANSWER); }
    }

    @Test public void oneAuthorizedTurnEndsAtLocalCardOrQuestion() {
        List<AssistDecision> actions = List.of(
                new AssistDecision(Kind.CONVERT, null, null, "135", "lb", 0, null, null),
                new AssistDecision(Kind.SELECT, null, "c2", null, null, 0, null, null),
                new AssistDecision(Kind.EDIT, null, null, null, null, 0,
                        List.of(new Edit("e2", 4, null, null)), null),
                new AssistDecision(Kind.QUESTION, "哪一天？", null, null, null, 0, null, null));
        for (AssistDecision action : actions) {
            Session s = new Session();
            s.start(false, SCOPE, null);
            assertEquals(Phase.READY, s.task.phase());
            assertEquals(action, s.task.run(body -> action));
            assertEquals(1, s.requests.size());
            assertFalse(s.requests.get(0).tools());
            assertEquals(0, s.reads);
            assertEquals(switch (action.kind()) {
                case QUESTION -> Phase.WAITING;
                case CONVERT -> Phase.COMPLETE;
                default -> Phase.PREVIEW;
            }, s.task.phase());
            assertThrows(IllegalStateException.class, s::run);
            assertNull(s.persisted);
            assertFalse(s.events.toString().contains(SENTINEL));
        }
    }

    @Test public void editsAreAtomicAndProtectedTargetsCannotBeEdited() {
        var edits = new ArrayList<>(List.of(new Edit("e2", 4, null, 90)));
        var plan = new AssistDecision(Kind.SHORTEN, "", "", "", "", 30, edits, List.of("e1"));
        edits.clear();
        assertEquals(1, plan.edits().size());
        assertThrows(UnsupportedOperationException.class, () -> plan.keep().clear());
        assertThrows(Invalid.class, () -> new AssistDecision(Kind.SHORTEN, "", "", "", "", 30,
                plan.edits(), List.of("e2")));
        assertThrows(Invalid.class, () -> new AssistDecision(Kind.EDIT, "", "", "", "", 0,
                List.of(plan.edits().get(0), plan.edits().get(0)), List.of()));
        assertThrows(Invalid.class, () -> new Edit("e1", null, null, null));
    }

    @Test public void independentQueriesShareOneRoundAndKeepOrder() {
        Session s = new Session();
        s.start(true, SCOPE, null);
        Call first = new Call("overview1", "overview", "{}"), second = query(1);
        s.model = request -> request.attempt() == 1 ? calls(first, second) : DONE;
        assertEquals(ANSWER, s.run());
        assertEquals(2, s.requests.size());
        Exchange exchange = s.requests.get(1).history().get(0);
        assertEquals(List.of(first, second), exchange.calls());
        assertEquals(List.of(SENTINEL + 1, SENTINEL + 2), exchange.results());
        assertEquals(2, s.reads);
        assertEquals(2, s.task.stats().calls);
        assertEquals(1, s.task.stats().completedRounds);
        assertEquals(210, s.task.stats().promptTokens);
        assertEquals(18, s.task.stats().completionTokens);
        assertFalse(s.events.toString().contains(SENTINEL));
        assertNull(s.persisted);
    }

    @Test public void noNewQueryStopsAndMixedUnauthorizedBatchIsNeverRead() {
        Session s = new Session();
        s.start(true, SCOPE, null);
        s.model = request -> calls(new Call("q" + request.attempt(), "history", "e1"));
        assertThrows(IllegalStateException.class, s::run);
        assertEquals(2, s.requests.size());
        assertEquals(1, s.reads);
        s.start(true, SCOPE, null);
        s.model = request -> calls(query(1), new Call("write", "apply_plan", "{}"));
        assertThrows(Invalid.class, s::run);
        assertEquals(1, s.reads);
        assertEquals(0, s.task.stats().calls);
        assertEquals(Phase.FAILED, s.task.phase());
        s.start(false, SCOPE, null);
        assertThrows(IllegalStateException.class, s::run);
        assertEquals(1, s.task.stats().requests);
    }

    @Test public void twoCompactionsKeepOnlyScopedReferencesAndSuppressPartialContent() {
        Session s = new Session();
        s.start(true, SCOPE, null);
        s.oversized = true;
        s.model = request -> switch (request.attempt()) {
            case 1 -> calls(new Call("overview1", "overview", "{}"), query(1));
            case 2 -> calls(query(2));
            default -> DONE;
        };
        s.run();
        assertEquals(2, s.task.stats().compactions);
        assertEquals(List.of("history:e1", "history:e2"), s.requests.get(2).summaries());
        assertTrue(s.requests.stream().allMatch(r -> r.history().isEmpty()));
        assertFalse(s.requests.toString().contains(SENTINEL));
        assertFalse(s.events.toString().contains(SENTINEL));
        assertEquals(1, s.saves.get(0).requests);
        assertEquals(0, s.saves.get(0).calls);
        assertThrows(IllegalStateException.class, () -> s.start(true, SCOPE, s.task.stats()));
    }

    @Test public void longDialogueWindowsMoveOnlyAtCompleteTurnBoundaries() {
        List<DialogueMemory.Turn> turns = new ArrayList<>();
        int covered = 0, compressed = 0;
        LocalDate day = LocalDate.of(2026, 5, 6);
        for (int i = 0; i < 18; i++) {
            turns.add(new DialogueMemory.Turn(i == 0 ? "今天只有30分钟" : "问题" + i,
                    "回答" + i, day.toString(), "UTC"));
            var window = DialogueMemory.select(turns, covered, "然后呢", day, "UTC",
                    (summary, recent) -> 1024 + summary.length() + recent.size() * 600);
            assertEquals(turns.subList(window.covered(), turns.size()), window.recent());
            assertTrue(window.covered() >= covered);
            covered = window.covered();
            if (window.compressed()) compressed++;
            if (covered > 0) assertTrue(window.summary().contains("30分钟"));
        }
        assertTrue(compressed >= 2);
        var next = DialogueMemory.select(turns, covered, "下周呢", day.plusDays(1), "UTC",
                (summary, recent) -> 1200);
        assertFalse(next.summary().contains("30分钟"));
    }

    @Test public void pauseResumesOnlyAfterExplicitRunAndKeepsScopeDeadlineAndConsumption() {
        Session s = new Session();
        s.start(true, SCOPE, null);
        s.model = request -> {
            if (request.attempt() == 1) {
                assertFalse(s.task.pause());
                return calls(query(1));
            }
            assertTrue(s.task.pause());
            return DONE;
        };
        assertThrows(IllegalStateException.class, s::run);
        assertEquals(Phase.PAUSED, s.task.phase());
        Checkpoint saved = s.persisted;
        assertNotNull(saved);
        assertEquals(2, saved.requests);
        assertEquals(1, saved.calls);
        assertThrows(IllegalStateException.class, () -> s.start(true, SCOPE + "/different", saved));
        assertThrows(IllegalStateException.class, () -> s.start(false, SCOPE, saved));
        saved.summaries.add(SENTINEL);
        assertThrows(IllegalStateException.class, () -> s.start(true, SCOPE, saved));
        saved.summaries.remove(SENTINEL);
        s.start(true, SCOPE, saved);
        assertEquals(2, s.requests.size());
        s.model = request -> {
            assertTrue(request.history().isEmpty());
            assertEquals(List.of("history:e1"), request.summaries());
            assertEquals(saved.deadline, request.deadline());
            if (request.attempt() == 3) return calls(query(1)); // duplicate call ID
            assertFalse(request.tools());
            return DONE;
        };
        s.run();
        assertEquals(4, s.requests.size());
        assertEquals(1, s.reads);
        assertNull(s.persisted);
        s.time += 45001;
        assertThrows(IllegalStateException.class, () -> s.start(true, SCOPE, saved));
    }

    @Test public void stoppingAnAlreadyPausedTurnClearsItsCheckpointAndRejectsInconsistentSpend() {
        Session s = new Session();
        s.start(true,SCOPE,null);
        s.model = request -> {
            if (request.attempt() == 1) return calls(query(1));
            assertTrue(s.task.pause());
            return DONE;
        };
        assertThrows(IllegalStateException.class,s::run);
        var persisted = s.persisted;
        assertNotNull(persisted);
        var paused = s.task;
        paused.cancel();
        assertNull(s.persisted);
        assertEquals(Phase.CANCELLED,paused.phase());
        persisted.cacheSamples = persisted.requests; // The second request never reported usage.
        assertThrows(IllegalStateException.class,() -> s.start(true,SCOPE,persisted));
        persisted.cacheSamples = 1;
        persisted.retried = persisted.corrected = true;
        assertThrows(IllegalStateException.class,() -> s.start(true,SCOPE,persisted));
        assertEquals(2,s.requests.size());
    }

    @Test public void invalidatedScopeDropsLateEventsAndProposal() {
        for (boolean cancel : List.of(false, true)) {
            Session s = new Session();
            s.start(true, SCOPE, null);
            s.model = request -> {
                if (request.attempt() == 1) return calls(query(1));
                if (cancel) s.task.cancel();
                else s.valid = false;
                return DONE;
            };
            assertThrows(IllegalStateException.class, s::run);
            assertEquals(cancel, s.cancelled);
            assertNull(s.persisted);
            int size = s.events.size();
            s.late.accept(SENTINEL);
            assertEquals(size, s.events.size());
            assertFalse(s.events.toString().contains(SENTINEL));
        }
    }

    @Test public void m9EarlierSaveAndAlteredOrAlreadyClaimedPauseCannotFundAnotherRun() {
        Session s = new Session();
        var first = s.start("first", true, SCOPE, null);
        s.model = request -> {
            if (request.attempt() == 1) return calls(query(1));
            assertTrue(first.pause());
            return DONE;
        };
        assertThrows(IllegalStateException.class,s::run);
        Checkpoint paused = s.persisted;
        long originalDeadline = paused.deadline;
        assertEquals(2,paused.requests);
        Checkpoint stale = s.saves.stream().filter(c -> c.completedRounds == 1 && c.requests == 1)
                .findFirst().orElseThrow();
        assertThrows(IllegalStateException.class,() -> s.start("first",true,SCOPE,stale));
        assertThrows(IllegalStateException.class,() -> s.start("next",true,SCOPE,paused));
        // Even a coherent-looking rollback of the interrupted HTTP attempt must be refused.
        paused.requests--;
        paused.unknownUsage--;
        assertThrows(IllegalStateException.class,() -> s.start("first",true,SCOPE,paused));
        paused.requests++;
        paused.unknownUsage++;
        s.time += 20000;
        var continued = s.start("first",true,SCOPE,paused);
        assertThrows(IllegalStateException.class,() -> s.start("first",true,SCOPE,paused));
        assertEquals(2,s.requests.size());
        s.model = request -> {
            assertEquals(3,request.attempt());
            assertEquals(originalDeadline,request.deadline());
            assertTrue(continued.pause());
            return DONE;
        };
        assertThrows(IllegalStateException.class,s::run);
        Checkpoint last = s.persisted;
        first.cancel();
        assertSame(last,s.persisted);
        s.start("first",true,SCOPE,last);
        s.model = request -> {
            assertEquals(4,request.attempt());
            assertEquals(originalDeadline,request.deadline());
            assertFalse(request.tools());
            assertFalse(s.task.pause());
            return DONE;
        };
        assertEquals(ANSWER,s.run());
        assertEquals(4,s.requests.size());
        assertEquals(1,s.reads);
        assertEquals(2,s.task.stats().unknownUsage);
        assertEquals(210,s.task.stats().promptTokens);
        assertNull(s.persisted);
        assertThrows(IllegalStateException.class,() -> s.start("first",true,SCOPE,last));
    }

    @Test public void m9FreshAnalysisRequiresFreshPermissionAndCarriesNoEarlierEvidence() {
        Session s = new Session();
        AssistCoordinator prior = s.start("monday",true,SCOPE,null);
        s.model = request -> request.attempt()==1 ? calls(query(1)) : DONE;
        var preview = new AssistDecision(Kind.SHORTEN,"","","","",30,List.of(),List.of("e1"));
        assertEquals(preview,prior.run(body -> preview));
        assertEquals(Phase.PREVIEW,prior.phase());
        assertNull(s.persisted);
        prior.cancel();
        assertEquals(Phase.PREVIEW,prior.phase());
        assertFalse(prior.pause());
        assertThrows(IllegalStateException.class,s::run);
        var last = s.saves.get(s.saves.size()-1);
        assertThrows(IllegalStateException.class,() -> s.start("monday",true,SCOPE,last));
        s.time += 7 * 86400000L;
        String newScope = "dataset-A/day-8/grant-v2";
        s.valid = false;
        s.start("denied",true,newScope,null);
        assertThrows(IllegalStateException.class,s::run);
        assertEquals(2,s.requests.size());
        assertEquals(1,s.reads);
        s.valid = true;
        s.start("next-week",true,newScope,null);
        assertEquals(2,s.requests.size());
        assertTrue(s.task.stats().usedCallIds.isEmpty());
        assertEquals(0,s.task.stats().requests);
        int offset = s.events.size();
        s.model = request -> {
            assertEquals(1,request.attempt());
            assertEquals(s.time+45000L,request.deadline());
            assertTrue(request.summaries().isEmpty());
            assertTrue(request.history().isEmpty());
            return DONE;
        };
        var question = new AssistDecision(Kind.QUESTION,"这周可用几分钟？","","","",0,null,null);
        assertEquals(question,s.task.run(body -> question));
        assertEquals(Phase.WAITING,s.task.phase());
        assertEquals(3,s.requests.size());
        assertEquals(1,s.reads);
        assertEquals(1,s.events.get(offset).sequence());
        assertTrue(s.events.subList(offset,s.events.size()).stream().allMatch(e -> e.taskId().equals("next-week")));
        assertNull(s.persisted);
    }

    @Test public void m9RevocationOrDeadlineWhilePausingLeavesNoContinuation() {
        for (String failure : List.of("revoked","expired","unavailable")) {
            Session s = new Session();
            s.task = new AssistCoordinator("task",SCOPE,true,s,s,s,s::save,() -> {
                if (s.task.phase() != Phase.PAUSED) return true;
                if ("unavailable".equals(failure)) throw new IllegalStateException("合成数据源已关闭");
                if ("expired".equals(failure)) s.time = s.task.stats().deadline;
                return !"revoked".equals(failure);
            },s.events::add,null);
            s.model = request -> {
                if (request.attempt() == 1) return calls(query(1));
                assertTrue(s.task.pause());
                return DONE;
            };
            assertThrows(IllegalStateException.class,s::run);
            assertNull(s.persisted);
            assertEquals(Phase.FAILED,s.task.phase());
            assertEquals(2,s.requests.size());
            assertEquals(1,s.reads);
        }
    }
}
