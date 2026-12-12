package com.shilei.gym.reminder;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import androidx.core.app.NotificationCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shilei.gym.MainActivity;
import com.shilei.gym.R;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.Session;
import com.shilei.gym.training.Training;
import java.util.concurrent.*;

public final class Reminders extends BroadcastReceiver {
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final int CODE = 624;
    private static final int FLAGS = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("rest-alerts", Context.MODE_PRIVATE);
    }

    public static void settings(Fragment owner) {
        Context context = owner.requireContext();
        SharedPreferences options = prefs(context);
        boolean[] enabled = {options.getBoolean("notify", false), options.getBoolean("vibrate", false)};
        var dialog = new MaterialAlertDialogBuilder(context).setTitle("休息结束提醒")
                .setMultiChoiceItems(new String[]{"发送通知（后台可能延迟）", "振动"}, enabled,
                        (d, index, on) -> enabled[index] = on)
                .setNegativeButton("取消", null).setPositiveButton("保存", (d, i) -> {
                    options.edit().putBoolean("notify", enabled[0]).putBoolean("vibrate", enabled[1]).apply();
                    if (enabled[0] && !permitted(context) && Build.VERSION.SDK_INT >= 33)
                        owner.requireActivity().requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, CODE);
                    new ViewModelProvider(owner.requireActivity()).get(GymViewModel.class).refresh();
                }).create();
        owner.getViewLifecycleOwner().getLifecycle().addObserver(new androidx.lifecycle.DefaultLifecycleObserver() {
            @Override public void onDestroy(androidx.lifecycle.LifecycleOwner source) { dialog.dismiss(); }
        });
        dialog.show();
    }

    private static boolean permitted(Context c) {
        return Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    static String identity(State s) {
        Session w = s.active();
        if (w == null || w.rest == null) return "";
        return s.dataset + "/" + w.id + "/" + w.rest.setId + "/" + w.timerVersion + "/" + w.rest.elapsedEnd;
    }

    public static void sync(Context c, State state) {
        SharedPreferences options = prefs(c);
        if (!options.getBoolean("notify", false) && !options.getBoolean("vibrate", false)
                && !options.contains("scheduled")) return;
        Context app = c.getApplicationContext();
        WORK.execute(() -> {
            if (!GymDatabase.open(app).persistent()) return;
            AlarmManager alarms = app.getSystemService(AlarmManager.class);
            if (alarms == null) return;
            String token = identity(state);
            PendingIntent alarm = PendingIntent.getBroadcast(app, CODE,
                    new Intent(app, Reminders.class).putExtra("token", token), FLAGS);
            alarms.cancel(alarm);
            options.edit().remove("scheduled").apply();
            if (!token.equals(options.getString("delivered", "")))
                app.getSystemService(NotificationManager.class).cancel(CODE);
            if (token.isEmpty() || (!options.getBoolean("notify", false) && !options.getBoolean("vibrate", false))) return;
            Training.Time time = Training.Time.now(app);
            var rest = state.active().rest;
            if (rest.boot < 0 || time.boot() != rest.boot || rest.elapsedEnd <= time.elapsed()
                    || token.equals(options.getString("delivered", ""))) return;
            try {
                alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, rest.elapsedEnd, alarm);
                options.edit().putString("scheduled", token).apply();
            } catch (SecurityException denied) { /* Foreground timer remains available. */ }
        });
    }

    @Override public void onReceive(Context context, Intent intent) {
        String token = intent.getStringExtra("token");
        if (token == null || token.isEmpty()) return;
        PendingResult pending = goAsync();
        WORK.execute(() -> {
            try {
                GymDatabase db = GymDatabase.open(context);
                db.runInTransaction(() -> {
                    State current = new GymRepository(db).read();
                    SharedPreferences options = prefs(context);
                    if (!token.equals(identity(current)) || token.equals(options.getString("delivered", ""))) return;
                    Training.Time time = Training.Time.now(context);
                    var rest = current.active().rest;
                    long late = time.elapsed() - rest.elapsedEnd;
                    if (rest.boot < 0 || rest.boot != time.boot() || late < 0 || late > 60000) return;
                    if (!options.edit().putString("delivered", token).commit()) return;
                    if (options.getBoolean("vibrate", false)) {
                        Vibrator v = context.getSystemService(Vibrator.class);
                        if (v != null) v.vibrate(280);
                    }
                    if (options.getBoolean("notify", false) && permitted(context)) notifyDone(context);
                });
            } catch (RuntimeException ignored) { /* Delivery is best effort and never changes the session. */ }
            finally { pending.finish(); }
        });
    }

    @android.annotation.SuppressLint("MissingPermission")
    private static void notifyDone(Context c) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                new NotificationChannel("rest", "休息计时", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        manager.notify(CODE, new NotificationCompat.Builder(c, "rest")
                .setSmallIcon(R.drawable.tab_today).setContentTitle("休息结束").setContentText("打开 Gym Agent 继续训练")
                .setContentIntent(PendingIntent.getActivity(c, CODE, open, FLAGS)).setAutoCancel(true)
                .setTimeoutAfter(60000).build());
    }
}
