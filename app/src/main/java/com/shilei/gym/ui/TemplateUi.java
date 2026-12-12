package com.shilei.gym.ui;

import android.text.InputType;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Planning;
import java.util.*;
import com.shilei.gym.data.Models;
import com.shilei.gym.training.Training;

final class TemplateUi {
    private TemplateUi() {}

    static void copy(TrainingPage page,Plan plan, Session session) {
        State seen=page.data;
        Editor editor=new Editor(page,"另存为模板");
        var name=editor.field("模板名",plan.title,InputType.TYPE_CLASS_TEXT);
        var actual=session==null?null:editor.check("使用已完成工作组的实绩作为目标",false);
        editor.save("保存模板",() -> {
            String title=Editor.value(name);
            Template draft=session==null?Planning.fromPlan(plan,title):Planning.fromSession(session,title,actual.isChecked());
            page.gym.write(seen,s -> Planning.save(s,draft),saved -> page.toast("模板已保存"));
        });
    }

    static void edit(TrainingPage page,Template template) {
        if (template.id.startsWith("seed-")) {
            template.id=com.shilei.gym.data.Models.id();
            template.name+=" 副本";
        }
        edit(page,template,page.data);
    }
    private static void edit(TrainingPage page,Template template, State seen) {
        Editor editor=new Editor(page,"编辑训练模板");
        var name=editor.field("模板名",template.name,InputType.TYPE_CLASS_TEXT);
        var places=new ArrayList<String>();
        places.add("使用当前场地");
        int selected=0;
        for (Venue venue:seen.venues) {
            places.add(venue.name);
            if (venue.id.equals(template.venueId)) selected=places.size()-1;
        }
        page.label(editor.box,"适用场地",15,false);
        var venue=editor.choice(editor.box,places);
        venue.setSelection(selected);
        Runnable update=() -> {
            int choice=venue.getSelectedItemPosition();
            template.venueId=choice==0?null:seen.venues.get(choice-1).id;
            template.name=Editor.value(name);
        };
        Runnable refresh=() -> {
            update.run();
            editor.sheet.dismiss();
            edit(page,template,seen);
        };
        int i=0;
        for(Entry e:template.entries) {
            int index=i++;
            page.label(editor.box,e.name+" · "+e.sets.size()+" 组",17,true);
            for (SetRow r:e.sets)
                page.button(editor.box,(r.warmup?"热身  ":r.dropId!=null?"递减  ":"")+TrainingPage.amount(e,r.grams,r.count)+" · "+r.restSeconds+" 秒",
                        false,() -> Editor.set(page,e,r,false,false,result -> {
                            r.grams=result.row().grams;
                            r.count=result.row().count;
                            r.restSeconds=result.row().restSeconds;
                            r.edited=true;
                            if (result.recalculate()) com.shilei.gym.training.Training.warmup(seen,e);
                            refresh.run();
                        }));
            String rule="linear".equals(e.progression)?"线性进阶":"double".equals(e.progression)?"双重进阶":"沿用目标";
            var config=page.line(editor.box);
            page.button(config,rule,false,() -> progression(page,e,refresh));
            page.button(config,e.supersetId==null?"组合":"超级组",false,() -> combine(page,template,index,refresh));
            page.button(config,"备选 "+(e.alternatives==null?0:e.alternatives.size()),false,() -> alternatives(page,e,refresh));
            var actions=page.line(editor.box);
            page.button(actions,"上移",false,() -> {
                Collections.swap(template.entries,index,index-1); refresh.run();
            }).setEnabled(index>0);
            page.button(actions,"增组",false,() -> {
                var last=e.sets.get(e.sets.size()-1);
                e.sets.add(com.shilei.gym.training.Training.target(last.grams,last.count,last.restSeconds,false));
                refresh.run();
            });
            page.button(actions,"减组",false,() -> {
                for (int n=e.sets.size()-1;n>=0;n--) if (!e.sets.get(n).warmup) {
                    e.sets.remove(n); break;
                }
                refresh.run();
            }).setEnabled(e.sets.stream().filter(r -> !r.warmup).count()>1);
            page.button(actions,"移除",false,() -> { template.entries.remove(e); refresh.run(); });
        }
        page.button(editor.box,"添加动作",false,() -> Editor.picker(page,"选择模板动作",
                x -> Editor.configure(page,x,"加入模板",e -> { template.entries.add(e); refresh.run(); }),null));
        page.label(editor.box,"保存后仅影响未来预览。已排日期请单独预览并确认替换。",14,false);
        editor.save("保存模板",() -> {
            update.run();
            if (template.entries.isEmpty()) throw new IllegalArgumentException("至少选择一个动作");
            if (template.name.isEmpty()) throw new IllegalArgumentException("请填写模板名");
            page.gym.write(seen,s -> Planning.save(s,template),saved -> {
                page.toast("模板已保存");
                if (page.page!=null && page.isResumed() && saved.plans.stream().anyMatch(p -> template.id.equals(p.templateId)
                        && p.day.compareTo(java.time.LocalDate.now().toString())>=0)) TemplateSync.show(page,template.id);
            });
        });
    }
    private static void alternatives(TrainingPage page,Entry entry,Runnable refresh) {
        Editor editor=new Editor(page,"预设备选 · "+entry.name);
        List<String> choices=entry.alternatives==null?new ArrayList<>():new ArrayList<>(entry.alternatives);
        for (Exercise x:com.shilei.gym.training.Equipment.alternatives(page.data,entry,Collections.emptySet())) {
            editor.check(x.name+" · "+x.equipment,choices.contains(x.id)).setOnCheckedChangeListener((v,selected) -> {
                if (selected) choices.add(x.id);
                else choices.remove(x.id);
            });
        }
        editor.save("保存备选",() -> { entry.alternatives=choices; refresh.run(); });
    }

    private static void combine(TrainingPage page,Template template,int index,Runnable refresh) {
        Entry e=template.entries.get(index);
        Map<String,Runnable> choices=new LinkedHashMap<>();
        if (e.supersetId!=null) choices.put("解除超级组",() -> {
            String id=e.supersetId;
            for(Entry item:template.entries) if(id.equals(item.supersetId)) item.supersetId=null;
            refresh.run();
        });
        else if (index+1<template.entries.size()) {
            Entry following=template.entries.get(index+1);
            choices.put("与"+following.name+"组成超级组",() -> {
                if(following.supersetId==null) following.supersetId=Models.id();
                e.supersetId=following.supersetId;
                refresh.run();
            });
        }
        choices.put("末组添加递减段",() -> {
            SetRow last=e.sets.stream().filter(r -> !r.warmup).reduce((a,b) -> b).get();
            SetRow child=Training.target(null,last.count,last.restSeconds,false);
            Editor.set(page,e,child,true,false,edit -> {
                if (last.dropId==null) last.dropId=Models.id();
                edit.row().dropId=last.dropId;
                e.sets.add(e.sets.indexOf(last)+1,edit.row());
                refresh.run();
            });
        });
        if (e.sets.stream().anyMatch(r -> r.dropId!=null)) choices.put("拆分递减组",() -> {
            e.sets.forEach(r -> r.dropId=null);
            refresh.run();
        });
        page.menu("调整组合 · "+e.name,choices);
    }

    private static void progression(TrainingPage page,Entry entry,Runnable refresh) {
        Editor editor=new Editor(page,"进阶规则 · "+entry.name);
        var modes=Arrays.asList("off","linear","double");
        var rule=editor.choice(editor.box,Arrays.asList("沿用目标","线性进阶","双重进阶"));
        rule.setSelection(Math.max(0,modes.indexOf(entry.progression)));
        SetRow first=entry.sets.stream().filter(r -> !r.warmup).findFirst().get();
        int cap=entry.timed?86400:10000;
        String unit=entry.timed?"秒":"次";
        var lower=editor.count("双重进阶下限 · "+unit,first.minCount==null?first.count:first.minCount);
        var upper=editor.count("双重进阶上限 · "+unit,first.maxCount==null?Math.min(cap,first.count+2):first.maxCount);
        List<String> labels=new ArrayList<>();
        labels.add("不限制用力程度");
        for (int half=0;half<=10;half+=2) labels.add("最低 "+WorkoutFragment.effort("RIR",half));
        labels.add("最低 RIR 5 以上");
        for (int half=2;half<=20;half++) labels.add("最高 "+WorkoutFragment.effort("RPE",half));
        var effort=editor.choice(editor.box,labels);
        if (entry.targetHalf!=null) effort.setSelection("RIR".equals(entry.targetScale)?
                (entry.targetHalf==11?7:entry.targetHalf/2+1):entry.targetHalf+6);
        editor.save("保存规则",() -> {
            int index=rule.getSelectedItemPosition();
            Integer min=index==2?Editor.number(lower,1,cap):null;
            Integer max=index==2?Editor.number(upper,min,cap):null;
            int level=effort.getSelectedItemPosition();
            entry.targetScale=level==0?null:level<8?"RIR":"RPE";
            entry.targetHalf=level==0?null:level==7?11:level<7?(level-1)*2:level-6;
            entry.progression=modes.get(index);
            for (SetRow row:entry.sets) if(!row.warmup) {
                row.minCount=min;
                row.maxCount=max;
                if (min!=null) row.count=Math.min(max,Math.max(min,row.count));
            }
            refresh.run();
        });
    }
}
