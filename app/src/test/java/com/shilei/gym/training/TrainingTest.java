package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.Training.*;
import static org.junit.Assert.*;

import com.google.gson.Gson;
import com.shilei.gym.data.State;
import org.junit.Test;
import java.time.Instant;
import java.util.*;

public class TrainingTest {
    private final State state = new State();
    private static final String DAY = "2026-05-02";
    private static final long WALL = Instant.parse("2026-05-02T15:58:00Z").toEpochMilli();
    private static final Time BEFORE = at(0);
    private static final Time AFTER = at(240);

    private static Time at(int seconds) {
        return new Time(WALL + seconds * 1000L, 1000000 + seconds * 1000L, 1, "Asia/Shanghai");
    }

    private Plan plan() {
        Plan p = editPlan(state, DAY);
        p.entries.add(entry(state, "bench-press", 2, 30000, 8, 90));
        p.entries.add(entry(state, "bench-press", 2, 40000, 10, 90));
        return applyPlan(state, p);
    }

    private static void fails(Runnable call) {
        assertThrows(IllegalArgumentException.class, call::run);
    }

    @Test public void repairDisabledGearOneEntryAtATimeButNeverStartInvalidPlan() {
        plan();
        Profile p = profile(state);
        for (Gear g : p.gear) if ("杠铃".equals(g.name)) g.enabled = false;
        saveProfile(state, p);
        Plan partial = editPlan(state, DAY);
        partial.entries.set(0, entry(state, "push-up", 2, null, 8, 60));
        fails(() -> applyPlan(state, partial));
        Plan saved = editManual(state, partial);
        fails(() -> start(state, saved, BEFORE));
        Plan repaired = editPlan(state, DAY);
        repaired.entries.remove(1);
        assertNotNull(start(state, editManual(state, repaired), BEFORE));
    }

    @Test public void librarySupportsCombinedFiltersAndDoesNotExposeMutableSeeds() {
        List<Exercise> exercises = exercises(state);
        assertEquals(60, exercises.size());
        Set<String> ids = new HashSet<>();
        for (Exercise e : exercises) {
            assertTrue(ids.add(e.id));
            assertFalse(e.instructions.isEmpty());
        }
        Exercise e = search(state, "倒蹬", "腿部", "固定器械").get(0);
        assertEquals("leg-press", e.id);
        e.name = "测试";
        assertEquals("腿举", State.require(exercises(state), e.id).name);
        assertTrue(search(state, "倒蹬", "胸部", "固定器械").isEmpty());
        fails(() -> saveExercise(state, e));
        Exercise custom = new Exercise();
        custom.equipment = "徒手";
        custom.muscle = "核心";
        custom.load = Load.BODY;
        custom.name = "测试动作";
        saveExercise(state, custom);
        assertEquals(1, search(state, "测试", "", "").size());
        custom.enabled = false;
        saveExercise(state, custom);
        assertTrue(search(state, "测试", "", "").isEmpty());
        fails(() -> saveExercise(state, custom));
        validateBackup(state);
    }

    @Test public void staleRevisionsInvalidRowsAndUnavailableGearCannotStartOrOverwrite() {
        Plan p = plan();
        Plan edited = editPlan(state, DAY);
        Collections.swap(edited.entries, 0, 1);
        Plan next = applyPlan(state, edited);
        assertEquals(p.entries.get(1).id, next.entries.get(0).id);
        assertEquals(2, next.revision);
        fails(() -> start(state, p, BEFORE));
        fails(() -> applyPlan(state, edited));
        assertNull(state.active());
        Plan invalid = editPlan(state, DAY);
        invalid.entries.get(1).sets.get(0).count = 0;
        fails(() -> applyPlan(state, invalid));
        assertEquals(2, state.plan(DAY).revision);
        Profile gear = profile(state);
        TrainingChecks.gear(gear, "杠铃").enabled = false;
        saveProfile(state, gear);
        assertTrue(search(state, "", "", "杠铃").isEmpty());
        fails(() -> start(state, next, BEFORE));
        validateBackup(state); // old plan remains storable
    }

    @Test public void warmupsClampRoundDownDeduplicateAndPreserveEditedRows() {
        Entry e = entry(state, "bench-press", 1, 30000, 10, 90);
        warmup(state, e);
        assertEquals(Integer.valueOf(20000), e.sets.get(0).grams);
        assertEquals(Integer.valueOf(22500), e.sets.get(1).grams);
        SetRow first = e.sets.get(0), second = e.sets.get(1);
        first.edited = true;
        second.status = Status.SKIPPED;
        e.sets.get(2).grams = 40000;
        warmup(state, e);
        assertSame(first, e.sets.get(0));
        assertSame(second, e.sets.get(1));
        assertEquals(Integer.valueOf(30000), e.sets.get(2).grams);
        Profile p = profile(state);
        Gear bar = TrainingChecks.gear(p, "杠铃");
        bar.levels = Arrays.asList(30000, 20000, 20000, 25000, 50000);
        p.warmupPercent = Arrays.asList(20, 50, 50, 91);
        saveProfile(state, p);
        Entry flat = entry(state, "bench-press", 1, 30000, 8, 30);
        warmup(state, flat);
        assertEquals(3, flat.sets.size());
        assertEquals(Integer.valueOf(20000), flat.sets.get(0).grams);
        assertEquals(Integer.valueOf(25000), flat.sets.get(1).grams);
        flat.sets.get(2).grams = 20000;
        warmup(state, flat);
        assertEquals(1, flat.sets.size());
        for (Entry skip : Arrays.asList(entry(state, "bench-press", 1, null, 8, 30),
                entry(state, "bench-press", 1, 0, 8, 30),
                entry(state, "push-up", 1, null, 8, 30),
                entry(state, "assisted-pull-up", 1, 50000, 8, 30))) {
            warmup(state, skip);
            assertEquals(1, skip.sets.size());
        }
    }

    @Test public void estimateIncludesWarmupsAndMaxOfRestAndTransitionButNotFinalRest() {
        Plan p = editPlan(state, DAY);
        Entry e = entry(state, "bench-press", 1, 30000, 10, 30);
        e.sets.add(0, target(20000, 4, 10, true));
        p.entries.add(e);
        p.entries.add(entry(state, "plank", 1, null, 40, 500));
        assertEquals(12 + 10 + 30 + 45 + 40, estimateSeconds(state, p));
        e.sets.get(1).restSeconds = 60;
        assertEquals(12 + 10 + 30 + 60 + 40, estimateSeconds(state, p));
    }

    @Test public void swapDuringRestSurvivesSerializationAndRejectsOldCallback() {
        Plan plan = plan();
        Session w = start(state, plan, BEFORE);
        assertSame(w, start(state, plan, BEFORE));
        Entry first = w.entries.get(0);
        Entry second = w.entries.get(1);
        SetRow done = second.sets.get(0), moved = second.sets.get(1);
        complete(state, w.id, done.id, 41000, 9, BEFORE);
        addSet(state, w.id, second.id, target(20000, 5, 15, true));
        Entry replacement = swap(state, w.id, second.id, "plank", 45);
        assertSame(first, w.entries.get(0));
        assertEquals("bench-press", second.exerciseId);
        assertEquals(Integer.valueOf(41000), done.actualGrams);
        assertEquals(Status.SKIPPED, second.sets.get(1).status);
        assertEquals(moved.sourceId, replacement.sets.get(0).sourceId);
        assertNotEquals(moved.id, replacement.sets.get(0).id);
        assertNull(replacement.sets.get(0).grams);
        assertTrue(replacement.timed);
        assertEquals(Integer.valueOf(45), replacement.sets.get(0).count);
        fails(() -> complete(state, w.id, moved.id, 10000, 7, BEFORE));
        fails(() -> complete(state, w.id, replacement.sets.get(0).id, 0, 45, BEFORE));
        assertEquals(75, remaining(w.rest, at(15)));
        deletePlan(state, DAY);
        State restored = new Gson().fromJson(new Gson().toJson(state), State.class);
        assertEquals(w.id, restored.active().id);
        assertEquals(60, remaining(restored.active().rest, at(30)));
        complete(restored, w.id, replacement.sets.get(0).id, null, 43, at(90));
        fails(() -> finish(restored, w.id, false, AFTER));
        Session finished = finish(restored, w.id, true, AFTER);
        assertSame(finished, finish(restored, w.id, true, AFTER));
        assertNull(restored.active());
        assertEquals(1, history(restored).size());
        assertEquals(DAY, finished.day);
        assertEquals(2, finished.snapshot.entries.get(1).sets.size());
        assertEquals(3, finished.entries.size());
        validateBackup(restored);
        long rev = finished.revision;
        correct(restored, w.id, done.id, 42000, 8);
        assertEquals(rev + 1, finished.revision);
        assertEquals(Integer.valueOf(42000), finished.entries.get(1).sets.get(0).actualGrams);
        assertEquals(Integer.valueOf(40000), finished.snapshot.entries.get(1).sets.get(0).grams);
        Plan copy = copyLast(restored, "2026-05-03");
        assertNotEquals(finished.id, copy.id);
        assertEquals(3, copy.entries.size());
        assertEquals(Status.PENDING, copy.entries.get(0).sets.get(0).status);
        SetRow copied = copy.entries.get(1).sets.get(0);
        assertNotEquals(done.id, copied.id);
        assertEquals(Status.PENDING, copied.status);
        assertEquals(Integer.valueOf(40000), copied.grams);
        assertNull(copied.actualGrams);
        assertNull(copied.sourceId);
        deleteHistory(restored, w.id);
        assertTrue(history(restored).isEmpty());
        assertNotNull(restored.local("started", DAY));
    }

    @Test public void clockUsesElapsedWithinBootAndClampedWallClockAfterReboot() {
        Session w = start(state, plan(), BEFORE);
        String id = w.entries.get(0).sets.get(0).id;
        complete(state, w.id, id, 0, 6, BEFORE);
        assertEquals(70, remaining(w.rest, new Time(WALL + 9999999, BEFORE.elapsed() + 20000, 1, "UTC")));
        assertEquals(40, remaining(w.rest, new Time(WALL + 50000, 10, 2, "UTC")));
        assertEquals(90, remaining(w.rest, new Time(WALL - 50000, 10, 2, "UTC")));
        assertEquals(0, remaining(w.rest, AFTER));
        adjustRest(state, w.id, 15, at(20));
        assertEquals(85, remaining(w.rest, at(20)));
        adjustRest(state, w.id, -15, at(30));
        assertEquals(60, remaining(w.rest, at(30)));
        adjustRest(state, w.id, -3600, at(32));
        assertNull(w.rest);
    }

    @Test public void repeatedFinishAndSameDaySecondStartAreDistinctFromAbandon() {
        Plan p = plan();
        Session w = start(state, p, BEFORE);
        SetRow first = w.entries.get(0).sets.get(0);
        fails(() -> finish(state, w.id, true, BEFORE));
        assertEquals(Status.PENDING, first.status);
        complete(state, w.id, first.id, 0, 8, BEFORE);
        assertEquals(Integer.valueOf(0), first.actualGrams);
        fails(() -> complete(state, w.id, first.id, 1000, 5, BEFORE));
        finish(state, w.id, true, at(30));
        fails(() -> abandon(state, w.id, at(31)));
        Session next = start(state, p, at(60));
        assertNotEquals(w.id, next.id);
        assertEquals(DAY, next.day);
        abandon(state, next.id, at(90));
        fails(() -> finish(state, next.id, true, at(95)));
        assertEquals(1, history(state).size());
        assertEquals(1, state.local.size());
    }

    @Test public void editingRemainingTargetsPreservesCompletedAndManualWarmups() {
        Plan proposed = editPlan(state, DAY);
        Entry entry = entry(state, "bench-press", 1, 30000, 8, 90);
        warmup(state, entry);
        proposed.entries.add(entry);
        Session w = start(state, applyPlan(state, proposed), BEFORE);
        Entry actual = w.entries.get(0);
        SetRow done = actual.sets.get(0);
        SetRow manual = actual.sets.get(1);
        SetRow work = actual.sets.get(2);
        complete(state, w.id, done.id, 20000, 5, BEFORE);
        editSet(state, w.id, manual.id, target(22500, 3, 30, true), false);
        editSet(state, w.id, work.id, target(40000, 8, 90, false), true);
        assertSame(done, actual.sets.get(0));
        assertEquals(Status.DONE, done.status);
        assertEquals(Integer.valueOf(5), done.actualCount);
        assertSame(manual, actual.sets.get(1));
        assertEquals(Integer.valueOf(3), manual.count);
        assertEquals(Integer.valueOf(30000), actual.sets.get(2).grams);
        assertSame(work, actual.sets.get(3));
        assertEquals(Integer.valueOf(30000), w.snapshot.entries.get(0).sets.get(2).grams);
        fails(() -> finish(state, w.id, true, AFTER));
        complete(state, w.id, work.id, 40000, 8, AFTER);
        finish(state, w.id, true, AFTER);
        validateBackup(state);
    }

    @Test public void invalidHistoryReferencesAndDuplicatePlansAreRejected() {
        Plan p = plan();
        Session w = start(state, p, BEFORE);
        fails(() -> validateBackup(state));
        SetRow row = w.entries.get(0).sets.get(0);
        complete(state, w.id, row.id, 30000, 9, BEFORE);
        finish(state, w.id, true, at(30));
        validateBackup(state);
        state.plans.add(editPlan(state, DAY));
        fails(() -> validateBackup(state));
        state.plans.remove(1);
        row.sourceId = "missing";
        fails(() -> validateBackup(state));
    }
}
