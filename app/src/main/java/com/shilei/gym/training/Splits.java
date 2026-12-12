package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.TrainingChecks.*;

import com.shilei.gym.data.State;
import java.util.*;

/** Independent saved selections, never aliases of the dated plan for today. */
public final class Splits {
    private Splits() {}
    public static final List<String> KEYS = Collections.unmodifiableList(Arrays.asList(
            "chest", "back", "shoulder", "legs", "free"));
    private static final String[] TITLES = {"练胸日", "练背日", "练肩日", "练腿日", "自由训练"};
    private static final String[][] CHOICES = {
            {"bench-press", "incline-dumbbell", "dumbbell-fly", "push-up", "pushdown", "triceps-extension"},
            {"lat-pulldown", "barbell-row", "straight-pulldown", "dumbbell-curl", "deadlift", "cable-row"},
            {"overhead-press", "lateral-raise", "rear-fly", "face-pull", "front-raise", "shoulder-press"},
            {"squat", "romanian-deadlift", "lunge", "calf-raise", "leg-extension", "bridge"},
            {}
    };

    private static int index(String key) {
        int i = KEYS.indexOf(key);
        check(i >= 0, "训练类别无效");
        return i;
    }

    public static String title(String key) { return TITLES[index(key)]; }

    public static List<String> recommended(String key) {
        String[] choices = CHOICES[index(key)];
        return new ArrayList<>(Arrays.asList(choices).subList(0, Math.min(4, choices.length)));
    }

    public static List<String> candidates(String key) {
        String[] choices = CHOICES[index(key)];
        return new ArrayList<>(Arrays.asList(choices).subList(Math.min(4, choices.length), choices.length));
    }

    public static Split get(State s, String key) {
        for (Split d : s.splits) if (d.id.equals(key)) return Training.copy(d, Split.class);
        Split d = new Split();
        d.id = key;
        reset(d);
        return d;
    }

    public static void reset(Split d) { d.selected = recommended(d.id); }

    public static Entry target(State s, Split d, String exerciseId) {
        for (Entry e : d.targets)
            if (e.exerciseId.equals(exerciseId)) return Training.copy(e, Entry.class);
        Exercise ref = State.require(Training.exercises(s), exerciseId);
        Entry e = new Entry();
        e.exerciseId = ref.id;
        e.name = ref.name;
        e.load = ref.load;
        e.timed = ref.timed;
        e.equipment = ref.equipment;
        int sets = recommended(d.id).contains(exerciseId) ? 3 : 2;
        for (int i = 0; i < sets; i++) e.sets.add(Training.target(null, e.timed ? 30 : 10, 90, false));
        return e;
    }

    public static void put(Split d, Entry entry) {
        d.targets.removeIf(e -> e.exerciseId.equals(entry.exerciseId));
        d.targets.add(Training.copy(entry, Entry.class));
        if (!d.selected.contains(entry.exerciseId)) d.selected.add(entry.exerciseId);
    }

    static void validate(State s, Split d) {
        index(d.id);
        check(d.selected.size() <= MAX_ENTRIES && new HashSet<>(d.selected).size() == d.selected.size(),
                "请检查已选动作数量或重复项");
        List<Exercise> library = Training.exercises(s);
        for (String id : d.selected) State.require(library, id);
        Set<String> ids = new HashSet<>();
        for (Entry e : d.targets) {
            check(ids.add(e.exerciseId), "动作参数重复");
            Plan plan = new Plan();
            plan.day = "2000-01-01";
            plan.entries.add(e);
            checkPlan(s, plan, false, new HashSet<>());
        }
    }

    public static void save(State s, Split d) {
        validate(s, d);
        check(get(s, d.id).revision == d.revision, "训练选择已变更");
        Split saved = Training.copy(d, Split.class);
        saved.revision++;
        s.splits.removeIf(old -> old.id.equals(saved.id));
        s.splits.add(saved);
    }

    public static Plan preview(State s, Split d, String day) {
        check(!d.selected.isEmpty(), "请先选择至少一个动作");
        Plan plan = new Plan();
        plan.day = day;
        plan.title = title(d.id);
        plan.source = "split-" + d.id;
        for (String id : d.selected) {
            Entry e = target(s, d, id);
            e.slotId = d.id + "-" + id;
            Training.warmup(s, e);
            plan.entries.add(e);
        }
        Training.validatePlan(s, plan);
        return plan;
    }

    public static Session start(State s, String key, Training.Time time, Integer weightGrams) {
        if (s.active() != null) return s.active();
        return Training.begin(s, preview(s, get(s, key), time.day()), time, weightGrams);
    }
}
