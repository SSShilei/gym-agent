package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.TrainingChecks.*;

import com.shilei.gym.data.State;
import java.util.*;

/** Local venue equipment and inventory. Plate count is the total across both sides. */
public final class Equipment {
    private Equipment() {}

    public static Integer step(Profile p, String equipment, Integer grams, int direction) {
        Gear g = gear(p, equipment);
        if (!g.enabled || direction == 0) return null;
        if (!g.levels.isEmpty()) {
            TreeSet<Integer> sorted = new TreeSet<>(g.levels);
            sorted.removeIf(n -> n < g.minGrams);
            if (sorted.isEmpty()) return null;
            if (grams == null) return sorted.first();
            return direction > 0 ? sorted.higher(grams) : sorted.lower(grams);
        }
        if (g.stepGrams <= 0) return null;
        if (grams == null || grams < g.minGrams) return direction > 0 ? g.minGrams : null;
        return GearWeights.adjacent(g,grams,direction);
    }

    public static void favorite(State s, String exerciseId) {
        State.require(Training.exercises(s), exerciseId);
        if (!s.favorites.removeIf(f -> f.exerciseId.equals(exerciseId))) {
            Favorite f = new Favorite();
            f.exerciseId = exerciseId;
            s.favorites.add(f);
        }
    }

    public static List<Exercise> search(State s, String text, String muscle, String equipment,
                                        boolean favorites, boolean recent) {
        List<Exercise> matches = Training.search(s, text, muscle, equipment);
        if (favorites) matches.removeIf(x -> s.favorites.stream().noneMatch(f -> f.exerciseId.equals(x.id)));
        if (recent) {
            Map<String,Integer> rank = new LinkedHashMap<>();
            for (Session w : Training.history(s)) for (Entry e : w.entries)
                if (e.sets.stream().anyMatch(r -> !r.warmup && r.status == Status.DONE))
                    rank.putIfAbsent(e.exerciseId, rank.size());
            matches.removeIf(x -> !rank.containsKey(x.id));
            matches.sort(Comparator.comparingInt(x -> rank.get(x.id)));
        }
        return matches;
    }

    public static List<Exercise> alternatives(State s, Entry entry, Set<String> excluded) {
        List<Exercise> options = Training.search(s, "", "", "");
        Exercise original = State.require(Training.exercises(s), entry.exerciseId);
        Session active = s.active();
        if (active != null && active.frozenProfile != null && active.entries.stream().anyMatch(e -> e.id.equals(entry.id)))
            options.removeIf(x -> !available(active.frozenProfile, x.equipment));
        options.removeIf(x -> x.id.equals(entry.exerciseId) || excluded.contains(x.id)
                || excluded.contains(x.equipment));
        List<String> preferred = entry.alternatives == null ? Collections.emptyList() : entry.alternatives;
        options.sort(Comparator.comparingInt((Exercise x) -> preferred.contains(x.id)
                        ? preferred.indexOf(x.id) : preferred.size())
                .thenComparing(x -> !x.muscle.equals(original.muscle))
                .thenComparing(x -> !pattern(x).equals(pattern(original)))
                .thenComparing(x -> x.timed != entry.timed)
                .thenComparing(x -> x.load != entry.load));
        return options;
    }

    private static String pattern(Exercise e) {
        for (String motion : new String[]{"卧推", "下拉", "划船", "深蹲", "推举", "弯举", "提踵", "飞鸟", "硬拉"})
            if (e.name.contains(motion)) return motion;
        return e.id;
    }

    public record Plates(Map<Integer,Integer> eachSide, Integer lower, Integer upper, boolean exact) {}

    private static void inventory(Venue v) {
        check(v.barGrams > 0 && v.barGrams <= 500_000 && v.plates.size() <= 20, "杆重或杠片种类无效");
        GearWeights.ticks(v.barGrams,v.barMilliLb);
        GearWeights.validate(v.plateMilliLb,v.plates.keySet());
        int pairs = 0;
        for (Map.Entry<Integer,Integer> item : v.plates.entrySet()) {
            check(item.getKey() > 0 && item.getKey() <= 500_000
                    && item.getValue() >= 0 && item.getValue() <= 200, "杠片重量或数量无效");
            pairs += item.getValue() / 2;
        }
        check(pairs <= 200, "杠片超过 200 对");
    }

    private static boolean better(List<Integer> a, List<Integer> b) {
        if (b == null || a.size() != b.size()) return b == null || a.size() < b.size();
        for (int i = 0; i < a.size(); i++)
            if (!a.get(i).equals(b.get(i))) return a.get(i) > b.get(i);
        return false;
    }

    /** Sparse bounded knapsack, descending denominations provide a deterministic tie-breaker. */
    public static Plates plates(Venue v, int grams) {
        check(grams >= 0 && grams <= 5_000_000, "配片目标无效");
        TreeMap<Integer,List<Integer>> reachable = combinations(v,grams);
        Map<Integer,Integer> result = new LinkedHashMap<>();
        for (int size : reachable.getOrDefault(grams, Collections.emptyList()))
            result.put(size, result.getOrDefault(size, 0) + 1);
        return new Plates(result, reachable.lowerKey(grams), reachable.higherKey(grams), reachable.containsKey(grams));
    }

    /** New gear is local to the edited venue. Other venues get a disabled, independent copy. */
    private static boolean completeProfile(Profile target, Profile known) {
        Set<String> names = new HashSet<>();
        for (Gear g : target.gear) names.add(g.name);
        List<Gear> missing = new ArrayList<>();
        for (Gear g : known.gear) if (names.add(g.name)) {
            Gear copy = Training.copy(g, Gear.class);
            copy.enabled = false;
            missing.add(copy);
        }
        check(names.size() <= 200, "器械数量过多");
        target.gear.addAll(missing);
        return !missing.isEmpty();
    }

    static void syncInactive(State state, Profile known) {
        for (Venue v : state.venues)
            if (!v.active && completeProfile(v.profile, known)) v.revision++;
    }

    static void validate(State s, Venue venue) {
        inventory(venue);
        check(venue.name != null && !venue.name.trim().isEmpty() && venue.name.length() <= 100, "场地名称无效");
        checkProfile(venue.profile);
        if (!venue.plates.isEmpty()) loads(venue, gear(venue.profile, "杠铃"));
        for (Exercise exercise : Training.exercises(s)) gear(venue.profile, exercise.equipment);
    }

    public static void save(State s, Venue venue) {
        Venue next = Training.copy(venue, Venue.class);
        completeProfile(next.profile, Training.profile(s));
        validate(s, next);
        for (int i = 0; i < s.venues.size(); i++) {
            Venue current = s.venues.get(i);
            if (!current.id.equals(next.id)) continue;
            check(current.revision == next.revision, "场地已修改");
            next.revision++;
            next.active = current.active;
            s.venues.set(i, next);
            if (next.active) activate(s, next.id);
            return;
        }
        check(next.revision == 1, "场地已删除");
        next.active = false;
        s.venues.add(next);
    }

    /** Freeze reachable barbell loads for a session, leaving the editable venue profile intact. */
    static Profile reachable(State s) {
        Profile profile = Training.profile(s);
        Venue venue = current(s);
        if (venue == null || venue.plates.isEmpty()) return profile;
        Gear bar = gear(profile, "杠铃");
        bar.levels = loads(venue, bar);
        bar.stepGrams = 0;
        bar.stepMilliLb = null;
        bar.levelMilliLb = null;
        return profile;
    }

    // Use exact ticks as the search key. Rounding a plate before adding its pair changes the total.
    private static TreeMap<Integer,List<Integer>> combinations(Venue v, Integer target) {
        inventory(v);
        boolean paths = target != null;
        TreeMap<Long,List<Integer>> exact = new TreeMap<>();
        exact.put(GearWeights.ticks(v.barGrams,v.barMilliLb), Collections.emptyList());
        for (int size : new TreeSet<>(v.plates.keySet()).descendingSet()) {
            long pairWeight = 2 * GearWeights.ticks(size,GearWeights.marking(v.plateMilliLb,size));
            for (int pair = 0; pair < v.plates.get(size) / 2; pair++) {
                for (long weight : new ArrayList<>(exact.descendingKeySet())) {
                    long next = weight + pairWeight;
                    if (next > GearWeights.LIMIT || paths && GearWeights.grams(weight) >= target) continue;
                    if (paths) {
                        List<Integer> candidate = new ArrayList<>(exact.get(weight));
                        candidate.add(size);
                        if (better(candidate,exact.get(next))) exact.put(next,candidate);
                    } else exact.put(next,Collections.emptyList());
                    check(exact.size() <= (paths ? 20000 : 1000),
                            paths ? "档位组合过多，请减少杠片种类" : "可达重量超过 1000 档，请减少杠片种类");
                }
            }
        }
        TreeMap<Integer,List<Integer>> totals = new TreeMap<>();
        exact.forEach((weight,parts) -> {
            int grams = GearWeights.grams(weight);
            if (better(parts,totals.get(grams))) totals.put(grams,parts);
        });
        return totals;
    }

    private static List<Integer> loads(Venue v, Gear bar) {
        var all = combinations(v,null).navigableKeySet();
        all.removeIf(n -> n < bar.minGrams || (!bar.levels.isEmpty() && !bar.levels.contains(n)));
        return new ArrayList<>(all);
    }

    public static List<String> conflicts(State s, String venueId) {
        Venue venue = State.require(s.venues, venueId);
        List<String> warnings = new ArrayList<>();
        List<Integer> weights = venue.plates.isEmpty() ? null : loads(venue, gear(venue.profile, "杠铃"));
        for (Plan p : s.plans) for (Entry e : p.entries) {
            if (!available(venue.profile, e.equipment)) warnings.add(p.day + " · " + e.name);
            else if ("杠铃".equals(e.equipment) && weights != null
                    && e.sets.stream().anyMatch(r -> r.grams != null && !weights.contains(r.grams)))
                warnings.add(p.day + " · " + e.name + " 杠片不足");
        }
        return warnings;
    }

    static void checkBackup(State s) {
        Set<String> ids = new HashSet<>();
        Set<String> exercises = new HashSet<>();
        List<Exercise> library = Training.exercises(s);
        for (Favorite f : s.favorites) {
            item(f, ids);
            State.require(library, f.exerciseId);
            check(exercises.add(f.exerciseId), "动作收藏重复");
        }
        // Older V2 datasets may predate synchronization. Repair the detached import, not session snapshots.
        syncInactive(s, Training.profile(s));
        boolean active = false;
        for (Venue venue : s.venues) {
            item(venue, ids);
            validate(s, venue);
            if (venue.active) {
                check(!active, "当前场地重复");
                active = true;
            }
        }
    }

    static Venue current(State s) {
        for (Venue v : s.venues) if (v.active) return v;
        return null;
    }

    public static void activate(State s, String venueId) {
        Venue venue = State.require(s.venues, venueId);
        check(s.active() == null, "请先结束当前训练再切换场地");
        completeProfile(venue.profile, Training.profile(s));
        validate(s, venue);
        if (current(s) == null && !s.profiles.isEmpty()) {
            Venue old = new Venue();
            old.name = "默认场地";
            old.profile = Training.profile(s);
            s.venues.add(old);
        }
        for (Venue v : s.venues) v.active = v == venue;
        s.profiles.clear();
        Training.saveProfile(s, venue.profile);
    }
}
