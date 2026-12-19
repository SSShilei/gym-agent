package com.shilei.gym.assistant;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.*;
import com.shilei.gym.CoachForeground;
import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.coach.Coach;
import com.shilei.gym.data.*;
import com.shilei.gym.security.Vault;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

public final class CoachViewModel extends AndroidViewModel {
    private final GymRepository repository;
    private final DailyThreads daily;
    final Vault vault;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    final MutableLiveData<Screen> screen = new MutableLiveData<>();
    private volatile Coach client;
    private volatile int generation;
    private State seen;
    private volatile long attachedConsent = Long.MIN_VALUE;
    private boolean running, revising;
    boolean revising() { return revising; }
    private String taskId;
    private String userTurn;
    String userTurn(){return userTurn;}

    record Screen(CoachTask task, boolean busy, String message, String events) {}

    public CoachViewModel(Application app) {
        super(app);
        vault = new Vault(app);
        repository = new GymRepository(GymDatabase.open(app));
        daily = new DailyThreads(GymDatabase.open(app));
    }

    void attach(State s) {
        long currentConsent = vault.version();
        if (seen != null && seen.dataset.equals(s.dataset) && seen.version == s.version && attachedConsent == currentConsent) {
            seen = s;
            return;
        }
        cancelClient();
        attachedConsent = currentConsent;
        seen = s;
        int ticket = generation;
        screen.setValue(new Screen(null, false, "", ""));
        io.execute(() -> {
            try {
                State fresh = repository.read();
                if (ticket != generation || !fresh.dataset.equals(s.dataset) || fresh.version != s.version) return;
                CoachTask task = CoachTask.pending(fresh, vault.version());
                if (task != null && task.result == null) {
                    AgentRunner.Checkpoint cp = CoachTask.JSON.fromJson(task.checkpoint, AgentRunner.Checkpoint.class);
                    if (cp == null || cp.completedRounds < 1 || cp.requests >= 4 || cp.deadline <= System.currentTimeMillis())
                        task = null;
                }
                if (task == null && vault.enabled()) return;
                if (!vault.enabled()) {
                    for (Models.Local l : fresh.local) if ("coachTask".equals(l.kind)) clear(s, l.id);
                    return;
                }
                post(ticket, new Screen(task, false, "已恢复本地任务，尚未联网", "已复核数据版本和授权"));
            } catch (RuntimeException e) {
                post(ticket, new Screen(null, false, "无法恢复旧任务，请重新发起", ""));
            }
        });
    }

    void start(State s, CoachTask task) {
        if (running || seen != s) return;
        task.check(s, vault.version());
        long foreground = CoachForeground.ticket();
        if (!CoachForeground.current(foreground)) throw new AgentRunner.Background();
        if (!WeekSessions.BUSY.compareAndSet(false, true))
            throw new IllegalStateException("已有其他教练任务在运行");
        int ticket = ++generation;
        taskId = task.id;
        userTurn=task.goal;
        running = true;
        screen.setValue(new Screen(null, true, "正在准备…", ""));
        io.execute(() -> run(ticket, s, task, foreground));
    }

    private void run(int ticket, State s, CoachTask task, long foreground) {
        StringBuilder log = new StringBuilder();
        long started = android.os.SystemClock.elapsedRealtime();
        RunMetrics stats = new RunMetrics(task.threadId!=null ? RunMetrics.Operation.DIALOGUE : task.review ? RunMetrics.Operation.REVIEW :
                task.react ? RunMetrics.Operation.REACT : RunMetrics.Operation.PLAN);
        stats.round=task.dialogueRound;
        stats.before=task.dialogueBefore;
        stats.after=task.dialogueAfter;
        stats.compressed=task.dialogueCompressed;
        stats.resumed = task.checkpoint != null;
        if (!stats.resumed) task.deadline = System.currentTimeMillis() + 45000;
        try {
            if (!CoachForeground.current(foreground)) throw new AgentRunner.Background();
            Coach.Input input = task.input(s);
            if (ticket != generation) return;
            java.util.function.BooleanSupplier allowed = () -> ticket == generation && vault.enabled()
                    && task.consent == vault.version() && repository.current(s);
            daily.begin(s, task, allowed);
            if (!allowed.getAsBoolean()) throw new IllegalStateException("授权或数据已变化，请重新核对");
            Coach service = new Coach(vault.unlock(), vault.model());
            if (!CoachForeground.current(foreground)) throw new AgentRunner.Background();
            client = service;
            Coach.Result result = service.run(input, new Coach.Ports() {
                @Override public void usage(AgentRunner.Checkpoint c) { stats.collect(c); }
                @Override public boolean valid() {
                    return generation == ticket && vault.enabled() && task.consent == vault.version()
                            && task.day.equals(LocalDate.now().toString()) && task.zone.equals(ZoneId.systemDefault().getId())
                            && repository.current(s);
                }
                @Override public String recent(String id, int days) {
                    if (!CoachForeground.current(foreground)) throw new AgentRunner.Background();
                    if (!valid() || !task.react || days < 1 || days > 90) throw new IllegalStateException("查询未授权");
                    var exercise = State.require(input.exercises, id);
                    Map<String,StringBuilder> samples = new LinkedHashMap<>();
                    for (WorkFact fact : repository.recent(s, id, System.currentTimeMillis() - days * 86400000L)) {
                        if (!exercise.load.name().equals(fact.load) || exercise.timed != fact.timed) continue;
                        StringBuilder line = samples.computeIfAbsent(fact.sessionId, k ->
                                new StringBuilder(Instant.ofEpochMilli(fact.endedAt)
                                        .atZone(ZoneId.of(task.zone)).toLocalDate().toString()));
                        if (line.length() < 320) line.append(' ').append(fact.count)
                                .append(fact.timed ? "秒" : "次")
                                .append(fact.grams == null ? "" : "×" + fact.grams + "g");
                    }
                    return exercise.load + " " + samples.size() + "场 " + samples.values();
                }
                @Override public String weight() {
                    if (!CoachForeground.current(foreground)) throw new AgentRunner.Background();
                    if (!valid() || !task.weight) throw new IllegalStateException("未授权体重");
                    return CoachTask.latestWeight(s);
                }
                @Override public int validate(Models.Plan plan) { return task.validate(s, plan); }
                @Override public void save(String checkpoint) {
                    if (task.threadId != null) return; // Never persist partial questions or deltas.
                    task.checkpoint = checkpoint;
                    if (checkpoint == null) clear(s, task.id);
                    else if (valid()) repository.checkpoint(s, task.record(), this::valid);
                }
                @Override public void event(String type, String text) {
                    if (!valid()) return;
                    if ("model.started".equals(type) && !CoachForeground.current(foreground))
                        throw new AgentRunner.Background();
                    if ("answer.delta".equals(type)) {
                        // Use stream timing for progress. A truncated frame is never the user's answer.
                        if (stats.firstMillis >= 0 || text.isEmpty()) return;
                        stats.firstMillis=android.os.SystemClock.elapsedRealtime()-started;
                        post(ticket,new Screen(null,true,"正在生成回复…",log.toString()));
                        return;
                    }
                    log.append(step(type,text)).append('\n');
                    post(ticket, new Screen(null, true, "正在处理…", log.toString()));
                }
            });
            task.check(s, vault.version());
            task.result = result;
            stats.candidates = result.candidates.size();
            stats.outcome = switch (result.kind) {
                case "draft" -> RunMetrics.Outcome.DRAFT;
                case "question" -> RunMetrics.Outcome.QUESTION;
                case "infeasible" -> RunMetrics.Outcome.INFEASIBLE;
                default -> RunMetrics.Outcome.COMPLETED;
            };
            task.checkpoint = null;
            if (!task.review && (!result.candidates.isEmpty() || result.plan != null || "question".equals(result.kind)))
                repository.checkpoint(s, task.record(), () -> ticket == generation && task.consent == vault.version());
            daily.finish(s, task, allowed);
            post(ticket, new Screen(task, false, "", log.toString()));
        } catch (Exception e) {
            stats.outcome=RunMetrics.Outcome.FAILED;
            if (e instanceof AgentRunner.Background && task.checkpoint != null && task.react
                    && ticket == generation && vault.enabled() && task.consent == vault.version()
                    && task.deadline > System.currentTimeMillis() && repository.current(s)) {
                post(ticket, new Screen(task,false,"已暂停。继续时沿用原截止时间和剩余额度。",log.toString()));
                return;
            }
            clear(s, task.id);
            String reason = e instanceof IllegalStateException && e.getMessage() != null
                    && e.getMessage().matches("[\\p{IsHan}].{0,90}")
                    ? e.getMessage() : "请求失败，请检查网络、模型和密钥";
            post(ticket, new Screen(null, false,
                    "未完成 · " + reason, log.toString()));
        } finally {
            client = null;
            WeekSessions.BUSY.set(false);
            stats.elapsedMillis = android.os.SystemClock.elapsedRealtime() - started;
            if (ticket != generation) stats.outcome = RunMetrics.Outcome.CANCELLED;
            else if (stats.elapsedMillis >= 45000) stats.outcome = RunMetrics.Outcome.TIMEOUT;
            repository.metrics(s, stats);
        }
    }

    private static String step(String type, String text) {
        if (!"tool.started".equals(type) && !"tool.finished".equals(type)) return text;
        int split = text.indexOf(" · ");
        if (split >= 0) return text.substring(split + 3);
        return switch (text) {
            case "get_day_plan" -> "正在读取目标日计划";
            case "get_recent_training" -> "正在查询近期训练";
            case "get_body_summary" -> "正在查询授权体重";
            case "search_exercises" -> "正在查找可用动作";
            case "validate_plan_draft" -> "正在校验计划草案";
            default -> "正在核对训练依据";
        };
    }

    void select(State source, String id) {
        if (running || source == null || seen != source) return;
        int ticket = ++generation;
        taskId = id;
        userTurn=null;
        screen.setValue(new Screen(null, false, "", ""));
        if (id == null) return;
        io.execute(() -> {
            try {
                State fresh = repository.read();
                if (!source.dataset.equals(fresh.dataset) || source.version != fresh.version) return;
                CoachTask task = CoachTask.pending(fresh, vault.version(), id);
                if (task != null && task.result == null) {
                    var cp = CoachTask.JSON.fromJson(task.checkpoint, AgentRunner.Checkpoint.class);
                    if (cp == null || cp.completedRounds < 1 || cp.requests >= 4 ||
                            cp.deadline <= System.currentTimeMillis()) return;
                }
                if (task != null && vault.enabled()) post(ticket, new Screen(task, false, "", ""));
            } catch (RuntimeException changed) {
                post(ticket,new Screen(null,false,"无法恢复旧任务，请重新发起",""));
            }
        });
    }

    void revise(CoachTask task) {
        if (running) return;
        revising = true;
        int ticket = ++generation;
        State s = seen;
        running = true;
        userTurn=null;
        screen.setValue(new Screen(null, true, "正在校验预览…", ""));
        io.execute(() -> {
            try {
                task.check(s, vault.version());
                task.result.seconds = task.validate(s, task.result.plan);
                long previous=task.preview++;
                repository.checkpoint(s, task.record(), () -> ticket == generation && task.consent == vault.version(), current -> {
                    CoachTask stored=CoachTask.pending(current,task.consent,task.id);
                    if(stored==null || stored.preview!=previous || stored.result==null || stored.result.plan==null)
                        throw new IllegalStateException("草案已变化");
                });
                post(ticket, new Screen(task, false, "已更新预览", ""));
            } catch (RuntimeException e) {
                post(ticket, new Screen(CoachTask.pending(repository.read(), vault.version(), task.id), false,
                        "无法修改，请检查参数和时长上限", ""));
            }
        });
    }

    private void post(int ticket, Screen value) {
        main.post(() -> {
            if (ticket != generation) return;
            if (attachedConsent != vault.version()) {
                cancelClient();
                screen.setValue(new Screen(null, false, "授权已变化，请重新核对", ""));
                return;
            }
            if (value.task != null) taskId = value.task.id;
            running = value.busy;
            if (!running) revising = false;
            screen.setValue(value);
        });
    }
    private void clear(State s, String id) {
        try { repository.clearCheckpoint(s, id); }
        catch (RuntimeException changed) { /* stale writers must not clear a newer task */ }
    }
    private void cancelClient() {
        generation++;
        running = false;
        revising = false;
        Coach service = client;
        if (service != null) service.cancel();
    }
    void cancel() {
        if (revising) {
            cancelClient();
            select(seen, taskId);
            return;
        }
        cancelClient();
        State s = seen;
        String previousId = taskId;
        if (s != null) io.execute(() -> clear(s, previousId));
        screen.setValue(new Screen(null, false, "本次任务已取消", ""));
    }
    @Override protected void onCleared() {
        boolean inFlight = running && !revising;
        cancelClient();
        if (inFlight && seen != null) io.execute(() -> clear(seen, taskId));
        io.shutdown();
    }
}
