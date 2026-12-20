package com.shilei.gym.ui;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;

/** Each tab edits its own persisted split. A start creates only a workout snapshot. */
public final class ChooseFragment extends TrainingPage {
    public static final class Selection extends ViewModel {
        String key="chest", muscle="";
        boolean selected, library;
    }
    private Selection selection;
    private final Map<String,Exercise> available=new LinkedHashMap<>();

    @Override public void onViewCreated(@NonNull View view,Bundle saved) {
        selection=new ViewModelProvider(this).get(Selection.class);
        if (saved!=null) {
            selection.key=saved.getString("split","chest");
            selection.muscle=saved.getString("muscle","");
            selection.selected=saved.getBoolean("selected");
            selection.library=saved.getBoolean("library");
        }
        if (saved==null && "free".equals(id)) {
            selection.key="free";
            id=null;
        }
        super.onViewCreated(view,saved);
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("split",selection.key);
        out.putString("muscle",selection.muscle);
        out.putBoolean("selected",selection.selected);
        out.putBoolean("library",selection.library);
    }
    private void change(Consumer<Split> edit) {
        String key=selection.key;
        gym.write(data,s -> {
            Split next=Splits.get(s,key);
            edit.accept(next);
            Splits.save(s,next);
        });
    }
    @Override protected void render() {
        title("选择训练",true);
        available.clear();
        for (Exercise x:Training.search(data,"","","")) available.put(x.id,x);
        String key=selection.key;
        Split split=Splits.get(data,key);
        boolean free=key.equals("free");
        boolean selected=selection.selected;
        boolean library=free || selection.library;
        int count=split.selected.size();
        label(page.top,free?"自由训练":Splits.title(key),14,false);
        card(box -> {
            box.setPadding(dp(4),dp(4),dp(4),dp(4));
            var tabs=line(box);
            for (String tab:Splits.KEYS) {
                var b=button(tabs,"free".equals(tab)?"其他":Splits.title(tab),tab.equals(key),() -> {
                    selection.key=tab;
                    selection.selected=selection.library=false;
                    selection.muscle="";
                    top();
                });
                b.setPadding(0,dp(6),0,dp(6));
                b.setSelected(tab.equals(key));
            }
        });
        card(box -> {
            var options=line(box);
            if (!free) {
                button(options,"恢复推荐",false,() -> change(Splits::reset));
                button(options,library?"返回推荐":"自选动作",false,() -> {
                    selection.library=!library;
                    selection.selected=false;
                    top();
                });
            }
            button(options,"清空选择",false,() -> confirm("清空"+Splits.title(key)+"？",
                    "保留调整过的组数、重量与休息。","清空",() -> change(s -> s.selected.clear()))).setEnabled(count!=0);
            if (!selected && library) {
                String[] muscles={"胸部","背部","肩部","腿部","臀部","手臂","核心",""};
                for (int i=0;i<2;i++) {
                    var group=line(box);
                    for(int j=0;j<4;j++) {
                        String muscle=muscles[4*i+j];
                        button(group,muscle.isEmpty()?"全部":muscle,muscle.equals(selection.muscle),
                                () -> { selection.muscle=muscle; top(); });
                    }
                }
            }
            label(box,selected?"已选 "+count+" 项，按下列顺序开练":"点动作名设置目标，选择自动保存。",14,false);
        });
        if (selected) {
            for (String item:split.selected) option(split,item,true);
        } else if (library) {
            for (Exercise exercise:available.values())
                if (selection.muscle.isEmpty() || selection.muscle.equals(exercise.muscle)) option(split,exercise.id,false);
        } else {
            for (String item:split.selected) option(split,item,false);
            card(box -> label(box,"还可以选",17,true));
            List<String> choices=new ArrayList<>(Splits.candidates(key));
            choices.addAll(Splits.recommended(key));
            for (String item:choices) if (!split.selected.contains(item)) option(split,item,false);
        }
        soft(page.actions,selected?"继续添加":"已选 "+count+" 项",() -> {
            selection.selected=!selected;
            if (selected) selection.library=true;
            top();
        });
        if (data.active()!=null) button(page.actions,"继续本场",true,() -> go(R.id.workout,data.active().day,data.active().id));
        else button(page.actions,selected?"开始训练":"下一步 · "+count+" 项",true,() -> {
            Splits.preview(data,split,LocalDate.now().toString());
            if (!selected) { selection.selected=true; top(); }
            else begin(null,key);
        }).setEnabled(count>0);
    }

    private void option(Split split,String exerciseId,boolean sortable) {
        Exercise x=available.get(exerciseId);
        int pos=split.selected.indexOf(exerciseId);
        if (x==null && pos<0) return;
        card(box -> {
            box.setPadding(dp(14),dp(8),dp(8),dp(8));
            var row=line(box);
            if (x!=null) {
                Entry target=Splits.target(data,split,x.id);
                SetRow first=target.sets.stream().filter(r -> !r.warmup).findFirst().get();
                long sets=target.sets.stream().filter(r -> !r.warmup).count();
                var names=new LinearLayout(requireContext());
                names.setOrientation(LinearLayout.VERTICAL);
                names.setGravity(Gravity.CENTER_VERTICAL);
                names.setMinimumHeight(dp(56));
                add(row,names);
                label(names,x.name,16,true);
                label(names,x.muscle+" · "+sets+" 组 · "+amount(target,first.grams,first.count),14,false);
                names.setOnClickListener(v -> PlanFillUi.create(this,x,PlanFillUi.Destination.SELECTION,target,
                        entry -> change(next -> Splits.put(next,entry))));
            } else {
                String name=Training.exercises(data).stream().filter(item -> item.id.equals(exerciseId))
                        .map(item -> item.name).findFirst().orElse("动作");
                label(row,name+" · 当前场地不可用",15,false);
            }
            var toggle=button(row,pos<0?"添加":"移除",pos<0,() -> change(s -> {
                if (pos<0) s.selected.add(exerciseId);
                else s.selected.remove(exerciseId);
            }));
            toggle.setLayoutParams(new LinearLayout.LayoutParams(dp(68),-2));
            if (pos>=0) toggle.setTextColor(requireContext().getColor(R.color.pink_text));
            if (sortable) {
                var tools=line(box);
                button(tools,"上移",false,() -> change(s -> Collections.swap(s.selected,pos,pos-1))).setEnabled(pos>0);
                button(tools,"下移",false,() -> change(s -> Collections.swap(s.selected,pos,pos+1))).setEnabled(pos+1<split.selected.size());
            }
        });
    }
}
