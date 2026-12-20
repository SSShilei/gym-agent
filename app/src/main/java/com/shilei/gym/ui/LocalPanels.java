package com.shilei.gym.ui;

import android.os.Bundle;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import com.shilei.gym.data.GymViewModel;
import com.shilei.gym.data.State;
import androidx.lifecycle.ViewModelProvider;

/** A local-only panel entry. Never carry a plan, chart, prompt or credentials in navigation. */
public final class LocalPanels {
    private LocalPanels() {}
    public static final String REQUEST = "local.panel";
    public static void duration(Fragment page, String day) { open(page, "duration", day, null); }
    public static void suggestions(Fragment page, String day) { open(page, "suggestions", day, null); }
    public static void receipt(Fragment page, String commitId) { open(page, "receipt", null, commitId); }
    public static void evidence(Fragment page, String workoutId) { open(page, "evidence", null, workoutId); }

    private static void open(Fragment page, String kind, String day, String id) {
        if (!page.isAdded()) return;
        FragmentManager owner = page.requireActivity().getSupportFragmentManager();
        State state = new ViewModelProvider(page.requireActivity()).get(GymViewModel.class).state().getValue();
        if (state == null || owner.isStateSaved()) return;
        Bundle args = new Bundle();
        args.putString("kind", kind);
        args.putBoolean("offerCoach","duration".equals(kind) && !(page instanceof com.shilei.gym.assistant.CoachFragment));
        args.putString("day", day);
        args.putString("workoutId", id);
        args.putString("dataset", state.dataset);
        args.putLong("version", state.version);
        owner.setFragmentResult(REQUEST, args);
    }
}
