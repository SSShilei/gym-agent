package com.shilei.gym.ui;

import com.google.gson.Gson;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Planning;
import com.shilei.gym.training.Training;
import java.util.*;
import java.util.stream.Collectors;

/** Preview only dates previously linked to this template, without advancing the schedule. */
final class TemplateSync {
    private TemplateSync() {}

    static Plan proposal(State seen,Plan old,String today) {
        if (old.day.compareTo(today)<0 || Planning.locked(seen,old.day))
            throw new IllegalArgumentException("过去或已开练，锁定");
        Plan next;
        if (old.scheduleId==null) {
            next=Planning.preview(seen,old.templateId,old.day);
        } else {
            Schedule source=State.require(seen.schedules,old.scheduleId);
            if (!source.enabled) throw new IllegalArgumentException("排课规则已停用");
            // Re-evaluate only the original schedule and force the original rotation slot,
            // even if the user has shifted this date or the pointer has since advanced.
            State isolated=new State();
            isolated.templates=seen.templates;
            isolated.venues=seen.venues;
            isolated.profiles=seen.profiles;
            isolated.exercises=seen.exercises;
            if ("rotation".equals(source.mode)) {
                Schedule clone=new Gson().fromJson(new Gson().toJson(source),Schedule.class);
                clone.pointer=clone.slots.indexOf(State.require(clone.slots,old.rotationSlotId));
                isolated.schedules.add(clone);
            } else isolated.schedules.add(source);
            next=Planning.estimate(isolated,old.day,old.day);
            if (next==null || !Objects.equals(next.templateId,old.templateId)
                    || !Objects.equals(next.rotationSlotId,old.rotationSlotId))
                throw new IllegalArgumentException("日期与原排课规则已不一致");
            next.id=old.id;
            next.revision=old.revision;
        }
        Training.validatePlan(seen,next);
        return next;
    }

    static void apply(State state,List<Plan> selected,String today) {
        if (selected.isEmpty()) throw new IllegalArgumentException("请先选择日期");
        for (Plan plan:selected) {
            Plan before=state.plan(plan.day);
            if (plan.day.compareTo(today)<0 || Planning.locked(state,plan.day) || before==null
                    || !before.id.equals(plan.id) || before.revision!=plan.revision
                    || !Objects.equals(before.templateId,plan.templateId)
                    || !Objects.equals(before.scheduleId,plan.scheduleId)
                    || !Objects.equals(before.rotationSlotId,plan.rotationSlotId))
                throw new IllegalStateException("安排已变化，请重新核对 "+plan.day);
        }
        for (Plan plan:selected) Training.applyPlan(state,plan);
    }

    static String describe(State state,Plan plan) {
        String venue=plan.venueId==null?"当前场地":state.venues.stream().filter(v -> v.id.equals(plan.venueId))
                .map(v -> v.name).findFirst().orElse("原场地已删除");
        StringBuilder summary=new StringBuilder(plan.title==null?"训练计划":plan.title).append(" · ").append(venue);
        for (Entry e:plan.entries) {
            summary.append("\n").append(e.name).append("  ");
            if (e.supersetId!=null) summary.append("超级组 ");
            if ("linear".equals(e.progression)) summary.append("线性 ");
            if ("double".equals(e.progression)) summary.append("双重 ");
            if (e.targetScale!=null) summary.append(WorkoutFragment.effort(e.targetScale,e.targetHalf)).append(' ');
            summary.append(e.sets.stream().map(r -> (r.warmup?"热身 ":r.dropId!=null?"递减 ":"")
                    + TrainingPage.amount(e,r.grams,r.count)+(r.minCount!=null?" ["+r.minCount+"–"+r.maxCount+"]":"")
                    +" 休"+r.restSeconds+"秒").collect(Collectors.joining(" / ")));
            if (e.alternatives!=null && !e.alternatives.isEmpty()) {
                List<Exercise> all=Training.exercises(state);
                summary.append("  备选 ").append(e.alternatives.stream().map(id -> all.stream()
                        .filter(x -> x.id.equals(id)).map(x -> x.name).findFirst().orElse("已停用"))
                        .collect(Collectors.joining("、")));
            }
        }
        return summary.toString();
    }

    static void show(TrainingPage page,String templateId) {
        State seen=page.data;
        PlanDate dates=PlanDate.now();
        String today=dates.today().toString();
        List<Plan> days=seen.plans.stream().filter(p -> templateId.equals(p.templateId) && p.day.compareTo(today)>=0)
                .sorted(Comparator.comparing(p -> p.day)).collect(Collectors.toList());
        if (days.isEmpty()) { page.toast("没有可同步的日期"); return; }
        Editor editor=new Editor(page,new PlanSheet(page,"同步已排日期"));
        page.label(editor.box,"仅替换勾选日期的全部目标，包括手动修改。不会推进轮换。",15,false);
        Map<String,Plan> selected=new LinkedHashMap<>();
        boolean available=false;
        for (Plan old:days) {
            try {
                Plan next=proposal(seen,old,today);
                String before=describe(seen,old),after=describe(seen,next);
                if (before.equals(after)) {
                    page.label(editor.box,old.day+" · 目标一致",15,false);
                    continue;
                }
                available=true;
                editor.check(old.day+"  采用新模板",false).setOnCheckedChangeListener((v,on) -> {
                    if (on) selected.put(old.day,next);
                    else selected.remove(old.day);
                });
                page.label(editor.box,"原安排 · "+before,14,false);
                page.label(editor.box,"新安排 · "+after,14,true);
            } catch (IllegalArgumentException invalid) { page.label(editor.box,old.day+" · "+invalid.getMessage(),15,false); }
        }
        if (!available) { editor.show(); return; }
        editor.save("核对所选日期",() -> {
            if (selected.isEmpty()) throw new IllegalArgumentException("请先勾选日期");
            List<Plan> plans=new ArrayList<>(selected.values());
            page.confirm("确认同步 "+plans.size()+" 天？",String.join("、",selected.keySet()),"确认同步",() ->
                    page.gym.write(seen,dates.guard(s -> apply(s,plans,today),plans.stream().map(p -> p.day).toArray(String[]::new)),
                            done -> page.toast("所选计划已同步")));
        });
    }
}
