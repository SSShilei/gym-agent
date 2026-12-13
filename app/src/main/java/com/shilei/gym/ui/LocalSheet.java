package com.shilei.gym.ui;

import android.os.Bundle;
import android.view.*;
import android.widget.*;
import android.graphics.Typeface;
import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.bottomsheet.*;
import com.google.android.material.button.MaterialButton;
import com.shilei.gym.R;
import com.shilei.gym.data.*;
import com.shilei.gym.databinding.SheetLocalBinding;

/** An expandable panel with independent, reachable header and action. */
public abstract class LocalSheet extends BottomSheetDialogFragment {
    protected SheetLocalBinding panel;
    protected GymViewModel gym;
    protected State seen;

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup parent, Bundle saved) {
        panel = SheetLocalBinding.inflate(inflater, parent, false);
        gym = new ViewModelProvider(requireActivity()).get(GymViewModel.class);
        panel.close.setOnClickListener(v -> dismiss());
        androidx.core.view.ViewCompat.setAccessibilityHeading(panel.heading,true);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(panel.getRoot(), (v, insets) -> {
            var bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    | androidx.core.view.WindowInsetsCompat.Type.ime());
            v.setPadding(dp(16) + bars.left, dp(10), dp(16) + bars.right, bars.bottom);
            return insets;
        });
        return panel.getRoot();
    }

    @Override public void onStart() {
        super.onStart();
        var dialog = (BottomSheetDialog) requireDialog();
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        var sheet = (View)panel.getRoot().getParent();
        int height = requireActivity().getWindow().getDecorView().getHeight();
        sheet.getLayoutParams().height = height>0?Math.round(height*.90f):ViewGroup.LayoutParams.MATCH_PARENT;
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getWindow().setDimAmount(.22f);
        var background=WeekStrip.round(requireContext(),28,requireContext().getColor(R.color.card_surface));
        float r=dp(28);
        background.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        sheet.setBackgroundTintList(null);
        sheet.setBackground(background);
        panel.getRoot().setBackground(background.getConstantState().newDrawable().mutate());
        sheet.requestLayout();
    }
    @Override public void onDestroyView() {
        panel = null;
        seen = null;
        super.onDestroyView();
    }
    protected int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
    protected void clear(String title) {
        panel.heading.setText(title);
        panel.content.removeAllViews();
        panel.apply.setOnClickListener(null);
        panel.apply.setVisibility(View.GONE);
        panel.apply.setEnabled(true);
        panel.apply.setAlpha(1);
        panel.decline.setVisibility(View.GONE);
        panel.decline.setOnClickListener(null);
    }
    protected TextView label(String text, boolean bold) {
        TextView value = new TextView(requireContext());
        value.setText(text);
        value.setTextSize(bold ? 17 : 15);
        value.setTextColor(requireContext().getColor(bold ? R.color.ink : R.color.muted));
        if (bold) value.setTypeface(Typeface.DEFAULT_BOLD);
        value.setPadding(dp(4),dp(10),dp(4),dp(6));
        panel.content.addView(value);
        return value;
    }
    protected MaterialButton button(String label, Runnable action) {
        MaterialButton b = new MaterialButton(requireContext());
        b.setMinHeight(dp(52));
        b.setText(label);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.blue_panel)));
        b.setTextColor(requireContext().getColor(R.color.pine));
        b.setOnClickListener(v -> action.run());
        panel.content.addView(b, -1, -2);
        return b;
    }
    protected void action(String label, Runnable action) {
        panel.apply.setVisibility(View.VISIBLE);
        panel.apply.setText(label);
        panel.apply.setOnClickListener(v -> action.run());
    }
    protected boolean valid(State state) {
        return state.dataset.equals(requireArguments().getString("dataset"))
                && state.version == requireArguments().getLong("version");
    }
}
