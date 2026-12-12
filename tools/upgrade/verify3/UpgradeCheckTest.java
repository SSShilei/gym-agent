package com.shilei.gym;
import static org.junit.Assert.*;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.shilei.gym.data.*;
import org.junit.Test;
import org.junit.runner.RunWith;
@RunWith(AndroidJUnit4.class)
public class UpgradeCheckTest {
    @Test public void existingV1SessionStillAvailable() {
        var app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.shilei.gym.v2verify", app.getPackageName());
        var db = GymDatabase.open(app);
        State s = new GymRepository(db).read();
        assertEquals(2, db.getOpenHelper().getReadableDatabase().getVersion());
        assertEquals(1, s.sessions.size());
        assertEquals(3, s.active().entries.size());
        assertNotNull(s.local("started", s.active().day));
        assertEquals(60000, (int)s.active().entries.get(0).sets.get(0).actualGrams);
        assertEquals(8, (int)s.active().entries.get(0).sets.get(0).actualCount);
        assertEquals(s.active().snapshot.id, s.plans.get(0).id);
        assertNotNull(s.active().rest);
        try (var scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity.class)) {
            var clicked = new java.util.concurrent.atomic.AtomicBoolean();
            var ready = new java.util.concurrent.atomic.AtomicBoolean();
            for(int i=0;i<150 && !ready.get();i++){
                scenario.onActivity(a -> {
                    android.widget.TextView primary = a.findViewById(R.id.primary);
                    if (!clicked.get() && primary!=null && primary.isShown() && primary.getText().toString().contains("继续训练"))
                        clicked.set(primary.performClick());
                    android.widget.TextView action = a.findViewById(R.id.record_set);
                    if (action != null && action.isShown() && action.getText().toString().contains("记录第 2 组")) ready.set(true);
                });
                android.os.SystemClock.sleep(80);
            }
            assertTrue(clicked.get() && ready.get());
            assertEquals(s.active().id,new GymRepository(db).read().active().id);
        }
    }
}
