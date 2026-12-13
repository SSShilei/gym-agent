package com.shilei.gym.ui;

import static org.junit.Assert.*;
import android.os.Looper;
import android.view.*;
import android.widget.TextView;
import androidx.room.Room;
import com.shilei.gym.MainActivity;
import com.shilei.gym.R;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class TemplateSyncTest {
    private static final String START="2026-12-14";
    private static final String NEXT="2026-12-15";

    private static Template template(State state) {
        Template t=new Template();
        t.name="力量训练";
        t.entries.add(Training.entry(state,"push-up",2,null,10,60));
        Planning.save(state,t);
        return t;
    }

    @Test public void syncPreservesRepeatedRotationSlotAndDose() {
        State s=new State();
        Template t=template(s);
        Schedule rule=new Schedule();
        rule.mode="rotation";
        rule.startDay=START;
        rule.enabled=true;
        for(int percent:new int[]{100,80}) {
            Slot slot=new Slot();
            slot.templateId=t.id;
            slot.percent=percent;
            rule.slots.add(slot);
        }
        Planning.save(s,rule);
        Plan old=Training.applyPlan(s,Planning.estimate(s,NEXT,START));
        assertEquals(rule.slots.get(1).id,old.rotationSlotId);
        t.entries.get(0).sets.get(0).count=15;
        Planning.save(s,t);
        Plan next=TemplateSync.proposal(s,old,START);
        assertEquals(12,(int)next.entries.get(0).sets.get(0).count);
        assertEquals(8,(int)old.entries.get(0).sets.get(0).count);
        assertNotEquals(TemplateSync.describe(s,old),TemplateSync.describe(s,next));
        TemplateSync.apply(s,Collections.singletonList(next),START);
        assertEquals(old.id,s.plan(NEXT).id);
        assertEquals(old.rotationSlotId,s.plan(NEXT).rotationSlotId);
        assertEquals(old.scheduleId,s.plan(NEXT).scheduleId);
        assertEquals(0,s.schedules.get(0).pointer);
        assertThrows(IllegalStateException.class,() -> TemplateSync.apply(s,Collections.singletonList(next),START));
    }

    @Test public void lockedAndPastDatesBlockWholeBatch() {
        State s=new State();
        Template t=template(s);
        Plan a=Training.applyPlan(s,Planning.preview(s,t.id,START));
        Plan b=Training.applyPlan(s,Planning.preview(s,t.id,NEXT));
        t.name="新版";
        Planning.save(s,t);
        Plan nextA=TemplateSync.proposal(s,a,START);
        Plan nextB=TemplateSync.proposal(s,b,START);
        assertThrows(IllegalArgumentException.class,() -> TemplateSync.proposal(s,a,NEXT));
        Local marker=new Local();
        marker.kind="started";
        marker.id=marker.day=NEXT;
        s.local.add(marker);
        assertThrows(IllegalArgumentException.class,() -> TemplateSync.proposal(s,b,START));
        assertThrows(IllegalStateException.class,() -> TemplateSync.apply(s,Arrays.asList(nextA,nextB),START));
        assertSame(a,s.plan(START));
        TemplateSync.apply(s,Collections.singletonList(nextA),START);
        assertEquals("新版",s.plan(START).title);
        assertEquals("力量训练",s.plan(NEXT).title);
    }

    private static TextView find(View view,String label) {
        if (view.getVisibility()!=View.VISIBLE) return null;
        if (view instanceof TextView text && label.contentEquals(text.getText())) return text;
        if (view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) {
            TextView candidate=find(group.getChildAt(i),label);
            if (candidate!=null) return candidate;
        }
        return null;
    }

    @Test @Config(qualifiers="w840dp-h600dp-land")
    public void wideWeekShowsDetailsAndHidesThemOnLibraryTab() throws Exception {
        GymDatabase db=Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(),GymDatabase.class).build();
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",db);
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity=controller.get();
            var root=activity.getWindow().getDecorView();
            activity.findViewById(R.id.week).performClick();
            for(int i=0;i<100 && find(root,"当日详情")==null;i++) {
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(100,TimeUnit.MILLISECONDS);
                Thread.sleep(15);
            }
            assertNotNull(find(root,"编辑当天计划"));
            assertTrue(activity.findViewById(R.id.plan22_more).performClick());
            var menu=org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
            assertTrue(find(menu,"动作库").performClick());
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(200,TimeUnit.MILLISECONDS);
            assertNull(find(root,"当日详情"));
            assertNotNull(find(root,"肌群图"));
        } finally {
            ReflectionHelpers.setStaticField(GymDatabase.class,"instance",null);
            db.close();
        }
    }
}
