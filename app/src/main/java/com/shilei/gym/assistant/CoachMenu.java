package com.shilei.gym.assistant;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.appcompat.content.res.AppCompatResources;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.shilei.gym.R;
import java.util.Objects;

/** Shared compact sheet for navigation and local shortcuts. No network or database access. */
final class CoachMenu extends BottomSheetDialog {
    private final LinearLayout list, panel;
    LinearLayout body() { return list; }
    void pin(View button) { panel.addView(button,-1,-2); }
    private final Context context;

    CoachMenu(Context context,String name) {
        super(context);
        this.context=context;
        panel=new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14),dp(10),dp(14),dp(12));
        var background=fill(R.color.card_surface);
        int r=dp(28);
        background.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        panel.setBackground(background);
        View handle=new View(context);
        handle.setBackground(fill(R.color.edge));
        var grip=new LinearLayout.LayoutParams(dp(40),dp(4));
        grip.gravity=Gravity.CENTER_HORIZONTAL;
        panel.addView(handle,grip);
        LinearLayout row=new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=new TextView(context);
        title.setText(name);
        title.setTextSize(18);
        title.setTextColor(context.getColor(R.color.ink));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(6),0,0,0);
        row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton close=new ImageButton(context);
        close.setContentDescription("收起");
        close.setImageResource(R.drawable.coach22_plus);
        close.setRotation(45);
        close.setBackground(null);
        close.setOnClickListener(v->dismiss());
        row.addView(close,dp(48),dp(48));
        panel.addView(row,-1,-2);
        var scroll=new androidx.core.widget.NestedScrollView(context);
        list=new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list,-1,-2);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(panel,new ViewGroup.LayoutParams(-1,-2));
        getBehavior().setMaxHeight(dp((int)(context.getResources().getConfiguration().screenHeightDp*.92f)));
        getBehavior().setSkipCollapsed(true);
        getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }
    private int dp(int n){return Math.round(n*context.getResources().getDisplayMetrics().density);}
    private GradientDrawable fill(int tint) {
        var bg=new GradientDrawable();
        bg.setColor(context.getColor(tint));
        bg.setCornerRadius(dp(15));
        return bg;
    }
    void option(String name,Runnable click) {
        TextView item=new TextView(context);
        item.setText(name);
        item.setTextSize(15);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setTextColor(context.getColor(R.color.ink));
        item.setPadding(dp(14),dp(11),dp(14),dp(11));
        item.setLineSpacing(dp(3),1);
        item.setMinHeight(dp(52));
        var background=fill(R.color.card_surface);
        background.setStroke(dp(1),context.getColor(R.color.edge));
        item.setBackground(background);
        if(click!=null) {
            var arrow=Objects.requireNonNull(AppCompatResources.getDrawable(context,R.drawable.v22_chevron));
            arrow.setBounds(0,0,dp(17),dp(17));
            item.setCompoundDrawablesRelative(null,null,arrow,null);
            item.setCompoundDrawablePadding(dp(10));
            item.setOnClickListener(v->{dismiss();click.run();});
        }
        var params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(9);
        list.addView(item,params);
    }
}
