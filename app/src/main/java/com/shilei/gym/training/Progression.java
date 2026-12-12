package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.TrainingChecks.*;

import com.shilei.gym.data.State;
import java.util.*;

/** Generates a detached target. Never commits, mutates the template or stacks progress on a preview. */
public final class Progression {
    private Progression() {}

    public record Suggestion(Entry entry, String reason, String sessionId, boolean changed) {}

    private static String slot(Entry e) {
        return e.slotId != null ? e.slotId : (e.sourceId != null ? e.sourceId : e.id);
    }

    private static Suggestion keep(Entry e, String reason, String sessionId) {
        return new Suggestion(Training.copy(e, Entry.class), reason, sessionId, false);
    }

    private static List<SetRow> work(Entry e) {
        List<SetRow> rows = new ArrayList<>();
        for (SetRow row : e.sets) if (!row.warmup) rows.add(row);
        return rows;
    }

    public static Suggestion preview(State s, Entry target) {
        if (target.progression == null || target.progression.equals("off"))
            return keep(target, "沿用计划，未开启进阶", null);
        if (target.load == Load.ASSISTED) return keep(target, "助力动作请手动调整", null);
        for (Session w : Training.history(s)) {
            // V1 permitted warmup-only sessions. Keep them visible, but look past them for evidence.
            if (w.entries.stream().noneMatch(Progression::hasWork)) continue;
            Entry match = null;
            for (Entry actual : w.entries) {
                if (!slot(actual).equals(slot(target))) continue;
                if (match != null || !actual.exerciseId.equals(target.exerciseId) || actual.timed != target.timed
                        || actual.load != target.load) return keep(target, "动作替换或来源不唯一", w.id);
                match = actual;
            }
            if (match != null) return compare(s, target, match, w.id);
            if (w.snapshot != null) for (Entry original : w.snapshot.entries)
                if (slot(original).equals(slot(target))) return keep(target, "上次替换了该动作", w.id);
        }
        return keep(target, "还没有同一位置的可比实绩", null);
    }

    private static boolean hasWork(Entry e) {
        return e.sets.stream().anyMatch(row -> !row.warmup && row.status == Status.DONE);
    }

    /** Manual evidence can come from another slot, never another exercise or load type. */
    public static Suggestion fromHistory(State s, Entry target, String sessionId, String entryId) {
        Session session = State.require(s.sessions, sessionId);
        Entry actual = State.require(session.entries, entryId);
        check(session.phase == Phase.COMPLETED && target.exerciseId.equals(actual.exerciseId)
                && target.load == actual.load && target.timed == actual.timed, "实绩口径不符");
        if (!hasWork(actual)) return keep(target, "该动作没有已完成工作组", null);
        if (target.progression == null || target.progression.equals("off") || target.load == Load.ASSISTED)
            return preview(s, target);
        return compare(s, target, actual, sessionId);
    }

    private static Suggestion compare(State s, Entry target, Entry actual, String sessionId) {
        Entry result = Training.copy(target, Entry.class);
        List<SetRow> planned = work(result);
        List<SetRow> logged = work(actual);
        if (planned.isEmpty() || planned.size() != logged.size())
            return keep(target, "工作组数变化，请手动核对", sessionId);
        if (actual.supersetId != null || target.supersetId != null)
            return keep(target, "组合训练请手动调整", sessionId);
        boolean linear = "linear".equals(target.progression);
        boolean countsOnly = target.timed || target.load == Load.BODY;
        Integer weight = logged.get(0).actualGrams;
        boolean allUpper = true;
        boolean changed = false;
        checkEffort(target.targetScale, target.targetHalf);
        for (int i = 0; i < planned.size(); i++) {
            SetRow row = planned.get(i), log = logged.get(i);
            if (log.dropId != null || row.dropId != null)
                return keep(target, "递减组请手动调整", sessionId);
            if (log.status != Status.DONE || log.actualCount == null || !countsOnly && weight == null)
                return keep(target, "缺组或实绩不完整", sessionId);
            if (!Objects.equals(log.actualGrams, weight) || row.grams != null && !Objects.equals(row.grams, weight))
                return keep(target, "本次目标与实际重量档位不一致", sessionId);
            if (row.grams == null && weight != null) {
                row.grams = weight;
                changed = true;
            }
            if (target.targetScale != null) {
                if (!target.targetScale.equals(log.effortScale) || log.effortHalf == null)
                    return keep(target, "缺少同量表的用力记录", sessionId);
                if ("RIR".equals(target.targetScale) ? log.effortHalf < target.targetHalf
                        : log.effortHalf > target.targetHalf)
                    return keep(target, "未满足用力限制", sessionId);
            }
            int min = linear || row.minCount == null ? row.count : row.minCount;
            int max = linear || row.maxCount == null ? row.count : row.maxCount;
            if (log.actualCount < min) return keep(target, "尚未达到目标下限", sessionId);
            if (log.actualCount < max) allUpper = false;
            if (!linear) {
                int next = Math.max(row.count, Math.min(max, log.actualCount + 1));
                changed |= next != row.count;
                row.count = next;
            }
        }
        String reason;
        if (!allUpper) {
            reason = changed ? "保持重量，未达上限组增加一次" : "保持当前目标，继续达到区间上限";
        } else if (countsOnly) {
            for (int i = 0; i < planned.size(); i++) {
                SetRow row = planned.get(i);
                int next = Math.max(row.count, Math.min(target.timed ? 86400 : 10000, logged.get(i).actualCount + 1));
                changed |= next != row.count;
                row.count = next;
                if (row.maxCount != null) row.maxCount = Math.max(next, row.maxCount);
            }
            reason = target.timed ? "达标，增加一秒" : "自重达标，增加一次";
        } else {
            Integer next = Equipment.step(Equipment.reachable(s), target.equipment, weight, 1);
            if (next == null) return keep(target, "没有下一可达档位", sessionId);
            for (SetRow row : planned) {
                row.grams = next;
                if (!linear && row.minCount != null) row.count = row.minCount;
            }
            changed = true;
            reason = linear ? "全部达到固定目标，升至下一档" : "全部达到上限，升至下一档并回到区间下限";
        }
        if (changed) Training.warmup(s, result);
        return new Suggestion(result, reason, sessionId, changed);
    }
}
