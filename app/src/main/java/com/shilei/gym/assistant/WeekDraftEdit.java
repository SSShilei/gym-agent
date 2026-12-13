package com.shilei.gym.assistant;

import static com.shilei.gym.agent.WeekSurvey.Key.AVAILABILITY;
import static com.shilei.gym.assistant.WeekPlanner.check;
import static com.shilei.gym.data.Models.*;
import com.shilei.gym.assistant.WeekPlanner.Draft;
import com.shilei.gym.data.State;
import com.shilei.gym.training.PlanFill;
import com.shilei.gym.training.Training;
import java.util.*;

/** Local staging area for one day. Never attach PlanFill.apply or undo to the live calendar. */
final class WeekDraftEdit {
    private final WeekPlanner planner;
    private final Draft source;
    private final int day;
    private final State local = new State();
    private final Plan plan;

    WeekDraftEdit(WeekPlanner planner, Draft source, int day) {
        this.planner = planner;
        this.source = source;
        this.day = day;
        verify();
        plan = source.plans[day] == null ? planner.newPlan(day) : source.plans[day];
        State venue = WeekVenues.at(planner.state, plan.venueId);
        local.exercises = venue.exercises;
        local.profiles = venue.profiles;
        local.venues = venue.venues;
        local.plans.add(plan);
    }

    private void verify() {
        planner.current(source);
        check(!source.applied && source.selected.contains(day) && !planner.linked(day)
                && planner.survey.get(AVAILABILITY).days.contains(day), "请先核对可编辑的训练日");
    }

    Draft reorder(String id, int offset) {
        verify();
        Draft next = WeekPlanner.derive(source);
        List<Entry> entries = next.plans[day].entries;
        int from = entries.indexOf(State.require(entries, id));
        if (offset == 0) {
            entries.remove(from);
            if (entries.isEmpty()) next.plans[day] = null;
        } else {
            int to = from + offset;
            check(Math.abs(offset) == 1 && to >= 0 && to < entries.size(), "请重新核对动作顺序");
            Collections.swap(entries, from, to);
        }
        return next;
    }

    Draft rest(int seconds) {
        verify();
        var preview = PlanFill.rest(local, plan, seconds);
        check(preview.rows > 0, "没有可变更的普通工作组");
        Draft next = WeekPlanner.derive(source);
        next.plans[day].entries = preview.result().entries;
        return next;
    }

    Draft replace(String entryId, String exerciseId) {
        verify();
        Entry old = State.require(plan.entries, entryId);
        Exercise ref = State.require(planner.choices(source, day), exerciseId);
        check(ref.enabled && !old.exerciseId.equals(ref.id) && ref.timed == old.timed,
                "动作的计量方式或器械条件不匹配");
        check(old.supersetId == null && old.sets.stream().allMatch(row ->
                PlanFill.ordinary(row) || row.warmup && row.automatic && !row.edited),
                "该项包含特殊训练组，请在动作详情中核对");
        Draft next = WeekPlanner.derive(source);
        Entry item = State.require(next.plans[day].entries, entryId);
        item.exerciseId = ref.id;
        item.name = ref.name;
        item.load = ref.load;
        item.equipment = ref.equipment;
        // The exercise slot and reps persist. Load and automatic warm-ups belong to the old movement.
        item.sets.removeIf(row -> row.warmup);
        for (SetRow row : item.sets) row.grams = null;
        Training.validatePlan(local, next.plans[day]);
        return next;
    }

    record Target(int sets, Integer grams, int min, int max, int rest) {}

    final class Action {
        final Entry entry;
        final boolean adding;
        final Target original;
        private final State sandbox = new State();
        private final Plan single = new Plan();

        Action(String id, Exercise addition) {
            adding = id == null;
            if (adding) {
                Exercise x = State.require(planner.choices(source, day), addition.id);
                int count = x.timed ? 30 : 8;
                entry = planner.entry(day, x.id, 3, count, count, 60, null);
            } else {
                entry = State.require(plan.entries, id);
                State.require(planner.choices(source, day), entry.exerciseId);
            }
            SetRow first = entry.sets.stream().filter(PlanFill::ordinary).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("没有可统一编辑的普通组"));
            original = new Target(PlanFill.groupCount(entry), first.grams, first.count,
                    first.maxCount == null ? first.count : first.maxCount, first.restSeconds);
            // Scope the fill preview to one entry. Calendar dates, metadata and unrelated entries stay untouched.
            single.day = plan.day;
            single.entries.add(entry);
            sandbox.plans.add(single);
            sandbox.profiles = local.profiles;
            sandbox.exercises = local.exercises;
            sandbox.venues = local.venues;
        }

        Integer step(Integer grams, int direction) {
            return new PlanFill.Draft(sandbox, single, entry.id).step(grams, direction);
        }

        Draft update(Target target) {
            verify();
            check(adding || !target.equals(original), "参数未变化");
            check(target.min > 0 && target.min <= target.max && target.max <= 3600, "请检查目标范围");
            var fill = new PlanFill.Draft(sandbox, single, entry.id);
            fill.resize(target.sets);
            boolean weight = !Objects.equals(target.grams, original.grams);
            boolean count = target.min != original.min;
            if (weight) fill.fill(PlanFill.Field.WEIGHT, target.grams);
            if (count) fill.fill(PlanFill.Field.COUNT, target.min);
            if (target.rest != original.rest) fill.fill(PlanFill.Field.REST, target.rest);
            Entry edited = fill.snapshot();
            for (SetRow row : edited.sets) if (PlanFill.ordinary(row)) {
                if (count) row.minCount = target.min;
                if (target.max != original.max) row.maxCount = target.max;
            }
            if (weight || count) Training.warmup(local, edited);
            Draft next = WeekPlanner.derive(source);
            if (next.plans[day] == null) next.plans[day] = planner.newPlan(day);
            Plan result = next.plans[day];
            if (adding) result.entries.add(edited);
            else result.entries.set(result.entries.indexOf(State.require(result.entries, entry.id)), edited);
            Training.validatePlan(local, result);
            return next;
        }
    }
}
