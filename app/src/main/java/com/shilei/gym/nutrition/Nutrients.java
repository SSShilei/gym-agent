package com.shilei.gym.nutrition;

import com.shilei.gym.body.Body;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import java.math.*;
import java.time.*;
import java.util.*;

/** Completeness is independent for each nutrient. Missing days never enter denominators. */
public final class Nutrients {
    private Nutrients() {}
    public enum Metric {
        ENERGY("能量","千卡"), PROTEIN("蛋白质","g"), CARBS("碳水","g"), FAT("脂肪","g");
        public final String title, unit;
        Metric(String title, String unit) { this.title = title; this.unit = unit; }
        public BigDecimal target(Goal goal) {
            if (goal == null) return null;
            return switch (this) {
                case ENERGY -> goal.kcal;
                case PROTEIN -> goal.protein;
                case CARBS -> goal.carbs;
                case FAT -> goal.fat;
            };
        }
    }

    public record Value(BigDecimal sum, int known, int missing, boolean approximate) {
        /** Paint only a bounded arc. The label always preserves the actual intake, including overages. */
        public int progress(BigDecimal target) {
            if (known == 0 || target == null || target.signum() <= 0) return 0;
            return sum.min(target).movePointRight(3).divide(target,0,RoundingMode.HALF_UP).intValueExact();
        }
        public boolean complete() { return known > 0 && missing == 0; }
        public String label(Metric metric, Goal goal) {
            String text = known == 0 ? (missing == 0 ? "未记录" : "待补 " + missing + " 项")
                    : (approximate ? "约 " : "") + decimal(sum) + " " + metric.unit
                    + (missing == 0 ? "" : "（待补 " + missing + " 项）");
            BigDecimal target = metric.target(goal);
            return metric.title + "  " + text + (target == null ? "" : " / " + target.toPlainString() + " " + metric.unit);
        }
    }

    private static String decimal(BigDecimal n) {
        return n.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    public static Value total(Collection<Portion> portions, Metric metric) {
        int count = 0;
        boolean estimated = false;
        BigDecimal sum = BigDecimal.ZERO;
        for (Portion p : portions) {
            BigDecimal value = Nutrition.value(p, metric);
            if (value == null) continue;
            count++;
            estimated |= p.estimated;
            sum = sum.add(value);
        }
        return new Value(sum, count, portions.size() - count, estimated);
    }

    public static String summary(State state, String day) {
        return summary(portions(state, day), goal(state, day, false));
    }

    public static String summary(Collection<Portion> portions, Goal goal) {
        StringJoiner text = new StringJoiner("\n");
        for (Metric metric : Metric.values()) text.add(total(portions, metric).label(metric, goal));
        return text.toString();
    }

    private static List<Portion> portions(State state, String day) {
        List<Portion> parts = new ArrayList<>();
        for (Meal m : state.meals) if (day.equals(m.day)) parts.addAll(m.portions);
        return parts;
    }

    public record Day(String day, Measurement weight, Map<Metric,Value> values) {}
    public record Average(BigDecimal amount, int count, boolean approximate) {}
    public record Week(List<Day> days, Map<Metric,Average> means) {}

    public static Day day(State state, String day) {
        List<Portion> parts = portions(state, day);
        Map<Metric,Value> metrics = new EnumMap<>(Metric.class);
        for (Metric metric : Metric.values()) metrics.put(metric, total(parts, metric));
        return new Day(day, Body.on(state, "体重", day), Collections.unmodifiableMap(metrics));
    }

    public static Week week(State state, String date) {
        LocalDate monday = LocalDate.parse(date).with(DayOfWeek.MONDAY);
        List<Day> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            String day = monday.plusDays(i).toString();
            days.add(day(state, day));
        }
        Map<Metric,Average> means = new EnumMap<>(Metric.class);
        for (Metric metric : Metric.values()) {
            int n = 0;
            boolean approximate = false;
            BigDecimal sum = BigDecimal.ZERO;
            for (Day day : days) {
                Value value = day.values.get(metric);
                if (value.complete()) {
                    n++;
                    sum = sum.add(value.sum);
                    approximate |= value.approximate;
                }
            }
            means.put(metric, new Average(n == 0 ? null : sum.divide(BigDecimal.valueOf(n), MathContext.DECIMAL128), n, approximate));
        }
        return new Week(days, means);
    }

    public static String report(Week week) {
        StringJoiner report = new StringJoiner("\n");
        for (Metric metric : Metric.values()) {
            Average a = week.means.get(metric);
            report.add(metric.title + " · " + (a.amount == null ? "无完整记录" :
                    (a.approximate ? "约 " : "") + decimal(a.amount) + " " + metric.unit)
                    + "  ·  " + a.count + "/7 天");
        }
        return report.toString();
    }

    /** Body goals and nutrition goals have separate timelines, even when sharing an effective date. */
    public static Goal goal(State state, String day, boolean weight) {
        return effective(state,day,weight?Timeline.WEIGHT:Timeline.NUTRITION);
    }
    private enum Timeline { WEIGHT, WAIST, NUTRITION }
    private static Timeline kind(Goal goal) {
        if (goal.waistMillimeters!=null) return Timeline.WAIST;
        return goal.weightGrams!=null ? Timeline.WEIGHT : Timeline.NUTRITION;
    }
    public static Goal waistGoal(State state,String day) {
        return effective(state,day,Timeline.WAIST);
    }
    private static Goal effective(State state,String day,Timeline timeline) {
        Goal last = null;
        for (Goal g : state.goals) {
            if (kind(g)!=timeline || g.day.compareTo(day)>0) continue;
            if (last == null || last.day.compareTo(g.day) < 0) last = g;
        }
        return last;
    }

    public static void saveGoal(State state, Goal input) {
        validate(input);
        Goal next = new Goal();
        next.day = input.day;
        next.weightGrams = input.weightGrams;
        next.waistMillimeters = input.waistMillimeters;
        next.kcal = input.kcal;
        next.protein = input.protein;
        next.carbs = input.carbs;
        next.fat = input.fat;
        Goal old = effective(state,input.day,kind(input));
        if (old != null && old.day.equals(input.day)) {
            next.id = old.id;
            next.revision = old.revision + 1;
            state.goals.remove(old);
        }
        state.goals.add(next);
    }

    private static void validate(Goal g) {
        try {
            if (g.day == null || g.day.length() != 10 || LocalDate.parse(g.day).getYear() < 1)
                throw new IllegalArgumentException("请检查目标生效日期");
        } catch (DateTimeException invalid) { throw new IllegalArgumentException("请检查目标生效日期"); }
        boolean nutrients = false;
        for (Metric m : Metric.values()) {
            Nutrition.checkNumber(m.target(g), false);
            nutrients |= m.target(g) != null;
        }
        if (g.waistMillimeters!=null) {
            if (g.weightGrams!=null || nutrients || g.waistMillimeters<=0 || g.waistMillimeters>10_000)
                throw new IllegalArgumentException("腰围目标应单独填写，请检查数值范围");
            return;
        }
        if (g.weightGrams == null && !nutrients) throw new IllegalArgumentException("至少填写一项目标");
        if (g.weightGrams != null && (nutrients || g.weightGrams <= 0 || g.weightGrams > 1_000_000))
            throw new IllegalArgumentException("体重目标应单独填写并大于零");
    }

    static void validateBackup(State state) {
        Set<String> timeline = new HashSet<>();
        for (Goal goal : state.goals) {
            validate(goal);
            if (!timeline.add(goal.day + "/" + kind(goal)))
                throw new IllegalArgumentException("目标生效日重复");
        }
    }
}
