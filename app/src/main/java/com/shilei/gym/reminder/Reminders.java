package com.shilei.gym.reminder;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.media.AudioManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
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
        boolean[] enabled = {options.getBoolean("notify", false), options.getBoolean("vibrate", false), sound(context)};
        var dialog = new MaterialAlertDialogBuilder(context).setTitle("休息结束提醒")
                .setMultiChoiceItems(new String[]{"发送通知（后台可能延迟）", "振动", "提示音（遵循系统静音及勿扰）"}, enabled,
                        (d, index, on) -> enabled[index] = on)
                .setNegativeButton("取消", null).setPositiveButton("保存", (d, i) -> {
                    options.edit().putBoolean("notify", enabled[0]).putBoolean("vibrate", enabled[1])
                            .putBoolean("sound", enabled[2]).apply();
                    if (enabled[0] && Build.VERSION.SDK_INT >= 33 && !permitted(context))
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

    public static boolean sound(Context c) {
        SharedPreferences options = prefs(c);
        return options.getBoolean("sound", options.getBoolean("notify", false));
    }

    public static boolean notificationsBlocked(Context c) {
        if (!prefs(c).getBoolean("notify", false)) return false;
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        if (!permitted(c) || manager==null || !manager.areNotificationsEnabled()) return true;
        if (Build.VERSION.SDK_INT<26) return false;
        NotificationChannel channel=manager.getNotificationChannel("rest");
        return channel!=null && channel.getImportance()==NotificationManager.IMPORTANCE_NONE;
    }

    public static void toggleSound(Context c, State state) {
        prefs(c).edit().putBoolean("sound", !sound(c)).apply();
        sync(c, state);
    }

    private static boolean enabled(SharedPreferences options) {
        return options.getBoolean("notify", false) || options.getBoolean("vibrate", false)
                || options.getBoolean("sound", false);
    }

    static String identity(State s) {
        Session w = s.active();
        if (w == null || w.rest == null) return "";
        return s.dataset + "/" + w.id + "/" + w.rest.setId + "/" + w.timerVersion + "/" + w.rest.elapsedEnd;
    }

    public static void sync(Context c, State state) {
        SharedPreferences options = prefs(c);
        if (!enabled(options) && !options.contains("scheduled")) return;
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
            if (token.isEmpty() || !enabled(options)) return;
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

    // An inexact OS alarm may arrive later than a visible countdown. Both compete for one token.
    public static void onTick(Context c, State state, int seconds) {
        if (seconds != 0 || state == null || state.active() == null || state.active().rest == null) return;
        Context app=c.getApplicationContext();
        if (!enabled(prefs(app))) return;
        String token=identity(state);
        WORK.execute(() -> deliver(app,token));
    }

    @Override public void onReceive(Context context, Intent intent) {
        String token = intent.getStringExtra("token");
        if (token == null || token.isEmpty()) return;
        PendingResult pending = goAsync();
        WORK.execute(() -> {
            try { deliver(context,token); }
            finally { pending.finish(); }
        });
    }

    static boolean due(State state, String token, String delivered, Training.Time time) {
        if (token == null || token.isEmpty() || !token.equals(identity(state)) || token.equals(delivered))
            return false;
        var rest=state.active().rest;
        long late=time.elapsed()-rest.elapsedEnd;
        return rest.boot >= 0 && rest.boot == time.boot() && late >= 0 && late <= 60000;
    }

    private static void deliver(Context c, String token) {
        try {
            GymDatabase db = GymDatabase.open(c);
            if (!db.persistent()) return;
            db.runInTransaction(() -> {
                State current = new GymRepository(db).read();
                SharedPreferences options = prefs(c);
                if (!enabled(options) || !due(current,token,options.getString("delivered",""),Training.Time.now(c))) return;
                if (!options.edit().putString("delivered",token).commit()) return;
                AudioManager audio=c.getSystemService(AudioManager.class);
                NotificationManager notifications=c.getSystemService(NotificationManager.class);
                boolean quiet=audio==null || notifications==null ||
                        notifications.getCurrentInterruptionFilter()!=NotificationManager.INTERRUPTION_FILTER_ALL;
                boolean play=!quiet && sound(c) && audio.getRingerMode()==AudioManager.RINGER_MODE_NORMAL &&
                        audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION)>0;
                if (!quiet && options.getBoolean("vibrate", false)
                        && audio.getRingerMode()!=AudioManager.RINGER_MODE_SILENT) {
                    Vibrator v=c.getSystemService(Vibrator.class);
                    if (v!=null && v.hasVibrator()) {
                        if (Build.VERSION.SDK_INT>=26) v.vibrate(VibrationEffect.createOneShot(280,VibrationEffect.DEFAULT_AMPLITUDE));
                        else v.vibrate(280);
                    }
                }
                if (options.getBoolean("notify", false)) {
                    if (!notificationsBlocked(c)) notifyDone(c,play);
                } else if (play) {
                    var tone=RingtoneManager.getRingtone(c,RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION));
                    if (tone!=null) {
                        tone.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
                        tone.play();
                    }
                }
            });
        } catch (RuntimeException ignored) { /* A blocked alert must never change the session. */ }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private static void notifyDone(Context c, boolean play) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                new NotificationChannel("rest", "休息计时", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        var builder=new NotificationCompat.Builder(c, "rest")
                .setSmallIcon(R.drawable.tab_today).setContentTitle("休息结束").setContentText("打开 Gym Agent 继续训练")
                .setContentIntent(PendingIntent.getActivity(c, CODE, open, FLAGS)).setAutoCancel(true)
                .setOnlyAlertOnce(true).setTimeoutAfter(60000);
        if (!play) builder.setSilent(true);
        else if (Build.VERSION.SDK_INT<26) builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION));
        manager.notify(CODE,builder.build());
    }
}
