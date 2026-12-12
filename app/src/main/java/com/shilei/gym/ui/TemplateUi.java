package com.shilei.gym.ui;

import android.text.InputType;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Planning;
import java.util.Collections;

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
        Runnable refresh=() -> {
            template.name=Editor.value(name);
            editor.sheet.dismiss();
            edit(page,template,seen);
        };
        int i=0;
        for(Entry e:template.entries) {
            int index=i++;
            page.label(editor.box,e.name+" · "+e.sets.size()+" 组",17,true);
            for (SetRow r:e.sets)
                page.button(editor.box,(r.warmup?"热身  ":"")+TrainingPage.amount(e,r.grams,r.count)+" · "+r.restSeconds+" 秒",
                        false,() -> Editor.set(page,e,r,false,false,result -> {
                            r.grams=result.row().grams;
                            r.count=result.row().count;
                            r.restSeconds=result.row().restSeconds;
                            r.edited=true;
                            if (result.recalculate()) com.shilei.gym.training.Training.warmup(seen,e);
                            refresh.run();
                        }));
            var actions=page.line(editor.box);
            page.button(actions,"上移",false,() -> {
                Collections.swap(template.entries,index,index-1); refresh.run();
            }).setEnabled(index>0);
            page.button(actions,"增组",false,() -> {
                var last=e.sets.get(e.sets.size()-1);
                e.sets.add(com.shilei.gym.training.Training.target(last.grams,last.count,last.restSeconds,false));
                refresh.run();
            });
            page.button(actions,"移除",false,() -> { template.entries.remove(e); refresh.run(); });
        }
        page.button(editor.box,"添加动作",false,() -> Editor.picker(page,"选择模板动作",
                x -> Editor.configure(page,x,"加入模板",e -> { template.entries.add(e); refresh.run(); }),null));
        page.label(editor.box,"保存后仅影响未来预览。已排日期请单独预览并确认替换。",14,false);
        editor.save("保存模板",() -> {
            template.name=Editor.value(name);
            if (template.entries.isEmpty()) throw new IllegalArgumentException("至少选择一个动作");
            page.gym.write(seen,s -> Planning.save(s,template),saved -> page.toast("模板已保存"));
        });
    }
}
