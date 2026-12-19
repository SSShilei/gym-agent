package com.shilei.gym.agent;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * One serial run. The model receives an immutable view of complete tool exchanges.
 * Only the host can save a checkpoint or turn a proposed result into a business write.
 */
public final class AgentRunner<T> {
    public record Limits(String version, int requests, int rounds, int calls, int seconds, int input) {
        public Limits {
            if (version == null || requests < 1 || requests > 8 || rounds < 0 || rounds >= requests
                    || calls < rounds || calls > 16 || seconds < 1 || seconds > 90 || input < 1 || input > 12000)
                throw new IllegalArgumentException("运行配置无效");
        }
        public static final Limits SINGLE = new Limits("single-1", 1, 0, 0, 45, 6000);
        public static final Limits DEFAULT = new Limits("react-1", 4, 3, 6, 45, 6000);
    }
    public record Call(String id, String name, String arguments) {}
    public record Evidence(String result, String conclusion, String description) {}
    public record Exchange(List<Call> calls, List<String> results) {}
    public record Usage(int prompt, int output, Integer hit, Integer miss) {}
    public record Reply(String content, List<Call> calls, Usage usage) {}
    public record Request(List<String> summaries, List<Exchange> history, boolean tools,
                          boolean correction, int attempt, long deadline) {}
    public record Event(String taskId, int attempt, int sequence, String type, String text) {}

    public interface Model {
        /** An application foreground lease, independent of data access and cancellation. */
        default boolean foreground() { return true; }
        int estimate(Request request);
        Reply complete(Request request, Runnable guard, Consumer<String> delta);
        void cancel();
    }
    public interface Tools {
        /** Validate without reading any protected facts. */
        void validate(Call call);
        Evidence read(Call call);
        /** Only fixed, non-sensitive references in the current tool scope may cross runs. */
        default boolean recoveryTag(String summary) { return false; }
        /** Canonical identity of an already validated query, for cache and progress detection. */
        default String queryKey(Call call) { return call.name + "\n" + call.arguments; }
    }
    public interface Clock {
        long now();
        void pause(int ms) throws InterruptedException;
    }
    public interface Store {
        /** Atomic synchronous write. Null clears the checkpoint. */
        void save(Checkpoint state);
    }
    public interface Decoder<T> { T decode(String text); }
    public static final class TransientFailure extends RuntimeException {}
    public static final class Background extends IllegalStateException {
        public Background() { super("应用已离开前台，本次运行中断，请主动继续或重新发起"); }
    }
    public static final class Invalid extends IllegalArgumentException {
        public Invalid() { super("回复格式或约束不符合要求，请手动编辑或重试"); }
    }
    /** A wire-safe checkpoint. No credentials, conversation, tool arguments or unconfirmed preferences. */
    public static final class Checkpoint {
        public String binding, configuration, route;
        public long startedAt, deadline;
        public int requests, calls, rounds, completedRounds, compactions, sequence, unknownUsage;
        public int promptTokens, completionTokens, cacheHitTokens, cacheMissTokens, cacheSamples;
        public boolean retried, corrected, correctionPending;
        public List<String> summaries = new ArrayList<>();
        public Set<String> usedCallIds = new HashSet<>();
        // Only a settled training-assist pause grants one continuation in this ViewModel.
        // Diagnostics, ordinary checkpoints and serialized copies carry no such permission.
        transient List<?> pausedState;
    }
    private final String taskId;
    private final Limits limits;
    private final Model model;
    private final Tools tools;
    private final Clock clock;
    private final Store store;
    private final BooleanSupplier valid;
    private final Consumer<Event> listener;
    private final Checkpoint state;
    private final boolean resumed;
    private final boolean structured;
    private final List<Exchange> history = new ArrayList<>();
    private List<String> prefix = Collections.emptyList();
    private final Map<String,Evidence> cache = new HashMap<>();
    private final Set<String> ids = new HashSet<>();
    private volatile boolean cancelled, finished;
    private volatile int streaming;
    private boolean used, interruptedInBackground;

    public AgentRunner(String taskId, String binding, Limits limits, Model model, Tools tools,
                       Clock clock, Store store, BooleanSupplier valid, Consumer<Event> listener,
                       Checkpoint checkpoint) {
        this(taskId, binding, limits, model, tools, clock, store, valid, listener, checkpoint, false);
    }

    /** Structured assistance never emits partial JSON or restores a model/tool transcript. */
    AgentRunner(String taskId, String binding, Limits limits, Model model, Tools tools,
                Clock clock, Store store, BooleanSupplier valid, Consumer<Event> listener,
                Checkpoint checkpoint, boolean structured) {
        this.structured = structured;
        this.taskId = taskId;
        this.limits = limits;
        this.model = model;
        this.tools = tools;
        this.clock = clock;
        this.store = store;
        this.valid = valid;
        this.listener = listener;
        resumed = checkpoint != null;
        state = resumed ? checkpoint : new Checkpoint();
        if (resumed) {
            if (!binding.equals(state.binding) || !limits.toString().equals(state.configuration)
                    || state.completedRounds < 1 || state.completedRounds > state.rounds
                    || state.rounds > limits.rounds || state.calls < state.rounds || state.calls > limits.calls
                    || state.requests < state.rounds || state.requests >= limits.requests
                    || state.deadline != state.startedAt + limits.seconds * 1000L
                    || clock.now() < state.startedAt || state.summaries == null
                    || (!structured && state.summaries.isEmpty())
                    || state.summaries.size() > state.calls
                    || state.usedCallIds == null || state.usedCallIds.size() != state.calls
                    || state.unknownUsage < 0 || state.unknownUsage > state.requests
                    || state.promptTokens < 0 || state.completionTokens < 0)
                throw new IllegalStateException("运行记录已失效，请重新发起");
            prefix = freeze(state.summaries);
            ids.addAll(state.usedCallIds);
        } else {
            state.binding = binding;
            state.configuration = limits.toString();
            state.startedAt = clock.now();
            state.deadline = state.startedAt + limits.seconds * 1000L;
        }
    }

    public void cancel() {
        cancelled = true;
        model.cancel();
    }
    public Checkpoint stats() { return state; }
    boolean interruptedInBackground() { return interruptedInBackground; }
    private static <E> List<E> freeze(List<E> source) {
        return Collections.unmodifiableList(new ArrayList<>(source));
    }
    private void guard() {
        if (cancelled || finished || Thread.currentThread().isInterrupted())
            throw new IllegalStateException("本次操作已取消");
        if (!valid.getAsBoolean()) throw new IllegalStateException("授权或数据已变化，请重新发起");
        long now = clock.now();
        if (now >= state.deadline || now < state.startedAt)
            throw new IllegalStateException("本次请求已超时，请重新发起");
    }
    /** In-flight bytes may settle under the original guard. Every new action needs the same
     * foreground lease, even if the user returned during a backoff or a tool read. */
    private void boundary() {
        guard();
        if (!model.foreground()) throw new Background();
    }
    private void emit(String type, String text) {
        guard();
        listener.accept(new Event(taskId, state.requests, ++state.sequence, type, text));
    }
    private void save() {
        guard();
        store.save(state);
        guard();
    }

    private Request request(boolean toolsOpen) {
        return new Request(prefix, freeze(history), toolsOpen, state.correctionPending,
                state.requests + 1, state.deadline);
    }
    private Request prepare() {
        boolean open = state.requests + 1 < limits.requests && state.calls < limits.calls
                && state.rounds < limits.rounds;
        Request request = request(open);
        int before = model.estimate(request);
        if (before <= limits.input) return request;
        if (!history.isEmpty()) {
            emit("context.compaction.started", "预计输入 " + before + " token，保留任务、授权与已核实结论");
            prefix = freeze(state.summaries);
            history.clear();
            state.compactions++;
            request = request(open);
            int after = model.estimate(request);
            emit("context.compaction.finished", "本地估算 " + before + " → " + after + " token");
            if (after <= limits.input) return request;
        }
        throw new IllegalStateException("所需输入超过本次上限，请缩小任务范围");
    }

    public T run(Decoder<T> decoder) {
        synchronized (this) {
            if (used) throw new IllegalStateException("运行已结束");
            used = true;
        }
        try {
            boundary();
            if (resumed) emit("context.resumed", "已复核授权与数据版本，继续上次查询");
            while (state.requests < limits.requests) {
                boundary();
                Request request = prepare();
                boundary();
                state.requests++;
                state.unknownUsage++;
                save(); // Preserve spending even if the process dies before receiving any bytes.
                emit("model.started", "第 " + state.requests + " 次请求 · " +
                        (request.tools ? "允许限定查询" : "仅回答"));
                Reply reply;
                streaming = request.attempt;
                try {
                    boundary();
                    reply = model.complete(request, this::guard, fragment -> {
                        if (!structured && !cancelled && !finished && streaming == request.attempt)
                            emit("answer.delta", fragment);
                    });
                } catch (TransientFailure failure) {
                    boundary();
                    if (state.retried || state.requests >= limits.requests)
                        throw new IllegalStateException("网络或服务暂不可用，请稍后重试");
                    state.retried = true;
                    save();
                    emit("model.retry", "连接中断，稍后重试一次");
                    boundary();
                    try { clock.pause(400); }
                    catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("已取消");
                    }
                    continue;
                } finally {
                    streaming = 0;
                }
                guard();
                usage(reply.usage);
                boundary();
                try {
                    if (reply.calls.isEmpty()) {
                        if (reply.content == null || reply.content.trim().isEmpty()) throw new Invalid();
                        T result = decoder.decode(reply.content);
                        boundary();
                        return result;
                    }
                    if (!request.tools) throw new IllegalStateException("已达到工具预算，无法继续查询");
                    if (structured && reply.content != null && !reply.content.isBlank()) throw new Invalid();
                    round(freeze(reply.calls));
                    state.correctionPending = false;
                } catch (Invalid invalid) {
                    boundary();
                    if (state.corrected || state.requests >= limits.requests) throw invalid;
                    state.corrected = state.correctionPending = true;
                    save();
                    emit("model.correct", "未采用无效回复，尝试修正一次");
                }
            }
            throw new IllegalStateException("请求次数已达上限");
        } catch (Background background) {
            guard();
            interruptedInBackground = true;
            throw background;
        } finally {
            finished = true;
            cache.clear();
            history.clear();
            if (structured) {
                state.summaries.clear();
                prefix = Collections.emptyList();
            }
            // Legacy planning has a persisted host checkpoint. Structured assistance issues a
            // one-use, in-memory continuation in AssistCoordinator after this callback.
            if (!structured && interruptedInBackground && !cancelled && state.completedRounds > 0
                    && state.requests < limits.requests && !state.summaries.isEmpty()) store.save(state);
            else store.save(null);
        }
    }
    private void round(List<Call> calls) {
        if (calls.size() > limits.calls - state.calls)
            throw new IllegalStateException("本轮查询超过剩余额度");
        Set<String> batch = new HashSet<>();
        List<String> queries = new ArrayList<>(calls.size());
        boolean newQuery = false;
        for (Call call : calls) {
            boundary();
            if (call == null || call.id == null || !call.id.matches("[A-Za-z0-9_-]{1,128}"))
                throw new Invalid();
            String key = structured ? AssistCoordinator.token(call.id) : call.id;
            if (ids.contains(key) || !batch.add(key)) throw new Invalid();
            tools.validate(call);
            String query = tools.queryKey(call);
            queries.add(query);
            if (!cache.containsKey(query)) newQuery = true;
        }
        if (structured && !newQuery)
            throw new IllegalStateException("没有新的查询条件，已停止重复查询");
        boundary();
        ids.addAll(batch);
        state.usedCallIds.addAll(batch);
        state.rounds++;
        state.calls += calls.size();
        save();
        List<String> results = new ArrayList<>(), summaries = new ArrayList<>();
        for (Call call : calls) {
            boundary();
            String label = toolLabel(call.name);
            emit("tool.started", label);
            String key = queries.get(results.size());
            boolean reuse = cache.containsKey(key);
            boundary();
            Evidence evidence = reuse ? cache.get(key) : tools.read(call);
            guard();
            cache.put(key, evidence);
            results.add(evidence.result);
            if (!structured || evidence.conclusion != null && evidence.conclusion.length() <= 80
                    && tools.recoveryTag(evidence.conclusion)) summaries.add(evidence.conclusion);
            emit("tool.finished", label + " · " + displayEvidence(label,evidence.description)
                    + (reuse ? "（复用）" : ""));
        }
        history.add(new Exchange(freeze(calls), freeze(results)));
        state.summaries.addAll(summaries);
        state.completedRounds++;
        save();
    }
    private static String toolLabel(String name) {
        return switch (name) {
            case "training_overview", "entry_history", "get_day_plan", "get_recent_training",
                    "get_body_summary", "search_exercises", "validate_plan_draft" -> name;
            default -> "限定查询";
        };
    }
    private static String displayEvidence(String label, String description) {
        if (description == null || description.length() > 80) return "已核对";
        return switch (label) {
            case "get_day_plan" -> description.matches("已读取目标日计划，动作数 [0-9]{1,3}") ? description : "已读取目标日计划";
            case "get_recent_training" -> "已核对近期记录";
            case "get_body_summary" -> "已查本次授权的最近体重";
            case "search_exercises" -> description.matches("匹配 [0-5] 个动作") ? description : "已查询动作库";
            case "validate_plan_draft" -> description.matches("本地校验通过，预计 [0-9]{1,10} 秒")
                    ? description : "草案未通过校验";
            case "training_overview" -> description.matches("近 28 天 · [0-9]{1,10} 场有效训练，[0-9]{1,10} 个工作组")
                    ? description : "已汇总近 28 天训练";
            case "entry_history" -> description.matches("近 28 天 · [0-4] 场可比训练")
                    ? description : "已核对同口径动作实绩";
            default -> "已核对";
        };
    }
    private void usage(Usage u) {
        if (u == null) { emit("usage", "本次用量未知"); return; }
        state.unknownUsage--;
        state.promptTokens += u.prompt;
        state.completionTokens += u.output;
        if (u.hit != null && u.miss != null && u.hit >= 0 && u.miss >= 0) {
            state.cacheSamples++;
            state.cacheHitTokens += u.hit;
            state.cacheMissTokens += u.miss;
        }
        emit("usage", "实际输入 " + u.prompt + " · 输出 " + u.output + " · 缓存命中 "
                + (u.hit == null ? "未知" : u.hit) + " · 未命中 " + (u.miss == null ? "未知" : u.miss));
    }
}
