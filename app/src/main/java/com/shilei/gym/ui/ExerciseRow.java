package com.shilei.gym.ui;

import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.Entry;

/** Shared exercise identity and hit target for the calendar, editor, picker and library. */
final class ExerciseRow {
    private ExerciseRow() {}

    static LinearLayout card(TrainingPage page,LinearLayout box) {
        box.setPadding(page.dp(13),page.dp(12),page.dp(13),page.dp(12));
        return page.line(box);
    }

    static LinearLayout panel(TrainingPage page,LinearLayout parent,int color) {
        var row=page.line(parent);
        row.setBackground(ViewStyles.round(row.getContext(),20,row.getContext().getColor(color)));
        row.setPadding(page.dp(12),page.dp(10),page.dp(12),page.dp(10));
        ((LinearLayout.LayoutParams)row.getLayoutParams()).bottomMargin=page.dp(10);
        return row;
    }

    static String summary(Entry entry) {
        long warm=entry.sets.stream().filter(r -> r.warmup).count();
        String extra=(entry.supersetId==null?"":" · 超级组")+(warm==0?"":" · 热身 "+warm+" 组");
        if (entry.sets.stream().anyMatch(r -> r.dropId!=null)) extra+=" · 递减";
        return PlanFillUi.summary(entry)+extra;
    }

    static TextView label(TrainingPage page,LinearLayout row,String id,String name,String brief) {
        var c=row.getContext();
        row.addView(ExerciseIcon.create(c,id),page.dp(52),page.dp(52));
        SpannableString title=new SpannableString(name+"\n"+brief);
        title.setSpan(new StyleSpan(Typeface.BOLD),0,name.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setSpan(new ForegroundColorSpan(c.getColor(R.color.ink)),0,name.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setSpan(new RelativeSizeSpan(1.25f),0,name.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        var text=page.label(row,"",13,false);
        text.setText(title);
        text.setLineSpacing(page.dp(4),1);
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.setPadding(page.dp(12),0,page.dp(4),0);
        text.setMinHeight(page.dp(52));
        return text;
    }

    static void click(TrainingPage page,LinearLayout row,TextView text,boolean arrow,Runnable action) {
        if (arrow) {
            var end=new ImageView(row.getContext());
            end.setImageResource(R.drawable.v22_chevron);
            row.addView(end,page.dp(18),page.dp(18));
        }
        text.setFocusable(true);
        text.setOnClickListener(v -> {
            if (page.page==null) return;
            try { action.run(); }
            catch (IllegalArgumentException invalid) { page.toast(invalid.getMessage()); }
        });
        row.setOnClickListener(v -> text.performClick());
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
}
