package com.shilei.gym.coach;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.training.Training;
import com.shilei.gym.training.Planning;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/** Deliberately avoids the full history report (which also reads body measurements). */
final class AssistEvidence {
    private AssistEvidence() {}

    private static boolean inRange(Session w, String from, String to) {
        return w.day.compareTo(from) >= 0 && w.day.compareTo(to) <= 0 && TrainingStats.validSession(w);
    }

    // A substituted exercise is not evidence that the user failed to finish the original.
    // Missing targets, duplicate sources and absent snapshots are excluded from this comparison.
    private static Boolean tailCompleted(Session w) {
        if (w.snapshot == null || w.snapshot.entries.size() < 2) return null;
        boolean complete = true;
        int size = w.snapshot.entries.size();
        for (Entry expected : w.snapshot.entries.subList(size - 2, size)) {
            int target = TrainingStats.groups(expected, true);
            if (target == 0 || expected.id == null) return null;
            Entry match = null;
            for (Entry actual : w.entries) {
                if (!expected.id.equals(actual.sourceId)) continue;
                if (match != null || !TrainingStats.Key.of(expected).equals(TrainingStats.Key.of(actual))) return null;
                match = actual;
            }
            if (match == null) return null;
            // Extra work and partial drop series cannot substitute for skipped planned rows.
            Set<String> planned = new HashSet<>(), observed = new HashSet<>();
            for (SetRow row : expected.sets) if (!row.warmup)
                if (row.id == null || !planned.add(row.id)) return null;
            for (SetRow row : match.sets) {
                if (row.warmup || row.sourceId == null) continue;
                if (!planned.contains(row.sourceId) || !observed.add(row.sourceId)) return null;
                if (!TrainingStats.validWorkSet(row)) complete = false;
            }
            if (!observed.equals(planned)) return null;
        }
        return complete;
    }

    static JsonObject overview(State state, LocalDate today) {
        String from = today.minusDays(27).toString(), to = today.toString();
        Set<String> days = new HashSet<>();
        int sessions = 0, groups = 0;
        int[] comparable = new int[7], complete = new int[7];
        for (Session w : state.sessions) {
            if (!inRange(w, from, to)) continue;
            sessions++;
            groups += TrainingStats.completedGroups(w);
            days.add(w.day);
            Boolean finished = tailCompleted(w);
            if (finished != null) {
                int i = LocalDate.parse(w.day).getDayOfWeek().getValue() - 1;
                comparable[i]++;
                if (finished) complete[i]++;
            }
        }
        JsonObject result = new JsonObject();
        result.addProperty("from", from);
        result.addProperty("through", to);
        result.addProperty("trainingDays", days.size());
        result.addProperty("sessions", sessions);
        result.addProperty("workGroups", groups);
        // A scheduled day is not a lifetime goal. A manual workout can count for the day
        // without proving that the user followed the plan. Never call an unfinished day a miss.
        Set<String> scheduled = new HashSet<>();
        for(Plan p:state.plans) {
            if(p.day.compareTo(from)<0 || p.day.compareTo(to)>=0 || Planning.resting(state,p.day)
                    || TrainingStats.plannedGroups(p)==0)continue;
            scheduled.add(p.day);
        }
        result.addProperty("pastScheduledDays",scheduled.size());
        scheduled.retainAll(days);
        result.addProperty("pastScheduledDaysWithWork",scheduled.size());
        JsonArray tail = new JsonArray();
        for (int i = 0; i < comparable.length; i++) {
            if (comparable[i] == 0) continue;
            JsonObject stat = new JsonObject();
            stat.addProperty("weekday", i + 1);
            stat.addProperty("comparable", comparable[i]);
            stat.addProperty("bothCompleted", complete[i]);
            tail.add(stat);
        }
        result.add("lastTwoExercises", tail);
        return result;
    }

    static String history(State state, LocalDate today, TrainingStats.Key target) {
        String from = today.minusDays(27).toString(), to = today.toString();
        JsonArray samples = new JsonArray();
        for (Session w : Training.history(state)) {
            if (!inRange(w, from, to)) continue;
            SetRow last = null;
            int groups = 0;
            for (Entry entry : w.entries) {
                if (!target.equals(TrainingStats.Key.of(entry))) continue;
                groups += TrainingStats.groups(entry, false);
                for (SetRow set : entry.sets) {
                    if (TrainingStats.validWorkSet(set) && (last == null || set.completedAt >= last.completedAt))
                        last = set;
                }
            }
            if (last == null) continue;
            JsonObject item = new JsonObject();
            item.addProperty("day", w.day);
            item.addProperty("workGroups", groups);
            item.addProperty(target.timed() ? "lastSeconds" : "lastReps", last.actualCount);
            if (target.load() != Load.BODY && !target.timed()) item.addProperty("lastGrams", last.actualGrams);
            samples.add(item);
            if (samples.size() == 4) break;
        }
        JsonObject result = new JsonObject();
        result.addProperty("load", target.load().name());
        result.addProperty("sampleCount", samples.size());
        result.add("sessionsNewestFirst", samples);
        return result.toString();
    }
}
