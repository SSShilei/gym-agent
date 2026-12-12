package com.shilei.gym.agent;

import com.shilei.gym.agent.AgentRunner.Limits;
import java.util.*;

/** Versioned local policy. A model cannot select a tier, register a policy, or modify a live run. */
public final class RoutingPolicy {
    public enum Task { REVIEW, PLANNING, ALTERNATIVE_HISTORY }
    public record Rule(String version, Task task, Limits limits, String fallback) {}
    private final Map<String, Rule> catalog = new HashMap<>();
    private final Map<Task, Rule> current = new EnumMap<>(Task.class);

    public RoutingPolicy() {
        for (Task task : Task.values()) {
            Limits baseline = task == Task.ALTERNATIVE_HISTORY ? Limits.DEFAULT : Limits.SINGLE;
            Rule rule = new Rule(task.name() + "-1", task, baseline, null);
            catalog.put(rule.version, rule);
            current.put(task, rule);
        }
    }

    public synchronized Rule select(Task task) { return current.get(Objects.requireNonNull(task)); }

    /** Only the host may enable a pre-evaluated rule. Existing runners keep their immutable snapshot. */
    public synchronized void enable(Rule rule) {
        Rule previous = select(rule.task);
        if (rule.task == Task.REVIEW || rule.version == null || rule.version.trim().isEmpty()
                || rule.limits == null || catalog.containsKey(rule.version)
                || !previous.version.equals(rule.fallback))
            throw new IllegalArgumentException("运行策略版本或回退路径无效");
        catalog.put(rule.version, rule);
        current.put(rule.task, rule);
    }

    public synchronized void rollback(Task task) {
        Rule rule = select(task);
        if (rule.fallback != null) current.put(task, catalog.get(rule.fallback));
    }

    /** Checkpoint identities are resolved only via the host catalog, never via model data. */
    public synchronized Rule resolve(Task task, String version) {
        Rule rule = catalog.get(version);
        if (rule == null || rule.task != task) throw new IllegalStateException("原运行配置不可用，请重新发起");
        return rule;
    }
}
