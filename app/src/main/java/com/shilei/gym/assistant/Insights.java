package com.shilei.gym.assistant;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shilei.gym.CoachForeground;
import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.coach.Coach;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.security.Vault;
import com.shilei.gym.training.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Explicit one-shot explanation. No tool, checkpoint replay or access to unselected facts. */
public final class Insights extends AndroidViewModel {
    record Scope(String prompt, String facts, List<Exercise> choices, Exercise original) {}
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Vault vault;
    private final GymRepository repo;
    private volatile Coach active;

    public Insights(Application app) {
        super(app);
        vault = new Vault(app);
        repo = new GymRepository(GymDatabase.open(app));
    }

    static Scope choices(State seen, Entry source) {
        List<Exercise> library = Training.exercises(new State());
        Exercise original = State.require(library, source.exerciseId);
        List<Exercise> choices = new ArrayList<>();
        StringBuilder text = new StringBuilder("当前动作 · " + original.name + "（" + original.equipment + "） · " + original.load);
        for (Exercise x : Equipment.alternatives(seen, source, Collections.emptySet())) {
            if (library.stream().noneMatch(item -> item.id.equals(x.id))) continue;
            Exercise safe = State.require(library, x.id);
            if (!original.muscle.equals(safe.muscle) && (source.alternatives == null
                    || !source.alternatives.contains(safe.id))) continue;
            choices.add(safe);
            text.append("\n").append(choices.size()).append(" · ").append(safe.name).append(" · ")
                    .append(safe.equipment).append(" · ").append(safe.muscle).append(" · ").append(safe.load);
            if (choices.size() == 5) break;
        }
        if (choices.isEmpty()) throw new IllegalArgumentException("没有可分享的同部位内置备选");
        return new Scope("从下列备选选一项。只返回 编号|理由代码。理由代码限同肌群、同器械、同计量，必须符合事实。"
                + "例如 1|同肌群。不要输出其他内容。", text.toString(), choices, original);
    }

    static String decode(Scope scope, String raw) {
        if (raw == null || raw.trim().isEmpty() || raw.length() > 1500) throw new AgentRunner.Invalid();
        if (scope.choices.isEmpty()) return raw.trim();
        String[] fields = raw.trim().split("\\|", -1);
        if (fields.length != 2 || !fields[0].matches("[1-5]")) throw new AgentRunner.Invalid();
        int index = Integer.parseInt(fields[0]) - 1;
        if (index >= scope.choices.size()) throw new AgentRunner.Invalid();
        Exercise choice = scope.choices.get(index);
        boolean sameGear = scope.original.equipment.equals(choice.equipment);
        String reason = switch (fields[1]) {
            case "同肌群" -> {
                if (!scope.original.muscle.equals(choice.muscle)) throw new AgentRunner.Invalid();
                yield "主要训练部位相同";
            }
            case "同器械" -> {
                if (!sameGear) throw new AgentRunner.Invalid();
                yield "可以继续使用" + choice.equipment;
            }
            case "同计量" -> {
                if (scope.original.load != choice.load || scope.original.timed != choice.timed)
                    throw new AgentRunner.Invalid();
                yield "负荷口径与计量方式一致";
            }
            default -> throw new AgentRunner.Invalid();
        };
        return choice.name + " · " + reason + "。已完成的组保留原实绩。需在调整本场中手动选择并重新确认负荷。";
    }

    public static void alternatives(Fragment page, State seen, Entry source) {
        try {
            show(page, seen, choices(seen, source));
        } catch (IllegalArgumentException missing) {
            Toast.makeText(page.requireContext(), "没有可分享的内置备选，请手动选择", Toast.LENGTH_LONG).show();
        }
    }

    static Scope weekScope(State seen, String monday) {
        LocalDate start = LocalDate.parse(monday).with(java.time.DayOfWeek.MONDAY);
        StringBuilder facts = new StringBuilder(start + " 至 " + start.plusDays(6)
                + " · 已完成工作组，统计内置动作。");
        Map<String, Exercise> library = new HashMap<>();
        for (Exercise exercise : Training.exercises(new State())) library.put(exercise.id, exercise);
        int valid = 0;
        for (int i = 0; i < 7; i++) {
            String day = start.plusDays(i).toString();
            Map<String, Set<String>> muscles = new TreeMap<>();
            long volume = 0;
            boolean partial = false;
            for (Session session : seen.sessions) {
                if (!day.equals(session.day) || session.phase != Phase.COMPLETED) continue;
                for (Entry e : session.entries) {
                    Exercise x = library.get(e.exerciseId);
                    if (x == null || x.load != e.load || x.timed != e.timed) continue;
                    for (SetRow row : e.sets) {
                        if (row.warmup || row.status != Status.DONE) continue;
                        muscles.computeIfAbsent(x.muscle, k -> new HashSet<>())
                                .add(e.id + "/" + (row.dropId == null ? row.id : row.dropId));
                        if (!x.timed && x.load == Load.TOTAL) {
                            if (row.actualGrams == null) partial = true;
                            else volume += (long) row.actualGrams * row.actualCount;
                        }
                    }
                }
            }
            if (muscles.isEmpty()) continue;
            valid++;
            facts.append("\n").append(day);
            muscles.forEach((muscle, groups) -> facts.append(" · ").append(muscle).append(groups.size()).append(" 组"));
            if (volume > 0) facts.append(" · 已知总重容量 ").append(java.math.BigDecimal.valueOf(volume, 3))
                    .append(" kg·次");
            if (partial) facts.append(" · 总重有缺项");
        }
        if (valid == 0) throw new IllegalArgumentException("所选周没有可分享的内置动作工作组");
        return new Scope("解读这周的训练频率与肌群分布，说明证据不足之处。不要推测缺失记录。",
                facts.toString(), Collections.emptyList(), null);
    }

    public static void week(Fragment page, State seen, String monday) {
        try { show(page, seen, weekScope(seen, monday)); }
        catch (IllegalArgumentException missing) {
            Toast.makeText(page.requireContext(), missing.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    public static void progression(Fragment page, State seen, Progression.Suggestion next) {
        Entry target = next.entry();
        Exercise x = State.require(Training.exercises(new State()), target.exerciseId);
        StringBuilder facts = new StringBuilder(x.name + " · " + x.load + " · " + next.reason());
        for (SetRow row : target.sets) if (!row.warmup) {
            facts.append("\n");
            if (row.grams != null) facts.append(row.grams).append(" g × ");
            facts.append(row.count).append(x.timed ? " 秒" : " 次");
        }
        show(page, seen, new Scope("解释本地进阶规则和候选产生的原因，不修改或新增目标。",
                facts.toString(), Collections.emptyList(), x));
    }

    private static void show(Fragment page, State seen, Scope scope) {
        Insights vm = new ViewModelProvider(page).get(Insights.class);
        long foreground = CoachForeground.ticket();
        long consent = vm.vault.version();
        boolean enabled = vm.vault.enabled();
        String preview = scope.facts + "\n\n" + (enabled ? "仅发送今天日期、以上内容和下列指令。DeepSeek 单次请求，可能收费。\n"
                + scope.prompt : "云端功能未启用，可继续手动训练。");
        var builder = new MaterialAlertDialogBuilder(page.requireContext()).setTitle("本地建议 · 发送前核对")
                .setMessage(preview).setNegativeButton("关闭", null);
        if (enabled) builder.setPositiveButton("确认发送", null);
        var dialog = builder.create();
        AtomicBoolean cancelled = new AtomicBoolean();
        LifecycleOwner owner = page.getViewLifecycleOwner();
        DefaultLifecycleObserver observer = new DefaultLifecycleObserver() {
            @Override public void onStop(LifecycleOwner source) { dialog.dismiss(); }
        };
        owner.getLifecycle().addObserver(observer);
        GymViewModel gym = new ViewModelProvider(page.requireActivity()).get(GymViewModel.class);
        androidx.lifecycle.Observer<State> watcher = s -> {
            if (!s.dataset.equals(seen.dataset) || s.version != seen.version) dialog.dismiss();
        };
        dialog.setOnDismissListener(d -> {
            cancelled.set(true);
            gym.state().removeObserver(watcher);
            owner.getLifecycle().removeObserver(observer);
        });
        dialog.show();
        gym.state().observe(owner, watcher);
        if (!enabled) return;
        var send = dialog.getButton(-1);
        send.setOnClickListener(v -> {
            if (!CoachForeground.current(foreground) || !vm.vault.enabled() || vm.vault.version() != consent) {
                dialog.setMessage("发送授权已失效，请关闭后重新核对。");
                send.setEnabled(false);
                return;
            }
            if (cancelled.get() || !WeekSessions.BUSY.compareAndSet(false, true)) {
                dialog.setMessage("已有教练任务在运行，请稍后重试。");
                send.setEnabled(false);
                return;
            }
            send.setVisibility(android.view.View.GONE);
            dialog.getButton(-2).setText("取消");
            dialog.setMessage("正在获取解释…");
            vm.io.execute(() -> vm.run(seen, scope, consent, foreground, cancelled, answer -> {
                if (cancelled.get() || !dialog.isShowing() || vm.vault.version() != consent) return;
                dialog.setMessage(CoachForeground.current(foreground) ? answer : "发送已中断，请重新核对。");
                dialog.getButton(-2).setText("关闭");
            }));
        });
    }

    private void run(State seen, Scope scope, long consent, long foreground, AtomicBoolean cancelled,
                     java.util.function.Consumer<String> output) {
        RunMetrics metrics = new RunMetrics(RunMetrics.Operation.REVIEW);
        long start = android.os.SystemClock.elapsedRealtime();
        try {
            if (!CoachForeground.current(foreground)) throw new AgentRunner.Background();
            CoachTask request = CoachTask.create(seen, consent, scope.prompt, true, false, false, 0, Collections.emptyList());
            Coach.Input input = new Coach.Input();
            input.taskId = request.id;
            input.dataset = request.dataset;
            input.day = request.day;
            input.zone = request.zone;
            input.version = seen.version + "/" + consent;
            input.review = true;
            input.instruction = scope.prompt;
            input.context = scope.facts;
            request.check(repo.read(), vault.version());
            if (cancelled.get()) return;
            if (!CoachForeground.current(foreground)) throw new AgentRunner.Background();
            Coach service = new Coach(vault.unlock(), vault.model());
            active = service;
            Coach.Result result = service.run(input, new Coach.Ports() {
                public boolean valid() { return !cancelled.get() && CoachForeground.current(foreground)
                        && vault.enabled() && vault.version() == consent
                        && LocalDate.now().toString().equals(input.day) && repo.current(seen); }
                public String recent(String id, int days) { throw new AgentRunner.Invalid(); }
                public String weight() { throw new AgentRunner.Invalid(); }
                public int validate(Plan p) { throw new AgentRunner.Invalid(); }
                public void event(String type, String text) { /* Only complete validated results are shown. */ }
                public void save(String checkpoint) { if (!valid()) throw new AgentRunner.Invalid(); }
                public void usage(AgentRunner.Checkpoint c) { metrics.collect(c); }
            });
            request.check(repo.read(), vault.version());
            String text = decode(scope, result.text);
            metrics.outcome = RunMetrics.Outcome.COMPLETED;
            main.post(() -> output.accept(text));
        } catch (Exception failed) {
            main.post(() -> output.accept("未取得有效解释。训练保持原样，可继续手动调整。"));
        } finally {
            active = null;
            WeekSessions.BUSY.set(false);
            metrics.elapsedMillis = android.os.SystemClock.elapsedRealtime() - start;
            if (cancelled.get()) metrics.outcome = RunMetrics.Outcome.CANCELLED;
            repo.metrics(seen, metrics);
        }
    }

    @Override protected void onCleared() {
        Coach client = active;
        if (client != null) client.cancel();
        io.shutdown();
    }
}
