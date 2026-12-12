package com.shilei.gym.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.shilei.gym.R;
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
        super.onViewCreated(view,saved);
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
        button(page.top,"安排一周",false,() -> go(R.id.weekly,day,null));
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
        if (data.active()!=null) button(page.actions,"继续本场",true,() -> go(R.id.workout,data.active().day,data.active().id));
        else button(page.actions,"按部位选择训练",true,() -> go(R.id.choose,null,null));
    }

    private void calendar() {
        LocalDate monday=LocalDate.parse(day).with(DayOfWeek.MONDAY);
        card(box -> {
            var strip=line(box);
            button(strip,"上一周",false,() -> select(monday.minusWeeks(1)));
            button(strip,"回到今天",true,() -> select(LocalDate.now()));
            button(strip,"下一周",false,() -> select(monday.plusWeeks(1)));
            var controls=line(box);
            button(controls,monday.toString(),false,() -> datePicker(date -> select(LocalDate.parse(date))));
            button(controls,"周期排课",false,() -> ScheduleUi.show(this,monday.toString()));
        });
        Map<String,Integer> muscles=new LinkedHashMap<>();
        Map<String,String> regions=new HashMap<>();
        for (Exercise x:Training.exercises(data)) regions.put(x.id,x.muscle);
        List<Session> history=Training.history(data);
        for(int i=0;i<7;i++) {
            LocalDate date=monday.plusDays(i);
            String key=date.toString();
            Plan confirmed=data.plan(key);
            if(confirmed!=null) for(Entry e:confirmed.entries)
                muscles.merge(regions.getOrDefault(e.exerciseId,"未分类"),groups(e),Integer::sum);
            Session completed=history.stream().filter(w -> w.day.equals(key)).findFirst().orElse(null);
            boolean active=data.active()!=null && data.active().day.equals(key);
            Plan show=active?data.active().snapshot:completed==null?confirmed:completed.snapshot;
            String reason=null;
            if (show==null) try { show=Planning.estimate(data,key); }
            catch (IllegalArgumentException invalid) { reason=invalid.getMessage(); }
            String status=active?"进行中":completed!=null?"已完成":confirmed!=null?"已安排":
                    Planning.resting(data,key)?"休息":show!=null?"预计":reason==null?"未安排":"待调整";
            String label="周"+"一二三四五六日".charAt(i)+"  "+date.getMonthValue()+"/"+date.getDayOfMonth();
            Plan plan=show;
            String warning=reason;
            card(box -> {
                box.setPadding(dp(12),dp(8),dp(12),dp(8));
                var header=line(box);
                button(header,label,date.equals(LocalDate.now()),() -> go(R.id.plan,key,null));
                label(header,status,14,true).setGravity(android.view.Gravity.CENTER);
                button(header,"安排",false,() -> options(key,plan,completed));
                if(plan!=null) {
                    int count=plan.entries.stream().mapToInt(WeekFragment::groups).sum();
                    String name=plan.title!=null?plan.title:plan.entries.get(0).name+"等";
                    label(box,name+" · "+count+" 组 · "+duration(data,plan),15,false);
                }
                if(warning!=null) label(box,warning,14,false);
                if (status.equals("预计")) button(box,"查看预计安排",false,() -> preview(this,plan));
                else if (completed!=null) button(box,"查看训练报告",false,() -> go(R.id.report,key,completed.id));
                box.setOnClickListener(v -> go(R.id.plan,key,null));
            });
        }
        card(box -> {
            label(box,"本周计划工作组",18,true);
            if(muscles.isEmpty()) label(box,"还没有确认计划",15,false);
            muscles.forEach((k,n) -> label(box,k+"    "+n+" 组",15,false));
        });
    }

    private static int groups(Entry e) {
        return (int)e.sets.stream().filter(r -> !r.warmup).map(r -> r.dropId==null?r.id:r.dropId).distinct().count();
    }
    private void select(LocalDate date) { day=date.toString(); top(); }

    private void options(String key,Plan plan,Session completed) {
        Map<String,Runnable> actions=new LinkedHashMap<>();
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
        if (Planning.locked(seen,plan.day)) { page.toast("该日已开练，不能覆盖"); return; }
        Training.validatePlan(seen,plan);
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
        });
    }
}
