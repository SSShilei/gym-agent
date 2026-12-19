package com.shilei.gym.ui;

import android.view.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import com.google.android.material.button.MaterialButton;
import com.shilei.gym.R;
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
        private PlanDate date;
    }
    private static LastChange last(TrainingPage page) {
        return new ViewModelProvider(page.requireActivity()).get(LastChange.class);
    }

    static void undo(TrainingPage page,LinearLayout box,String day) {
        LastChange change=last(page);
        PlanFill.Preview previous=change.preview;
        if (previous==null || !day.equals(previous.day())) return;
        PlanDate date=change.date;
        if (!PlanDate.now().equals(date) || !previous.canUndo(page.data)) {
            change.preview=null;
            return;
        }
        State seen=page.data;
        page.button(box,"撤销上次计划修改",false,() -> page.gym.write(seen,date.guard(previous::undo,day),s -> {
            if (change.preview==previous) change.preview=null;
            if (page.page!=null) page.redraw();
        }));
    }
    private final TrainingPage page;
    private final State seen;
    private final PlanDate dates=PlanDate.now();
    private final Plan source;
    private final Entry entry;
    private final PlanFill.Draft draft;
    private final PlanSheet ui;
    private final EnumMap<Field,EditText> inputs=new EnumMap<>(Field.class);
    private final EnumSet<Field> changed=EnumSet.noneOf(Field.class);
    private EditText size;
    private TextView save,summary,hint,toggle;
    private boolean dirty, converting;
    private MassUnit unit=Units.training();
    private final List<Cell> cells=new ArrayList<>();
    private record Cell(String id,Field field,EditText input) {}
    private LinearLayout rows;
    private boolean expanded;
    private PlanFillUi(TrainingPage page, Plan source, Entry entry) {
        dates.check(java.time.Clock.systemDefaultZone(),source.day);
        this.page=page;
        this.source=source;
        this.entry=entry;
        seen=page.data;
        draft=entry==null?null:new PlanFill.Draft(seen,source,entry.id);
        ui=new PlanSheet(page,entry==null?"统一当天休息时间":entry.name);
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

    static String summary(Entry e) { return summary(e,Units.training()); }
    private static String summary(Entry e, MassUnit unit) {
        String text=PlanFill.groupCount(e)+" 组";
        Set<String> loads=new LinkedHashSet<>(),rests=new LinkedHashSet<>();
        for (SetRow r:e.sets) if (!r.warmup) {
            loads.add(amount(e,r.grams,r.count,unit));
            rests.add(r.restSeconds==0?"不计时":r.restSeconds+" 秒");
        }
        return text+" · "+(e.load==Load.EACH?"每手 ":e.load==Load.ASSISTED?"辅助 ":e.load==Load.EXTRA?"额外负重 ":"")
                +(loads.size()==1?loads.iterator().next():"逐组设置")
                +" · "+(rests.size()==1?rests.iterator().next():"分组休息");
    }

    private void showEntry() {
        var line=page.line(ui.box);
        page.label(line,(entry.load==Load.EACH?"单手重量":entry.equipment)+" · 每组目标",13,false);
        PlanSheet.chip(page,line,"带入上次",0,R.drawable.plan22_history,this::history)
                .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        ((LinearLayout.LayoutParams)line.getLayoutParams()).bottomMargin=page.dp(9);
        SetRow first=entry.sets.stream().filter(PlanFill::ordinary).findFirst().orElseThrow();
        counter(null,"工作组数",PlanFill.groupCount(entry));
        if (entry.load!=Load.BODY) counter(WEIGHT,(entry.load==Load.EACH?"每手":entry.load==Load.TOTAL?"重量":load(entry.load))+" "+unit,first.grams);
        counter(COUNT,entry.timed?"时长（秒）":"次数",first.count);
        counter(REST,"休息（秒）",first.restSeconds);
        presets();
        var divider=new View(ui.box.getContext());
        divider.setBackgroundColor(page.requireContext().getColor(R.color.edge));
        var lp=new LinearLayout.LayoutParams(-1,page.dp(1));
        lp.setMargins(0,page.dp(6),0,page.dp(10));
        ui.box.addView(divider,lp);
        var controls=page.line(ui.box);
        page.label(controls,"工作组预览",14,true);
        var disclosure=PlanSheet.chip(page,controls,"逐组微调",0,0,() -> {
            read();
            expanded=!expanded;
            render();
        });
        disclosure.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_END);
        disclosure.setIconResource(R.drawable.v22_chevron);
        disclosure.setIconSize(page.dp(17));
        disclosure.setIconTint(ColorStateList.valueOf(page.requireContext().getColor(R.color.v22_nav)));
        ((LinearLayout.LayoutParams)controls.getLayoutParams()).bottomMargin=page.dp(9);
        disclosure.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        toggle=disclosure;
        summary=page.label(ui.box,"",14,true);
        summary.setPadding(page.dp(12),page.dp(10),page.dp(12),page.dp(10));
        summary.setBackground(ViewStyles.round(page.requireContext(),14,page.requireContext().getColor(R.color.fog)));
        rows=new LinearLayout(ui.box.getContext());
        rows.setOrientation(LinearLayout.VERTICAL);
        ui.box.addView(rows,-1,-2);
        hint=page.label(ui.box,"改动哪个参数，就统一填充哪一列。",13,false);
        hint.setPadding(0,page.dp(11),0,page.dp(10));
        if (entry.sets.stream().anyMatch(r -> !PlanFill.ordinary(r)))
            page.label(ui.box,"不统一热身和递减段。删组或调整自动热身时将另行核对。",13,false);
        var actions=page.line(ui.box);
        int index=source.entries.indexOf(entry);
        page.button(actions,"上移",false,() -> modify(-1)).setEnabled(index>0);
        page.button(actions,"下移",false,() -> modify(1)).setEnabled(index+1<source.entries.size());
        page.button(actions,"移除动作",false,() -> modify(0)).setTextColor(page.requireContext().getColor(R.color.pink_text));
        save=page.button(ui.footer,"",true,() -> {
            read();
            if (sameTargets(draft.snapshot())) { ui.sheet.dismiss(); return; }
            submit(draft.preview());
        });
        save.setTextSize(16);
        save.setMinHeight(page.dp(59));
        render();
        ui.show();
    }

    private void modify(int delta) {
        Runnable apply=() -> page.gym.write(seen,dates.guard(s -> {
            Plan target=Training.editPlan(s,source.day);
            Entry item=State.require(target.entries,entry.id);
            if (delta==0 && target.entries.size()==1) { Training.deletePlan(s,source.day); return; }
            if (delta==0) target.entries.remove(item);
            else {
                int index=target.entries.indexOf(item);
                Collections.swap(target.entries,index,index+delta);
            }
            target.source="manual";
            Training.editManual(s,target);
        },source.day),s -> ui.sheet.dismiss());
        String warning=dirty||expanded?"未保存的参数将放弃。":"";
        if (delta==0) page.confirm("移除"+entry.name+"？",warning+
                (source.entries.size()==1?"当天计划会一并移除。":"其余动作保留。")+"历史和已开练场次不受影响。","移除",apply);
        else if (dirty||expanded) page.confirm("仅调整顺序？",warning,"调整顺序",apply);
        else apply.run();
    }

    private EditText input(String label,Field field,Integer initial,int sizeSp) {
        var c=ui.box.getContext();
        var input=new EditText(c);
        input.setSaveEnabled(false);
        input.setSelectAllOnFocus(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER |
                (field==WEIGHT?android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        if (field==WEIGHT) Units.bind(input,unit);
        input.setText(field==WEIGHT?unit.edit(initial):String.valueOf(initial));
        input.setHint("—");
        input.setContentDescription(label);
        input.setTextSize(sizeSp);
        input.setGravity(Gravity.CENTER);
        input.setTypeface(Typeface.DEFAULT_BOLD);
        input.setTextColor(c.getColor(R.color.ink));
        input.setBackground(ViewStyles.round(c,11,c.getColor(R.color.fog)));
        input.setMinHeight(page.dp(48));
        input.setPadding(page.dp(2),page.dp(5),page.dp(2),page.dp(5));
        input.setSingleLine();
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        return input;
    }

    private void counter(Field field,String label,Integer initial) {
        LinearLayout line=page.line(ui.box);
        line.setMinimumHeight(page.dp(52));
        var title=page.label(line,label,13,false);
        if (field==WEIGHT) {
            title.setText(page.getString(R.string.weight_switch,label));
            title.setTextColor(page.requireContext().getColor(R.color.v22_active));
            title.setMinHeight(page.dp(48));
            title.setGravity(Gravity.CENTER_VERTICAL);
            title.setOnClickListener(v -> switchWeight(title));
        }
        var minus=PlanSheet.chip(page,line,"−",R.color.v22_chip,0,() -> step(field,-1));
        EditText input=input(label,field,initial,22);
        line.addView(input,page.dp(72),-2);
        var plus=PlanSheet.chip(page,line,"＋",R.color.v22_chip,0,() -> step(field,1));
        for (var b:new MaterialButton[]{minus,plus}) {
            var lp=new LinearLayout.LayoutParams(page.dp(48),-2);
            lp.setMargins(page.dp(1),0,page.dp(1),0);
            b.setLayoutParams(lp);
            b.setPadding(0,0,0,0);
            b.setTextSize(20);
            b.setInsetTop(page.dp(2));
            b.setInsetBottom(page.dp(2));
        }
        minus.setContentDescription("减少"+label);
        plus.setContentDescription("增加"+label);
        if (field==WEIGHT) {
            LinearLayout options=page.line(ui.box);
            Runnable refresh=() -> {
                minus.setContentDescription("减少"+input.getContentDescription());
                plus.setContentDescription("增加"+input.getContentDescription());
                options.removeAllViews();
                options.setVisibility(View.GONE);
                minus.setEnabled(false);
                plus.setEnabled(false);
                Integer grams;
                try { grams=Editor.grams(input); }
                catch (IllegalArgumentException unfinished) { return; }
                Integer lower=grams==null?null:draft.step(grams,-1);
                Integer upper=draft.step(grams,1);
                minus.setEnabled(lower!=null);
                plus.setEnabled(upper!=null);
                if (grams==null || draft.acceptsWeight(grams) || lower==null && upper==null) return;
                options.setVisibility(View.VISIBLE);
                page.label(options,lower==null?"最轻为":upper==null?"最重为":"可选档位",13,false);
                for (Integer choice:new Integer[]{lower,upper}) if (choice!=null)
                    PlanSheet.chip(page,options,unit.preciseLabel(choice),R.color.v22_chip,0,
                            () -> input.setText(unit.edit(choice)));
            };
            TextChanges.after(input,ignored -> refresh.run());
            refresh.run();
        }
        if (field==null) size=input;
        else inputs.put(field,input);
        TextChanges.after(input, value -> {
            if (converting) return;
            dirty=true;
            if (summary==null) return;
            if (field!=null) changed.add(field);
            if (expanded && field!=null) {
                for (Cell cell:cells) if (cell.field==field) cell.input.setText(value.toString());
            }
            if (expanded && field==null) {
                try { read(); render(); }
                catch (IllegalArgumentException ignored) { hint.setText("请核对工作组数及各组输入"); }
            }
            if (!expanded) preview();
        });
    }

    private void switchWeight(TextView title) {
        var fields = new ArrayList<EditText>();
        fields.add(inputs.get(WEIGHT));
        for (Cell cell : cells) if (cell.field==WEIGHT) fields.add(cell.input);
        List<Integer> values = new ArrayList<>();
        for (var field : fields) {
            try { values.add(Editor.grams(field)); }
            catch (IllegalArgumentException invalid) { field.setError(invalid.getMessage()); return; }
        }
        MassUnit before=unit;
        unit=unit.other();
        converting=true;
        try {
            for (int i=0;i<fields.size();i++) {
                var field=fields.get(i);
                Units.bind(field,unit);
                field.setContentDescription(field.getContentDescription().toString().replace(before.toString(),unit.toString()));
                field.setText(unit.edit(values.get(i)));
            }
            title.setText(title.getText().toString().replace(before.toString(),unit.toString()));
            if (expanded) summary.setText(summary(draft.snapshot(),unit));
            else preview();
        } finally { converting=false; }
    }

    private void preview() {
        String names=changed.stream().map(k -> k==WEIGHT?"重量":k==COUNT?(entry.timed?"时长":"次数"):"休息")
                .collect(Collectors.joining("、"));

        try {
            int count=Editor.number(size,1,100);
            if (count!=PlanFill.groupCount(entry)) names="工作组数"+(names.isEmpty()?"":"、"+names);
            hint.setText(names.isEmpty()?"改动哪个参数，就统一填充哪一列。":page.getString(R.string.plan22_hint,names));
            draft.resize(count);
            Entry copy=draft.snapshot();
            int ordinary=0;
            for (SetRow r:copy.sets) if (PlanFill.ordinary(r)) {
                ordinary++;
                if (changed.contains(WEIGHT)) r.grams=Editor.grams(inputs.get(WEIGHT));
                if (changed.contains(REST)) r.restSeconds=Editor.number(inputs.get(REST),0,3600);
                if (changed.contains(COUNT)) r.count=Editor.number(inputs.get(COUNT),1,entry.timed?86400:10000);
            }
            summary.setText(summary(copy,unit));
            save.setText(page.getString(sameTargets(copy)?R.string.plan22_current:R.string.plan22_fill,ordinary));
        } catch (IllegalArgumentException error) { summary.setText(error.getMessage()); }
    }

    private void step(Field f,int direction) {
        EditText input=f==null?size:inputs.get(f);
        if (f==WEIGHT) {
            Integer next=draft.step(Editor.grams(input),direction);
            if (next==null) throw new IllegalArgumentException("没有可用的相邻档位");
            input.setText(unit.edit(next));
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
        ((LinearLayout.LayoutParams)strip.getLayoutParams()).topMargin=page.dp(5);
        DraftPlanControls.restPresets(inputs.get(REST), (label, click) -> {
            var b=PlanSheet.chip(page,options,label,R.color.fog,0,click);
            var lp=new LinearLayout.LayoutParams(-2,-2);
            lp.setMarginEnd(page.dp(5));
            b.setLayoutParams(lp);
            b.setTextSize(13);
            b.setPadding(page.dp(11),0,page.dp(11),0);
            return b;
        });
    }

    private void read() {
        int count=Editor.number(size,1,100);
        if (!expanded) draft.resize(count);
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
        if (expanded) {
            var current=draft.snapshot();
            for (Cell cell:cells) {
                SetRow row=State.require(current.sets,cell.id);
                String value=switch (cell.field) {
                    case WEIGHT -> unit.edit(row.grams);
                    case COUNT -> String.valueOf(row.count);
                    case REST -> String.valueOf(row.restSeconds);
                };
                if (Editor.value(cell.input).equals(value)) continue;
                try {
                    draft.edit(cell.id,cell.field,cell.field==WEIGHT?Editor.grams(cell.input):
                            Integer.valueOf(cell.field==REST?Editor.number(cell.input,0,3600):
                                    Editor.number(cell.input,1,entry.timed?86400:10000)));
                } catch (IllegalArgumentException error) {
                    cell.input.requestFocus();
                    cell.input.setError(error.getMessage());
                    throw new IllegalArgumentException(cell.input.getContentDescription()+" · "+error.getMessage());
                }
            }
            draft.resize(count);
            dirty=true;
        }
        changed.clear();
    }
    private boolean sameTargets(Entry candidate) {
        if (entry.sets.size()!=candidate.sets.size()) return false;
        for (int i=0;i<entry.sets.size();i++) {
            SetRow a=entry.sets.get(i),b=candidate.sets.get(i);
            if (!a.id.equals(b.id)||!Objects.equals(a.grams,b.grams)
                    ||!Objects.equals(a.count,b.count)||a.restSeconds!=b.restSeconds) return false;
        }
        return true;
    }

    private void render() {
        Entry current=draft.snapshot();
        int editable=(int)current.sets.stream().filter(PlanFill::ordinary).count();
        save.setText(page.getString(expanded?R.string.plan22_save:
                sameTargets(current)?R.string.plan22_current:R.string.plan22_fill,editable));
        summary.setVisibility(expanded?View.GONE:View.VISIBLE);
        summary.setText(summary(current,unit));
        rows.removeAllViews();
        cells.clear();
        toggle.setText(expanded?"收起明细":"逐组微调");
        if (!expanded) {
            hint.setText(dirty?"已保留本次调整，保存后生效。":"改动哪个参数，就统一填充哪一列。");
            return;
        }
        hint.setText("微调后可直接保存。再次改上方参数会统一该列。");
        var head=page.line(rows);
        page.label(head,"组",13,false).setLayoutParams(new LinearLayout.LayoutParams(page.dp(32),-2));
        for(String name:new String[]{"重量",entry.timed?"秒数":"次数","休息秒"})
            page.label(head,name,13,false).setGravity(Gravity.CENTER);
        int index=0;
        for (SetRow row:current.sets) {
            if (row.warmup) continue;
            if (row.dropId!=null) {
                page.label(rows,"递减段 · "+amount(entry,row.grams,row.count,unit)+" · 单独设置",14,false);
                continue;
            }
            var line=page.line(rows);
            line.setMinimumHeight(page.dp(52));
            page.label(line,String.valueOf(++index),14,true).setLayoutParams(new LinearLayout.LayoutParams(page.dp(32),-2));
            String number="第 "+index+" 组";
            if (entry.load!=Load.BODY) cell(line,row.id,number+load(entry.load)+" "+unit,WEIGHT,row.grams);
            else page.label(line,"自重",13,false).setGravity(Gravity.CENTER);
            cell(line,row.id,number+(entry.timed?"秒数":"次数"),COUNT,row.count);
            cell(line,row.id,number+"休息秒",REST,row.restSeconds);
        }
        page.button(rows,"按第 1 个普通组填充其余组",false,() -> {
            read();
            SetRow first=draft.snapshot().sets.stream().filter(PlanFill::ordinary).findFirst().orElseThrow();
            Map<String,Runnable> choices=new LinkedHashMap<>();
            if (entry.load!=Load.BODY) choices.put("只填重量",() -> applyFirst(WEIGHT,first.grams));
            choices.put(entry.timed?"只填时长":"只填次数",() -> applyFirst(COUNT,first.count));
            choices.put("只填休息",() -> applyFirst(REST,first.restSeconds));
            PlanSheet.options(page,"影响其余 "+(editable-1)+" 个普通组",choices);
        }).setEnabled(editable>1);
    }
    private void cell(LinearLayout line,String id,String label,Field field,Integer value) {
        EditText input=input(label,field,value,15);
        cells.add(new Cell(id,field,input));
        var lp=new LinearLayout.LayoutParams(0,-2,1);
        lp.setMargins(page.dp(2),0,page.dp(2),0);
        line.addView(input,lp);
    }
    private void applyFirst(Field f,Integer value) {
        draft.fill(f,value);
        inputs.get(f).setText(f==WEIGHT?unit.edit(value):String.valueOf(value));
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
                            +" · "+amount(e,row.actualGrams,row.actualCount,unit);
                    choices.put(key,() -> page.confirm("带入这组实绩？","将覆盖普通工作组的重量及目标输入，保留休息。","带入",() -> {
                        if(entry.load!=Load.BODY) inputs.get(WEIGHT).setText(unit.edit(row.actualGrams));
                        inputs.get(COUNT).setText(String.valueOf(row.actualCount));
                    }));
                }
            }
            if (!choices.isEmpty()) break;
        }
        if (choices.isEmpty()) page.toast("暂无可比工作组");
        else PlanSheet.options(page,"选择上次实绩",choices);
    }
    private void submit(PlanFill.Preview preview) {
        if (preview.rows==0 && !preview.warmupsChanged) { ui.sheet.dismiss(); return; }
        dates.check(java.time.Clock.systemDefaultZone(),preview.day());
        LastChange change=last(page);
        Runnable write=() -> {
            if (!ui.sheet.isShowing()) return;
            page.gym.write(seen,dates.guard(preview::apply,preview.day()),s -> {
                change.date=dates;
                change.preview=preview;
                if (page.page!=null) page.toast(entry==null?"已统一休息时间":"已保存 "+entry.name+" · "+PlanFill.groupCount(draft.snapshot())+" 组");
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
