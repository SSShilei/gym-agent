package com.shilei.gym;

import android.os.Bundle;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Locale;
import java.util.function.Consumer;

/** Route by stable identifiers only. Root reselection never issues a new command. */
public final class Hub {
    private Hub() {}
    private static String key(int id) { return "gym.entry." + id; }

    public static void coach(Fragment caller, String kind, String date, String workoutId) {
        coach(caller, kind, date, null, workoutId, null);
    }
    public static void coach(Fragment caller, String kind, String date, String sessionId,
                             String workoutId, String draftId) {
        Bundle args = new Bundle();
        args.putString("taskKind", kind);
        args.putString("source", caller.getClass().getName());
        if ("week".equals(kind)) {
            LocalDate local = date == null ? LocalDate.now().plusWeeks(1) : LocalDate.parse(date);
            date = local.with(DayOfWeek.MONDAY).toString();
        }
        args.putString("dayOrMonday", date);
        args.putString("sessionId", sessionId);
        args.putString("workoutId", workoutId);
        args.putString("draftId", draftId);
        route(caller, R.id.coach, args);
    }

    public static void plan(Fragment caller, String day) {
        Bundle args = new Bundle();
        args.putString("day", day);
        route(caller, R.id.week, args);
    }
    public static void measure(Fragment caller, String metric) {
        Bundle args = new Bundle();
        args.putString("metric", metric);
        route(caller, R.id.body, args);
    }
    public static void receive(Fragment target, Consumer<Bundle> handler) {
        int id = target instanceof com.shilei.gym.ui.WeekFragment ? R.id.week
                : target instanceof com.shilei.gym.ui.BodyFragment ? R.id.body : R.id.coach;
        target.getParentFragmentManager().setFragmentResultListener(key(id), target.getViewLifecycleOwner(),
                (k, args) -> handler.accept(args));
    }
    private static void route(Fragment from, int id, Bundle args) {
        if (!from.isAdded()) return;
        NavController nav = NavHostFragment.findNavController(from);
        NavHostFragment host = (NavHostFragment) from.requireActivity()
                .getSupportFragmentManager().findFragmentById(R.id.nav_host);
        if (host == null || host.getChildFragmentManager().isStateSaved()) return;
        if (nav.getCurrentDestination() == null || nav.getCurrentDestination().getId() != id) {
            if (!nav.popBackStack(id, false)) {
                nav.navigate(id, null, new NavOptions.Builder()
                        .setLaunchSingleTop(true).setRestoreState(true).build());
            }
        }
        host.getChildFragmentManager().setFragmentResult(key(id), args);
    }

    public static LiveData<Integer> seconds(Fragment caller) {
        return ((MainActivity)caller.requireActivity()).remaining();
    }
    public static String clock(int seconds) {
        int value = Math.max(0, seconds);
        return String.format(Locale.ROOT, "%02d:%02d", value / 60, value % 60);
    }
}
