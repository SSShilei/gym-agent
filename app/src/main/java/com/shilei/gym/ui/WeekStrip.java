package com.shilei.gym.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.shilei.gym.R;
import com.shilei.gym.data.State;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.training.Planning;
import java.time.*;
import java.util.function.Consumer;

/** Same calendar and day semantics on Today and Plan. */
public final class WeekStrip {
    private WeekStrip() {}
    public static void bind(LinearLayout box, State state, String day, String heading,
                            Runnable datePicker, Runnable survey, Consumer<String> select) {
        Context c=box.getContext();
        int pad=dp(c,10);
        box.setPadding(pad,dp(c,3),pad,dp(c,8));
        LocalDate monday=LocalDate.parse(day).with(DayOfWeek.MONDAY);
        LinearLayout head=new LinearLayout(c), strip=new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(head,-1,-2);
        box.addView(strip,-1,-2);
        int days=0;
        for(int i=0;i<7;i++) {
            LocalDate date=monday.plusDays(i);
            String key=date.toString();
            boolean done=state.sessions.stream().anyMatch(w -> key.equals(w.day) && TrainingStats.validSession(w));
            boolean planned=state.plan(key)!=null;
            boolean active=key.equals(day);
            if(done||planned) days++;
            LinearLayout cell=new LinearLayout(c);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setMinimumHeight(dp(c,62));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
            lp.setMargins(dp(c,2),0,dp(c,2),0);
            strip.addView(cell,lp);
            if(active) cell.setBackground(round(c,14,c.getColor(R.color.v22_primary)));
            cell.setSelected(active);
            cell.setOnClickListener(v -> select.accept(key));
            cell.setContentDescription(key+(done?" 已练":planned?" 有计划":Planning.resting(state,key)?" 休息":" 未安排"));
            int white=Color.WHITE;
            cell.addView(text(c,"一二三四五六日".substring(i,i+1),13,false,active?white:c.getColor(R.color.muted)));
            cell.addView(text(c,Integer.toString(date.getDayOfMonth()),18,true,active?white:c.getColor(R.color.ink)));
            View dot=new View(c);
            dot.setBackground(round(c,4,active?white:0xff739ffe));
            dot.setVisibility(done||planned?View.VISIBLE:View.INVISIBLE);
            cell.addView(dot,dp(c,5),dp(c,5));
        }
        TextView title=text(c,heading==null?"本周 · "+days+" 个训练日":heading,heading==null?13:14,true,
                c.getColor(heading==null?R.color.ink:R.color.pine));
        title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        title.setPadding(dp(c,6),0,0,0);
        title.setMinHeight(dp(c,48));
        if(datePicker!=null) {
            title.setOnClickListener(v -> datePicker.run());
            title.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.v22_chevron,0);
        }
        if(c.getResources().getConfiguration().fontScale>1.15f || c.getResources().getConfiguration().screenWidthDp<=320)
            head.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        else {
            head.addView(title,-2,-2);
            head.addView(new View(c),new LinearLayout.LayoutParams(0,0,1));
        }
        TextView ai=text(c,"AI 排课",13,true,c.getColor(R.color.pine));
        ai.setBackground(round(c,13,c.getColor(R.color.blue_panel)));
        ai.setPadding(pad,dp(c,7),pad,dp(c,7));
        ai.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.v22_sparkle,0,0,0);
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(ai,ai.getTextColors());
        ai.setCompoundDrawablePadding(dp(c,4));
        ai.setOnClickListener(v -> survey.run());
        head.addView(ai,-2,-2);
        head.post(() -> {
            android.graphics.Rect bounds=new android.graphics.Rect();
            ai.getHitRect(bounds);
            bounds.top=0;
            bounds.bottom=head.getHeight();
            head.setTouchDelegate(new android.view.TouchDelegate(bounds,ai));
        });
    }
    public static GradientDrawable round(Context c,int radius,int color) {
        GradientDrawable out=new GradientDrawable();
        out.setCornerRadius(dp(c,radius));
        out.setColor(color);
        return out;
    }
    public static TextView text(Context c,String value,int size,boolean bold,int color) {
        TextView t=new TextView(c);
        t.setGravity(Gravity.CENTER);
        t.setText(value);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setIncludeFontPadding(false);
        if(bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private static int dp(Context c,int n) { return Math.round(n*c.getResources().getDisplayMetrics().density); }
}
