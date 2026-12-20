package com.shilei.gym.assistant;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.*;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.view.ViewCompat;
import com.shilei.gym.R;
import com.shilei.gym.data.State;
import com.shilei.gym.training.LocalChanges;
import com.shilei.gym.ui.LocalPanels;
import com.shilei.gym.ui.Units;
import com.shilei.gym.ui.ViewStyles;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Local preview owned by a single visible conversation. A row tap never writes a plan. */
final class InlineSuggestions {
    private final CoachFragment host;
    private final ChatViewModel model;
    private final ChatViewModel.Page owner;
    private final State snapshot;
    private final Context context;
    private final LinearLayout body,days,items;
    private final TextView date;
    private final List<String> dates;
    private final Set<String> selected=new HashSet<>();
    private String day;
    private LocalChanges.Preview preview;
    private boolean submitted;
    private int request;

    InlineSuggestions(CoachFragment host,ChatViewModel model,State snapshot,LinearLayout card,boolean standalone) {
        this.host=host;
        this.model=model;
        this.snapshot=snapshot;
        this.owner=host.page();
        context=card.getContext();
        dates=ChatViewModel.planDays(snapshot);
        day=standalone && owner.day()!=null && dates.contains(owner.day())?owner.day():dates.isEmpty()?null:dates.get(0);
        var head=new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(head,-1,-2);
        var title=label("下次训练建议",15,R.color.ink,true);
        head.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        date=label("",13,R.color.v22_active,false);
        head.addView(date);
        body=column(card);
        days=column(body);
        items=column(body);
        days.setVisibility(View.GONE);
        body.setVisibility(standalone?View.VISIBLE:View.GONE);
        if(!standalone){
            arrow(title,false);
            title.setOnClickListener(v->{
                boolean open=body.getVisibility()!=View.VISIBLE;
                body.setVisibility(open?View.VISIBLE:View.GONE);
                arrow(title,open);
                if(open && items.getChildCount()==0)load(true);
                else if(open)reveal();
                date.setVisibility(open?View.VISIBLE:View.GONE);
            });
        }
        if(dates.size()>1){
            date.setOnClickListener(v->{
                if(submitted)return;
                if(days.getVisibility()==View.VISIBLE)closeDates();
                else openDates();
            });
        }
        if(standalone)load(false);
    }

    private int dp(int n){return Math.round(n*context.getResources().getDisplayMetrics().density);}
    private LinearLayout column(LinearLayout parent) {
        var box=new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        parent.addView(box,-1,-2);
        return box;
    }
    private TextView label(String text,int size,int color,boolean strong){
        var view=ViewStyles.text(context,text,size,strong,context.getColor(color));
        view.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        view.setMinHeight(dp(48));
        return view;
    }
    private void arrow(TextView title,boolean open){
        title.setText(open?"下次训练建议  ⌃":"下次训练建议  ⌄");
        ViewCompat.setStateDescription(title,open?"已展开":"已收起");
    }
    private String shortDay(String value){
        return LocalDate.parse(value).format(DateTimeFormatter.ofPattern("M月d日 E",Locale.CHINA));
    }
    private void reveal(){new ChatCards(body).revealTop(body);}
    private void closeDates(){
        days.setVisibility(View.GONE);
        items.setVisibility(View.VISIBLE);
        date.setText(day==null?"":shortDay(day)+(dates.size()>1?"  ⌄":""));
    }
    private void openDates(){
        days.removeAllViews();
        items.setVisibility(View.GONE);
        days.setVisibility(View.VISIBLE);
        date.setText("取消");
        for(String key:dates){
            var plan=snapshot.plan(key);
            String name=plan.title==null || plan.title.isBlank()?plan.entries.size()+" 个动作":plan.title;
            var link=label(shortDay(key)+"   "+name,14,key.equals(day)?R.color.v22_active:R.color.ink,key.equals(day));
            link.setPadding(dp(12),0,dp(8),0);
            if(key.equals(day))link.setBackground(ViewStyles.round(context,12,context.getColor(R.color.v22_chip)));
            link.setOnClickListener(v->{
                if(key.equals(day)){closeDates();return;}
                day=key;
                load(true);
            });
            days.addView(link,-1,-2);
        }
        reveal();
    }
    private void load(boolean scroll){
        closeDates();
        selected.clear();
        preview=null;
        items.removeAllViews();
        if(day==null){
            note("还没有可调整的训练日。安排训练后再来查看。");
            if(scroll)reveal();
            return;
        }
        int ticket=++request;
        note("正在核对训练记录…");
        var read=model.reviewPreview(owner,snapshot,day);
        var lifecycle=host.getViewLifecycleOwner();
        read.observe(lifecycle,result->{
            read.removeObservers(lifecycle);
            if(ticket!=request || host.page()!=owner || !model.ownsInput(owner))return;
            items.removeAllViews();
            preview=result==null?null:result.preview();
            if(preview==null)note(result==null?"计划已变化，请重新打开建议。":result.message());
            else if(preview.changes().isEmpty())note("这天暂时无需调整，按原计划训练即可。");
            else choices();
            if(scroll && body.isShown())reveal();
        });
    }
    private void note(String text){
        items.addView(label(text,14,R.color.muted,false),-1,-2);
    }
    private void choices(){
        var apply=label("",15,android.R.color.white,true);
        apply.setGravity(Gravity.CENTER);
        apply.setBackground(ViewStyles.round(context,15,context.getColor(R.color.v22_primary)));
        apply.setVisibility(View.GONE);
        for(var change:preview.changes()){
            var row=new CheckedTextView(context,null,0);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinHeight(dp(62));
            row.setTextSize(15);
            row.setTextColor(context.getColor(R.color.ink));
            row.setLineSpacing(dp(3),1);
            row.setPadding(dp(10),dp(9),dp(10),dp(9));
            var box=column(items);
            if(items.getChildCount()>1)((LinearLayout.LayoutParams)box.getLayoutParams()).topMargin=dp(6);
            box.addView(row,-1,-2);
            var why=label(change.reason(),13,R.color.muted,false);
            why.setPadding(dp(10),0,dp(10),dp(8));
            why.setMinHeight(dp(42));
            if(change.sessionId()!=null){
                why.setText(context.getString(R.string.coach_change_evidence,change.reason()));
                why.setOnClickListener(v->LocalPanels.evidence(host,change.sessionId()));
            }
            box.addView(why,-1,-2);
            Runnable paint=()->{
                boolean on=selected.contains(change.entryId());
                row.setChecked(on);
                row.setText(description(change,on));
                var icon=Objects.requireNonNull(AppCompatResources.getDrawable(context,
                        on?R.drawable.v22_check:R.drawable.coach22_plus)).mutate();
                icon.setTint(context.getColor(on?R.color.v22_active:R.color.muted));
                icon.setBounds(0,0,dp(18),dp(18));
                row.setCompoundDrawablesRelative(null,null,icon,null);
                row.setCompoundDrawablePadding(dp(6));
                box.setBackground(on?ViewStyles.round(context,14,context.getColor(R.color.v22_chip)):null);
                why.setVisibility(on?View.VISIBLE:View.GONE);
                apply.setVisibility(selected.isEmpty()?View.GONE:View.VISIBLE);
                apply.setText(context.getString(R.string.coach_apply_changes,selected.size()));
            };
            paint.run();
            row.setOnClickListener(v->{
                if(submitted)return;
                if(!selected.add(change.entryId()))selected.remove(change.entryId());
                paint.run();
                reveal();
            });
        }
        var params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(10);
        items.addView(apply,params);
        apply.setOnClickListener(v->{
            if(submitted || selected.isEmpty() || !model.ownsInput(owner) || !v.isAttachedToWindow() || !v.isShown())return;
            submitted=host.applySuggestions(snapshot,preview,Set.copyOf(selected));
            if(submitted)apply.setEnabled(false);
        });
    }
    private SpannableString description(LocalChanges.Change change,boolean expanded){
        String name=change.title().replaceFirst("^\\d+ · ","");
        String diff=Units.compactChange(Units.changeDetail(change.detail()));
        if(!expanded && diff.contains("\n")){
            int end=diff.indexOf('\n');
            diff=diff.substring(0,end)+(diff.startsWith("自动热身",end+1)?"":" …");
        }
        var text=new SpannableString(name+"\n"+diff);
        int split=name.length()+1;
        text.setSpan(new StyleSpan(Typeface.BOLD),0,name.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new RelativeSizeSpan(.88f),split,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int arrow=text.toString().indexOf("→",split);
        text.setSpan(new ForegroundColorSpan(context.getColor(R.color.muted)),split,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int end=text.toString().indexOf('\n',split);
        if(arrow>=0)text.setSpan(new ForegroundColorSpan(context.getColor(R.color.v22_active)),arrow,
                end>arrow?end:text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }
    LocalChanges.Preview current(){return preview;}
}
