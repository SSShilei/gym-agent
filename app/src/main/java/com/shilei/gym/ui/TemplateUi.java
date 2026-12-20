package com.shilei.gym.ui;

import android.text.InputType;
import android.widget.LinearLayout;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Planning;
import java.util.*;
import com.shilei.gym.data.Models;

final class TemplateUi {
    private TemplateUi() {}

    static void copy(TrainingPage page,Plan plan, Session session) {
        State seen=page.data;
        Editor editor=new Editor(page,new PlanSheet(page,"另存为模板"));
        var name=editor.field("模板名",plan.title,InputType.TYPE_CLASS_TEXT);
        var actual=session==null?null:editor.check("使用已完成工作组的实绩作为目标",false);
        editor.save("保存模板",() -> {
            String title=title(name);
            Template draft=session==null?Planning.fromPlan(plan,title):Planning.fromSession(session,title,actual.isChecked());
            page.gym.write(seen,s -> Planning.save(s,draft),saved -> page.toast("模板已保存"));
        });
    }

    private static String title(android.widget.EditText input) {
        String title=Editor.value(input);
        if (title.isEmpty() || title.length()>100) throw new IllegalArgumentException("模板名请填写 1 到 100 个字");
        return title;
    }

    static void edit(TrainingPage page,String templateId) {
        State seen=page.data;
        // Keep unsaved changes out of the list row, including after a cancelled edit.
        Template template=templateId==null?new Template():State.require(Planning.templates(seen),templateId);
        if (template.id.startsWith("seed-")) {
            template.id=Models.id();
            template.name+=" 副本";
        }
        var panel=new PlanSheet(page,templateId==null?"新建模板":"编辑训练模板");
        Editor editor=new Editor(page,panel);
        var name=editor.field("模板名",template.name,InputType.TYPE_CLASS_TEXT);
        var places=new ArrayList<String>();
        places.add("使用当前场地");
        int selected=0;
        for (Venue venue:seen.venues) {
            places.add(venue.name);
            if (venue.id.equals(template.venueId)) selected=places.size()-1;
        }
        var venue=seen.venues.isEmpty()?null:editor.choice(editor.box,places);
        if (venue!=null) {
            venue.setContentDescription("适用场地");
            venue.setSelection(selected);
        }
        LinearLayout rows=new LinearLayout(page.requireContext());
        rows.setOrientation(LinearLayout.VERTICAL);
        editor.box.addView(rows,-1,-2);
        rows.setPadding(0,page.dp(12),0,0);
        entries(page,rows,template);
        PlanSheet.chip(page,editor.box,"添加动作",R.color.v22_chip,R.drawable.plan22_plus,() -> Editor.picker(page,"选择模板动作",
                x -> PlanFillUi.create(page,x,PlanFillUi.Destination.TEMPLATE,e -> {
                    template.entries.add(e);
                    entries(page,rows,template);
                    panel.scroll.post(() -> panel.scroll.smoothScrollTo(0,rows.getBottom()));
                }),null));
        editor.save("保存模板",() -> {
            template.name=title(name);
            if (template.entries.isEmpty()) throw new IllegalArgumentException("至少选择一个动作");
            int choice=venue==null?0:venue.getSelectedItemPosition();
            template.venueId=choice==0?null:seen.venues.get(choice-1).id;
            page.gym.write(seen,s -> Planning.save(s,template),saved -> {
                page.toast("模板已保存");
                if (templateId==null || templateId.startsWith("seed-")) {
                    if (page.page!=null) page.page.list.scrollToPosition(saved.templates.size());
                }
            });
        });
    }

    private static void entries(TrainingPage page,LinearLayout rows,Template template) {
        rows.removeAllViews();
        for (Entry entry:template.entries) {
            var row=ExerciseRow.panel(page,rows,R.color.fog);
            var text=ExerciseRow.label(page,row,entry.exerciseId,entry.name,ExerciseRow.summary(entry));
            ExerciseRow.click(page,row,text,true,() ->
                    PlanFillUi.template(page,template,entry,() -> entries(page,rows,template)));
        }
    }
}
