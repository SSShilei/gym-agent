package com.shilei.gym.stats;

import com.shilei.gym.body.Body;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.nutrition.Nutrients;
import com.shilei.gym.training.Training;
import java.time.LocalDate;
import java.util.*;
import static com.shilei.gym.stats.TrainingStats.*;

/** Read-only projection. Contains no session notes, images, coach messages or credentials. */
public record EvidenceView(String dataset, long version, Range range, List<Workout> workouts,
                           int groups, int knownTimes, Double averageMinutes, List<Amount> amounts,
                           long seconds, List<Compare> strength, List<Muscle> primary,
                           List<Muscle> secondary, List<Weight> weights) {
    public record Workout(String id, String day, String title, int groups, Long duration) {}
    public record Weight(String day, String measurementId, Integer grams, Integer target) {}
    public record Amount(Load load, int known, int missing, long gramReps, long reps) {}
    public record Point(double kg, Evidence source, int entry, int grams, int reps) {}
    public record Compare(Key key, String name, Point first, Point last) {
        public Double percent() {
            return first.kg() <= 0 || last == null ? null : (last.kg()/first.kg()-1)*100;
        }
    }
    public record Target(String name, int groups, String workoutId, String day) {}
    public record Muscle(String name, int groups, List<Target> targets) {}

    public static EvidenceView build(State state, String workoutId, LocalDate today) {
        Range range = Period.FOUR.range(today);
        Set<String> filter = null;
        if (workoutId != null) {
            Session source = State.require(state.sessions,workoutId);
            if (source.phase != Phase.COMPLETED) throw new IllegalArgumentException("训练尚未完成");
            range = new Range(source.day,source.day);
            filter = Collections.singleton(workoutId);
        }
        return project(state,range,filter,today);
    }

    /** A known model-visible subset may be narrower than local records for the same dates. */
    public static EvidenceView project(State state, Range range, Set<String> included, LocalDate today) {
        long days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(range.start()), LocalDate.parse(range.end()));
        if (days < 0 || days >= 28) throw new IllegalArgumentException("请核对统计区间");
        Report data = report(state,range,today.toString(),included);
        List<Workout> workouts = new ArrayList<>();
        Map<String,List<Target>> main = new HashMap<>(), other = new HashMap<>();
        Map<String,String> names = new HashMap<>();
        for (Exercise exercise : Training.exercises(state)) names.put(exercise.id,exercise.muscle);
        Map<String,Session> sources = new HashMap<>();
        for (Session w : Training.history(state)) {
            if (!range.contains(w.day) || included != null && !included.contains(w.id) || !validSession(w)) continue;
            sources.put(w.id,w);
            int count = 0;
            for (Entry e : w.entries) {
                int n = TrainingStats.groups(e,false);
                if (n == 0) continue;
                count += n;
                Target detail = new Target(e.name,n,w.id,w.day);
                main.computeIfAbsent(names.getOrDefault(e.exerciseId,"未分类"),k -> new ArrayList<>()).add(detail);
                for (String name : helpers(e.exerciseId))
                    other.computeIfAbsent(name,k -> new ArrayList<>()).add(detail);
            }
            workouts.add(new Workout(w.id,w.day,w.snapshot == null || w.snapshot.title == null ? "训练" : w.snapshot.title,
                    count,w.startedAt <= 0 || w.endedAt < w.startedAt ? null : w.endedAt-w.startedAt));
        }
        List<Compare> strength = new ArrayList<>();
        data.series.forEach((key,points) -> {
            Point first = null, last = null;
            for (Sample sample : points) if (sample.estimate != null) {
                Evidence ref = sample.estimate.source();
                Session w = sources.get(sample.sessionId);
                for (int index = 0; index < w.entries.size(); index++) {
                    Entry entry = w.entries.get(index);
                    int pos = ref.position()-1;
                    if (pos >= entry.sets.size()) continue;
                    SetRow row = entry.sets.get(pos);
                    if (!ref.setId().equals(row.id)) continue;
                    Point point = new Point(sample.estimate.kg(),ref,index+1,row.actualGrams,row.actualCount);
                    if (first == null) first = point;
                    else last = point;
                    break;
                }
            }
            if (first != null) strength.add(new Compare(key,points.get(0).name,first,last));
        });
        List<Weight> weights = new ArrayList<>();
        Map<String,Measurement> readings = new TreeMap<>();
        for (Measurement reading : Body.trend(state,"体重"))
            if (range.contains(reading.day)) readings.put(reading.day,reading);
        if (!readings.isEmpty()) for (int i=0; i<=days; i++) {
            String d = LocalDate.parse(range.start()).plusDays(i).toString();
            Measurement reading = readings.get(d);
            Goal goal = Nutrients.goal(state,d,true);
            weights.add(new Weight(d,reading == null ? null : reading.id,reading == null ? null : reading.value,
                    goal == null ? null : goal.weightGrams));
        }
        List<Amount> amounts = new ArrayList<>();
        data.volumes.forEach((load,v) -> amounts.add(new Amount(load,v.known,v.missing,v.gramReps,v.reps)));
        int known = data.sessions - data.unknownDurations;
        return new EvidenceView(state.dataset,state.version,range,Collections.unmodifiableList(workouts),data.groups,
                known, known == 0 ? null : data.millis/60000d/known,Collections.unmodifiableList(amounts),data.seconds,
                Collections.unmodifiableList(strength), sorted(data.muscles,main),sorted(data.secondary,other),
                Collections.unmodifiableList(weights));
    }

    private static List<Muscle> sorted(Map<String,Integer> totals, Map<String,List<Target>> details) {
        List<Muscle> rows = new ArrayList<>();
        totals.forEach((name,n) -> rows.add(new Muscle(name,n,Collections.unmodifiableList(details.get(name)))));
        rows.sort(Comparator.comparingInt(Muscle::groups).reversed().thenComparing(Muscle::name));
        return Collections.unmodifiableList(rows);
    }
}
