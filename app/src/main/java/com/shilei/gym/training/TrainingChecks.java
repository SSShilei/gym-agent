package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Shared constraints for manual plans, coach previews and backup validation. */
final class TrainingChecks {
    private TrainingChecks() {}

    static final int MAX_ENTRIES = 100;
    static final int MAX_SETS = 100;
    private static final int MAX_GRAMS = 5_000_000;

    static void check(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }

    private static void text(String value, int limit) {
        check(value != null && !value.trim().isEmpty() && value.length() <= limit, "名称或标识为空或过长");
    }

    static void item(Item item, Set<String> ids) {
        text(item.id, 128);
        check(item.id.matches("[A-Za-z0-9_-]{1,100}") && item.revision > 0 && item.revision < Long.MAX_VALUE,
                "记录标识或版本无效");
        check(ids.add(item.id), "记录标识重复");
    }

    static void checkDay(String day) {
        try {
            check(day != null && day.length() == 10 && LocalDate.parse(day).getYear() > 0, "日期无效");
        } catch (java.time.DateTimeException invalid) {
            throw new IllegalArgumentException("日期无效");
        }
    }

    static Gear gear(Profile p, String name) {
        for (Gear g : p.gear) if (g.name.equals(name)) return g;
        throw new IllegalArgumentException("缺少器械配置");
    }

    static boolean available(Profile p, String name) {
        for (Gear g : p.gear) if (g.name.equals(name)) return g.enabled;
        return false; // Older venues or session snapshots may not know a newly added piece of equipment.
    }

    static void checkFrozen(Session session, String name) {
        check(session.frozenProfile == null || available(session.frozenProfile, name),
                "开练时此器械不可用，请选择其他动作");
    }

    static void checkProfile(Profile p) {
        item(p, new HashSet<>());
        check(p.secondsPerRep >= 1 && p.secondsPerRep <= 60, "每次用时应为 1 至 60 秒");
        check(p.switchSeconds >= 0 && p.switchSeconds <= 3600, "换器械时间应为 0 至 3600 秒");
        check(p.warmupPercent.size() <= 10, "热身比例最多 10 项");
        for (int pct : p.warmupPercent) check(pct > 0 && pct < 100, "热身比例应为 1 至 99");
        check(p.gear.size() <= 200, "器械数量过多");
        Set<String> names = new HashSet<>();
        for (Gear g : p.gear) {
            text(g.name, 64);
            check(names.add(g.name), "器械名称重复");
            check(g.minGrams >= 0 && g.minGrams <= MAX_GRAMS &&
                    g.stepGrams >= 0 && g.stepGrams <= MAX_GRAMS, "器械最小值或步进无效");
            check(g.levels.size() <= 1000, "档位过多");
            GearWeights.validate(g);
            for (int level : g.levels) check(level >= 0 && level <= MAX_GRAMS, "器械档位无效");
        }
    }

    static void checkExercise(Exercise e, Profile p) {
        item(e, new HashSet<>());
        text(e.name, 100);
        text(e.muscle, 64);
        gear(p, e.equipment);
        check(e.load != null && e.aliases != null && e.aliases.length() <= 256
                && e.instructions != null && e.instructions.length() <= 2000, "请检查动作计量、别名及说明");
    }

    static void checkValues(Entry e, Integer grams, Integer count) {
        check(grams == null || e.load != Load.BODY && grams >= 0 && grams <= MAX_GRAMS,
                e.load == Load.BODY ? "自重动作无需填写负荷" : "重量应为 0 至 5000 千克");
        check(count != null && count > 0 && count <= (e.timed ? 86400 : 10000),
                e.timed ? "时长应为 1 至 86400 秒" : "次数应为 1 至 10000");
    }

    static void checkEffort(String scale, Integer half) {
        if (scale == null && half == null) return;
        check(half != null && ("RIR".equals(scale) && half >= 0 && half <= 11 && (half % 2 == 0 || half == 11)
                || "RPE".equals(scale) && half >= 2 && half <= 20), "请检查 RIR 或 RPE 取值");
    }

    static void checkRow(Entry e, SetRow r, boolean actual) {
        checkValues(e, r.grams, r.count);
        if (r.minCount != null || r.maxCount != null) {
            check(r.minCount != null && r.maxCount != null && r.minCount > 0 && r.minCount <= r.maxCount
                    && r.maxCount <= (e.timed ? 86400 : 10000), "目标区间无效");
        }
        checkEffort(r.effortScale, r.effortHalf);
        check(r.effortScale == null || r.status == Status.DONE && !r.warmup, "用力程度只适用于完成的工作组");
        check(r.withdrawn == null || actual && r.status == Status.SKIPPED && r.withdrawn, "撤下标记无效");
        check(r.note == null || actual && r.note.length() <= 500, "组备注无效");
        check(r.dropId == null || !r.warmup && r.dropId.matches("[a-zA-Z0-9_-]{1,100}"), "递减组标识无效");
        check(r.restSeconds >= 0 && r.restSeconds <= 3600, "休息应为 0 至 3600 秒");
        check(r.status != null && (actual || r.status == Status.PENDING && r.sourceId == null), "组状态无效");
        check(!r.automatic || r.warmup, "只有热身组可自动生成");
        if (r.status == Status.DONE) {
            check(r.completedAt > 0, "缺少完成时间");
            checkValues(e, r.actualGrams, r.actualCount);
        } else {
            check(r.completedAt == 0 && r.actualGrams == null && r.actualCount == null, "未完成组不能包含实绩");
        }
    }

    private static void checkEntry(Entry e, boolean actual, Set<String> ids) {
        item(e, ids);
        check(e.id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"),
                "动作条目标识无效");
        checkEffort(e.targetScale, e.targetHalf);
        check(e.progression == null || e.progression.matches("off|linear|double"), "进阶规则无效");
        if (e.slotId != null) text(e.slotId, 128);
        if (e.supersetId != null) text(e.supersetId, 100);
        if (e.alternatives != null) {
            check(e.alternatives.size() <= 100, "备选动作过多");
            for (String id : e.alternatives) text(id, 100);
        }
        text(e.exerciseId, 128);
        text(e.name, 100);
        text(e.equipment, 64);
        check(e.load != null && !e.sets.isEmpty() && e.sets.size() <= MAX_SETS, "请检查动作计量或组数");
        boolean work = false;
        for (SetRow r : e.sets) {
            item(r, ids);
            checkRow(e, r, actual);
            if (!r.warmup) work = true;
        }
        check(actual || work && e.sourceId == null, "每个计划动作至少需要一个工作组");
    }

    private static void checkPlanShape(Plan plan, Set<String> ids) {
        item(plan, ids);
        checkDay(plan.day);
        text(plan.source, 64);
        if (plan.title != null) text(plan.title, 100);
        if (plan.templateId != null) text(plan.templateId, 100);
        if (plan.scheduleId != null) text(plan.scheduleId, 100);
        if (plan.rotationSlotId != null) text(plan.rotationSlotId, 100);
        if (plan.venueId != null) text(plan.venueId, 100);
        check(!plan.entries.isEmpty() && plan.entries.size() <= MAX_ENTRIES, "每份计划应包含 1 至 100 个动作");
        int total = 0;
        for (Entry e : plan.entries) {
            checkEntry(e, false, ids);
            total += e.sets.size();
        }
        check(total <= 500, "每份计划的热身和工作组合计最多 500 组");
    }

    static void checkPlan(State s, Plan plan, boolean requireEnabled, Set<String> ids) {
        checkPlanShape(plan, ids);
        List<Exercise> library = Training.exercises(s);
        Profile p = Training.profile(s);
        for (Entry e : plan.entries) {
            Exercise ref = State.require(library, e.exerciseId);
            check(!requireEnabled || ref.enabled && available(p, e.equipment), "请替换已停用的动作或器械");
            check(ref.load == e.load && ref.timed == e.timed && ref.equipment.equals(e.equipment),
                    "动作的计量或器械与动作库不一致");
        }
    }

    private static void checkCompleted(Session w, Set<String> ids) {
        item(w, ids);
        check(w.phase == Phase.COMPLETED && w.rest == null, "备份只允许已完成训练");
        checkDay(w.day);
        check(w.note == null || w.note.length() <= 500, "场次备注无效");
        if (w.frozenProfile != null) checkProfile(w.frozenProfile);
        check(w.startedAt > 0 && w.endedAt > 0 && w.day.equals(Instant.ofEpochMilli(w.startedAt)
                .atZone(ZoneId.of(w.zone)).toLocalDate().toString()), "场次日期或时区错误");
        // Each historical snapshot is self-contained and may repeat across sessions.
        checkPlanShape(w.snapshot, new HashSet<>());
        check(!w.entries.isEmpty() && w.entries.size() <= MAX_ENTRIES, "实训动作数量无效");
        Set<String> sourceSets = new HashSet<>();
        boolean done = false;
        for (Entry e : w.entries) {
            checkEntry(e, true, ids);
            Entry source = e.sourceId == null ? null : State.require(w.snapshot.entries, e.sourceId);
            for (SetRow row : e.sets) {
                if (row.sourceId != null) {
                    check(source != null && sourceSets.add(row.sourceId), "来源组重复或缺少来源条目");
                    SetRow origin = State.require(source.sets, row.sourceId);
                    check(origin.warmup == row.warmup, "训练组类别与来源不符");
                }
                check(row.status != Status.PENDING, "历史场次包含待做组");
                if (row.status == Status.DONE) done = true;
            }
        }
        check(done, "已完成训练缺少实绩");
    }

    static void checkBackup(State s) {
        Set<String> ids = new HashSet<>();
        check(s.profiles.size() <= 1, "器械配置重复");
        Profile p = Training.profile(s);
        checkProfile(p);
        if (!s.profiles.isEmpty()) item(p, ids);
        for (Exercise builtin : Catalog.builtIns()) {
            ids.add(builtin.id);
            gear(p, builtin.equipment);
        }
        for (Exercise e : s.exercises) {
            item(e, ids);
            checkExercise(e, p);
        }
        Set<String> dates = new HashSet<>();
        for (Plan plan : s.plans) {
            checkPlan(s, plan, false, ids);
            check(dates.add(plan.day), "计划日期重复");
        }
        for (Session w : s.sessions) checkCompleted(w, ids);
        Set<String> keys = new HashSet<>();
        for (Split d : s.splits) {
            item(d, keys);
            Splits.validate(s, d);
        }
        for (RestDay d : s.restDays) {
            item(d, ids);
            checkDay(d.day);
            check(dates.add(d.day), "同一天不能重复休息或排课");
        }
    }
}
