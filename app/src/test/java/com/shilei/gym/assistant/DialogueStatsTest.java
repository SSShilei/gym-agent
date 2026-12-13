package com.shilei.gym.assistant;

import com.shilei.gym.data.*;
import com.shilei.gym.agent.AgentRunner;
import static org.junit.Assert.*;
import org.junit.Test;

public class DialogueStatsTest {
    @Test public void absentUsageIsNeverPresentedAsFree() {
        DialogueStats summary=new DialogueStats();
        RunMetrics r=new RunMetrics(RunMetrics.Operation.DIALOGUE);
        r.requests=r.unknownUsage=1;
        r.outcome=RunMetrics.Outcome.COMPLETED;
        summary.add(r);
        assertTrue(summary.summary().contains("输入 未知 · 输出 未知 · 未命中 未知"));
    }
    @Test public void weightedCacheOnlyIncludesCompleteSamples() {
        State s=new State();
        for(int i=0;i<5;i++) {
            RunMetrics m=new RunMetrics(i==4?RunMetrics.Operation.REVIEW:RunMetrics.Operation.DIALOGUE);
            m.round=i+1;
            m.compressed=i==1;
            m.outcome=i==0?RunMetrics.Outcome.COMPLETED:RunMetrics.Outcome.FAILED;
            AgentRunner.Checkpoint c=new AgentRunner.Checkpoint();
            c.cacheSamples=i<2?1:0;
            c.cacheHitTokens=i==0?900:i==1?0:800;
            c.cacheMissTokens=100;
            c.requests=1;
            c.unknownUsage=i==3?1:0;
            m.collect(c);
            Models.Local row=new Models.Local();
            row.kind="metrics";
            row.payload=CoachTask.JSON.toJson(m);
            row.expiresAt=Long.MAX_VALUE;
            s.local.add(row);
        }
        String report=DialogueStats.describe(s);
        assertTrue(report,report.contains("完成 1/4"));
        assertTrue(report,report.contains("81.8%"));
        assertTrue(report,report.contains("缓存覆盖 2/4"));
        assertTrue(report,report.contains("用量未知 1 次"));
        assertTrue(report,report.contains("压缩首轮"));
        assertTrue(report,report.contains("缓存命中 不可用"));
    }
}
