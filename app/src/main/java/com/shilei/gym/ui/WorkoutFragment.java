package com.shilei.gym.ui;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.util.stream.Collectors;
import android.view.View;
import android.widget.LinearLayout;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.databinding.TrainingSetBinding;
import com.shilei.gym.training.*;
import com.shilei.gym.data.State;
import android.widget.EditText;
import android.widget.TextView;
import android.view.Gravity;
import android.text.InputType;
import androidx.navigation.fragment.NavHostFragment;
import java.util.*;
import static com.shilei.gym.training.Training.Time;

public final class WorkoutFragment extends TrainingPage {
    public static final class Inputs extends androidx.lifecycle.ViewModel {
        final Map<String, String[]> rows = new HashMap<>();
        final Map<String,String> comparisons = new HashMap<>();
        boolean table;
        boolean collapsed;
    }
    private Inputs inputs;
    private static String key(Session w, SetRow row) {
        return w.id + "/" + row.id + "/" + row.grams + "/" + row.count;
    }
    private static void watch(android.widget.EditText field, String[] values, int index) {
        field.setText(values[index]);
        field.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence c, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable value) { values[index] = value.toString(); }
        });
    }
    private boolean locate = true;

    private record CopySource(Session session,Entry entry,SetRow row) {}

    private static CopySource at(View view,int x,int y,Rect bounds) {
        if (!view.getGlobalVisibleRect(bounds) || !bounds.contains(x,y)) return null;
        if (view instanceof ViewGroup group) {
            for (int i=0;i<group.getChildCount();i++) {
                CopySource source=at(group.getChildAt(i),x,y,bounds);
                if (source!=null) return source;
            }
        }
        return view.getTag() instanceof CopySource source?source:null;
    }

    /** Intercept only intentional horizontal swipes. Typing and vertical scrolling stay native. */
    @Override public void onViewCreated(@NonNull View view,Bundle saved) {
        super.onViewCreated(view,saved);
        page.list.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            private final Rect bounds=new Rect();
            private float x,y;
            private CopySource candidate;

            @Override public boolean onInterceptTouchEvent(@NonNull RecyclerView list,@NonNull MotionEvent event) {
                switch(event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        x=event.getRawX();
                        y=event.getRawY();
                        candidate=at(list,(int)x,(int)y,bounds);
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        if (candidate==null) break;
                        float dx=Math.abs(event.getRawX()-x),dy=Math.abs(event.getRawY()-y);
                        if (dy>dp(24) || list.getScrollState()!=RecyclerView.SCROLL_STATE_IDLE) candidate=null;
                        else if (dx>=dp(64)) {
                            CopySource source=candidate;
                            candidate=null;
                            copy(source);
                            return true;
                        }
                    }
                    default -> candidate=null;
                }
                return false;
            }
        });
    }

    static SetRow copyTarget(SetRow source,boolean actual) {
        if (actual && source.status!=Status.DONE) throw new IllegalArgumentException("请先完成此组");
        return Training.target(actual?source.actualGrams:source.grams,actual?source.actualCount:source.count,
                source.restSeconds,source.warmup);
    }

    private void copy(CopySource source) {
        State seen=data;
        if (page==null || seen==null || seen.active()!=source.session()) {
            toast("训练记录已变化，请重新选择");
            return;
        }
        Entry e=source.entry();
        SetRow r=source.row();
        Editor ui=new Editor(this,e.name+" · 复制一组");
        label(ui.box,"新增待做"+(r.warmup?"热身组":"工作组")+"，沿用 "+r.restSeconds+" 秒休息。不会重复记入实绩。",15,false);
        for (boolean actual:new boolean[]{false,true}) {
            if (actual && r.status!=Status.DONE) continue;
            SetRow next=copyTarget(r,actual);
            String text=(actual?"实绩作为目标":"复制目标")+" · "+amount(e,next.grams,next.count);
            button(ui.box,text,actual || r.status!=Status.DONE,() -> {
                ui.sheet.dismiss();
                gym.write(seen,s -> Training.addSet(s,source.session().id,e.id,next),saved -> toast("已新增一组待做目标"));
            });
        }
        button(ui.box,"返回训练",false,ui.sheet::dismiss);
        ui.show();
    }

    private void copyAction(LinearLayout box,CopySource source) {
        var copy=button(box,"复制此组",false,() -> copy(source));
        copy.setContentDescription(source.entry().name+" · "+(source.row().warmup?"热身组":"工作组")+" · 复制此组");
        copy.setTag(source);
    }

    private boolean stacked() {
        var config=getResources().getConfiguration();
        return config.screenWidthDp<=360 || config.fontScale>1.2f;
    }
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (page == null || data == null) return;
            Session w = data.active();
            if (w == null || !w.id.equals(id)) return;
            int left = Training.remaining(w.rest, Time.now(requireContext()));
            page.clock.setText(Workout.checkClock(w.rest,Time.now(requireContext())) ? "核对休息" : left == 0 ? "休息结束" : String.format(Locale.ROOT,"%02d:%02d",left/60,left%60));
            page.minus.setEnabled(left > 0);
            page.plus.setEnabled(w.rest != null);
            page.skipRest.setEnabled(left > 0);
            long seconds=(System.currentTimeMillis()-w.startedAt)/1000;
            page.pageTitle.setText(seconds<0 ? "训练中" : String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60));
            page.clock.postDelayed(this,1000);
        }
    };
    @Override public void onResume() {
        super.onResume();
        page.clock.removeCallbacks(tick);
        tick.run();
    }
    @Override public void onPause() {
        page.clock.removeCallbacks(tick);
        super.onPause();
    }
    @Override public void onDestroyView() {
        page.clock.removeCallbacks(tick);
        super.onDestroyView();
    }

    @Override protected void render() {
        page.clock.removeCallbacks(tick);
        page.rest.setVisibility(View.GONE);
        Session current = data.sessions.stream().filter(w -> w.id.equals(id)).findFirst().orElse(null);
        inputs = new androidx.lifecycle.ViewModelProvider(this).get(Inputs.class);
        Set<String> pendingKeys = new HashSet<>();
        if (current != null && current.phase == Phase.ACTIVE) {
            for (Entry e : current.entries) for (SetRow row : e.sets)
                if (row.status == Status.PENDING) pendingKeys.add(key(current, row));
        }
        inputs.rows.keySet().retainAll(pendingKeys);
        if (current == null || current.phase == Phase.ABANDONED) {
            title("训练已结束",true);
            return;
        }
        boolean active = current.phase == Phase.ACTIVE;
        title(active ? "训练中" : "训练详情",true);
        int done = sum(current.entries,Status.DONE);
        int pending = sum(current.entries,Status.PENDING);
        if (active) {
            page.closePage.setContentDescription(getString(R.string.set_minimize));
            button(page.top,"最小化",false,this::back);
            button(page.top,inputs.table?"专注":"全表",false,() -> { inputs.table=!inputs.table; top(); });
            button(page.top,"结束",true,() -> end(current));
            page.closePage.setVisibility(View.GONE);
            if (stacked()) {
                page.pageTitle.setTextSize(16);
                for (int n=2;n<page.top.getChildCount();n++) page.top.getChildAt(n).setPadding(dp(4),0,dp(4),0);
            }
            page.rest.setVisibility(current.rest==null?View.GONE:View.VISIBLE);
            page.clock.setOnClickListener(v -> {
                if(Workout.checkClock(current.rest,Time.now(requireContext())))
                    confirm("系统时间已变化","剩余时间仅供参考。确认结束当前休息？","结束休息",() -> adjustRest(-3600));
            });
            page.minus.setOnClickListener(v -> adjustRest(-15));
            page.plus.setOnClickListener(v -> adjustRest(15));
            page.skipRest.setOnClickListener(v -> adjustRest(-3600));
            tick.run();
            Entry focused=current.entries.stream().filter(e -> e.id.equals(current.focusEntryId)).findFirst()
                    .orElseGet(() -> current.entries.stream().filter(e -> e.sets.stream().anyMatch(r -> r.status==Status.PENDING))
                            .findFirst().orElse(current.entries.get(current.entries.size()-1)));
            SetRow target=focused.sets.stream().filter(r -> r.id.equals(current.focusSetId) && r.status==Status.PENDING)
                    .findFirst().orElseGet(() -> focused.sets.stream().filter(r -> r.status==Status.PENDING)
                            .findFirst().orElse(null));
            page.actions.setOrientation(LinearLayout.VERTICAL);
            page.actions.setVisibility(View.VISIBLE);
            LinearLayout controls=line(page.actions);
            soft(controls,"撤销此项",() -> remove(current,focused));
            button(controls,"提前完成",false,() -> end(current));
            if (!inputs.table) {
                focusPage(current,focused,target);
                return;
            }
            if (current.lastSetId!=null) undoBanner(current);
        } else {
            button(page.top,"删除",false,() -> confirm("删除本场训练？",
                    "实绩会从历史与相关统计中移除。","删除",() ->
                        gym.write(data,s -> Training.deleteHistory(s,id),s -> { if (page != null) back(); })));
        }
        card(box -> {
            label(box,current.day + "    ·    " + done + " 组已完成",18,true);
            label(box,active ? pending + " 组待做    ·    调整只影响本场" :
                    "实际 " + Math.max(1, (current.endedAt-current.startedAt)/60000) + " 分钟    ·    计划版本 "
                            + current.snapshot.revision,14,false);
            if (active) label(box,"左右滑动组标题或点「复制此组」增加待做组。",14,false);
            if (!active) button(box,"查看开练时的计划",false,() -> original(current.snapshot));
        });
        List<Session> past = Training.history(data);
        int index = 1, next = -1;
        for (Entry e : current.entries) {
            List<Entry> sources=matches(past,current,e);
            List<SetRow> previous=selected(sources,e);
            card(box -> {
                label(box,e.name,19,true);
                label(box,e.equipment + "    ·    " + load(e.load),14,false);
                comparison(box,sources,e);
                if (active) {
                    var actions = line(box);
                    button(actions,"调整本场",false,() -> adjust(e));
                    button(actions,"＋ 增组",false,() -> addSet(e,false));
                    button(actions,"专注此项",false,() -> focus(current,e));
                    if (withdrawn(e)) button(box,"恢复撤下的组",false,() -> gym.write(data,s -> Workout.restore(s,id,e.id)));
                }
            });
            index++;
            int header = index - 1, work = 0;
            for (SetRow r : e.sets) {
                if (next < 0 && r.status == Status.PENDING) next = index - header <= 2 ? header : index;
                int ordinal = r.warmup ? 0 : ++work;
                SetRow last = ordinal > 0 && ordinal <= previous.size() ? previous.get(ordinal-1) : null;
                card(box -> {
                    set(box,e,r,ordinal,last,false,sources.size()>1 && previous.isEmpty());
                    if (active) {
                        CopySource source=new CopySource(current,e,r);
                        box.setTag(source);
                        copyAction(box,source);
                    }
                });
                index++;
            }
        }
        if (!active) return;
        if (locate && next > 1) {
            LinearLayoutManager layout = (LinearLayoutManager) page.list.getLayoutManager();
            if (layout != null) layout.scrollToPositionWithOffset(next,0);
        }
        locate = false;
    }

    /** Source rows from repeated exercises in one session must not be flattened into one list. */
    static List<Entry> matches(List<Session> past,Session current,Entry target) {
        String slot=target.slotId!=null?target.slotId:target.sourceId;
        for (Session w:past) {
            if (w.endedAt>current.startedAt || w.id.equals(current.id)) continue;
            List<Entry> found=new ArrayList<>(),same=new ArrayList<>();
            for(Entry e:w.entries) {
                if (!target.exerciseId.equals(e.exerciseId) || target.load!=e.load || target.timed!=e.timed) continue;
                if (e.sets.stream().noneMatch(r -> r.status==Status.DONE && !r.warmup)) continue;
                found.add(e);
                if (slot!=null && slot.equals(e.slotId!=null?e.slotId:e.sourceId)) same.add(e);
            }
            if(!found.isEmpty()) return same.isEmpty()?found:same;
        }
        return Collections.emptyList();
    }

    private static List<SetRow> completed(Entry source) {
        return source.sets.stream().filter(r -> r.status==Status.DONE && !r.warmup).collect(Collectors.toList());
    }

    static List<SetRow> previous(List<Session> past,Session current,Entry target) {
        List<Entry> sources=matches(past,current,target);
        return sources.size()==1?completed(sources.get(0)):Collections.emptyList();
    }

    private List<SetRow> selected(List<Entry> sources,Entry target) {
        if (sources.size()==1) return completed(sources.get(0));
        String chosen=inputs.comparisons.get(target.id);
        for (Entry e:sources) if (e.id.equals(chosen)) return completed(e);
        return Collections.emptyList();
    }

    private void comparison(LinearLayout box,List<Entry> sources,Entry target) {
        if (sources.size()<2) return;
        List<SetRow> rows=selected(sources,target);
        if (!rows.isEmpty()) {
            label(box,"上次  "+rows.stream().map(r -> amount(target,r.actualGrams,r.actualCount))
                    .collect(Collectors.joining(" / ")),14,false);
        }
        soft(box,rows.isEmpty()?"上次有多项记录 · 选择对比":"更换对比记录",() -> {
            Editor ui=new Editor(this,"选择上次实绩 · "+target.name);
            for (Entry e:sources) {
                String label="第 "+(sources.indexOf(e)+1)+" 项  ·  "+completed(e).stream()
                        .map(r -> amount(e,r.actualGrams,r.actualCount)).collect(Collectors.joining(" / "));
                button(ui.box,label,e.id.equals(inputs.comparisons.get(target.id)),() -> {
                    inputs.comparisons.put(target.id,e.id);
                    ui.sheet.dismiss();
                    redraw();
                });
            }
            ui.show();
        });
    }
    private void set(LinearLayout box, Entry e, SetRow r, int number, SetRow previous, boolean compact,boolean ambiguous) {
        String group = number == 0 ? "热身" : "第 " + number + " 组";
        TextView heading=label(box, (compact?"":e.name+"  ·  ")+group+(r.dropId!=null?"  递减组":e.supersetId!=null?"  超级组":""),16,true);
        if (data.active()!=null && id.equals(data.active().id)) heading.setTag(new CopySource(data.active(),e,r));
        if (r.note!=null && !r.note.isEmpty()) label(box,r.note,14,false);
        label(box,"目标  " + amount(e,r.grams,r.count) + "    ·    休 " + r.restSeconds + " 秒",14,false);
        if (r.status == Status.SKIPPED) {
            label(box,Boolean.TRUE.equals(r.withdrawn)?"已撤下":"已跳过",15,false);
        } else if (r.status == Status.DONE) {
            if (r.effortScale!=null) label(box,effort(r.effortScale,r.effortHalf),14,false);
            var line = line(box);
            label(line, "实绩  " + amount(e,r.actualGrams,r.actualCount),16,true)
                    .setTextColor(requireContext().getColor(R.color.accent_green));
            button(line,"纠错",false,() -> Editor.set(this,e,r,false,true, edit ->
                    gym.write(data,s -> Training.correct(s,id,r.id,edit.row().grams,edit.row().count))))
                    .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        } else {
            if (!r.warmup) label(box, ambiguous?"上次  请选择对比记录":previous == null ? "上次  暂无可比记录" :
                    "上次  " + amount(e,previous.actualGrams,previous.actualCount),14,false).setTextColor(requireContext().getColor(R.color.pink_text));
            TrainingSetBinding b = TrainingSetBinding.inflate(getLayoutInflater(),box,true);
            if (e.load == Load.BODY) b.weightField.setVisibility(View.GONE);
            b.weightField.setHint(R.string.set_grams);
            b.countField.setHint(e.timed ? R.string.set_seconds : R.string.set_reps);
            Session w=data.active();
            String[] values=values(w,r);
            if (compact) {
                b.weight.setTextSize(24);
                b.count.setTextSize(24);
                b.weight.setTypeface(android.graphics.Typeface.MONOSPACE);
                b.count.setTypeface(android.graphics.Typeface.MONOSPACE);
                b.confirmSet.setVisibility(View.GONE);
            }
            if (stacked()) {
                b.getRoot().setOrientation(LinearLayout.VERTICAL);
                b.weightField.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
                b.countField.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
                b.confirmSet.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
            }
            watch(b.weight, values, 0);
            watch(b.count, values, 1);
            View.OnFocusChangeListener focus = (view, hasFocus) -> {
                if (hasFocus) view.postDelayed(() -> view.requestRectangleOnScreen(
                        new Rect(0,0,view.getWidth(),view.getHeight()),false),300);
            };
            b.weight.setOnFocusChangeListener(focus);
            b.count.setOnFocusChangeListener(focus);
            b.confirmSet.setOnClickListener(v -> {
                try { complete(w,e,r); } catch (IllegalArgumentException invalid) { toast(invalid.getMessage()); }
            });
            if (compact) {
                var steppers=line(box);
                if (e.load!=Load.BODY) {
                    button(steppers,"− kg",false,() -> step(w,e,b.weight,-1));
                    button(steppers,"＋ kg",false,() -> step(w,e,b.weight,1));
                }
                button(steppers,e.timed?"− 5秒":"− 1次",false,() -> b.count.setText(String.valueOf(
                        Math.max(1,Editor.number(b.count,1,86400)-(e.timed?5:1)))));
                button(steppers,e.timed?"＋ 5秒":"＋ 1次",false,() -> b.count.setText(String.valueOf(
                        Math.min(e.timed?86400:10000,Editor.number(b.count,1,86400)+(e.timed?5:1)))));
                if ("杠铃".equals(e.equipment)) EquipmentUi.plates(this,box,b.weight);
            }
            var extras=line(box);
            if (previous!=null) button(extras,"带入上次",false,() -> {
                Runnable fill=() -> {
                    b.weight.setText(kg(previous.actualGrams));
                    b.count.setText(String.valueOf(previous.actualCount));
                };
                if (!values[0].equals(kg(r.grams)) || !values[1].equals(String.valueOf(r.count)))
                    confirm("替换已填实绩？","只更新输入框，确认完成后才记录。","带入",fill);
                else fill.run();
            });
            if (!r.warmup) button(extras,values[2]==null?"RIR / RPE":effort(values[2],Integer.parseInt(values[3])),
                    false,() -> selectEffort(values));
            button(extras,"组备注",false,() -> note(r.id,r.note));
            var actions = line(box);
            button(actions,"改目标",false,() -> Editor.set(this,e,r,false,false, edit ->
                    gym.write(data,s -> Training.editSet(s,id,r.id,edit.row(),edit.recalculate()))));
            button(actions,"调整本场",false,() -> adjust(e));
            if (e.sets.size()>1) soft(box,"移除此组",() -> {
                State seen = data;
                confirm("移除待做组？",e.name+" · "+group+"。原计划和已完成实绩会保留。","移除",
                        () -> gym.write(seen,s -> Workout.removePending(s,id,e.id,r.id)));
            });
            button(actions,"跳过此组",false,() -> {
                locate = true;
                gym.write(data, s -> Training.skip(s,id,r.id));
            });
        }
    }
    private void adjust(Entry e) {
        Map<String,Runnable> actions = new LinkedHashMap<>();
        int moving = (int)e.sets.stream().filter(r -> !r.warmup && r.status == Status.PENDING).count();
        if (moving > 0) actions.put("替换剩余工作组",() -> Editor.picker(this,"选择替代动作",x -> {
            Editor ui = new Editor(this,"换为" + x.name);
            demonstration(ui.box,x.id,false);
            label(ui.box,x.instructions,15,false);
            int kept = (int)e.sets.stream().filter(r -> r.status == Status.DONE).count();
            label(ui.box,"保留 " + kept + " 组实绩，转移 " + moving + " 个待做工作组。旧热身待做组将跳过，新负荷留空。",15,true);
            var count = ui.count(x.timed ? "重新确认秒数" : "重新确认次数",x.timed ? 30 : 10);
            ui.save("确认替换",() -> {
                int n = Editor.number(count,1,x.timed ? 86400 : 10000);
                locate = true;
                gym.write(data,s -> Training.swap(s,id,e.id,x.id,n));
            });
        },null,e));
        if (moving > 0) actions.put("查看备选与教练解释", () ->
                com.shilei.gym.assistant.Insights.alternatives(this, data, e));
        actions.put("增加热身组",() -> addSet(e,true));
        actions.put("增加工作组",() -> addSet(e,false));
        Session w=data.active();
        int i=w.entries.indexOf(e);
        if (i>0) actions.put("上移",() -> gym.write(data,s -> Workout.move(s,id,e.id,i-1)));
        if (i+1<w.entries.size()) actions.put("下移",() -> gym.write(data,s -> Workout.move(s,id,e.id,i+1)));
        actions.put("增加动作",() -> Editor.picker(this,"本场添加",x ->
                Editor.configure(this,x,"加入本场",entry -> gym.write(data,s -> Workout.addEntry(s,id,entry))),null));
        actions.put("本场备注",() -> note(null,w.note));
        actions.put("撤销此项",() -> remove(w,e));
        menu(e.name,actions);
    }
    private void addSet(Entry e, boolean warmup) {
        SetRow last = e.sets.get(e.sets.size()-1);
        SetRow value = Training.target(warmup ? null : last.grams,last.count,last.restSeconds,warmup);
        Editor.set(this,e,value,true,false, edit ->
                gym.write(data,s -> Training.addSet(s,id,e.id,edit.row())));
    }
    private void adjustRest(int delta) {
        Time now = Time.now(requireContext());
        gym.write(data,s -> Training.adjustRest(s,id,delta,now));
    }
    private void end(Session current) {
        int done=sum(current.entries,Status.DONE);
        boolean valid=current.entries.stream().anyMatch(e -> e.sets.stream().anyMatch(r -> !r.warmup && r.status==Status.DONE));
        StringBuilder message=new StringBuilder("已完成 "+done+" 组，未完成 "+(sum(current.entries,null)-done)+" 组。\n");
        for (Entry e:current.entries) {
            int finished=(int)e.sets.stream().filter(r -> r.status==Status.DONE).count();
            message.append("\n").append(e.name).append("   ").append(finished).append(" / ").append(e.sets.size());
        }
        message.append(valid?"\n\n剩余组标为跳过，只保留已完成实绩。":"\n\n至少完成一组正式组才能保存到历史。");
        State seen=data;
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("结束本场训练？").setMessage(message)
                .setNegativeButton("返回训练",null)
                .setNeutralButton("放弃本场",(d,i) -> confirm("确认放弃本场？",
                        "本场记录不会计入历史与统计。","放弃",() -> finish(seen,false)));
        if (valid) dialog.setPositiveButton("完成并保存",(d,i) -> finish(seen,true));
        track(dialog.create()).show();
    }
    private void finish(State seen,boolean complete) {
        Time now = Time.now(requireContext());
        gym.write(seen,s -> {
            if (complete) Training.finish(s,id,true,now);
            else Training.abandon(s,id,now);
        }, s -> {
            if (page == null || !isResumed()) return;
            if (complete) {
                android.os.Bundle args=new android.os.Bundle();
                args.putString("id",id);
                NavHostFragment.findNavController(this).navigate(R.id.report,args,new androidx.navigation.NavOptions.Builder()
                        .setPopUpTo(R.id.workout,true).build());
            } else back();
        });
    }
    private String[] values(Session session,SetRow row) {
        return inputs.rows.computeIfAbsent(key(session,row),ignore ->
                new String[]{kg(row.grams),String.valueOf(row.count),null,null});
    }
    private void complete(Session session,Entry e,SetRow row) {
        if (data.active()!=session) { toast("请先核对当前组"); return; }
        String[] values=values(session,row);
        Integer grams=values[0].isEmpty()?null:Editor.parseWeight(values[0]);
        int count;
        try { count=Integer.parseInt(values[1]); }
        catch (NumberFormatException invalid) { toast("请输入有效次数或秒数"); return; }
        new WindowInsetsControllerCompat(requireActivity().getWindow(),page.getRoot()).hide(WindowInsetsCompat.Type.ime());
        Time now=Time.now(requireContext());
        String scale=values[2];
        Integer effort=scale==null?null:Integer.valueOf(values[3]);
        locate=true;
        gym.write(data,s -> Training.complete(s,id,row.id,grams,count,now,scale,effort));
    }
    private void step(Session w,Entry e,EditText field,int direction) {
        Integer grams=Equipment.step(w.frozenProfile==null?Training.profile(data):w.frozenProfile,
                e.equipment,Editor.grams(field),direction);
        if (grams==null) toast("没有可用档位，可手动输入");
        else field.setText(kg(grams));
    }

    static String effort(String scale,int half) {
        return scale+" "+(scale.equals("RIR") && half==11?"5 以上":half%2==0?String.valueOf(half/2):(half/2)+".5");
    }
    private void selectEffort(String[] values) {
        Map<String,Runnable> choices=new LinkedHashMap<>();
        choices.put("略过",() -> { values[2]=values[3]=null; redraw(); });
        for (String scale:new String[]{"RIR","RPE"}) for (int n=scale.equals("RIR")?0:2;n<=(scale.equals("RIR")?11:20);n++) {
            if ("RIR".equals(scale) && n%2!=0 && n!=11) continue;
            int half=n;
            choices.put(effort(scale,half),() -> { values[2]=scale; values[3]=String.valueOf(half); redraw(); });
        }
        menu("RIR 剩余次数 · RPE 用力程度",choices);
    }
    private void note(String set,String old) {
        Editor editor=new Editor(this,set==null?"本场备注":"组备注");
        EditText field=editor.field("仅自己可见",old,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        editor.save("保存",() -> {
            String text=Editor.value(field);
            gym.write(data,s -> Workout.note(s,id,set,text));
        });
    }
    private void focusPage(Session w,Entry e,SetRow target) {
        int pos=w.entries.indexOf(e);
        int done=sum(w.entries,Status.DONE);
        var sources=matches(Training.history(data),w,e);
        var last=selected(sources,e);
        card(box -> {
            var top=line(box);
            label(top,e.name,21,true);
            label(top,done+" / "+sum(w.entries,null)+" 组",15,false)
                    .setGravity(Gravity.END);
            var nav=line(box);
            button(nav,"上一项",false,() -> focus(w,w.entries.get(pos-1))).setEnabled(pos>0);
            button(nav,"动作总览",false,() -> overview(w));
            button(nav,"下一项",false,() -> focus(w,w.entries.get(pos+1))).setEnabled(pos+1<w.entries.size());
            if (!inputs.collapsed) demonstration(box,e.exerciseId,false);
            var info=line(box);
            label(info,e.equipment+" · "+load(e.load),14,false);
            button(info,inputs.collapsed?"展开示范":"收起示范",false,() -> { inputs.collapsed=!inputs.collapsed; redraw(); });
            if (!inputs.collapsed) Training.exercises(data).stream().filter(x -> x.id.equals(e.exerciseId)).findFirst()
                    .ifPresent(x -> label(box,x.instructions,14,false));
            comparison(box,sources,e);
            if (target!=null) {
                int number=0;
                for (SetRow row:e.sets) {
                    if (!row.warmup) number++;
                    if (row==target) break;
                }
                set(box,e,target,target.warmup?0:number,!target.warmup && number<=last.size()?last.get(number-1):null,true,sources.size()>1 && last.isEmpty());
            } else {
                label(box,withdrawn(e)?"剩余组已撤下":"这项没有待做组",16,true);
                if (withdrawn(e)) button(box,"恢复撤下的组",false,() -> restore(e));
                button(box,"调整本场",false,() -> adjust(e));
            }
            var actions=line(box);
            button(actions,"＋ 增组",false,() -> addSet(e,false));
            button(actions,"本场备注",false,() -> note(null,w.note));
            if (target!=null) copyAction(box,new CopySource(w,e,target));
            if (w.note!=null) label(box,w.note,14,false);
            for (SetRow row:e.sets) if (row.status==Status.DONE) {
                var source=new CopySource(w,e,row);
                var line=line(box);
                line.setTag(source);
                label(line,(row.warmup?"热身":"已完成")+"  ·  "+amount(e,row.actualGrams,row.actualCount),14,false);
                copyAction(line,source);
            }
        });
        if (w.lastSetId!=null) undoBanner(w);
        if (target!=null) {
            var save=button(page.actions,"完成",true,() -> complete(w,e,target));
            save.setTextSize(18);
            save.setContentDescription(e.name+" · 完成"+(target.warmup?"热身组":"当前组"));
        } else if (sum(w.entries,Status.PENDING)>0) {
            button(page.actions,"前往待做动作",true,() -> w.entries.stream()
                    .filter(item -> item.sets.stream().anyMatch(r -> r.status==Status.PENDING))
                    .findFirst().ifPresent(item -> focus(w,item)));
        } else button(page.actions,"结束并查看报告",true,() -> end(w));
        if (locate) page.list.scrollToPosition(0);
        locate=false;
    }
    private void focus(Session w,Entry next) {
        if (w!=data.active()) { toast("本场已变化，请重新选择"); return; }
        inputs.table=false;
        locate=true;
        gym.write(data,s -> Workout.focus(s,id,next.id));
    }
    private static boolean withdrawn(Entry e) {
        return e.sets.stream().anyMatch(r -> Boolean.TRUE.equals(r.withdrawn));
    }
    private void overview(Session w) {
        Editor ui=new Editor(this,"动作总览");
        for (Entry e:w.entries) {
            var item=line(ui.box);
            long done=e.sets.stream().filter(r -> r.status==Status.DONE).count();
            button(item,e.name+"  "+done+"/"+e.sets.size(),e.id.equals(w.focusEntryId),() -> {
                ui.sheet.dismiss(); focus(w,e);
            });
            if (withdrawn(e)) button(item,"恢复",false,() -> { ui.sheet.dismiss(); restore(e); });
        }
        button(ui.box,"查看全表",false,() -> { ui.sheet.dismiss(); inputs.table=true; top(); });
        ui.show();
    }
    private void restore(Entry e) {
        gym.write(data,s -> Workout.restore(s,id,e.id));
    }
    private void undoBanner(Session w) {
        if (!Objects.equals(w.undoRevision,w.revision)) return;
        for (Entry e:w.entries) for (SetRow r:e.sets) if (r.id.equals(w.lastSetId) && r.status==Status.DONE) {
            var controls=(LinearLayout)page.actions.getChildAt(0);
            soft(controls,"撤销 "+e.name,() -> remove(w,e));
            return;
        }
    }
    private void remove(Session w,Entry e) {
        State seen=data;
        long done=e.sets.stream().filter(r -> r.status==Status.DONE).count();
        long left=e.sets.stream().filter(r -> r.status==Status.PENDING).count();
        Editor ui=new Editor(this,"撤销此项 · "+e.name);
        label(ui.box,"已完成 "+done+" 组，待做 "+left+" 组。撤下后已有实绩保留，可在动作总览恢复。",16,false);
        if (left>0) soft(ui.box,"撤下此项剩余组",() -> {
            ui.sheet.dismiss();
            locate=true;
            gym.write(seen,s -> Workout.withdraw(s,id,e.id));
        });
        for (SetRow r:e.sets) if (r.id.equals(w.lastSetId) && Objects.equals(w.undoRevision,w.revision)) {
            button(ui.box,"撤销上一组",true,() -> {
                ui.sheet.dismiss();
                locate=true;
                gym.write(seen,s -> Workout.undo(s,id,e.id,r.id,w.revision),s -> {
                    if(page==null || s.active()==null) return;
                    inputs.rows.put(key(w,r),new String[]{kg(r.actualGrams),String.valueOf(r.actualCount),r.effortScale,
                            r.effortHalf==null?null:r.effortHalf.toString()});
                    redraw();
                });
            });
        }
        if (done>0) label(ui.box,"更早的实绩可在全表中纠错。",14,false);
        button(ui.box,"返回训练",false,ui.sheet::dismiss);
        ui.show();
    }
    private void original(Plan p) {
        Editor ui = new Editor(this, p.day + " · 原计划");
        for (Entry e : p.entries) {
            label(ui.box,e.name,17,true);
            for (SetRow r : e.sets) label(ui.box,(r.warmup ? "热身  " : "工作  ")
                    + amount(e,r.grams,r.count) + "    休 " + r.restSeconds + " 秒",14,false);
        }
        ui.show();
    }
}
