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
            View sheet=ShadowDialog.getLatestDialog().getWindow().getDecorView();
            waitFor(() -> find(sheet,"一键填充 3 个工作组")!=null);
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
}
