package com.shilei.gym.reminder;

import static org.junit.Assert.*;
import com.shilei.gym.data.State;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import org.junit.Test;

public class RemindersTest {
    @Test public void adjustmentEvenToSameEndAndSkippingInvalidateScheduledTokens() {
        State state = new State();
        Training.Time now = new Training.Time(1790000000000L, 1000, 2, "UTC");
        Plan p = Training.editPlan(state, now.day());
        p.entries.add(Training.entry(state, "push-up", 2, null, 10, 60));
        Session w = Training.start(state, Training.applyPlan(state, p), now);
        Training.complete(state, w.id, w.focusSetId, null, 10, now);
        String initial = Reminders.identity(state);
        assertFalse(initial.isEmpty());
        Training.adjustRest(state, w.id, 15, now);
        Training.adjustRest(state, w.id, -15, now);
        assertNotEquals(initial, Reminders.identity(state));
        Training.adjustRest(state, w.id, -60, now);
        assertEquals("", Reminders.identity(state));
    }
}
