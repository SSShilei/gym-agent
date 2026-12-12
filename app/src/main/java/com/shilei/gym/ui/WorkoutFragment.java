package com.shilei.gym.ui;

import android.graphics.Rect;
import android.view.View;
import android.widget.LinearLayout;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.databinding.TrainingSetBinding;
import com.shilei.gym.training.Training;
import java.util.*;
import static com.shilei.gym.training.Training.Time;

public final class WorkoutFragment extends TrainingPage {
    public static final class Inputs extends androidx.lifecycle.ViewModel {
        final Map<String, String[]> rows = new HashMap<>();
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
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (page == null || data == null) return;
            Session w = data.active();
            if (w == null || !w.id.equals(id)) return;
            int left = Training.remaining(w.rest, Time.now(requireContext()));
            page.clock.setText(left == 0 ? "休息结束" : String.format(Locale.ROOT,"%02d:%02d",left/60,left%60));
            page.minus.setEnabled(left > 0);
            page.plus.setEnabled(w.rest != null);
            page.skipRest.setEnabled(left > 0);
            if (left > 0) page.clock.postDelayed(this,500);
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
            button(page.top,"结束",true,() -> end(done,pending));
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
            if (!active) button(box,"查看开练时的计划",false,() -> original(current.snapshot));
        });
        List<Session> past = Training.history(data);
        int index = 1, next = -1;
        for (Entry e : current.entries) {
            List<SetRow> previous = previous(past,current,e);
            card(box -> {
                label(box,e.name,19,true);
                label(box,e.equipment + "    ·    " + load(e.load),14,false);
                if (active) {
                    var actions = line(box);
                    button(actions,"调整本场",false,() -> adjust(e));
                    button(actions,"＋ 增组",false,() -> addSet(e,false));
                }
            });
            index++;
            int header = index - 1, work = 0;
            for (SetRow r : e.sets) {
                if (next < 0 && r.status == Status.PENDING) next = index - header <= 2 ? header : index;
                int ordinal = r.warmup ? 0 : ++work;
                SetRow last = ordinal > 0 && ordinal <= previous.size() ? previous.get(ordinal-1) : null;
                card(box -> set(box,e,r,ordinal,last));
                index++;
            }
        }
        if (!active) return;
        page.rest.setVisibility(View.VISIBLE);
        page.minus.setOnClickListener(v -> adjustRest(-15));
        page.plus.setOnClickListener(v -> adjustRest(15));
        page.skipRest.setOnClickListener(v -> adjustRest(-3600));
        tick.run();
        if (locate && next > 1) {
            LinearLayoutManager layout = (LinearLayoutManager) page.list.getLayoutManager();
            if (layout != null) layout.scrollToPositionWithOffset(next,0);
        }
        locate = false;
    }

    static List<SetRow> previous(List<Session> past, Session current, Entry target) {
        for (Session w : past) {
            if (w.endedAt > current.startedAt || w.id.equals(current.id)) continue;
            List<SetRow> found = new ArrayList<>();
            for (Entry e : w.entries) {
                if (!target.exerciseId.equals(e.exerciseId) || target.load != e.load || target.timed != e.timed) continue;
                for (SetRow r : e.sets) if (r.status == Status.DONE && !r.warmup) found.add(r);
            }
            if (!found.isEmpty()) return found;
        }
        return Collections.emptyList();
    }
    private void set(LinearLayout box, Entry e, SetRow r, int number, SetRow previous) {
        String group = number == 0 ? "热身" : "第 " + number + " 组";
        label(box, e.name + "    ·    " + group,16,true);
        label(box,"目标  " + amount(e,r.grams,r.count) + "    ·    休 " + r.restSeconds + " 秒",14,false);
        if (r.status == Status.SKIPPED) {
            label(box,"已跳过",15,false);
        } else if (r.status == Status.DONE) {
            var line = line(box);
            label(line, "实绩  " + amount(e,r.actualGrams,r.actualCount),16,true)
                    .setTextColor(requireContext().getColor(R.color.accent_green));
            button(line,"纠错",false,() -> Editor.set(this,e,r,false,true, edit ->
                    gym.write(data,s -> Training.correct(s,id,r.id,edit.row().grams,edit.row().count))))
                    .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        } else {
            if (!r.warmup) label(box, previous == null ? "上次  暂无可比记录" :
                    "上次  " + amount(e,previous.actualGrams,previous.actualCount),14,false);
            TrainingSetBinding b = TrainingSetBinding.inflate(getLayoutInflater(),box,true);
            if (e.load == Load.BODY) b.weightField.setVisibility(View.GONE);
            b.weightField.setHint(R.string.set_grams);
            b.countField.setHint(e.timed ? R.string.set_seconds : R.string.set_reps);
            String[] values = inputs.rows.computeIfAbsent(key(data.active(), r),
                    unused -> new String[]{kg(r.grams), String.valueOf(r.count)});
            watch(b.weight, values, 0);
            watch(b.count, values, 1);
            View.OnFocusChangeListener focus = (view, hasFocus) -> {
                if (hasFocus) view.postDelayed(() -> view.requestRectangleOnScreen(
                        new Rect(0,0,view.getWidth(),view.getHeight()),false),300);
            };
            b.weight.setOnFocusChangeListener(focus);
            b.count.setOnFocusChangeListener(focus);
            b.confirmSet.setOnClickListener(v -> {
                try {
                    Integer g = Editor.grams(b.weight);
                    int count = Editor.number(b.count,1,e.timed ? 86400 : 10000);
                    new WindowInsetsControllerCompat(requireActivity().getWindow(), v)
                            .hide(WindowInsetsCompat.Type.ime());
                    Time time = Time.now(requireContext());
                    locate = true;
                    gym.write(data,s -> Training.complete(s,id,r.id,g,count,time));
                } catch (IllegalArgumentException invalid) { toast(invalid.getMessage()); }
            });
            var actions = line(box);
            button(actions,"改目标",false,() -> Editor.set(this,e,r,false,false, edit ->
                    gym.write(data,s -> Training.editSet(s,id,r.id,edit.row(),edit.recalculate()))));
            button(actions,"调整本场",false,() -> adjust(e));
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
            ExerciseDiagram.addTo(ui.box, x.id);
            label(ui.box,x.instructions,15,false);
            int kept = (int)e.sets.stream().filter(r -> r.status == Status.DONE).count();
            label(ui.box,"保留 " + kept + " 组实绩，转移 " + moving + " 个待做工作组。旧热身待做组将跳过，新负荷留空。",15,true);
            var count = ui.count(x.timed ? "重新确认秒数" : "重新确认次数",x.timed ? 30 : 10);
            ui.save("确认替换",() -> {
                int n = Editor.number(count,1,x.timed ? 86400 : 10000);
                locate = true;
                gym.write(data,s -> Training.swap(s,id,e.id,x.id,n));
            });
        },null));
        actions.put("增加热身组",() -> addSet(e,true));
        actions.put("增加工作组",() -> addSet(e,false));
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
    private void end(int done, int pending) {
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("结束本场训练？")
                .setMessage(done == 0 ? "至少完成一组才能保存到历史。" :
                        "已完成 " + done + " 组。" + (pending > 0 ? "其余 " + pending + " 组将标为跳过。" : ""))
                .setNegativeButton("继续训练",null)
                .setNeutralButton("放弃本场",(d,i) -> confirm("确认放弃本场？",
                        "本场记录不会计入历史与统计。","放弃",() -> finish(false)));
        if (done > 0) dialog.setPositiveButton("完成并保存",(d,i) -> finish(true));
        track(dialog.create()).show();
    }
    private void finish(boolean complete) {
        Time now = Time.now(requireContext());
        gym.write(data,s -> {
            if (complete) Training.finish(s,id,true,now);
            else Training.abandon(s,id,now);
        }, s -> { if (page != null && isResumed()) back(); });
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
