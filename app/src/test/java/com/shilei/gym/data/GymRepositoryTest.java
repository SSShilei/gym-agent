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
        assertThrows(IllegalStateException.class, () -> repository.replace(v1, new State()));
    }

    @Test public void replacementChangesIdentityEvenAtVersionZero() {
        State before = repository.read();
        State after = repository.replace(before, new State());
        assertNotEquals(before.dataset, after.dataset);
        assertThrows(IllegalStateException.class, () -> repository.write(before, s -> s.foods.clear()));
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
        assertEquals(8, repository.recent("row", 0).size());
        assertEquals(5, repository.recent("row", 0).get(0).count);
        repository.write(data, s -> s.sessions.removeIf(w -> w.endedAt == 5));
        assertEquals(2, repository.recent("row", 4).size());
    }
}
