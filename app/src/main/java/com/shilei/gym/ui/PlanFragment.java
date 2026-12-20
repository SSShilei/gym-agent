package com.shilei.gym.ui;

import android.os.Bundle;
import android.view.View;
import android.view.Gravity;
import java.time.format.DateTimeFormatter;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.training.PlanFill;
import com.shilei.gym.training.Planning;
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
        if (saved==null && id!=null) revealEntry();
        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN,0) {
            private int start = -1, end;
            private State initial;
            private String initialDay;
            @Override public int getDragDirs(@NonNull RecyclerView list, @NonNull RecyclerView.ViewHolder item) {
                return LocalDate.parse(day).isBefore(LocalDate.now()) || item.getBindingAdapterPosition() < 1 ? 0 : super.getDragDirs(list, item);
            }
            @Override public boolean onMove(@NonNull RecyclerView list, @NonNull RecyclerView.ViewHolder source,
                                            @NonNull RecyclerView.ViewHolder target) {
                int from = source.getBindingAdapterPosition(), to = target.getBindingAdapterPosition();
                if (from < 1 || to < 1) return false;
                if (start < 0) { start = from - 1; initial = data; initialDay=day; }
                end = to - 1;
                moveRow(from,to);
                return true;
            }
            @Override public void clearView(@NonNull RecyclerView list, @NonNull RecyclerView.ViewHolder item) {
                super.clearView(list,item);
                if (start >= 0 && data == initial && day.equals(initialDay) && start != end && page != null) {
                    int from = start, to = end;
                    String entryId=initial.plan(day).entries.get(from).id;
                    edit(p -> {
                        Entry moving=State.require(p.entries,entryId);
                        p.entries.remove(moving);
                        p.entries.add(to,moving);
                    });
                }
                initial = null;
                start = -1;
            }
            @Override public void onSwiped(@NonNull RecyclerView.ViewHolder item,int direction) {}
        }).attachToRecyclerView(page.list);
    }
    @Override protected void render() {
        title("每日计划",true);
        displayed=PlanDate.now();
        LocalDate date=LocalDate.parse(day);
        boolean past=date.isBefore(displayed.today());
        Plan plan=data.plan(day);
        var c=requireContext();
        int gutter=dp(getResources().getConfiguration().screenWidthDp<=360?10:15);
        page.list.setPadding(gutter,0,gutter,dp(16));
        page.actions.setBackgroundColor(c.getColor(R.color.fog));
        page.actions.setPadding(gutter,dp(3),gutter,dp(6));
        PlanSheet.chip(this,page.top,"选日期",R.color.v22_chip,0,() -> datePicker(value -> {
            day=value;
            id=null;
            top();
        }));
        if (!past && plan!=null) {
            var more=PlanSheet.chip(this,page.top,"",R.color.card_surface,R.drawable.plan22_more,() -> planMenu(plan));
            more.setContentDescription("更多计划操作");
            more.setIconPadding(0);
            var params=new LinearLayout.LayoutParams(dp(48),dp(52));
            params.setMarginStart(dp(6));
            more.setLayoutParams(params);
            more.setCornerRadius(dp(24));
        }
        row(frame -> {
            var box=new LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(16),dp(12),dp(16),dp(12));
            box.setBackgroundResource(R.drawable.v22_hero);
            var params=new android.widget.FrameLayout.LayoutParams(-1,-2);
            params.bottomMargin=dp(12);
            frame.addView(box,params);
            var header=line(box);
            String format=date.getYear()==displayed.today().getYear()?"M 月 d 日 · EEEE":"yyyy 年 M 月 d 日";
            var info=new LinearLayout(c);
            info.setOrientation(LinearLayout.VERTICAL);
            header.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            String when=date.format(DateTimeFormatter.ofPattern(format,Locale.CHINA));
            if (plan!=null && plan.title!=null) label(info,when,13,false);
            label(info,plan!=null && plan.title!=null?plan.title:when,19,true);
            if (!past && PlanFillUi.canRest(plan))
                PlanSheet.chip(this,header,"统一休息",R.color.card_surface,R.drawable.plan22_timer,
                        () -> PlanFillUi.rest(this,plan)).setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            if (plan!=null)
                label(box,plan.entries.size()+" 个动作 · "+TrainingStats.plannedGroups(plan)+" 个工作组 · "+duration(data,plan),14,false);
            if (past) { label(box,"过去的日期只读",13,false); return; }
            if (Planning.locked(data,day)) label(box,"仅修改以后开练的计划，本场与历史保持不变。",13,false);
            if (plan==null) {
                label(box,Planning.resting(data,day)?"加入动作将取消当天休息":getString(R.string.empty_plan),14,false);
                if (!Training.history(data).isEmpty()) PlanSheet.chip(this,box,"复制上次训练",R.color.card_surface,0,this::copyLast);
            } else PlanFillUi.undo(this,box,day);
        });
        if (plan!=null) for (Entry e:plan.entries) card(box -> entry(box,plan,e,past));
        if (past) return;
        Runnable add=() -> new PlanAddition(this,() -> page.list.scrollToPosition(data.plan(day).entries.size())).pick();
        boolean start=plan!=null && date.equals(displayed.today()) && data.active()==null;
        if (start || data.active()!=null) {
            var addButton=PlanSheet.chip(this,page.actions,"＋ 添加动作",R.color.v22_chip,0,add);
            ((LinearLayout.LayoutParams)addButton.getLayoutParams()).setMarginEnd(dp(10));
            if (start) PlanSheet.primary(this,page.actions,"开始训练",() -> start(plan));
            else PlanSheet.primary(this,page.actions,"继续本场",() -> go(R.id.workout,data.active().day,data.active().id));
        } else PlanSheet.primary(this,page.actions,"＋ 添加动作",add);
    }

    private void planMenu(Plan plan) {
        Map<String,Runnable> actions=new LinkedHashMap<>();
        if (!Training.history(data).isEmpty()) actions.put("复制上次训练",this::copyLast);
        actions.put("另存模板",() -> TemplateUi.copy(this,plan,null));
        actions.put("删除计划",this::removePlan);
        PlanSheet.options(this,day+" · 计划操作",actions);
    }

    private void copyLast() {
        State seen=data;
        String date=day;
        Plan copy=Training.copyLast(seen,date);
        var command=displayed.guard(s -> Training.applyPlan(s,copy),date);
        boolean replace=seen.plan(date)!=null || Planning.resting(seen,date);
        confirm(replace?"替换当天安排？":"复制上次训练目标？",
                date+" · "+copy.entries.size()+" 个动作 · "+duration(seen,copy)+"\n不带入实绩和完成状态。",
                replace?"确认替换":"确认复制",() -> gym.write(seen,command));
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
    private void removePlan() {
        String date = day;
        State seen=data;
        var remove=displayed.guard(s -> Training.deletePlan(s,date),date);
        confirm("删除 " + date + " 的计划？","已开始或完成的训练不受影响。","删除",
                () -> gym.write(seen,remove));
    }
    // TrainingPage saves id across recreation. It is the expanded entry, never a list position.
    void expand(Entry entry) {
        id=entry.id;
        redraw();
        revealEntry();
    }

    private void revealEntry() {
        page.list.post(() -> {
            if (page==null || data==null || id==null) return;
            Plan plan=data.plan(day);
            if (plan==null) return;
            for (int i=0;i<plan.entries.size();i++) if (id.equals(plan.entries.get(i).id)) {
                var layout=(androidx.recyclerview.widget.LinearLayoutManager)page.list.getLayoutManager();
                layout.scrollToPositionWithOffset(i+1,0);
                return;
            }
        });
    }

    private void entry(LinearLayout box,Plan plan,Entry e,boolean past) {
        var row=ExerciseRow.card(this,box);
        var text=ExerciseRow.label(this,row,e.exerciseId,e.name,ExerciseRow.summary(e));
        if (past) return;
        ExerciseRow.click(this,row,text,false,() -> PlanFillUi.open(this,plan,e));
        boolean expanded=e.id.equals(id);
        var toggle=PlanSheet.chip(this,row,expanded?"收起":"明细",R.color.v22_chip,0,() -> {
            if (expanded) { id=null; redraw(); }
            else expand(e);
        });
        toggle.setContentDescription((expanded?"收起":"展开")+e.name+"组明细");
        toggle.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        if (!expanded) return;
        var config=line(box);
        label(config,e.equipment+" · "+load(e.load),13,false);
        PlanSheet.chip(this,config,"更多",0,R.drawable.plan22_more,() -> options(plan,e))
                .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        int group=0,segment=0;
        String drop=null;
        for (SetRow r:e.sets) {
            String name;
            if (r.warmup) name="热身";
            else {
                if (r.dropId==null || !r.dropId.equals(drop)) { group++; segment=0; }
                drop=r.dropId;
                name="第 "+group+" 组"+(drop==null?"":" · 递减 "+(++segment));
            }
            var set=line(box);
            set.setBackground(ViewStyles.round(requireContext(),13,requireContext().getColor(R.color.fog)));
            ((LinearLayout.LayoutParams)set.getLayoutParams()).bottomMargin=dp(5);
            var target=label(set,name+"    "+amount(e,r.grams,r.count)+"    "+(r.restSeconds==0?"不计时":"休 "+r.restSeconds+" 秒"),14,true);
            target.setPadding(dp(10),dp(6),0,dp(6));
            target.setGravity(Gravity.CENTER_VERTICAL);
            target.setMinHeight(dp(48));
            target.setOnClickListener(v -> editRow(e,r));
            var more=PlanSheet.chip(this,set,"",0,R.drawable.plan22_more,() -> rowOptions(e,r,name));
            more.setContentDescription(name+"操作");
            more.setIconPadding(0);
            more.setLayoutParams(new LinearLayout.LayoutParams(dp(48),-2));
        }
        var actions=line(box);
        PlanSheet.chip(this,actions,"工作组",R.color.v22_chip,R.drawable.plan22_plus,() -> addRow(e,false));
        var warm=PlanSheet.chip(this,actions,"热身",R.color.v22_chip,R.drawable.plan22_plus,() -> addRow(e,true));
        ((LinearLayout.LayoutParams)warm.getLayoutParams()).setMarginStart(dp(8));
    }

    private void options(Plan plan,Entry e) {
        int index=plan.entries.indexOf(e);
        Map<String,Runnable> menu = new LinkedHashMap<>();
        boolean dropsOnly=e.sets.stream().noneMatch(PlanFill::ordinary);
        if (dropsOnly && index>0) menu.put("上移",() -> move(e,-1));
        if (dropsOnly && index+1<plan.entries.size()) menu.put("下移",() -> move(e,1));
        if (!Planning.locked(data,day)) menu.put("进阶与下次目标",() -> ProgressionUi.show(this,plan,e));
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
                PlanFillUi.create(this,x,PlanFillUi.Destination.REPLACE, replacement -> edit(p -> {
                    int at = p.entries.indexOf(State.require(p.entries,e.id));
                    replacement.id = e.id;
                    p.entries.set(at,replacement);
                })),null));
        State seen = data;
        if (e.load!=Load.BODY && e.load!=Load.ASSISTED && !Boolean.FALSE.equals(e.warmupEnabled))
            menu.put("重算自动热身组", () -> change(e, current -> Training.warmup(seen,current)));
        if (dropsOnly) menu.put("移除此动作", () -> {
            if (plan.entries.size() == 1) removePlan();
            else confirm("移除此处的" + e.name + "？", "其余动作与实绩将保留。","移除",
                    () -> edit(p -> p.entries.remove(State.require(p.entries,e.id))));
        });
        PlanSheet.options(this,e.name,menu);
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
        PlanFillUi.single(this,e,initial,warmup?"添加热身组":"添加工作组",result -> change(e,entry -> {
            int at = warmup ? 0 : entry.sets.size();
            while (at < entry.sets.size() && entry.sets.get(at).warmup) at++;
            entry.sets.add(at,result.row());
        }));
    }
    private void editRow(Entry e, SetRow r) {
        State seen = data;
        PlanFillUi.single(this,e,r,"确认目标",
                result -> change(e,entry -> {
                    SetRow row = State.require(entry.sets,r.id);
                    row.grams = result.row().grams;
                    row.count = result.row().count;
                    row.restSeconds = result.row().restSeconds;
                    row.edited = true;
                    if (result.recalculate()) Training.warmup(seen, entry);
                }));
    }
    private void rowOptions(Entry e,SetRow r,String name) {
        Map<String,Runnable> choices=new LinkedHashMap<>();
        if (!r.warmup) {
            choices.put("添加递减段",() -> {
                SetRow target=Training.target(null,r.count,r.restSeconds,false);
                PlanFillUi.single(this,e,target,"添加递减段",result -> change(e,entry -> {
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
            if (PlanFill.groupCount(e)>1)
                choices.put("删除整组递减",() -> confirm("删除整组递减？","该组和全部递减段将一起移除。","删除",() ->
                        change(e,entry -> entry.sets.removeIf(row -> r.dropId.equals(row.dropId)))));
        } else if (r.warmup || PlanFill.groupCount(e)>1)
            choices.put("删除此组", () -> change(e, entry -> entry.sets.remove(State.require(entry.sets,r.id))));
        PlanSheet.options(this,name,choices);
    }
}
