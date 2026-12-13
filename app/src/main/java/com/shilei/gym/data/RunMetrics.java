package com.shilei.gym.data;

import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.nutrition.VisionClient;

/** Closed diagnostic schema. Never copy requests, prompt strings, responses or identifiers. */
public final class RunMetrics {
    public enum Operation { PLAN, REACT, REVIEW, PHOTO, DIALOGUE }
    public enum Outcome { DRAFT, QUESTION, INFEASIBLE, COMPLETED, CANCELLED, FAILED, TIMEOUT }
    public Operation operation;
    public Outcome outcome = Outcome.FAILED;
    public int protocol = 1, promptRevision = 1, budgetRevision = 1;
    public int requests, tools, compactions, candidates, unknownUsage;
    public int input, output, hit, miss;
    public int round, before, after, cacheSamples;
    public boolean compressed;
    public long firstMillis = -1;
    public boolean resumed;
    public long elapsedMillis;
    public RunMetrics(Operation operation) { this.operation = operation; }

    public void collect(AgentRunner.Checkpoint c) {
        if (c == null) return;
        requests = c.requests;
        tools = c.calls;
        compactions = c.compactions;
        input = c.promptTokens;
        output = c.completionTokens;
        cacheSamples = c.cacheSamples;
        hit = c.cacheHitTokens;
        miss = c.cacheMissTokens;
        unknownUsage = c.unknownUsage;
    }
    public void collectPhoto(VisionClient.Usage u) {
        if (u == null || u.input() == null || u.output() == null) {
            unknownUsage = requests;
            return;
        }
        input = u.input();
        output = u.output();
        if (u.hit() != null) hit = u.hit();
        if (u.miss() != null) miss = u.miss();
    }
}
