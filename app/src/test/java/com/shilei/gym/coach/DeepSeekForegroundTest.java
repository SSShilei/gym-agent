package com.shilei.gym.coach;

import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Looper;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.room.Room;
import com.shilei.gym.CoachForeground;
import com.shilei.gym.MainActivity;
import com.shilei.gym.R;
import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.agent.AgentRunner.*;
import com.shilei.gym.assistant.Insights;
import com.shilei.gym.data.GymDatabase;
import com.shilei.gym.data.GymRepository;
import com.shilei.gym.training.Training;
import okhttp3.sse.EventSource;
import okio.Buffer;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Real activity lifecycle, synthetic model and an in-memory HTTP sink. No sockets or keys. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class DeepSeekForegroundTest {
    private GymDatabase db;

    @Before public void setup() {
        ReflectionHelpers.setStaticField(ViewModelProvider.AndroidViewModelFactory.class,"_instance",null);
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(),GymDatabase.class)
                .allowMainThreadQueries().build();
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",db);
    }

    @After public void close() {
        ReflectionHelpers.setStaticField(ViewModelProvider.AndroidViewModelFactory.class,"_instance",null);
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",null);
        db.close();
    }

    @Test public void s8RotationAndTabKeepLeaseButStopAndScreenOffInvalidateQueuedModel() {
        var activity = Robolectric.buildActivity(MainActivity.class).setup();
        long first = CoachForeground.ticket();
        assertTrue(CoachForeground.current(first));
        activity.get().findViewById(R.id.history).performClick();
        assertTrue(CoachForeground.current(first));
        activity.recreate();
        assertTrue(CoachForeground.current(first));
        AtomicInteger calls = new AtomicInteger();
        Model bound = CoachForeground.bind(new Model() {
            public void cancel() {}
            public int estimate(Request req) { return 50; }
            public Reply complete(Request req, Runnable guard, Consumer<String> delta) {
                calls.incrementAndGet();
                return new Reply("ok",List.of(),null);
            }
        },first);
        activity.pause().stop();
        assertFalse(CoachForeground.current(first));
        activity.restart().start().resume();
        long next = CoachForeground.ticket();
        assertTrue(CoachForeground.current(next));
        assertFalse(bound.foreground());
        assertThrows(Background.class,() -> bound.complete(null,()->{},ignored->{}));
        assertEquals(0,calls.get());
        RuntimeEnvironment.getApplication().sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(CoachForeground.current(next));
        activity.pause().stop().destroy();
    }

    @Test public void s8LockWhileQueuedPreventsWritingEvenOrdinaryDialogueAndUnlockDoesNotResend() {
        try (var ignored = Robolectric.buildActivity(MainActivity.class).setup()) {
            var keyguard = RuntimeEnvironment.getApplication().getSystemService(KeyguardManager.class);
            var input = new Coach.Input();
            input.review = true;
            input.dialogue = true;
            input.dialogueHistory = List.of();
            input.instruction = "合成问题";
            AtomicInteger queued = new AtomicInteger();
            EventSource.Factory fake = (exchange,listener) -> {
                queued.incrementAndGet();
                var source = new EventSource() {
                    public okhttp3.Request request() { return exchange; }
                    public void cancel() {}
                };
                var sink = new Buffer();
                shadowOf(keyguard).setKeyguardLocked(true);
                assertThrows(IOException.class,() -> exchange.body().writeTo(sink));
                assertEquals(0L,sink.size());
                shadowOf(keyguard).setKeyguardLocked(false);
                assertThrows(IOException.class,() -> exchange.body().writeTo(sink));
                assertEquals(0L,sink.size());
                listener.onFailure(source,new IOException(),null);
                return source;
            };
            var model = new DeepSeek("offline","test",new Contract(input,null),fake);
            var request = new AgentRunner.Request(List.of(),List.of(),false,false,1,System.currentTimeMillis()+45000);
            assertThrows(TransientFailure.class,() -> model.complete(request,()->{},t->{}));
            assertThrows(Background.class,() -> model.complete(request,()->{},t->{}));
            assertEquals(1,queued.get());
            assertTrue(CoachForeground.current(CoachForeground.ticket()));
        }
    }

    @Test public void s8UnlockCannotReviveAnUnconfirmedInsight() {
        var app = RuntimeEnvironment.getApplication();
        var prefs = app.getSharedPreferences("private_cloud",0);
        // A marker permits displaying the confirmation UI. It cannot unlock a real client.
        prefs.edit().putString("cipher","synthetic-marker").putBoolean("enabled",true).putLong("version",9).commit();
        var state = new GymRepository(db).read();
        try (var activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            var host = (NavHostFragment)activity.get().getSupportFragmentManager().findFragmentById(R.id.nav_host);
            var page = host.getChildFragmentManager().getPrimaryNavigationFragment();
            Insights.alternatives(page,state,Training.entry(state,"bench-press",3,60000,10,90));
            var dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            var send = dialog.getButton(-1);
            assertTrue(send.isEnabled());
            var lock = shadowOf(app.getSystemService(KeyguardManager.class));
            lock.setKeyguardLocked(true);
            assertFalse(CoachForeground.current(CoachForeground.ticket()));
            lock.setKeyguardLocked(false);
            assertTrue(CoachForeground.current(CoachForeground.ticket()));
            send.performClick();
            assertFalse(send.isEnabled());
            TextView message = dialog.findViewById(android.R.id.message);
            assertTrue(message.getText().toString().contains("授权已失效"));
            dialog.dismiss();
        } finally {
            prefs.edit().remove("cipher").remove("enabled").remove("version").commit();
        }
    }
}
