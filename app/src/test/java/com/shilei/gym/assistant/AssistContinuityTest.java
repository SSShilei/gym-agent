package com.shilei.gym.assistant;

import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.coach.AssistProtocol;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.CoachFollow;
import com.shilei.gym.training.PlanFill;
import com.shilei.gym.training.Training;
import java.time.*;
import java.util.List;

import org.junit.Test;
import static org.junit.Assert.*;

/** The data arriving at a recreated page may be newer than the last rendered conversation. */
public class AssistContinuityTest {
    private static final Clock CLOCK=Clock.fixed(Instant.parse("2027-02-01T10:00:00Z"),ZoneOffset.UTC);
    private static final String DAY="2027-02-03";
    private final State state=new State();
    private final AssistSession session;
    private final String bench;

    public AssistContinuityTest(){
        Plan p=Training.editPlan(state,DAY);
        p.entries.add(Training.entry(state,"bench-press",3,60000,10,155));
        p.entries.add(Training.entry(state,"cable-row",3,20000,10,155));
        p.entries.add(Training.entry(state,"lateral-raise",3,5000,10,155));
        p.entries.add(Training.entry(state,"dumbbell-curl",3,8000,10,155));
        Training.applyPlan(state,p);
        bench=p.entries.get(0).id;
        session=new AssistSession(scope(),DAY);
        session.select(state,bench);
        session.message("周三 30 分钟","请核对预览");
        session.stage(session.propose(state,30,List.of(),List.of(),CLOCK));
    }

    private AssistSession.Scope scope(){ return AssistSession.Scope.of(state,7,CLOCK); }
    private AssistSession refresh(){ return session.refresh(state,scope(),CLOCK,false); }

    @Test public void mealRefreshRecomputesInsteadOfRebindingOldWriteAuthority() {
        var old=session.preview();
        state.meals.add(new Meal());
        state.version++;
        var refreshed=refresh();
        assertEquals(session.turns(),refreshed.turns());
        assertEquals(session.focus,refreshed.focus);
        assertEquals(old.summary(),refreshed.preview().summary());
        assertNotEquals(old.id(),refreshed.preview().id());
        assertThrows(IllegalArgumentException.class,()->CoachFollow.apply(state,old,true,CLOCK));
        assertEquals(1,state.plan(DAY).revision);
        assertTrue(state.local.isEmpty());
        var confirmed=refreshed.preview();
        CoachFollow.apply(state,confirmed,true,CLOCK);
        state.version++;
        var reopened=refreshed.refresh(state,scope(),CLOCK,true);
        assertNull(reopened.preview());
        assertEquals(session.turns(),reopened.turns());
        assertEquals(1,CoachFollow.reviews(state,CLOCK).size());
        assertTrue(CoachFollow.receipt(state,confirmed.id()).contains("修改已应用"));
        assertTrue(CoachFollow.undoAvailable(state,confirmed,CLOCK));
        CoachFollow.apply(state,confirmed,true,CLOCK);
        assertEquals(2,state.plan(DAY).revision);
    }

    @Test public void addedSetsGetFreshIdsAndUndoStillRequiresARecheckedPreview(){
        var fresh=new AssistSession(scope(),DAY);
        fresh.stage(fresh.propose(state,0,List.of(new CoachFollow.Edit(bench,4,null,null)),List.of(),CLOCK));
        String last=fresh.preview().plan().entries.get(0).sets.get(3).id;
        state.version++;
        var restored=fresh.refresh(state,scope(),CLOCK,false);
        assertNotEquals(last,restored.preview().plan().entries.get(0).sets.get(3).id);
        assertEquals(fresh.preview().summary(),restored.preview().summary());
    }

    @Test public void manualLoadCannotBeReplacedByStaleApprovalAndExplicitRerunKeepsIt(){
        var fill=new PlanFill.Draft(state,state.plan(DAY),bench);
        fill.fill(PlanFill.Field.WEIGHT,65000);
        fill.preview().apply(state);
        state.version++;
        var refreshed=refresh();
        assertTrue(refreshed.notice,refreshed.notice.contains("已改为 65 kg"));
        assertNull(refreshed.preview());
        assertTrue(refreshed.canRecalculate());
        assertThrows(IllegalArgumentException.class,()->CoachFollow.apply(state,session.preview(),true,CLOCK));
        assertTrue(state.local.isEmpty());
        refreshed.recalculate(state,CLOCK);
        assertFalse(refreshed.canRecalculate());
        assertEquals(2,state.plan(DAY).revision);
        assertEquals(30,refreshed.preview().minutes());
        CoachFollow.apply(state,refreshed.preview(),false,CLOCK);
        assertEquals(3,state.plan(DAY).revision);
        for(var r:state.plan(DAY).entries.get(0).sets)assertEquals(Integer.valueOf(65000),r.grams);
        assertTrue(state.sessions.isEmpty());
    }

    @Test public void changedDateEvidenceAndLocksNeverReauthorizeTheCandidate() {
        var tomorrow=Clock.offset(CLOCK,Duration.ofDays(1));
        assertNull(session.refresh(state,AssistSession.Scope.of(state,7,tomorrow),tomorrow,false).preview());
        var revoked=session.refresh(state,AssistSession.Scope.of(state,-1,CLOCK),CLOCK,false);
        assertTrue(revoked.turns().isEmpty());
        assertNull(revoked.preview());
        state.version++;
        Venue other=new Venue();
        other.active=true;
        state.venues.add(other);
        assertNull(refresh().preview());
        state.venues.clear();
        state.sessions.add(new Session());
        assertNull(refresh().preview());
        state.sessions.clear();
        state.startedDays.add(DAY);
        assertNull(refresh().preview());
        assertFalse(refresh().canRecalculate());
        state.dataset="new";
        assertTrue(refresh().turns().isEmpty());
        assertNull(refresh().preview());
    }

    @Test public void selectedEntryCannotFollowAnExerciseReplacementEvenIfItsIdWasRetained() {
        session.previous();
        state.version++;
        assertEquals(bench,refresh().focus);
        state.plan(DAY).entries.get(0).exerciseId="push-up";
        state.version++;
        assertNull(refresh().focus);
    }

    @Test public void singleWorkSetManualEditSurvivesAndCannotBeDroppedByAnEarlierResize(){
        var alternate=new AssistSession(scope(),DAY);
        alternate.stage(alternate.propose(state,0,List.of(new CoachFollow.Edit(bench,2,null,null)),List.of(),CLOCK));
        var edited=Training.editPlan(state,DAY);
        var last=edited.entries.get(0).sets.get(2);
        last.grams=65000;
        last.edited=true;
        Training.editManual(state,edited);
        state.version++;
        var resized=alternate.refresh(state,scope(),CLOCK,false);
        assertTrue(resized.notice,resized.canRecalculate());
        assertThrows(IllegalArgumentException.class,()->resized.recalculate(state,CLOCK));
        assertNull(resized.preview());
        var restored=refresh();
        assertTrue(restored.notice,restored.notice.contains("1/3 个工作组"));
        restored.recalculate(state,CLOCK);
        var kept=restored.preview().plan().entries.get(0).sets.get(2);
        assertEquals(last.id,kept.id);
        assertEquals(Integer.valueOf(65000),kept.grams);
        assertTrue(kept.edited);
    }

    @Test public void boundedTraceRejectsLateOrPrivateContentAndUsesRealSampleCounts(){
        var trace=new AssistViewModel.Trace();
        var protocol=new AssistProtocol(state,DAY,state.plan(DAY),bench,List.of(),"问",null,true,CLOCK);
        trace.begin("run");
        trace.accept(new AgentRunner.Event("run",1,1,"model.started","private-marker"));
        int sequence=2;
        for(var call:List.of(new AgentRunner.Call("a","training_overview","{}"),
                new AgentRunner.Call("b","entry_history","{\"ref\":\"e1\"}"))){
            var evidence=protocol.read(call);
            trace.accept(new AgentRunner.Event("run",1,sequence++,"tool.started",call.name()));
            var done=new AgentRunner.Event("run",1,sequence++,"tool.finished",call.name()+" · "+evidence.description());
            assertNotNull(trace.accept(done));
            assertNull(trace.accept(done));
        }
        assertTrue(trace.title().contains("已核对 2 项"));
        assertTrue(trace.details().contains("0 场可比训练"));
        assertTrue(trace.details().contains("0 场有效训练"));
        trace.accept(new AgentRunner.Event("run",2,6,"context.resumed","private-marker"));
        assertNull(trace.accept(new AgentRunner.Event("run",1,7,"tool.started","entry_history")));
        assertNull(trace.accept(new AgentRunner.Event("other",2,8,"tool.started","entry_history")));
        assertNull(trace.accept(new AgentRunner.Event("run",2,9,"answer.delta","private-marker")));
        trace.accept(new AgentRunner.Event("run",2,10,"tool.started","entry_history"));
        assertNull(trace.accept(new AgentRunner.Event("run",2,11,"tool.finished","entry_history · private-marker")));
        trace.ended("已取消");
        assertFalse(trace.details().contains("private-marker"));
        assertTrue(trace.details().contains("已取消"));
        assertTrue(trace.title().contains("已核对 2 项"));
        trace.begin("another");
        assertTrue(trace.details().isEmpty());
        assertFalse(trace.expanded);
    }
}
