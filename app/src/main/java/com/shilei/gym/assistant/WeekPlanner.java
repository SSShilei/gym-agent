package com.shilei.gym.assistant;

import static com.shilei.gym.agent.WeekSurvey.Key.*;
import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.assistant.CoachTask.JSON;
import com.shilei.gym.agent.WeekSurvey;
import com.shilei.gym.agent.WeekSurvey.Answer;
import com.shilei.gym.coach.WeekProtocol;
import com.shilei.gym.data.*;
import com.shilei.gym.training.Training;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/** Resolve and freeze the local calendar before constructing any network input. */
final class WeekPlanner {
    static final class Draft {
        String id = Models.id(), parentId, runId, zone, monday, commitId = Models.id();
        long version, consent, preview, expires, answers;
        Plan[] plans = new Plan[7]; // null is rest for selected days, otherwise display the original
        Set<Integer> selected = new TreeSet<>();
        Map<Integer,Integer> minutes = new TreeMap<>();
        Set<Integer> home = new TreeSet<>();
        int target;
        boolean applied;
    }

    final State state;
    final WeekSurvey survey;
    final Clock clock;
    final Set<Integer> locked = new TreeSet<>(), editable = new TreeSet<>(), required = new TreeSet<>();
    final Map<Integer,Integer> moves = new TreeMap<>();
    final Map<String,Exercise> catalog = new LinkedHashMap<>();
    final int[] limits = new int[7];
    final int target;
    private final Map<Integer,Set<String>> equipment = new TreeMap<>();
    private final LocalDate today;

    static boolean locked(State s, String day, LocalDate today) {
        return day.compareTo(today.toString()) < 0 || s.local("started", day) != null
                || s.sessions.stream().anyMatch(w -> day.equals(w.day));
    }
    static boolean rest(State s, String day) {
        return s.restDays.stream().anyMatch(r -> day.equals(r.day));
    }
    static String baseline(State s, String day) {
        Plan p = s.plan(day);
        if (p != null) return day + "/" + p.id + "/" + p.revision;
        for (RestDay r : s.restDays) if (day.equals(r.day)) return day + "/" + r.id + "/" + r.revision;
        return day;
    }
    static Set<Integer> conflicts(State s, WeekSurvey survey, LocalDate today) {
        Set<Integer> result = new TreeSet<>();
        if (survey.get(WEEK) == null) return result;
        for (int i = 0; i < 7; i++) {
            String day = survey.date(i).toString();
            if (!locked(s, day, today) && (s.plan(day) != null || rest(s, day))) result.add(i);
        }
        return result;
    }

    WeekPlanner(State state, WeekSurvey survey, Clock clock) {
        this.state = state;
        this.survey = survey;
        this.clock = clock;
        today = LocalDate.now(clock);
        Set<Integer> conflicts = conflicts(state, survey, today);
        check(survey.next(!conflicts.isEmpty()) == null, "请补齐问卷并核对已有安排");
        check(!survey.date(6).isBefore(today), "本周已结束，请重新选择周一");
        Answer schedule = survey.get(AVAILABILITY), existing = survey.get(EXISTING);
        target = WeekSurvey.number(schedule.value, 7);
        Set<Integer> replace = existing == null ? Collections.emptySet() : existing.days;
        check(conflicts.containsAll(replace), "已有安排发生变化，请重新核对第九题");
        for (int i : replace) check(existing.items.contains(baseline(state, day(i))),
                day(i) + " 原安排已变化，请重新核对第九题");
        if (existing != null) for (Map.Entry<Integer,String> pair : existing.overrides.entrySet()) {
            int from = pair.getKey(), to = Integer.parseInt(pair.getValue());
            check(replace.contains(from) && state.plan(day(from)) != null && schedule.days.contains(to)
                    && !conflicts.contains(to) && !locked(state, day(to), today)
                    && !moves.containsValue(to), "换日需要空闲、可训练且未锁定的目标日");
            moves.put(from, to);
        }

        Set<String> builtIn = new HashSet<>();
        for (Exercise x : Training.exercises(new State())) builtIn.add(x.id);
        Set<String> blocked = survey.get(EXCLUSIONS).items;
        Set<String> allowed = survey.get(EQUIPMENT).items;
        Set<String> templates = new HashSet<>();
        if ("沿用模板".equals(survey.value(STYLE))) {
            Template t = State.require(state.templates, survey.get(STYLE).items.iterator().next());
            for (Entry e : t.entries) templates.add(e.exerciseId);
            check(!templates.isEmpty(), "模板没有动作");
        }
        for (Exercise x : Training.search(state, "", "", "")) {
            if (!builtIn.contains(x.id) || blocked.contains(x.id) || blocked.contains(x.equipment)
                    || !allowed.contains(x.equipment) || !templates.isEmpty() && !templates.contains(x.id)) continue;
            catalog.put(String.format(Locale.ROOT, "e%02d", catalog.size() + 1), x);
        }

        for (int i = 0; i < 7; i++) {
            String date = day(i);
            if (locked(state, date, today)) locked.add(i);
            else if (!conflicts.contains(i) || replace.contains(i)) editable.add(i);
            String minutes = survey.get(DURATION).overrides.getOrDefault(i, survey.value(DURATION));
            int cap = WeekSurvey.number(minutes, 300);
            CoachTask scope = new CoachTask();
            scope.day = date;
            for (Preference p : scope.preferences(state))
                if ("minutes".equals(p.key)) cap = Math.min(cap, Integer.parseInt(p.value));
            limits[i] = cap;
            Set<String> gear = new TreeSet<>();
            for (Exercise exercise : catalog.values()) gear.add(exercise.equipment);
            String dayGear = survey.get(EQUIPMENT).overrides.get(i);
            if (dayGear != null) gear.retainAll(Arrays.asList(dayGear.split(",")));
            equipment.put(i, gear);
        }
        required.addAll(schedule.required);
        required.addAll(survey.get(STYLE).overrides.keySet());
        for (int i : required)
            check(editable.contains(i) ? schedule.days.contains(i) && !moves.containsKey(i) : retainedTraining(i),
                    day(i) + " 为必练日，请修改日期或保留安排");
    }

    String day(int i) { return survey.date(i).toString(); }
    private boolean retainedTraining(int i) {
        String day = day(i);
        return state.plan(day) != null || state.sessions.stream().anyMatch(w -> day.equals(w.day)
                && (w.phase == Phase.ACTIVE || w.phase == Phase.COMPLETED
                && w.entries.stream().anyMatch(e -> e.sets.stream().anyMatch(r -> !r.warmup && r.status == Status.DONE))));
    }
    int planned(Draft draft) {
        int count = 0;
        for (int i = 0; i < 7; i++)
            if (draft.selected.contains(i) ? draft.plans[i] != null : retainedTraining(i)) count++;
        return count;
    }
    Draft blank(long answers, String zone) {
        check(clock.getZone().getId().equals(zone), "时区已变化，请重新选择训练周");
        Draft d = new Draft();
        d.version = state.version;
        d.target = target;
        d.answers = answers;
        d.zone = zone;
        d.monday = day(0);
        d.expires = survey.date(7).atStartOfDay(clock.getZone()).toInstant().toEpochMilli();
        d.selected.addAll(editable);
        for (Map.Entry<Integer,Integer> move : moves.entrySet()) {
            Plan original = state.plan(day(move.getKey()));
            Plan copy = JSON.fromJson(JSON.toJson(original), Plan.class);
            copy.day = day(move.getValue());
            copy.id = Models.id();
            copy.revision = 1;
            copy.source = "move";
            copy.rotationSlotId = copy.scheduleId = null;
            for (Entry e : copy.entries) {
                e.id = Models.id();
                for (SetRow row : e.sets) row.id = Models.id();
            }
            d.plans[move.getValue()] = copy;
        }
        check(planned(d) <= target, "保留训练已超过目标，请返回第 4 或第 9 题");
        return d;
    }

    static Draft derive(Draft previous) {
        Draft d = JSON.fromJson(JSON.toJson(previous), Draft.class);
        d.parentId = previous.id;
        d.id = Models.id();
        d.commitId = Models.id();
        d.preview++;
        return d;
    }

    boolean linked(int i) { return moves.containsKey(i) || moves.containsValue(i); }
    int limit(Draft d, int i) { return Math.min(limits[i], d.minutes.getOrDefault(i, 300)); }
    Set<String> gear(Draft d, int i) {
        Set<String> result = new TreeSet<>(equipment.get(i));
        if (d.home.contains(i)) result.retainAll(Collections.singleton("徒手"));
        return result;
    }
    List<Exercise> choices(Draft d, int i) {
        Set<String> gear = gear(d, i);
        return catalog.values().stream().filter(x -> gear.contains(x.equipment)).collect(Collectors.toList());
    }

    WeekProtocol.Input input(Draft d, Integer only, String history) {
        Map<Integer,WeekProtocol.Day> days = new TreeMap<>();
        Set<Integer> mandatory = new TreeSet<>();
        int remaining = d.target - planned(d);
        for (int i : d.selected) {
            if (linked(i) || only != null && i != only || !survey.get(AVAILABILITY).days.contains(i)) continue;
            if (d.plans[i] != null) remaining++;
            if (required.contains(i)) mandatory.add(i);
            Set<String> enabled = gear(d, i);
            check(!enabled.isEmpty(), day(i) + " 没有可用动作，请检查排除项或器械");
            days.put(i, new WeekProtocol.Day(limit(d, i), enabled, survey.get(STYLE).overrides.get(i)));
        }
        if (only != null) check(days.containsKey(only) && remaining == 1, "请先选择训练日，或调整整周条件");
        check(remaining >= mandatory.size() && remaining <= days.size(),
                "可选日期或必练天数与目标冲突，请修改第 4 或第 9 题");
        Map<String,WeekProtocol.Choice> items = new LinkedHashMap<>();
        catalog.forEach((id, x) -> {
            if (days.values().stream().anyMatch(day -> day.gear().contains(x.equipment)))
                items.put(id, new WeekProtocol.Choice(x.name, x.equipment, x.muscle, x.timed ? "seconds" : "reps"));
        });
        return new WeekProtocol.Input(survey.value(GOAL), survey.value(EXPERIENCE), survey.value(STYLE),
                remaining, Training.profile(state).warmupPercent.size(), mandatory, days, items, history);
    }

    Plan newPlan(int i) {
        Plan p = new Plan();
        p.day = day(i);
        p.source = "week";
        p.title = "周计划";
        Plan old = state.plan(p.day);
        if (old != null) { p.id = old.id; p.revision = old.revision; }
        return p;
    }
    Entry entry(String id, int sets, int min, int max, int rest, Integer grams) {
        check(min > 0 && min <= max && max <= 3600, "请检查目标范围");
        Entry entry = Training.entry(state, id, sets, grams, min, rest);
        for (SetRow row : entry.sets) { row.minCount = min; row.maxCount = max; }
        Training.warmup(state, entry);
        return entry;
    }
    void expand(Draft draft, Map<Integer,List<WeekProtocol.Item>> result) {
        result.forEach((i, items) -> {
            Plan plan = items.isEmpty() ? null : newPlan(i);
            for (WeekProtocol.Item item : items) {
                Exercise x = catalog.get(item.exercise());
                plan.entries.add(entry(x.id, item.sets(), item.min(), item.max(), item.restSec(), null));
            }
            draft.plans[i] = plan;
        });
        validate(draft);
    }
    int seconds(Draft d, int index) {
        Plan p = d.plans[index];
        if (p == null) return 0;
        Plan upper = JSON.fromJson(JSON.toJson(p), Plan.class);
        Profile profile = Training.profile(state);
        for (Entry e : upper.entries) {
            SetRow first = null;
            for (SetRow row : e.sets) if (!row.warmup) {
                if (row.maxCount != null) row.count = row.maxCount;
                if (first == null) first = row;
            }
            if (first != null && first.grams == null && e.load != Load.BODY && e.load != Load.ASSISTED)
                for (int pct : profile.warmupPercent)
                    e.sets.add(0, Training.target(null, Math.min(first.count, e.timed ? 30 : 8),
                            Math.min(60, first.restSeconds), true));
        }
        return Training.estimateSeconds(state, upper);
    }

    void current(Draft draft) {
        check(state.version == draft.version && day(0).equals(draft.monday), "来源已变化，请重新核对本周");
        check(clock.getZone().getId().equals(draft.zone) && clock.millis() < draft.expires,
                "时区已变化或本周已结束");
        check(editable.containsAll(draft.selected), "日期已锁定或已有安排已变化");
        for (int i : draft.selected)
            check(!locked(state, day(i), LocalDate.now(clock)), day(i) + " 已锁定，请重新核对");
    }
    void validate(Draft draft) {
        current(draft);
        check(planned(draft) == draft.target, "本周计划天数与目标不符，请先调整或确认修改目标");
        for (int i : required) check(draft.selected.contains(i) ? draft.plans[i] != null : retainedTraining(i),
                day(i) + " 必须安排训练");
        for (Map.Entry<Integer,Integer> move : moves.entrySet())
            check(draft.selected.contains(move.getKey()) == draft.selected.contains(move.getValue()), "换日必须一起提交");
        for (int i : draft.selected) {
            Plan p = draft.plans[i];
            if (p == null) continue;
            check(p.day.equals(day(i)) && survey.get(AVAILABILITY).days.contains(i), day(i) + " 不可训练");
            if (!linked(i)) {
                List<Exercise> choices = choices(draft, i);
                String focus = survey.get(STYLE).overrides.get(i);
                boolean matched = focus == null;
                for (Entry e : p.entries) {
                    Exercise x = State.require(choices, e.exerciseId);
                    if (x.muscle.equals(focus)) matched = true;
                }
                check(matched, day(i) + " 缺少指定部位动作");
            }
            Training.validatePlan(state, p);
            check(seconds(draft, i) <= limit(draft, i) * 60, day(i) + " 超过有效时长上限");
        }
    }

    void apply(Draft d) {
        validate(d);
        for (int i : d.selected) {
            String date = day(i);
            check(!locked(state, date, LocalDate.now(clock)), date + " 已锁定");
            state.restDays.removeIf(r -> date.equals(r.day));
            Plan p = d.plans[i];
            if (p == null) {
                if (state.plan(date) != null) Training.deletePlan(state, date);
                RestDay rest = new RestDay();
                rest.day = date;
                state.restDays.add(rest);
            } else Training.applyPlan(state, p);
        }
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
