package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.Training.*;
import static org.junit.Assert.*;

import com.google.gson.Gson;
import com.shilei.gym.data.State;
import java.time.Instant;
import java.util.*;
import org.junit.Test;

public class TrainingV2Test {
    private final State s = new State();
    private static final String MON = "2027-01-04";
    private static final String TUE = "2027-01-05";
    private static final String WED = "2027-01-06";
    private static final Time NOW = new Time(Instant.parse(MON + "T12:00:00Z").toEpochMilli(), 1, 1, "UTC");

    private static State restore(State state) {
        Gson gson = new Gson();
        return gson.fromJson(gson.toJson(state), State.class);
    }

    private Session startEntries(Entry... entries) {
        Plan p = editPlan(s, MON);
        p.entries = Arrays.asList(entries);
        return start(s, applyPlan(s, p), NOW);
    }

    private static List<Integer> counts(Entry e) {
        List<Integer> result = new ArrayList<>();
        for (SetRow r : e.sets) if (!r.warmup) result.add(r.count);
        return result;
    }

    @Test public void freeStartsEmptyAndPersistsCrossMuscleSelectionWithoutChangingCalendar() {
        Plan old = editPlan(s, MON);
        old.entries.add(entry(s, "bridge", 1, null, 10, 30));
        applyPlan(s, old);
        Split free = Splits.get(s, "free");
        assertTrue(free.selected.isEmpty());
        assertThrows(IllegalArgumentException.class, () -> Splits.start(s, "free", NOW, null));
        free.selected.addAll(Arrays.asList("bench-press", "dumbbell-curl", "squat", "plank"));
        Splits.put(free, entry(s, "plank", 2, null, 48, 30));
        Collections.rotate(free.selected, 1);
        Splits.save(s, free);
        free.selected.clear();
        assertThrows(IllegalArgumentException.class, () -> Splits.save(s, free));
        State restored = restore(s);
        Session w = Splits.start(restored, "free", NOW, 68600);
        assertSame(w, Splits.start(restored, "legs", NOW, 68500));
        assertEquals(1, restored.measurements.size());
        assertEquals(68600, restored.measurements.get(0).value);
        assertEquals("自由训练", w.snapshot.title);
        assertEquals(4, w.entries.size());
        assertEquals("plank", w.entries.get(0).exerciseId);
        assertEquals(48, (int) w.entries.get(0).sets.get(0).count);
        assertEquals("bridge", restored.plan(MON).entries.get(0).exerciseId);
        abandon(restored, w.id, NOW);
        assertFalse(Workout.needsWeight(restored, MON));
        assertTrue(history(restored).isEmpty());
        assertNotEquals(w.id, Splits.start(restored, "free", NOW, null).id);
    }

    @Test public void independentRecommendationsRetainParametersAfterRemovalAndReset() {
        for (String key : Splits.KEYS.subList(0, 4)) {
            Split split = Splits.get(s, key);
            assertEquals(4, split.selected.size());
            assertEquals(2, Splits.candidates(key).size());
            String first = split.selected.get(0);
            Splits.put(split, entry(s, first, 5, 35000, 7, 60));
            split.selected.clear();
            Splits.save(s, split);
            Split reread = Splits.get(s, key);
            assertTrue(reread.selected.isEmpty());
            Splits.reset(reread);
            assertEquals(first, reread.selected.get(0));
            assertEquals(5, Splits.target(s, reread, first).sets.size());
            Splits.save(s, reread);
        }
        assertTrue(Splits.get(s, "free").selected.isEmpty());
        assertEquals("肩部", State.require(exercises(s), "face-pull").muscle);
        assertEquals("臀部", State.require(exercises(s), "romanian-deadlift").muscle);
        validateBackup(s);
    }

    @Test public void undoAfterAutoAdvanceValidatesEntrySetAndRevision() {
        Session w = startEntries(entry(s, "push-up", 1, null, 8, 30), entry(s, "plank", 2, null, 20, 60));
        Entry a = w.entries.get(0), b = w.entries.get(1);
        String id = w.focusSetId;
        complete(s, w.id, id, null, 11, NOW, "RPE", 15);
        long version = w.revision;
        assertEquals(b.id, w.focusEntryId);
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, b.id, id, version));
        SetRow prior = Workout.undo(s, w.id, a.id, id, version);
        assertEquals(11, (int) prior.actualCount);
        assertEquals(15, (int) prior.effortHalf);
        assertEquals(a.id, w.focusEntryId);
        assertNull(w.rest);
        assertNull(a.sets.get(0).actualCount);
        complete(s, w.id, id, null, 10, NOW);
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, a.id, id, version));
        complete(s, w.id, w.focusSetId, null, 30, NOW);
        assertThrows(IllegalArgumentException.class, () -> Workout.undo(s, w.id, a.id, id, w.revision));
        String newest = w.lastSetId;
        correct(s, w.id, id, null, 12);
        assertEquals(newest, w.rest.setId);
    }

    @Test public void withdrawAndRestoreOnlyAffectPendingRowsAndKeepActuals() {
        Session w = startEntries(entry(s, "push-up", 4, null, 8, 30), entry(s, "plank", 1, null, 30, 60));
        Entry a = w.entries.get(0), b = w.entries.get(1);
        complete(s, w.id, w.focusSetId, null, 11, NOW);
        skip(s, w.id, w.focusSetId);
        Workout.withdraw(s, w.id, a.id);
        assertEquals(b.id, w.focusEntryId);
        assertEquals(Status.DONE, a.sets.get(0).status);
        assertTrue(a.sets.get(3).withdrawn);
        Workout.restore(s, w.id, a.id);
        assertEquals(Status.SKIPPED, a.sets.get(1).status);
        assertEquals(a.sets.get(2).id, w.focusSetId);
        assertThrows(IllegalArgumentException.class, () -> finish(s, w.id, false, NOW));
        assertSame(w, finish(s, w.id, true, NOW));
        assertNull(w.rest);
        assertEquals(Status.SKIPPED, b.sets.get(0).status);
        assertEquals(11, (int) a.sets.get(0).actualCount);
        validateBackup(s);
    }

    @Test public void onlyNewFinishesRequireWorkLegacyWarmupsRemainReadable() {
        Entry e = entry(s, "push-up", 1, null, 10, 60);
        e.sets.add(0, target(null, 5, 30, true));
        Session w = startEntries(e);
        complete(s, w.id, w.focusSetId, null, 5, NOW);
        assertThrows(IllegalArgumentException.class, () -> finish(s, w.id, true, NOW));
        w.phase = Phase.COMPLETED;
        w.endedAt = w.startedAt;
        w.rest = null;
        w.entries.get(0).sets.get(1).status = Status.SKIPPED;
        validateBackup(s);
    }

    @Test public void unevenSupersetWithDropSeriesRestOnlyAfterRound() {
        Entry a = entry(s, "bench-press", 3, 30000, 8, 90);
        Entry b = entry(s, "cable-row", 1, 20000, 8, 60);
        a.supersetId = b.supersetId = id();
        a.sets.get(0).dropId = a.sets.get(1).dropId = id();
        Session w = startEntries(a, b);
        String first = w.focusEntryId;
        complete(s, w.id, w.focusSetId, 30000, 8, NOW);
        assertNull(w.rest);
        assertEquals(first, w.focusEntryId);
        complete(s, w.id, w.focusSetId, 25000, 8, NOW);
        assertNull(w.rest);
        assertEquals(w.entries.get(1).id, w.focusEntryId);
        complete(s, w.id, w.focusSetId, 20000, 10, NOW);
        assertEquals(60, w.rest.seconds);
        assertEquals(first, w.focusEntryId);
        complete(s, w.id, w.focusSetId, 30000, 6, NOW);
        assertEquals(90, w.rest.seconds);
        assertNull(w.focusSetId);
        finish(s, w.id, false, NOW);
        validateBackup(s);
    }

    private Entry progression(int last) {
        Entry target = entry(s, "bench-press", 3, 60000, 8, 90);
        target.progression = "double";
        for (SetRow row : target.sets) {
            row.minCount = 8;
            row.maxCount = 10;
        }
        Session w = startEntries(target);
        for (int count : new int[]{10, 10, last}) complete(s, w.id, w.focusSetId, 60000, count, NOW);
        finish(s, w.id, false, NOW);
        return target;
    }

    @Test public void doubleProgressionAdvancesRepsBeforeWeight() {
        Entry target = progression(8);
        Progression.Suggestion result = Progression.preview(s, target);
        assertEquals(Arrays.asList(10, 10, 9), counts(result.entry()));
        assertEquals(Arrays.asList(8, 8, 8), counts(target));
        assertFalse(Progression.preview(s, result.entry()).changed());
        target.targetScale = "RIR";
        target.targetHalf = 2;
        assertFalse(Progression.preview(s, target).changed());
    }

    @Test public void equipmentBoundsAndMissingEvidenceBlockProgression() {
        Entry target = progression(10);
        Progression.Suggestion result = Progression.preview(s, target);
        assertTrue(result.changed());
        assertEquals(Arrays.asList(8, 8, 8), counts(result.entry()));
        assertEquals(62500, (int) result.entry().sets.get(result.entry().sets.size()-1).grams);
        assertFalse(Progression.preview(s, result.entry()).changed());
        Profile p = profile(s);
        TrainingChecks.gear(p, "杠铃").levels.add(60000);
        saveProfile(s, p);
        assertFalse(Progression.preview(s, target).changed());
        s.profiles.clear();
        s.sessions.get(0).entries.get(0).sets.get(1).status = Status.SKIPPED;
        assertFalse(Progression.preview(s, target).changed());
        target.load = Load.ASSISTED;
        assertFalse(Progression.preview(s, target).changed());
    }

    private Schedule rule(String mode, String... templates) {
        Schedule rule = new Schedule();
        rule.mode = mode;
        rule.startDay = MON;
        rule.enabled = true;
        for (String template : templates) {
            Slot slot = new Slot();
            slot.templateId = template;
            rule.slots.add(slot);
        }
        Planning.save(s, rule);
        return s.schedules.get(s.schedules.size() - 1);
    }

    @Test public void splitPreservesExplicitWarmupOptOutAndLegacyDefault() {
        Split split = Splits.get(s, "free");
        Entry e = entry(s, "bench-press", 2, 60000, 10, 90);
        Splits.put(split, e);
        assertTrue(Splits.preview(s, split, MON).entries.get(0).sets.size() > 2);
        e.warmupEnabled = false;
        Splits.put(split, e);
        Splits.save(s, split);
        assertEquals(2, Splits.start(restore(s), "free", NOW, null).entries.get(0).sets.size());
    }

    @Test public void removingPendingRowsPreservesSnapshotAndManualEvidenceRequiresSameLoad() {
        Session w = startEntries(entry(s, "push-up", 3, null, 10, 60));
        Entry e = w.entries.get(0);
        String removed = w.focusSetId;
        Workout.removePending(s, w.id, e.id, removed);
        assertNotEquals(removed, w.focusSetId);
        assertEquals(3, w.snapshot.entries.get(0).sets.size());
        complete(s, w.id, w.focusSetId, null, 10, NOW);
        assertThrows(IllegalArgumentException.class, () -> Workout.removePending(s, w.id, e.id, w.lastSetId));
        complete(s, w.id, w.focusSetId, null, 10, NOW);
        finish(s, w.id, false, NOW);
        Entry target = entry(s, "push-up", 2, null, 10, 60);
        target.progression = "linear";
        assertFalse(Progression.preview(s, target).changed());
        assertTrue(Progression.fromHistory(s, target, w.id, e.id).changed());
        target.load = Load.TOTAL;
        assertThrows(IllegalArgumentException.class, () -> Progression.fromHistory(s, target, w.id, e.id));
    }

    @Test public void earlyRotationRequiresOptInAndValidCompletion() {
        Schedule r = rule("rotation", "seed-full", "seed-upper", "seed-full");
        Plan p = applyPlan(s, Planning.estimate(s, TUE, MON));
        Planning.swap(s, TUE, MON);
        assertNotNull(Planning.earlyRotation(s, p));
        abandon(s, start(s, p, NOW, null, true).id, NOW);
        assertEquals(0, r.pointer);
        Session once = start(s, p, NOW);
        complete(s, once.id, once.focusSetId, null, 10, NOW);
        finish(s, once.id, true, NOW);
        assertEquals(0, r.pointer);
        Session reordered = start(s, p, NOW, null, true);
        complete(s, reordered.id, reordered.focusSetId, null, 10, NOW);
        finish(s, reordered.id, true, NOW);
        assertEquals(2, r.pointer);
        assertNull(Planning.earlyRotation(s, p));
    }

    @Test public void backupAfterHistoryDeletionCannotReorderSamePlanTwice() throws Exception {
        rule("rotation", "seed-full", "seed-upper", "seed-full");
        Plan p = applyPlan(s, Planning.estimate(s, MON, MON));
        Session w = start(s, p, NOW);
        complete(s, w.id, w.focusSetId, null, 10, NOW);
        finish(s, w.id, true, NOW);
        deleteHistory(s, w.id);
        byte[] archive = com.shilei.gym.backup.BackupCodec.encode(s);
        State restored = com.shilei.gym.backup.BackupCodec.decode(new java.io.ByteArrayInputStream(archive));
        assertNull(Planning.earlyRotation(restored, restored.plan(MON)));
        assertThrows(IllegalArgumentException.class, () -> start(restored, restored.plan(MON), NOW, null, true));
        assertEquals(1, restored.schedules.get(0).pointer);
    }

    @Test public void onlyFirstLinkedCompletionAdvancesRotationEvenAfterRecovery() {
        Schedule r = rule("rotation", "seed-full", "seed-upper", "seed-full");
        Plan forecast = Planning.estimate(s, WED, MON);
        assertEquals(r.slots.get(2).id, forecast.rotationSlotId);
        Plan p = applyPlan(s, Planning.estimate(s, MON, MON));
        abandon(s, start(s, p, NOW).id, NOW);
        assertEquals(0, r.pointer);
        Session w = start(s, p, NOW);
        complete(s, w.id, w.focusSetId, null, 10, NOW);
        State restored = restore(s);
        finish(restored, w.id, true, NOW);
        finish(restored, w.id, true, NOW);
        correct(restored, w.id, w.lastSetId, null, 8);
        deleteHistory(restored, w.id);
        assertEquals(1, restored.schedules.get(0).pointer);
        assertEquals("seed-upper", Planning.estimate(restored, TUE, TUE).templateId);
        restored.sessions.removeIf(x -> x.phase != Phase.COMPLETED);
        validateBackup(restored);
    }

    @Test public void lockedDayStopsShiftBeforeAnyModificationAndExceptionsAreLocal() {
        rule("fixed", "seed-full", "seed-upper", null, null, null, null, null);
        applyPlan(s, Planning.estimate(s, MON, MON));
        applyPlan(s, Planning.estimate(s, TUE, MON));
        Local started = new Local();
        started.id = started.day = TUE;
        started.kind = "started";
        s.local.add(started);
        assertThrows(IllegalArgumentException.class, () -> Planning.shift(s, MON, WED));
        assertEquals("seed-full", s.plan(MON).templateId);
        s.local.clear();
        Planning.shift(s, MON, WED);
        assertTrue(Planning.resting(s, MON));
        assertEquals("seed-full", s.plan(TUE).templateId);
        assertEquals("seed-upper", s.plan(WED).templateId);
        assertEquals("seed-full", Planning.estimate(s, "2027-01-11", MON).templateId);
        validateBackup(s);
    }

    @Test public void onlyReachableLoadsEnterWarmupsAndProgression() {
        Venue v = new Venue();
        v.name = "小健身房";
        v.profile = profile(s);
        v.plates.put(20000, 2);
        v.plates.put(5000, 1);
        Equipment.save(s, v);
        Equipment.activate(s, v.id);
        Entry target = progression(10);
        assertFalse(Progression.preview(s, target).changed());
        warmup(s, target);
        assertEquals(4, target.sets.size());
        assertEquals(20000, (int) target.sets.get(0).grams);
        validateBackup(s);
    }

    @Test public void finitePairsPreferFewestThenLargestAndUnavailableGearIsExcluded() {
        Venue v = new Venue();
        v.name = "家庭";
        v.profile = profile(s);
        v.plates.put(20000, 1);
        Equipment.Plates impossible = Equipment.plates(v, 60000);
        assertFalse(impossible.exact());
        assertEquals(20000, (int) impossible.lower());
        v.plates.put(15000, 2);
        v.plates.put(10000, 4);
        v.plates.put(5000, 2);
        Equipment.Plates tie = Equipment.plates(v, 60000);
        assertTrue(tie.exact());
        assertTrue(tie.eachSide().containsKey(15000));
        assertTrue(tie.eachSide().containsKey(5000));
        v.plates.put(20000, 2);
        assertEquals(Collections.singletonMap(20000, 1), Equipment.plates(v, 60000).eachSide());
        TrainingChecks.gear(v.profile, "绳索").enabled = false;
        Equipment.save(s, v);
        Equipment.activate(s, v.id);
        Entry e = entry(s, "bench-press", 1, 40000, 8, 90);
        assertFalse(Equipment.alternatives(s, e, Collections.singleton("dumbbell-bench")).stream()
                .anyMatch(x -> x.equipment.equals("绳索") || x.id.equals("dumbbell-bench")));
        validateBackup(s);
    }
}
