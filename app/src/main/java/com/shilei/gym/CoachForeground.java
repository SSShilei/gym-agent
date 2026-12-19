package com.shilei.gym;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PowerManager;
import androidx.core.content.ContextCompat;
import com.shilei.gym.agent.AgentRunner;
import java.util.function.Consumer;

/**
 * A ticket is scoped to one uninterrupted foreground interval, not a Fragment or a model.
 * Leaving once invalidates every outstanding ticket, even if a queued worker wakes after return.
 */
public final class CoachForeground {
    private CoachForeground() {}
    private static long epoch;
    private static boolean visible, locked;
    private static PowerManager power;
    private static KeyguardManager keyguard;

    static synchronized void enter(Context context) {
        Context app = context.getApplicationContext();
        PowerManager service = app.getSystemService(PowerManager.class);
        if (epoch == 0 || power != service) {
            power = service;
            keyguard = app.getSystemService(KeyguardManager.class);
            // Application lifetime. Neither this receiver nor the services retain an Activity.
            ContextCompat.registerReceiver(app, new BroadcastReceiver() {
                @Override public void onReceive(Context ignored, Intent intent) {
                    if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) leave();
                }
            }, new IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED);
            epoch++;
        }
        visible = true;
    }

    static synchronized void leave() {
        if (visible) epoch++;
        visible = false;
    }

    /** 0 denotes an uninitialized process, -1 a hidden or locked screen. Neither authorizes I/O. */
    public static synchronized long ticket() {
        if (epoch == 0) return 0;
        if (!visible) return -1;
        boolean blocked = power == null || keyguard == null || !power.isInteractive() || keyguard.isKeyguardLocked();
        if (blocked && !locked) epoch++;
        locked = blocked;
        return blocked ? -1 : epoch;
    }

    public static boolean current(long ticket) {
        return ticket > 0 && ticket == ticket();
    }

    /** Bind at confirmation time, before the worker queue or a simulated model can delay dispatch. */
    public static AgentRunner.Model bind(AgentRunner.Model client, long ticket) {
        return new AgentRunner.Model() {
            @Override public boolean foreground() { return current(ticket) && client.foreground(); }
            @Override public int estimate(AgentRunner.Request request) { return client.estimate(request); }
            @Override public AgentRunner.Reply complete(AgentRunner.Request request, Runnable guard, Consumer<String> delta) {
                if (!foreground()) throw new AgentRunner.Background();
                return client.complete(request,guard,delta);
            }
            @Override public void cancel() { client.cancel(); }
        };
    }
}
