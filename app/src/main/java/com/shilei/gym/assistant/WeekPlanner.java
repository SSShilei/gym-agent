package com.shilei.gym.assistant;

import static com.shilei.gym.agent.WeekSurvey.Key.*;
import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.assistant.CoachTask.JSON;
import com.shilei.gym.agent.WeekSurvey;
import com.shilei.gym.agent.WeekSurvey.Answer;
import com.shilei.gym.coach.WeekProtocol;
import com.shilei.gym.data.*;
import com.shilei.gym.training.LocalChanges;
import com.shilei.gym.training.Training;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/** Resolve and freeze the local calendar before constructing any network input. */
final class WeekPlanner {
    static final class Draft {
        String id = Models.id(), parentId, runId, zone, monday, commitId = Models.id();
        long version, consent, preview, expires, answers, appliedAt;
        String receipt, previewDay;
        Plan[] plans = new Plan[7]; // null is rest for selected days, otherwise display the original
        Set<Integer> selected = new TreeSet<>();
        Map<Integer,Integer> minutes = new TreeMap<>();
        Set<Integer> home = new TreeSet<>();
        int target;
        Set<String> historyIds = new HashSet<>();
        boolean applied;
    }

    final State state;
    final WeekSurvey survey;
    final Clock clock;
    final Set<Integer> locked = new TreeSet<>(), editable = new TreeSet<>(), required = new TreeSet<>();
    final Map<Integer,Integer> moves = new TreeMap<>();
    private final Map<Integer,Set<String>> excluded=new HashMap<>();
    final Map<String,Exercise> catalog = new LinkedHashMap<>();
    final int[] limits = new int[7];
    final int target;
    private final Map<Integer,Set<String>> equipment = new TreeMap<>();
    private final String[] venueIds = new String[7];
    private final State[] daily = new State[7];
    private final Map<String,String> muscles = new HashMap<>();
    private final LocalDate today;

    static boolean locked(State s, String day, LocalDate today) {
        return day.compareTo(today.toString()) < 0 || s.local("started", day) != null || s.startedDays.contains(day)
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
        for (Exercise x : Training.exercises(new State())) {
            builtIn.add(x.id);
            muscles.put(x.id, x.muscle);
        }
        Set<String> blocked = survey.get(EXCLUSIONS).items;
        Set<String> allowed = survey.get(EQUIPMENT).items;
        Set<String> templates = new HashSet<>();
        if ("沿用模板".equals(survey.value(STYLE))) {
            Template t = State.require(state.templates, survey.get(STYLE).items.iterator().next());
            for (Entry e : t.entries) templates.add(e.exerciseId);
            check(!templates.isEmpty(), "模板没有动作");
        }
        for (Exercise x : Training.exercises(state)) {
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
                else if(p.key.startsWith("exclude/"))excluded.computeIfAbsent(i,k->new HashSet<>()).add(p.value);
            limits[i] = cap;
            String dayGear = survey.get(EQUIPMENT).overrides.get(i);
            if (dayGear != null && dayGear.startsWith(WeekVenues.PREFIX))
                venueIds[i] = dayGear.substring(WeekVenues.PREFIX.length());
            daily[i] = WeekVenues.at(state, venueIds[i]);
            Set<String> gear = new TreeSet<>();
            for (Gear item : Training.profile(daily[i]).gear) if (item.enabled) gear.add(item.name);
            gear.retainAll(catalog.values().stream().map(x -> x.equipment).collect(Collectors.toSet()));
            if (dayGear != null && venueIds[i] == null) gear.retainAll(Arrays.asList(dayGear.split(",")));
            equipment.put(i, gear);
        }
        required.addAll(schedule.required);
        required.addAll(survey.get(STYLE).overrides.keySet());
        for (int i : required)
            check(editable.contains(i) ? schedule.days.contains(i) && !moves.containsKey(i) : retainedTraining(i),
                    day(i) + " 为必练日，请修改日期或保留安排");
    }

    String day(int i) { return survey.date(i).toString(); }
    private Session evidence(int i) {
        String day = day(i);
        for (Session w : state.sessions) {
            if (!day.equals(w.day) || w.phase == Phase.ABANDONED
                    || split() && w.snapshot != null && "split-free".equals(w.snapshot.source)) continue;
            if (w.phase == Phase.ACTIVE || w.phase == Phase.COMPLETED
                    && w.entries.stream().anyMatch(e -> e.sets.stream().anyMatch(r -> !r.warmup && r.status == Status.DONE)))
                return w;
        }
        return null;
    }
    boolean retainedTraining(int i) {
        return locked.contains(i) ? evidence(i) != null : state.plan(day(i)) != null;
    }
    private String reservedFocus(Draft draft, int i) {
        if (draft.selected.contains(i)) return focus(draft.plans[i]);
        if (!locked.contains(i)) return focus(state.plan(day(i)));
        Session w = evidence(i);
        if (w == null) return null;
        if (w.phase == Phase.ACTIVE) return focus(w.snapshot);
        for (Entry e : w.entries) if (e.sets.stream().anyMatch(r -> !r.warmup && r.status == Status.DONE))
            return muscles.get(e.exerciseId);
        return null;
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
        d.previewDay = today.toString();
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
            if (venueIds[move.getValue()] != null) copy.venueId = venueIds[move.getValue()];
            copy.rotationSlotId = copy.scheduleId = null;
            copy.rotationConsumed = null;
            for (Entry e : copy.entries) {
                e.id = Models.id();
                for (SetRow row : e.sets) row.id = Models.id();
            }
            validateMove(d, move.getValue(), copy);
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

    /** A previously displayed, complete draft may be rechecked on this device. Start from a
     * fresh calendar, never retag the old preview. Reject a changed source or different effect. */
    Draft recheck(State prior,Draft old) {
        check(prior!=null && state.dataset.equals(prior.dataset) && prior.version==old.version
                && !old.applied && old.previewDay!=null,"原始快照已失效，请重新核对条件");
        WeekPlanner before=new WeekPlanner(prior,survey,clock);
        before.validate(old);
        check(before.locked.equals(locked) && before.editable.equals(editable)
                && before.moves.equals(moves) && before.required.equals(required)
                && before.target==target,"训练日或原安排已变化，请重新排课");
        // Conservative equality for the inputs actually used by scheduling, including rotations.
        // Never read or compare food, meals, body measurements or conversation payloads.
        check(same(prior.profiles,state.profiles) && same(prior.venues,state.venues)
                && same(prior.preferences,state.preferences) && same(prior.exercises,state.exercises)
                && same(prior.templates,state.templates) && same(prior.schedules,state.schedules)
                && same(prior.splits,state.splits) && same(prior.restDays,state.restDays)
                && same(prior.plans,state.plans),"计划、场地或训练限制有变化，请重新排课");
        if(!old.historyIds.isEmpty()){
            String from=today.minusDays(27).toString();
            Set<String> ids=new HashSet<>();
            for(Session w:Training.history(state))
                if(w.day.compareTo(from)>=0 && w.day.compareTo(today.toString())<=0)ids.add(w.id);
            check(ids.equals(old.historyIds) && CoachTask.historySummary(prior,today)
                    .equals(CoachTask.historySummary(state,today)),"历史依据已变化，请重新排课");
        }
        for(int i=0;i<7;i++){
            check(Objects.equals(JSON.toJson(before.evidence(i)),JSON.toJson(evidence(i))),
                    "本周训练记录已变化，请重新排课");
        }
        Draft fresh=blank(old.answers,old.zone);
        Draft copy=derive(old);
        fresh.parentId=old.id;
        fresh.preview=old.preview+1;
        fresh.selected=copy.selected;
        fresh.target=copy.target;
        fresh.consent=old.consent; // A read dependency only. This action never dispatches a model.
        fresh.historyIds=copy.historyIds;
        fresh.minutes=copy.minutes;
        fresh.home=copy.home;
        fresh.plans=copy.plans;
        validate(fresh);
        for(int i:fresh.selected)check(before.limit(old,i)==limit(fresh,i)
                && (fresh.plans[i]==null || before.seconds(old,i)==seconds(fresh,i)),
                "预估时长有变化，请重新排课");
        return fresh;
    }
    private static boolean same(List<?> before,List<?> after){
        if(before.size()!=after.size())return false;
        for(int i=0;i<before.size();i++)if(!JSON.toJson(before.get(i)).equals(JSON.toJson(after.get(i))))return false;
        return true;
    }

    boolean linked(int i) { return moves.containsKey(i) || moves.containsValue(i); }
    int moveSource(int endpoint) {
        for (Map.Entry<Integer,Integer> move : moves.entrySet())
            if (move.getKey() == endpoint || move.getValue() == endpoint) return move.getKey();
        throw new IllegalArgumentException("找不到关联换日");
    }

    /** Only change the selected set. The original and proposed plans remain in their own date slots. */
    Draft toggle(Draft old, int index) {
        current(old);
        check(!old.applied && editable.contains(index), "请先核对日期状态");
        Draft next = derive(old);
        Set<Integer> group = new TreeSet<>();
        group.add(index);
        if (linked(index)) {
            int from = moveSource(index);
            group.add(from);
            group.add(moves.get(from));
        }
        if (old.selected.contains(index)) next.selected.removeAll(group);
        else next.selected.addAll(group);
        current(next);
        return next;
    }
    int limit(Draft d, int i) { return Math.min(limits[i], d.minutes.getOrDefault(i, 300)); }
    Set<String> gear(Draft d, int i) {
        Set<String> result = new TreeSet<>(equipment.get(i));
        if (d.home.contains(i)) result.retainAll(Collections.singleton("徒手"));
        return result;
    }
    List<Exercise> choices(Draft d, int i) {
        Set<String> gear = gear(d, i);
        return catalog.values().stream().filter(x -> gear.contains(x.equipment) && !excluded.getOrDefault(i,Set.of()).contains(x.id)).collect(Collectors.toList());
    }

    String venue(int index) {
        return WeekVenues.name(state, survey.get(EQUIPMENT).overrides.get(index));
    }
    private State training(Plan p, int index) {
        return Objects.equals(venueIds[index], p.venueId) ? daily[index] : WeekVenues.at(state, p.venueId);
    }
    boolean split() { return "胸、背、肩、腿分日".equals(survey.value(STYLE)); }
    private String focus(Plan plan) {
        if (plan == null || plan.entries.isEmpty()) return null;
        return muscles.get(plan.entries.get(0).exerciseId);
    }

    Set<String> missing(Draft d) {
        Set<String> remaining = new LinkedHashSet<>(WeekSplit.GROUPS);
        for (int i = 0; i < 7; i++) {
            remaining.remove(reservedFocus(d, i));
        }
        return remaining;
    }

    WeekProtocol.Input input(Draft d, Integer only, String history) {
        Map<Integer,WeekProtocol.Day> days = new TreeMap<>();
        Set<Integer> mandatory = new TreeSet<>();
        int remaining = d.target - planned(d);
        int maxWarmups = 0;
        for (int i : d.selected) {
            if (linked(i) || only != null && i != only || !survey.get(AVAILABILITY).days.contains(i)) continue;
            if (d.plans[i] != null) remaining++;
            if (required.contains(i)) mandatory.add(i);
            Set<String> enabled = gear(d, i);
            check(!enabled.isEmpty(), day(i) + " 没有可用动作，请检查排除项或器械");
            maxWarmups = Math.max(maxWarmups, Training.profile(daily[i]).warmupPercent.size());
            days.put(i, new WeekProtocol.Day(limit(d, i), enabled, survey.get(STYLE).overrides.get(i)));
        }
        if (only != null) check(days.containsKey(only) && remaining == 1, "请先选择训练日，或调整整周条件");
        check(remaining >= mandatory.size() && remaining <= days.size(),
                "可选日期或必练天数与目标冲突，请修改第 4 或第 9 题");
        if (split()) {
            Map<Integer, Set<String>> available = new TreeMap<>();
            for (int i : days.keySet()) available.put(i, choices(d, i).stream()
                    .map(x -> x.muscle).collect(Collectors.toSet()));
            Set<String> covered = new HashSet<>();
            for (int i = 0; i < 7; i++) if (!days.containsKey(i))
                covered.add(reservedFocus(d, i));
            Map<Integer,String> goals = WeekSplit.assign(available, mandatory, covered, remaining);
            mandatory.addAll(goals.keySet());
            goals.forEach((i, muscle) -> {
                WeekProtocol.Day previous = days.get(i);
                days.put(i, new WeekProtocol.Day(previous.minutes(), previous.gear(), muscle));
            });
        }
        Map<String,WeekProtocol.Choice> items = new LinkedHashMap<>();
        catalog.forEach((id, x) -> {
            if (days.entrySet().stream().anyMatch(day -> day.getValue().gear().contains(x.equipment)
                    && !excluded.getOrDefault(day.getKey(),Set.of()).contains(x.id)))
                items.put(id, new WeekProtocol.Choice(x.name, x.equipment, x.muscle, x.timed ? "seconds" : "reps"));
        });
        days.replaceAll((i,day)->{
            Set<String> banned=new TreeSet<>();
            for(String id:items.keySet()) if(excluded.getOrDefault(i,Set.of()).contains(catalog.get(id).id))banned.add(id);
            return new WeekProtocol.Day(day.minutes(),day.gear(),day.focus(),banned);
        });
        return new WeekProtocol.Input(survey.value(GOAL), survey.value(EXPERIENCE), survey.value(STYLE),
                remaining, maxWarmups, mandatory, days, items, history);
    }

    Plan newPlan(int i) {
        Plan p = new Plan();
        p.day = day(i);
        p.source = "week";
        p.title = "周计划";
        p.venueId = venueIds[i];
        Plan old = state.plan(p.day);
        if (old != null) { p.id = old.id; p.revision = old.revision; }
        return p;
    }
    Entry entry(int index, String id, int sets, int min, int max, int rest, Integer grams) {
        check(min > 0 && min <= max && max <= 3600, "请检查目标范围");
        Entry entry = Training.entry(daily[index], id, sets, grams, min, rest);
        for (SetRow row : entry.sets) { row.minCount = min; row.maxCount = max; }
        Training.warmup(daily[index], entry);
        return entry;
    }
    void expand(Draft draft, Map<Integer,List<WeekProtocol.Item>> result) {
        result.forEach((i, items) -> {
            Plan plan = items.isEmpty() ? null : newPlan(i);
            for (WeekProtocol.Item item : items) {
                Exercise x = catalog.get(item.exercise());
                plan.entries.add(entry(i, x.id, item.sets(), item.min(), item.max(), item.restSec(), null));
            }
            draft.plans[i] = plan;
        });
        validate(draft);
    }
    int seconds(Draft d, int index) {
        return seconds(d.plans[index], index);
    }

    int seconds(Plan plan, int index) {
        return plan == null ? 0 : LocalChanges.coachSeconds(training(plan,index),plan);
    }

    void current(Draft draft) {
        check(state.version == draft.version && day(0).equals(draft.monday), "来源已变化，请重新核对本周");
        check(draft.previewDay == null || LocalDate.now(clock).toString().equals(draft.previewDay), "日期已变化，请重新预览");
        check(clock.getZone().getId().equals(draft.zone) && clock.millis() < draft.expires,
                "时区已变化或本周已结束");
        check(editable.containsAll(draft.selected), "日期已锁定或已有安排已变化");
        for (Map.Entry<Integer,Integer> move : moves.entrySet()) {
            int from = move.getKey(), to = move.getValue();
            check(draft.selected.contains(from) == draft.selected.contains(to), "换日必须一起提交");
            if (!draft.selected.contains(from)) continue;
            Plan original = state.plan(day(from)), proposed = draft.plans[to];
            check(original != null && draft.plans[from] == null && proposed != null
                    && day(to).equals(proposed.day) && "move".equals(proposed.source)
                    && proposed.rotationSlotId == null && proposed.scheduleId == null
                    && Objects.equals(proposed.venueId, venueIds[to] == null ? original.venueId : venueIds[to])
                    && !rest(state, day(to)) && state.plan(day(to)) == null, "换日两端的安排已变化，请重新核对");
            check(matchingEntries(original, proposed), "换日动作或目标已变化，请重新核对");
        }
        for (int i : draft.selected)
            check(!locked(state, day(i), LocalDate.now(clock)), day(i) + " 已锁定，请重新核对");
    }
    private static boolean matchingEntries(Plan original, Plan proposed) {
        if (original.entries.size() != proposed.entries.size()) return false;
        for (int i = 0; i < original.entries.size(); i++) {
            Entry source = original.entries.get(i);
            Entry target = JSON.fromJson(JSON.toJson(proposed.entries.get(i)), Entry.class);
            if (target.sets.size() != source.sets.size()) return false;
            // The copy receives fresh business IDs. Everything else, including row order and targets, is frozen.
            target.id = source.id;
            for (int j = 0; j < target.sets.size(); j++) target.sets.get(j).id = source.sets.get(j).id;
            if (!JSON.toJsonTree(source).equals(JSON.toJsonTree(target))) return false;
        }
        return true;
    }
    private void validateMove(Draft draft, int i, Plan plan) {
        Set<String> blocked = survey.get(EXCLUSIONS).items;
        Set<String> enabled = gear(draft, i);
        for (Entry e : plan.entries) {
            check(!blocked.contains(e.exerciseId) && !blocked.contains(e.equipment) && !excluded.getOrDefault(i,Set.of()).contains(e.exerciseId),
                    day(i) + " 换日包含已排除的动作或器械");
            check(enabled.contains(e.equipment), day(i) + " 换日的目标场地不支持原器械");
        }
        Training.validatePlan(training(plan, i), plan);
    }

    // Resolve each slot against the preceding proposed exceptions, without editing the live calendar.
    Plan rotation(Draft draft, int index) {
        if (state.schedules.stream().noneMatch(r -> r.enabled && "rotation".equals(r.mode))) return null;
        State calendar = new State();
        calendar.local = state.local;
        calendar.sessions = state.sessions;
        calendar.venues = state.venues;
        calendar.profiles = state.profiles;
        calendar.exercises = state.exercises;
        calendar.schedules = state.schedules;
        calendar.templates = state.templates;
        calendar.plans.addAll(state.plans);
        calendar.restDays.addAll(state.restDays);
        for (int i : draft.selected) if (i <= index) {
            String date = day(i);
            calendar.plans.removeIf(p -> date.equals(p.day));
            calendar.restDays.removeIf(d -> date.equals(d.day));
            if (i == index) continue;
            if (draft.plans[i] != null) calendar.plans.add(draft.plans[i]);
            else {
                RestDay rest = new RestDay();
                rest.day = date;
                calendar.restDays.add(rest);
            }
        }
        Plan predicted = com.shilei.gym.training.Planning.estimate(calendar, day(index), today.toString());
        return predicted != null && predicted.rotationSlotId != null ? predicted : null;
    }

    void linkRotation(Draft draft, int index, boolean link) {
        Plan plan = draft.plans[index];
        check(draft.selected.contains(index) && plan != null && !linked(index), "请选择可编辑的训练日");
        Plan slot = link ? rotation(draft, index) : null;
        check(!link || slot != null, "该日没有可关联的轮换");
        plan.rotationSlotId = link ? slot.rotationSlotId : null;
        plan.scheduleId = link ? slot.scheduleId : null;
        plan.templateId = link ? slot.templateId : null;
    }

    void validate(Draft draft) {
        current(draft);
        check(planned(draft) == draft.target, "本周计划天数与目标不符，请先调整或确认修改目标");
        for (int i : required) check(draft.selected.contains(i) ? draft.plans[i] != null : retainedTraining(i),
                day(i) + " 必须安排训练");
        Set<String> covered = new HashSet<>();
        for (int i = 0; i < 7; i++) if (!draft.selected.contains(i) || linked(i))
            covered.add(reservedFocus(draft, i));
        covered.retainAll(WeekSplit.GROUPS);
        for (int i : draft.selected) {
            Plan p = draft.plans[i];
            if (p == null) continue;
            check(p.day.equals(day(i)) && survey.get(AVAILABILITY).days.contains(i), day(i) + " 不可训练");
            if (p.rotationSlotId != null) {
                Plan expected = rotation(draft, i);
                check(expected != null && expected.rotationSlotId.equals(p.rotationSlotId)
                        && expected.scheduleId.equals(p.scheduleId) && expected.templateId.equals(p.templateId),
                        day(i) + " 轮换顺序已变化，请取消关联后重新选择");
            }
            if (linked(i)) validateMove(draft, i, p);
            else {
                check(Objects.equals(p.venueId, venueIds[i]), day(i) + " 场地已变化，请重新核对");
                if (split()) {
                    String group = focus(p);
                    check(WeekSplit.GROUPS.contains(group), day(i) + " 首个动作须对应胸、背、肩或腿");
                    check(covered.size() == 4 || covered.add(group), day(i) + " 分化部位重复，请先覆盖其余部位");

                }
                List<Exercise> choices = choices(draft, i);
                String focus = survey.get(STYLE).overrides.get(i);
                boolean matched = focus == null;
                for (Entry e : p.entries) {
                    Exercise x = State.require(choices, e.exerciseId);
                    if (x.muscle.equals(focus)) matched = true;
                }
                check(matched, day(i) + " 缺少指定部位动作");
            }
            Training.validatePlan(training(p, i), p);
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
            } else {
                if (split() && !linked(i)) p.title = "练" + focus(p).substring(0, 1) + "日";
                Training.applyPlan(training(p, i), p);
            }
        }
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
