package com.shilei.gym.ui;

import android.os.Looper;
import android.view.*;
import android.widget.TextView;
import androidx.lifecycle.ViewModelProvider;
import androidx.room.Room;
import com.shilei.gym.MainActivity;
import com.shilei.gym.R;
import com.shilei.gym.data.*;
import com.shilei.gym.training.Training;
import java.time.LocalDate;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w320dp-h700dp-night")
public class PlanFillPageTest {
    private static TextView find(View v,String label) {
        if (v.getVisibility()!=View.VISIBLE) return null;
        if (v instanceof TextView t && t.getText().toString().startsWith(label)) return t;
        if (v instanceof ViewGroup group) for (int i=0;i<group.getChildCount();i++) {
            TextView result=find(group.getChildAt(i),label);
            if(result!=null) return result;
        }
        return null;
    }

    private static void waitFor(BooleanSupplier ready) throws Exception {
        for (int i=0;i<120 && !ready.getAsBoolean();i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(100,TimeUnit.MILLISECONDS);
            Thread.sleep(20);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(250,TimeUnit.MILLISECONDS);
        assertTrue(ready.getAsBoolean());
    }

    @Test public void coachRestPresetsUpdateTheDraftAndClearPreviousSelection() {
        var context = new android.view.ContextThemeWrapper(RuntimeEnvironment.getApplication(),
                RuntimeEnvironment.getApplication().getApplicationInfo().theme);
        var box = new android.widget.LinearLayout(context);
        var controls = new DraftPlanControls(box);
        controls.rest(90);
        assertTrue(find(box, "90 秒").isSelected());
        assertTrue(find(box, "不计时").performClick());
        assertEquals(0, controls.seconds());
        assertFalse(find(box, "90 秒").isSelected());
        assertTrue(find(box, "不计时").isSelected());
        assertTrue(find(box, "120 秒").performClick());
        assertEquals(120, controls.seconds());
        assertFalse(find(box, "不计时").isSelected());
    }

    @Test public void editorPreservesIndividualCountsAndUndoUsesFreshState() throws Exception {
        GymDatabase db=Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(),GymDatabase.class).build();
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",db);
        String date=LocalDate.now().toString();
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity=controller.get();
            View root=activity.getWindow().getDecorView();
            var gym=new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor(() -> gym.state().getValue()!=null);
            gym.write(gym.state().getValue(),s -> {
                var plan=Training.editPlan(s,date);
                var bench=Training.entry(s,"bench-press",3,60000,8,90);
                bench.sets.get(1).count=7;
                plan.entries.add(bench);
                Training.applyPlan(s,plan);
            });
            waitFor(() -> gym.state().getValue().plan(date)!=null);
            assertTrue(activity.findViewById(R.id.week).performClick());
            waitFor(() -> find(root,"杠铃卧推\n")!=null);
            assertTrue(find(root,"杠铃卧推\n").performClick());
            var initial=ShadowDialog.getLatestDialog();
            var noChange=initial.getWindow().getDecorView();
            long version=gym.state().getValue().version;
            waitFor(() -> find(noChange,"确认当前 3 组")!=null);
            assertTrue(find(noChange,"确认当前 3 组").performClick());
            waitFor(() -> !initial.isShowing());
            assertEquals(version,gym.state().getValue().version);
            assertEquals(7,(int)gym.state().getValue().plan(date).entries.get(0).sets.get(1).count);
            assertTrue(find(root,"杠铃卧推\n").performClick());
            View sheet=ShadowDialog.getLatestDialog().getWindow().getDecorView();
            assertTrue(find(sheet,"120 秒").performClick());
            assertTrue(find(sheet,"120 秒").isSelected());
            assertNotNull(find(sheet,"仅修改休息"));
            assertTrue(find(sheet,"一键填充 3 个工作组").performClick());
            waitFor(() -> find(root,"撤销上次计划修改")!=null);
            var second=gym.state().getValue().plan(date).entries.get(0).sets.get(1);
            assertEquals(120,second.restSeconds);
            assertEquals(7,(int)second.count);
            assertTrue(find(root,"撤销上次计划修改").performClick());
            waitFor(() -> gym.state().getValue().plan(date).entries.get(0).sets.get(1).restSeconds==90);
            assertEquals(second.id,gym.state().getValue().plan(date).entries.get(0).sets.get(1).id);
            assertTrue(activity.findViewById(R.id.plan22_more).performClick());
            View more=ShadowDialog.getLatestDialog().getWindow().getDecorView();
            waitFor(() -> find(more,"下次目标")!=null);
            assertTrue(find(more,"下次目标").performClick());
            waitFor(() -> activity.getSupportFragmentManager().findFragmentByTag("panel.suggestions")!=null);
        } finally {
            ReflectionHelpers.setStaticField(GymDatabase.class,"instance",null);
            db.close();
        }
    }

    private static android.widget.EditText field(View root,String tag) {
        if (root instanceof android.widget.EditText edit && tag.equals(edit.getContentDescription())) return edit;
        if (root instanceof ViewGroup g) for(int i=0;i<g.getChildCount();i++) {
            var match=field(g.getChildAt(i),tag);
            if (match!=null) return match;
        }
        return null;
    }

    @Test public void inlineOverridesKeepOtherColumnsAndDuplicateExercisesSeparate() throws Exception {
        GymDatabase db=Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(),GymDatabase.class).build();
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",db);
        String day=LocalDate.now().toString();
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();
            var root=activity.getWindow().getDecorView();
            var gym=new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor(() -> gym.state().getValue()!=null);
            gym.write(gym.state().getValue(),s -> {
                var plan=Training.editPlan(s,day);
                var first=Training.entry(s,"bench-press",3,60000,8,90);
                first.sets.get(1).count=7;
                first.sets.get(2).grams=57500;
                plan.entries.add(first);
                plan.entries.add(Training.entry(s,"bench-press",1,50000,6,90));
                Training.applyPlan(s,plan);
            });
            waitFor(() -> gym.state().getValue().plan(day)!=null);
            var initial=gym.state().getValue().plan(day);
            assertTrue(activity.findViewById(R.id.week).performClick());
            waitFor(() -> find(root,"杠铃卧推\n3 组")!=null);
            assertTrue(find(root,"杠铃卧推\n3 组").performClick());
            View sheet=ShadowDialog.getLatestDialog().getWindow().getDecorView();
            assertTrue(find(sheet,"逐组微调").performClick());
            assertEquals("57.5",field(sheet,"第 3 组总重 kg").getText().toString());
            assertTrue(find(sheet,"重量 kg ⇄").performClick());
            assertEquals("126.766",field(sheet,"第 3 组总重 lb").getText().toString());
            assertEquals("132.277",field(sheet,"第 1 组总重 lb").getText().toString());
            assertTrue(find(sheet,"重量 lb ⇄").performClick());
            assertEquals("57.5",field(sheet,"第 3 组总重 kg").getText().toString());
            field(sheet,"重量 kg").setText("0.5");
            assertNotNull(find(sheet,"最轻为"));
            assertEquals("0.5",field(sheet,"重量 kg").getText().toString());
            field(sheet,"重量 kg").setText("61.235");
            assertNotNull(find(sheet,"60 kg"));
            assertTrue(find(sheet,"62.5 kg").performClick());
            assertEquals("62.5",field(sheet,"重量 kg").getText().toString());
            field(sheet,"第 3 组次数").setText("10");
            assertTrue(find(sheet,"120 秒").performClick());
            assertTrue(find(sheet,"收起明细").performClick());
            assertTrue(find(sheet,"逐组微调").performClick());
            assertEquals("10",field(sheet,"第 3 组次数").getText().toString());
            assertEquals("7",field(sheet,"第 2 组次数").getText().toString());
            assertTrue(find(sheet,"保存 3 组").performClick());
            waitFor(() -> gym.state().getValue().plan(day).revision==initial.revision+1);
            var result=gym.state().getValue().plan(day);
            var rows=result.entries.get(0).sets;
            for(int i=0;i<3;i++) {
                assertEquals(initial.entries.get(0).sets.get(i).id,rows.get(i).id);
                assertEquals(62500,(int)rows.get(i).grams);
                assertEquals(120,rows.get(i).restSeconds);
                assertEquals(new int[]{8,7,10}[i],(int)rows.get(i).count);
            }
            var other=result.entries.get(1).sets.get(0);
            assertEquals(50000,(int)other.grams);
            assertEquals(90,other.restSeconds);
            assertEquals(6,(int)other.count);
        } finally {
            ReflectionHelpers.setStaticField(GymDatabase.class,"instance",null);
            db.close();
        }
    }
}
