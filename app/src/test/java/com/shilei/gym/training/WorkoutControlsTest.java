package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.Training.*;
import static org.junit.Assert.*;

import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.data.State;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import org.junit.Test;

public class WorkoutControlsTest {
    private final State s = new State();
    private static final Time NOW = new Time(
            Instant.parse("2026-12-31T23:59:55Z").toEpochMilli(), 90000, 1, "UTC");
    private static final Time LATER = new Time(NOW.wall() + 10000, NOW.elapsed() + 10000, 1, "UTC");

    private Session startSameName(int entries, int sets, int rest) {
        Plan plan = editPlan(s, NOW.day());
        for (int i = 0; i < entries; i++)
            plan.entries.add(entry(s, "bench-press", sets, 60000, 8, rest));
        return start(s, applyPlan(s, plan), NOW, 68500);
    }

    private static void receipt(Session w, SetRow row) {
        assertEquals(row.id, w.lastSetId);
        assertEquals(Long.valueOf(w.revision), w.undoRevision);
    }

    @Test public void liveCombinationsNeverMutatePlanOrRegroupCompletedEvidence() {
        Session w=startSameName(2,2,90);
        Entry a=w.entries.get(0), b=w.entries.get(1);
        SetRow row=a.sets.get(0);
        Workout.pair(s,w.id,a.id,b.id);
        assertNotNull(a.supersetId);
        assertEquals(a.supersetId,b.supersetId);
        assertNull(w.snapshot.entries.get(0).supersetId);
        Workout.pair(s,w.id,b.id,null);
        assertNull(a.supersetId);
        Workout.addDrop(s,w.id,a.id,row.id,target(55000,6,60,false));
        assertEquals(3,a.sets.size());
        assertEquals(row.dropId,a.sets.get(1).dropId);
        assertEquals(2,w.snapshot.entries.get(0).sets.size());
        Workout.splitDrop(s,w.id,a.id,row.id);
        assertNull(row.dropId);
        Workout.addDrop(s,w.id,a.id,row.id,target(52500,6,60,false));
        complete(s,w.id,row.id,60000,8,NOW);
        assertNull(w.rest);
        assertEquals(a.sets.get(1).id,w.focusSetId);
        assertThrows(IllegalArgumentException.class,() -> Workout.pair(s,w.id,a.id,b.id));
        assertThrows(IllegalArgumentException.class,() -> Workout.splitDrop(s,w.id,a.id,row.id));
        assertThrows(IllegalArgumentException.class,() -> Workout.addDrop(s,w.id,a.id,row.id,target(50000,6,60,false)));
        receipt(w,row);
    }

    @Test public void switchingBetweenDuplicateEntriesReissuesOnlyTheLastReceipt() {
        Session w = startSameName(2, 3, 90);
        Entry a = w.entries.get(0), b = w.entries.get(1);
        SetRow first = a.sets.get(0), latest = b.sets.get(1);
        complete(s, w.id, first.id, 59000, 8, NOW);
        long oldFirst = w.revision;
        Workout.focus(s, w.id, b.id, latest.id);
        receipt(w, first);
        assertEquals(latest.id, w.focusSetId);
        assertEquals(first.id, w.rest.setId);
        adjustRest(s, w.id, -3600, NOW);
        complete(s, w.id, latest.id, 62500, 9, LATER, "RPE", 17);
        long oldLatest = w.revision;
        Rest timer = w.rest;
        Workout.focus(s, w.id, a.id);
        receipt(w, latest);
        assertEquals(a.id, w.focusEntryId);
        assertThrows(IllegalArgumentException.class, () -> Workout.focus(s, w.id, a.id, first.id));
        assertThrows(IllegalArgumentException.class, () -> Workout.focus(s, w.id, a.id, b.sets.get(0).id));
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, a.id, first.id, oldFirst));
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, a.id, first.id, w.revision));
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, a.id, latest.id, w.revision));
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, b.id, latest.id, oldLatest));
        assertSame(timer, w.rest);
        assertEquals(latest.id, timer.setId);
        long valid = w.revision;
        long timerVersion = w.timerVersion;
        SetRow prior = Workout.undo(s, w.id, b.id, latest.id, valid);
        assertEquals(62500, (int) prior.actualGrams);
        assertEquals(9, (int) prior.actualCount);
        assertEquals("RPE", prior.effortScale);
        assertEquals(17, (int) prior.effortHalf);
        assertEquals(60000, (int) latest.grams);
        assertNull(latest.actualGrams);
        assertEquals(Status.PENDING, latest.status);
        assertEquals(Status.DONE, first.status);
        assertEquals(b.id, w.focusEntryId);
        assertEquals(latest.id, w.focusSetId);
        assertNull(w.rest);
        assertTrue(w.timerVersion > timerVersion);
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, b.id, latest.id, valid));
    }

    @Test public void timerChangesRetainReceiptWithoutResurrectingExpiredButtons() {
        Session w = startSameName(1, 2, 90);
        Entry a = w.entries.get(0);
        SetRow first = a.sets.get(0);
        complete(s, w.id, first.id, 60000, 10, NOW);
        for (int delta : new int[]{15, -15, -3600}) {
            long stale = w.revision;
            adjustRest(s, w.id, delta, LATER);
            receipt(w, first);
            assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, a.id, first.id, stale));
        }
        assertNull(w.rest);
        Workout.undo(s, w.id, a.id, first.id, w.revision);
        assertEquals(Status.PENDING, first.status);
        assertNull(w.lastSetId);
        assertNull(w.undoRevision);
    }

    @Test public void correctionsCannotCancelTheOtherEntriesTimer() {
        Session w = startSameName(2, 2, 90);
        Entry a = w.entries.get(0), b = w.entries.get(1);
        SetRow first = a.sets.get(0), latest = b.sets.get(0);
        complete(s, w.id, first.id, 59000, 8, NOW);
        adjustRest(s, w.id, -3600, NOW);
        complete(s, w.id, latest.id, 60000, 9, LATER);
        Rest timer = w.rest;
        long old = w.revision;
        correct(s, w.id, first.id, 57500, 9);
        assertEquals(57500, (int) first.actualGrams);
        assertSame(timer, w.rest);
        assertEquals(latest.id, w.rest.setId);
        Workout.focus(s, w.id, a.id);
        adjustRest(s, w.id, 15, LATER);
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, b.id, latest.id, old));
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, b.id, latest.id, w.revision));
        assertEquals(Status.DONE, latest.status);
    }

    @Test public void withdrawalPreservesRestUntilThereAreNoMorePendingRows() {
        Session w = startSameName(2, 3, 90);
        Entry a = w.entries.get(0), b = w.entries.get(1);
        SetRow first = a.sets.get(0);
        complete(s, w.id, first.id, 60000, 10, NOW);
        Rest timer = w.rest;
        Workout.withdraw(s, w.id, a.id);
        assertSame(timer, w.rest);
        assertEquals(b.id, w.focusEntryId);
        Workout.focus(s, w.id, a.id);
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, a.id, first.id, w.revision));
        Workout.withdraw(s, w.id, b.id);
        assertNull(w.rest);
        assertSame(w, s.active());
        Workout.restore(s, w.id, a.id);
        assertEquals(Status.DONE, first.status);
        assertEquals(2, a.sets.stream().filter(row -> row.status == Status.PENDING).count());
        assertTrue(b.sets.stream().allMatch(row -> row.status == Status.SKIPPED));
        assertNull(w.rest);
        assertTrue(history(s).isEmpty());
    }

    @Test public void skippingOrRemovingLastPendingRowClearsTimerDespiteManualFocus() {
        for (boolean remove : new boolean[]{true, false}) {
            State fresh = new State();
            Session w = Splits.start(fresh, "back", NOW, null);
            for (int i = 1; i < w.entries.size(); i++) Workout.withdraw(fresh, w.id, w.entries.get(i).id);
            Entry e = w.entries.get(0);
            skip(fresh, w.id, e.sets.get(0).id);
            complete(fresh, w.id, e.sets.get(1).id, 35000, 10, NOW);
            Workout.focus(fresh, w.id, w.entries.get(1).id);
            assertNotNull(w.rest);
            String pending = e.sets.get(2).id;
            if (remove) Workout.removePending(fresh, w.id, e.id, pending);
            else skip(fresh, w.id, pending);
            assertNull(w.rest);
            assertSame(w, fresh.active());
        }
    }

    @Test public void zeroRestAndFinalSetRemainUndoableUntilReviewIsConfirmed() {
        Session w = startSameName(1, 2, 0);
        Entry a = w.entries.get(0);
        for (SetRow row : a.sets) {
            complete(s, w.id, row.id, 60000, 8, NOW);
            assertNull(w.rest);
            receipt(w, row);
        }
        assertSame(w, s.active());
        assertNull(w.focusSetId);
        SetRow last = a.sets.get(1);
        Workout.undo(s, w.id, a.id, last.id, w.revision);
        assertEquals(last.id, w.focusSetId);
        complete(s, w.id, last.id, 60000, 9, NOW);
        long oldRevision = w.revision;
        finish(s, w.id, false, LATER);
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, a.id, last.id, oldRevision));
        correct(s, w.id, last.id, 60000, 11);
        assertEquals(11, (int) last.actualCount);
    }

    @Test public void refusingEarlyFinishKeepsRestAndExplicitFinishSkipsOnlyPending() {
        Session w = startSameName(1, 3, 90);
        Entry a = w.entries.get(0);
        complete(s, w.id, w.focusSetId, 62000, 8, NOW);
        Rest timer = w.rest;
        assertThrows(IllegalArgumentException.class, () -> finish(s, w.id, false, LATER));
        assertSame(timer, w.rest);
        assertEquals(80, remaining(w.rest, LATER));
        assertSame(w, finish(s, w.id, true, LATER));
        assertSame(w, finish(s, w.id, true, LATER));
        assertEquals(NOW.day(), w.day);
        assertNull(w.rest);
        assertNull(w.undoRevision);
        assertEquals(62000, (int) a.sets.get(0).actualGrams);
        assertEquals(2, a.sets.stream().filter(r -> r.status == Status.SKIPPED).count());
        assertEquals(1, history(s).size());
        assertEquals(1, s.measurements.size());
    }

    @Test public void zeroOrOnlyWarmupsCannotFinishAbandonPreservesWeightAndFirstStart() {
        Session w = startSameName(1, 1, 90);
        assertThrows(IllegalArgumentException.class, () -> finish(s, w.id, true, NOW));
        Entry a = w.entries.get(0);
        addSet(s, w.id, a.id, target(20000, 5, 30, true));
        complete(s, w.id, a.sets.get(0).id, 20000, 5, NOW);
        assertThrows(IllegalArgumentException.class, () -> finish(s, w.id, true, NOW));
        abandon(s, w.id, LATER);
        assertNull(w.rest);
        assertTrue(history(s).isEmpty());
        assertEquals(68500, s.measurements.get(0).value);
        assertFalse(Workout.needsWeight(s, NOW.day()));
    }

    @Test public void legacyWarmupOnlySessionIsVisibleButDoesNotHideEarlierProgressionEvidence() throws Exception {
        Session valid = startSameName(1, 1, 90);
        complete(s, valid.id, valid.focusSetId, 60000, 10, NOW);
        finish(s, valid.id, false, NOW);
        Plan plan = s.plan(NOW.day());
        Entry target = plan.entries.get(0);
        target.progression = "linear";
        Session legacy = start(s, plan, LATER);
        Entry actual = legacy.entries.get(0);
        addSet(s, legacy.id, actual.id, target(20000, 5, 30, true));
        complete(s, legacy.id, actual.sets.get(0).id, 20000, 5, LATER);
        skip(s, legacy.id, actual.sets.get(1).id);
        legacy.phase = Phase.COMPLETED;
        legacy.endedAt = LATER.wall();
        State restored = BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(s)));
        assertEquals(2, history(restored).size());
        assertEquals(legacy.id, history(restored).get(0).id);
        Progression.Suggestion suggestion = Progression.preview(restored, target);
        assertTrue(suggestion.changed());
        assertEquals(valid.id, suggestion.sessionId());
        assertFalse(Progression.fromHistory(restored, target, legacy.id, actual.id).changed());
    }
}
