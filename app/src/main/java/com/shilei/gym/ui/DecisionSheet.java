package com.shilei.gym.ui;

import android.os.Bundle;
import android.widget.LinearLayout;
import com.google.android.material.button.MaterialButton;
import com.shilei.gym.R;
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
    private int minutes, chosenMinutes=30;
    private EditText durationField;
    private final Set<String> selected = new HashSet<>();
    private Projection model;
    private android.widget.TextView badge;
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
                try { next = new Result(LocalChanges.preview(state, day, minutes, Clock.systemDefaultZone()),null); }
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
            chosenMinutes=saved.getInt("chosenMinutes",30);
            commitId = saved.getString("commit");
            selected.addAll(Objects.requireNonNull(saved.getStringArrayList("selection")));
        }
        model = new ViewModelProvider(this).get(Projection.class);
        gym.state().observe(getViewLifecycleOwner(), this::bind);
        model.result.observe(getViewLifecycleOwner(), result -> {
            if (result == null || seen == null || !valid(seen) || pending) return;
            if (result.preview == null) {
                if(duration && minutes>0){minutes=0;selected.clear();durationPicker();label(result.error,false);}
                else message(result.error);
            }
            else if (result.preview.day().equals(day) && result.preview.minutes() == LocalChanges.limit(seen,day,minutes))
                choices(result.preview);
        });
    }

    @Override public void onDestroyView() { durationField=null; badge=null; super.onDestroyView(); }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("day",day);
        out.putString("commit",commitId);
        out.putInt("minutes",minutes);
        if(durationField!=null){
            try {chosenMinutes=Editor.number(durationField,1,300);}catch(IllegalArgumentException ignored){}
        }
        out.putInt("chosenMinutes",chosenMinutes);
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
        day = marker.day;
        Receipt value = LocalChanges.receipt(seen,marker);
        clear("本地调整回执");
        if (value == null) label("相关记录已变更，不再展示原依据。",true);
        else {
            label(value.day()+" · "+(value.declined() ? "已拒绝" : "✓ 已应用"), true);
            label("处理时间  "+Instant.ofEpochMilli(value.time()).atZone(ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),false);
            ReviewCard ui=new ReviewCard(requireContext());
            for (String line : value.decisions()) {
                String[] parts=line.split("\n",2);
                var row=ui.column();
                row.setBackground(ui.fill(ui.paper,16));
                row.setPadding(dp(14),dp(12),dp(14),dp(12));
                row.addView(ui.text(parts[0],15,parts[0].endsWith("已采纳")?ui.green:ui.ink,true));
                if(parts.length==2) ui.add(row,ui.text(Units.compactChange(Units.changeDetail(parts[1])),14,ui.sub,false),6);
                ui.add(panel.content,row,10);
            }
        }
        action("查看当前计划",this::plan);
    }
    private void durationPicker() {
        clear("今天能练多久？");
        if (!LocalDate.now().toString().equals(day) || Planning.locked(seen,day) || seen.plan(day)==null) {
            message("仅可调整今天已安排、尚未开练的计划。");
            return;
        }
        durationField=SheetCounter.number(panel.content,"时长上限（分钟）",chosenMinutes,1,300,5);
        var presets=new LinearLayout(requireContext());
        panel.content.addView(presets,-1,-2);
        for(int preset:new int[]{15,25,30,45}){
            var chip=new MaterialButton(requireContext());
            ViewStyles.secondary(chip);
            chip.setPadding(dp(2),0,dp(2),0);
            chip.setText(getString(R.string.v22_duration_minutes,preset));
            chip.setOnClickListener(v->durationField.setText(String.valueOf(preset)));
            var layout=new LinearLayout.LayoutParams(0,-2,1);
            layout.setMargins(dp(2),dp(6),dp(2),0);
            presets.addView(chip,layout);
        }
        label("只预览今天的调整，保留热身、动作顺序和组合。",false);
        if(requireArguments().getBoolean("offerCoach")){
            var link=button("和教练讨论动作与复查  ›",()->{
                Hub.coach(this,"assist",day,null);
                dismiss();
            });
            link.setBackgroundTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
        }
        panel.apply.setCornerRadius(dp(16));
        action("预览时长调整",()->{
            try { minutes=chosenMinutes=Editor.number(durationField,1,300); }
            catch(IllegalArgumentException invalid){durationField.setError(invalid.getMessage());return;}
            durationField=null;
            load();
        });
        panel.apply.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.v22_primary)));
        panel.apply.setTextColor(android.graphics.Color.WHITE);
    }

    private void choices(Preview preview) {
        clear(duration ? "核对今天的调整" : "核对调整建议");
        ReviewCard ui=new ReviewCard(requireContext());
        var header=ui.row();
        var date=LocalDate.parse(day).format(java.time.format.DateTimeFormatter.ofPattern("M 月 d 日 · EEEE",Locale.CHINA));
        header.addView(ui.text(date,15,ui.ink,true),ui.flex(0));
        badge=ui.text("本地建议",12,ui.blue,false);
        badge.setPadding(dp(9),dp(5),dp(9),dp(5));
        badge.setBackground(ui.fill(requireContext().getColor(com.shilei.gym.R.color.v22_chip),14));
        header.addView(badge);
        ui.add(panel.content,header,6);
        if (duration) {
            label("上限 "+preview.minutes()+" 分钟 · 预计 "+(preview.before()+59)/60+
                    " → "+(preview.after()+59)/60+" 分钟",true);
            button("修改时长", () -> { minutes=0; selected.clear(); durationPicker(); });
        } else {
            var proof=ui.column();
            proof.setBackground(ui.fill(ui.paper,17));
            proof.setPadding(dp(12),dp(3),dp(12),dp(16));
            var title=ui.row();
            title.addView(ui.text("近四周训练",14,ui.ink,true),ui.flex(0));
            var link=ui.text("图表依据",14,ui.blue,true);
            link.setGravity(android.view.Gravity.CENTER);
            link.setMinimumHeight(dp(48));
            link.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,com.shilei.gym.R.drawable.v22_chevron,0);
            link.setOnClickListener(v -> LocalPanels.evidence(this,null));
            title.addView(link);
            proof.addView(title,-1,-2);
            proof.addView(ReviewCard.metrics(this,seen,null),-1,-2);
            ui.add(panel.content,proof,10);
            ui.add(panel.content,ui.text("本地建议 · 只影响这一天的计划，保留训练实绩。",12,ui.sub,false),11);
        }
        if (preview.changes().isEmpty()) {
            label(duration ? "当前计划已经符合时长要求。" : "暂无可以自动应用的目标。",true);
            for (String reason : preview.unchanged()) label(reason,false);
            history();
            action("完成",this::dismiss);
            return;
        }
        for (Change change : preview.changes()) {
            if (duration) {
                selected.add(change.entryId());
                label(change.title(),true);
            } else {
                var card=ui.column();
                var check=new MaterialCheckBox(requireContext());
                check.setText(change.title());
                check.setTextSize(14);
                check.setTextColor(ui.ink);
                check.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                check.setMinHeight(dp(44));
                check.setChecked(selected.contains(change.entryId()));
                java.util.function.Consumer<Boolean> paint=on -> {
                    var bg=ui.fill(on?(ui.night?ui.paper:0xfff1f6ff):ui.surface,16);
                    bg.setStroke(dp(1),on?ui.blue:ui.edge);
                    card.setBackground(bg);
                };
                paint.accept(check.isChecked());
                check.setOnCheckedChangeListener((v,on) -> {
                    if (on) selected.add(change.entryId()); else selected.remove(change.entryId());
                    paint.accept(on);
                    refresh(preview);
                });
                card.addView(check,-1,-2);
                String diff=Units.compactChange(Units.changeDetail(change.detail()));
                var detail=ui.text(diff,14,ui.blue,true);
                var reason=ui.text(change.reason(),12,ui.sub,false);
                int start=dp(ui.compact?12:44);
                detail.setPadding(start,0,dp(10),dp(5));
                reason.setPadding(start,0,dp(10),dp(10));
                card.addView(detail,-1,-2);
                card.addView(reason,-1,-2);
                card.setOnClickListener(v -> check.toggle());
                if(change.sessionId()!=null) {
                    var link=ui.text("查看该场依据  ›",12,ui.blue,true);
                    link.setGravity(android.view.Gravity.CENTER_VERTICAL|android.view.Gravity.END);
                    link.setMinimumHeight(dp(44));
                    link.setPadding(0,0,dp(12),0);
                    link.setOnClickListener(v -> LocalPanels.evidence(this,change.sessionId()));
                    card.addView(link,-1,-2);
                }
                ui.add(panel.content,card,10);
                continue;
            }
            label(Units.changeDetail(change.detail()),true);
            label(change.reason(),false);
        }
        for (String reason : preview.unchanged()) label(reason,false);
        panel.decline.setVisibility(View.VISIBLE);
        panel.decline.setOnClickListener(v -> submit(preview,true));
        history();
        refresh(preview);
    }

    private void refresh(Preview preview) {
        if(!duration) badge.setText(getString(com.shilei.gym.R.string.v22_chosen,selected.size(),preview.changes().size()));
        action(duration ? "确认调整今天" : "应用已选 "+selected.size()+" 项",
                () -> submit(preview,false));
        panel.apply.setEnabled(!pending && !selected.isEmpty());
        panel.apply.setAlpha(panel.apply.isEnabled()?1:.42f);
        panel.apply.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(com.shilei.gym.R.color.v22_primary)));
        panel.apply.setTextColor(android.graphics.Color.WHITE);
    }
    private void submit(Preview preview, boolean decline) {
        if (pending || !valid(seen) || (!decline && selected.isEmpty())) return;
        Set<String> choice = decline ? Collections.emptySet() : new HashSet<>(selected);
        pending = true;
        String id = commitId = Models.id();
        clear("正在保存决定");
        gym.decideTargets(seen,preview,choice,decline,id,updated -> {
                    if (!isAdded() || updated.local(LocalChanges.KIND,id)==null) return;
                    if(requireArguments().getBoolean("offerCoach"))return;
                    Bundle result = new Bundle();
                    result.putString("day",preview.day());
                    result.putString("commitId",id);
                    getParentFragmentManager().setFragmentResult("coach22.decision",result);
                });
    }
}
