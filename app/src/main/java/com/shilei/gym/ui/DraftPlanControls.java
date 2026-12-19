package com.shilei.gym.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.*;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import com.google.android.material.button.MaterialButton;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import java.util.*;
import java.util.function.BiFunction;

/** Plan inputs for the coach sheet. Parsing, labels and equipment units follow the calendar editor. */
public final class DraftPlanControls {
    private final LinearLayout box;
    private final Context context;
    private EditText weight, rest;
    private Runnable preview;

    public DraftPlanControls(LinearLayout box) {
        this.box = box;
        context = box.getContext();
    }

    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }

    public static String summary(Entry entry) {
        String result = PlanFillUi.summary(entry);
        SetRow row = entry.sets.stream().filter(r -> !r.warmup).findFirst().orElseThrow();
        String unit = entry.timed ? " 秒" : " 次";
        if (row.maxCount != null && !row.maxCount.equals(row.count))
            result = result.replace(row.count + unit + " · ", row.count + "–" + row.maxCount + unit + " · ");
        return result;
    }

    public void preview(Runnable update) {
        preview = update;
        update.run();
    }

    public int number(EditText field, int max) { return Editor.number(field, field == rest ? 0 : 1, max); }
    public Integer grams() { return Editor.grams(weight); }
    public int seconds() { return number(rest, 3600); }

    public MaterialButton chip(LinearLayout row, String label, Runnable click) {
        MaterialButton b = new MaterialButton(context);
        b.setText(label);
        b.setTextSize(13);
        b.setLetterSpacing(0);
        b.setBackgroundTintList(ColorStateList.valueOf(context.getColor(R.color.v22_chip)));
        b.setTextColor(context.getColor(R.color.v22_active));
        b.setCornerRadius(dp(14));
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), dp(4), dp(10), dp(4));
        b.setInsetTop(dp(4));
        b.setInsetBottom(dp(4));
        b.setOnClickListener(v -> {
            try { click.run(); }
            catch (IllegalArgumentException invalid) {
                Toast.makeText(context, invalid.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(dp(4));
        row.addView(b, lp);
        return b;
    }

    public void weight(Load load, Integer grams, BiFunction<Integer, Integer, Integer> step) {
        if (load == Load.BODY) return;
        weight = input(TrainingPage.load(load) + " " + Units.training(), Units.training().edit(grams), true, direction -> {
            Integer next = step.apply(grams(), direction);
            if (next == null) throw new IllegalArgumentException("没有可用的相邻档位");
            return Units.unit(weight).edit(next);
        });
    }

    public EditText count(String label, int value, int max) {
        EditText field = input(label, String.valueOf(value), false, null);
        field.setTag(max);
        return field;
    }

    private EditText input(String label, String value, boolean decimal,
                           java.util.function.IntFunction<String> weightedStep) {
        LinearLayout line = new LinearLayout(context);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(52));
        box.addView(line, -1, -2);
        TextView name = ViewStyles.text(context, label, 13, false, context.getColor(R.color.muted));
        name.setGravity(Gravity.START);
        line.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        EditText field = new EditText(context);
        field.setSaveEnabled(false);
        field.setSelectAllOnFocus(true);
        field.setInputType(InputType.TYPE_CLASS_NUMBER | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        field.setText(value);
        field.setHint("—");
        field.setContentDescription(label);
        if (decimal) Units.toggle(field,name,Units.training(),label.substring(0,label.lastIndexOf(' ')));
        field.setTextSize(21);
        field.setGravity(Gravity.CENTER);
        field.setTypeface(Typeface.DEFAULT_BOLD);
        field.setTextColor(context.getColor(R.color.ink));
        field.setBackground(ViewStyles.round(context, 11, context.getColor(R.color.fog)));
        field.setMinHeight(dp(48));
        field.setPadding(dp(2), dp(5), dp(2), dp(5));
        field.setSingleLine();
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        for (int delta : new int[]{-1, 1}) {
            MaterialButton b = chip(line, delta < 0 ? "−" : "＋", () -> {
                if (decimal) field.setText(weightedStep.apply(delta));
                else {
                    int max = (Integer) field.getTag();
                    int n = number(field, max) + delta * (field == rest ? 15 : 1);
                    field.setText(String.valueOf(Math.min(max, Math.max(field == rest ? 0 : 1, n))));
                }
            });
            b.setTextSize(20);
            Runnable describe=() -> b.setContentDescription((delta < 0 ? "减少" : "增加") + field.getContentDescription());
            describe.run();
            if (decimal) TextChanges.after(field,ignored -> describe.run());
            b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), -2));
            b.setPadding(0, 0, 0, 0);
            if (delta < 0) {
                var lp = new LinearLayout.LayoutParams(dp(78), -2);
                lp.setMargins(dp(4), 0, dp(4), 0);
                line.addView(field, lp);
            }
        }
        TextChanges.after(field, s -> {
            if (preview != null) preview.run();
        });
        return field;
    }

    public void rest(int seconds) {
        rest = count("休息（秒）", seconds, 3600);
        var strip = new HorizontalScrollView(context);
        var row = new LinearLayout(context);
        strip.addView(row);
        box.addView(strip, -1, -2);
        restPresets(rest, (label, click) -> chip(row, label, click));
    }

    static void restPresets(EditText input, BiFunction<String, Runnable, MaterialButton> chip) {
        var context = input.getContext();
        Map<Integer, MaterialButton> buttons = new LinkedHashMap<>();
        for (int n : new int[]{0, 60, 90, 120, 180}) {
            buttons.put(n, chip.apply(n == 0 ? "不计时" : n + " 秒", () -> input.setText(String.valueOf(n))));
        }
        Runnable highlight = () -> buttons.forEach((n, button) -> {
            boolean selected = String.valueOf(n).equals(Editor.value(input));
            button.setSelected(selected);
            button.setTextColor(selected ? android.graphics.Color.WHITE : context.getColor(R.color.muted));
            button.setBackgroundTintList(ColorStateList.valueOf(context.getColor(selected ? R.color.v22_primary : R.color.fog)));
        });
        TextChanges.after(input, ignored -> highlight.run());
        highlight.run();
    }
}
