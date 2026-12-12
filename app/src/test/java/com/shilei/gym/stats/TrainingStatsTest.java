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
