package com.shilei.gym.assistant;

import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.appcompat.content.res.AppCompatResources;
import com.shilei.gym.R;
import com.shilei.gym.ui.TextChanges;
import com.shilei.gym.ui.ViewStyles;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;

/** One view-owned window, with no retained Activity, query or reference state. */
final class CoachOverlays extends Dialog {
    private final LinearLayout panel;
    private final Window window;
    private final Context context;
    CoachOverlays(Context c) {
        super(c);
        context=c;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        window=Objects.requireNonNull(getWindow());
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        panel=column();
        setCanceledOnTouchOutside(true);
    }
    private int dp(int v){return Math.round(v*context.getResources().getDisplayMetrics().density);}
    private LinearLayout column(){
        var v=new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }
    private TextView row(String text,int icon,Runnable onClick){
        var v=new TextView(context);
        v.setText(text);
        v.setTextSize(16);
        v.setMinHeight(dp(50));
        v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        v.setTextColor(context.getColor(R.color.ink));
        v.setPadding(dp(12),dp(8),dp(12),dp(8));
        if(icon!=0){
            var d=Objects.requireNonNull(AppCompatResources.getDrawable(context,icon)).mutate();
            d.setTint(context.getColor(R.color.ink));
            d.setBounds(0,0,dp(22),dp(22));
            v.setCompoundDrawablesRelative(d,null,null,null);
            v.setCompoundDrawablePadding(dp(12));
        }
        if(onClick!=null){
            v.setOnClickListener(view->{dismiss();onClick.run();});
            v.setBackgroundResource(android.R.drawable.list_selector_background);
        }
        return v;
    }
    private void rule(){
        View line=new View(context);
        line.setBackgroundColor(context.getColor(R.color.edge));
        var lp=new LinearLayout.LayoutParams(-1,dp(1));
        lp.setMargins(dp(10),dp(4),dp(10),dp(4));
        panel.addView(line,lp);
    }
    void plus(View anchor,Runnable skills,Runnable plan,Runnable record,Runnable action,Runnable endTopic){
        var scroller=new ScrollView(context);
        panel.setPadding(dp(6),dp(4),dp(6),dp(4));
        panel.addView(row("教练技能  ›",R.drawable.v22_sparkle,skills));
        rule();
        panel.addView(row("引用计划",R.drawable.tab_week,plan));
        panel.addView(row("引用记录",R.drawable.coach22_history,record));
        panel.addView(row("选择动作",R.drawable.v22_dumbbell,action));
        if(endTopic!=null)panel.addView(row("结束本次讨论",R.drawable.coach_write,endTopic));
        scroller.addView(panel);
        scroller.setBackground(ViewStyles.round(context,16,context.getColor(R.color.card_surface)));
        setContentView(scroller);
        Rect frame=new Rect();
        anchor.getWindowVisibleDisplayFrame(frame);
        int[] pos=new int[2];
        anchor.getLocationOnScreen(pos);
        int width=Math.min(frame.width()-dp(24),dp(218));
        int available=Math.max(dp(106),pos[1]-frame.top-dp(10));
        panel.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        int height=Math.min(panel.getMeasuredHeight(),available);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        window.setGravity(Gravity.TOP|Gravity.START);
        var lp=window.getAttributes();
        lp.x=dp(14);
        lp.y=Math.max(0,pos[1]-frame.top-height-dp(5));
        window.setAttributes(lp);
        show();
        window.setLayout(width,height);
    }

    static int group(long time,LocalDate now,ZoneId zone){
        LocalDate day=Instant.ofEpochMilli(time).atZone(zone).toLocalDate();
        return !day.isBefore(now)?0:day.equals(now.minusDays(1))?1:day.isAfter(now.minusDays(7))?2:3;
    }
    private ImageButton icon(int drawable,String label,Runnable click){
        var b=new ImageButton(context);
        b.setImageResource(drawable);
        b.setBackground(null);
        b.setContentDescription(label);
        b.setOnClickListener(v->click.run());
        return b;
    }
    void drawer(List<ChatViewModel.Item> history,String id,Runnable create,
                Consumer<ChatViewModel.Item> open,Consumer<ChatViewModel.Item> manage,
                Runnable goals,Runnable settings){
        var bg=ViewStyles.round(context,16,context.getColor(R.color.card_surface));
        float r=dp(20);
        bg.setCornerRadii(new float[]{0,0,r,r,r,r,0,0});
        panel.setBackground(bg);
        panel.setPadding(dp(12),dp(18),dp(12),dp(14));
        var top=new LinearLayout(context);
        TextView title=row("对话",0,null);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(24);
        top.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        var search=new EditText(context);
        search.setHint("搜索本机会话");
        search.setSingleLine();
        search.setVisibility(View.GONE);
        top.addView(icon(R.drawable.coach_search,"搜索对话",()->{
            if(search.getVisibility()==View.VISIBLE){
                search.setText("");
                search.setVisibility(View.GONE);
            }else{
                search.setVisibility(View.VISIBLE);
                search.requestFocus();
                search.post(()->context.getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .showSoftInput(search,0));
            }
        }),dp(48),dp(48));
        top.addView(icon(R.drawable.coach_write,"新建对话",()->{dismiss();create.run();}),dp(48),dp(48));
        panel.addView(top);
        panel.addView(search,-1,-2);
        var list=column();
        var scroll=new ScrollView(context);
        scroll.addView(list);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        var counts=new HashMap<String,Integer>();
        for(var item:history)counts.merge(item.title(),1,Integer::sum);
        Consumer<String> filter=term->{
            list.removeAllViews();
            int previous=-1;
            ZoneId zone=ZoneId.systemDefault();
            LocalDate now=LocalDate.now(zone);
            for(var item:history){
                if(!(item.title()+" "+item.detail()).toLowerCase(Locale.ROOT).contains(term.trim().toLowerCase(Locale.ROOT)))continue;
                int bucket=group(item.updated(),now,zone);
                if(bucket!=previous){
                    var section=row(List.of("今天","昨天","近 7 天","更早").get(bucket),0,null);
                    section.setTextSize(13);
                    section.setTextColor(context.getColor(R.color.muted));
                    list.addView(section);
                    previous=bucket;
                }
                String stamp=counts.get(item.title())>1 ? " · "+Instant.ofEpochMilli(item.updated()).atZone(zone)
                        .format(java.time.format.DateTimeFormatter.ofPattern("M/d HH:mm",Locale.CHINA)):"";
                var label=row(item.title()+stamp+(item.pending()?"  · 待确认":""),0,()->open.accept(item));
                label.setContentDescription(item.title()+" · "+item.detail());
                label.setMaxLines(1);
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setOnLongClickListener(v->{dismiss();manage.accept(item);return true;});
                androidx.core.view.ViewCompat.replaceAccessibilityAction(label,
                        androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                        "管理会话",(view,args)->view.performLongClick());
                if(item.id().equals(id)){
                    label.setSelected(true);
                    label.setBackground(ViewStyles.round(context,12,context.getColor(R.color.blue_panel)));
                    label.setTextColor(context.getColor(R.color.pine));
                }
                list.addView(label);
            }
            if(previous<0)list.addView(row(term.isBlank()?"还没有会话":"没有匹配的会话",0,null));
        };
        TextChanges.after(search,s->filter.accept(s.toString()));
        filter.accept("");
        rule();
        panel.addView(row("目标与复查",R.drawable.coach_flag,goals));
        panel.addView(row("教练设置",R.drawable.tab_settings,settings));
        setContentView(panel);
        window.setGravity(Gravity.START);
        window.setWindowAnimations(android.R.style.Animation_Translucent);
        window.setDimAmount(.53f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        show();
        window.setLayout(Math.round(context.getResources().getDisplayMetrics().widthPixels*.8f),-1);
        panel.setTranslationX(-context.getResources().getDisplayMetrics().widthPixels*.8f);
        panel.animate().translationX(0).setDuration(180).start();
    }
}
