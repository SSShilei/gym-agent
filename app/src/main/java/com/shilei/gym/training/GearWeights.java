package com.shilei.gym.training;

import com.shilei.gym.data.Models.Gear;
import java.util.Collection;
import java.util.Map;
import static com.shilei.gym.training.TrainingChecks.check;

/** One tick is 10^-8 g. A thousandth of a pound is exactly 45,359,237 ticks. */
final class GearWeights {
    private GearWeights() {}
    static final long SCALE = 100_000_000L, HALF = SCALE / 2;
    static final long LIMIT = 5_000_000L * SCALE;
    static int grams(long ticks) { return Math.toIntExact((ticks + HALF) / SCALE); }

    static long ticks(int grams, Integer milliLb) {
        if (milliLb == null) return grams * SCALE;
        long value = milliLb * 45_359_237L;
        check(milliLb >= 0 && value <= LIMIT && grams(value) == grams && (grams != 0 || milliLb == 0),
                "磅制铭牌与重量不符");
        return value;
    }

    static Integer marking(Map<Integer,Integer> labels, int grams) {
        return labels == null ? null : labels.get(grams);
    }

    static void validate(Map<Integer,Integer> labels, Collection<Integer> values) {
        if (labels == null) return;
        check(labels.size() <= values.size(), "铭牌数量无效");
        for (var label : labels.entrySet()) {
            check(label.getKey() != null && label.getValue() != null && values.contains(label.getKey()),"铭牌缺少对应档位");
            ticks(label.getKey(),label.getValue());
        }
    }

    private static long start(Gear g) { return ticks(g.minGrams, g.minMilliLb); }
    private static long stride(Gear g) { return ticks(g.stepGrams, g.stepMilliLb); }
    static void validate(Gear g) {
        start(g);
        stride(g);
        validate(g.levelMilliLb,g.levels);
    }

    /** First greater or last smaller rounded gram. No incremental rounding, even for very small steps. */
    static Integer adjacent(Gear g, int current, int direction) {
        long first = start(g), step = stride(g);
        if (step == 0) return null;
        long boundary = direction > 0 ? (long) current * SCALE + HALF
                : Math.min(LIMIT + 1, (long) current * SCALE - HALF);
        long index = Math.floorDiv(boundary - first - 1, step) + (direction > 0 ? 1 : 0);
        if (index < 0) return direction > 0 ? g.minGrams : null;
        long value = first + step * index;
        return value > LIMIT ? null : grams(value);
    }

    static int floor(Gear g, int desired) {
        if (desired <= g.minGrams) return g.minGrams;
        Integer lower = adjacent(g, desired + 1, -1);
        return lower == null ? g.minGrams : lower;
    }
    static boolean allowed(Gear g, int value) {
        return g.enabled && value >= g.minGrams && (g.levels.isEmpty()
                ? g.stepGrams == 0 || floor(g, value) == value : g.levels.contains(value));
    }
}
