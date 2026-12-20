package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.shilei.gym.R;

/** Return a fresh drawable for each view so callers can safely adjust strokes and tint. */
public final class ViewStyles {
    private ViewStyles() {}

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable round(Context context, int radius, int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(context, radius));
        shape.setColor(color);
        return shape;
    }

    public static void secondary(com.google.android.material.button.MaterialButton button) {
        var context=button.getContext();
        button.setStrokeWidth(0);
        button.setCornerRadius(dp(context,15));
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(context.getColor(R.color.v22_chip)));
        button.setTextColor(context.getColor(R.color.v22_active));
        button.setMinHeight(dp(context,48));
        button.setLetterSpacing(0);
    }

    public static GradientDrawable sheet(Context context) {
        GradientDrawable surface = round(context, 0, context.getColor(R.color.card_surface));
        int r = dp(context, 28);
        surface.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        return surface;
    }

    public static EditText input(TextInputLayout layout, String label, String value, int type) {
        layout.setHint(label);
        EditText input = new TextInputEditText(layout.getContext());
        input.setInputType(type);
        input.setSaveEnabled(false);
        input.setText(value);
        layout.addView(input, -1, -2);
        return input;
    }

    static EditText addInput(LinearLayout parent, String label, String value, int type) {
        TextInputLayout layout = new TextInputLayout(parent.getContext());
        EditText input = input(layout, label, value, type);
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(parent.getContext(), 8);
        parent.addView(layout, params);
        return input;
    }

    public static TextView text(Context context, String value, int size, boolean bold, int color) {
        TextView label = new TextView(context);
        label.setGravity(Gravity.CENTER);
        label.setText(value);
        label.setTextColor(color);
        label.setTextSize(size);
        label.setIncludeFontPadding(false);
        if (bold) label.setTypeface(Typeface.DEFAULT_BOLD);
        return label;
    }
}
