package com.shilei.gym;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import com.shilei.gym.data.GymViewModel;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Training;
import androidx.appcompat.app.AppCompatDelegate;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.shilei.gym.databinding.ActivityMainBinding;

public final class MainActivity extends AppCompatActivity {
    private ActivityMainBinding binding;
    private State state;
    private final androidx.lifecycle.MutableLiveData<Integer> seconds = new androidx.lifecycle.MutableLiveData<>(0);
    androidx.lifecycle.LiveData<Integer> remaining() { return seconds; }
    private final Runnable timer = this::heartbeat;

    private void heartbeat() {
        binding.getRoot().removeCallbacks(timer);
        Session active = state == null ? null : state.active();
        int left = active == null ? 0 : Training.remaining(active.rest, Training.Time.now(this));
        com.shilei.gym.reminder.Reminders.onTick(this,state,left);
        seconds.setValue(left);
        resumeLabel();
        if (left > 0 && getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
            binding.getRoot().postDelayed(timer, 1000);
    }

    private void resumeLabel() {
        Session active = state == null ? null : state.active();
        if (active == null || binding.tabs.getVisibility() != View.VISIBLE
                || binding.tabs.getSelectedItemId() == R.id.today) {
            binding.resumeWorkout.setVisibility(View.GONE);
            return;
        }
        int left = seconds.getValue() == null ? 0 : seconds.getValue();
        String name = getString(R.string.workout);
        String label = getString(R.string.resume_review);
        for (Entry entry : active.entries) {
            if (active.focusEntryId != null && !entry.id.equals(active.focusEntryId)) continue;
            name = entry.name;
            for (int i = 0; i < entry.sets.size(); i++) {
                SetRow row = entry.sets.get(i);
                if (row.status == Status.PENDING && (active.focusSetId == null || row.id.equals(active.focusSetId))) {
                    label = getString(R.string.resume_set, i + 1);
                    break;
                }
            }
            break;
        }
        if (left > 0) label += " · " + getString(R.string.resume_rest, Hub.clock(left));
        binding.resumeWorkout.setText(getString(R.string.resume_workout, name, label));
        binding.resumeWorkout.setVisibility(View.VISIBLE);
    }

    @Override protected void onStart() {
        super.onStart();
        CoachForeground.enter(this);
    }
    @Override protected void onResume() {
        super.onResume();
        CoachForeground.enter(this);
        heartbeat();
    }
    @Override protected void onUserLeaveHint() {
        CoachForeground.leave();
        super.onUserLeaveHint();
    }
    @Override protected void onStop() {
        if (!isChangingConfigurations()) CoachForeground.leave();
        binding.getRoot().removeCallbacks(timer);
        super.onStop();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        getDelegate().setLocalNightMode(getSharedPreferences("appearance", MODE_PRIVATE)
                .getInt("mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM));
        com.shilei.gym.ui.Units.load(this);
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        boolean light = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK) != android.content.res.Configuration.UI_MODE_NIGHT_YES;
        WindowCompat.getInsetsController(getWindow(), binding.getRoot()).setAppearanceLightStatusBars(light);
        if (android.os.Build.VERSION.SDK_INT < 26) {
            getWindow().setNavigationBarColor(getColor(R.color.pine));
        } else {
            WindowCompat.getInsetsController(getWindow(), binding.getRoot()).setAppearanceLightNavigationBars(light);
        }
        NavHostFragment host = (NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host);
        NavController nav = java.util.Objects.requireNonNull(host).getNavController();
        nav.addOnDestinationChangedListener((controller, destination, args) -> {
            android.view.MenuItem item = binding.tabs.getMenu().findItem(destination.getId()==R.id.diary ? R.id.today : destination.getId());
            binding.tabs.setVisibility(item == null ? View.GONE : View.VISIBLE);
            boolean gradient = light && (destination.getId()==R.id.today || destination.getId()==R.id.week
                    || destination.getId()==R.id.history);
            binding.getRoot().setBackgroundResource(gradient?R.drawable.v22_page:R.color.fog);
            if (item != null) item.setChecked(true);
            resumeLabel();
        });
        binding.tabs.setOnItemSelectedListener(item -> {
            if (nav.getCurrentDestination() == null || nav.getCurrentDestination().getId() == item.getItemId())
                return true;
            nav.navigate(item.getItemId(), null, new NavOptions.Builder()
                    .setPopUpTo(R.id.today, false, true).setRestoreState(true)
                    .setLaunchSingleTop(true).build());
            return true;
        });
        getSupportFragmentManager().setFragmentResultListener(com.shilei.gym.ui.LocalPanels.REQUEST, this, (key, args) -> {
            var manager = getSupportFragmentManager();
            String tag = "panel." + args.getString("kind");
            if (manager.isStateSaved() || manager.findFragmentByTag(tag) != null) return;
            var sheet = "evidence".equals(args.getString("kind"))
                    ? new com.shilei.gym.ui.EvidenceSheet() : new com.shilei.gym.ui.DecisionSheet();
            sheet.setArguments(args);
            sheet.show(manager, tag);
        });
        GymViewModel model = new ViewModelProvider(this).get(GymViewModel.class);
        binding.resumeWorkout.setOnClickListener(v -> {
            Session w = state == null ? null : state.active();
            if (w == null) return;
            Bundle args = new Bundle();
            args.putString("id", w.id);
            args.putString("day", w.day);
            nav.navigate(R.id.workout, args);
        });
        String[] dataset = {null};
        model.state().observe(this, value -> {
            if (value!=null) com.shilei.gym.ui.Units.clearStaleSession(this,
                    value.active()==null ? null : value.dataset+"/"+value.active().id);
            state = value;
            heartbeat();
            if (!value.dataset.equals(dataset[0])) {
                dataset[0] = value.dataset;
                com.shilei.gym.media.PrivateMedia.collect(this);
            }
        });
        model.errors().observe(this, error -> {
            if (error == null) return;
            Toast.makeText(this, error, Toast.LENGTH_LONG).show();
            model.consumeError();
        });
        ViewCompat.setOnApplyWindowInsetsListener(binding.tabs, (v, insets) -> insets);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return windowInsets;
        });
    }
}
