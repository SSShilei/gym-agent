package com.shilei.gym.ui;

import static org.junit.Assert.*;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.lifecycle.ViewModelProvider;
import androidx.room.Room;
import com.shilei.gym.MainActivity;
import com.shilei.gym.R;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w320dp-h780dp")
public class WorkoutCopyTest {
    private static Entry entry(State s,int actual) {
        Entry e=Training.entry(s,"bench-press",1,30000,10,90);
        SetRow row=e.sets.get(0);
        row.status=Status.DONE;
        row.actualGrams=32500;
        row.actualCount=actual;
        row.completedAt=10;
        row.note="仅用于这组";
        row.effortScale="RIR";
        row.effortHalf=2;
        return e;
    }

    @Test public void preferSlotAndNeverCombineDuplicateEntries() {
        State s=new State();
        Session old=new Session(),current=new Session();
        current.startedAt=20;
        old.endedAt=15;
        Entry a=entry(s,8),b=entry(s,7),target=entry(s,9);
        a.slotId="a";
        b.slotId="b";
        old.entries.add(a);
        old.entries.add(b);
        List<Session> history=Collections.singletonList(old);
        assertTrue(WorkoutFragment.previous(history,current,target).isEmpty());
        assertEquals(Arrays.asList(a,b),WorkoutFragment.matches(history,current,target));
        target.slotId="b";
        assertEquals(7,(int)WorkoutFragment.previous(history,current,target).get(0).actualCount);
        b.sets.get(0).warmup=true;
        assertEquals(8,(int)WorkoutFragment.previous(history,current,target).get(0).actualCount);
        a.load=Load.EACH;
        assertTrue(WorkoutFragment.previous(history,current,target).isEmpty());
    }

    @Test public void copiedRowsContainNoActualsOrSourceMetadata() {
        State state=new State();
        Session w=new Session();
        Entry entry=entry(state,8);
        w.entries.add(entry);
        state.sessions.add(w);
        SetRow source=entry.sets.get(0);
        source.sourceId="old";
        source.dropId="group";
        for(boolean actual:new boolean[]{false,true}) {
            SetRow copy=WorkoutFragment.copyTarget(source,actual);
            Training.addSet(state,w.id,entry.id,copy);
            SetRow saved=entry.sets.get(entry.sets.size()-1);
            assertNotEquals(source.id,saved.id);
            assertEquals(Status.PENDING,saved.status);
            assertEquals(actual?32500:30000,(int)saved.grams);
            assertEquals(actual?8:10,(int)saved.count);
            assertEquals(90,saved.restSeconds);
            assertEquals(0,saved.completedAt);
            assertNull(saved.sourceId);
            assertNull(saved.dropId);
            assertNull(saved.actualCount);
            assertNull(saved.actualGrams);
            assertNull(saved.note);
            assertNull(saved.effortScale);
        }
        assertThrows(IllegalArgumentException.class,() -> WorkoutFragment.copyTarget(entry.sets.get(1),true));
    }

    private static TextView find(View view,String text) {
        if (view.getVisibility()!=View.VISIBLE) return null;
        if(view instanceof TextView t && text.contentEquals(t.getText())) return t;
        if(view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) {
            TextView found=find(group.getChildAt(i),text);
            if(found!=null) return found;
        }
        return null;
    }
    private static void settle() { Shadows.shadowOf(Looper.getMainLooper()).idleFor(150,TimeUnit.MILLISECONDS); }
    private static void waitFor(BooleanSupplier condition) throws Exception {
        for(int i=0;i<100 && !condition.getAsBoolean();i++) { settle(); Thread.sleep(15); }
        settle();
        assertTrue(condition.getAsBoolean());
    }
    private static void click(View parent,String text) {
        TextView view=find(parent,text);
        assertNotNull(text,view);
        assertTrue(text,view.performClick());
        settle();
    }
    private static void swipe(View root,TextView heading) {
        Rect bounds=new Rect();
        assertTrue(heading.getGlobalVisibleRect(bounds));
        long now=SystemClock.uptimeMillis();
        int i=0;
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}) {
            MotionEvent event=MotionEvent.obtain(now,now+i*60L,action,bounds.left+bounds.width()*(i==0?0.15f:0.8f),
                    bounds.centerY(),0);
            root.dispatchTouchEvent(event);
            event.recycle();
            i++;
        }
        settle();
    }
    @Test public void swipeAndCopyButtonUseSamePreviewAndTableStacksOnSmallScreen() throws Exception {
        GymDatabase db=Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(),GymDatabase.class).build();
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",db);
        try(var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity=controller.get();
            View root=activity.getWindow().getDecorView();
            GymViewModel gym=new ViewModelProvider(activity).get(GymViewModel.class);
            waitFor(() -> gym.state().getValue()!=null);
            String day=LocalDate.now().toString();
            gym.write(gym.state().getValue(),s -> {
                Plan p=Training.editPlan(s,day);
                p.entries.add(Training.entry(s,"bench-press",1,30000,10,90));
                Training.applyPlan(s,p);
            });
            waitFor(() -> gym.state().getValue().plan(day)!=null);
            click(root,"开始训练");
            waitFor(() -> find(root,"更多训练操作")!=null);
            click(root,"更多训练操作");
            click(root,"全表");
            waitFor(() -> find(root,"杠铃卧推  ·  第 1 组")!=null);
            LinearLayout row=(LinearLayout)root.findViewById(R.id.confirm_set).getParent();
            assertEquals(LinearLayout.VERTICAL,row.getOrientation());
            swipe(root,find(root,"杠铃卧推  ·  第 1 组"));
            var dialog=ShadowDialog.getLatestDialog();
            assertNotNull(dialog);
            assertTrue(dialog.isShowing());
            click(dialog.getWindow().getDecorView(),"复制目标 · 30 kg × 10 次");
            waitFor(() -> gym.state().getValue().active().entries.get(0).sets.size()==2);
            click(root,"复制此组");
            click(ShadowDialog.getLatestDialog().getWindow().getDecorView(),"返回训练");
            assertEquals(2,gym.state().getValue().active().entries.get(0).sets.size());
        } finally {
            ReflectionHelpers.setStaticField(GymDatabase.class,"instance",null);
            db.close();
        }
    }
}
