package com.shilei.gym.ui;

import androidx.room.Room;
import com.shilei.gym.data.*;
import com.shilei.gym.training.*;
import java.time.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class PlanDateTest {
    private static final Clock BEFORE=Clock.fixed(Instant.parse("2026-12-13T15:59:59Z"),ZoneId.of("Asia/Shanghai"));
    private static final String TODAY="2026-12-13", NEXT="2026-12-14", LATER="2026-12-15";

    @Test public void bothEndpointsAreCheckedBeforePreviewEvenIfYesterdayWasEmpty() {
        var dates=PlanDate.at(BEFORE);
        String past="2026-12-12";
        assertThrows(IllegalArgumentException.class,() -> dates.check(BEFORE,TODAY,past));
        assertThrows(IllegalArgumentException.class,() -> dates.check(BEFORE,past,NEXT));
        dates.check(BEFORE,TODAY,LATER);
    }

    @Test public void realWritesRecheckBothDatesAndRejectStaleSwapAndFillBeforeMutation() {
        GymDatabase db=Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(),GymDatabase.class)
                .allowMainThreadQueries().build();
        try {
            var repo=new GymRepository(db);
            State seen=repo.write(repo.read(),s -> {
                var plan=Training.editPlan(s,NEXT);
                plan.entries.add(Training.entry(s,"bench-press",3,60000,8,90));
                Training.applyPlan(s,plan);
            });
            var dates=PlanDate.at(BEFORE);
            var clock=new AtomicReference<>(BEFORE);
            var swap=dates.guard(clock::get,s -> Planning.swap(s,NEXT,LATER),NEXT,LATER);
            var preview=PlanFill.rest(seen,seen.plan(NEXT),120);
            var fill=dates.guard(clock::get,preview::apply,NEXT);
            String past="2026-12-12";
            assertThrows(IllegalArgumentException.class,() -> repo.write(seen,
                    dates.guard(clock::get,s -> Planning.swap(s,NEXT,past),NEXT,past)));
            // The selected days are still in range. A day or zone change itself invalidates the preview.
            clock.set(Clock.offset(BEFORE,Duration.ofSeconds(2)));
            assertThrows(IllegalArgumentException.class,() -> repo.write(seen,swap));
            assertThrows(IllegalArgumentException.class,() -> repo.write(seen,fill));
            clock.set(BEFORE.withZone(ZoneId.of("Asia/Singapore")));
            assertThrows(IllegalArgumentException.class,() -> repo.write(seen,swap));
            assertThrows(IllegalArgumentException.class,() -> repo.write(seen,fill));
            State unchanged=repo.read();
            assertEquals(seen.version,unchanged.version);
            assertEquals(90,unchanged.plan(NEXT).entries.get(0).sets.get(0).restSeconds);
            assertNull(unchanged.plan(past));
            assertNull(unchanged.plan(LATER));
            clock.set(BEFORE);
            State updated=repo.write(seen,swap);
            assertNull(updated.plan(NEXT));
            assertEquals(seen.plan(NEXT).id,updated.plan(LATER).id);
        } finally { db.close(); }
    }
}
