package com.shilei.gym.ui;

import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import androidx.annotation.NonNull;
import androidx.lifecycle.*;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.shilei.gym.Hub;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.LocalChanges;
import com.shilei.gym.training.LocalChanges.*;
import com.shilei.gym.training.Planning;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Local target adjustments are independent of model text, permissions and weekly drafts. */
public final class DecisionSheet extends LocalSheet {
    private String day, commitId;
    private boolean duration, pending;
    private int minutes;
    private final Set<String> selected = new HashSet<>();
    private Projection model;
    private record Result(Preview preview, String error) {}

    public static final class Projection extends ViewModel {
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final MutableLiveData<Result> result = new MutableLiveData<>();
        private volatile int sequence;
        void preview(State state, String day, int minutes) {
            int ticket = ++sequence;
            result.setValue(null);
            worker.execute(() -> {
                Result next;
                try { next = new Result(LocalChanges.preview(state, day, minutes, Clock.systemDefaultZone()),updated -> {
                    if (!isAdded() || updated.local(LocalChanges.KIND,id)==null) return;
                    Bundle result = new Bundle();
                    result.putString("day",preview.day());
                    result.putString("commitId",id);
                    getParentFragmentManager().setFragmentResult("coach22.decision",result);
                }); }
                catch (IllegalArgumentException | IllegalStateException problem) { next = new Result(null, problem.getMessage()); }
                if (ticket == sequence) result.postValue(next);
            });
        }
        @Override protected void onCleared() { sequence++; worker.shutdownNow(); }
    }

    @Override public void onViewCreated(@NonNull View view, Bundle saved) {
        duration = "duration".equals(requireArguments().getString("kind"));
        day = (saved == null ? requireArguments() : saved).getString("day");
        if ("receipt".equals(requireArguments().getString("kind"))) commitId = requireArguments().getString("workoutId");
        if (saved != null) {
            minutes = saved.getInt("minutes");
            commitId = saved.getString("commit");
            selected.addAll(Objects.requireNonNull(saved.getStringArrayList("selection")));
        }
        model = new ViewModelProvider(this).get(Projection.class);
        gym.state().observe(getViewLifecycleOwner(), this::bind);
        model.result.observe(getViewLifecycleOwner(), result -> {
            if (result == null || seen == null || !valid(seen) || pending) return;
            if (result.preview == null) message(result.error);
            else if (result.preview.day().equals(day) && result.preview.minutes() == LocalChanges.limit(seen,day,minutes))
                choices(result.preview);
        });
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("day",day);
        out.putString("commit",commitId);
        out.putInt("minutes",minutes);
        out.putStringArrayList("selection",new ArrayList<>(selected));
    }

    private void bind(State state) {
        seen = state;
        if (!state.dataset.equals(requireArguments().getString("dataset"))) { dismissAllowingStateLoss(); return; }
        Local decision = commitId == null ? null : state.local(LocalChanges.KIND,commitId);
        pending = false;
        if (decision != null) { receipt(decision); return; }
        if ("receipt".equals(requireArguments().getString("kind"))) { message("回执已失效"); return; }
        if (!valid(state)) { message("相关记录已变更，请重新打开核对。"); return; }
        String today = LocalDate.now().toString();
        if (duration && day == null) day = today;
        if (day == null) {
            clear("选择要调整的计划");
            label("本地建议 · 只调整选择的一天，不改变模板和历史",false);
            state.plans.stream().filter(p -> p.day.compareTo(today)>=0 && !Planning.locked(state,p.day))
                    .sorted(Comparator.comparing(p -> p.day)).forEach(p ->
                    button(p.day+" · "+(p.title==null ? p.entries.size()+" 个动作" : p.title),
                            () -> { day=p.day; load(); }));
            history();
            action("去计划页", this::plan);
        } else if (duration && minutes == 0) durationPicker();
        else load();
    }

    private void load() {
        clear("正在核对本地计划");
        model.preview(seen,day,minutes);
    }
    private void plan() {
        Hub.plan(this, day == null ? LocalDate.now().toString() : day);
        dismiss();
    }
    private void message(String reason) {
        clear("调整训练");
        label(reason,false);
        history();
        action("去计划页",this::plan);
    }
    private void history() {
        List<Local> items = new ArrayList<>();
        for (Local item : seen.local) if (LocalChanges.KIND.equals(item.kind)
                && (day == null || day.equals(item.day))) items.add(item);
        if (!items.isEmpty()) label("已处理 · 仅供回看",true);
        for (int i=items.size()-1; i>=0; i--) {
            Local item = items.get(i);
            button(item.day+" · 查看当时决定", () -> {
                commitId = item.id;
                day = item.day;
                receipt(item);
            });
        }
    }
    private void receipt(Local marker) {
        Receipt value = LocalChanges.receipt(seen,marker);
        clear("本地调整回执");
        if (value == null) label("相关记录已变更，不再展示原依据。",true);
        else {
            label(value.day()+" · "+(value.declined() ? "已拒绝" : "✓ 已应用"), true);
            label("处理时间  "+Instant.ofEpochMilli(value.time()).atZone(ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),false);
            for (String line : value.decisions()) label(line,false);
        }
        action("查看当前计划",this::plan);
    }
    private void durationPicker() {
        clear("今天能练多久？");
        if (!LocalDate.now().toString().equals(day) || Planning.locked(seen,day) || seen.plan(day)==null) {
            message("仅可调整今天已安排、尚未开练的计划。");
            return;
        }
        label("本机预览 · 保留热身、动作顺序、超级组和递减组。已有时长限制取较短值。",false);
        for (int preset : new int[]{15,25,30,45}) button(preset+" 分钟", () -> {
            minutes = preset;
            load();
        });
        EditText custom = new EditText(requireContext());
        custom.setHint("自填分钟数（1–300）");
        custom.setMinHeight(dp(52));
        custom.setInputType(InputType.TYPE_CLASS_NUMBER);
        panel.content.addView(custom);
        action("预览时长调整", () -> {
            try { minutes = Integer.parseInt(custom.getText().toString().trim()); }
            catch (NumberFormatException error) { minutes = 0; }
            if (minutes < 1 || minutes > 300) {
                minutes = 0;
                custom.setError("请输入 1 至 300 分钟");
            } else load();
        });
    }

    private void choices(Preview preview) {
        clear(duration ? "核对今天的调整" : "核对下次目标");
        label(day+" · 本地建议 · 计划第 "+preview.revision()+" 版",false);
        if (duration) {
            label("上限 "+preview.minutes()+" 分钟 · 预计 "+(preview.before()+59)/60+
                    " → "+(preview.after()+59)/60+" 分钟",true);
            button("修改时长", () -> { minutes=0; selected.clear(); durationPicker(); });
        } else button("近 4 周 · 查看本机统计", () -> LocalPanels.evidence(this,null));
        if (preview.changes().isEmpty()) {
            label(duration ? "当前计划已经符合时长要求。" : "暂无可以自动应用的目标。",true);
            for (String reason : preview.unchanged()) label(reason,false);
            history();
            action("去计划页",this::plan);
            return;
        }
        for (Change change : preview.changes()) {
            if (duration) {
                selected.add(change.entryId());
                label(change.title(),true);
            } else {
                MaterialCheckBox check = new MaterialCheckBox(requireContext());
                check.setText(change.title());
                check.setMinHeight(dp(48));
                check.setChecked(selected.contains(change.entryId()));
                check.setOnCheckedChangeListener((v,on) -> {
                    if (on) selected.add(change.entryId()); else selected.remove(change.entryId());
                    refresh(preview);
                });
                panel.content.addView(check);
            }
            label(change.detail(),true);
            label(change.reason(),false);
            if (change.sessionId() != null)
                button("查看该场依据", () -> LocalPanels.evidence(this,change.sessionId()));
        }
        for (String reason : preview.unchanged()) label(reason,false);
        button("暂不采用", () -> submit(preview,true));
        history();
        refresh(preview);
    }

    private void refresh(Preview preview) {
        action(duration ? "确认调整今天" : "应用已选 "+selected.size()+" / "+preview.changes().size()+" 项",
                () -> submit(preview,false));
        panel.apply.setEnabled(!pending && !selected.isEmpty());
    }
    private void submit(Preview preview, boolean decline) {
        if (pending || !valid(seen) || (!decline && selected.isEmpty())) return;
        Set<String> choice = decline ? Collections.emptySet() : new HashSet<>(selected);
        pending = true;
        String id = commitId = Models.id();
        clear("正在保存决定");
        gym.confirm(seen, LocalChanges.KIND,id,
                s -> LocalChanges.decide(s,preview,choice,decline,id,Clock.systemDefaultZone()),null);
    }
}
