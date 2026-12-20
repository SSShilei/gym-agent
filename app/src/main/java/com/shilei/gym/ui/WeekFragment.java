package com.shilei.gym.ui;

import android.os.Bundle;
import android.view.*;
import java.time.format.DateTimeFormatter;
import android.widget.LinearLayout;
import androidx.activity.OnBackPressedCallback;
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
    private final OnBackPressedCallback returnToWeek = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { showWeek(); }
    };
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
            planner.map=saved.getBoolean("map");
        } else if ("templates".equals(id)) { planner.tab="模板"; id=null; }
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),returnToWeek);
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
        out.putBoolean("map",planner.map);
    }
    @Override protected void render() {
        boolean week="本周".equals(planner.tab);
        returnToWeek.setEnabled(!week);
        title(week?"计划":"模板".equals(planner.tab)?"训练模板":"动作库",!week);
        if (details!=null) {
            details.removeAllViews();
            details.setVisibility("本周".equals(planner.tab)?View.VISIBLE:View.GONE);
        }
        var c=requireContext();
        var d=LocalDate.parse(day);
        int gutter=getResources().getConfiguration().screenWidthDp<=360?dp(10):dp(15);
        page.list.setPadding(gutter,0,gutter,dp(16));
        page.actions.setBackgroundColor(c.getColor(R.color.fog));
        page.actions.setPadding(dp(15),dp(3),dp(15),dp(6));
        page.pageTitle.setVisibility(week?View.GONE:View.VISIBLE);
        if (!week) {
            if ("模板".equals(planner.tab))
                PlanSheet.chip(this,page.top,"新建模板",R.color.v22_chip,R.drawable.plan22_plus,
                        () -> TemplateUi.edit(this,null));
            else PlanSheet.chip(this,page.top,"场地与器械",R.color.v22_chip,0,() -> go(R.id.settings,null,null));
            targetDate();
            if ("模板".equals(planner.tab)) templates();
            else LibraryUi.render(this,planner);
            return;
        }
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
        var library=PlanSheet.chip(this,page.top,"动作库",R.color.v22_chip,0,() -> {
            planner.tab="动作库";
            top();
        });
        ((LinearLayout.LayoutParams)library.getLayoutParams()).setMarginStart(dp(6));
        if (hasPlans(d.with(DayOfWeek.MONDAY)) || (!d.isBefore(LocalDate.now()) && !Planning.locked(data,day)))
            moreButton();
        calendar();
    }

    private boolean hasPlans(LocalDate monday) {
        String start=monday.toString(), end=monday.plusDays(6).toString();
        return data.plans.stream().anyMatch(p -> p.day.compareTo(start)>=0 && p.day.compareTo(end)<=0);
    }

    private void moreButton() {
        var more=PlanSheet.chip(this,page.top,"",R.color.card_surface,R.drawable.plan22_more,
                () -> options(day));
        more.setId(R.id.plan22_more);
        more.setContentDescription("更多计划操作");
        var size=new LinearLayout.LayoutParams(dp(44),dp(52));
        size.setMarginStart(dp(6));
        more.setLayoutParams(size);
        more.setCornerRadius(dp(24));
        more.setStrokeWidth(dp(1));
        more.setStrokeColor(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.edge)));
        more.setIconPadding(0);
        more.setPadding(0,0,0,0);
    }

    @Override protected void back() { showWeek(); }

    private void showWeek() {
        planner.tab="本周";
        select(LocalDate.parse(day));
    }

    private void targetDate() {
        row(frame -> {
            var banner=new LinearLayout(requireContext());
            banner.setGravity(Gravity.CENTER_VERTICAL);
            banner.setBackgroundResource(R.drawable.v22_hero);
            banner.setPadding(dp(16),dp(10),dp(12),dp(10));
            var info=new LinearLayout(requireContext());
            info.setOrientation(LinearLayout.VERTICAL);
            banner.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            LocalDate date=LocalDate.parse(day);
            String format=date.getYear()==LocalDate.now().getYear()?"M 月 d 日 · EEEE":"yyyy 年 M 月 d 日";
            label(info,date.format(DateTimeFormatter.ofPattern(format,Locale.CHINA)),17,true);
            Plan current=data.plan(day);
            String summary;
            if (date.isBefore(LocalDate.now())) summary="过去的日期只读";
            else if (Planning.locked(data,day)) summary="模板".equals(planner.tab)?
                    "已开练，模板不能覆盖当天计划":"只修改计划，不影响本场训练";
            else if (current==null) summary=Planning.resting(data,day)?"休息日":"尚未安排";
            else summary=(current.title==null?"已安排":current.title)+" · "+current.entries.size()+" 个动作";
            label(info,summary,13,false);
            PlanSheet.chip(this,banner,"更换日期",R.color.card_surface,0,() -> futurePicker(value -> select(LocalDate.parse(value))))
                    .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            var params=new android.widget.FrameLayout.LayoutParams(-1,-2);
            params.bottomMargin=dp(12);
            frame.addView(banner,params);
        });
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
        if (past && finished!=null)
            PlanSheet.primary(this,page.actions,"查看训练报告",() -> go(R.id.report,key,finished.id));
        else if (estimated!=null)
            PlanSheet.primary(this,page.actions,"核对预计安排",() -> preview(estimated));
        else if (!past && plan!=null && data.active()==null) {
            if (selected.equals(LocalDate.now())) {
                int count=TrainingStats.plannedGroups(plan);
                PlanSheet.primary(this,page.actions,"开始训练 · "+count+" 组",() -> start(plan));
            } else PlanSheet.primary(this,page.actions,"复制到今天",() -> copyFuture(plan));
        }
        if (!past && (plan!=null || estimated!=null)) row(frame -> {
            var box=new LinearLayout(requireContext());
            box.setOrientation(LinearLayout.VERTICAL);
            frame.addView(box,-1,-2);
            var tools=line(box);
            PlanSheet.chip(this,tools,"从动作库添加",R.color.v22_chip,R.drawable.plan22_plus,this::addExercise);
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

    private void addExercise() {
        new PlanAddition(this,this::showWeek).pick();
    }

    void configure(Exercise exercise) {
        new PlanAddition(this,this::showWeek).configure(exercise);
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
                display.title!=null?display.title:display.entries.get(0).name+(display.entries.size()>1?"等":"");
        var info=new LinearLayout(requireContext());
        info.setOrientation(LinearLayout.VERTICAL);
        line.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        label(info,title,21,true).setPadding(0,0,0,0);
        boolean locked=Planning.locked(data,key);
        String summary;
        if (display!=null) summary=(estimated==null?"":"周期预计 · ")+display.entries.size()+" 个动作 · "+
                TrainingStats.plannedGroups(display)+" 个工作组";
        else if (past) summary="当天没有排课";
        else if (Planning.resting(data,key)) summary="添加训练会取消当天休息";
        else if (locked) summary="可手动添加下次训练的动作";
        else summary="选择动作自由组合，或从上方选择模板";
        label(info,summary,13,false).setPadding(0,dp(2),0,dp(1));
        if (display!=null) info.setContentDescription(title+" · "+summary+" · "+duration(data,display));
        if (!past && PlanFillUi.canRest(plan)) PlanSheet.chip(this,line,"统一休息",0,R.drawable.plan22_timer,() -> PlanFillUi.rest(this,plan))
                .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        if (reason!=null) label(box,reason,14,false);
        if (locked && !past) label(box,"已开练，计划编辑不改变本场和历史。",14,false);
        if (finished!=null && !past) button(box,"查看训练报告",false,() -> go(R.id.report,key,finished.id));
        if (!past && display==null) {
            box.setBackgroundResource(R.drawable.v22_hero);
            box.setPadding(dp(16),dp(14),dp(16),dp(12));
            var create=line(box);
            create.setPadding(0,dp(10),0,0);
            PlanSheet.primary(this,create,"从动作库添加",this::addExercise);
            if (!Training.history(data).isEmpty()) {
                var copy=PlanSheet.chip(this,create,"复制上次训练",R.color.card_surface,0,() -> copyLast(key));
                ((LinearLayout.LayoutParams)copy.getLayoutParams()).setMarginStart(dp(10));
            }
        }
        if (details!=null && plan!=null) for (Entry entry:plan.entries) exercise(box,plan,entry,past);
    }

    private void exercise(LinearLayout box,Plan p,Entry entry,boolean past) {
        var row=details==null?ExerciseRow.card(this,box):line(box);
        String brief=ExerciseRow.summary(entry);
        var text=ExerciseRow.label(this,row,entry.exerciseId,entry.name,brief);
        if (!past) {
            text.setContentDescription("编辑"+entry.name+" · "+brief);
            ExerciseRow.click(this,row,text,true,() -> PlanFillUi.open(this,p,entry));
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

    private void options(String key) {
        Plan plan=data.plan(key);
        Map<String,Runnable> actions=new LinkedHashMap<>();
        LocalDate monday=LocalDate.parse(key).with(DayOfWeek.MONDAY);
        if (hasPlans(monday))
            actions.put("本周计划工作组",() -> totals(monday));
        boolean past=LocalDate.parse(key).isBefore(LocalDate.now());
        boolean locked=Planning.locked(data,key);
        if (!past && plan!=null) {
            actions.put("编辑当天计划",() -> go(R.id.plan,key,null));
            actions.put("另存模板",() -> TemplateUi.copy(this,plan,null));
        }
        if (!past && !locked) {
            boolean resting=Planning.resting(data,key);
            actions.put(resting?"取消休息":"设为休息",() -> toggleRest(key,resting));
        }
        if (actions.isEmpty()) { redraw(); return; }
        PlanSheet.options(this,key+(past?" · 只读":locked?" · 已开练":" · 计划操作"),actions);
    }

    private void copyLast(String key) {
        State seen=data;
        PlanDate dates=PlanDate.now();
        dates.check(Clock.systemDefaultZone(),key);
        Plan copied=Training.copyLast(seen,key);
        confirm("复制上次训练目标？",key+" · "+description(seen,key)+" → "+copied.entries.size()+" 个动作 · "+duration(seen,copied),
                "确认复制",() -> gym.write(seen,dates.guard(s -> Training.applyPlan(s,copied),key)));
    }

    private static String description(State state,String date) {
        Plan p=state.plan(date);
        if (p==null) return Planning.resting(state,date)?"休息":"未安排";
        return (p.title==null?"计划":p.title)+" · "+p.entries.stream().map(e -> e.name).collect(Collectors.joining("、"));
    }

    private void futurePicker(Consumer<String> selected) {
        LocalDate d=LocalDate.parse(day);
        if (d.isBefore(LocalDate.now())) d=LocalDate.now();
        var picker=track(new android.app.DatePickerDialog(requireContext(),
                (view,y,m,date) -> selected.accept(LocalDate.of(y,m+1,date).toString()),
                d.getYear(),d.getMonthValue()-1,d.getDayOfMonth()));
        ZoneId zone=ZoneId.systemDefault();
        picker.getDatePicker().setMinDate(LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli());
        picker.show();
    }

    private void toggleRest(String key,boolean resting) {
        State seen=data;
        PlanDate dates=PlanDate.now();
        dates.check(Clock.systemDefaultZone(),key);
        String after=resting?"取消休息，恢复原排课规则":"休息";
        confirm(resting?"取消这一天的休息？":"将这一天设为休息？",
                key+"\n"+description(seen,key)+" → "+after,"确认调整",() ->
                        gym.write(seen,dates.guard(s -> {
                            if (Planning.locked(s,key)) throw new IllegalArgumentException("已开练，不能更改当天安排");
                            if (resting) s.restDays.removeIf(d -> d.day.equals(key));
                            else Planning.rest(s,key);
                        },key)));
    }

    private void preview(Plan plan) {
        State seen=data;
        PlanDate dates=PlanDate.now();
        if (LocalDate.parse(plan.day).isBefore(dates.today())) { toast("过去的日期只读"); return; }
        if (Planning.locked(seen,plan.day)) { toast("该日已开练，不能覆盖"); return; }
        try { Training.validatePlan(seen,plan); }
        catch (IllegalArgumentException conflict) {
            confirm("当前无法排课", conflict.getMessage()+"。请核对当前场地和已启用的器械。","前往设置",
                    () -> go(R.id.settings,null,null));
            return;
        }
        PlanSheet panel=new PlanSheet(this,"核对安排");
        label(panel.box,plan.day+" · "+plan.title,19,true);
        label(panel.box,plan.entries.size()+" 个动作 · "+TrainingStats.plannedGroups(plan)+" 个工作组 · "+duration(seen,plan),14,false);
        boolean replacing=seen.plan(plan.day)!=null || Planning.resting(seen,plan.day);
        if (replacing) {
            var warning=label(panel.box,"将替换原安排 · "+description(seen,plan.day),14,false);
            warning.setTextColor(requireContext().getColor(R.color.pink_text));
            warning.setBackground(ViewStyles.round(requireContext(),14,requireContext().getColor(R.color.v22_prompt)));
            warning.setPadding(dp(12),dp(10),dp(12),dp(10));
        }
        for (Entry e:plan.entries) {
            var row=line(panel.box);
            row.setPadding(0,dp(8),0,dp(8));
            ExerciseRow.label(this,row,e.exerciseId,e.name,ExerciseRow.summary(e));
        }
        PlanSheet.primary(this,panel.footer,replacing?"确认替换":"确认排课",() -> {
            panel.sheet.dismiss();
            gym.write(seen,dates.guard(s -> Training.applyPlan(s,plan),plan.day),saved -> {
                if (page==null || !plan.day.equals(day) || !isResumed()) return;
                showWeek();
            });
        });
        panel.show();
    }

    private void templates() {
        List<Template> templates=Planning.templates(data);
        templates.sort(Comparator.comparing(t -> t.id.startsWith("seed-")));
        boolean writable=!LocalDate.parse(day).isBefore(LocalDate.now()) && !Planning.locked(data,day);
        for (Template t:templates) card(box -> {
            boolean seed=t.id.startsWith("seed-");
            var header=line(box);
            label(header,t.name,18,true);
            var edit=PlanSheet.chip(this,header,seed?"编辑副本":"编辑",R.color.v22_chip,0,
                    () -> TemplateUi.edit(this,t.id));
            edit.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            label(box,t.entries.stream().map(e -> e.name).collect(Collectors.joining(" · ")),14,false);
            var actions=line(box);
            int groups=t.entries.stream().mapToInt(e -> TrainingStats.groups(e,true)).sum();
            label(actions,t.entries.size()+" 个动作 · "+groups+" 组",13,false);
            var preview=PlanSheet.primary(this,actions,writable?"预览排课":"选择可排日期",() -> {
                if (writable) preview(Planning.preview(data,t.id,day));
                else futurePicker(value -> {
                    select(LocalDate.parse(value));
                    preview(Planning.preview(data,t.id,value));
                });
            });
            box.setOnClickListener(v -> preview.performClick());
            if (!seed && data.plans.stream().anyMatch(p -> t.id.equals(p.templateId)
                    && p.day.compareTo(LocalDate.now().toString())>=0 && !Planning.locked(data,p.day)))
                PlanSheet.chip(this,box,"同步已排日期",0,0,() -> TemplateSync.show(this,t.id));
        });
        row(frame -> {
            var box=new LinearLayout(requireContext());
            frame.addView(box,-1,-2);
            PlanSheet.chip(this,box,"管理排课规则",R.color.card_surface,0,
                    () -> ScheduleUi.show(this,LocalDate.parse(day).with(DayOfWeek.MONDAY).toString()));
        });
    }
}
