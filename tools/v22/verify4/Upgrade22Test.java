package com.shilei.gym.assistant;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.shilei.gym.agent.WeekSurvey.*;
import com.shilei.gym.data.*;
import com.shilei.gym.training.Training;
import java.time.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class Upgrade22Test {
    @Test public void retainedBusinessAndSurvey() {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.shilei.gym.v22verify",context.getPackageName());
        var db = GymDatabase.open(context);
        var repo = new GymRepository(db);
        var s = repo.read();
        var sessions = new WeekSessions(db,Clock.systemDefaultZone(),()->0);
        assertEquals(1, sessions.list(s.dataset).size());
        var restored = sessions.open(s.dataset,sessions.list(s.dataset).get(0).id());
        assertEquals("增肌", restored.survey().get(Key.GOAL).value);
        assertNotNull(restored.survey().get(Key.WEEK));
        assertEquals(2, new ConversationStore(db).read(s.dataset,restored.id()).answers.size());
        assertEquals(1,s.plans.size());
        assertEquals(60000,(int)s.active().entries.get(0).sets.get(0).actualGrams);
        assertEquals(8,(int)s.active().entries.get(0).sets.get(0).actualCount);
        assertEquals(s.active().entries.get(0).sets.get(1).id,s.active().focusSetId);
        assertNotNull(s.local("started",s.active().day));
    }
}
