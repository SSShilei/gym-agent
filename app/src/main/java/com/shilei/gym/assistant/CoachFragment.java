package com.shilei.gym.assistant;

import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shilei.gym.R;
import com.shilei.gym.coach.Coach;
import com.shilei.gym.common.ToolsFragment;
import com.shilei.gym.data.*;
import com.shilei.gym.security.CloudFragment;
import com.shilei.gym.training.Training;
import static com.shilei.gym.data.Models.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

public final class CoachFragment extends ToolsFragment {
    private CoachViewModel vm;
    private TextView live, events;
    private State seen;
    private final List<String> excluded = new ArrayList<>();

    public CoachFragment() { super(R.string.coach); }
    @Override public void onViewCreated(@NonNull View view, Bundle state) {
        vm = new ViewModelProvider(this).get(CoachViewModel.class);
        gym.state().observe(getViewLifecycleOwner(), s -> {
            seen = s;
            vm.attach(s);
        });
        vm.screen.observe(getViewLifecycleOwner(), this::render);
    }

    private void render(CoachViewModel.Screen screen) {
        if (seen == null || binding == null) return;
        if (screen.busy() && live != null) {
            live.setText(screen.message());
            events.setText(screen.events());
            return;
        }
        live = null;
        binding.content.removeAllViews();
        if (screen.busy()) {
            heading("正在请求教练");
            live = text(screen.message());
            button("取消并撤销本次授权", false, vm::cancel);
            events = text(screen.events());
            return;
        }
        if (!screen.message().isEmpty()) text(screen.message());
        button("安排一周 · 历史会话", true, () -> NavHostFragment.findNavController(this).navigate(R.id.weekly));
        if (!vm.vault.enabled()) {
            heading("按需使用 AI 教练");
            text("使用自己的 DeepSeek 密钥生成今日计划或复盘上一次训练。发送前可以核对本次授权。");
            button("配置云端功能", true, () -> NavHostFragment.findNavController(this).navigate(R.id.cloud));
            button("手动安排训练", false, () -> NavHostFragment.findNavController(this).navigate(R.id.plan));
            return;
        }
        CoachTask task = screen.task();
        if (task == null) {
            for (Local l : seen.local) {
                if ("preferenceCandidate".equals(l.kind) && l.revision == vm.vault.version()
                        && l.expiresAt > System.currentTimeMillis())
                    candidate(null, CoachTask.JSON.fromJson(l.payload, Preference.class));
            }
            form(null);
        } else if (task.result == null) {
            heading("上次查询中断");
            text(task.goal);
            if (task.deadline > System.currentTimeMillis())
                button("继续本次查询", true, () -> authorize(task));
            button("放弃并重新发起", false, vm::cancel);
        } else {
            Coach.Result result = task.result;
            heading(switch (result.kind) {
                case "draft" -> task.day + " · 计划预览 " + task.preview;
                case "review" -> task.fourWeeks ? "近四周复盘" : "上次训练复盘";
                case "question" -> "还需补充";
                default -> "条件冲突";
            });
            text(result.text);
            if (result.plan != null) preview(task);
            for (Preference p : result.candidates) candidate(task, p);
            if ("question".equals(result.kind)) form(task);
            button("取消任务并清除候选", false, vm::cancel);
            text("请求 " + result.requests + " 次 · 工具 " + result.toolCalls + " 次 · 压缩 " + result.compactions
                    + " 次\n已知输入 " + result.promptTokens + " token（缓存命中 " + result.cacheHitTokens
                    + "）· 输出 " + result.completionTokens + " · 未知用量 " + result.unknownUsage + " 次");
        }
        if (!screen.events().isEmpty()) {
            button("查看操作记录", false, () -> showDialog(new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("操作记录").setMessage(screen.events()).setPositiveButton("关闭", null)));
        }
    }

    private void form(CoachTask previous) {
        String day = LocalDate.now().toString();
        boolean started = seen.local("started", day) != null || seen.sessions.stream().anyMatch(w -> day.equals(w.day));
        String reason = CoachTask.manualReason(seen, day);
        if (!started && reason != null) text(reason);
        else if (!started) {
            heading(previous == null ? "今天想怎么练？" : "补充后重新确认");
            EditText prompt = field("训练目标和要求", previous == null ? "" : previous.goal + "\n",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            EditText minutes = field("时长上限（分钟，可留空）", previous != null && previous.minutes > 0
                    ? String.valueOf(previous.minutes) : "", InputType.TYPE_CLASS_NUMBER);
            text("硬性限制请使用上限和排除列表设置。仅发送内置动作，不会发送自建名称、饮食和备注。");
            if (previous != null) { excluded.clear(); excluded.addAll(previous.excluded); }
            button("排除本次不做的动作", false, this::chooseExclusions);
            MaterialCheckBox react = add(new MaterialCheckBox(requireContext()));
            react.setText("分步查证 · 可查询最近训练，最多 4 次请求");
            react.setChecked(previous != null && previous.react);
            MaterialCheckBox weight = add(new MaterialCheckBox(requireContext()));
            weight.setText("仅本次授权最近一次体重");
            button(seen.plan(day) == null ? "生成今日计划" : "调整今日计划", true, () -> {
                try {
                    int limit = minutes.length() == 0 ? 0 : Integer.parseInt(minutes.getText().toString());
                    String goal = prompt.getText().toString().trim();
                    if (goal.isEmpty()) { toast("请填写本次训练目标"); return; }
                    authorize(CoachTask.create(seen, vm.vault.version(), goal, false, react.isChecked(),
                            weight.isChecked(), limit, excluded));
                } catch (RuntimeException failure) { toast("请检查指令、时长和授权"); }
            });
        } else text("今天已经开练，训练中请使用「调整本场」。");
        if (previous == null) {
            heading("训练复盘");
            text("按结束时间选择最近一次已完成训练，只读分析内置动作的有效工作组。");
            button("复盘上次训练", false, () -> authorize(CoachTask.create(seen, vm.vault.version(),
                    "概括这次训练的实绩和下一次可关注的事项。", true, false, false, 0, Collections.emptyList())));
            button("回顾近四周", false, () -> {
                CoachTask review = CoachTask.create(seen, vm.vault.version(),
                        "只读总结近四周频次、内置动作工作组和未达目标的可比记录。指出证据不足，不安排训练。",
                        true, false, false, 0, Collections.emptyList());
                review.fourWeeks = true;
                authorize(review);
            });
        }
    }

    private void chooseExclusions() {
        List<Exercise> choices = Training.search(seen, "", "", "");
        choices.removeIf(x -> seen.exercises.stream().anyMatch(e -> e.id.equals(x.id)));
        String[] names = new String[choices.size()];
        boolean[] selected = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = choices.get(i).name;
            selected[i] = excluded.contains(choices.get(i).id);
        }
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("本次排除")
                .setMultiChoiceItems(names, selected, (d, i, checked) -> selected[i] = checked)
                .setPositiveButton("确定", (d, i) -> {
                    excluded.clear();
                    for (int j = 0; j < names.length; j++) if (selected[j]) excluded.add(choices.get(j).id);
                    toast("本次已排除 " + excluded.size() + " 个动作");
                }).setNegativeButton("取消", null));
    }

    private void authorize(CoachTask task) {
        try {
            Coach.Input in = task.input(seen);
            State snapshot = seen;
            String details = task.review ? in.context : "今日计划、器械、" + in.exercises.size()
                    + " 个可用动作和生效时长偏好。" + (task.react ? "允许查近 90 天内的相关训练，每动作最多四场。" : "")
                    + "\n" + in.context;
            confirm("发送到 DeepSeek？", task.goal + "\n\n" + details
                    + "\n\n服务商可能收费。请勿在指令中填写隐私信息。", "确认发送", () -> {
                if (binding == null || snapshot != seen) return;
                try { vm.start(snapshot, task); } catch (RuntimeException e) { toast("已过期，请重新发起"); }
            });
        } catch (RuntimeException e) { toast(e.getMessage()); }
    }

    private void preview(CoachTask task) {
        Coach.Result result = task.result;
        Plan old = seen.plan(task.day);
        text("预计 " + (result.seconds + 59) / 60 + " 分钟 · " + (old == null ? "新计划" : "替换版本 " + old.revision)
                + "\n依据当天器械、候选与生效限制" + (task.weight ? "，已授权最近体重" : ""));
        if (old != null) {
            for (Entry e : old.entries)
                if (result.plan.entries.stream().noneMatch(n -> n.id.equals(e.id))) text("移除 · " + e.name);
        }
        for (Entry e : result.plan.entries) {
            Entry before = old == null ? null : old.entries.stream().filter(x -> x.id.equals(e.id)).findFirst().orElse(null);
            heading((before == null ? "新增 · " : before.exerciseId.equals(e.exerciseId) ? "" : before.name + " → ") + e.name);
            if (before != null && !describe(before).equals(describe(e))) text("原目标　" + describe(before));
            text(describe(e));
            if (e.load != Load.BODY) button("填写工作重量", false, () -> editWeight(task, e));
        }
        button("确认采用整份计划", true, () -> {
            State current = seen;
            gym.confirm(current, CoachTask.RECEIPT, task.id, s -> task.apply(s, vm.vault.version()),
                    s -> toast("已保存今日计划，偏好需单独确认"));
        });
        button("拒绝这份计划", false, () -> gym.write(seen, s -> {
            task.check(s, vm.vault.version());
            task.feedback(s, false);
        }));
    }

    private static String describe(Entry e) {
        StringJoiner lines = new StringJoiner("\n");
        for (SetRow row : e.sets) {
            String load = e.load == Load.BODY ? "自重" : row.grams == null ? "重量待填" :
                    BigDecimal.valueOf(row.grams, 3).stripTrailingZeros().toPlainString() + " kg";
            lines.add((row.warmup ? "热身 " : "工作 ") + load + " × " + row.count
                    + (e.timed ? " 秒" : " 次") + " · 休 " + row.restSeconds + " 秒");
        }
        return lines.toString();
    }

    private void editWeight(CoachTask task, Entry e) {
        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setHint("千克");
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle(e.name + " · 全部工作组")
                .setView(input).setNegativeButton("取消", null).setPositiveButton("更新预览", (d, i) -> {
                    try {
                        int grams = new BigDecimal(input.getText().toString()).movePointRight(3).intValueExact();
                        CoachTask copy = CoachTask.JSON.fromJson(CoachTask.JSON.toJson(task), CoachTask.class);
                        for (SetRow row : State.require(copy.result.plan.entries, e.id).sets)
                            if (!row.warmup) row.grams = grams;
                        vm.revise(copy);
                    } catch (RuntimeException error) { toast("请输入有效千克数，最多三位小数"); }
                }));
    }

    private void candidate(CoachTask task, Preference p) {
        heading("独立确认 · 长期偏好");
        text("建议从 " + p.fromDay + " 起长期生效\n" + CloudFragment.describe(p));
        for (Preference old : seen.preferences) if (old.enabled) text("现有　" + CloudFragment.describe(old));
        button("保存该偏好", false, () -> confirm("单独保存偏好？",
                "相同范围和有效期的旧值会被替换。未采用的计划需要重新生成。", "保存", () -> handle(task, p, true)));
        button("忽略偏好", false, () -> handle(task, p, false));
    }
    private void handle(CoachTask task, Preference p, boolean accept) {
        if (task != null && !accept) {
            task.result.candidates.removeIf(c -> c.id.equals(p.id));
            if (task.result.plan != null) { vm.revise(task); return; }
        }
        gym.write(seen, s -> {
            if (task != null) task.check(s, vm.vault.version());
            else {
                Local l = s.local("preferenceCandidate", p.id);
                if (l == null || l.revision != vm.vault.version() || l.expiresAt <= System.currentTimeMillis())
                    throw new IllegalStateException("偏好候选已失效");
                s.local.remove(l);
            }
            if (accept) CloudFragment.remember(s, p);
        });
    }
    @Override public void onDestroyView() {
        live = events = null;
        super.onDestroyView();
    }
}
