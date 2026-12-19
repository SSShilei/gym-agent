package com.shilei.gym.stats;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.stats.TrainingStats.*;
import static org.junit.Assert.*;

import com.shilei.gym.body.Body;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Training;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.Test;

public class TrainingStatsTest {
    private final State state = new State();
    private final String first = "2026-12-31", last = "2027-01-01";
    private Report result() { return report(state, new Range(first, last), last); }

    private Session session(String day, long start) {
        Session w = new Session();
        w.day = day;
        w.startedAt = start;
        w.endedAt = start + 60000;
        w.phase = Phase.COMPLETED;
        w.snapshot = new Plan();
        w.snapshot.day = day;
        state.sessions.add(w);
        return w;
    }
    private Entry work(Session w, String id, Integer grams, int count) {
        Entry entry = Training.entry(state, id, 1, null, count, 10);
        SetRow row = entry.sets.get(0);
        row.status = Status.DONE;
        row.completedAt = w.startedAt + 1000;
        row.actualCount = count;
        row.actualGrams = grams;
        w.entries.add(entry);
        return entry;
    }

    @Test public void localEvidenceRespectsSampleCountAndExactWorkoutSelection() {
        Session a=session(first,1000), b=session(last,2500000), warm=session(last,4700000);
        a.endedAt=a.startedAt+40*60000;
        b.endedAt=0;
        work(a,"bench-press",60000,8);
        Entry entry=work(b,"bench-press",62500,8);
        work(warm,"bench-press",90000,10).sets.get(0).warmup=true;
        var today=LocalDate.parse(last);
        EvidenceView summary=EvidenceView.build(state,null,today);
        assertEquals(2,summary.workouts().size());
        assertEquals(2,summary.groups());
        assertEquals(1,summary.knownTimes());
        assertEquals(40d,summary.averageMinutes(),0);
        assertEquals(980000L,summary.amounts().get(0).gramReps());
        var strength=summary.strength().get(0);
        assertEquals(76,strength.first().kg(),1e-8);
        assertEquals(79.2,strength.last().kg(),0.05);
        assertEquals(4.2,strength.percent(),0.05);
        assertEquals(entry.sets.get(0).id,strength.last().source().setId());
        assertEquals(b.id,strength.last().source().sessionId());
        assertEquals(2,summary.primary().get(0).groups());
        assertTrue(summary.weights().isEmpty());
        work(session(last,4900000),"bench-press",70000,8);
        EvidenceView one=EvidenceView.build(state,b.id,today);
        assertEquals(1,one.workouts().size());
        assertEquals(500000L,one.amounts().get(0).gramReps());
        assertNull(one.averageMinutes());
        assertNull(one.strength().get(0).percent());
        assertEquals(0,EvidenceView.build(state,warm.id,today).groups());
        assertThrows(IllegalArgumentException.class,() -> EvidenceView.build(state,"removed",today));
        assertThrows(UnsupportedOperationException.class,() -> summary.workouts().clear());
        for (int i=0;i<20;i++) {
            assertEquals(one,EvidenceView.build(state,b.id,today));
            assertEquals(0,state.version);
            assertTrue(state.local.isEmpty());
        }
    }

    @Test public void gapsGoalsAndMissingLoadsStayDistinctAcrossRangeChanges() {
        Session w=session(first,1000);
        work(w,"bench-press",null,8);
        work(w,"dumbbell-bench",13000,10);
        work(w,"plank",null,60);
        work(w,"bench-press",60000,10).supersetId="linked";
        work(w,"bench-press",62000,10).sets.get(0).dropId="drop";
        Body.save(state,Body.create("体重",first,BigDecimal.valueOf(73),1000));
        Body.save(state,Body.create("体重",first,BigDecimal.valueOf(72.5),2000));
        Body.save(state,Body.create("体重","2027-01-02",BigDecimal.valueOf(72.3),3000));
        Goal g=new Goal(); g.day=first; g.weightGrams=70000; state.goals.add(g);
        Goal next=new Goal(); next.day=last; next.weightGrams=69000; state.goals.add(next);
        EvidenceView data=EvidenceView.build(state,null,LocalDate.parse("2027-01-02"));
        assertEquals(60,data.seconds());
        assertEquals(1,data.amounts().stream().filter(a -> a.load()==Load.TOTAL).findFirst().get().missing());
        assertTrue(data.strength().isEmpty());
        assertEquals(130000L,data.amounts().stream().filter(a -> a.load()==Load.EACH).findFirst().get().gramReps());
        assertEquals(Integer.valueOf(72500),data.weights().get(25).grams());
        assertEquals(Integer.valueOf(70000),data.weights().get(25).target());
        assertNull(data.weights().get(26).grams());
        assertEquals(Integer.valueOf(69000),data.weights().get(26).target());
        assertNull(data.weights().get(24).target());
        assertEquals(2,data.secondary().size());
        assertEquals(4,data.primary().get(0).groups());
    }

    @Test public void rollingBarsCrossYearBoundaryAndMatchVisibleSessions() {
        work(session(first,1000),"bench-press",60000,8);
        work(session(last,2000),"bench-press",62000,8);
        LocalDate end=LocalDate.parse(last);
        var daily=buckets(result(),end,false);
        assertEquals(7,daily.size());
        assertEquals(1,daily.get(5).groups());
        assertEquals(first,daily.get(5).range().start());
        assertEquals(1,daily.get(6).groups());
        var weeks=buckets(result(),end,true);
        assertEquals(4,weeks.size());
        assertEquals(2,weeks.get(3).groups());
        assertTrue(weeks.get(3).range().contains(first));
        assertTrue(weeks.get(3).range().contains(last));
        assertEquals(end.minusDays(6).toString(),Period.SEVEN.range(end).start());
    }

    @Test public void plannedAndPerformedWorkKeepDistinctCountsAndPartialVolume() {
        Session w = session(first, 1000);
        Entry entry = Training.entry(state, "bench-press", 6, 50000, 8, 90);
        w.entries.add(entry);
        w.snapshot.entries.add(Training.entry(state, "bench-press", 6, 50000, 8, 90));
        for (int i = 0; i < 4; i++) {
            SetRow row = entry.sets.get(i);
            row.status = Status.DONE;
            row.actualCount = 8;
            row.actualGrams = i == 3 ? null : 50000;
        }
        entry.sets.get(0).warmup = true;
        entry.sets.get(1).dropId = entry.sets.get(2).dropId = "pair";
        entry.sets.get(4).status = Status.SKIPPED;
        assertEquals(6, plannedGroups(w.snapshot));
        assertEquals(2, completedGroups(w));
        Volume performed = volume(entry);
        assertEquals(2, performed.known);
        assertEquals(1, performed.missing);
        assertEquals(800000L, performed.gramReps);
        assertNull(performed.value(Key.of(entry)));
    }

    @Test public void crossingMidnightAndDropParentsRemainInStartDayAndOwnEntries() {
        Session w = session(first, java.time.Instant.parse("2026-12-31T23:59:40Z").toEpochMilli());
        work(w,"bench-press",100000,1).sets.get(0).warmup = true;
        work(w,"bench-press",100000,1).sets.get(0).status = Status.SKIPPED;
        Entry drop = work(w,"bench-press",90000,1);
        drop.sets.get(0).dropId = "d";
        SetRow leg = work(w,"bench-press",40000,8).sets.get(0);
        leg.dropId = "d";
        drop.sets.add(leg);
        w.entries.remove(w.entries.size()-1);
        work(w,"bench-press",50000,6).sets.get(0).dropId = "d";
        Entry ordinary = work(w,"bench-press",60000,10);
        work(w,"bench-press",85000,11);
        work(w,"dumbbell-bench",12000,10);
        work(w,"plank",null,45);
        work(w,"push-up",null,12);
        work(w,"pull-up",5000,5);
        work(w,"assisted-pull-up",10000,10);
        Report r = result();
        assertEquals(9, r.groups);
        assertEquals(r.groups, completedGroups(w));
        assertEquals(410000L, volume(drop).gramReps);
        assertEquals(1,r.sessions);
        assertEquals(60000,r.millis);
        assertEquals(Integer.valueOf(9),r.heat.get(first));
        assertFalse(r.heat.containsKey(last));
        assertEquals(2245000, r.volumes.get(Load.TOTAL).gramReps);
        assertEquals(120000, r.volumes.get(Load.EACH).gramReps);
        assertEquals(25000, r.volumes.get(Load.EXTRA).gramReps);
        assertEquals(100000, r.volumes.get(Load.ASSISTED).gramReps);
        assertEquals(12, r.volumes.get(Load.BODY).reps);
        assertEquals(45, r.seconds);
        assertEquals(Integer.valueOf(6),r.muscles.get("胸部"));
        assertEquals(9,r.muscles.values().stream().mapToInt(i -> i).sum());
        Sample point = r.series.get(Key.of(ordinary)).get(0);
        assertEquals(4,point.groups);
        assertEquals(80, point.estimate.kg(), 1e-9);
        assertEquals(ordinary.sets.get(0).id, point.estimate.source().setId());
        assertNull(point.estimate.relative());
        assertTrue(r.records.isEmpty());
    }

    @Test public void sourceMeasurementsArePriorAndChangesUseOnlyLastDailyValue() {
        Session w = session(first, 9000);
        Entry e = work(w,"bench-press",70000,1);
        Body.save(state, Body.create("体重", first, BigDecimal.valueOf(70), 8999));
        Body.save(state, Body.create("体重", first, BigDecimal.valueOf(80), 9001));
        Body.save(state, Body.create("体重", last, BigDecimal.valueOf(75), 9800));
        Report r = result();
        Strength estimate = r.series.get(Key.of(e)).get(0).estimate;
        assertEquals(70,estimate.kg(),0);
        assertEquals(1.0,estimate.relative(),0);
        assertEquals(first,estimate.measuredDay());
        assertEquals(80000,r.changes.get("体重").first().value);
        assertEquals(75000,r.changes.get("体重").last().value);
        state.measurements.remove(0);
        assertNull(result().series.get(Key.of(e)).get(0).estimate.relative());
    }

    @Test public void poundsOnlyChangeLabelsAndDoNotMergePersonalRecordsOrDoubleHandLoads() {
        work(session(first,1),"bench-press",59999,8);
        var next=session(last,100000);
        work(next,"bench-press",60000,8);
        var hand=work(next,"bench-press",11340,10);
        hand.load=Load.EACH;
        var kg=result();
        var lb=report(state,new Range(first,last),last,null,com.shilei.gym.training.MassUnit.LB);
        assertEquals(1,kg.records.size());
        assertEquals(1,lb.records.size());
        assertEquals(kg.records.get(0).source(),lb.records.get(0).source());
        assertTrue(lb.records.get(0).title().contains("132.28 lb"));
        assertEquals(113400L,lb.volumes.get(Load.EACH).gramReps);
        assertEquals(kg.volumes.get(Load.TOTAL).gramReps,lb.volumes.get(Load.TOTAL).gramReps);
    }

    @Test public void prDeduplicationCorrectionAndDeletionRebuildAcrossWindows() {
        Session prior = session("2026-12-30",1);
        work(prior,"bench-press",60000,8);
        work(prior,"plank",null,30);
        work(prior,"assisted-pull-up",20000,8);
        Session now = session(first, 100000);
        work(now,"bench-press",60000,8);
        work(now,"assisted-pull-up",30000,8);
        work(now,"plank",null,32);
        Entry e = work(now,"bench-press",60000,9);
        work(now,"bench-press",60000,9);
        assertEquals(2,result().records.size());
        Training.correct(state, now.id, e.sets.get(0).id, 70000, 5);
        assertEquals(3,result().records.size());
        Training.deleteHistory(state, prior.id);
        assertTrue(result().records.isEmpty());
        assertEquals(1,result().achievements.size());
        Training.deleteHistory(state, now.id);
        assertTrue(result().series.isEmpty());
        assertTrue(result().achievements.isEmpty());
    }

    @Test public void invalidDurationsPartialLoadsAndUnsupportedSessionsAreExplicit() {
        Session w = session(first, 9000);
        w.endedAt = 100;
        Entry e = work(w,"bench-press",null,10);
        work(w,"bench-press",50000,5).supersetId = "A";
        Entry other = work(w,"bench-press",30000,1);
        other.load = Load.EACH;
        work(session(last,9200),"bench-press",70000,1).sets.get(0).warmup = true;
        Session abandoned = session(last,9400);
        work(abandoned,"bench-press",80000,1);
        abandoned.phase = Phase.ABANDONED;
        Report r = result();
        assertEquals(1,r.sessions);
        assertEquals(1,r.unknownDurations);
        assertEquals(1,r.volumes.get(Load.TOTAL).missing);
        assertEquals(2,r.series.size());
        assertNull(r.series.get(Key.of(e)).get(0).estimate);
        assertNull(r.series.get(Key.of(e)).get(0).volume.value(Key.of(e)));
    }

    @Test public void multipleSessionsAndPlanDenominatorCountOnlyLinkedDays() {
        Session w = session(first,1);
        work(w,"push-up",null,10);
        state.plans.add(w.snapshot);
        Session second = session(first,90000);
        second.snapshot.source = "split-free";
        work(second,"push-up",null,12);
        state.plans.add(Training.editPlan(state,last));
        Report r = report(state,new Range(first,last),first);
        assertEquals(2,r.sessions);
        assertEquals(1,r.heat.size());
        assertEquals(1,r.free);
        assertEquals(1,r.due);
        assertEquals(1,r.completed);
        assertEquals(2,result().due);
        Training.deleteHistory(state,w.id);
        assertEquals(0,result().completed);
    }

    @Test public void periodBoundsIncludeLeapDaysAndWeekAcrossYears() {
        assertEquals(new Range("2024-02-01","2024-02-29"),Period.MONTH.range(LocalDate.of(2024,2,10)));
        assertEquals(new Range("2026-12-28","2027-01-03"),Period.WEEK.range(LocalDate.parse(last)));
        assertEquals(new Range("2026-12-05",last),Period.FOUR.range(LocalDate.parse(last)));
    }
}
