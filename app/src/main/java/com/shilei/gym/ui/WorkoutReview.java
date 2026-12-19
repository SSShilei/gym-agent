package com.shilei.gym.ui;

import com.shilei.gym.data.Models.*;
import com.shilei.gym.stats.TrainingStats;
import java.math.BigDecimal;

/** Review uses performed work only. Loads with unlike meanings never share a capacity. */
final class WorkoutReview {
    private WorkoutReview() {}

    static int count(Entry e, Status status) {
        return (int)e.sets.stream().filter(r -> r.status==status).count();
    }

    static String counts(Entry e) {
        return "已记 "+count(e,Status.DONE)+" 组 · 待练 "+count(e,Status.PENDING)+" 组 · 跳过 "+count(e,Status.SKIPPED)+" 组";
    }

    static String summary(Entry e) {
        var volume = TrainingStats.volume(e);
        if (volume.seconds > 0) return "实际累计 "+volume.seconds+" 秒";
        if (volume.reps > 0) return "实际累计 "+volume.reps+" 次";
        if (volume.known == 0) return volume.missing == 0 ? "暂无工作组实绩" : "未填重量，实际容量未知";
        return (volume.missing > 0 ? "部分统计 · " : "") + TrainingPage.load(e.load)+"实际容量 "+
                BigDecimal.valueOf(volume.gramReps,3).stripTrailingZeros().toPlainString()+" kg·次";
    }

    static String skipped(Entry e) {
        StringBuilder result=new StringBuilder();
        for (int i=0;i<e.sets.size();i++) {
            SetRow row=e.sets.get(i);
            if (row.status==Status.PENDING) {
                if (result.length()>0) result.append("、");
                result.append("第 ").append(i+1).append(" 组");
                if (row.warmup) result.append("（热身）");
            }
        }
        return result.toString();
    }
}
