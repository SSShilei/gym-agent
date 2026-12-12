package com.shilei.gym;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import com.shilei.gym.data.GymViewModel;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.shilei.gym.databinding.ActivityMainBinding;

public final class MainActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        ActivityMainBinding binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        if (android.os.Build.VERSION.SDK_INT < 26) {
            getWindow().setNavigationBarColor(getColor(R.color.pine));
        } else {
            WindowCompat.getInsetsController(getWindow(), binding.getRoot()).setAppearanceLightNavigationBars(true);
        }
        NavHostFragment host = (NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host);
        NavController nav = java.util.Objects.requireNonNull(host).getNavController();
        nav.addOnDestinationChangedListener((controller, destination, args) -> {
            android.view.MenuItem item = binding.tabs.getMenu().findItem(destination.getId());
            binding.tabs.setVisibility(item == null ? View.GONE : View.VISIBLE);
            if (item != null) item.setChecked(true);
        });
        binding.tabs.setOnItemSelectedListener(item -> {
            if (nav.getCurrentDestination() == null || nav.getCurrentDestination().getId() == item.getItemId())
                return true;
            nav.navigate(item.getItemId(), null, new NavOptions.Builder()
                    .setPopUpTo(R.id.today, false, true).setRestoreState(true)
                    .setLaunchSingleTop(true).build());
            return true;
        });
        GymViewModel model = new ViewModelProvider(this).get(GymViewModel.class);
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
