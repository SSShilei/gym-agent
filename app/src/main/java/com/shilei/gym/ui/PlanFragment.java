package com.shilei.gym.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Training;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;

public final class PlanFragment extends TrainingPage {
    private PlanDate displayed;
    @Override public void onViewCreated(@NonNull View view, Bundle saved) {
        super.onViewCreated(view,saved);
        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN,0) {
            private int start = -1, end;
            private State initial;
            @Override public int getDragDirs(@NonNull RecyclerView list, @NonNull RecyclerView.ViewHolder item) {
                return LocalDate.parse(day).isBefore(LocalDate.now()) || item.getBindingAdapterPosition() < 1 ? 0 : super.getDragDirs(list, item);
            }
            @Override public boolean onMove(@NonNull RecyclerView list, @NonNull RecyclerView.ViewHolder source,
                                            @NonNull RecyclerView.ViewHolder target) {
                int from = source.getBindingAdapterPosition(), to = target.getBindingAdapterPosition();
                if (from < 1 || to < 1) return false;
                if (start < 0) { start = from - 1; initial = data; }
                end = to - 1;
                moveRow(from,to);
                return true;
            }
            @Override public void clearView(@NonNull RecyclerView list, @NonNull RecyclerView.ViewHolder item) {
                super.clearView(list,item);
                if (start >= 0 && data == initial && start != end && page != null) {
                    int from = start, to = end;
                    edit(p -> p.entries.add(to, p.entries.remove(from)));
                }
                initial = null;
                start = -1;
            }
            @Override public void onSwiped(@NonNull RecyclerView.ViewHolder item,int direction) {}
        }).attachToRecyclerView(page.list);
    }
    @Override protected void render() {
        title("每日计划", true);
        button(page.top, "选日期", false, () -> datePicker(date -> {
            day = date;
            redraw();
            page.list.scrollToPosition(0);
        }));
        Plan plan = data.plan(day);
        displayed=PlanDate.now();
        boolean past=LocalDate.parse(day).isBefore(displayed.today());
        card(box -> {
            label(box, day, 18, true);
            label(box, plan == null ? getString(R.string.empty_plan) :
                    plan.entries.size() + " 个动作    ·    " + sum(plan.entries,null) + " 组    ·    "
                    + duration(data,plan), 15, false);
            if (past) { label(box,"过去的日期只读",14,false); return; }
            if (data.active() != null) label(box,"编辑只影响以后开练的场次。",14,false);
            if (plan != null) {
                label(box,"长按卡片拖动排序，点组目标修改参数。",14,false);
                button(box,"统一休息",false,() -> PlanFillUi.rest(this,plan));
                PlanFillUi.undo(this,box,day);
            }
            var actions = line(box);
            button(actions,"复制上次",false,() -> {
                if (Training.history(data).isEmpty()) { toast("还没有已完成的训练"); return; }
                State seen=data;
                String date=day;
                var copyCommand=displayed.guard(s -> Training.applyPlan(s,Training.copyLast(s,date)),date);
                Runnable copy=() -> gym.write(seen,copyCommand);
                if (plan == null) copy.run();
                else confirm("覆盖当前计划？","仅复制上次训练目标，实绩和完成状态不会带入。","覆盖",copy);
            });
            if (plan != null) button(actions,"另存模板",false,() -> TemplateUi.copy(this,plan,null));
            if (plan != null) button(actions,"删除计划",false,this::removePlan);
        });
        if (past) {
            if (plan!=null) for (Entry e:plan.entries) card(box -> {
                label(box,e.name,17,true);
                label(box,PlanFillUi.summary(e),14,false);
            });
            return;
        }
        if (plan != null) for (Entry e : plan.entries) card(box -> entry(box, plan, e));
        button(page.actions, "＋ 添加动作", true, () -> Editor.picker(this, "选择动作",
                e -> Editor.configure(this,e,"加入计划",this::addEntry),
                e -> addEntry(Training.entry(data,e.id,3,null,e.timed ? 30 : 10,90))));
        if (data.active() != null) button(page.actions, "继续本场", false, () ->
                go(R.id.workout, data.active().day, data.active().id));
        else if (plan != null && day.equals(LocalDate.now().toString()))
            button(page.actions, "开始训练", false, () -> start(plan));
    }
    private void edit(Consumer<Plan> action) {
        String date = day;
        gym.write(data, displayed.guard(s -> {
            Plan p = Training.editPlan(s,date);
            action.accept(p);
            p.source = "manual";
            Training.editManual(s,p);
        },date));
    }
    private void change(Entry e, Consumer<Entry> action) {
        edit(p -> action.accept(State.require(p.entries,e.id)));
    }
    private void addEntry(Entry entry) {
        String date = day;
        gym.write(data, displayed.guard(s -> {
            Plan p = Training.editPlan(s,date);
            p.entries.add(entry);
            p.source = "manual";
            Training.applyPlan(s,p);
        },date), s -> toast("已添加 " + entry.name));
    }
    private void removePlan() {
        String date = day;
        State seen=data;
        var remove=displayed.guard(s -> Training.deletePlan(s,date),date);
        confirm("删除 " + date + " 的计划？","已开始或完成的训练不受影响。","删除",
                () -> gym.write(seen,remove));
    }
    private void entry(LinearLayout box, Plan plan, Entry e) {
        int index = plan.entries.indexOf(e);
        var header = line(box);
        label(header, (index+1) + "   " + e.name, 18, true);
        var options = button(header, "更多", false, () -> options(plan,e,index));
        options.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        label(box, e.equipment + "    ·    " + load(e.load)+(e.supersetId!=null?" · 超级组":""), 14,false);
        button(box,"一键填充 · "+PlanFillUi.summary(e),false,() -> PlanFillUi.open(this,plan,e));
        int n = 0;
        for (SetRow r : e.sets) {
            String name = r.warmup ? "热身" : "第 " + (++n) + " 组";
            String text = name + (r.dropId==null?"    ":" · 递减 ") + amount(e, r.grams,r.count) + "    休 " + r.restSeconds + " 秒";
            var button = button(box, text,false,() -> editRow(e,r));
            button.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
        }
        var actions = line(box);
        button(actions,"＋ 工作组",false,() -> addRow(e,false));
        button(actions,"＋ 热身",false,() -> addRow(e,true));
    }
    void options(Plan plan, Entry e, int index) {
        Map<String,Runnable> menu = new LinkedHashMap<>();
        if (index > 0) menu.put("上移",() -> move(e,-1));
        if (index+1 < plan.entries.size()) menu.put("下移",() -> move(e,1));
        menu.put("进阶与下次目标",() -> ProgressionUi.show(this,plan,e));
        if (e.supersetId!=null)
            menu.put("解除超级组",() -> edit(p -> p.entries.stream().filter(item -> e.supersetId.equals(item.supersetId))
                    .forEach(item -> item.supersetId=null)));
        else if (index+1<plan.entries.size())
            menu.put("与下一项组成超级组",() -> edit(p -> {
                Entry first=State.require(p.entries,e.id);
                Entry second=p.entries.get(index+1);
                if(second.supersetId==null) second.supersetId=com.shilei.gym.data.Models.id();
                first.supersetId=second.supersetId;
            }));
        menu.put("设置首选替代动作",() -> Editor.picker(this,"候选动作",x -> {
            if(x.id.equals(e.exerciseId)) { toast("请选择其他动作"); return; }
            change(e,current -> {
                if (current.alternatives==null) current.alternatives=new ArrayList<>();
                current.alternatives.remove(x.id);
                current.alternatives.add(0,x.id);
            });
        },null));
        menu.put("替换动作", () -> Editor.picker(this, "替换 " + e.name, x ->
                Editor.configure(this,x,"替换此处", replacement -> edit(p -> {
                    int at = p.entries.indexOf(State.require(p.entries,e.id));
                    replacement.id = e.id;
                    p.entries.set(at,replacement);
                })),null));
        State seen = data;
        menu.put("重算自动热身组", () -> change(e, current -> Training.warmup(seen,current)));
        menu.put("移除此动作", () -> {
            if (plan.entries.size() == 1) removePlan();
            else confirm("移除此处的" + e.name + "？", "其余动作与实绩将保留。","移除",
                    () -> edit(p -> p.entries.remove(State.require(p.entries,e.id))));
        });
        menu(e.name, menu);
    }
    private void move(Entry e, int delta) {
        edit(p -> {
            Entry target = State.require(p.entries,e.id);
            int at = p.entries.indexOf(target);
            Collections.swap(p.entries,at,at+delta);
        });
    }
    private void addRow(Entry e, boolean warmup) {
        SetRow last = e.sets.get(e.sets.size()-1);
        SetRow initial = Training.target(warmup ? null : last.grams,last.count,last.restSeconds,warmup);
        Editor.set(this,e,initial,true,false,result -> change(e,entry -> {
            int at = warmup ? 0 : entry.sets.size();
            while (at < entry.sets.size() && entry.sets.get(at).warmup) at++;
            entry.sets.add(at,result.row());
        }));
    }
    private void editRow(Entry e, SetRow r) {
        State seen = data;
        Map<String,Runnable> choices = new LinkedHashMap<>();
        choices.put("修改组目标", () -> Editor.set(this,e,r,false,false,
                result -> change(e,entry -> {
                    SetRow row = State.require(entry.sets,r.id);
                    row.grams = result.row().grams;
                    row.count = result.row().count;
                    row.restSeconds = result.row().restSeconds;
                    row.edited = true;
                    if (result.recalculate()) Training.warmup(seen, entry);
                })));
        if (!r.warmup) {
            choices.put("添加递减段",() -> {
                SetRow target=Training.target(null,r.count,r.restSeconds,false);
                Editor.set(this,e,target,true,false,result -> change(e,entry -> {
                    SetRow first=State.require(entry.sets,r.id);
                    if (first.dropId==null) first.dropId=com.shilei.gym.data.Models.id();
                    result.row().dropId=first.dropId;
                    entry.sets.add(entry.sets.indexOf(first)+1,result.row());
                }));
            });
            if(r.dropId!=null) choices.put("拆分递减组",() -> change(e,entry ->
                    entry.sets.stream().filter(row -> r.dropId.equals(row.dropId)).forEach(row -> row.dropId=null)));
        }
        if (r.dropId!=null) {
            if (com.shilei.gym.training.PlanFill.groupCount(e)>1)
                choices.put("删除整组递减",() -> confirm("删除整组递减？","该组和全部递减段将一起移除。","删除",() ->
                        change(e,entry -> entry.sets.removeIf(row -> r.dropId.equals(row.dropId)))));
        } else if (r.warmup || com.shilei.gym.training.PlanFill.groupCount(e)>1)
            choices.put("删除此组", () -> change(e, entry -> entry.sets.remove(State.require(entry.sets,r.id))));
        menu(e.name, choices);
    }
}
