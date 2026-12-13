package com.shilei.gym.ui;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.*;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.*;
import com.shilei.gym.training.PlanFill.Field;
import java.util.*;
import java.util.stream.Collectors;
import static com.shilei.gym.ui.TrainingPage.*;
import static com.shilei.gym.training.PlanFill.Field.*;

/** One detached draft per sheet. Stable set IDs are retained when a column is replaced. */
final class PlanFillUi {
    public static final class LastChange extends ViewModel {
        private PlanFill.Preview preview;
    }
    private static LastChange last(TrainingPage page) {
        return new ViewModelProvider(page.requireActivity()).get(LastChange.class);
    }

    static void undo(TrainingPage page,LinearLayout box,String day) {
        LastChange change=last(page);
        PlanFill.Preview previous=change.preview;
        if (previous==null || !day.equals(previous.day())) return;
        if (!previous.canUndo(page.data)) {
            change.preview=null;
            return;
        }
        State seen=page.data;
        page.button(box,"撤销上次计划修改",false,() -> page.gym.write(seen,previous::undo,s -> {
            if (change.preview==previous) change.preview=null;
            if (page.page!=null) page.redraw();
        }));
    }
    private final TrainingPage page;
    private final State seen;
    private final Plan source;
    private final Entry entry;
    private final PlanFill.Draft draft;
    private final Editor ui;
    private final EnumMap<Field,EditText> inputs=new EnumMap<>(Field.class);
    private final EnumSet<Field> changed=EnumSet.noneOf(Field.class);
    private EditText size;
    private TextView save,summary;
    private LinearLayout rows;
    private boolean expanded;
    private PlanFillUi(TrainingPage page, Plan source, Entry entry) {
        this.page=page;
        this.source=source;
        this.entry=entry;
        seen=page.data;
        draft=entry==null?null:new PlanFill.Draft(seen,source,entry.id);
        ui=new Editor(page,entry==null?"统一当天休息时间":entry.name,true);
    }

    static void open(TrainingPage page,Plan plan,Entry target) {
        if (target.sets.stream().noneMatch(PlanFill::ordinary)) {
            page.confirm("该动作只有递减组","可在每日计划中单独修改每一段。","逐段编辑",
                    () -> page.go(com.shilei.gym.R.id.plan,plan.day,null));
            return;
        }
        new PlanFillUi(page,plan,target).showEntry();
    }
    static void rest(TrainingPage page,Plan plan) {
        PlanFillUi edit=new PlanFillUi(page,plan,null);
        int actions=0, sets=0;
        for (Entry e:plan.entries) if (e.supersetId==null) {
            int n=(int)e.sets.stream().filter(PlanFill::ordinary).count();
            if (n>0) actions++;
            sets+=n;
        }
        int excluded=sum(plan.entries,null)-sets;
        page.label(edit.ui.box,plan.day+" · "+actions+" 个动作 · "+sets+" 个普通工作组",17,true);
        page.label(edit.ui.box,"保留每组重量、次数及实绩。排除 "+excluded+" 个热身、超级组或递减段。",14,false);
        edit.counter(REST,"休息（秒）",90);
        edit.presets();
        page.button(edit.ui.footer,"一键填充休息时间",true,() -> {
            int seconds=Editor.number(edit.inputs.get(REST),0,3600);
            edit.submit(PlanFill.rest(edit.seen,plan,seconds));
        }).setEnabled(sets>0);
        edit.ui.show();
    }

    static String summary(Entry e) {
        String text=PlanFill.groupCount(e)+" 组";
        Set<String> loads=new LinkedHashSet<>(),rests=new LinkedHashSet<>();
        for (SetRow r:e.sets) if (!r.warmup) {
            loads.add(amount(e,r.grams,r.count));
            rests.add(r.restSeconds==0?"不计时":"休 "+r.restSeconds+" 秒");
        }
        return text+" · "+(e.load==Load.EACH?"每手 ":e.load==Load.ASSISTED?"辅助 ":"")
                +(loads.size()==1?loads.iterator().next():"逐组设置")
                +" · "+(rests.size()==1?rests.iterator().next():"分组休息");
    }

    private void showEntry() {
        var line=page.line(ui.box);
        page.label(line,entry.equipment+" · "+load(entry.load),15,false);
        page.button(line,"带入上次",false,this::history);
        SetRow first=entry.sets.stream().filter(PlanFill::ordinary).findFirst().orElseThrow();
        page.label(ui.box,"从首个普通工作组开始，只统一改动过的列。热身和递减段单独处理。",14,false);
        counter(null,"工作组数",PlanFill.groupCount(entry));
        if (entry.load!=Load.BODY) counter(WEIGHT,(entry.load==Load.EACH?"每手":load(entry.load))+" kg",first.grams);
        counter(COUNT,entry.timed?"时长（秒）":"次数",first.count);
        counter(REST,"休息（秒）",first.restSeconds);
        presets();
        var controls=page.line(ui.box);
        page.label(controls,"工作组预览",16,true);
        var toggle=page.button(controls,"逐组微调",false,() -> {
            read();
            expanded=!expanded;
            render();
        });
        summary=page.label(ui.box,summary(entry),14,false);
        rows=new LinearLayout(ui.box.getContext());
        rows.setOrientation(LinearLayout.VERTICAL);
        ui.box.addView(rows,-1,-2);
        rows.setOnHierarchyChangeListener(new android.view.ViewGroup.OnHierarchyChangeListener() {
            public void onChildViewAdded(View parent, View child) { toggle.setText("收起明细"); }
            public void onChildViewRemoved(View parent, View child) { toggle.setText("逐组微调"); }
        });
        page.button(ui.box,"更多 · 排序、替换与移除",false,() -> {
            ui.sheet.dismiss();
            if (page instanceof PlanFragment detail) detail.options(source,entry,source.entries.indexOf(entry));
            else page.go(com.shilei.gym.R.id.plan,source.day,null);
        });
        save=page.button(ui.footer,"",true,() -> {
            read();
            render();
            submit(draft.preview());
        });
        render();
        ui.show();
    }

    private void counter(Field field,String label,Integer initial) {
        LinearLayout line=page.line(ui.box);
        var minus=page.button(line,"−",false,() -> step(field,-1));
        EditText input=field==WEIGHT?ui.weight(label,initial):ui.count(label,initial);
        View wrapper=(View)input.getParent();
        while (wrapper.getParent()!=ui.box) wrapper=(View)wrapper.getParent();
        ui.box.removeView(wrapper);
        line.addView(wrapper,new LinearLayout.LayoutParams(0,-2,1));
        var plus=page.button(line,"＋",false,() -> step(field,1));
        for (var b:new TextView[]{minus,plus}) b.setLayoutParams(new LinearLayout.LayoutParams(page.dp(48),-2));
        minus.setContentDescription("减少"+label);
        plus.setContentDescription("增加"+label);
        input.setContentDescription(label);
        if (field==null) size=input;
        else inputs.put(field,input);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {}
            @Override public void afterTextChanged(Editable value) {
                if (field!=null) changed.add(field);
                if (summary!=null) {
                    String hint=changed.stream().map(k -> k==WEIGHT?"重量":k==COUNT?"目标":"休息")
                            .collect(Collectors.joining("、"));
                    summary.setText("将统一"+(hint.isEmpty()?"工作组数":hint)+"，其他列保留。点逐组微调预览。");
                    save.setText("一键填充 "+Editor.value(size)+" 个工作组");
                    rows.removeAllViews();
                    expanded=false;
                }
            }
        });
    }
    private void step(Field f,int direction) {
        EditText input=f==null?size:inputs.get(f);
        if (f==WEIGHT) {
            Integer next=draft.step(Editor.grams(input),direction);
            if (next==null) throw new IllegalArgumentException("没有可用的相邻档位");
            input.setText(kg(next));
        } else {
            int min=f==REST?0:1, max=f==REST?3600:f==null?100:entry.timed?86400:10000;
            int value=Editor.number(input,min,max);
            input.setText(String.valueOf(Math.min(max,Math.max(min,value+direction*(f==REST?15:1)))));
        }
    }
    private void presets() {
        var strip=new HorizontalScrollView(ui.box.getContext());
        var options=new LinearLayout(strip.getContext());
        strip.addView(options,-2,-2);
        ui.box.addView(strip,-1,-2);
        for (int seconds:new int[]{0,60,90,120,180})
            page.button(options,seconds==0?"不计时":seconds+" 秒",false,() ->
                    inputs.get(REST).setText(String.valueOf(seconds))).setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
    }
    private void read() {
        draft.resize(Editor.number(size,1,100));
        for (Field f:changed) {
            EditText input=inputs.get(f);
            try {
                draft.fill(f, f==WEIGHT?Editor.grams(input):Integer.valueOf(f==REST?Editor.number(input,0,3600)
                        :Editor.number(input,1,entry.timed?86400:10000)));
            } catch (IllegalArgumentException invalid) {
                input.requestFocus();
                input.setError(invalid.getMessage());
                throw invalid;
            }
        }
        changed.clear();
    }
    private void render() {
        Entry current=draft.snapshot();
        int editable=(int)current.sets.stream().filter(PlanFill::ordinary).count();
        save.setText("一键填充 "+editable+" 个工作组");
        summary.setText(summary(current));
        rows.removeAllViews();
        if (!expanded) return;
        int index=0;
        for (SetRow row:current.sets) {
            if (row.warmup) continue;
            if (row.dropId!=null) {
                page.label(rows,"递减段 · "+amount(entry,row.grams,row.count)+" · 单独设置",14,false);
                continue;
            }
            String number="第 "+(++index)+" 组";
            page.button(rows,number+" · "+amount(entry,row.grams,row.count)+" · "+row.restSeconds+" 秒",false,
                    () -> Editor.set(page,entry,row,false,false,values -> {
                        SetRow value=values.row();
                        try {
                            if (!Objects.equals(value.grams,row.grams)) draft.edit(row.id,WEIGHT,value.grams);
                            draft.edit(row.id,COUNT,value.count);
                            draft.edit(row.id,REST,value.restSeconds);
                        } catch (IllegalArgumentException error) {
                            throw new IllegalArgumentException(number+" · "+error.getMessage());
                        }
                        render();
                    }));
        }
        page.button(rows,"应用首个普通组到其余组",false,() -> {
            SetRow first=current.sets.stream().filter(PlanFill::ordinary).findFirst().orElseThrow();
            Map<String,Runnable> choices=new LinkedHashMap<>();
            if (entry.load!=Load.BODY) choices.put("只填重量",() -> applyFirst(WEIGHT,first.grams));
            choices.put(entry.timed?"只填时长":"只填次数",() -> applyFirst(COUNT,first.count));
            choices.put("只填休息",() -> applyFirst(REST,first.restSeconds));
            page.menu("影响其余 "+(editable-1)+" 个普通组",choices);
        }).setEnabled(editable>1);
    }
    private void applyFirst(Field f,Integer value) {
        draft.fill(f,value);
        inputs.get(f).setText(f==WEIGHT?kg(value):String.valueOf(value));
        changed.clear();
        expanded=true;
        render();
    }
    private void history() {
        Map<String,Runnable> choices=new LinkedHashMap<>();
        for (Session session:Training.history(seen)) {
            for (Entry e:session.entries) {
                if (!e.exerciseId.equals(entry.exerciseId) || e.timed!=entry.timed || e.load!=entry.load) continue;
                for (SetRow row:e.sets) if (!row.warmup && row.status==Status.DONE && row.dropId==null) {
                    String key=session.day+" · 动作 "+(session.entries.indexOf(e)+1)+" · 组 "+(e.sets.indexOf(row)+1)
                            +" · "+amount(e,row.actualGrams,row.actualCount);
                    choices.put(key,() -> page.confirm("带入这组实绩？","将覆盖普通工作组的重量及目标输入，保留休息。","带入",() -> {
                        if(entry.load!=Load.BODY) inputs.get(WEIGHT).setText(kg(row.actualGrams));
                        inputs.get(COUNT).setText(String.valueOf(row.actualCount));
                    }));
                }
            }
            if (!choices.isEmpty()) break;
        }
        if (choices.isEmpty()) page.toast("暂无可比工作组");
        else page.menu("选择上次实绩",choices);
    }
    private void submit(PlanFill.Preview preview) {
        if (preview.rows==0 && !preview.warmupsChanged) throw new IllegalArgumentException("没有需要修改的组");
        LastChange change=last(page);
        Runnable write=() -> {
            if (!ui.sheet.isShowing()) return;
            page.gym.write(seen,preview::apply,s -> {
                change.preview=preview;
                ui.sheet.dismiss();
                if (page.page!=null) page.redraw();
            });
        };
        if (preview.warmupsChanged || !preview.removed.isEmpty()) {
            StringBuilder impact=new StringBuilder("调整后约 "+((preview.seconds+59)/60)+" 分钟");
            for (String removed:preview.removed) impact.append("\n移除 ").append(removed);
            if (preview.warmupsChanged)
                impact.append("\n自动热身 ").append(auto(entry)).append(" → ")
                        .append(auto(State.require(preview.result().entries,entry.id)));
            page.confirm("核对组数与热身",impact.toString(),"确认保存",write);
        } else write.run();
    }
    private static String auto(Entry e) {
        String text=e.sets.stream().filter(r -> r.automatic&&!r.edited)
                .map(r -> amount(e,r.grams,r.count)).collect(Collectors.joining("、"));
        return text.isEmpty()?"无":text;
    }
}
