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
    @Test public void returnToPersistedSecondSetInNewProcess() {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.shilei.gym.v22verify",context.getPackageName());
        var repo=new GymRepository(GymDatabase.open(context));
        var before=repo.read();
        String focus=before.active().entries.get(0).sets.get(1).id;
        try(var screen=androidx.test.core.app.ActivityScenario.launch(com.shilei.gym.MainActivity.class)) {
            var clicked=new java.util.concurrent.atomic.AtomicBoolean();
            var ready=new java.util.concurrent.atomic.AtomicBoolean();
            for(int attempt=0;attempt<100 && !ready.get();attempt++) {
                screen.onActivity(a -> {
                    android.widget.TextView button=a.findViewById(com.shilei.gym.R.id.primary);
                    if(!clicked.get() && button!=null && button.isShown() && button.isLaidOut()
                            && "继续训练".contentEquals(button.getText())) clicked.set(button.performClick());
                    android.widget.TextView action=a.findViewById(com.shilei.gym.R.id.record_set);
                    if(action!=null && action.isShown() && action.getText().toString().contains("第 2 组"))
                        ready.set(true);
                });
                android.os.SystemClock.sleep(80);
            }
            assertTrue("resume",clicked.get());
            assertTrue("second group",ready.get());
            var after=repo.read();
            assertEquals(focus,after.active().focusSetId);
            assertEquals(before.version,after.version);
        }
    }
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
