package com.shilei.gym.ui;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.shilei.gym.common.ToolsFragment;
import com.shilei.gym.R;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Shared, view-lifecycle-bound forms for the two local diaries. */
abstract class HealthPage extends ToolsFragment {
    private final Set<Dialog> dialogs = new HashSet<>();

    HealthPage(@StringRes int title) { super(title); }

    void summary(String label, String value, String hint) {
        LinearLayout box = column();
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{color(R.color.pink_panel), color(R.color.blue_panel), color(R.color.lime)});
        bg.setCornerRadius(dp(16));
        box.setBackground(bg);
        box.setPadding(dp(20), dp(16), dp(20), dp(16));
        caption(box, label, 14, color(R.color.muted));
        caption(box, value, 26, color(R.color.ink)).setTypeface(Typeface.DEFAULT_BOLD);
        if (!hint.isEmpty()) caption(box, hint, 14, color(R.color.muted));
        add(box);
    }

    int color(int id) { return requireContext().getColor(id); }

    void detail(String value) {
        TextView line = text(value);
        line.setTextColor(color(R.color.ink));
        GradientDrawable card = new GradientDrawable();
        card.setCornerRadius(dp(16));
        card.setColor(color(R.color.card_surface));
        line.setBackground(card);
        line.setPadding(dp(16),dp(12),dp(16),dp(12));
    }

    LinearLayout card() {
        LinearLayout box = column();
        GradientDrawable surface = new GradientDrawable();
        surface.setCornerRadius(dp(20));
        surface.setColor(color(R.color.card_surface));
        box.setBackground(surface);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        return add(box);
    }

    TextView caption(LinearLayout box, String value, int size, int color) {
        TextView line = new TextView(requireContext());
        line.setText(value);
        line.setTextSize(size);
        line.setPadding(0,dp(3),0,dp(3));
        line.setTextColor(color);
        box.addView(line);
        return line;
    }

    void formatPage() {
        int margin = dp(getResources().getConfiguration().screenWidthDp <= 360 ? 10 : 15);
        binding.content.setPadding(margin, 0, margin, dp(32));
        binding.content.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{dark() ? color(R.color.fog) : 0xffeaf2ff, color(R.color.fog),color(R.color.fog)}));
        binding.bar.setTitleTextColor(color(R.color.ink));
    }

    android.graphics.drawable.GradientDrawable rounded(int tint, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(tint);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    boolean dark() {
        return (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    LinearLayout line(LinearLayout parent) {
        LinearLayout line = new LinearLayout(requireContext());
        line.setGravity(Gravity.CENTER_VERTICAL);
        if (parent == null) add(line);
        else parent.addView(line,-1,-2);
        return line;
    }

    void flex(View view) {
        view.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
    }

    void divider(LinearLayout parent, int gap) {
        View rule = new View(requireContext());
        rule.setBackgroundColor(color(R.color.edge));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Math.max(1,dp(1)));
        p.setMargins(0,dp(gap),0,dp(gap));
        parent.addView(rule,p);
    }

    void pageTitle(String title, String subtitle, String addLabel, Runnable create, Runnable close) {
        binding.bar.setVisibility(View.GONE);
        LinearLayout head = line(null);
        head.setPadding(dp(4),0,0,0);
        LinearLayout text = column();
        head.addView(text,0,-2);
        flex(text);
        TextView heading = caption(text,title,getResources().getConfiguration().screenHeightDp <= 755 ? 22 : 25,color(R.color.ink));
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setPadding(0,0,0,0);
        heading.setIncludeFontPadding(false);
        caption(text,subtitle,12,color(R.color.muted)).setPadding(0,dp(2),0,dp(2));
        head.addView(roundAction("＋",addLabel,create,true));
        if (close != null) head.addView(roundAction("×","返回",close,false));
    }

    private View roundAction(String icon, String label, Runnable run, boolean blue) {
        TextView control = new TextView(requireContext());
        control.setText(icon);
        control.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,23);
        control.setGravity(Gravity.CENTER);
        control.setTextColor(blue ? android.graphics.Color.WHITE : color(R.color.ink));
        control.setContentDescription(label);
        control.setBackground(new android.graphics.drawable.InsetDrawable(
                rounded(blue ? 0xff3063d5 : color(R.color.card_surface),20),dp(4)));
        control.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        control.setOnClickListener(v -> run.run());
        control.setFocusable(true);
        return control;
    }

    MaterialButton primary(String title, Runnable run) {
        MaterialButton button = add(action(title,run));
        stylePrimary(button);
        return button;
    }

    private void stylePrimary(MaterialButton button) {
        button.setStrokeWidth(0);
        button.setMinHeight(dp(51));
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setTextSize(16);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setTextColor(color(R.color.ink));
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color(R.color.lime)));
        button.setCornerRadius(dp(17));
        button.setElevation(0);
    }

    MaterialButton row(LinearLayout box, String title, Runnable click) {
        MaterialButton button = action(title, click);
        button.setStrokeWidth(0);
        button.setTextColor(color(R.color.ink));
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setTextSize(15);
        button.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        box.addView(button, -1, -2);
        return button;
    }

    LinearLayout column() {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    MaterialButton action(String label, Runnable onClick) {
        MaterialButton button = new MaterialButton(requireContext(), null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(label);
        button.setAllCaps(false);
        button.setPadding(dp(8), dp(8), dp(8), dp(8));
        button.setMinHeight(dp(52));
        if (onClick != null) button.setOnClickListener(v -> onClick.run());
        return button;
    }

    void pair(String a, Runnable first, String b, Runnable second) {
        LinearLayout row = add(new LinearLayout(requireContext()));
        row.addView(action(a, first), new LinearLayout.LayoutParams(0, -2, 1));
        Space gap = new Space(requireContext());
        row.addView(gap, dp(8), 1);
        row.addView(action(b, second), new LinearLayout.LayoutParams(0, -2, 1));
    }

    /** One-shot navigation after a confirmed quick add, including rotation during the write. */
    void returnToSource() {
        if (binding == null) return;
        binding.getRoot().post(() -> {
            if (binding == null || !isResumed()) return;
            var controller = androidx.navigation.fragment.NavHostFragment.findNavController(this);
            if (controller.getCurrentDestination() != null &&
                    getParentFragmentManager().getPrimaryNavigationFragment() == this)
                controller.popBackStack();
        });
    }

    void show(Dialog dialog) {
        dialogs.add(dialog);
        dialog.setOnDismissListener(ignored -> dialogs.remove(dialog));
        dialog.show();
    }

    void choose(String title, List<String> labels, IntConsumer selected) {
        show(new MaterialAlertDialogBuilder(requireContext()).setTitle(title)
                .setItems(labels.toArray(new String[0]), (d, i) -> selected.accept(i))
                .setNegativeButton("取消", null).create());
    }

    @Override protected void confirm(String title, String message, String accept, Runnable action) {
        show(new MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(message)
                .setNegativeButton("取消", null).setPositiveButton(accept, (d,i) -> action.run()).create());
    }

    void date(String day, Consumer<String> update) {
        LocalDate now = LocalDate.parse(day);
        show(new DatePickerDialog(requireContext(), (picker, y, m, d) ->
                update.accept(LocalDate.of(y, m + 1, d).toString()), now.getYear(),
                now.getMonthValue() - 1, now.getDayOfMonth()));
    }

    class Form {
        final LinearLayout fields = column();
        Form() {
            fields.setPadding(dp(20), dp(10), dp(20), dp(4));
        }

        EditText input(String label, String value, boolean number) {
            TextInputLayout wrapper = new TextInputLayout(requireContext());
            TextInputEditText input = new TextInputEditText(wrapper.getContext());
            input.setInputType(number ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                    : InputType.TYPE_CLASS_TEXT);
            input.setSaveEnabled(false);
            input.setText(value);
            wrapper.setHint(label);
            wrapper.addView(input, -1, -2);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = dp(8);
            fields.addView(wrapper, params);
            return input;
        }

        EditText amount(String label, BigDecimal value) {
            return input(label, value == null ? "" : value.toPlainString(), true);
        }

        Spinner list(String title, List<String> choices, String selected) {
            TextView label = new TextView(requireContext());
            label.setText(title);
            label.setPadding(0, dp(10), 0, 0);
            fields.addView(label);
            Spinner selector = new Spinner(requireContext());
            selector.setContentDescription(title);
            ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(),
                    android.R.layout.simple_spinner_item, choices);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            selector.setAdapter(adapter);
            selector.setSelection(Math.max(choices.indexOf(selected), 0));
            fields.addView(selector, -1, dp(48));
            return selector;
        }

        AlertDialog open(String title, String positive, Runnable save) {
            ScrollView scroll = new ScrollView(requireContext());
            scroll.addView(fields);
            AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(title).setView(scroll).setNegativeButton("取消", null)
                    .setPositiveButton(positive, null).create();
            show(dialog);
            if (save != null) dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    save.run();
                    dialog.dismiss();
                } catch (IllegalArgumentException ex) {
                    toast(ex.getMessage());
                }
            });
            return dialog;
        }
    }

    /** Editable local values in a scrollable sheet with a fixed action dock. */
    final class Sheet {
        final LinearLayout fields = column();
        final com.google.android.material.bottomsheet.BottomSheetDialog dialog =
                new com.google.android.material.bottomsheet.BottomSheetDialog(requireContext());

        EditText input(String title, String value, boolean decimal) {
            LinearLayout pair = line(fields);
            boolean stacked = getResources().getConfiguration().fontScale > 1.3f;
            if (stacked) pair.setOrientation(LinearLayout.VERTICAL);
            TextView name = caption(pair,title,14,color(R.color.ink));
            if (!stacked) name.setLayoutParams(new LinearLayout.LayoutParams(dp(112),-2));
            EditText field = new androidx.appcompat.widget.AppCompatEditText(requireContext());
            field.setBackground(rounded(dark() ? color(R.color.edge) : 0xfff2f5fc,10));
            field.setPadding(dp(13),dp(11),dp(13),dp(11));
            field.setMinHeight(dp(50));
            field.setTextSize(16);
            field.setTextColor(color(R.color.ink));
            field.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            field.setInputType(decimal ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                    : InputType.TYPE_CLASS_TEXT);
            field.setSaveEnabled(false);
            field.setText(value);
            field.setSelectAllOnFocus(true);
            field.setId(View.generateViewId());
            name.setLabelFor(field.getId());
            pair.addView(field,-1,-2);
            if (!stacked) flex(field);
            pair.setPadding(0,0,0,dp(11));
            return field;
        }

        EditText amount(String title, BigDecimal value) {
            return input(title, value == null ? "" : value.toPlainString(),true);
        }

        Dialog open(String title, String accept, Runnable save) {
            LinearLayout panel = column();
            panel.setPadding(dp(10),dp(10),dp(10),dp(8));
            View grip = new View(requireContext());
            grip.setBackground(rounded(color(R.color.edge),2));
            LinearLayout.LayoutParams gripSize = new LinearLayout.LayoutParams(dp(40),dp(4));
            gripSize.gravity = Gravity.CENTER;
            panel.addView(grip,gripSize);
            LinearLayout head = line(panel);
            head.setPadding(dp(10),0,0,0);
            TextView heading = caption(head,title,18,color(R.color.ink));
            heading.setTypeface(Typeface.DEFAULT_BOLD);
            flex(heading);
            head.addView(roundAction("×","收起",dialog::cancel,false));
            androidx.core.widget.NestedScrollView scroll = new androidx.core.widget.NestedScrollView(requireContext());
            fields.setPadding(dp(4),dp(6),dp(4),dp(2));
            scroll.addView(fields);
            panel.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
            if (save!=null) {
                divider(panel,5);
                MaterialButton commit = action(accept, () -> {
                    if (!dialog.isShowing()) return;
                    try {
                        save.run();
                        dialog.dismiss();
                    } catch (IllegalArgumentException invalid) {
                        toast(invalid.getMessage());
                    }
                });
                stylePrimary(commit);
                panel.addView(commit,-1,-2);
            }
            dialog.setContentView(panel);
            android.widget.FrameLayout frame = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (frame != null) {
                GradientDrawable surface = rounded(color(R.color.card_surface),28);
                int r = dp(28);
                surface.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
                frame.setBackground(surface);
                panel.setBackground(surface.getConstantState().newDrawable().mutate());
            }
            dialog.getBehavior().setMaxHeight((int)(getResources().getDisplayMetrics().heightPixels * .93));
            dialog.getBehavior().setSkipCollapsed(true);
            dialog.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
            show(dialog);
            return dialog;
        }
    }

    static BigDecimal number(EditText input) {
        String raw = input.getText().toString().trim();
        if (raw.isEmpty()) return null;
        if (!raw.matches("[0-9]{1,7}(\\.[0-9]{1,6})?")) throw new IllegalArgumentException("请输入非负数字，最多六位小数");
        return new BigDecimal(raw);
    }

    void top() {
        if (binding != null) ((View) binding.content.getParent()).scrollTo(0, 0);
    }

    @Override public void onDestroyView() {
        for (Dialog dialog : new ArrayList<>(dialogs)) dialog.dismiss();
        dialogs.clear();
        super.onDestroyView();
    }
}
