package com.shilei.gym.reminder;

import static org.junit.Assert.*;
import com.shilei.gym.data.State;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import org.junit.Test;

public class RemindersTest {
    @Test public void alarmAndForegroundShareOneDueTokenAndRespectDeadlineAndUndo() {
        State state=new State();
        Training.Time t=new Training.Time(1790000000000L,1000,2,"UTC");
        Plan p=Training.editPlan(state,t.day());
        p.entries.add(Training.entry(state,"push-up",2,null,10,60));
        Session w=Training.start(state,Training.applyPlan(state,p),t);
        Training.complete(state,w.id,w.focusSetId,null,10,t);
        String token=Reminders.identity(state);
        Training.Time due=new Training.Time(t.wall()+60000,t.elapsed()+60000,t.boot(),"UTC");
        assertFalse(Reminders.due(state,token,"",t));
        assertTrue(Reminders.due(state,token,"",due));
        assertFalse(Reminders.due(state,token,token,due));
        assertFalse(Reminders.due(state,token,"",new Training.Time(due.wall(),due.elapsed(),3,"UTC")));
        assertFalse(Reminders.due(state,token,"",new Training.Time(due.wall()+61000,due.elapsed()+61000,2,"UTC")));
        com.shilei.gym.training.Workout.undo(state,w.id,w.entries.get(0).id,w.lastSetId,w.revision);
        assertFalse(Reminders.due(state,token,"",due));
    }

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
