package com.shilei.gym.coach;

import static com.shilei.gym.coach.Jsons.*;
import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.agent.RoutingPolicy;
import com.shilei.gym.agent.AgentRunner.*;
import com.shilei.gym.data.Models.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Single-use background operation. Ports provide read-only evidence scoped to this request. */
public final class Coach {
    public static final int DIALOGUE_QUESTION_CHARS = 1000;
    public record DialogueTurn(String question, String answer) {}

    public static final class Input {
        public String taskId, dataset, day, zone, version, instruction = "", context = "", checkpoint;
        public boolean review, react, allowWeight;
        // Absent for existing tasks, keeping their checkpoint fingerprints stable.
        public Boolean dialogue;
        public List<DialogueTurn> dialogueHistory;
        public String dialogueSummary;
        public List<Exercise> exercises = new ArrayList<>();
        public List<Preference> preferences = new ArrayList<>();
        public Plan plan;
    }
    public static int estimateDialogue(String model, String question, String summary, List<DialogueTurn> history) {
        Input probe = new Input();
        probe.dialogue = probe.review = true;
        probe.instruction = question;
        probe.dialogueSummary = summary;
        probe.dialogueHistory = history;
        return new DeepSeek("",model,new Contract(probe,null))
                .estimate(new Request(List.of(),List.of(),false,false,1,0));
    }
    public interface Ports {
        boolean valid();
        String recent(String exerciseId, int days);
        String weight();
        int validate(Plan plan);
        void save(String checkpoint);
        void event(String type, String text);
        default void usage(Checkpoint counters) {}
    }
    public static final class Result {
        public String kind, text;
        public Plan plan;
        public int seconds;
        public List<Preference> candidates = new ArrayList<>();
        public int promptTokens, completionTokens, cacheHitTokens, cacheMissTokens, unknownUsage, cacheSamples;
        public int requests, toolCalls, compactions;
    }
    private final String key, model;
    private final Model injected;
    private final RoutingPolicy routing;
    private final AtomicBoolean started = new AtomicBoolean();
    private volatile AgentRunner<Result> active;
    private volatile boolean cancelled;
    private static final Clock CLOCK = new Clock() {
        @Override public long now() { return System.currentTimeMillis(); }
        @Override public void pause(int ms) throws InterruptedException { Thread.sleep(ms); }
    };

    public Coach(String key, String model) {
        this(key, model, new RoutingPolicy());
    }
    public Coach(String key, String model, RoutingPolicy routing) {
        this.key = key;
        this.model = model;
        this.routing = routing;
        this.injected = null;
    }
    Coach(Model injected) {
        routing = new RoutingPolicy();
        this.injected = injected;
        model = "test";
        key = "";
    }
    public void cancel() {
        cancelled = true;
        AgentRunner<Result> runner = active;
        if (runner != null) runner.cancel();
    }
    public Result run(Input input, Ports ports) {
        if (!started.compareAndSet(false, true)) throw new IllegalStateException("请重新发起任务");
        if (cancelled || !ports.valid()) throw new IllegalStateException("本次授权已失效");
        try {
            Input in = GSON.fromJson(GSON.toJson(input), Input.class);
            check(in.taskId != null && in.version != null && in.zone != null && in.day != null && in.dataset != null);
            if (Boolean.TRUE.equals(in.dialogue)) {
                check(in.review && !in.react && !in.allowWeight && in.checkpoint == null
                        && in.exercises.isEmpty() && in.preferences.isEmpty() && in.plan == null
                        && in.instruction != null && !in.instruction.isBlank()
                        && in.instruction.length() <= DIALOGUE_QUESTION_CHARS
                        && in.dialogueHistory != null && in.context.isEmpty());
                for (DialogueTurn turn : in.dialogueHistory) {
                    check(turn != null && turn.question() != null && !turn.question().isBlank()
                            && turn.question().length() <= DIALOGUE_QUESTION_CHARS
                            && turn.answer() != null && !turn.answer().isBlank());
                }
                if (estimateDialogue(model,in.instruction,in.dialogueSummary,in.dialogueHistory)>Limits.SINGLE.input())
                    throw new IllegalStateException("问答超过输入预算，请缩小问题范围或新建会话");
            } else if (in.review && (in.context == null || in.context.trim().isEmpty()))
                throw new IllegalStateException("没有可复盘的训练");
            if (!in.review && in.exercises.isEmpty()) throw new IllegalStateException("请先选择可用动作");
            if (in.instruction == null || in.instruction.length() > 1000)
                throw new IllegalStateException("请将指令控制在 1000 字内");
            if (!in.review && in.instruction.matches("(?s).*(疼痛|痛感|受伤|扭伤|拉伤|不适|疼|损伤|康复|治疗|诊断).*"))
                throw new IllegalStateException("涉及疼痛或受伤，已停止自动排课，请咨询专业人士");
            Contract contract = new Contract(in, ports);
            DeepSeek wire = new DeepSeek(key, model, contract);
            Checkpoint checkpoint = in.checkpoint == null ? null
                    : GSON.fromJson(parse(in.checkpoint), Checkpoint.class);
            in.checkpoint = null;
            RoutingPolicy.Task task = in.review ? RoutingPolicy.Task.REVIEW : in.react
                    ? RoutingPolicy.Task.ALTERNATIVE_HISTORY : RoutingPolicy.Task.PLANNING;
            RoutingPolicy.Rule rule = checkpoint == null ? routing.select(task) : routing.resolve(task, checkpoint.route);
            String binding=fingerprint(in,model+"/"+rule.version());
            if (checkpoint!=null) {
                check(binding.equals(checkpoint.binding) && checkpoint.deadline>CLOCK.now());
                contract.recover(checkpoint);
            }
            AgentRunner<Result> runner = new AgentRunner<>(in.taskId, binding,
                    rule.limits(),
                    injected == null ? wire : injected, contract, CLOCK,
                    state -> {
                        if (state != null) state.route = rule.version();
                        ports.save(state == null ? null : GSON.toJson(state));
                    },
                    () -> !cancelled && ports.valid(), e -> ports.event(e.type(), e.text()), checkpoint);
            active = runner;
            if (cancelled) runner.cancel();
            Result result = runner.run(contract::decode);
            if (cancelled || !ports.valid()) throw new IllegalStateException("本次授权已失效");
            Checkpoint stats = runner.stats();
            result.requests = stats.requests;
            result.toolCalls = stats.calls;
            result.compactions = stats.compactions;
            result.promptTokens = stats.promptTokens;
            result.completionTokens = stats.completionTokens;
            result.cacheSamples = stats.cacheSamples;
            result.cacheHitTokens = stats.cacheHitTokens;
            result.cacheMissTokens = stats.cacheMissTokens;
            result.unknownUsage = stats.unknownUsage;
            if (!result.candidates.isEmpty()) ports.event("preference.proposed", "有长期偏好待单独确认");
            if (cancelled || !ports.valid()) throw new IllegalStateException("本次授权已失效");
            switch (result.kind) {
                case "draft" -> ports.event("draft.ready", "草案校验通过，请预览并确认");
                case "question" -> ports.event("question.ready", "请补充条件后再提交");
                default -> ports.event("run.completed", "本次查询结束");
            }
            if (cancelled || !ports.valid()) throw new IllegalStateException("本次授权已失效");
            return result;
        } catch (Invalid invalid) {
            throw new IllegalStateException(invalid.getMessage());
        } catch (IllegalStateException failure) {
            if (cancelled) throw new IllegalStateException("已取消");
            throw failure;
        } catch (RuntimeException failure) {
            throw new IllegalStateException("教练任务中断，请检查设置后重试");
        } finally {
            if (active != null) ports.usage(active.stats());
            active = null;
        }
    }
    private static String fingerprint(Input in, String model) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(("contract-1/" + model + "/" + GSON.toJson(in)).getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte b : hash) result.append(String.format(Locale.ROOT, "%02x", b));
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
