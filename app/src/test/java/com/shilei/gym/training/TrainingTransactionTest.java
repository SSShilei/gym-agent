package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static org.junit.Assert.*;

import androidx.room.Room;
import com.shilei.gym.data.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TrainingTransactionTest {
    @Test public void reviewOpenedBeforeFocusChangeCannotCommitAndRecoveredReceiptIsConsumedOnce() {
        GymDatabase db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GymDatabase.class)
                .allowMainThreadQueries().build();
        try {
            GymRepository repo = new GymRepository(db);
            Training.Time time = new Training.Time(1799000000000L, 9000, 1, "UTC");
            State started = repo.write(repo.read(), s -> Splits.start(s, "chest", time, 68000));
            String session = started.active().id;
            String original = started.active().focusEntryId;
            String set = started.active().focusSetId;
            State review = repo.write(started, s -> Training.complete(s, session, set, 62500, 9, time));
            String next = review.active().entries.get(1).id;
            repo.write(review, s -> Workout.focus(s, session, next));
            assertThrows(IllegalStateException.class, () -> repo.write(review, s -> Training.finish(s, session, true, time)));
            State recovered = new GymRepository(db).read();
            assertEquals(next, recovered.active().focusEntryId);
            assertEquals(set, recovered.active().rest.setId);
            long version = recovered.active().revision;
            State undone = repo.write(recovered, s -> Workout.undo(s, session, original, set, version));
            assertEquals(original, undone.active().focusEntryId);
            assertNull(undone.active().rest);
            assertThrows(IllegalStateException.class, () -> repo.write(recovered,
                    s -> Workout.undo(s, session, original, set, version)));
            assertThrows(IllegalArgumentException.class, () -> repo.write(undone,
                    s -> Training.finish(s, session, true, time)));
            State abandoned = repo.write(undone, s -> Training.abandon(s, session, time));
            assertEquals(68000, abandoned.measurements.get(0).value);
            assertTrue(Training.history(abandoned).isEmpty());
            assertTrue(repo.recent(abandoned, "bench-press", 0).isEmpty());
        } finally {
            db.close();
        }
    }

    @Test public void staleActionsCannotDuplicateMeasurementsOrClobberNewSetAndTimer() {
        GymDatabase db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GymDatabase.class)
                .allowMainThreadQueries().build();
        try {
            GymRepository repo = new GymRepository(db);
            Training.Time time = new Training.Time(1799000000000L, 9000, 1, "UTC");
            State first = repo.read();
            State started = repo.write(first, s -> Splits.start(s, "chest", time, 65000));
            assertThrows(IllegalStateException.class,
                    () -> repo.write(first, s -> Splits.start(s, "chest", time, 65000)));
            String workout = started.active().id;
            String set = started.active().focusSetId;
            State next = repo.write(started, s -> Training.complete(s, workout, set, 40000, 9, time));
            Session w = next.active();
            repo.write(next, s -> Training.adjustRest(s, workout, 15, time));
            assertThrows(IllegalStateException.class, () -> repo.write(next, s ->
                    Workout.undo(s, workout, w.entries.get(0).id, set, w.revision)));
            State recovered = new GymRepository(db).read();
            assertEquals(1, recovered.measurements.size());
            assertEquals(w.focusSetId, recovered.active().focusSetId);
            assertEquals(set, recovered.active().rest.setId);
            assertEquals(105, Training.remaining(recovered.active().rest, time));
            assertEquals(9, (int) recovered.active().entries.get(0).sets.get(0).actualCount);
            State ended = repo.write(recovered, s -> Training.finish(s, workout, true, time));
            assertNull(ended.active());
            assertEquals(1, repo.recent(ended, "bench-press", 0).size());
            assertEquals(1, Training.history(ended).size());
        } finally {
            db.close();
        }
    }
}
