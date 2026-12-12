package com.shilei.gym.ui;

import android.app.TimePickerDialog;
import android.graphics.*;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import com.shilei.gym.data.Models.Goal;
import com.shilei.gym.media.MediaPicker;
import com.shilei.gym.nutrition.Nutrients;
import android.widget.EditText;
import android.widget.TextView;
import androidx.annotation.NonNull;
import com.google.android.material.button.MaterialButton;
import com.shilei.gym.R;
import com.shilei.gym.body.Body;
import com.shilei.gym.data.Models.Measurement;
import com.shilei.gym.data.State;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;

public final class BodyFragment extends HealthPage {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private String metric = Body.METRICS.get(0);
    private int limit = 25;
    private final MediaPicker photos = new MediaPicker(this);
    private final String[] dates = {LocalDate.now().minusDays(7).toString(), LocalDate.now().toString()};
    private String angle = "正面";
    private boolean visible;
    private boolean ownsSecureFlag;
    private String dataset;

    public BodyFragment() { super(R.string.body); }

    @Override public void onViewCreated(@NonNull View view, Bundle saved) {
        binding.bar.setNavigationIcon(null);
        if (saved != null) {
            metric = saved.getString("metric", metric);
            limit = saved.getInt("limit", limit);
            dates[0] = saved.getString("first", dates[0]);
            dates[1] = saved.getString("second", dates[1]);
            angle = saved.getString("angle", angle);
        }
        gym.state().observe(getViewLifecycleOwner(), this::render);
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("metric", metric);
        out.putInt("limit", limit);
        out.putString("first", dates[0]);
        out.putString("second", dates[1]);
        out.putString("angle", angle);
    }

    private void render(State state) {
        if (!state.dataset.equals(dataset)) visible = false;
        dataset = state.dataset;
        secure(visible);
        binding.content.removeAllViews();
        List<Measurement> trend = Body.trend(state, metric);
        List<Measurement> history = Body.history(state, metric);
        if (trend.isEmpty()) summary(metric, "还没有测量记录", "可补录往日数据，同一天支持多次测量");
        else {
            Measurement latest = trend.get(trend.size() - 1);
            String change = "";
            if (trend.size() > 1) {
                BigDecimal delta = Body.display(latest).subtract(Body.display(trend.get(trend.size() - 2)));
                change = "  ·  较上次记录日 " + (delta.signum() > 0 ? "+" : "")
                        + delta.toPlainString() + " " + Body.unit(metric);
            }
            summary(metric + "  ·  " + latest.day, value(latest), history.size() + " 次测量" + change);
        }
        button("记录" + metric, true, () -> edit(state, null));
        button("切换项目  ·  " + metric, false, () -> choose("测量项目", Body.METRICS, index -> {
            metric = Body.METRICS.get(index);
            limit = 25;
            render(state);
            top();
        }));
        if ("体重".equals(metric)) {
            String today = LocalDate.now().toString();
            Goal goal = Nutrients.goal(state, today, true);
            String target = "未设置体重目标";
            if (goal != null) {
                target = "目标 " + kg(goal.weightGrams) + " kg · " + goal.day + " 起";
                Measurement last = null;
                for (Measurement m : trend) if (m.day.compareTo(today) <= 0) last = m;
                if (last != null) {
                    int gap = last.value - goal.weightGrams;
                    target += "\n" + last.day + (gap == 0 ? " 已达到目标"
                            : (gap > 0 ? " 高于目标 " : " 低于目标 ") + kg(Math.abs(gap)) + " kg");
                }
            }
            detail(Body.average(state, today).label() + "\n" + target);
            pair("快速记体重", () -> quick(state), "体重目标", () -> goal(state, today));
        }
        if (trend.isEmpty()) {
            compare(state);
            return;
        }
        heading("变化趋势");
        List<Measurement> window = trend.subList(Math.max(0, trend.size() - 30), trend.size());
        TrendChart chart = add(new TrendChart(window, state));
        chart.getLayoutParams().height = dp(138);
        text(window.get(0).day + "   至   " + window.get(window.size() - 1).day
                + "\n最近 " + window.size() + " 个测量日，每日取最后一次"
                + (chart.targets.isEmpty() ? "" : " · 虚线为体重目标"));
        compare(state);
        heading("测量明细");
        for (int i = 0; i < Math.min(history.size(), limit); i++) {
            Measurement m = history.get(i);
            String label = m.day + "   " + localTime(m).format(CLOCK) + "     " + value(m);
            button(label, false, () -> choose(label + "\n" + m.zone, Arrays.asList("更正", "删除"), index -> {
                if (index == 0) edit(state, m);
                else confirm("删除这次测量？", label, "删除",
                        () -> gym.write(state, s -> Body.delete(s, m.id, m.revision)));
            }));
        }
        if (history.size() > limit) button("显示更多", false, () -> { limit += 25; render(state); });
    }

    private static String kg(int grams) {
        return BigDecimal.valueOf(grams, 3).stripTrailingZeros().toPlainString();
    }

    private void quick(State seen) {
        Form form = new Form();
        EditText input = form.amount("体重 kg", null);
        form.open("现在的体重", "保存", () -> {
            Measurement value = Body.create("体重", LocalDate.now().toString(), number(input), System.currentTimeMillis());
            gym.write(seen, s -> Body.save(s, value));
        });
    }

    private void goal(State seen, String day) {
        Form form = new Form();
        Goal original = Nutrients.goal(seen, day, true);
        EditText weight = form.amount("目标体重 kg", original == null ? null : BigDecimal.valueOf(original.weightGrams, 3));
        var dateButton = action(day, null);
        dateButton.setOnClickListener(v -> date(dateButton.getText().toString(), dateButton::setText));
        form.fields.addView(dateButton, -1, -2);
        form.open("体重目标与生效日", "保存目标", () -> {
            Goal target = new Goal();
            target.day = dateButton.getText().toString();
            target.weightGrams = Body.create("体重", target.day, number(weight), System.currentTimeMillis()).value;
            gym.write(seen, s -> Nutrients.saveGoal(s, target));
        });
    }

    private void compare(State state) {
        heading("对照两天");
        pair(dates[0], () -> changeDate(state, 0), dates[1], () -> changeDate(state, 1));
        Measurement a = Body.on(state, metric, dates[0]);
        Measurement b = Body.on(state, metric, dates[1]);
        String difference = "";
        if (a != null && b != null) {
            BigDecimal delta = Body.display(b).subtract(Body.display(a));
            difference = "  ·  " + (delta.signum() > 0 ? "+" : "") + delta.toPlainString() + " " + Body.unit(metric);
        }
        detail((a == null ? "未测量" : value(a)) + "  →  " + (b == null ? "未测量" : value(b)) + difference);
        button(visible ? "收起私有对比照" : "展开私有对比照", false, () -> {
            visible = !visible;
            render(state);
        });
        if (!visible) return;
        List<String> angles = Arrays.asList("正面", "侧面", "背面");
        button("角度 · " + angle, false, () -> choose("选择角度", angles, index -> {
            angle = angles.get(index);
            render(state);
        }));
        text("照片仅保存在本机，不进入明文备份或教练请求。相册和相机应用可能单独保留原图。");
        LinearLayout row = add(new LinearLayout(requireContext()));
        for (String day : dates) {
            LinearLayout column = column();
            row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
            TextView title = new TextView(requireContext());
            title.setText(day);
            title.setGravity(android.view.Gravity.CENTER);
            column.addView(title, -1, -2);
            photos.body(column, day, angle, true);
        }
    }

    private void changeDate(State state, int index) {
        date(dates[index], d -> {
            dates[index] = d;
            render(state);
        });
    }

    private void secure(boolean enable) {
        var window = requireActivity().getWindow();
        int flag = WindowManager.LayoutParams.FLAG_SECURE;
        if (enable && (window.getAttributes().flags & flag) == 0) {
            window.addFlags(flag);
            ownsSecureFlag = true;
        } else if (!enable && ownsSecureFlag) {
            window.clearFlags(flag);
            ownsSecureFlag = false;
        }
    }

    @Override public void onDestroyView() {
        secure(false);
        visible = false;
        super.onDestroyView();
    }

    private String value(Measurement m) {
        return Body.display(m).toPlainString() + " " + Body.unit(m.metric);
    }

    private static ZonedDateTime localTime(Measurement m) {
        return Instant.ofEpochMilli(m.measuredAt).atZone(ZoneId.of(m.zone));
    }

    private void edit(State seen, Measurement original) {
        Form form = new Form();
        ZonedDateTime start = original == null ? ZonedDateTime.now() : localTime(original);
        EditText input = form.amount(metric + "（" + Body.unit(metric) + "）",
                original == null ? null : Body.display(original));
        MaterialButton day = action(original == null ? start.toLocalDate().toString() : original.day, null);
        day.setOnClickListener(v -> date(day.getText().toString(), day::setText));
        form.fields.addView(day, -1, -2);
        MaterialButton time = action(start.format(CLOCK), null);
        time.setOnClickListener(v -> {
            LocalTime current = LocalTime.parse(time.getText(), CLOCK);
            show(new TimePickerDialog(requireContext(),
                    (picker,h,m) -> time.setText(LocalTime.of(h,m).format(CLOCK)),
                    current.getHour(), current.getMinute(), true));
        });
        form.fields.addView(time, -1, -2);
        TextView zone = new TextView(requireContext());
        zone.setText(start.getZone().getId());
        form.fields.addView(zone);
        form.open(original == null ? "新增测量" : "更正测量", "保存", () -> {
            String date = day.getText().toString();
            LocalTime chosen = LocalTime.parse(time.getText(), CLOCK);
            long at = LocalDate.parse(date).atTime(chosen.withSecond(start.getSecond()).withNano(start.getNano()))
                    .atZone(start.getZone()).toInstant().toEpochMilli();
            Measurement updated = Body.create(metric, date, number(input), at);
            if (original != null) {
                updated.id = original.id;
                updated.revision = original.revision;
                updated.zone = original.zone;
                if (date.equals(original.day) && time.getText().toString().equals(start.format(CLOCK))) {
                    updated.measuredAt = original.measuredAt;
                }
            }
            gym.write(seen, s -> Body.save(s, updated));
        });
    }

    private final class TrendChart extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<Measurement> points;
        private final long[] days;
        private Measurement low, high;
        private final DashPathEffect goalLine = new DashPathEffect(new float[]{dp(5), dp(4)}, 0);

        private final java.util.TreeMap<Long,Integer> targets = new java.util.TreeMap<>();
        private int top, bottom;

        TrendChart(List<Measurement> points, State state) {
            super(requireContext());
            this.points = points;
            days = new long[points.size()];
            high = low = points.get(0);
            top = bottom = low.value;
            for (int i = 0; i < days.length; i++) {
                Measurement m = points.get(i);
                if (m.value > high.value) high = m;
                if (m.value < low.value) low = m;
                days[i] = LocalDate.parse(m.day).toEpochDay();
                top = Math.max(top, m.value);
                bottom = Math.min(bottom, m.value);
            }
            if ("体重".equals(metric)) {
                Goal initial = Nutrients.goal(state, points.get(0).day, true);
                if (initial != null) targets.put(days[0], initial.weightGrams);
                for (Goal g : state.goals) if (g.weightGrams != null) {
                    long at = LocalDate.parse(g.day).toEpochDay();
                    if (at > days[0] && at <= days[days.length - 1]) targets.put(at, g.weightGrams);
                }
                for (int grams : targets.values()) {
                    top = Math.max(top, grams);
                    bottom = Math.min(bottom, grams);
                }
            }
            setContentDescription("最低 " + value(low) + "，最高 " + value(high));
            paint.setColor(color(R.color.pine));
            paint.setTextSize(dp(13));
            paint.setStrokeWidth(dp(2));
        }

        @Override protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            float height = getHeight() - dp(54);
            float width = getWidth() - dp(16);
            canvas.drawText(value(high), 0, dp(16), paint);
            if (low != high) canvas.drawText(value(low), 0, getHeight() - dp(5), paint);
            float lastX = 0, lastY = 0;
            float range = top == bottom ? 1 : top - bottom;
            if (!targets.isEmpty()) {
                paint.setColor(color(R.color.pink_text));
                paint.setPathEffect(goalLine);
                for (var entry : targets.entrySet()) {
                    Long until = targets.higherKey(entry.getKey());
                    long span = Math.max(1, days[days.length - 1] - days[0]);
                    float left = dp(8) + (entry.getKey() - days[0]) * width / span;
                    float right = dp(8) + (until == null ? width : (until - days[0]) * width / span);
                    float y = dp(27) + (top == bottom ? height / 2 : (top - entry.getValue()) * height / range);
                    canvas.drawLine(left, y, right, y, paint);
                }
                paint.setPathEffect(null);
                paint.setColor(color(R.color.pine));
            }
            for (int i = 0; i < points.size(); i++) {
                float x = dp(8) + (days.length == 1 ? width / 2 :
                        (days[i] - days[0]) * width / (days[days.length - 1] - days[0]));
                float y = dp(27) + (top == bottom ? height / 2 :
                        (top - points.get(i).value) * height / range);
                if (i > 0 && days[i] == days[i-1] + 1) canvas.drawLine(lastX, lastY, x, y, paint);
                canvas.drawCircle(x, y, dp(4), paint);
                lastX = x;
                lastY = y;
            }
        }
    }
}
