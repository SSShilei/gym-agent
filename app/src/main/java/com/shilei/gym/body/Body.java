package com.shilei.gym.body;

import com.shilei.gym.data.Models.Measurement;
import com.shilei.gym.data.State;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Measurements retain their original local date even after a time-zone change. */
public final class Body {
    public static final List<String> METRICS = Collections.unmodifiableList(Arrays.asList(
            "体重", "腰围", "臀围", "胸围", "上臂围", "大腿围", "小腿围", "颈围", "肩围", "前臂围"));
    private static final Comparator<Measurement> ORDER = Comparator
            .comparingLong((Measurement m) -> m.measuredAt)
            .thenComparing(m -> m.id);

    private Body() {}

    public static String unit(String metric) {
        if (!METRICS.contains(metric)) throw new IllegalArgumentException("请选择测量项目");
        return "体重".equals(metric) ? "kg" : "cm";
    }

    public static BigDecimal display(Measurement m) {
        return BigDecimal.valueOf(m.value, scale(m.metric)).stripTrailingZeros();
    }

    private static int scale(String metric) {
        unit(metric); // Validate the metric independently of display preferences.
        return "体重".equals(metric) ? 3 : 1;
    }

    public static Measurement create(String metric, String day, BigDecimal displayValue, long measuredAt) {
        Measurement m = new Measurement();
        m.metric = metric;
        m.day = day;
        m.measuredAt = measuredAt;
        m.zone = ZoneId.systemDefault().getId();
        setValue(m, displayValue);
        validate(m);
        return m;
    }

    public static void setValue(Measurement m, BigDecimal displayValue) {
        int digits = scale(m.metric);
        if (displayValue == null || displayValue.signum() <= 0 || displayValue.scale() < -6 ||
                displayValue.scale() > 12 || displayValue.precision() > 16) {
            throw new IllegalArgumentException("请输入有效的正数");
        }
        try {
            m.value = displayValue.movePointRight(digits).intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("数值超限或精度过高，最多保留 " + digits + " 位小数");
        }
    }

    public static void save(State state, Measurement value) {
        validate(value);
        Measurement saved = copy(value);
        for (int i = 0; i < state.measurements.size(); i++) {
            Measurement old = state.measurements.get(i);
            if (!old.id.equals(value.id)) continue;
            checkRevision(old.revision, value.revision);
            saved.revision++;
            state.measurements.set(i, saved);
            return;
        }
        checkRevision(1, value.revision);
        state.measurements.add(saved);
    }

    public static Measurement copy(Measurement m) {
        Measurement result = new Measurement();
        result.id = m.id;
        result.metric = m.metric;
        result.zone = m.zone;
        result.day = m.day;
        result.value = m.value;
        result.measuredAt = m.measuredAt;
        result.revision = m.revision;
        return result;
    }

    public static void delete(State state, String id, long revision) {
        Measurement old = State.require(state.measurements, id);
        checkRevision(old.revision, revision);
        state.measurements.remove(old);
    }

    private static void checkRevision(long old, long expected) {
        if (old != expected) throw new IllegalStateException("测量记录已更新，请重新核对");
    }

    /** Detail order is by measurement instant, not insertion or correction time. */
    public static List<Measurement> history(State state, String metric) {
        unit(metric);
        List<Measurement> result = new ArrayList<>();
        for (Measurement m : state.measurements) if (m.metric.equals(metric)) result.add(copy(m));
        result.sort(ORDER.reversed());
        return result;
    }

    /** Ascending days, last measurement per day, no invented points. */
    public static List<Measurement> trend(State state, String metric) {
        TreeMap<String, Measurement> days = new TreeMap<>();
        for (Measurement m : history(state, metric)) days.putIfAbsent(m.day, m);
        return new ArrayList<>(days.values());
    }

    public record Average(int totalGrams, int days) {
        public BigDecimal kg() {
            return days == 0 ? null : BigDecimal.valueOf(totalGrams, 3)
                    .divide(BigDecimal.valueOf(days), 3, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        }
        public String label() {
            return days == 0 ? "近 7 日没有体重记录" : "7 日均重 " + kg().toPlainString() + " kg · 覆盖 " + days + "/7 天";
        }
    }

    public static Average average(State state, String day) {
        String first = LocalDate.parse(day).minusDays(6).toString();
        int count = 0, grams = 0;
        for (Measurement m : trend(state, "体重")) {
            if (m.day.compareTo(first) < 0 || m.day.compareTo(day) > 0) continue;
            count++;
            grams += m.value;
        }
        return new Average(grams, count);
    }

    public static Measurement on(State state, String metric, String day) {
        unit(metric);
        Measurement last = null;
        for (Measurement m : state.measurements)
            if (day.equals(m.day) && metric.equals(m.metric) && (last == null || ORDER.compare(m, last) > 0)) last = m;
        return last == null ? null : copy(last);
    }

    public static void validateBackup(State state) {
        if (state.measurements == null) throw new IllegalArgumentException("缺少测量记录");
        Set<String> ids = new HashSet<>();
        for (Measurement m : state.measurements) {
            validate(m);
            if (!ids.add(m.id)) throw new IllegalArgumentException("测量记录编号重复");
        }
    }

    private static void validate(Measurement m) {
        if (m == null || m.id == null || m.id.length() > 128 || m.id.trim().isEmpty() ||
                m.revision < 1 || m.revision == Long.MAX_VALUE ||
                m.measuredAt < 0 || m.measuredAt >= 253402300800000L ||
                m.day == null || m.day.length() != 10 || m.zone == null || m.zone.length() > 96) {
            throw new IllegalArgumentException("测量记录不完整");
        }
        try {
            if (LocalDate.parse(m.day).getYear() < 1) throw new DateTimeException("year");
            ZoneId.of(m.zone);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("请检查测量日期和时区");
        }
        int max = scale(m.metric) == 3 ? 1_000_000 : 10_000;
        if (m.value <= 0 || m.value > max) throw new IllegalArgumentException("测量值超出可记录范围");
    }
}
