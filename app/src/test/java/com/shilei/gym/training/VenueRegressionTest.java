package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.Training.*;
import static com.shilei.gym.training.TrainingChecks.*;
import static org.junit.Assert.*;

import com.google.gson.Gson;
import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.data.State;
import java.io.ByteArrayInputStream;
import java.util.Collections;
import org.junit.Test;

public class VenueRegressionTest {
    private final State s = new State();
    private static final String EXTRA = "测试器械";

    private Venue store(String name) {
        Venue place = new Venue();
        place.name = name;
        place.profile = profile(s);
        place.plates.put(5000, 4);
        Equipment.save(s, place);
        return State.require(s.venues, place.id);
    }

    private Exercise custom() {
        Profile profile = profile(s);
        Gear added = new Gear();
        added.name = EXTRA;
        added.stepGrams = 500;
        profile.gear.add(added);
        saveProfile(s, profile);
        Exercise exercise = new Exercise();
        exercise.name = "合成训练";
        exercise.equipment = EXTRA;
        exercise.load = Load.TOTAL;
        exercise.muscle = "背部";
        saveExercise(s, exercise);
        return exercise;
    }

    @Test public void newGearInAIsDisabledInBButPreservesInventoryAcrossBackupAndSwitch() throws Exception {
        Venue b = store("B");
        Venue a = store("A");
        Equipment.activate(s, a.id);
        Exercise exercise = custom();
        assertFalse(available(b.profile, EXTRA));
        assertTrue(available(a.profile, EXTRA));
        Plan p = editPlan(s, "2027-01-01");
        p.entries.add(entry(s, exercise.id, 2, 4000, 8, 60));
        applyPlan(s, p);
        assertEquals(1, Equipment.conflicts(s, b.id).size());
        State restored = BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(s)));
        Equipment.activate(restored, b.id);
        assertTrue(search(restored, "", "", EXTRA).isEmpty());
        assertEquals(Collections.singletonMap(5000, 4), Equipment.current(restored).plates);
        Equipment.activate(restored, a.id);
        assertEquals(1, search(restored, "", "", EXTRA).size());
        assertEquals(500, gear(profile(restored), EXTRA).stepGrams);
    }

    @Test public void previouslySavedIncompleteVenueCanBeExportedAndActivated() throws Exception {
        Venue b = store("B");
        custom();
        b.profile.gear.removeIf(g -> g.name.equals(EXTRA));
        State restored = BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(s)));
        assertTrue(State.require(restored.venues, b.id).profile.gear.stream()
                .anyMatch(g -> g.name.equals(EXTRA) && !g.enabled));
        Equipment.activate(s, b.id);
        assertFalse(gear(profile(s), EXTRA).enabled);
        assertEquals(Collections.singletonMap(5000, 4), Equipment.current(s).plates);
    }

    @Test public void workoutRejectsNewlyAddedAndNewlyEnabledGearWithoutChangingSnapshot() {
        Profile p = profile(s);
        gear(p, "绳索").enabled = false;
        saveProfile(s, p);
        Session w = Splits.start(s, "chest", new Time(1799000000000L, 100, 1, "UTC"), null);
        String before = new Gson().toJson(w);
        Profile edited = profile(s);
        gear(edited, "绳索").enabled = true;
        saveProfile(s, edited);
        Exercise exercise = custom();
        Entry original = w.entries.get(0);
        for (String id : new String[]{exercise.id, "cable-row"}) {
            Entry target = entry(s, id, 1, 5000, 8, 45);
            assertThrows(IllegalArgumentException.class, () -> Workout.addEntry(s, w.id, target));
            assertThrows(IllegalArgumentException.class, () -> swap(s, w.id, original.id, id, 10));
            assertFalse(Equipment.alternatives(s, original, Collections.emptySet()).stream()
                    .anyMatch(x -> x.id.equals(id)));
        }
        assertEquals(before, new Gson().toJson(w));
        Workout.addEntry(s, w.id, entry(s, "plank", 1, null, 30, 30));
        assertEquals(5, w.entries.size());
    }
}
