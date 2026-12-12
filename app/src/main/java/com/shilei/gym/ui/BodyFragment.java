package com.shilei.gym.ui;

import android.app.TimePickerDialog;
import android.graphics.*;
import android.os.Bundle;
import android.view.View;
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

    public BodyFragment() { super(R.string.body); }

    @Override public void onViewCreated(@NonNull View view, Bundle saved) {
        binding.bar.setNavigationIcon(null);
        if (saved != null) {
            metric = saved.getString("metric", metric);
            limit = saved.getInt("limit", limit);
        }
        gym.state().observe(getViewLifecycleOwner(), this::render);
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("metric", metric);
        out.putInt("limit", limit);
    }

    private void render(State state) {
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
        if (trend.isEmpty()) return;
        heading("变化趋势");
        List<Measurement> window = trend.subList(Math.max(0, trend.size() - 30), trend.size());
        TrendChart chart = add(new TrendChart(window));
        chart.getLayoutParams().height = dp(138);
        text(window.get(0).day + "   至   " + window.get(window.size() - 1).day
                + "\n最近 " + window.size() + " 个测量日，每日取最后一次");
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
        MaterialButton day = action(original == null ? start.toLocalDate().toString() : original.day, () -> {});
        day.setOnClickListener(v -> date(day.getText().toString(), day::setText));
        form.fields.addView(day, -1, -2);
        MaterialButton time = action(start.format(CLOCK), () -> {});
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

        TrendChart(List<Measurement> points) {
            super(requireContext());
            this.points = points;
            days = new long[points.size()];
            high = low = points.get(0);
            for (int i = 0; i < days.length; i++) {
                Measurement m = points.get(i);
                if (m.value > high.value) high = m;
                if (m.value < low.value) low = m;
                days[i] = LocalDate.parse(m.day).toEpochDay();
            }
            setContentDescription("最低 " + value(low) + "，最高 " + value(high));
            paint.setColor(0xff24856e);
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
            for (int i = 0; i < points.size(); i++) {
                float x = dp(8) + (days.length == 1 ? width / 2 :
                        (days[i] - days[0]) * width / (days[days.length - 1] - days[0]));
                float y = dp(27) + (high.value == low.value ? height / 2 :
                        (high.value - points.get(i).value) * height / (high.value - low.value));
                if (i > 0) canvas.drawLine(lastX, lastY, x, y, paint);
                canvas.drawCircle(x, y, dp(4), paint);
                lastX = x;
                lastY = y;
            }
        }
    }
}
