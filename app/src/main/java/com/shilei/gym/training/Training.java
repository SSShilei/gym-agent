package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.TrainingChecks.*;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;

import com.google.gson.Gson;
import com.shilei.gym.data.Models;
import com.shilei.gym.data.State;

import java.time.Instant;
import java.time.ZoneId;
import java.util.*;

/** Call commands on the current repository transaction's detached State. */
public final class Training {
    private Training() {}
    private static final Gson GSON = new Gson();

    static <T> T copy(T object, Class<T> type) {
        return GSON.fromJson(GSON.toJson(object), type);
    }

    /** All entries for settings. For picking a new action, use search. */
    public static List<Exercise> exercises(State s) {
        List<Exercise> result = Catalog.builtIns();
        for (Exercise e : s.exercises) result.add(copy(e, Exercise.class));
        return result;
    }

    public static List<Exercise> search(State s, String text, String muscle, String equipment) {
        String query = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        List<Exercise> result = new ArrayList<>();
        Profile p = profile(s);
        for (Exercise e : exercises(s)) {
            if (!e.enabled || !available(p, e.equipment)) continue;
            if (muscle != null && !muscle.isEmpty() && !e.muscle.equals(muscle)) continue;
            if (equipment != null && !equipment.isEmpty() && !e.equipment.equals(equipment)) continue;
            if ((e.name + " " + e.aliases + " " + e.id).toLowerCase(Locale.ROOT).contains(query))
                result.add(e);
        }
        return result;
    }

    public static Profile profile(State s) {
        return s.profiles.isEmpty() ? Catalog.defaults() : copy(s.profiles.get(0), Profile.class);
    }

    public static void saveProfile(State s, Profile input) {
        Profile p = copy(input, Profile.class);
        checkProfile(p);
        if (!s.profiles.isEmpty()) {
            Profile old = s.profiles.get(0);
            check(old.id.equals(p.id) && old.revision == p.revision, "器械设置已变更");
        }
        for (Exercise e : exercises(s)) gear(p, e.equipment);
        for (Gear g : p.gear) g.levels = new ArrayList<>(new TreeSet<>(g.levels));
        p.warmupPercent = new ArrayList<>(new TreeSet<>(p.warmupPercent));
        p.revision++;
        Equipment.syncInactive(s, p);
        s.profiles.clear();
        s.profiles.add(p);
        Venue venue = Equipment.current(s);
        if (venue != null) {
            venue.profile = copy(p, Profile.class);
            venue.revision++;
        }
    }

    public static void saveExercise(State s, Exercise input) {
        Exercise e = copy(input, Exercise.class);
        checkExercise(e, profile(s));
        for (Exercise system : Catalog.builtIns()) check(!system.id.equals(e.id), "内置动作不可覆盖");
        for (int i = 0; i < s.exercises.size(); i++) {
            Exercise old = s.exercises.get(i);
            if (!old.id.equals(e.id)) continue;
            check(old.revision == e.revision, "动作已变更");
            check(old.timed == e.timed && old.load == e.load && old.equipment.equals(e.equipment),
                    "变更计量或器械请新建动作");
            e.revision++;
            s.exercises.set(i, e);
            return;
        }
        check(e.revision == 1, "自建动作已不存在");
        Equipment.syncInactive(s, profile(s));
        s.exercises.add(e);
    }

    public static SetRow target(Integer grams, int count, int restSeconds, boolean warmup) {
        SetRow r = new SetRow();
        r.grams = grams;
        r.count = count;
        r.restSeconds = restSeconds;
        r.warmup = warmup;
        r.edited = warmup;
        return r;
    }

    private static Entry describe(State s, String exerciseId) {
        Exercise e = State.require(exercises(s), exerciseId);
        check(e.enabled && available(profile(s), e.equipment), "该动作或器械已停用");
        Entry entry = new Entry();
        entry.exerciseId = exerciseId;
        entry.name = e.name;
        entry.timed = e.timed;
        entry.load = e.load;
        entry.equipment = e.equipment;
        return entry;
    }

    /** Creates work sets only. Call warmup explicitly to generate suggestions. */
    public static Entry entry(State s, String exerciseId, int sets, Integer grams, int count, int restSeconds) {
        Entry e = describe(s, exerciseId);
        check(sets > 0 && sets <= MAX_SETS, "工作组数应为 1 至 " + MAX_SETS);
        for (int i = 0; i < sets; i++) {
            SetRow r = target(grams, count, restSeconds, false);
            checkRow(e, r, false);
            e.sets.add(r);
        }
        return e;
    }

    static int snap(Gear gear, int desired) {
        if (gear.levels.isEmpty()) {
            if (gear.stepGrams == 0) return -1;
            return gear.minGrams + Math.max(0, desired - gear.minGrams) / gear.stepGrams * gear.stepGrams;
        }
        TreeSet<Integer> available = new TreeSet<>(gear.levels);
        available.removeIf(n -> n < gear.minGrams);
        if (available.isEmpty()) return -1;
        Integer lower = available.floor(desired);
        return lower == null ? available.first() : lower;
    }

    /** Recalculate only pending auto rows. Never recreate a skipped suggestion. */
    public static void warmup(State s, Entry e) {
        warmup(Equipment.reachable(s), e);
    }

    private static void warmup(Profile p, Entry e) {
        Gear g = gear(p, e.equipment);
        Set<Integer> kept = new HashSet<>();
        List<SetRow> reusable = new ArrayList<>();
        SetRow first = null;
        for (SetRow r : e.sets) {
            if (r.warmup) {
                if (r.status == Status.PENDING && r.automatic && !r.edited) reusable.add(r);
                else kept.add(r.grams);
            } else if (first == null) first = r;
        }
        SortedSet<Integer> desired = new TreeSet<>();
        if (!Boolean.FALSE.equals(e.warmupEnabled) && first != null && first.status == Status.PENDING && first.grams != null && g.enabled
                && e.load != Load.BODY && e.load != Load.ASSISTED) {
            for (int percent : p.warmupPercent) {
                int level = snap(g, (int) ((long) first.grams * percent / 100));
                if (level >= 0 && level < first.grams && !kept.contains(level)) desired.add(level);
            }
        }
        // A later edit must not remove rows after the first work set was logged.
        if (first != null && first.status != Status.PENDING) return;
        check(e.sets.size() - reusable.size() + desired.size() <= MAX_SETS, "热身后组数超限");
        e.sets.removeAll(reusable);
        int position = first == null ? e.sets.size() : e.sets.indexOf(first);
        int i = 0;
        for (int grams : desired) {
            SetRow r = i < reusable.size() ? reusable.get(i) : new SetRow();
            r.warmup = r.automatic = true;
            r.grams = grams;
            r.count = Math.min(first.count, e.timed ? 30 : 8);
            r.restSeconds = Math.min(first.restSeconds, 60);
            e.sets.add(position++, r);
            i++;
        }
    }

    public static Plan editPlan(State s, String day) {
        checkDay(day);
        Plan existing = s.plan(day);
        if (existing != null) return copy(existing, Plan.class);
        Plan blank = new Plan();
        blank.day = day;
        return blank;
    }

    public static Plan copyLast(State s, String day) {
        Plan plan = editPlan(s, day);
        List<Session> history = history(s);
        check(!history.isEmpty(), "还没有已完成的训练");
        plan.entries.clear();
        plan.source = "copy";
        plan.templateId = plan.scheduleId = plan.rotationSlotId = plan.venueId = plan.title = null;
        for (Entry actual : history.get(0).entries) {
            // Copy every work target, including unfinished targets skipped on finish.
            if (actual.sets.stream().noneMatch(r -> !r.warmup)) continue;
            Entry e = describe(s, actual.exerciseId);
            for (SetRow row : actual.sets) {
                SetRow r = target(row.grams, row.count, row.restSeconds, row.warmup);
                r.automatic = row.automatic;
                r.edited = row.edited;
                e.sets.add(r);
            }
            plan.entries.add(e);
        }
        check(!plan.entries.isEmpty(), "上次训练没有可复制的工作组");
        return plan;
    }

    public static void validatePlan(State s, Plan plan) {
        checkPlan(s, plan, true, new HashSet<>());
    }

    public static Plan applyPlan(State s, Plan proposal) {
        return storePlan(s, proposal, false);
    }

    /** Allow incremental removal of entries disabled by equipment changes. */
    public static Plan editManual(State s, Plan proposal) {
        return storePlan(s, proposal, true);
    }

    private static Plan storePlan(State s, Plan proposal, boolean repair) {
        Plan next = copy(proposal, Plan.class);
        Plan current = s.plan(next.day);
        boolean allowExisting = repair && current != null && "manual".equals(next.source);
        Set<String> ids = new HashSet<>();
        for (Plan other : s.plans) {
            if (other == current) continue;
            ids.add(other.id);
            for (Entry e : other.entries) {
                ids.add(e.id);
                for (SetRow r : e.sets) ids.add(r.id);
            }
        }
        checkPlan(s, next, !allowExisting, ids);
        if (allowExisting) {
            Set<String> legal = new HashSet<>();
            for (Exercise x : search(s, "", "", "")) legal.add(x.id);
            long previous = current.entries.stream().filter(e -> !legal.contains(e.exerciseId)).count();
            int left = 0;
            for (Entry entry : next.entries) if (!legal.contains(entry.exerciseId)) {
                left++;
                Entry old = State.require(current.entries, entry.id);
                check(GSON.toJson(entry).equals(GSON.toJson(old)), "请先替换或移除已停用的动作");
            }
            check(left == 0 || left < previous, "请先替换或移除已停用的动作");
        }
        if (current == null) {
            check(next.revision == 1, "计划已被删除，请刷新");
            s.plans.add(next);
        } else {
            check(current.id.equals(next.id) && current.revision == next.revision, "计划版本已变化");
            next.revision++;
            s.plans.set(s.plans.indexOf(current), next);
        }
        s.restDays.removeIf(d -> d.day.equals(next.day));
        return next;
    }

    public static void deletePlan(State s, String day) {
        check(s.plans.remove(s.plan(day)), "计划不存在");
    }

    public static int estimateSeconds(State s, Plan plan) {
        validatePlan(s, plan);
        Profile p = profile(s);
        long seconds = 0;
        String previousGear = null;
        int rest = 0;
        for (Workout.Turn t : Workout.order(plan.entries)) {
            Entry e = t.entry();
            SetRow r = t.row();
            int change = previousGear != null && !previousGear.equals(e.equipment) ? p.switchSeconds : 0;
            int count = r.maxCount == null ? r.count : r.maxCount;
            seconds += Math.max(rest, change) + (long) count * (e.timed ? 1 : p.secondsPerRep);
            previousGear = e.equipment;
            rest = t.rest() ? r.restSeconds : 0;
        }
        check(seconds <= Integer.MAX_VALUE, "计划时长超出范围");
        return (int) seconds;
    }

    public record Time(long wall, long elapsed, int boot, String zone) {
        public static Time now(Context context) {
            int boot;
            try {
                boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            } catch (SecurityException restricted) {
                boot = -1;
            }
            return new Time(System.currentTimeMillis(), SystemClock.elapsedRealtime(), boot,
                    ZoneId.systemDefault().getId());
        }

        public String day() {
            return Instant.ofEpochMilli(wall).atZone(ZoneId.of(zone)).toLocalDate().toString();
        }
    }

    public static Session start(State s, Plan seen, Time time) {
        return start(s, seen, time, null);
    }

    public static Session start(State s, Plan seen, Time time, Integer weightGrams) {
        return start(s, seen, time, weightGrams, false);
    }

    public static Session start(State s, Plan seen, Time time, Integer weightGrams, boolean reorder) {
        Session running = s.active();
        if (running != null) return running;
        Plan p = s.plan(seen.day);
        check(p != null && p.id.equals(seen.id) && p.revision == seen.revision, "请刷新后重新开始");
        Long revision = reorder ? Planning.earlyRotation(s, p) : null;
        check(!reorder || revision != null, "轮换已变化，请重新确认");
        Session w = begin(s, p, time, weightGrams);
        w.reorderRevision = revision;
        return w;
    }

    static Session begin(State s, Plan p, Time time, Integer weightGrams) {
        validatePlan(s, p);
        Venue venue = Equipment.current(s);
        check(p.venueId == null || venue != null && p.venueId.equals(venue.id), "请切换到计划指定的场地");
        Profile frozen = Equipment.reachable(s);
        if (venue != null && !venue.plates.isEmpty()) for (Entry e : p.entries) {
            if (!"杠铃".equals(e.equipment)) continue;
            for (SetRow row : e.sets) {
                check(row.grams == null || gear(frozen, e.equipment).levels.contains(row.grams),
                        e.name + " 配片不可达，请先修改目标");
            }
        }
        Workout.weigh(s, time, weightGrams);
        Session w = new Session();
        w.frozenProfile = frozen;
        w.day = time.day();
        w.startedAt = time.wall;
        w.zone = time.zone;
        w.snapshot = copy(p, Plan.class);
        if (venue != null) w.snapshot.venueId = venue.id;
        for (Entry original : p.entries) {
            Entry e = copy(original, Entry.class);
            e.sourceId = original.id;
            e.id = Models.id();
            for (SetRow row : e.sets) {
                row.sourceId = row.id;
                row.id = Models.id();
            }
            w.entries.add(e);
        }
        Workout.select(w, w.entries.get(0));
        if (s.local("started", w.day) == null) {
            Local marker = new Local();
            marker.kind = "started";
            marker.id = marker.day = w.day;
            s.local.add(marker);
        }
        s.sessions.add(w);
        return w;
    }

    static Session active(State s, String sessionId) {
        Session w = State.require(s.sessions, sessionId);
        check(w.phase == Phase.ACTIVE, "本场训练已结束");
        return w;
    }

    static Entry owner(Session w, String setId) {
        for (Entry e : w.entries)
            for (SetRow r : e.sets)
                if (r.id.equals(setId)) return e;
        throw new IllegalArgumentException("训练组已变更");
    }

    public static void complete(State s, String sessionId, String setId, Integer grams, int count, Time time) {
        complete(s, sessionId, setId, grams, count, time, null, null);
    }

    public static void complete(State s, String sessionId, String setId, Integer grams, int count,
                                Time time, String effortScale, Integer effortHalf) {
        Session w = active(s, sessionId);
        Entry e = owner(w, setId);
        SetRow r = State.require(e.sets, setId);
        check(r.status == Status.PENDING, "该组已处理");
        checkValues(e, grams, count);
        checkEffort(effortScale, effortHalf);
        check(!r.warmup || effortScale == null, "热身组不记用力程度");
        r.effortScale = effortScale;
        r.effortHalf = effortHalf;
        r.actualGrams = grams;
        r.actualCount = count;
        r.completedAt = time.wall;
        r.status = Status.DONE;
        w.rest = Workout.advance(w, e, r) ? timer(setId, r.restSeconds, time) : null;
        Workout.timerChanged(w);
        w.lastSetId = setId;
        w.undoRevision = ++w.revision;
    }

    public static void skip(State s, String sessionId, String setId) {
        Session w = active(s, sessionId);
        Entry e = owner(w, setId);
        SetRow r = State.require(e.sets, setId);
        check(r.status == Status.PENDING, "该组已处理");
        r.status = Status.SKIPPED;
        Workout.advance(w, e, r);
        w.revision++;
    }

    public static void correct(State s, String sessionId, String setId, Integer grams, int count) {
        Session w = State.require(s.sessions, sessionId);
        check(w.phase != Phase.ABANDONED, "已放弃的训练不可修改");
        Entry e = owner(w, setId);
        SetRow r = State.require(e.sets, setId);
        check(r.status == Status.DONE, "仅可更正已完成组");
        checkValues(e, grams, count);
        r.actualGrams = grams;
        r.actualCount = count;
        w.revision++;
    }

    /** Each moved row gets a new identity so callbacks on the old exercise are harmless. */
    public static Entry swap(State s, String sessionId, String entryId, String exerciseId, int count) {
        Session w = active(s, sessionId);
        Entry old = State.require(w.entries, entryId);
        Entry next = describe(s, exerciseId);
        checkFrozen(w, next.equipment);
        next.sourceId = old.sourceId;
        next.supersetId = old.supersetId;
        checkValues(next, null, count);
        for (SetRow r : old.sets) {
            if (r.status != Status.PENDING || r.warmup) continue;
            SetRow moved = target(null, count, r.restSeconds, false);
            moved.sourceId = r.sourceId;
            moved.dropId = r.dropId;
            next.sets.add(moved);
        }
        check(!next.sets.isEmpty(), "没有可替换的待做工作组");
        boolean keepsOld = old.sets.stream().anyMatch(r -> r.warmup || r.status != Status.PENDING);
        check(!keepsOld || w.entries.size() < MAX_ENTRIES, "本场动作数已达上限");
        old.sets.removeIf(r -> !r.warmup && r.status == Status.PENDING);
        for (SetRow r : old.sets) if (r.status == Status.PENDING) r.status = Status.SKIPPED;
        int index = w.entries.indexOf(old);
        if (old.sets.isEmpty()) w.entries.set(index, next);
        else w.entries.add(index + 1, next);
        Workout.select(w, next);
        w.revision++;
        return next;
    }

    public static void addSet(State s, String sessionId, String entryId, SetRow input) {
        Session w = active(s, sessionId);
        Entry e = State.require(w.entries, entryId);
        check(e.sets.size() < MAX_SETS, "本动作组数已达上限");
        checkRow(e, input, false);
        SetRow r = target(input.grams, input.count, input.restSeconds, input.warmup);
        int index = e.sets.size();
        if (r.warmup) {
            for (int i = 0; i < e.sets.size(); i++) {
                SetRow work = e.sets.get(i);
                if (!work.warmup && work.status == Status.PENDING) {
                    index = i;
                    break;
                }
            }
        }
        e.sets.add(index, r);
        if (w.focusSetId == null) Workout.select(w, e);
        w.revision++;
    }

    public static void editSet(State s, String sessionId, String setId, SetRow target, boolean recalculate) {
        Session w = active(s, sessionId);
        Entry e = owner(w, setId);
        SetRow r = State.require(e.sets, setId);
        check(r.status == Status.PENDING, "只能编辑待做组");
        checkRow(e, target, false);
        r.grams = target.grams;
        r.count = target.count;
        r.restSeconds = target.restSeconds;
        r.edited = true;
        if (recalculate) {
            warmup(w.frozenProfile == null ? Equipment.reachable(s) : w.frozenProfile, e);
            if (e.id.equals(w.focusEntryId) && e.sets.stream().noneMatch(row -> row.id.equals(w.focusSetId)))
                Workout.select(w, e);
        }
        w.revision++;
    }

    private static Rest timer(String setId, int seconds, Time now) {
        if (seconds == 0) return null;
        Rest r = new Rest();
        r.setId = setId;
        r.seconds = seconds;
        r.boot = now.boot;
        r.wallEnd = now.wall + seconds * 1000L;
        r.elapsedEnd = now.elapsed + seconds * 1000L;
        return r;
    }

    public static int remaining(Rest r, Time now) {
        if (r == null) return 0;
        long millis = r.boot >= 0 && r.boot == now.boot
                ? r.elapsedEnd - now.elapsed : r.wallEnd - now.wall;
        return (int) Math.max(0, Math.min(r.seconds, (millis + 999) / 1000));
    }

    public static void adjustRest(State s, String sessionId, int deltaSeconds, Time now) {
        Session w = active(s, sessionId);
        if (w.rest == null) return;
        Workout.timerChanged(w);
        long adjusted = (long) remaining(w.rest, now) + deltaSeconds;
        w.rest = timer(w.rest.setId, (int) Math.max(0, Math.min(3600, adjusted)), now);
        Workout.updateControls(w);
    }

    public static Session finish(State s, String sessionId, boolean skipRemaining, Time now) {
        Session w = State.require(s.sessions, sessionId);
        if (w.phase == Phase.COMPLETED) return w;
        check(w.phase == Phase.ACTIVE, "该场训练已放弃");
        boolean anyDone = false;
        List<SetRow> pending = new ArrayList<>();
        for (Entry e : w.entries) {
            for (SetRow row : e.sets) {
                if (row.status == Status.PENDING) pending.add(row);
                if (!row.warmup && row.status == Status.DONE) anyDone = true;
            }
        }
        check(anyDone, "请至少完成一个工作组后再结束");
        check(pending.isEmpty() || skipRemaining, "请确认是否跳过剩余组");
        for (SetRow row : pending) row.status = Status.SKIPPED;
        end(w, Phase.COMPLETED, now);
        Planning.advance(s, w);
        return w;
    }

    public static void abandon(State s, String sessionId, Time now) {
        Session w = State.require(s.sessions, sessionId);
        if (w.phase == Phase.ABANDONED) return;
        check(w.phase == Phase.ACTIVE, "该场训练已完成");
        end(w, Phase.ABANDONED, now);
    }

    private static void end(Session w, Phase phase, Time now) {
        Workout.timerChanged(w);
        w.focusEntryId = w.focusSetId = w.lastSetId = null;
        w.undoRevision = null;
        w.phase = phase;
        w.endedAt = now.wall;
        w.rest = null;
        w.revision++;
    }

    public static List<Session> history(State s) {
        List<Session> result = new ArrayList<>();
        for (Session w : s.sessions) if (w.phase == Phase.COMPLETED) result.add(w);
        result.sort(Comparator.comparingLong((Session w) -> w.endedAt).reversed().thenComparing(w -> w.id));
        return result;
    }

    public static void deleteHistory(State s, String sessionId) {
        Session w = State.require(s.sessions, sessionId);
        check(w.phase == Phase.COMPLETED, "只能删除已完成训练");
        s.sessions.remove(w);
    }

    public static void validateBackup(State s) {
        try {
            TrainingChecks.checkBackup(s);
            Planning.checkBackup(s);
            Equipment.checkBackup(s);
        } catch (NullPointerException | java.time.DateTimeException malformed) {
            throw new IllegalArgumentException("备份中的训练记录不完整");
        }
    }
}
