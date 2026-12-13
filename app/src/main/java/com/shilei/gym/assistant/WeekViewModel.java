package com.shilei.gym.assistant;

import android.app.Application;
import androidx.lifecycle.*;
import com.shilei.gym.agent.*;
import com.shilei.gym.assistant.WeekPlanner.Draft;
import com.shilei.gym.assistant.WeekSessions.*;
import com.shilei.gym.coach.WeekProtocol;
import com.shilei.gym.data.*;
import com.shilei.gym.security.Vault;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;


/** One worker owns the session writer and network stream. Only explicit send() can unlock a key. */
public final class WeekViewModel extends AndroidViewModel {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final SavedStateHandle saved;
    private final WeekSessions sessions;
    private final GymRepository repository;
    final Vault vault;
    private volatile WeekProtocol client;
    private volatile boolean cancelled, closed;
    private final AtomicBoolean working = new AtomicBoolean();
    private volatile State attached;
    record Screen(View current, List<Summary> list, String message, boolean busy, boolean applied) {}
    final MutableLiveData<Screen> screen = new MutableLiveData<>();

    // Re-read the device time zone on each validation, even across a paused confirmation dialog.
    static Clock deviceClock() {
        return new Clock() {
            @Override public ZoneId getZone() { return ZoneId.systemDefault(); }
            @Override public Clock withZone(ZoneId zone) { return Clock.system(zone); }
            @Override public Instant instant() { return Instant.now(); }
        };
    }

    public WeekViewModel(Application app, SavedStateHandle saved) {
        super(app);
        this.saved = saved;
        GymDatabase db = GymDatabase.open(app);
        vault = new Vault(app);
        repository = new GymRepository(db);
        sessions = new WeekSessions(db, deviceClock(), this::permission);
    }
    private long permission() { return vault.enabled() ? vault.version() : -1; }
    private boolean matches(State s) {
        State latest = attached;
        return !closed && s != null && latest != null && s.dataset.equals(latest.dataset)
                && s.version == latest.version;
    }
    void attach(State s) {
        boolean changed = !matches(s);
        attached = s;
        if (changed) {
            cancel();
            String id = s.dataset.equals(saved.get("dataset")) ? saved.get("session") : null;
            if (working.get()) io.execute(() -> load(s, id, "数据已变化，请重新核对", false));
            else open(id);
        }
    }
    void target(String dataset,String id) {
        saved.set("dataset",dataset);
        saved.set("session",id);
    }
    void reject(View v) { submit(v, () -> sessions.reject(v),false); }
    void remember(View current) {
        saved.set("dataset", current == null ? null : current.dataset());
        saved.set("session", current == null ? null : current.id());
    }
    private void load(State s, String id, String message, boolean applied) {
        if (!matches(s)) return;
        try {
            View current = id == null ? null : sessions.open(s.dataset, id);
            screen.postValue(new Screen(current, current == null ? sessions.list(s.dataset)
                    : Collections.emptyList(), message, false, applied));
        } catch (RuntimeException stale) {
            screen.postValue(new Screen(null, Collections.emptyList(), "无法打开，请刷新会话列表", false, false));
        }
    }
    private void submit(View previous, Callable<View> action, boolean applied) {
        if (closed || !working.compareAndSet(false, true)) return;
        State s = attached;
        cancelled = false;
        io.execute(() -> {
            try {
                if (!matches(s)) return;
                View next = action.call();
                if (matches(s)) screen.postValue(new Screen(next, next != null ? Collections.emptyList()
                        : sessions.list(s.dataset), "", false, applied));
            } catch (Exception error) {
                String message = error.getMessage();
                if (!(error instanceof IllegalStateException || error instanceof IllegalArgumentException)
                        || message == null || !message.matches("[\\p{IsHan}0-9].{0,100}"))
                    message = "未完成，请检查网络、可用空间或填写条件";
                load(s, previous == null ? null : previous.id(), message, false);
            } finally {
                working.set(false);
            }
        });
    }
    LiveData<Page> earlier(View view, long before) {
        MutableLiveData<Page> result = new MutableLiveData<>();
        long consent = permission();
        io.execute(() -> {
            try {
                Page page = sessions.earlier(view, before);
                result.postValue(permission() == consent ? page : null);
            } catch (RuntimeException changed) { result.postValue(null); }
        });
        return result;
    }

    void open(String id) {
        State s = attached;
        submit(null, () -> id == null ? null : sessions.open(s.dataset, id), false);
    }
    void create() {
        State s = attached;
        submit(null, () -> sessions.create(s), false);
    }
    void answer(View v, WeekSurvey.Answer a, String visible) {
        State s = attached;
        submit(v, () -> sessions.answer(v, s, a, visible), false);
    }
    void reuse(View v) {
        State s = attached;
        submit(v, () -> sessions.reuse(s, v), false);
    }
    void archive(View v) { submit(v, () -> sessions.archive(v), false); }
    void rename(View v, String title) { submit(v, () -> sessions.rename(v, title), false); }
    void explain(View v, String reason) { submit(v, () -> sessions.explain(v, reason), false); }
    void review(View v) { submit(v, () -> sessions.review(v), false); }
    void delete(View v) {
        cancel();
        submit(v, () -> { sessions.delete(v); return null; }, false);
    }
    void deleteAll(List<Summary> summaries) {
        State s = attached;
        submit(null, () -> { sessions.deleteAll(s.dataset, summaries); return null; }, false);
    }
    void save(View v, WeekPlanner planner, Draft d, String reason) {
        submit(v, () -> {
            planner.current(d);
            return sessions.preview(v, d, reason, null, () -> matches(planner.state));
        }, false);
    }
    void confirm(View v) {
        State s = attached;
        submit(v, () -> {
            sessions.applyWeek(s, v);
            return sessions.open(s.dataset, v.id());
        }, true);
    }
    void send(View v, WeekPlanner planner, Draft d,
              WeekProtocol.Input input, long consent, String question) {
        submit(v, () -> {
            if (!WeekSessions.BUSY.compareAndSet(false, true)) throw new IllegalStateException("已有教练任务在运行");
            try {
                return generate(v, planner, d, input, consent, question);
            } finally {
                client = null;
                WeekSessions.BUSY.set(false);
            }
        }, false);
    }

    private View generate(View v, WeekPlanner planner, Draft d, WeekProtocol.Input input,
                          long consent, String question) throws Exception {
        State s = planner.state;
        planner.current(d);
        if (input.history() != null) {
            LocalDate end = LocalDate.now();
            if (!input.history().equals(CoachTask.historySummary(s, end)))
                throw new IllegalStateException("历史汇总已变化，请重新核对");
            for (Models.Session w : com.shilei.gym.training.Training.history(s))
                if (w.day.compareTo(end.minusDays(27).toString()) >= 0 && w.day.compareTo(end.toString()) <= 0)
                    d.historyIds.add(w.id);
        }
        Run run = new Run();
        run.consent = consent;
        run.deadline = System.currentTimeMillis() + 45000;
        run.version = s.version;
        run.requests = run.unknown = 1;
        validateRequest(run, s, d);
        if (!matches(repository.read())) throw new IllegalStateException("数据已变化，请刷新");
        View started = sessions.start(v, run, question);
        try {
            screen.postValue(new Screen(started, Collections.emptyList(), "正在生成…", true, false));
            validateRequest(run, s, d);
            WeekProtocol service = new WeekProtocol(vault.unlock(), vault.model(), run.id, input,
                    new WeekProtocol.Ports() {
                @Override public boolean valid() { return allowed(run, s, d); }
                @Override public void spending(AgentRunner.Checkpoint cp) {
                    if (cp.requests != run.requests) throw new IllegalStateException("已达到请求上限");
                }
                @Override public void event(String message) {
                    if (valid()) screen.postValue(new Screen(started, Collections.emptyList(), message, true, false));
                }
            });
            client = service;
            validateRequest(run, s, d);
            planner.expand(d, service.generate());
            d.runId = run.id;
            d.consent = consent;
            run.prompt = service.stats().promptTokens;
            run.completion = service.stats().completionTokens;
            run.unknown = service.stats().unknownUsage;
            validateRequest(run, s, d);
            if (!matches(repository.read())) throw new IllegalStateException("来源记录已变化");
            return sessions.preview(started, d, "已校验七日草案，请核对后确认", run, () -> allowed(run, s, d));
        } catch (Exception failure) {
            sessions.fail(started, cancelled ? "请求已取消" : "请求未完成，未保存任何计划");
            throw failure;
        }
    }
    private boolean allowed(Run run, State s, Draft d) {
        return !cancelled && matches(s) && repository.current(s) && run.consent > 0 && permission() == run.consent
                && ZoneId.systemDefault().getId().equals(d.zone)
                && !LocalDate.now().isAfter(LocalDate.parse(d.monday).plusDays(6))
                && System.currentTimeMillis() < run.deadline;
    }
    private void validateRequest(Run run, State s, Draft d) {
        if (!allowed(run, s, d)) throw new IllegalStateException("请求已取消、超时或授权已变化");
    }
    void cancel() {
        cancelled = true;
        WeekProtocol active = client;
        if (active != null) active.cancel();
    }
    @Override protected void onCleared() {
        closed = true;
        cancel();
        io.shutdown();
    }
}
