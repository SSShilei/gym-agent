package com.shilei.gym.data;

import static com.shilei.gym.data.Models.*;
import static org.junit.Assert.*;
import androidx.room.Room;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class GymRepositoryTest {
    GymDatabase db;
    GymRepository repository;

    @Before public void open() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GymDatabase.class)
                .allowMainThreadQueries().build();
        repository = new GymRepository(db);
    }
    @After public void close() { db.close(); }

    @Test public void oversizedSingleRowRollsBackBeforeCursorCanBecomeUnreadable() {
        State before = repository.read();
        assertThrows(IllegalArgumentException.class, () -> repository.write(before, s -> {
            Local l = new Local();
            l.kind = "test";
            l.payload = "测".repeat(270000);
            s.local.add(l);
        }));
        assertTrue(repository.read().local.isEmpty());
        assertEquals(before.version, repository.read().version);
    }

    @Test public void uniqueSlotsRollbackAndStaleWritesAreRejected() {
        State original = repository.read();
        State v1 = repository.write(original, s -> {
            Plan p = new Plan();
            p.day = "2026-12-12";
            s.plans.add(p);
            s.sessions.add(new Session());
        });
        assertThrows(IllegalStateException.class, () -> repository.write(original, s -> s.plans.clear()));
        assertThrows(RuntimeException.class, () -> repository.write(v1, s -> {
            s.plans.clear();
            s.sessions.add(new Session());
        }));
        assertThrows(RuntimeException.class, () -> repository.write(v1, s -> {
            Plan duplicate = new Plan();
            duplicate.day = "2026-12-12";
            s.plans.add(duplicate);
        }));
        assertEquals(1, repository.read().plans.size());
        assertEquals(1, repository.read().sessions.size());
        assertThrows(IllegalStateException.class, () -> repository.replace(v1, com.shilei.gym.ValidArchive.empty()));
    }

    @Test public void replacementChangesIdentityEvenAtVersionZero() {
        State before = repository.read();
        State after = repository.replace(before, com.shilei.gym.ValidArchive.empty());
        assertNotEquals(before.dataset, after.dataset);
        assertThrows(IllegalStateException.class, () -> repository.write(before, s -> s.foods.clear()));
    }
    @Test public void diagnosticsAreBoundedAndDoNotInvalidateCurrentEvidence() {
        State before = repository.read();
        for (int i = 0; i < 102; i++)
            repository.metrics(before, new RunMetrics(RunMetrics.Operation.REACT));
        State after = repository.read();
        assertEquals(before.version, after.version);
        assertEquals(100, after.local.size());
        repository.replace(after, com.shilei.gym.ValidArchive.empty());
        repository.metrics(before, new RunMetrics(RunMetrics.Operation.PHOTO));
        assertTrue(repository.read().local.isEmpty());
    }

    @Test public void factsFollowActualCompletedSessionsAndCorrections() {
        State data = repository.write(repository.read(), s -> {
            for (int i = 1; i <= 6; i++) {
                Session w = new Session();
                w.phase = i == 6 ? Phase.ABANDONED : Phase.COMPLETED;
                w.endedAt = i;
                s.sessions.add(w);
                for (int j = 0; j < 2; j++) {
                    Entry entry = new Entry();
                    entry.exerciseId = "row";
                    entry.load = Load.TOTAL;
                    w.entries.add(entry);
                    for (int k = 0; k < 3; k++) {
                        SetRow row = new SetRow();
                        row.status = k == 0 ? Status.SKIPPED : Status.DONE;
                        row.warmup = k == 1;
                        row.actualCount = i;
                        entry.sets.add(row);
                    }
                }
            }
        });
        assertEquals(8, repository.recent(data, "row", 0).size());
        assertEquals(5, repository.recent(data, "row", 0).get(0).count);
        State latest = repository.write(data, s -> s.sessions.removeIf(w -> w.endedAt == 5));
        assertThrows(IllegalStateException.class, () -> repository.recent(data, "row", 4));
        assertEquals(2, repository.recent(latest, "row", 4).size());
        repository.replace(latest, com.shilei.gym.ValidArchive.empty());
        assertThrows(IllegalStateException.class, () -> repository.recent(latest, "row", 0));
    }

    @Test public void checkpointsAreRunScopedAndBlockStaleRestore() {
        State seen = repository.read();
        Local first = new Local(), second = new Local();
        first.kind = second.kind = "coachTask";
        first.expiresAt = second.expiresAt = System.currentTimeMillis() + 45000;
        repository.checkpoint(seen, first, () -> true);
        repository.checkpoint(seen, second, () -> true);
        assertThrows(IllegalStateException.class, () -> repository.replace(seen, com.shilei.gym.ValidArchive.empty()));
        assertNotNull(repository.read().local("coachTask", first.id));
        repository.clearCheckpoint(seen, first.id);
        assertNotNull(repository.read().local("coachTask", second.id));
    }
}
