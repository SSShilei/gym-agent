package com.shilei.gym.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.shilei.gym.R;
import com.shilei.gym.Hub;
import com.shilei.gym.data.Models.*;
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
        button(page.top,"AI 排课",false,() -> Hub.coach(this,"week",day,null));
        button(page.top,"更多",false,() -> options(day,data.plan(day),completed(day)));
        card(box -> {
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
        return Training.history(data).stream().filter(com.shilei.gym.stats.TrainingStats::validSession)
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
        card(box -> {
            box.setPadding(dp(6),dp(4),dp(6),dp(4));
            var actions=line(box);
            button(actions,"上一周",false,() -> select(selected.minusWeeks(1)));
            button(actions,"回到今天",false,() -> select(LocalDate.now()));
            button(actions,"下一周",false,() -> select(selected.plusWeeks(1)));
            var strip=line(box);
            for (int i=0;i<7;i++) {
                LocalDate date=monday.plusDays(i);
                String d=date.toString();
                boolean done=data.sessions.stream().anyMatch(w -> d.equals(w.day)
                        && com.shilei.gym.stats.TrainingStats.validSession(w));
                String state=done?"已练":data.plan(d)!=null?"计划":Planning.resting(data,d)?"休息":"空白";
                var mark=button(strip,"一二三四五六日".charAt(i)+"\n"+date.getDayOfMonth(),date.equals(selected),() -> select(date));
                mark.setPadding(0,dp(6),0,dp(6));
                mark.setContentDescription(d+" · "+state+(date.equals(LocalDate.now())?" · 今天":""));
                if (!state.equals("空白")) {
                    var dot=new android.graphics.drawable.GradientDrawable();
                    dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                    dot.setSize(dp(5),dp(5));
                    dot.setColor(requireContext().getColor(done?R.color.pink_text:R.color.pine));
                    mark.setCompoundDrawablesWithIntrinsicBounds(null,null,null,dot);
                }
            }
            var options=line(box);
            button(options,key,false,() -> datePicker(d -> select(LocalDate.parse(d))));
            button(options,"周期排课",false,() -> ScheduleUi.show(this,monday.toString()));
        });
        if (details!=null) {
            var item=com.shilei.gym.databinding.TrainingCardBinding.inflate(getLayoutInflater(),details,false);
            details.addView(item.getRoot());
            var box=item.content;
            label(box,"当日详情",20,true);
            if (!past) button(box,"编辑当天计划",false,() -> go(R.id.plan,key,null));
            detail(box,key,plan,estimated,reason,finished,past);
        } else {
            card(box -> detail(box,key,plan,estimated,reason,finished,past));
            if (plan!=null) for (Entry e:plan.entries) card(box -> exercise(box,plan,e,past));
        }
        if (data.active()==null) {
            if (past) {
                if (finished!=null) button(page.actions,"查看训练报告",true,() -> go(R.id.report,key,finished.id));
            } else if (plan==null) {
                if (estimated!=null) button(page.actions,"核对预计安排",true,() -> preview(this,estimated));
                else button(page.actions,"从模板添加",true,this::showTemplates);
            } else if (selected.equals(LocalDate.now())) {
                int count=plan.entries.stream().mapToInt(WeekFragment::groups).sum();
                button(page.actions,"开始训练 · "+count+" 组",true,() -> start(plan));
            } else button(page.actions,"复制到今天",true,() -> copyFuture(plan));
        }
        if (!past) card(box -> {
            button(box,"编辑计划 · 添加动作",false,() -> go(R.id.plan,key,null));
            if (plan!=null && !Planning.locked(data,key)) {
                button(box,"下次目标",false,() -> LocalPanels.suggestions(this,key));
                if (selected.equals(LocalDate.now())) button(box,"调整今天",false,() -> Hub.coach(this,"duration",key,null));
            }
        });
        Map<String,Integer> muscles=new LinkedHashMap<>();
        Map<String,String> regions=new HashMap<>();
        for (Exercise x:Training.exercises(data)) regions.put(x.id,x.muscle);
        for (int i=0;i<7;i++) {
            Plan confirmed=data.plan(monday.plusDays(i).toString());
            if (confirmed!=null) for (Entry e:confirmed.entries)
                muscles.merge(regions.getOrDefault(e.exerciseId,"未分类"),groups(e),Integer::sum);
        }
        card(box -> {
            label(box,"本周计划工作组",18,true);
            if(muscles.isEmpty()) label(box,"还没有确认计划",15,false);
            muscles.forEach((k,n) -> label(box,k+"    "+n+" 组",15,false));
        });
    }

    private void showTemplates() { planner.tab="模板"; top(); }

    private void detail(LinearLayout box,String key,Plan plan,Plan estimated,String reason,Session finished,boolean past) {
        var line=line(box);
        Plan display=plan==null?estimated:plan;
        String title=display==null?Planning.resting(data,key)?"休息日":"尚未安排":
                display.title!=null?display.title:display.entries.get(0).name+"等";
        label(line,title,18,true);
        if (!past && plan!=null) button(line,"统一休息",false,() -> PlanFillUi.rest(this,plan))
                .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        else if (!past) button(line,"安排",false,() -> options(key,display,finished))
                .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        if (display!=null) label(box,display.entries.size()+" 个动作 · "+
                display.entries.stream().mapToInt(WeekFragment::groups).sum()+" 个工作组 · "+duration(data,display),14,false);
        if (reason!=null) label(box,reason,14,false);
        if (Planning.locked(data,key)) label(box,"已开练，计划编辑不改变本场和历史。",14,false);
        if (finished!=null && !past) button(box,"查看训练报告",false,() -> go(R.id.report,key,finished.id));
        if (estimated!=null) button(box,"查看预计安排",false,() -> preview(this,estimated));
        if (!past && plan==null && LocalDate.now().toString().equals(key) && data.active()==null) {
            var options=line(box);
            button(options,"按部位选择",false,() -> go(R.id.choose,key,null));
            button(options,"自由训练",false,() -> go(R.id.choose,key,"free"));
        }
        PlanFillUi.undo(this,box,key);
        if (details!=null && plan!=null) for (Entry entry:plan.entries) exercise(box,plan,entry,past);
    }

    private void exercise(LinearLayout box,Plan p,Entry entry,boolean past) {
        LinearLayout row=line(box);
        LinearLayout icon=new LinearLayout(requireContext());
        row.addView(icon,dp(64),dp(56));
        ExerciseDiagram.addTo(icon,entry.exerciseId);
        icon.getChildAt(0).getLayoutParams().height=dp(56);
        var text=label(row,entry.name+"\n"+PlanFillUi.summary(entry),15,true);
        text.setPadding(dp(8),dp(6),0,dp(6));
        text.setMinHeight(dp(56));
        if (!past) {
            text.setOnClickListener(v -> PlanFillUi.open(this,p,entry));
            icon.setOnClickListener(v -> text.performClick());
            text.setContentDescription("编辑"+entry.name+" · "+PlanFillUi.summary(entry));
        }
    }

    private void copyFuture(Plan source) {
        State before=data;
        String today=LocalDate.now().toString();
        Plan copy=PlanFill.copyToday(before,source,today);
        confirm("复制到今天？",source.day+" → "+today+"\n"+description(before,today)+" → "+
                source.entries.size()+" 个动作 · "+duration(before,copy)+"\n覆盖今天原安排，保留未来计划与轮换队列。","确认复制",() ->
                gym.write(before,s -> {
                    if (!today.equals(LocalDate.now().toString())) throw new IllegalArgumentException("日期已变化，请重新确认");
                    Training.applyPlan(s,PlanFill.copyToday(s,source,today));
                },s -> { if(page!=null) select(LocalDate.parse(today)); }));
    }

    private static int groups(Entry e) {
        return (int)e.sets.stream().filter(r -> !r.warmup).map(r -> r.dropId==null?r.id:r.dropId).distinct().count();
    }
    private void select(LocalDate date) {
        day=date.toString();
        if (details!=null) details.scrollTo(0,0);
        top();
    }

    private void options(String key,Plan plan,Session completed) {
        Map<String,Runnable> actions=new LinkedHashMap<>();
        if (key.compareTo(LocalDate.now().toString())<0) {
            for(Session session:Training.history(data)) if(key.equals(session.day))
                actions.put("训练 "+(actions.size()+1)+" · "+sum(session.entries,Status.DONE)+" 组",
                        () -> go(R.id.report,key,session.id));
            if(actions.isEmpty()) { toast("这天没有训练记录"); return; }
            menu(key+" · 只读",actions);
            return;
        }
        actions.put("只改当天",() -> go(R.id.plan,key,null));
        if (!Planning.locked(data,key)) {
            actions.put("选用模板",() -> { day=key; planner.tab="模板"; top(); });
            if (plan!=null && data.plan(key)==null)
                actions.put("查看预计安排",() -> preview(this,plan));
            actions.put("设为休息",() -> change(key,key,s -> Planning.rest(s,key)));
            if(Planning.resting(data,key)) actions.put("取消休息例外",() ->
                    change(key,key,s -> s.restDays.removeIf(d -> d.day.equals(key))));
            actions.put("交换两天",() -> datePicker(other -> change(key,other,s -> Planning.swap(s,key,other))));
            actions.put("顺延一天，选择空白终点",() -> datePicker(other -> change(key,other,s -> Planning.shift(s,key,other))));
        }
        actions.put("周期排课与轮换",() -> ScheduleUi.show(this,LocalDate.parse(key).with(DayOfWeek.MONDAY).toString()));
        actions.put("同步模板",this::showTemplates);
        if (data.plan(key)!=null) actions.put("另存模板",() -> TemplateUi.copy(this,data.plan(key),null));
        actions.put("场地与器械",() -> go(R.id.settings,null,null));
        actions.put("复制上次",() -> {
            State seen=data;
            Plan copied=Training.copyLast(seen,key);
            confirm("复制上次训练目标？",description(seen,key)+" → "+copied.entries.size()+" 个动作 · "+duration(seen,copied),
                    "确认复制",() -> gym.write(seen,s -> Training.applyPlan(s,copied)));
        });
        if(completed!=null) actions.put("查看实绩",() -> go(R.id.report,key,completed.id));
        menu(key+(Planning.locked(data,key)?" · 已开练，调课锁定":""),actions);
    }

    private static String description(State state,String date) {
        Plan p=state.plan(date);
        if (p==null) return Planning.resting(state,date)?"休息":"未安排";
        return (p.title==null?"计划":p.title)+" · "+p.entries.stream().map(e -> e.name).collect(Collectors.joining("、"));
    }

    private void change(String first,String last,Consumer<State> apply) {
        State before=data;
        if(Math.abs(java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(first),LocalDate.parse(last)))>366) {
            toast("一次最多调整一年"); return;
        }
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
        confirm("确认调整日程？",diff+"不修改长期排课规则。","确认调整",() -> gym.write(before,apply));
    }

    static void preview(TrainingPage page,Plan plan) {
        State seen=page.data;
        if (plan.day.compareTo(LocalDate.now().toString())<0) { page.toast("过去的日期只读"); return; }
        if (Planning.locked(seen,plan.day)) { page.toast("该日已开练，不能覆盖"); return; }
        try { Training.validatePlan(seen,plan); }
        catch (IllegalArgumentException conflict) {
            page.confirm("当前无法排课", conflict.getMessage()+"。请核对当前场地和已启用的器械。","前往设置",
                    () -> page.go(com.shilei.gym.R.id.settings,null,null));
            return;
        }
        StringBuilder diff=new StringBuilder(description(seen,plan.day)+" → "+plan.title+"\n"+duration(seen,plan));
        for (Entry e:plan.entries) diff.append("\n").append(e.name).append("  ·  ").append(groups(e)).append(" 组");
        page.confirm(plan.day+" · 核对安排",diff.toString(),"确认排课",() ->
                page.gym.write(seen,s -> Training.applyPlan(s,plan),saved -> page.toast("已安排 "+plan.day)));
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
