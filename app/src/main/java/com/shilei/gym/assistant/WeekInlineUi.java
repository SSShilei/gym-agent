package com.shilei.gym.assistant;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.shilei.gym.R;
import com.shilei.gym.agent.AssistDecision;
import com.shilei.gym.data.State;
import com.shilei.gym.ui.ViewStyles;
import java.time.*;
import java.util.*;
import java.util.function.*;
import static com.shilei.gym.assistant.WeekInline.Step;

/** One live set of answers owned by one displayed week and revision. No view enters the VM. */
final class WeekInlineUi {
    static final class Memory {
        String owner, scope, explanation;
        Step editing;
        long revision, explanationGrant;
        int scroll=-1;
        final Set<Integer> picked=new TreeSet<>();
        void bind(WeekSessions.View v,State state,LocalDate today,long grant) {
            String thread=v.dataset()+"/"+v.id()+"/"+v.header().monday;
            String key=thread+"/"+v.revision();
            if(!key.equals(scope)){
                boolean preserve=thread.equals(owner) && v.header().inline.days.isEmpty();
                owner=thread;
                scope=key;
                editing=null;
                explanation=null;
                scroll=-1;
                if(!preserve){
                    picked.clear();
                    picked.addAll(v.header().inline.days);
                }
                revision++;
            }
            if(explanationGrant!=grant)explanation=null;
            if(picked.removeIf(i->WeekPlanner.locked(state,v.survey().date(i).toString(),today)))revision++;
        }
        Step step(WeekInline form){
            if(editing!=null)return editing;
            if(form.next()==Step.READY && !picked.containsAll(form.days))return Step.DAYS;
            return form.next();
        }
        void edit(Step step){ editing=step; explanation=null; scroll=-1; revision++; }
        void toggle(int i){ if(!picked.add(i))picked.remove(i); revision++; }
    }
    private final Context ctx;
    private final LinearLayout feed;
    private final ChatCards chat;
    private final WeekSessions.View view;
    private final WeekInline form;
    private final Memory memory;
    private final BooleanSupplier valid;
    private final Consumer<AssistDecision> accept;
    private final Consumer<Step> edit;
    private final State state;
    private final boolean compact;
    private final LocalDate today=LocalDate.now();

    WeekInlineUi(LinearLayout feed,WeekSessions.View view,State state,Memory memory,
                 BooleanSupplier valid,Consumer<AssistDecision> accept,Consumer<Step> edit) {
        this.feed=feed;
        this.ctx=feed.getContext();
        this.chat=new ChatCards(feed);
        this.view=view;
        this.form=view.header().inline;
        this.state=state;
        this.memory=memory;
        this.valid=valid;
        this.accept=accept;
        this.edit=edit;
        var config=ctx.getResources().getConfiguration();
        compact=config.screenWidthDp<360 || config.fontScale>1.25f;
    }
    private int dp(int n){return Math.round(n*ctx.getResources().getDisplayMetrics().density);}
    private int color(int id){return ctx.getColor(id);}
    private TextView label(String text,int size) {
        TextView v=new TextView(ctx);
        v.setText(text);
        v.setGravity(Gravity.CENTER);
        v.setTextSize(size);
        v.setMinHeight(dp(48));
        v.setTextColor(color(R.color.v22_active));
        v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    private void click(View v,Runnable action){
        v.setOnClickListener(unused->{if(valid.getAsBoolean())action.run();});
    }
    private void message(String text,boolean mine,Step step){
        TextView v=chat.message(text,mine);
        v.setTextSize(16);
        if(!mine){
            v.setBackground(null);
            v.setPadding(0,dp(6),0,dp(6));
            v.setTypeface(Typeface.DEFAULT_BOLD);
        }else if(step!=null){
            v.setMinHeight(dp(48));
            v.setContentDescription("修改 · "+text);
            click(v,()->edit.accept(step));
        }
    }
    private LinearLayout row(LinearLayout parent,int indent){
        LinearLayout r=new LinearLayout(ctx);
        r.setGravity(Gravity.CENTER);
        var params=new LinearLayout.LayoutParams(-1,-2);
        params.setMarginStart(dp(indent));
        params.topMargin=dp(5);
        parent.addView(r,params);
        return r;
    }
    private void cell(LinearLayout row,View child){
        var p=new LinearLayout.LayoutParams(0,-2,1);
        p.setMargins(dp(3),dp(2),dp(3),dp(2));
        row.addView(child,p);
    }
    private TextView option(String text){
        TextView v=label(text,15);
        var bg=ViewStyles.round(ctx,12,color(R.color.card_surface));
        v.setBackground(bg);
        return v;
    }
    private void link(String title,Runnable action) {
        TextView v=label(title,14);
        v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        click(v,action);
        row(feed,compact?0:45).addView(v,-1,-2);
    }
    void draw(Runnable custom,Runnable full,Runnable ready){
        LocalDate monday=view.survey().date(0);
        LocalDate current=today.with(DayOfWeek.MONDAY);
        String week=monday.equals(current)?"本周":monday.equals(current.plusWeeks(1))?"下周":monday+" 这一周";
        Step step=memory.step(form);
        message("帮我排"+week+"训练",true,null);
        message(week+"想练几天？",false,null);
        if(step==Step.COUNT){
            LinearLayout r=null;
            for(int i=1;i<=7;i++){
                if(i==1 || compact && i==5)r=row(feed,0);
                String count=String.valueOf(i);
                TextView v=option(count);
                v.setContentDescription("每周练 "+count+" 天");
                click(v,()->accept.accept(WeekInline.fields("",count,0,List.of())));
                cell(r,v);
            }
        }else {
            message(form.target+" 天"+(form.goal.isEmpty()?"":"，主要想"+form.goal),true,Step.COUNT);
        }
        if(step==Step.GOAL){
            message("这周最想达成什么目标？",false,null);
            LinearLayout r=null;
            int i=0;
            for(String goal:com.shilei.gym.agent.WeekSurvey.Key.GOAL.choices){
                if(i++%(compact?1:2)==0)r=row(feed,compact?0:45);
                var v=option(goal);
                click(v,()->accept.accept(WeekInline.fields(goal,"",0,List.of())));
                cell(r,v);
            }
        }
        if(step==Step.MINUTES || step==Step.DAYS || step==Step.READY){
            message("好，每次能练多久？",false,null);
            if(step==Step.MINUTES){
                LinearLayout r=row(feed,compact?0:42);
                for(int n:List.of(30,45,60)){
                    var v=option(n+" 分钟");
                    click(v,()->accept.accept(WeekInline.fields("","",n,List.of())));
                    cell(r,v);
                }
                link("每次不一样  ›",custom);
            }else message(form.overrides.isEmpty()?form.minutes+" 分钟":"按日期设置时长",true,Step.MINUTES);
        }
        if(step==Step.DAYS || step==Step.READY){
            message(week+"哪几天方便？",false,null);
            if(step==Step.DAYS)dayChooser();
            else {
                message(WeekInline.names(form.days),true,Step.DAYS);
                ready.run();
            }
        }
        if(memory.explanation!=null)message(memory.explanation,false,null);
        if(memory.editing!=null)link("取消修改",()->edit.accept(null));
        else conditions(full);
    }
    private void conditions(Runnable full){
        var details=new LinearLayout(ctx);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setBackground(ViewStyles.round(ctx,16,color(R.color.card_surface)));
        var toggle=label("修改条件  ⌄",14);
        toggle.setTextColor(color(R.color.muted));
        click(toggle,()->{
            boolean open=details.getVisibility()==View.VISIBLE;
            details.setVisibility(open?View.GONE:View.VISIBLE);
            toggle.setText(open?"修改条件  ⌄":"收起条件  ⌃");
            if(!open)chat.revealTop(details);
        });
        row(feed,0).addView(toggle,-1,-2);
        details.setVisibility(View.GONE);
        feed.addView(details,-1,-2);
        condition(details,"训练天数",form.target.isEmpty()?"待选":form.target+" 天",()->edit.accept(Step.COUNT));
        if(!form.target.isEmpty())condition(details,"训练目标",form.goal.isEmpty()?"待选":form.goal,()->edit.accept(Step.GOAL));
        if(!form.goal.isEmpty() && !form.target.isEmpty()){
            condition(details,"每次时长",form.minutes==0?"待选":form.overrides.isEmpty()?form.minutes+" 分钟":"按日期设置",
                    ()->edit.accept(Step.MINUTES));
            if(form.minutes>0)condition(details,"可用日期",form.days.isEmpty()?"待选":WeekInline.names(form.days),
                    ()->edit.accept(Step.DAYS));
        }
        condition(details,"更多条件","器械、场地与排除项",full);
    }
    private void condition(LinearLayout box,String title,String value,Runnable action){
        var option=label(title+"    "+value+"  ›",14);
        option.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        option.setPadding(dp(14),dp(4),dp(14),dp(4));
        click(option,action);
        box.addView(option,-1,-2);
    }

    private void dayChooser(){
        LinearLayout box=new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        var bg=ViewStyles.round(ctx,16,color(R.color.card_surface));
        box.setBackground(bg);
        box.setPadding(dp(6),dp(4),dp(6),dp(10));
        feed.addView(box,-1,-2);
        TextView confirm=label("",16);
        int target=Integer.parseInt(form.target);
        int available=0;
        for(int i=0;i<7;i++)if(!WeekPlanner.locked(state,view.survey().date(i).toString(),today))available++;
        TextView hint=label("",13);
        hint.setTextColor(color(R.color.muted));
        int possible=available;
        Runnable update=()->{
            int n=memory.picked.size();
            boolean explain=n>target || possible<target;
            hint.setVisibility(explain?View.VISIBLE:View.GONE);
            if(explain)hint.setText(possible<target?"可选日期不足，可点已答天数修改或打开完整问卷"
                    :"可用 "+n+" 天，将从中安排 "+target+" 天");
            confirm.setEnabled(n>=target);
            confirm.setText(n>=target?"确认这 "+n+" 天":"还需选择 "+(target-n)+" 天");
            confirm.setTextColor(n>=target?Color.WHITE:color(R.color.muted));
            confirm.setBackground(ViewStyles.round(ctx,14,color(n>=target?R.color.coach22_primary:R.color.edge)));
        };
        LinearLayout r=null;
        for(int i=0;i<7;i++){
            final int index=i;
            if(i==0 || compact && i==4)r=row(box,0);
            String name="一二三四五六日".substring(i,i+1);
            String date=view.survey().date(i).toString();
            boolean locked=WeekPlanner.locked(state,date,today);
            CheckedTextView v=new CheckedTextView(ctx,null,0);
            v.setCheckMarkDrawable(null);
            v.setPadding(0,0,0,0);
            v.setGravity(Gravity.CENTER);
            v.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            v.setMinHeight(dp(48));
            v.setTextSize(15);
            v.setEnabled(!locked);
            android.text.SpannableString marked=new android.text.SpannableString(name+"✓");
            marked.setSpan(new android.text.style.RelativeSizeSpan(.72f),1,2,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            Runnable paint=()->{
                int dx=Math.max(0,(v.getWidth()-v.getHeight())/2);
                int dy=Math.max(0,(v.getHeight()-v.getWidth())/2);
                var circle=ViewStyles.round(ctx,28,color(v.isChecked()?R.color.coach22_primary:R.color.edge));
                circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                v.setBackground(new android.graphics.drawable.InsetDrawable(circle,dx,dy,dx,dy));
                v.setPadding(0,0,0,0);
            };
            v.addOnLayoutChangeListener((item,l,t,right,b,ol,ot,or,ob)->{
                if(right-l!=or-ol || b-t!=ob-ot)paint.run();
            });
            Runnable refresh=()->{
                boolean selected=memory.picked.contains(index);
                v.setChecked(selected);
                v.setText(selected?marked:name);
                v.setTextColor(selected?Color.WHITE:color(locked?R.color.muted:R.color.ink));
                paint.run();
                v.setContentDescription("周"+name+" · "+date+(locked?" · 已锁定":selected?" · 已选":" · 未选"));
                v.setAlpha(locked?.5f:1f);
            };
            refresh.run();
            click(v,()->{
                if(locked)return;
                memory.toggle(index);
                refresh.run();
                update.run();
            });
            cell(r,v);
        }
        update.run();
        box.addView(hint,-1,-2);
        click(confirm,()->{
            if(memory.picked.size()>=target)accept.accept(WeekInline.fields("","",0,memory.picked));
        });
        row(box,3).addView(confirm,-1,-2);
    }
}
