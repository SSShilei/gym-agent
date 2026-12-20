package com.shilei.gym.assistant;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import com.shilei.gym.R;
import com.shilei.gym.ui.ViewStyles;
import java.time.LocalDate;
import java.util.Objects;

/** View-only chat elements. The owning fragment supplies already validated domain actions. */
final class ChatCards {
    private final LinearLayout feed;
    private final Context context;
    ChatCards(LinearLayout feed) {
        this.feed=feed;
        context=feed.getContext();
    }
    private int color(int id) {return context.getColor(id);}
    private int dp(int n) {return Math.round(n*context.getResources().getDisplayMetrics().density);}
    private LinearLayout box(boolean vertical) {
        LinearLayout layout=new LinearLayout(context);
        layout.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        return layout;
    }
    private void put(LinearLayout into,View view,int margin) {
        var params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(margin);
        into.addView(view,params);
    }
    private GradientDrawable rounded(int color,int radius) {
        return ViewStyles.round(context,radius,color(color));
    }
    private TextView label(String name,int size,int color,boolean bold) {
        TextView t=new TextView(context);
        t.setText(name);
        t.setTextColor(color(color));
        t.setIncludeFontPadding(false);
        t.setTextSize(size);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private void click(View view,Runnable action) {
        view.setOnClickListener(v->action.run());
        view.setForeground(new RippleDrawable(ColorStateList.valueOf(0x203163D8),null,
                rounded(R.color.card_surface,14)));
    }
    TextView message(String value,boolean mine) {
        LinearLayout row=box(false);
        row.setGravity(mine?Gravity.END:Gravity.START);
        if(mine)row.setPaddingRelative(dp(44),0,0,0);
        else {
            ImageView avatar=new ImageView(context);
            avatar.setImageResource(R.drawable.v22_robot);
            avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            var params=new LinearLayout.LayoutParams(dp(31),dp(31));
            params.setMarginEnd(dp(10));
            params.topMargin=dp(3);
            row.addView(avatar,params);
        }
        TextView body=label(value,15,R.color.ink,false);
        body.setLineSpacing(dp(4),1);
        if(mine){
            body.setPadding(dp(15),dp(11),dp(15),dp(11));
            var bg=rounded(R.color.blue_panel,18);
            int full=dp(18),cut=dp(5);
            bg.setCornerRadii(new float[]{full,full,cut,cut,full,full,full,full});
            body.setBackground(bg);
        }else body.setPadding(0,dp(7),dp(4),dp(6));
        row.addView(body,-2,-2);
        put(feed,row,16);
        return body;
    }
    LinearLayout card(int icon,String caption,String tag,boolean done,boolean suggestions) {
        return card(icon,caption,tag,done,suggestions,null);
    }
    LinearLayout card(int icon,String caption,String tag,boolean done,boolean suggestions,Runnable detail) {
        var card=box(true);
        int surface=color(R.color.card_surface);
        int tile=color(suggestions?R.color.pink_panel:R.color.blue_panel);
        var bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{
                ColorUtils.blendARGB(surface,tile,.4f),surface,
                ColorUtils.blendARGB(surface,tile,suggestions?0f:.28f)});
        bg.setCornerRadius(dp(21));
        card.setBackground(bg);
        int padding=dp(context.getResources().getConfiguration().screenWidthDp<=360?12:15);
        card.setPadding(padding,padding,padding,padding);
        var heading=box(false);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        int tint=suggestions?R.color.pink_text:R.color.pine;
        TextView name=label(caption,12,tint,true);
        var mark=Objects.requireNonNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(context,icon)).mutate();
        mark.setTint(color(tint));
        mark.setBounds(0,0,dp(16),dp(16));
        name.setCompoundDrawablesRelative(mark,null,null,null);
        name.setCompoundDrawablePadding(dp(5));
        heading.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        TextView status=label(tag,12,done?R.color.coach22_green:R.color.pine,false);
        if(detail==null)status.setBackground(rounded(done?R.color.coach22_mint:R.color.blue_panel,18));
        else {
            status.setTextColor(color(R.color.v22_active));
            status.setMinHeight(dp(44));
            status.setGravity(Gravity.CENTER);
            click(status,detail);
        }
        status.setPadding(dp(9),dp(5),dp(9),dp(5));
        heading.addView(status);
        card.addView(heading,-1,-2);
        put(feed,card,12);
        return card;
    }
    void title(LinearLayout card,String title,String subtitle) {
        put(card,label(title,18,R.color.ink,true),7);
        detail(card,subtitle);
    }
    void detail(LinearLayout card,String text) {
        TextView line=label(text,13,R.color.muted,false);
        line.setLineSpacing(dp(2),1);
        put(card,line,6);
    }
    void dates(LinearLayout card,LocalDate monday,String[] names,java.util.function.IntConsumer choose) {
        var row=box(false);
        row.setBaselineAligned(false);
        for(int index=0;index<7;index++) {
            final int i=index;
            boolean lift=names[i]!=null;
            int tint=lift?R.color.pine:R.color.muted;
            var cell=box(true);
            cell.setGravity(Gravity.CENTER);
            cell.setMinimumHeight(dp(61));
            cell.setPadding(0,dp(5),0,dp(5));
            cell.setBackground(rounded(lift?R.color.blue_panel:R.color.fog,11));
            String week="一二三四五六日".substring(i,i+1);
            var date=monday.plusDays(i);
            cell.setContentDescription("周"+week+" "+date+" "+(lift?names[i]:"无导入训练"));
            TextView dayName=label(week,12,tint,false);
            dayName.setGravity(Gravity.CENTER);
            cell.addView(dayName,-1,-2);
            var n=label(String.valueOf(date.getDayOfMonth()),14,tint,true);
            n.setGravity(Gravity.CENTER);
            n.setPadding(0,dp(3),0,dp(5));
            cell.addView(n,-1,-2);
            View dot=new View(context);
            dot.setBackground(rounded(R.color.coach22_primary,5));
            if(!lift)dot.setVisibility(View.INVISIBLE);
            cell.addView(dot,dp(5),dp(5));
            click(cell,()->choose.accept(i));
            var params=new LinearLayout.LayoutParams(0,-1,1);
            if(i>0)params.setMarginStart(dp(4));
            row.addView(cell,params);
        }
        put(card,row,12);
    }
    void delta(LinearLayout card,String title,String diff) {
        View rule=new View(context);
        rule.setBackgroundColor(color(R.color.edge));
        put(card,rule,10);
        rule.getLayoutParams().height=dp(1);
        int breakAt=diff.indexOf('\n');
        if(breakAt>0)diff=diff.substring(0,breakAt)+" 等";
        boolean stack=context.getResources().getConfiguration().fontScale>1.25f || diff.length()>15;
        var row=box(stack);
        row.addView(label(title,13,R.color.ink,false),stack?new LinearLayout.LayoutParams(-1,-2):
                new LinearLayout.LayoutParams(0,-2,1));
        var target=label(diff,13,R.color.pine,true);
        if(stack)target.setPadding(0,dp(4),0,0);
        row.addView(target);
        put(card,row,9);
    }
    void revealTop(LinearLayout body) {
        body.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
            @Override public void onLayoutChange(View v,int l,int t,int r,int b,int oldL,int oldT,int oldR,int oldB){
                v.removeOnLayoutChangeListener(this);
                if(v.isShown())v.requestRectangleOnScreen(new android.graphics.Rect(0,0,v.getWidth(),
                        Math.min(v.getHeight()+dp(12),dp(360))),false);
            }
        });
    }
    void actions(LinearLayout card,String quiet,Runnable drill,String primary,boolean hot,Runnable apply) {
        var row=box(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView link=label(quiet+"  ›",13,R.color.pine,true);
        link.setMinHeight(dp(48));
        link.setGravity(Gravity.CENTER_VERTICAL);
        link.setPadding(dp(5),0,dp(12),0);
        click(link,drill);
        row.addView(link);
        TextView main=label(primary,15,hot?android.R.color.white:R.color.ink,true);
        main.setGravity(Gravity.CENTER);
        main.setPadding(dp(6),dp(7),dp(6),dp(7));
        main.setMinHeight(dp(46));
        main.setBackground(rounded(hot?R.color.coach22_primary:R.color.lime,13));
        row.addView(main,new LinearLayout.LayoutParams(0,-2,1));
        put(card,row,10);
        click(main,apply);
    }
}
