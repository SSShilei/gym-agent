package com.shilei.gym.stats;

import static com.shilei.gym.data.Models.*;

import com.shilei.gym.body.Body;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Training;
import com.shilei.gym.training.MassUnit;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;

/** A local projection of one immutable repository snapshot. Nothing is persisted or sent. */
public final class TrainingStats {
    private TrainingStats() {}

    public enum Period {
        SEVEN("近 7 天"), FOUR("近 4 周"), WEEK("周"), MONTH("月"), YEAR("年"), ALL("全部");
        public final String label;
        Period(String name) { label = name; }
        public Range range(LocalDate day) {
            LocalDate first = switch (this) {
                case SEVEN -> day.minusDays(6);
                case FOUR -> day.minusDays(27);
                case WEEK -> day.with(DayOfWeek.MONDAY);
                case MONTH -> day.withDayOfMonth(1);
                case YEAR -> day.withDayOfYear(1);
                case ALL -> LocalDate.of(1, 1, 1);
            };
            LocalDate last = switch (this) {
                case WEEK -> first.plusDays(6);
                case MONTH -> first.plusMonths(1).minusDays(1);
                case YEAR -> first.plusYears(1).minusDays(1);
                default -> day;
            };
            return new Range(first.toString(), last.toString());
        }
        public LocalDate move(LocalDate date, int direction) {
            return switch (this) {
                case SEVEN -> date.plusWeeks(direction);
                case FOUR -> date.plusWeeks(4L * direction);
                case WEEK -> date.plusWeeks(direction);
                case MONTH -> date.plusMonths(direction);
                case YEAR -> date.plusYears(direction);
                case ALL -> date;
            };
        }
    }

    public record Range(String start, String end) {
        public boolean contains(String day) { return day.compareTo(start) >= 0 && day.compareTo(end) <= 0; }
    }
    public record Bucket(Range range, int groups) {}

    /** Rolling 7/28-day windows, independent of month and week boundaries. */
    public static List<Bucket> buckets(Report report, LocalDate end, boolean weeks) {
        int length = weeks ? 7 : 1;
        LocalDate start = end.minusDays(weeks ? 27 : 6);
        List<Bucket> result = new ArrayList<>();
        while (!start.isAfter(end)) {
            int n = 0;
            for (int i = 0; i < length; i++) n += report.heat.getOrDefault(start.plusDays(i).toString(),0);
            result.add(new Bucket(new Range(start.toString(),start.plusDays(length-1).toString()),n));
            start = start.plusDays(length);
        }
        return Collections.unmodifiableList(result);
    }

    public record Key(String exerciseId, Load load, boolean timed) {
        public static Key of(Entry e) { return new Key(e.exerciseId, e.load, e.timed); }
    }
    public record Evidence(String sessionId, String day, String setId, int position) {}
    public record Strength(double kg, Evidence source, Double relative, String measuredDay) {}
    public record Milestone(String title, Evidence source) {}
    public record Change(Measurement first, Measurement last, int days) {}

    public static final class Volume {
        public long gramReps, seconds, reps;
        public int known, missing;
        void add(Key key, SetRow row) {
            if (key.timed) seconds += row.actualCount;
            else if (key.load == Load.BODY) reps += row.actualCount;
            else if (row.actualGrams == null) missing++;
            else {
                known++;
                gramReps += (long) row.actualGrams * row.actualCount;
            }
        }
        public Double value(Key key) {
            if (key.timed) return (double) seconds;
            if (key.load == Load.BODY) return (double) reps;
            if (missing != 0 || known == 0) return null;
            return gramReps / 1000.0;
        }
    }

    public static Volume volume(Entry entry) {
        Volume result = new Volume();
        Key key = Key.of(entry);
        for (SetRow row : entry.sets) if (validWorkSet(row)) result.add(key, row);
        return result;
    }

    public static final class Sample {
        public final Key key;
        public final String name, day, sessionId;
        public final Volume volume = new Volume();
        public final List<Evidence> sources = new ArrayList<>();
        public Strength estimate;
        public int groups;
        Sample(Entry entry, Session session) {
            key = Key.of(entry);
            name = entry.name;
            day = session.day;
            sessionId = session.id;
        }
    }

    public static final class Report {
        public int sessions, groups, unknownDurations, due, completed, free;
        public long millis, seconds;
        public final Map<String,Integer> heat = new TreeMap<>();
        public final Map<String,Integer> muscles = new TreeMap<>(), secondary = new TreeMap<>(), planned = new TreeMap<>();
        public final Map<Key,List<Sample>> series = new LinkedHashMap<>();
        public final Map<Load,Volume> volumes = new EnumMap<>(Load.class);
        public final List<Milestone> achievements = new ArrayList<>(), records = new ArrayList<>();
        public final Map<String,Change> changes = new LinkedHashMap<>();
    }

    /** Count a parent within its own entry only, even after a repeat or split. */
    public static int groups(Entry entry, boolean planned) {
        Set<String> parents = new HashSet<>();
        int total = 0;
        for (SetRow r : entry.sets) {
            if (r.warmup || !planned && !validWorkSet(r)) continue;
            if (r.dropId == null || parents.add(r.dropId)) total++;
        }
        return total;
    }

    public static int completedGroups(Session session) {
        return session.entries.stream().mapToInt(e -> groups(e, false)).sum();
    }

    public static int plannedGroups(Plan plan) {
        return plan.entries.stream().mapToInt(e -> groups(e, true)).sum();
    }

    public static boolean validSession(Session session) {
        return session.phase == Phase.COMPLETED && session.entries.stream()
                .anyMatch(entry -> entry.sets.stream().anyMatch(TrainingStats::validWorkSet));
    }

    public static boolean validWorkSet(SetRow r) {
        return !r.warmup && r.status == Status.DONE && r.actualCount != null && r.actualCount > 0;
    }

    static List<String> helpers(String id) {
        return switch (id) {
            case "bench-press","incline-bench","dumbbell-bench","incline-dumbbell","push-up","chest-press","dip"
                    -> Arrays.asList("肩部","手臂");
            case "pull-up","chin-up","assisted-pull-up","lat-pulldown","cable-row","barbell-row",
                    "dumbbell-row","machine-row","overhead-press","shoulder-press","machine-shoulder"
                    -> Collections.singletonList("手臂");
            case "squat","front-squat","air-squat","goblet-squat","leg-press","hack-squat","lunge","split-squat"
                    -> Collections.singletonList("臀部");
            case "deadlift" -> Arrays.asList("腿部","臀部");
            case "romanian-deadlift","hip-thrust","bridge" -> Collections.singletonList("腿部");
            case "face-pull","rear-fly" -> Collections.singletonList("背部");
            default -> Collections.emptyList();
        };
    }

    private enum Metric { WEIGHT, REPS, TIME }
    private record RecordKey(Key key, Metric metric, Integer grams) {}
    private record Best(int value, String title, Evidence source) {}

    private static void consider(Map<RecordKey, Best> best, RecordKey key, int value, String title, Evidence source) {
        Best old = best.get(key);
        if (old == null || old.value < value) best.put(key, new Best(value, title, source));
    }

    private static void record(Map<RecordKey, Best> best, Sample point, SetRow r, Evidence source, MassUnit unit) {
        Key k = point.key;
        String name = point.name + " · ";
        if (k.timed) {
            consider(best, new RecordKey(k, Metric.TIME, null), r.actualCount, name + "最长 " + r.actualCount + " 秒", source);
            return;
        }
        if (k.load != Load.BODY && r.actualGrams == null) return;
        String basis = switch (k.load) {
            case ASSISTED -> "助力";
            case EACH -> "单手";
            case EXTRA -> "额外";
            case TOTAL -> "总重";
            case BODY -> "自重";
        };
        String load = basis + (k.load == Load.BODY ? "" : " " + unit.label(r.actualGrams));
        if (k.load != Load.ASSISTED && k.load != Load.BODY)
            consider(best, new RecordKey(k, Metric.WEIGHT, null), r.actualGrams, name + "最大" + load, source);
        consider(best, new RecordKey(k, Metric.REPS, r.actualGrams), r.actualCount,
                name + load + " × " + r.actualCount + " 次", source);
    }

    private static void estimate(Sample point, Entry entry, SetRow r, Evidence source, Measurement weight) {
        if (entry.load != Load.TOTAL || entry.timed || entry.supersetId != null || r.dropId != null
                || r.actualGrams == null || r.actualGrams <= 0 || r.actualCount > 10) return;
        double kg = r.actualGrams / 1000.0 * (r.actualCount == 1 ? 1 : 1 + r.actualCount / 30.0);
        if (point.estimate == null || kg > point.estimate.kg) point.estimate = new Strength(kg, source,
                weight == null ? null : kg * 1000 / weight.value, weight == null ? null : weight.day);
    }

    public static Report report(State state, Range range, String asOf) {
        return report(state,range,asOf,null);
    }

    /** Restrict every historical contribution by session identity, not merely its date. */
    static Report report(State state, Range range, String asOf, Set<String> included) {
        return report(state,range,asOf,included,MassUnit.KG);
    }

    public static Report report(State state, Range range, String asOf, Set<String> included, MassUnit unit) {
        Report result = new Report();
        Map<String,String> muscles = new HashMap<>();
        for (Exercise x : Training.exercises(state)) muscles.put(x.id, x.muscle);
        Map<String, String> plans = new HashMap<>();
        for (Plan p : state.plans) {
            if (!range.contains(p.day) || p.day.compareTo(asOf) > 0) continue;
            plans.put(p.day, p.id);
            for (Entry e : p.entries)
                result.planned.merge(muscles.getOrDefault(e.exerciseId, "未分类"), groups(e, true), Integer::sum);
        }
        result.due = plans.size();
        NavigableMap<Long, Measurement> weights = new TreeMap<>();
        for (Measurement m : Body.history(state, "体重"))
            if (m.value > 0) weights.putIfAbsent(m.measuredAt, m);
        for (String metric : Body.METRICS) {
            List<Measurement> values = Body.trend(state, metric);
            values.removeIf(m -> !range.contains(m.day));
            if (!values.isEmpty())
                result.changes.put(metric, new Change(values.get(0), values.get(values.size() - 1), values.size()));
        }

        List<Session> history = Training.history(state);
        history.sort(Comparator.comparingLong((Session s) -> s.startedAt).thenComparing(s -> s.id));
        Set<String> days = new HashSet<>(), completed = new HashSet<>();
        Map<RecordKey, Best> personal = new HashMap<>();
        for (Session w : history) {
            if (included != null && !included.contains(w.id)) continue;
            boolean inRange = range.contains(w.day);
            Map<RecordKey, Best> best = new LinkedHashMap<>();
            Map<Key,Sample> points = new LinkedHashMap<>();
            var matched = weights.lowerEntry(w.startedAt);
            int total = 0;
            Evidence first = null;
            for (Entry entry : w.entries) {
                int groups = groups(entry, false);
                if (groups == 0) continue;
                total += groups;
                Sample point = points.computeIfAbsent(Key.of(entry), key -> new Sample(entry, w));
                point.groups += groups;
                if (inRange) {
                    result.muscles.merge(muscles.getOrDefault(entry.exerciseId, "未分类"), groups, Integer::sum);
                    for (String helper : helpers(entry.exerciseId)) result.secondary.merge(helper, groups, Integer::sum);
                }
                for (int i = 0; i < entry.sets.size(); i++) {
                    SetRow row = entry.sets.get(i);
                    if (!validWorkSet(row)) continue;
                    Evidence source = new Evidence(w.id, w.day, row.id, i + 1);
                    if (first == null) first = source;
                    record(best, point, row, source, unit);
                    if (!inRange) continue;
                    point.sources.add(source);
                    point.volume.add(point.key, row);
                    if (entry.timed) result.seconds += row.actualCount;
                    else result.volumes.computeIfAbsent(entry.load, k -> new Volume()).add(point.key, row);
                    estimate(point, entry, row, source, matched == null ? null : matched.getValue());
                }
            }
            if (total == 0) continue;
            for (var item : best.entrySet()) {
                Best prior = personal.get(item.getKey()), now = item.getValue();
                if (prior == null || now.value > prior.value) {
                    personal.put(item.getKey(), now);
                    if (inRange && prior != null) result.records.add(new Milestone(now.title, now.source));
                }
            }
            if (days.add(w.day) && inRange) {
                int n = days.size();
                if (n == 1 || n == 7 || n == 30 || n % 100 == 0)
                    result.achievements.add(new Milestone(n == 1 ? "首次完成训练" : "累计训练 " + n + " 天", first));
            }
            if (!inRange) continue;
            for (Sample point : points.values()) result.series.computeIfAbsent(point.key, k -> new ArrayList<>()).add(point);
            result.sessions++;
            result.groups += total;
            result.heat.merge(w.day, total, Integer::sum);
            if (w.startedAt <= 0 || w.endedAt < w.startedAt) result.unknownDurations++;
            else if (result.millis <= Long.MAX_VALUE - (w.endedAt - w.startedAt)) result.millis += w.endedAt - w.startedAt;
            else result.unknownDurations++;
            if (w.snapshot != null && w.snapshot.id.equals(plans.get(w.day))) completed.add(w.day);
            if (w.snapshot != null && "split-free".equals(w.snapshot.source)) result.free++;
        }
        result.completed = completed.size();
        return result;
    }
}
