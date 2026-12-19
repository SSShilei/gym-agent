package com.shilei.gym.agent;

import com.shilei.gym.agent.AgentRunner.*;
import com.shilei.gym.agent.AssistCoordinator.Phase;
import org.junit.Test;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import static org.junit.Assert.*;

/** Synthetic clock, tool and model. A foreground loss is sticky for the active run. */
public class ForegroundBoundaryTest implements Model, Tools, Clock {
    private static final String MARKER = "SYNTHETIC_PRIVATE_912";
    private static final Reply END = new Reply("answer",List.of(),null);
    private static final Call HISTORY = new Call("h","entry_history",MARKER);
    private static final Call SUMMARY = new Call("s","training_overview",MARKER);
    private static final AssistDecision ANSWER = new AssistDecision(AssistDecision.Kind.ANSWER,
            "已核对","","","",0,null,null);
    private final List<Request> http = new ArrayList<>();
    private final List<Event> events = new ArrayList<>();
    private long time = 500;
    private boolean visible = true, leaveOnRead, leaveDuringRetry;
    private int reads;
    private Checkpoint saved;
    private Function<Request,Reply> reply = r -> END;

    public long now() { return time; }
    public void pause(int ms) { time += ms; if (leaveDuringRetry) visible = false; }
    public boolean foreground() { return visible; }
    public void cancel() {}
    public int estimate(Request r) { return 800; }
    public Reply complete(Request r, Runnable guard, Consumer<String> delta) {
        assertTrue(visible);
        http.add(r);
        return reply.apply(r);
    }
    public void validate(Call c) {}
    public boolean recoveryTag(String tag) { return "history:e1".equals(tag); }
    public Evidence read(Call c) {
        assertTrue(visible);
        reads++;
        if (leaveOnRead) visible = false;
        String message = c == HISTORY ? "近 28 天 · 0 场可比训练" : MARKER;
        return new Evidence(MARKER,"history:e1",message);
    }
    private AssistCoordinator create(Checkpoint cp) {
        return new AssistCoordinator("run","frozen",true,this,this,this,
                c -> saved=c,()->true,events::add,cp);
    }
    private AgentRunner<String> legacy(Checkpoint cp) {
        return new AgentRunner<>("daily","frozen",Limits.DEFAULT,this,this,this,
                c -> saved=c,()->true,events::add,cp);
    }
    private static Reply batch(Call... calls) { return new Reply("",List.of(calls),null); }

    @Test public void s8NoDispatchOnStaleTicketOrAfterBackoffOrCorrection() {
        visible=false;
        assertThrows(Background.class,()->create(null).run(s -> ANSWER));
        assertTrue(http.isEmpty());
        visible=true;
        leaveDuringRetry=true;
        reply = r -> { throw new TransientFailure(); };
        assertThrows(Background.class,()->create(null).run(s -> ANSWER));
        assertEquals(1,http.size());
        visible=true;
        reply = r -> END;
        assertThrows(Background.class,()->create(null).run(s -> {
            visible=false;
            throw new Invalid();
        }));
        assertEquals(2,http.size());
        assertNull(saved);
    }

    @Test public void s8CompletedExchangePausesAndOnlyAnExplicitResumeCanUseTheRemainder() {
        var run = create(null);
        reply = r -> batch(HISTORY);
        leaveOnRead=true;
        assertThrows(Background.class,()->run.run(s -> ANSWER));
        assertEquals(Phase.PAUSED,run.phase());
        assertEquals(1,saved.completedRounds);
        assertEquals(1,saved.calls);
        assertEquals(1,saved.requests);
        long deadline = saved.deadline;
        visible=true;
        time+=20000;
        var resumed = create(saved);
        assertEquals(1,http.size());
        reply = r -> END;
        assertEquals(ANSWER,resumed.run(s -> ANSWER));
        assertEquals(2,http.get(1).attempt());
        assertEquals(deadline,http.get(1).deadline());
        assertEquals(1,reads);
        assertNull(saved);
        for (int i=0;i<events.size();i++) assertEquals(i+1,events.get(i).sequence());
    }

    @Test public void s8NoFurtherEvidenceFromInFlightReplyOrInterruptedBatch() {
        reply = r -> { visible=false; return batch(SUMMARY); };
        var first = create(null);
        assertThrows(Background.class,()->first.run(s -> ANSWER));
        assertEquals(Phase.FAILED,first.phase());
        assertEquals(0,reads);
        visible=true;
        leaveOnRead=true;
        reply = r -> batch(HISTORY,SUMMARY);
        assertThrows(Background.class,()->create(null).run(s -> ANSWER));
        assertEquals(1,reads);
        assertEquals(1,events.stream().filter(e -> e.type().equals("tool.finished")).count());
        assertNull(saved);
    }

    @Test public void s8LegacyPlanningPreservesOnlyValidCheckpointsAndRetrySpend() {
        leaveDuringRetry=true;
        reply = r -> {
            if (r.attempt()==1) return batch(HISTORY);
            throw new TransientFailure();
        };
        assertThrows(Background.class,()->legacy(null).run(s -> s));
        assertTrue(saved.retried);
        assertEquals(2,saved.requests);
        long deadline = saved.deadline;
        visible=true;
        time+=1000;
        var resumed = legacy(saved);
        assertEquals(2,http.size());
        assertThrows(IllegalStateException.class,()->resumed.run(s -> s));
        assertEquals(3,http.size());
        assertEquals(deadline,http.get(2).deadline());
        assertNull(saved);
    }

    @Test public void s5EventsUseRegisteredToolNamesAndOnlyAllowlistedEvidence() {
        reply = r -> r.attempt()==1 ? batch(HISTORY,SUMMARY,new Call("other",MARKER,MARKER)) : END;
        assertEquals(ANSWER,create(null).run(s -> ANSWER));
        assertFalse(events.toString().contains(MARKER));
        assertEquals(List.of("entry_history","training_overview","限定查询"),
                events.stream().filter(e -> e.type().equals("tool.started")).map(Event::text).toList());
        assertEquals(List.of("entry_history · 近 28 天 · 0 场可比训练",
                        "training_overview · 已汇总近 28 天训练","限定查询 · 已核对"),
                events.stream().filter(e -> e.type().equals("tool.finished")).map(Event::text).toList());
    }
}
