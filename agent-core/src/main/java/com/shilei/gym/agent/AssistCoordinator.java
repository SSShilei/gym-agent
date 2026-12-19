package com.shilei.gym.agent;

import com.shilei.gym.agent.AgentRunner.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * One authorized assistance turn. The host binds a frozen projection (scope, versions, date
 * and references) before starting. An answer to a question is a new user-authorized turn.
 * A pause retains only an interrupted run's spend, original deadline and safe tool tags.
 */
public final class AssistCoordinator {
    public enum Phase { READY, RUNNING, WAITING, PREVIEW, COMPLETE, PAUSED, CANCELLED, FAILED }

    private static final String ROUTE = "assist-1";
    private final AgentRunner<AssistDecision> runner;
    private final BooleanSupplier valid;
    private final Clock clock;
    private final Tools tools;
    private final Store store;
    private volatile Phase phase = Phase.READY;
    private volatile Checkpoint latest;
    private boolean closed;
    private Checkpoint paused;

    public AssistCoordinator(String id, String binding, boolean multi, Model model, Tools tools,
                             Clock clock, Store store, BooleanSupplier valid, Consumer<Event> listener,
                             Checkpoint checkpoint) {
        if (id == null || id.isBlank() || binding == null || binding.isBlank())
            throw new IllegalArgumentException("缺少任务或范围");
        this.valid = valid;
        this.clock = clock;
        this.tools = tools;
        this.store = store;
        Limits limits = multi ? Limits.DEFAULT : Limits.SINGLE;
        String scope = token(ROUTE + "/" + id.length() + "/" + id + binding);
        if (checkpoint != null) {
            if (!ROUTE.equals(checkpoint.route) || !scope.equals(checkpoint.binding)
                    || !limits.toString().equals(checkpoint.configuration)
                    || checkpoint.summaries == null || checkpoint.usedCallIds == null
                    || checkpoint.usedCallIds.size() > limits.calls()
                    || checkpoint.summaries.size() > limits.calls()
                    || checkpoint.sequence < 0 || checkpoint.compactions < 0
                    || checkpoint.compactions > checkpoint.completedRounds
                    || checkpoint.cacheSamples < 0 || checkpoint.cacheSamples > checkpoint.requests
                    || checkpoint.cacheSamples > checkpoint.requests - checkpoint.unknownUsage
                    || checkpoint.cacheHitTokens < 0 || checkpoint.cacheMissTokens < 0
                    || checkpoint.correctionPending && !checkpoint.corrected
                    || checkpoint.requests < checkpoint.rounds + (checkpoint.retried ? 1 : 0)
                            + (checkpoint.corrected ? 1 : 0)
                    || checkpoint.deadline <= clock.now()
                    || checkpoint.usedCallIds.stream().anyMatch(key -> key == null || !key.matches("[0-9a-f]{64}"))
                    || checkpoint.summaries.stream().anyMatch(tag -> !safe(tag)))
                throw new IllegalStateException("运行或授权范围已变化，请重新发起");
            synchronized (checkpoint) {
                // Never spend a stale intermediate save or fork one paused budget into two runs.
                if (checkpoint.pausedState == null || !checkpoint.pausedState.equals(frozen(checkpoint)))
                    throw new IllegalStateException("暂停记录已变化或使用过，请重新发起");
                latest = snapshot(checkpoint);
                checkpoint.pausedState = null;
            }
        }
        runner = new AgentRunner<>(id, scope, limits, model, tools, clock, this::save,
                () -> phase == Phase.RUNNING && valid.getAsBoolean(), listener,
                latest == null ? null : snapshot(latest), true);
        latest = snapshot(runner.stats());
    }

    public Phase phase() { return phase; }
    public Checkpoint stats() {
        Checkpoint result = snapshot(latest);
        // Only the host's store may supply a resumable checkpoint. Counters aren't a continuation.
        result.route = null;
        return result;
    }

    public AssistDecision run(Decoder<AssistDecision> decoder) {
        synchronized (this) {
            if (phase != Phase.READY) throw new IllegalStateException("本次任务已处理");
            phase = Phase.RUNNING;
        }
        try {
            AssistDecision decision = runner.run(text -> {
                AssistDecision result = decoder.decode(text);
                if (result == null) throw new Invalid();
                return result;
            });
            boolean authorized = valid.getAsBoolean();
            synchronized (this) {
                if (phase != Phase.RUNNING || !authorized || !inTime())
                    throw new IllegalStateException("本次任务已失效");
                phase = switch (decision.kind()) {
                    case QUESTION -> Phase.WAITING;
                    case SELECT, EDIT, SHORTEN, WEEK, PREVIOUS, RETRY -> Phase.PREVIEW;
                    default -> Phase.COMPLETE;
                };
            }
            return decision;
        } finally {
            synchronized (this) {
                if (phase == Phase.RUNNING) phase = Phase.FAILED;
            }
        }
    }

    /** A pause is possible only after at least one complete round and before the final request. */
    public boolean pause() {
        synchronized (this) {
            if (phase != Phase.RUNNING || closed || latest.completedRounds < 1
                    || latest.requests >= Limits.DEFAULT.requests() || !inTime()) return false;
            phase = Phase.PAUSED;
        }
        runner.cancel();
        return true;
    }

    public void cancel() {
        synchronized (this) {
            if (phase == Phase.PAUSED) {
                phase = Phase.CANCELLED;
                // The paused request is already cancelled. Never clear a newer continuation.
                if (paused != null) synchronized (paused) {
                    if (paused.pausedState != null) {
                        paused.pausedState = null;
                        store.save(null);
                    }
                }
                return;
            }
            if (phase != Phase.READY && phase != Phase.RUNNING) return;
            phase = Phase.CANCELLED;
        }
        runner.cancel();
    }

    private boolean inTime() {
        long now = clock.now();
        return now >= latest.startedAt && now < latest.deadline;
    }

    private boolean verifiedPause() {
        if (phase != Phase.PAUSED) return false;
        try {
            // Checking the source version may itself block or fail while the database changes.
            return valid.getAsBoolean() && inTime();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private void save(Checkpoint state) {
        if (state != null) {
            latest = snapshot(state);
            store.save(snapshot(latest));
        } else {
            // AgentRunner clears its buffers on exit. Retain only completed, allowlisted tags,
            // while accounting for a request interrupted after its last persisted checkpoint.
            synchronized (this) {
                closed = true;
                if (phase == Phase.RUNNING && runner.interruptedInBackground()
                        && runner.stats().completedRounds > 0) phase = Phase.PAUSED;
            }
            Checkpoint completed = latest;
            latest = snapshot(runner.stats());
            boolean validPause = verifiedPause();
            synchronized (this) {
                if (phase == Phase.PAUSED && validPause && latest.requests < Limits.DEFAULT.requests()) {
                    paused = snapshot(latest);
                    paused.summaries.addAll(completed.summaries);
                    paused.pausedState = frozen(paused);
                    store.save(paused);
                } else {
                    if (phase == Phase.PAUSED) phase = Phase.FAILED;
                    store.save(null);
                }
            }
        }
    }

    private static List<?> frozen(Checkpoint c) {
        return List.of(c.binding, c.configuration, c.startedAt, c.deadline, c.requests, c.calls, c.rounds,
                c.completedRounds, c.compactions, c.sequence, c.unknownUsage, c.promptTokens, c.completionTokens,
                c.cacheHitTokens, c.cacheMissTokens, c.cacheSamples, c.retried, c.corrected, c.correctionPending,
                Set.copyOf(c.usedCallIds), List.copyOf(c.summaries));
    }

    private boolean safe(String tag) {
        return tag != null && tag.length() <= 80 && tools != null && tools.recoveryTag(tag);
    }

    /** A store or UI cannot change the runner's budget by mutating a returned checkpoint. */
    private Checkpoint snapshot(Checkpoint c) {
        Checkpoint copy = new Checkpoint();
        copy.binding = c.binding;
        copy.configuration = c.configuration;
        copy.route = ROUTE;
        copy.startedAt = c.startedAt;
        copy.deadline = c.deadline;
        copy.requests = c.requests;
        copy.calls = c.calls;
        copy.rounds = c.rounds;
        copy.completedRounds = c.completedRounds;
        copy.compactions = c.compactions;
        copy.sequence = c.sequence;
        copy.unknownUsage = c.unknownUsage;
        copy.promptTokens = c.promptTokens;
        copy.completionTokens = c.completionTokens;
        copy.cacheHitTokens = c.cacheHitTokens;
        copy.cacheMissTokens = c.cacheMissTokens;
        copy.cacheSamples = c.cacheSamples;
        copy.retried = c.retried;
        copy.corrected = c.corrected;
        copy.correctionPending = c.correctionPending;
        copy.usedCallIds.addAll(c.usedCallIds);
        for (String tag : c.summaries) if (safe(tag)) copy.summaries.add(tag);
        return copy;
    }

    // Never put model-controlled call IDs or the original authorization binding in storage.
    static String token(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : bytes) hex.append(Character.forDigit((b >>> 4) & 15, 16))
                    .append(Character.forDigit(b & 15, 16));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
