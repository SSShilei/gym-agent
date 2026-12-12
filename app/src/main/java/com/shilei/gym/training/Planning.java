package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.TrainingChecks.*;

import com.shilei.gym.data.State;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** A confirmed exception outranks a proposed rule. Preview methods never edit the store. */
public final class Planning {
    private Planning() {}

    private static Template sample(State s, String key, String name, int sets, int count, String... exercises) {
        Template t = new Template();
        t.id = "seed-" + key;
        t.name = name;
        Split blank = Splits.get(new State(), "free");
        for (String exercise : exercises) {
            Entry e = Splits.target(s, blank, exercise);
            e.sets.clear();
            e.slotId = t.id + "-" + t.entries.size();
            for (int i = 0; i < sets; i++) e.sets.add(Training.target(null, count, 90, false));
            t.entries.add(e);
        }
        return t;
    }

    public static List<Template> templates(State s) {
        List<Template> all = new ArrayList<>();
        for (String key : Splits.KEYS) if (!"free".equals(key))
            all.add(sample(s, key, Splits.title(key), 3, 10, Splits.recommended(key).toArray(new String[0])));
        all.add(sample(s, "upper", "上下肢 · 上肢", 3, 8, "dumbbell-bench", "cable-row", "shoulder-press"));
        all.add(sample(s, "lower", "上下肢 · 下肢", 3, 8, "squat", "hip-thrust", "leg-curl"));
        all.add(sample(s, "full", "全身入门", 2, 10, "air-squat", "push-up", "bridge", "dead-bug"));
        all.add(sample(s, "five", "力量 5×5", 5, 5, "squat", "bench-press", "barbell-row"));
        for (Template t : s.templates) all.add(Training.copy(t, Template.class));
        return all;
    }

    /** Make a target copy. Only the slot token survives for progress comparisons. */
    private static Entry targets(Entry source, boolean useActual) {
        Entry e = Training.copy(source, Entry.class);
        e.id = id();
        e.revision = 1;
        e.sourceId = null;
        if (e.slotId == null) e.slotId = source.sourceId == null ? source.id : source.sourceId;
        if (useActual) e.sets.removeIf(r -> r.warmup || r.status != Status.DONE);
        for (SetRow r : e.sets) {
            r.id = id();
            r.revision = 1;
            r.sourceId = r.note = r.effortScale = null;
            if (useActual) {
                r.grams = r.actualGrams;
                r.count = r.actualCount;
                r.minCount = r.maxCount = null;
            }
            r.actualGrams = r.actualCount = r.effortHalf = null;
            r.withdrawn = null;
            r.completedAt = 0;
            r.status = Status.PENDING;
        }
        return e;
    }

    public static Template fromPlan(Plan plan, String name) {
        Template result = new Template();
        result.name = name;
        result.venueId = plan.venueId;
        for (Entry e : plan.entries) result.entries.add(targets(e, false));
        return result;
    }

    public static Template fromSession(Session session, String name, boolean useActual) {
        Template result = new Template();
        result.name = name;
        result.venueId = session.snapshot.venueId;
        for (Entry e : session.entries) {
            Entry copy = targets(e, useActual);
            if (copy.sets.stream().anyMatch(r -> !r.warmup)) result.entries.add(copy);
        }
        check(!result.entries.isEmpty(), "没有可复制的工作组");
        return result;
    }

    private static <T extends Item> void update(List<T> list, T next) {
        for (int i = 0; i < list.size(); i++) {
            T current = list.get(i);
            if (!current.id.equals(next.id)) continue;
            check(current.revision == next.revision, "来源已变化，请重新核对");
            next.revision++;
            list.set(i, next);
            return;
        }
        check(next.revision == 1, "来源已删除，请重新核对");
        list.add(next);
    }

    private static void validate(State s, Template t) {
        check(!t.id.startsWith("seed-"), "内置模板请另存为副本");
        if (t.venueId != null) State.require(s.venues, t.venueId);
        Plan p = new Plan();
        p.title = t.name;
        check(t.name != null, "请填写模板名称");
        p.day = "2000-01-01";
        p.entries = t.entries;
        checkPlan(s, p, false, new HashSet<>());
    }

    public static void save(State s, Template input) {
        Template t = Training.copy(input, Template.class);
        for (Entry e : t.entries) if (e.slotId == null) e.slotId = e.id;
        validate(s, t);
        update(s.templates, t);
    }

    public static Plan preview(State s, String templateId, String day) {
        return expand(s, State.require(templates(s), templateId), day, 100);
    }

    private static Plan expand(State s, Template t, String day, int percent) {
        checkDay(day);
        Plan p = new Plan();
        Plan old = s.plan(day);
        if (old != null) {
            p.id = old.id;
            p.revision = old.revision;
        }
        p.day = day;
        p.source = "template";
        p.title = t.name;
        p.templateId = t.id;
        p.venueId = t.venueId;
        Profile profile = Equipment.reachable(s);
        for (Entry source : t.entries) {
            Entry e = targets(source, false);
            if (percent != 100) for (SetRow r : e.sets) {
                if (r.warmup) continue;
                if (r.grams != null && r.grams > 0 && e.load != Load.ASSISTED) {
                    int adjusted = Training.snap(gear(profile, e.equipment),
                            (int) ((long) r.grams * percent / 100));
                    check(adjusted >= 0, "减量周需要先设置器械档位");
                    r.grams = adjusted;
                } else {
                    r.count = Math.max(1, r.count * percent / 100);
                    r.minCount = r.maxCount = null;
                }
            }
            Training.warmup(s, e);
            p.entries.add(e);
        }
        return p;
    }

    private static boolean rotation(Schedule r) { return "rotation".equals(r.mode); }

    private static boolean overlaps(Schedule a, Schedule b) {
        return (b.endDay == null || a.startDay.compareTo(b.endDay) <= 0)
                && (a.endDay == null || b.startDay.compareTo(a.endDay) <= 0);
    }

    private static void validate(Schedule r, Set<String> templates) {
        checkDay(r.startDay);
        if (r.endDay != null) {
            checkDay(r.endDay);
            check(r.endDay.compareTo(r.startDay) >= 0, "结束日期早于开始日期");
        }
        check(rotation(r) || "fixed".equals(r.mode), "排课模式无效");
        check(!r.slots.isEmpty() && r.slots.size() <= 364 && (rotation(r) || r.slots.size() % 7 == 0),
                "固定周期需要完整周，最多 52 周");
        check(r.pointer >= 0 && r.pointer < r.slots.size(), "轮换位置无效");
        Set<String> ids = new HashSet<>();
        for (Slot slot : r.slots) {
            item(slot, ids);
            check(slot.templateId == null ? !rotation(r) : templates.contains(slot.templateId),
                    "排课模板不存在或轮换槽位为空");
            check(slot.percent >= 1 && slot.percent <= 200, "调整比例应在 1 至 200 之间");
        }
    }

    private static Set<String> templateIds(State s) {
        Set<String> result = new HashSet<>();
        for (Template t : templates(s)) result.add(t.id);
        return result;
    }

    public static void save(State s, Schedule input) {
        Schedule r = Training.copy(input, Schedule.class);
        validate(r, templateIds(s));
        update(s.schedules, r);
        for (Schedule other : s.schedules) if (r.enabled && other != r && other.enabled && overlaps(r, other)) {
            other.enabled = false;
            other.revision++;
        }
    }

    public static boolean locked(State s, String day) {
        return s.local("started", day) != null || s.sessions.stream().anyMatch(w -> day.equals(w.day));
    }

    public static boolean resting(State s, String day) {
        return s.restDays.stream().anyMatch(d -> d.day.equals(day));
    }

    public static Plan estimate(State s, String day) {
        return estimate(s, day, LocalDate.now().toString());
    }

    public static Plan estimate(State s, String day, String today) {
        checkDay(day);
        checkDay(today);
        if (locked(s, day) || s.plan(day) != null || resting(s, day)) return null;
        for (Schedule r : s.schedules) {
            if (!r.enabled || day.compareTo(r.startDay) < 0 || r.endDay != null && day.compareTo(r.endDay) > 0)
                continue;
            LocalDate start = LocalDate.parse(r.startDay);
            LocalDate date = LocalDate.parse(day);
            long offset;
            if (rotation(r)) {
                if (day.compareTo(today) < 0) return null;
                LocalDate anchor = start.isAfter(LocalDate.parse(today)) ? start : LocalDate.parse(today);
                offset = r.pointer + ChronoUnit.DAYS.between(anchor, date);
                for (RestDay d : s.restDays)
                    if (inRange(d.day, anchor, date)) offset--;
                for (Plan p : s.plans)
                    if (inRange(p.day, anchor, date) && (!r.id.equals(p.scheduleId) || locked(s, p.day))) offset--;
            } else {
                offset = ChronoUnit.DAYS.between(start, date) + start.getDayOfWeek().getValue() - 1;
            }
            Slot slot = r.slots.get((int) Math.floorMod(offset, (long) r.slots.size()));
            if (slot.templateId == null) return null;
            Plan p = expand(s, State.require(templates(s), slot.templateId), day, slot.percent);
            p.scheduleId = r.id;
            if (rotation(r)) p.rotationSlotId = slot.id;
            return p;
        }
        return null;
    }

    private static boolean inRange(String day, LocalDate start, LocalDate end) {
        return day.compareTo(start.toString()) >= 0 && day.compareTo(end.toString()) < 0;
    }

    public static Long earlyRotation(State s, Plan plan) {
        if (plan == null || plan.rotationSlotId == null || consumed(s, plan)) return null;
        for (Schedule r : s.schedules) {
            if (!r.enabled || !rotation(r) || !r.id.equals(plan.scheduleId)) continue;
            for (int i = 0; i < r.slots.size(); i++) {
                Slot slot = r.slots.get(i);
                if (i != r.pointer && slot.id.equals(plan.rotationSlotId) && slot.templateId.equals(plan.templateId))
                    return r.revision;
            }
        }
        return null;
    }

    private static boolean consumed(State s, Plan plan) {
        Plan confirmed = s.plan(plan.day);
        return Boolean.TRUE.equals(plan.rotationConsumed) || s.local("rotated", plan.id) != null
                || confirmed != null && confirmed.id.equals(plan.id) && Boolean.TRUE.equals(confirmed.rotationConsumed);
    }

    static void advance(State s, Session w) {
        Plan plan = w.snapshot;
        if (plan.rotationSlotId == null || !w.day.equals(plan.day)) return;
        for (Schedule r : s.schedules) {
            if (!r.enabled || !rotation(r) || !r.id.equals(plan.scheduleId)) continue;
            int completed = r.pointer;
            if (w.reorderRevision != null) {
                if (w.reorderRevision != r.revision) return;
                for (int i = 0; i < r.slots.size(); i++)
                    if (r.slots.get(i).id.equals(plan.rotationSlotId)) completed = i;
            }
            Slot slot = r.slots.get(completed);
            if (!slot.id.equals(plan.rotationSlotId) || !slot.templateId.equals(plan.templateId)) return;
            if (consumed(s, plan)) return;
            Plan confirmed = s.plan(plan.day);
            if (confirmed == null || !confirmed.id.equals(plan.id)) return;
            // Retain the guard on the date plan even when history is deleted or exported.
            confirmed.rotationConsumed = true;
            confirmed.revision++;
            r.pointer = (completed + 1) % r.slots.size();
            r.revision++;
        }
    }

    private static void checkWritable(State s, String day) {
        checkDay(day);
        check(!locked(s, day), day + " 已开练，无法调课");
    }

    public static void rest(State s, String day) {
        checkWritable(s, day);
        if (resting(s, day)) return;
        s.plans.remove(s.plan(day));
        RestDay rest = new RestDay();
        rest.day = day;
        s.restDays.add(rest);
    }

    public static void swap(State s, String dayA, String dayB) {
        checkWritable(s, dayA);
        checkWritable(s, dayB);
        check(!dayA.equals(dayB), "请选择不同日期");
        for (Plan p : s.plans) if (p.day.equals(dayA) || p.day.equals(dayB)) {
            p.day = p.day.equals(dayA) ? dayB : dayA;
            p.revision++;
        }
        for (RestDay r : s.restDays) if (r.day.equals(dayA) || r.day.equals(dayB)) {
            r.day = r.day.equals(dayA) ? dayB : dayA;
            r.revision++;
        }
    }

    /** The final day is an empty destination, not another item to overwrite. */
    public static void shift(State s, String first, String last) {
        checkWritable(s, first);
        checkWritable(s, last);
        check(first.compareTo(last) < 0, "请选择之后的日期");
        check(s.plan(last) == null && !resting(s, last), "顺延终点已有安排");
        LocalDate start = LocalDate.parse(first);
        LocalDate end = LocalDate.parse(last);
        check(ChronoUnit.DAYS.between(start, end) <= 366, "一次最多顺延一年");
        for (LocalDate d = start; d.isBefore(end); d = d.plusDays(1)) checkWritable(s, d.toString());
        for (LocalDate d = end; d.isAfter(start); d = d.minusDays(1))
            swap(s, d.minusDays(1).toString(), d.toString());
        rest(s, first);
    }

    static void checkBackup(State s) {
        Set<String> ids = new HashSet<>();
        for (Template t : s.templates) {
            item(t, ids);
            validate(s, t);
        }
        Set<String> known = templateIds(s);
        for (Schedule r : s.schedules) {
            item(r, ids);
            validate(r, known);
            for (Schedule other : s.schedules)
                check(!r.enabled || other == r || !other.enabled || !overlaps(r, other), "排课时段重叠");
        }
    }
}
