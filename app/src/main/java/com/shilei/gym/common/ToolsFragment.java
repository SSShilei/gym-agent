package com.shilei.gym.common;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.annotation.*;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.shilei.gym.R;
import com.shilei.gym.data.GymViewModel;
import com.shilei.gym.databinding.FragmentToolsBinding;

public abstract class ToolsFragment extends Fragment {
    protected GymViewModel gym;
    protected FragmentToolsBinding binding;
    private final int title;
    private final java.util.Set<android.app.Dialog> windows = new java.util.HashSet<>();

    protected ToolsFragment(@StringRes int title) { this.title = title; }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup parent, Bundle state) {
        binding = FragmentToolsBinding.inflate(inflater, parent, false);
        gym = new ViewModelProvider(requireActivity()).get(GymViewModel.class);
        binding.bar.setTitle(title);
        binding.bar.setNavigationIcon(R.drawable.arrow_return);
        binding.bar.setNavigationContentDescription("返回");
        binding.bar.setNavigationOnClickListener(v -> back());
        return binding.getRoot();
    }
    protected void back() { NavHostFragment.findNavController(this).popBackStack(); }
    protected int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
    protected <T extends View> T add(T view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(10);
        binding.content.addView(view, params);
        return view;
    }
    protected TextView text(String value) {
        TextView label = new TextView(requireContext());
        label.setTextSize(15);
        label.setLineSpacing(dp(3), 1);
        label.setText(value);
        return add(label);
    }
    protected TextView heading(String value) {
        TextView label = text(value);
        label.setTextSize(20);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setPadding(0, dp(8), 0, 0);
        return label;
    }
    protected MaterialButton button(String name, boolean primary, Runnable action) {
        MaterialButton button = new MaterialButton(requireContext(), null, primary
                ? com.google.android.material.R.attr.materialButtonStyle
                : com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(name);
        button.setAllCaps(false);
        button.setMinHeight(dp(52));
        button.setOnClickListener(v -> action.run());
        return add(button);
    }
    protected EditText field(String hint, String value, int type) {
        TextInputLayout layout = new TextInputLayout(requireContext());
        layout.setHint(hint);
        TextInputEditText input = new TextInputEditText(layout.getContext());
        input.setInputType(type);
        input.setSaveEnabled(false);
        input.setText(value);
        layout.addView(input, -1, -2);
        add(layout);
        return input;
    }
    protected void confirm(String title, String message, String accept, Runnable action) {
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(message)
                .setNegativeButton("取消", null).setPositiveButton(accept, (d,i) -> action.run()));
    }
    protected void showDialog(androidx.appcompat.app.AlertDialog.Builder builder) {
        android.app.Dialog dialog = builder.create();
        windows.add(dialog);
        dialog.setOnDismissListener(d -> windows.remove(dialog));
        dialog.show();
    }
    protected void toast(String value) {
        if (binding != null) Toast.makeText(requireContext(), value, Toast.LENGTH_LONG).show();
    }
    @Override public void onDestroyView() {
        for (android.app.Dialog dialog : new java.util.ArrayList<>(windows)) dialog.dismiss();
        windows.clear();
        binding = null;
        super.onDestroyView();
    }
}
