package com.shilei.gym.agent;

import static com.shilei.gym.agent.AgentRunner.*;
import static org.junit.Assert.*;
import org.junit.Test;
import java.util.*;
import java.util.function.*;

public class AgentRunnerTest {
    private static final Reply END = new Reply("ok", Collections.emptyList(), new Usage(25, 10, 5, 20));
    private static Reply batch(String... ids) {
        List<Call> calls = new ArrayList<>();
        for (String id : ids) calls.add(new Call(id, "query", "{}"));
        return new Reply("", calls, null);
    }

    private static final class Harness implements Clock, Model, Tools {
        long time = 100;
        boolean valid = true, huge, cancelled;
        int reads;
        List<Request> requests = new ArrayList<>();
        List<Event> events = new ArrayList<>();
        Function<Request, Reply> respond = request -> END;
        Consumer<String> delayed;
        AgentRunner<String> runner;
        @Override public long now() { return time; }
        @Override public void pause(int ms) { time += ms; }
        @Override public int estimate(Request r) { return huge && !r.history().isEmpty() ? 6600 : 1500; }
        @Override public Reply complete(Request request, Runnable guard, Consumer<String> delta) {
            requests.add(request);
            delayed = delta;
            return respond.apply(request);
        }
        @Override public void cancel() { cancelled = true; }
        @Override public void validate(Call c) { if (!"query".equals(c.name())) throw new Invalid(); }
        @Override public Evidence read(Call c) {
            reads++;
            return new Evidence("result", "summary", "查到一条");
        }
        AgentRunner<String> create(Limits limits, Checkpoint cp) {
            return runner = new AgentRunner<>("task", "bound", limits, this, this, this, c -> {},
                    () -> valid, events::add, cp);
        }
        String run() { return runner.run(text -> text); }
    }

    @Test public void oneRequestCannotUseToolOrRetry() {
        Harness h = new Harness();
        h.create(Limits.SINGLE, null);
        h.respond = req -> batch("a");
        assertThrows(IllegalStateException.class, h::run);
        assertEquals(0, h.reads);
        assertFalse(h.requests.get(0).tools());
        h.create(Limits.SINGLE, null);
        h.respond = req -> { throw new TransientFailure(); };
        assertThrows(IllegalStateException.class, h::run);
        assertEquals(2, h.requests.size());
    }

    @Test public void lastRequestReservedAndDuplicateReadCounts() {
        Harness h = new Harness();
        h.create(Limits.DEFAULT, null);
        h.respond = req -> batch("q" + req.attempt());
        assertThrows(IllegalStateException.class, h::run);
        assertEquals(4, h.requests.size());
        assertFalse(h.requests.get(3).tools());
        assertEquals(3, h.runner.stats().calls);
        assertEquals(1, h.reads);
    }

    @Test public void firstRetryConsumesOneOfFour() {
        Harness h = new Harness();
        h.create(Limits.DEFAULT, null);
        h.respond = req -> {
            if (req.attempt() == 1) throw new TransientFailure();
            if (req.attempt() < 4) return batch("q" + req.attempt());
            assertFalse(req.tools());
            return END;
        };
        assertEquals("ok", h.run());
        assertEquals(2, h.runner.stats().rounds);
        assertEquals(3, h.runner.stats().unknownUsage);
        assertEquals(25, h.runner.stats().promptTokens);
        assertEquals(5, h.runner.stats().cacheHitTokens);
    }

    @Test public void oversizedOrDuplicateOrInvalidBatchNeverPartiallyRuns() {
        Harness h = new Harness();
        h.create(Limits.DEFAULT, null);
        h.respond = req -> batch("a","b","c","d","e","f","g");
        assertThrows(IllegalStateException.class, h::run);
        h.create(Limits.DEFAULT, null);
        h.respond = req -> batch("a","a");
        assertThrows(Invalid.class, h::run);
        assertEquals(2, h.runner.stats().requests);
        h.create(Limits.DEFAULT, null);
        h.respond = req -> new Reply("", Arrays.asList(
                new Call("a","query","{}"), new Call("b","delete","{}")), null);
        assertThrows(Invalid.class, h::run);
        assertEquals(0, h.reads);
    }

    @Test public void compactionKeepsOnlyCompleteResults() {
        Harness h = new Harness();
        h.create(Limits.DEFAULT, null);
        h.huge = true;
        h.respond = req -> req.attempt() == 1 ? batch("1") : END;
        h.run();
        Request next = h.requests.get(1);
        assertTrue(next.history().isEmpty());
        assertEquals(Collections.singletonList("summary"), next.summaries());
        assertEquals(1, h.runner.stats().compactions);
        assertTrue(h.events.stream().anyMatch(e -> e.type().equals("context.compaction.finished")));
    }

    @Test public void resumeKeepsSpendingAndDeadlineAndDoesNotReplay() {
        Harness h = new Harness();
        h.create(Limits.DEFAULT, null);
        h.respond = req -> req.attempt() == 1 ? batch("1") : END;
        h.run();
        Checkpoint saved = h.runner.stats();
        long deadline = saved.deadline;
        h.requests.clear();
        h.create(Limits.DEFAULT, saved);
        h.run();
        assertEquals(3, h.requests.get(0).attempt());
        assertEquals(deadline, h.requests.get(0).deadline());
        assertEquals(1, h.reads);
        assertTrue(h.requests.get(0).history().isEmpty());
        h.time = deadline + 1;
        h.create(Limits.DEFAULT, saved);
        assertThrows(IllegalStateException.class, h::run);
        saved.binding = "different authorization";
        assertThrows(IllegalStateException.class, () -> h.create(Limits.DEFAULT, saved));
    }

    @Test public void cancellationTimeoutAndRevocationDropLateEvents() {
        Harness h = new Harness();
        h.create(Limits.DEFAULT, null);
        h.respond = request -> { h.runner.cancel(); return batch("1"); };
        assertThrows(IllegalStateException.class, h::run);
        assertTrue(h.cancelled);
        int before = h.events.size();
        h.delayed.accept("secret");
        assertEquals(before, h.events.size());
        h.create(Limits.DEFAULT, null);
        h.respond = request -> { h.time += 45000; return END; };
        assertThrows(IllegalStateException.class, h::run);
        h.create(Limits.DEFAULT, null);
        h.respond = request -> { h.valid = false; return batch("2"); };
        assertThrows(IllegalStateException.class, h::run);
        assertEquals(0, h.reads);
    }

    @Test public void resumedRunCannotReuseConsumedToolIdOrRetry() {
        Harness h = new Harness();
        h.create(Limits.DEFAULT, null);
        h.respond = req -> req.attempt() == 1 ? batch("used") : END;
        h.run();
        Checkpoint previous = h.runner.stats();
        previous.retried = true;
        h.create(Limits.DEFAULT, previous);
        h.respond = req -> req.attempt() == 3 ? batch("used") : END;
        h.run();
        assertEquals(1, h.reads);
        assertTrue(previous.corrected);
        assertEquals(4, previous.requests);
        assertTrue(previous.retried);
    }

    @Test public void temporaryOrUnsubstantiatedPreferenceIsIgnored() {
        PreferenceRules.Value v = new PreferenceRules.Value("weekdays", 30);
        assertTrue(PreferenceRules.verify("以后工作日都按半小时安排", v, Collections.emptyList()).isPresent());
        for (String instruction : Arrays.asList("今天只有30分钟", "以后工作日都按45分钟", "以后周末按半小时", "以后工作日不要限制30分钟"))
            assertFalse(PreferenceRules.verify(instruction, v, Collections.emptyList()).isPresent());
        assertFalse(PreferenceRules.verify("以后工作日都按半小时安排", v, Collections.singletonList(v)).isPresent());
    }
    @Test public void expandedBudgetAndFallbackDoNotChangeAnActiveRun() {
        RoutingPolicy routes = new RoutingPolicy();
        RoutingPolicy.Task task = RoutingPolicy.Task.ALTERNATIVE_HISTORY;
        RoutingPolicy.Rule baseline = routes.select(task);
        RoutingPolicy.Rule trial = new RoutingPolicy.Rule("trial", task,
                new Limits("trial", 5, 4, 8, 45, 6000), baseline.version());
        routes.enable(trial);
        Harness h = new Harness();
        h.create(routes.select(task).limits(), null);
        h.respond = req -> {
            if (req.attempt() == 1) routes.rollback(task);
            return req.tools() ? batch("call-" + req.attempt()) : END;
        };
        h.run();
        assertEquals(5, h.runner.stats().requests);
        assertEquals(trial, routes.resolve(task, "trial"));
        h.create(routes.select(task).limits(), null);
        h.run();
        assertEquals(4, h.runner.stats().requests);
        assertEquals(baseline, routes.select(task));
        assertThrows(IllegalStateException.class, () -> routes.resolve(RoutingPolicy.Task.REVIEW, "trial"));
    }
}
