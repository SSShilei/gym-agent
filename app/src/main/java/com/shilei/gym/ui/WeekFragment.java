package com.shilei.gym.ui;

import android.os.Bundle;
import android.view.*;
import android.widget.ImageView;
import android.text.*;
import android.text.style.*;
import java.time.format.DateTimeFormatter;
import android.widget.LinearLayout;
import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.shilei.gym.R;
import com.shilei.gym.Hub;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.data.State;
import com.shilei.gym.training.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Week projection, explicit overrides and independently editable template library. */
public final class WeekFragment extends TrainingPage {
    public static final class Planner extends ViewModel {
        String tab="本周", search="", muscle="", equipment="";
        boolean favorites, recent, map;
    }
    private Planner planner;
    private android.widget.ScrollView details;

    @Override public void onDestroyView() {
        details=null;
        super.onDestroyView();
    }
    @Override public void onViewCreated(@NonNull View view,Bundle saved) {
        planner=new ViewModelProvider(this).get(Planner.class);
        if (saved!=null) {
            planner.tab=saved.getString("tab","本周");
            planner.search=saved.getString("search","");
            planner.muscle=saved.getString("muscle","");
            planner.equipment=saved.getString("equipment","");
            planner.favorites=saved.getBoolean("favorites");
            planner.recent=saved.getBoolean("recent");
        } else if ("templates".equals(id)) { planner.tab="模板"; id=null; }
        var config=getResources().getConfiguration();
        if (config.screenWidthDp>=600 || config.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            LinearLayout root=page.getRoot();
            int position=root.indexOfChild(page.list);
            var params=page.list.getLayoutParams();
            root.removeView(page.list);
            var columns=new LinearLayout(requireContext());
            root.addView(columns,position,params);
            columns.addView(page.list,new LinearLayout.LayoutParams(0,-1,1.1f));
            details=new android.widget.ScrollView(requireContext());
            details.setPadding(0,0,dp(16),dp(16));
            details.setClipToPadding(false);
            columns.addView(details,new LinearLayout.LayoutParams(0,-1,1));
        }
        super.onViewCreated(view,saved);
        Hub.receive(this,args -> {
            String target=args.getString("day");
            if (target!=null) {
                planner.tab="本周";
                select(LocalDate.parse(target));
            }
        });
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("tab",planner.tab);
        out.putString("search",planner.search);
        out.putString("muscle",planner.muscle);
        out.putString("equipment",planner.equipment);
        out.putBoolean("favorites",planner.favorites);
        out.putBoolean("recent",planner.recent);
    }
    @Override protected void render() {
        title("计划",false);
        if (details!=null) {
            details.removeAllViews();
            details.setVisibility("本周".equals(planner.tab)?View.VISIBLE:View.GONE);
        }
        var c=requireContext();
        boolean week="本周".equals(planner.tab);
        var d=LocalDate.parse(day);
        int gutter=getResources().getConfiguration().screenWidthDp<=360?dp(10):dp(15);
        page.list.setPadding(gutter,0,gutter,dp(16));
        page.actions.setBackgroundColor(c.getColor(R.color.fog));
        page.actions.setPadding(dp(15),dp(3),dp(15),dp(6));
        page.pageTitle.setVisibility(week?View.GONE:View.VISIBLE);
        if (week) {
            var heading=new LinearLayout(c);
            heading.setOrientation(LinearLayout.VERTICAL);
            heading.setPadding(dp(3),0,0,0);
            page.top.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
            label(heading,"计划",23,true).setPadding(0,0,0,0);
            var monday=LocalDate.now().with(DayOfWeek.MONDAY);
            long offset=java.time.temporal.ChronoUnit.WEEKS.between(monday,d.with(DayOfWeek.MONDAY));
            String relative=offset==0?"本周":offset==1?"下周":offset==-1?"上周":d.getYear()+" 年";
            label(heading,relative+" · "+d.format(DateTimeFormatter.ofPattern("EEEE",Locale.CHINA)),12,false)
                    .setPadding(0,0,0,0);
            PlanSheet.chip(this,page.top,"模板",R.color.v22_chip,0,this::showTemplates);
        }
        var more=PlanSheet.chip(this,page.top,"",R.color.card_surface,R.drawable.plan22_more,
                () -> options(day,data.plan(day),completed(day)));
        more.setId(R.id.plan22_more);
        more.setContentDescription("更多计划操作");
        var size=new LinearLayout.LayoutParams(dp(44),dp(52));
        size.setMarginStart(dp(6));
        more.setLayoutParams(size);
        more.setCornerRadius(dp(24));
        more.setStrokeWidth(dp(1));
        more.setStrokeColor(android.content.res.ColorStateList.valueOf(c.getColor(R.color.edge)));
        more.setIconPadding(0);
        more.setPadding(0,0,0,0);
        if (!week) card(box -> {
            box.setPadding(dp(4),dp(4),dp(4),dp(4));
            var tabs=line(box);
            for (String tab:new String[]{"本周","模板","动作库"})
                button(tabs,tab,planner.tab.equals(tab),() -> { planner.tab=tab; top(); });
        });
        switch (planner.tab) {
            case "模板" -> templates();
            case "动作库" -> LibraryUi.render(this,planner);
            default -> calendar();
        }
        if (data.active()!=null) {
            Session w=data.active();
            button(page.actions,"继续本场训练",true,() -> go(R.id.workout,w.day,w.id));
        } else if (!"本周".equals(planner.tab))
            button(page.actions,"按部位选择训练",true,() -> go(R.id.choose,null,null));
    }

    private Session completed(String key) {
        return Training.history(data).stream().filter(TrainingStats::validSession)
                .filter(w -> w.day.equals(key)).findFirst().orElse(null);
    }

    private void calendar() {
        String key=day;
        LocalDate selected=LocalDate.parse(key);
        LocalDate monday=selected.with(DayOfWeek.MONDAY);
        Plan plan=data.plan(key);
        Session finished=completed(key);
        boolean past=selected.isBefore(LocalDate.now());
        Plan forecast=null;
        String warning=null;
        if (plan==null && !past) try { forecast=Planning.estimate(data,key); }
        catch (IllegalArgumentException invalid) { warning=invalid.getMessage(); }
        Plan estimated=forecast;
        String reason=warning;
        LocalDate sunday=monday.plusDays(6);
        String range=monday.getMonthValue()+" 月 "+monday.getDayOfMonth()+" 日 – "+
                (sunday.getMonth()==monday.getMonth()?"":sunday.getMonthValue()+" 月 ")+sunday.getDayOfMonth()+" 日";
        card(box -> WeekStrip.bind(box,data,key,range,() -> chooseWeek(selected),
                () -> Hub.coach(this,"week",key,null),date -> select(LocalDate.parse(date))));
        for(var review:com.shilei.gym.training.CoachFollow.reviewsFor(data,selected.minusWeeks(1).toString(),java.time.Clock.systemDefaultZone())) {
            if(!review.ready() || !key.equals(review.nextDay()))continue;
            card(box->{
                label(box,"上次调整复查",16,true);
                label(box,review.summary(),14,false);
                button(box,"查看跟进",false,()->Hub.coach(this,"assist",key,null));
            });
            break;
        }
        if (details!=null) {
            var item=com.shilei.gym.databinding.TrainingCardBinding.inflate(getLayoutInflater(),details,false);
            details.addView(item.getRoot());
            var box=item.content;
            label(box,"当日详情",20,true);
            if (!past) button(box,"编辑当天计划",false,() -> go(R.id.plan,key,null));
            detail(box,key,plan,estimated,reason,finished,past);
        } else {
            row(frame -> {
                var box=new LinearLayout(requireContext());
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(0,0,0,dp(10));
                frame.addView(box,-1,-2);
                detail(box,key,plan,estimated,reason,finished,past);
            });
            if (plan!=null) for (Entry e:plan.entries) card(box -> exercise(box,plan,e,past));
        }
        if (data.active()==null) {
            if (past) {
                if (finished!=null) button(page.actions,"查看训练报告",true,() -> go(R.id.report,key,finished.id));
            } else if (plan==null) {
                if (estimated!=null) button(page.actions,"核对预计安排",true,() -> preview(this,estimated));
                else button(page.actions,"从模板添加",true,this::showTemplates);
            } else if (selected.equals(LocalDate.now())) {
                int count=TrainingStats.plannedGroups(plan);
                button(page.actions,"开始训练 · "+count+" 组",true,() -> start(plan));
            } else button(page.actions,"复制到今天",true,() -> copyFuture(plan));
        }
        if (!past) row(frame -> {
            var box=new LinearLayout(requireContext());
            box.setOrientation(LinearLayout.VERTICAL);
            frame.addView(box,-1,-2);
            var tools=line(box);
            PlanSheet.chip(this,tools,"从动作库添加",R.color.v22_chip,R.drawable.plan22_plus,() -> addExercise(key));
            if (plan!=null && !Planning.locked(data,key) && selected.equals(LocalDate.now())) {
                var adjust=PlanSheet.chip(this,tools,"调整今天",R.color.edge,R.drawable.v22_sparkle,
                        () -> Hub.coach(this,"duration",key,null));
                ((LinearLayout.LayoutParams)adjust.getLayoutParams()).setMarginStart(dp(10));
            }
            PlanFillUi.undo(this,box,key);
            if (plan!=null && !Planning.locked(data,key))
                button(box,"训练协助 · 调整与复查",false,()->Hub.coach(this,"assist",key,null));
        });
        if (page.actions.getChildCount()>0) {
            var start=(android.widget.TextView)page.actions.getChildAt(0);
            start.setTextSize(16);
            start.setMinHeight(dp(59));
        }
    }

    private void addExercise(String key) {
        State seen=data;
        PlanDate dates=PlanDate.now();
        dates.check(Clock.systemDefaultZone(),key);
        Consumer<Entry> append=entry -> gym.write(seen,dates.guard(s -> {
            Plan p=Training.editPlan(s,key);
            p.entries.add(entry);
            p.source="manual";
            Training.applyPlan(s,p);
        },key),s -> toast("已添加 "+entry.name));
        Editor.picker(this,"添加动作",e -> Editor.configure(this,e,"加入计划",append),null);
    }

    private void chooseWeek(LocalDate date) {
        Map<String,Runnable> choices=new LinkedHashMap<>();
        choices.put("上一周",() -> select(date.minusWeeks(1)));
        choices.put("回到今天",() -> select(LocalDate.now()));
        choices.put("下一周",() -> select(date.plusWeeks(1)));
        choices.put("选择日期",() -> datePicker(d -> select(LocalDate.parse(d))));
        PlanSheet.options(this,"切换周计划",choices);
    }

    private void totals(LocalDate monday) {
        Map<String,Integer> muscles=new LinkedHashMap<>();
        Map<String,String> regions=new HashMap<>();
        for (Exercise x:Training.exercises(data)) regions.put(x.id,x.muscle);
        for (int i=0;i<7;i++) {
            Plan confirmed=data.plan(monday.plusDays(i).toString());
            if (confirmed!=null) for (Entry e:confirmed.entries)
                muscles.merge(regions.getOrDefault(e.exerciseId,"未分类"),TrainingStats.groups(e,true),Integer::sum);
        }
        var sheet=new PlanSheet(this,"本周计划工作组");
        if(muscles.isEmpty()) label(sheet.box,"还没有确认计划",15,false);
        muscles.forEach((k,n) -> label(sheet.box,k+"    "+n+" 组",15,false));
        sheet.show();
    }

    private void showTemplates() { planner.tab="模板"; top(); }

    private void detail(LinearLayout box,String key,Plan plan,Plan estimated,String reason,Session finished,boolean past) {
        var line=line(box);
        Plan display=plan==null?estimated:plan;
        String title=display==null?Planning.resting(data,key)?"休息日":"尚未安排":
                display.title!=null?display.title:display.entries.get(0).name+"等";
        var info=new LinearLayout(requireContext());
        info.setOrientation(LinearLayout.VERTICAL);
        line.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        label(info,title,21,true).setPadding(0,0,0,0);
        String summary=display==null?"当天没有排课":display.entries.size()+" 个动作 · "+
                TrainingStats.plannedGroups(display)+" 个工作组";
        label(info,summary,13,false).setPadding(0,dp(2),0,dp(1));
        if (display!=null) info.setContentDescription(title+" · "+summary+" · "+duration(data,display));
        if (!past && plan!=null) PlanSheet.chip(this,line,"统一休息",0,R.drawable.plan22_timer,() -> PlanFillUi.rest(this,plan))
                .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        else if (!past) button(line,"安排",false,() -> options(key,display,finished))
                .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        if (reason!=null) label(box,reason,14,false);
        if (Planning.locked(data,key)) label(box,"已开练，计划编辑不改变本场和历史。",14,false);
        if (finished!=null && !past) button(box,"查看训练报告",false,() -> go(R.id.report,key,finished.id));
        if (estimated!=null) button(box,"查看预计安排",false,() -> preview(this,estimated));
        if (!past && plan==null && LocalDate.now().toString().equals(key) && data.active()==null) {
            var options=line(box);
            button(options,"按部位选择",false,() -> go(R.id.choose,key,null));
            button(options,"自由训练",false,() -> go(R.id.choose,key,"free"));
        }
        if (details!=null && plan!=null) for (Entry entry:plan.entries) exercise(box,plan,entry,past);
    }

    private void exercise(LinearLayout box,Plan p,Entry entry,boolean past) {
        var c=requireContext();
        if (details==null) box.setPadding(dp(13),dp(12),dp(13),dp(12));
        LinearLayout row=line(box);
        ImageView icon=new ImageView(c);
        icon.setBackground(ViewStyles.round(c,15,c.getColor(R.color.blue_panel)));
        boolean bench=entry.exerciseId.equals("bench-press")||entry.exerciseId.equals("incline-bench")
                ||entry.exerciseId.equals("incline-dumbbell")||entry.exerciseId.equals("dumbbell-bench");
        icon.setImageResource(bench?R.drawable.plan22_bench:R.drawable.v22_dumbbell);
        if (bench&&entry.exerciseId.startsWith("incline-")) icon.setImageResource(R.drawable.plan22_incline);
        if (!bench) icon.setImageTintList(android.content.res.ColorStateList.valueOf(c.getColor(R.color.pine)));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        row.addView(icon,dp(52),dp(52));
        String brief=PlanFillUi.summary(entry);
        SpannableString title=new SpannableString(entry.name+"\n"+brief);
        title.setSpan(new StyleSpan(android.graphics.Typeface.BOLD),0,entry.name.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setSpan(new ForegroundColorSpan(c.getColor(R.color.ink)),0,entry.name.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setSpan(new RelativeSizeSpan(1.25f),0,entry.name.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        var text=label(row,"",13,false);
        text.setText(title);
        text.setLineSpacing(dp(4),1);
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.setPadding(dp(12),0,0,0);
        text.setMinHeight(dp(52));
        if (!past) {
            var arrow=new ImageView(c);
            arrow.setImageResource(R.drawable.v22_chevron);
            row.addView(arrow,dp(18),dp(18));
            text.setOnClickListener(v -> {
                try { PlanFillUi.open(this,p,entry); }
                catch (IllegalArgumentException stale) { toast(stale.getMessage()); }
            });
            View target=details==null?box:row;
            target.setOnClickListener(v -> text.performClick());
            target.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            text.setContentDescription("编辑"+entry.name+" · "+brief);
        }
    }

    private void copyFuture(Plan source) {
        State before=data;
        PlanDate dates=PlanDate.now();
        String today=dates.today().toString();
        Plan copy=PlanFill.copyToday(before,source,today);
        confirm("复制到今天？",source.day+" → "+today+"\n"+description(before,today)+" → "+
                source.entries.size()+" 个动作 · "+duration(before,copy)+"\n覆盖今天原安排，保留未来计划与轮换队列。","确认复制",() ->
                gym.write(before,dates.guard(s -> Training.applyPlan(s,PlanFill.copyToday(s,source,today)),
                        source.day,today),s -> { if(page!=null) select(LocalDate.parse(today)); }));
    }

    private void select(LocalDate date) {
        day=date.toString();
        if (details!=null) details.scrollTo(0,0);
        top();
    }

    private void options(String key,Plan plan,Session completed) {
        Map<String,Runnable> actions=new LinkedHashMap<>();
        actions.put("动作库",() -> { planner.tab="动作库"; top(); });
        actions.put("本周计划工作组",() -> totals(LocalDate.parse(key).with(DayOfWeek.MONDAY)));
        if (key.compareTo(LocalDate.now().toString())<0) {
            int count=0;
            for(Session session:Training.history(data)) if(key.equals(session.day))
                actions.put("训练 "+(++count)+" · "+sum(session.entries,Status.DONE)+" 组",
                        () -> go(R.id.report,key,session.id));
            PlanSheet.options(this,key+" · 只读",actions);
            return;
        }
        if (data.plan(key)!=null && !Planning.locked(data,key))
            actions.put("下次目标",() -> LocalPanels.suggestions(this,key));
        actions.put("只改当天"+(plan==null?"":" · "+duration(data,plan)),() -> go(R.id.plan,key,null));
        if (!Planning.locked(data,key)) {
            actions.put("选用模板",() -> { day=key; planner.tab="模板"; top(); });
            if (plan!=null && data.plan(key)==null)
                actions.put("查看预计安排",() -> preview(this,plan));
            actions.put("设为休息",() -> change(key,key,s -> Planning.rest(s,key)));
            if(Planning.resting(data,key)) actions.put("取消休息例外",() ->
                    change(key,key,s -> s.restDays.removeIf(d -> d.day.equals(key))));
            actions.put("交换两天",() -> futurePicker(other -> change(key,other,s -> Planning.swap(s,key,other))));
            actions.put("顺延一天，选择空白终点",() -> futurePicker(other -> change(key,other,s -> Planning.shift(s,key,other))));
        }
        actions.put("周期排课与轮换",() -> ScheduleUi.show(this,LocalDate.parse(key).with(DayOfWeek.MONDAY).toString()));
        actions.put("同步模板",this::showTemplates);
        if (data.plan(key)!=null) actions.put("另存模板",() -> TemplateUi.copy(this,data.plan(key),null));
        actions.put("场地与器械",() -> go(R.id.settings,null,null));
        actions.put("复制上次",() -> {
            State seen=data;
            PlanDate dates=PlanDate.now();
            dates.check(Clock.systemDefaultZone(),key);
            Plan copied=Training.copyLast(seen,key);
            confirm("复制上次训练目标？",description(seen,key)+" → "+copied.entries.size()+" 个动作 · "+duration(seen,copied),
                    "确认复制",() -> gym.write(seen,dates.guard(s -> Training.applyPlan(s,copied),key)));
        });
        if(completed!=null) actions.put("查看实绩",() -> go(R.id.report,key,completed.id));
        PlanSheet.options(this,Planning.locked(data,key)?"已开练，调课锁定":"计划操作",actions);
    }

    private static String description(State state,String date) {
        Plan p=state.plan(date);
        if (p==null) return Planning.resting(state,date)?"休息":"未安排";
        return (p.title==null?"计划":p.title)+" · "+p.entries.stream().map(e -> e.name).collect(Collectors.joining("、"));
    }

    private void futurePicker(Consumer<String> selected) {
        LocalDate d=LocalDate.parse(day);
        var picker=track(new android.app.DatePickerDialog(requireContext(),
                (view,y,m,date) -> selected.accept(LocalDate.of(y,m+1,date).toString()),
                d.getYear(),d.getMonthValue()-1,d.getDayOfMonth()));
        ZoneId zone=ZoneId.systemDefault();
        picker.getDatePicker().setMinDate(LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli());
        picker.show();
    }

    private void change(String first,String last,Consumer<State> apply) {
        State before=data;
        if(Math.abs(java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(first),LocalDate.parse(last)))>366) {
            toast("一次最多调整一年"); return;
        }
        PlanDate dates=PlanDate.now();
        try { dates.check(Clock.systemDefaultZone(),first,last); }
        catch (IllegalArgumentException invalid) { toast(invalid.getMessage()); return; }
        State after=new State();
        var json=new com.google.gson.Gson();
        for (Plan p:before.plans) after.plans.add(json.fromJson(json.toJson(p),Plan.class));
        for (RestDay r:before.restDays) after.restDays.add(json.fromJson(json.toJson(r),RestDay.class));
        after.local.addAll(before.local);
        after.sessions.addAll(before.sessions);
        try { apply.accept(after); }
        catch (IllegalArgumentException invalid) { toast(invalid.getMessage()); return; }
        StringBuilder diff=new StringBuilder();
        LocalDate start=LocalDate.parse(first.compareTo(last)<0?first:last);
        LocalDate end=LocalDate.parse(first.compareTo(last)<0?last:first);
        for(LocalDate d=start;!d.isAfter(end);d=d.plusDays(1)) {
            String date=d.toString(),old=description(before,date),next=description(after,date);
            if (!old.equals(next) || date.equals(first) || date.equals(last))
                diff.append(date).append("\n").append(old).append(" → ").append(next).append("\n\n");
        }
        confirm("确认调整日程？",diff+"不修改长期排课规则。","确认调整",() -> gym.write(before,dates.guard(apply,first,last)));
    }

    static void preview(TrainingPage page,Plan plan) {
        State seen=page.data;
        PlanDate dates=PlanDate.now();
        if (LocalDate.parse(plan.day).isBefore(dates.today())) { page.toast("过去的日期只读"); return; }
        if (Planning.locked(seen,plan.day)) { page.toast("该日已开练，不能覆盖"); return; }
        try { Training.validatePlan(seen,plan); }
        catch (IllegalArgumentException conflict) {
            page.confirm("当前无法排课", conflict.getMessage()+"。请核对当前场地和已启用的器械。","前往设置",
                    () -> page.go(com.shilei.gym.R.id.settings,null,null));
            return;
        }
        StringBuilder diff=new StringBuilder(description(seen,plan.day)+" → "+plan.title+"\n"+duration(seen,plan));
        for (Entry e:plan.entries) diff.append("\n").append(e.name).append("  ·  ").append(TrainingStats.groups(e,true)).append(" 组");
        page.confirm(plan.day+" · 核对安排",diff.toString(),"确认排课",() ->
                page.gym.write(seen,dates.guard(s -> Training.applyPlan(s,plan),plan.day),saved -> page.toast("已安排 "+plan.day)));
    }

    private void templates() {
        card(box -> {
            label(box,"排到 "+day,17,true);
            var actions=line(box);
            button(actions,"更换日期",false,() -> datePicker(value -> { day=value; redraw(); }));
            button(actions,"新建模板",true,() -> TemplateUi.edit(this,new Template()));
        });
        List<Template> templates=Planning.templates(data);
        templates.sort(Comparator.comparing(t -> t.id.startsWith("seed-")));
        for (Template t:templates) card(box -> {
            label(box,t.name,18,true);
            label(box,t.entries.stream().map(e -> e.name).collect(Collectors.joining(" · ")),14,false);
            var line=line(box);
            button(line,t.id.startsWith("seed-")?"编辑副本":"编辑",false,() -> TemplateUi.edit(this,t));
            button(line,"预览排课",true,() -> preview(this,Planning.preview(data,t.id,day)));
            if (data.plans.stream().anyMatch(p -> t.id.equals(p.templateId) && p.day.compareTo(LocalDate.now().toString())>=0))
                button(box,"同步已排日期",false,() -> TemplateSync.show(this,t.id));
        });
    }
}
