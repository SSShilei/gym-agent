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
    private int limit = 5;
    private boolean extended;
    private QuickEntry quick;
    private androidx.appcompat.app.AlertDialog quickDialog;
    private EditText quickInput;
    private final MediaPicker photos = new MediaPicker(this);
    private final String[] dates = {LocalDate.now().minusDays(7).toString(), LocalDate.now().toString()};
    private String angle = "正面";
    private boolean visible;
    private boolean ownsSecureFlag;
    private String dataset;

    public BodyFragment() { super(R.string.body); }

    @Override public void onViewCreated(@NonNull View view, Bundle saved) {
        formatPage();
        binding.bar.setNavigationIcon(null);
        quick = new androidx.lifecycle.ViewModelProvider(this).get(QuickEntry.class);
        if (saved != null) {
            metric = saved.getString("metric", metric);
            limit = saved.getInt("limit", limit);
            extended = saved.getBoolean("extended", false);
            dates[0] = saved.getString("first", dates[0]);
            dates[1] = saved.getString("second", dates[1]);
            angle = saved.getString("angle", angle);
        }
        com.shilei.gym.Hub.receive(this, args -> {
            String choice = args.getString("metric");
            if (choice == null || !Body.METRICS.contains(choice) || quick.saving) return;
            quick.reset();
            quick.metric = choice;
            State state = gym.state().getValue();
            if (state != null) select(state, choice);
        });
        quick.completed.observe(getViewLifecycleOwner(), key -> {
            if (key == null) return;
            quick.completed.setValue(null);
            State state = gym.state().getValue();
            if (state != null && key.equals(state.dataset)) returnToSource();
        });
        gym.state().observe(getViewLifecycleOwner(), this::render);
        gym.errors().observe(getViewLifecycleOwner(), error -> {
            if (error != null && quick.saving) {
                quick.saving = false;
                quickDialog = null;
                quickInput = null;
            }
        });
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("metric", metric);
        out.putInt("limit", limit);
        out.putBoolean("extended", extended);
        out.putString("first", dates[0]);
        out.putString("second", dates[1]);
        out.putString("angle", angle);
    }

    private void render(State state) {
        if (!state.dataset.equals(dataset)) {
            visible = false;
            if (dataset != null) quick.reset();
        }
        dataset = state.dataset;
        secure(visible);
        binding.content.removeAllViews();
        if (quick.metric != null) metric = quick.metric;
        String today = LocalDate.now().toString();
        LinearLayout tabs = add(new LinearLayout(requireContext()));
        for (String item : Arrays.asList("体重", "腰围", "其他")) {
            boolean other = item.equals("其他");
            boolean active = other ? !"体重".equals(metric) && !"腰围".equals(metric) : item.equals(metric);
            MaterialButton tab = action(item, () -> {
                if (other) choose("测量项目", Body.METRICS, index -> select(state, Body.METRICS.get(index)));
                else select(state, item);
            });
            tab.setSelected(active);
            tab.setStrokeWidth(0);
            tab.setTextColor(color(active ? R.color.pine : R.color.muted));
            tab.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    color(active ? R.color.blue_panel : R.color.card_surface)));
            tabs.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
        List<Measurement> trend = Body.trend(state, metric);
        List<Measurement> history = Body.history(state, metric);
        String firstDay = LocalDate.parse(today).minusDays(6).toString();
        List<Measurement> week = new java.util.ArrayList<>();
        Measurement recent = null;
        for (Measurement m : trend) if (m.day.compareTo(today) <= 0) {
            recent = m;
            if (m.day.compareTo(firstDay) >= 0) week.add(m);
        }
        Measurement current = recent != null && today.equals(recent.day) ? recent : null;
        LinearLayout box = card();
        caption(box, "今日" + metric + "   ·   " + today, 15, color(R.color.muted));
        TextView actual = caption(box, current == null ? "未记录" : value(current), 32, color(R.color.ink));
        actual.setTypeface(Typeface.DEFAULT_BOLD);
        actual.setFontFeatureSettings("tnum");
        if (current == null && recent != null)
            caption(box, "最近一次  " + recent.day + "  ·  " + value(recent), 14, color(R.color.muted));
        if ("体重".equals(metric)) {
            Goal goal = Nutrients.goal(state, today, true);
            String target = "未设置体重目标";
            if (goal != null) {
                target = "目标 " + kg(goal.weightGrams) + " kg  ·  " + goal.day + " 起";
                if (current != null) {
                    int gap = current.value - goal.weightGrams;
                    target += gap == 0 ? "\n已达到目标" :
                            "\n" + (gap > 0 ? "高于目标 " : "低于目标 ") + kg(Math.abs(gap)) + " kg";
                }
            }
            caption(box, target, 14, color(R.color.pine));
        }
        if (!trend.isEmpty()) {
            caption(box, "变化趋势", 16, color(R.color.ink)).setTypeface(Typeface.DEFAULT_BOLD);
            List<Measurement> points = extended ? trend.subList(Math.max(0,trend.size()-30),trend.size()) : week;
            if (!points.isEmpty()) {
                String from = extended ? points.get(0).day : firstDay;
                String until = extended ? points.get(points.size()-1).day : today;
                TrendChart chart = new TrendChart(points, state, from, until);
                box.addView(chart,-1,dp(122));
                caption(box, from + " 至 " + until +
                        (chart.targets.isEmpty() ? "" : "\n虚线为当时体重目标"), 14, color(R.color.muted));
            }
            if (trend.size() > week.size()) row(box, extended ? "返回最近 7 天" : "查看近 30 个测量日", () -> {
                extended = !extended;
                render(state);
            });
        }
        if (week.isEmpty()) caption(box, "最近 7 天无有效记录，可补录往日测量。", 14, color(R.color.muted));
        else {
            BigDecimal total = BigDecimal.ZERO;
            for (Measurement m : week) total = total.add(Body.display(m));
            String average = total.divide(BigDecimal.valueOf(week.size()), metric.equals("体重") ? 3 : 1,
                    java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
            caption(box, "7 日均值  " + average + " " + Body.unit(metric) + "  ·  覆盖 " + week.size() + "/7 天",
                    15, color(R.color.ink));
            if (week.size() >= 2) {
                BigDecimal delta = Body.display(week.get(week.size()-1)).subtract(Body.display(week.get(0)));
                caption(box, "首末有效日变化  " + (delta.signum() > 0 ? "+" : "") + delta.toPlainString()
                        + " " + Body.unit(metric), 14, color(R.color.muted));
            }
        }
        button("记录" + metric, true, () -> edit(state, null));
        if ("体重".equals(metric))
            pair("快速记体重", () -> quick(state), "体重目标", () -> goal(state, today));
        if (!history.isEmpty()) {
            heading("最近测量");
            LinearLayout list = card();
            for (int i = 0; i < Math.min(history.size(), limit); i++) {
                Measurement m = history.get(i);
                String label = m.day + "   " + localTime(m).format(CLOCK) + "     " + value(m);
                row(list, label, () -> choose(label + "\n" + m.zone, Arrays.asList("更正", "删除"), index -> {
                    if (index == 0) edit(state, m);
                    else confirm("删除这次测量？", label, "删除",
                            () -> gym.write(state, s -> Body.delete(s, m.id, m.revision)));
                }));
            }
            if (history.size() > limit) button("显示更多", false, () -> { limit += 25; render(state); });
        }
        compare(state);
        if (quick.metric != null && !quick.saving && quickDialog == null) quickEntry(state);
    }

    private void select(State state, String item) {
        metric = item;
        extended = false;
        limit = 5;
        render(state);
        top();
    }

    public static final class QuickEntry extends androidx.lifecycle.ViewModel {
        String metric, input = "", dataset;
        boolean saving;
        final androidx.lifecycle.MutableLiveData<String> completed = new androidx.lifecycle.MutableLiveData<>();
        void reset() { metric = dataset = null; input = ""; saving = false; }
    }

    private void quickEntry(State state) {
        if (quick.dataset != null && !quick.dataset.equals(state.dataset)) { quick.reset(); return; }
        quick.dataset = state.dataset;
        String item = quick.metric;
        Form form = new Form();
        EditText value = form.amount(item + " · " + Body.unit(item), null);
        value.setText(quick.input);
        QuickEntry entry = quick;
        quickDialog = form.open("记" + item, "保存", () -> {
            if (entry.saving || !item.equals(entry.metric)) return;
            Measurement measurement = Body.create(item, LocalDate.now().toString(), number(value), System.currentTimeMillis());
            entry.saving = true;
            entry.input = value.getText().toString();
            gym.write(state, s -> Body.save(s, measurement), result -> {
                entry.reset();
                entry.completed.setValue(result.dataset);
            });
        });
        quickDialog.setOnCancelListener(dialog -> { entry.reset(); quickDialog = null; quickInput = null; });
        quickDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE)
                .setOnClickListener(v -> quickDialog.cancel());
        quickInput = value;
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
        if (quickInput != null && quick.metric != null) quick.input = quickInput.getText().toString();
        quickInput = null;
        quickDialog = null;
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

        private final long from, to;

        TrendChart(List<Measurement> points, State state, String startDay, String endDay) {
            super(requireContext());
            this.points = points;
            from = LocalDate.parse(startDay).toEpochDay();
            to = LocalDate.parse(endDay).toEpochDay();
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
                Goal initial = Nutrients.goal(state, startDay, true);
                if (initial != null) targets.put(from, initial.weightGrams);
                for (Goal g : state.goals) if (g.weightGrams != null) {
                    long at = LocalDate.parse(g.day).toEpochDay();
                    if (at > from && at <= to) targets.put(at, g.weightGrams);
                }
                for (int grams : targets.values()) {
                    top = Math.max(top, grams);
                    bottom = Math.min(bottom, grams);
                }
            }
            StringBuilder description = new StringBuilder("最低 " + value(low) + "，最高 " + value(high));
            for (Measurement m : points) description.append("。").append(m.day).append(" ").append(value(m));
            setContentDescription(description);
            paint.setColor(color(R.color.pine));
            paint.setTextSize(dp(13));
            paint.setStrokeWidth(dp(2));
        }

        @Override protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            float height = getHeight() - dp(54);
            float width = getWidth() - dp(16);
            long span = Math.max(1,to-from);
            canvas.drawText(value(high), 0, dp(16), paint);
            if (low != high) canvas.drawText(value(low), 0, getHeight() - dp(5), paint);
            float lastX = 0, lastY = 0;
            float range = top == bottom ? 1 : top - bottom;
            if (!targets.isEmpty()) {
                paint.setColor(color(R.color.pink_text));
                paint.setPathEffect(goalLine);
                for (var entry : targets.entrySet()) {
                    Long until = targets.higherKey(entry.getKey());
                    float left = dp(8) + (entry.getKey() - from) * width / span;
                    float right = dp(8) + (until == null ? width : (until - from) * width / span);
                    float y = dp(27) + (top == bottom ? height / 2 : (top - entry.getValue()) * height / range);
                    canvas.drawLine(left, y, right, y, paint);
                }
                paint.setPathEffect(null);
                paint.setColor(color(R.color.pine));
            }
            for (int i = 0; i < points.size(); i++) {
                float x = dp(8) + (to == from ? width / 2 : (days[i] - from) * width / span);
                float y = dp(27) + (top == bottom ? height / 2 :
                        (top - points.get(i).value) * height / range);
                if (i > 0 && days[i] == days[i-1] + 1) {
                    paint.setStrokeWidth(dp(3));
                    canvas.drawLine(lastX, lastY, x, y, paint);
                }
                canvas.drawCircle(x, y, dp(5), paint);
                paint.setColor(color(R.color.card_surface));
                canvas.drawCircle(x, y, dp(2), paint);
                paint.setColor(color(R.color.pine));
                lastX = x;
                lastY = y;
            }
        }
    }
}
