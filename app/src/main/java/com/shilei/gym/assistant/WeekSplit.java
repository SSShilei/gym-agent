package com.shilei.gym.assistant;

import java.util.*;

/** At most seven days, four primary groups. Backtrack so a scarce venue can take a required group. */
final class WeekSplit {
    private WeekSplit() {}
    static final List<String> GROUPS = Collections.unmodifiableList(Arrays.asList("胸部", "背部", "肩部", "腿部"));

    static Map<Integer,String> assign(Map<Integer,Set<String>> available, Set<Integer> required,
                                      Set<String> covered, int remaining) {
        Map<Integer,String> assignments = new TreeMap<>();
        Set<String> missing = new LinkedHashSet<>(GROUPS);
        missing.removeAll(covered);
        if (!fit(new ArrayList<>(available.keySet()), available, required, missing, assignments, 0, remaining))
            throw new IllegalArgumentException("四分化无法满足指定日期与器械，请调整场地、排除项或分化方式");
        return assignments;
    }

    private static boolean fit(List<Integer> days, Map<Integer,Set<String>> available, Set<Integer> required,
                               Set<String> missing, Map<Integer,String> assigned, int at, int remaining) {
        if (remaining == 0) return assigned.keySet().containsAll(required);
        if (days.size() - at < remaining) return false;
        int i = days.get(at);
        for (String muscle : GROUPS) {
            if (!missing.isEmpty() && !missing.contains(muscle) || !available.get(i).contains(muscle)) continue;
            assigned.put(i, muscle);
            Set<String> rest = new LinkedHashSet<>(missing);
            rest.remove(muscle);
            if (fit(days, available, required, rest, assigned, at + 1, remaining - 1)) return true;
            assigned.remove(i);
        }
        return !required.contains(i) && fit(days, available, required, missing, assigned, at + 1, remaining);
    }
}
