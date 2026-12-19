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
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M 月 d 日");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private String metric = Body.METRICS.get(0);
    private int limit = 5;
    private boolean extended;
    private QuickEntry quick;
    private android.app.Dialog quickDialog;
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
            if (dataset != null) {
                quick.reset();
                if (quickDialog != null) quickDialog.dismiss();
                quickDialog = null;
                quickInput = null;
            }
        }
        dataset = state.dataset;
        secure(visible);
        binding.content.removeAllViews();
        if (quick.saving && state.measurements.stream().noneMatch(m -> m.id.equals(quick.pending))) {
            quick.saving = false;
            quickDialog = null;
            quickInput = null;
        }
        if (quick.metric != null) metric = quick.metric;
        String today = LocalDate.now().toString();
        LocalDate date = LocalDate.parse(today);
        pageTitle("身体", date.format(DAY) + (extended ? " · 近 30 个测量日" : " · 最近 7 天"),
                "记录测量", () -> edit(state, null), null);
        LinearLayout tabs = line(null);
        tabs.setBackground(rounded(color(R.color.edge), 16));
        tabs.setPadding(dp(4),0,dp(4),0);
        List<String> items = Body.METRICS.subList(0,2);
        if (!items.contains(metric)) items = Arrays.asList("体重","腰围",metric);
        for (String item : items) {
            boolean active = item.equals(metric);
            MaterialButton tab = action(item, () -> select(state, item));
            tab.setSelected(active);
            tab.setStrokeWidth(0);
            tab.setCornerRadius(dp(12));
            tab.setTextSize(14);
            tab.setMinHeight(dp(44));
            tab.setTypeface(Typeface.DEFAULT_BOLD);
            tab.setTextColor(color(active ? R.color.ink : R.color.muted));
            tab.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    active ? color(R.color.card_surface) : Color.TRANSPARENT));
            tabs.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
        List<Measurement> trend = Body.trend(state, metric);
        List<Measurement> history = Body.history(state, metric);
        String firstDay = date.minusDays(6).toString();
        List<Measurement> week = new java.util.ArrayList<>();
        Measurement recent = null;
        for (Measurement m : trend) if (m.day.compareTo(today) <= 0) {
            recent = m;
            if (m.day.compareTo(firstDay) >= 0) week.add(m);
        }
        Measurement current = recent != null && today.equals(recent.day) ? recent : null;
        LinearLayout box = card();
        box.setPadding(dp(15),dp(9),dp(15),dp(12));
        LinearLayout title = line(box);
        TextView label = caption(title,"今日" + metric,16,color(R.color.ink));
        label.setTypeface(Typeface.DEFAULT_BOLD);
        flex(label);
        if ("体重".equals(metric) || "腰围".equals(metric)) {
            Goal goal = effectiveGoal(state,today,metric);
            String target = goal == null ? "设置目标" : "目标 " +
                    goalAmount(goal,metric).stripTrailingZeros().toPlainString()+" "+Units.symbol(metric);
            TextView editGoal = caption(title, target + " ›",14,dark() ? color(R.color.pine) : 0xff285bd1);
            editGoal.setGravity(android.view.Gravity.CENTER_VERTICAL);
            editGoal.setTypeface(Typeface.DEFAULT_BOLD);
            editGoal.setMinHeight(dp(40));
            editGoal.setFocusable(true);
            editGoal.setOnClickListener(v -> goal(state,today));
            if (goal != null) editGoal.setContentDescription(target + "，" + goal.day + " 起生效，点按编辑");
        }
        LinearLayout values = line(box);
        TextView actual = caption(values, current == null ? "未记录" : value(current), current == null ? 26 : 33, color(R.color.ink));
        actual.setTypeface(Typeface.DEFAULT_BOLD);
        actual.setFontFeatureSettings("tnum");
        actual.setPadding(0,0,0,0);
        actual.setIncludeFontPadding(false);
        flex(actual);
        if (current != null) {
            android.text.SpannableString styled = new android.text.SpannableString(value(current));
            styled.setSpan(new android.text.style.RelativeSizeSpan(.43f),styled.length()-2,styled.length(),0);
            actual.setText(styled);
        }
        if (week.size() >= 2) {
            BigDecimal delta = Units.difference(week.get(week.size()-1),week.get(0));
            if (getResources().getConfiguration().fontScale > 1.15f ||
                    getResources().getConfiguration().screenWidthDp < 350) values = line(box);
            TextView change = caption(values, (firstDay.equals(week.get(0).day) && current != null ? "较首日 " : "首末记录 ")
                    + (delta.signum()>0 ? "+" : "") + delta.toPlainString() + " " + Units.symbol(metric),
                    12, dark() ? 0xffa4f4e4 : 0xff126858);
            change.setBackground(rounded(dark() ? 0xff184840 : 0xffdef6ee,9));
            change.setPadding(dp(8),dp(5),dp(8),dp(5));
        }
        if (current == null && recent != null)
            caption(box, "最近一次  " + recent.day + "  ·  " + value(recent), 14, color(R.color.muted));
        List<Measurement> points = extended ? trend.subList(Math.max(0,trend.size()-30),trend.size()) : week;
        TrendChart chart = null;
        if (!points.isEmpty()) {
            String from = extended ? points.get(0).day : firstDay;
            String until = extended ? points.get(points.size()-1).day : today;
            chart = new TrendChart(points, state, from, until);
            box.addView(chart,-1,dp(152));
            if (extended) caption(box, from + " 至 " + until +
                    (chart.targets.isEmpty() ? "" : "\n虚线为当时"+metric+"目标"), 14, color(R.color.muted));
        }
        divider(box,10);
        if (week.isEmpty()) {
            if (chart==null) caption(box, "最近 7 天无有效记录，可补录往日测量。", 14, color(R.color.muted));
            else {
                LinearLayout summary=line(box);
                TextView titleHint=caption(summary,"近 7 天无记录",14,color(R.color.muted));
                flex(titleHint);
                chart.linkSummary(titleHint,caption(summary,"点图看数值",14,color(R.color.v22_active)));
            }
        } else {
            BigDecimal total = BigDecimal.ZERO;
            for (Measurement m : week) total = total.add(Body.display(m));
            String average = "体重".equals(metric) ? Units.body().mean(total.movePointRight(3).longValueExact(),week.size()) :
                    total.divide(BigDecimal.valueOf(week.size()), 1,
                    java.math.RoundingMode.HALF_UP).toPlainString();
            LinearLayout summary = line(box);
            TextView mean=caption(summary, "7 日均值" + (week.size() == 7 ? "" : " · " + week.size() + "/7 天"), 14, color(R.color.muted));
            flex(mean);
            TextView amount=caption(summary,average + " " + Units.symbol(metric),16,color(R.color.ink));
            amount.setTypeface(Typeface.DEFAULT_BOLD);
            if (chart!=null) chart.linkSummary(mean,amount);
        }
        primary("＋  记录今天的" + metric, () -> edit(state, null));
        LinearLayout subhead = line(null);
        TextView recentTitle = caption(subhead,"最近测量",16,color(R.color.ink));
        recentTitle.setTypeface(Typeface.DEFAULT_BOLD);
        flex(recentTitle);
        TextView other = caption(subhead, "其他围度 ›",14,color(R.color.pine));
        other.setOnClickListener(v -> chooseMetric(state));
        other.setMinHeight(dp(32));
        other.setGravity(android.view.Gravity.CENTER_VERTICAL);
        other.setFocusable(true);
        if (!history.isEmpty()) {
            LinearLayout list = card();
            list.setPadding(dp(14),0,dp(14),0);
            for (int i = 0; i < Math.min(history.size(), limit); i++) {
                Measurement m = history.get(i);
                if (i > 0) divider(list,0);
                LocalDate recorded = LocalDate.parse(m.day);
                String titleDay = date.getYear() == recorded.getYear() ? recorded.format(DAY) : m.day;
                String full = m.day + "   " + localTime(m).format(CLOCK) + "     " + value(m);
                boolean sameDay=(i>0 && history.get(i-1).day.equals(m.day)) ||
                        (i+1<history.size() && history.get(i+1).day.equals(m.day));
                LinearLayout event=line(list);
                event.setMinimumHeight(dp(55));
                event.setFocusable(true);
                event.setContentDescription(full+"，点按更正");
                event.setOnClickListener(v -> edit(state,m));
                LinearLayout stamp=column();
                event.addView(stamp);
                flex(stamp);
                caption(stamp,titleDay,15,color(R.color.ink));
                if (sameDay) caption(stamp,localTime(m).format(CLOCK),12,color(R.color.muted));
                TextView reading=caption(event,value(m),16,color(R.color.ink));
                reading.setTypeface(Typeface.DEFAULT_BOLD);
                reading.setFontFeatureSettings("tnum");
                reading.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.v22_chevron,0);
                reading.setCompoundDrawablePadding(dp(12));
            }
            if (history.size() > limit) button("显示更多", false, () -> { limit += 25; render(state); });
        } else detail("还没有" + metric + "记录");
        if (!trend.isEmpty() || "体重".equals(metric)) {
            LinearLayout tools=card();
            tools.setPadding(dp(6),dp(2),dp(6),dp(2));
            if (!trend.isEmpty()) tool(tools,extended ? "返回最近 7 天" : "变化趋势", () -> {
                extended = !extended;
                render(state);
                top();
            });
            if ("体重".equals(metric)) tool(tools,"快速记体重", () -> quick(state));
        }
        compare(state);
        if (quick.metric != null && !quick.saving && quickDialog == null) quickEntry(state);
    }

    private void tool(LinearLayout box,String title,Runnable click) {
        if (box.getChildCount()>0) divider(box,0);
        var button=row(box,title,click);
        button.setIconResource(R.drawable.v22_chevron);
        button.setIconSize(dp(18));
        button.setIconTint(null);
        button.setIconGravity(MaterialButton.ICON_GRAVITY_END);
    }

    private MaterialButton softButton(String title,Runnable run) {
        MaterialButton b=action(title,run);
        b.setStrokeWidth(0);
        b.setCornerRadius(dp(14));
        b.setTextColor(color(R.color.v22_active));
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color(R.color.v22_chip)));
        return b;
    }

    private void chooseMetric(State seen) {
        Sheet sheet=new Sheet();
        var config=getResources().getConfiguration();
        int columns=config.fontScale>1.35f ? 1 : 2;
        LinearLayout row=null;
        for (int i=0;i<Body.METRICS.size();i++) {
            String key=Body.METRICS.get(i);
            if (i%columns==0) row=line(sheet.fields);
            MaterialButton choice=softButton(key,() -> {
                sheet.dialog.dismiss();
                State latest=gym.state().getValue();
                if (latest!=null && seen.dataset.equals(latest.dataset)) select(latest,key);
            });
            choice.setSelected(key.equals(metric));
            if (!choice.isSelected()) {
                choice.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color(R.color.fog)));
                choice.setTextColor(color(R.color.ink));
            }
            var p=new LinearLayout.LayoutParams(0,-2,1);
            p.setMargins(dp(4),0,dp(4),0);
            row.addView(choice,p);
        }
        sheet.open("测量项目",null,null);
    }

    private void select(State state, String item) {
        metric = item;
        extended = false;
        limit = 5;
        render(state);
        top();
    }

    public static final class QuickEntry extends androidx.lifecycle.ViewModel {
        String metric, input = "", dataset, pending;
        boolean saving;
        final androidx.lifecycle.MutableLiveData<String> completed = new androidx.lifecycle.MutableLiveData<>();
        void reset() { metric = dataset = pending = null; input = ""; saving = false; }
    }

    private void quickEntry(State state) {
        if (quick.dataset != null && !quick.dataset.equals(state.dataset)) { quick.reset(); return; }
        quick.dataset = state.dataset;
        String item = quick.metric;
        Sheet form = new Sheet();
        EditText value = form.amount(item + " · " + Units.symbol(item), null);
        if ("体重".equals(item)) Units.bind(value,Units.body());
        value.setText(quick.input);
        QuickEntry entry = quick;
        quickDialog = form.open("记录" + item, "保存", () -> {
            if (entry.saving || !item.equals(entry.metric)) return;
            Measurement measurement = Body.create(item, LocalDate.now().toString(), measurementValue(item,value), System.currentTimeMillis());
            entry.saving = true;
            entry.pending = measurement.id;
            entry.input = value.getText().toString();
            gym.write(state, s -> Body.save(s, measurement), result -> {
                entry.reset();
                entry.completed.setValue(result.dataset);
            });
        });
        quickDialog.setOnCancelListener(dialog -> { entry.reset(); quickDialog = null; quickInput = null; });

        quickInput = value;
    }

    private void quick(State seen) {
        Sheet form = new Sheet();
        EditText input = form.amount("体重 "+Units.body(), null);
        Units.bind(input,Units.body());
        form.open("现在的体重", "保存", () -> {
            Measurement value = Body.create("体重", LocalDate.now().toString(), measurementValue("体重",input), System.currentTimeMillis());
            gym.write(seen, s -> Body.save(s, value));
        });
    }

    private static Goal effectiveGoal(State state,String day,String key) {
        return "体重".equals(key)?Nutrients.goal(state,day,true):Nutrients.waistGoal(state,day);
    }
    private static BigDecimal goalAmount(Goal goal,String key) {
        return "体重".equals(key)?Units.body().number(goal.weightGrams):BigDecimal.valueOf(goal.waistMillimeters,1);
    }
    private void goal(State seen, String day) {
        final String key=metric;
        Sheet form = new Sheet();
        Goal original = effectiveGoal(seen,day,key);
        EditText amount = measurementInput(form,key,"目标"+key+" "+Units.symbol(key), original==null?null:goalAmount(original,key),null);
        var effective=line(form.fields);
        flex(caption(effective,"生效日期",14,color(R.color.muted)));
        var dateButton = softButton(day, null);
        dateButton.setOnClickListener(v -> date(dateButton.getText().toString(), dateButton::setText));
        effective.addView(dateButton,-2,-2);
        form.open("修改"+key+"目标", "保存", () -> {
            Goal target = new Goal();
            target.day = dateButton.getText().toString();
            int result=Body.create(key,target.day,measurementValue(key,amount),System.currentTimeMillis()).value;
            if ("体重".equals(key)) target.weightGrams=result;
            else target.waistMillimeters=result;
            gym.write(seen, s -> Nutrients.saveGoal(s, target));
        });
    }

    private void compare(State state) {
        LinearLayout comparison=card();
        caption(comparison,"对照两天",16,color(R.color.ink)).setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout days=line(comparison);
        var first=softButton(dates[0],() -> changeDate(state,0));
        var second=softButton(dates[1],() -> changeDate(state,1));
        days.addView(first);
        flex(first);
        days.addView(second);
        flex(second);
        ((LinearLayout.LayoutParams)first.getLayoutParams()).setMarginEnd(dp(8));
        Measurement a = Body.on(state, metric, dates[0]);
        Measurement b = Body.on(state, metric, dates[1]);
        String difference = "";
        if (a != null && b != null) {
            BigDecimal delta = Units.difference(b,a);
            difference = "  ·  " + (delta.signum() > 0 ? "+" : "") + delta.toPlainString() + " " + Units.symbol(metric);
        }
        caption(comparison,(a == null ? "未测量" : value(a)) + "  →  " + (b == null ? "未测量" : value(b))
                + difference,14,color(R.color.ink)).setGravity(android.view.Gravity.CENTER);
        tool(comparison,visible ? "收起私有对比照" : "展开私有对比照", () -> {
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
        return Units.display(m).toPlainString() + " " + Units.symbol(m.metric);
    }

    private static ZonedDateTime localTime(Measurement m) {
        return Instant.ofEpochMilli(m.measuredAt).atZone(ZoneId.of(m.zone));
    }

    private static BigDecimal measurementValue(String metric,EditText field) {
        if (!"体重".equals(metric) || Editor.value(field).isEmpty()) return number(field);
        return BigDecimal.valueOf(Units.unit(field).parse(Editor.value(field)),3);
    }

    private static BigDecimal prior(EditText field, Measurement previous) {
        return "体重".equals(previous.metric) ? Units.unit(field).number(previous.value) : Body.display(previous);
    }

    private EditText measurementInput(Sheet form,String key,String title,BigDecimal initial,Measurement previous) {
        LinearLayout header=line(form.fields);
        TextView label=caption(header,title,14,color(R.color.muted));
        flex(label);
        LinearLayout editor=line(form.fields);
        editor.setBackground(rounded(color(R.color.fog),18));
        editor.setPadding(dp(6),dp(6),dp(6),dp(6));
        EditText input=new androidx.appcompat.widget.AppCompatEditText(requireContext());
        input.setId(View.generateViewId());
        label.setLabelFor(input.getId());
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setTextColor(color(R.color.ink));
        input.setTypeface(Typeface.DEFAULT_BOLD);
        input.setTextSize(26);
        input.setBackground(null);
        input.setSaveEnabled(false);
        input.setGravity(android.view.Gravity.CENTER);
        input.setMinHeight(dp(56));
        input.setSelectAllOnFocus(true);
        input.setHint("—");
        if(initial!=null) input.setText(initial.stripTrailingZeros().toPlainString());
        if ("体重".equals(key)) Units.toggle(input,label,Units.body(),title.substring(0,title.lastIndexOf(' ')));
        if(previous!=null) {
            var use=row(header,"上次 "+value(previous),() -> input.setText(prior(input,previous).toPlainString()));
            use.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            use.setTextColor(color(R.color.v22_active));
            use.setTextSize(13);
            use.setContentDescription("带入上次 "+value(previous));
        }
        editor.addView(step(input,-1,previous),dp(48),dp(56));
        editor.addView(input);
        flex(input);
        editor.addView(step(input,1,previous),dp(48),dp(56));
        ((LinearLayout.LayoutParams)editor.getLayoutParams()).bottomMargin=dp(12);
        return input;
    }

    private MaterialButton step(EditText input,int direction,Measurement previous) {
        var button=softButton(direction>0?"＋":"−",() -> {
            try {
                BigDecimal number=number(input);
                if (number==null && previous!=null) number=prior(input,previous);
                if (number==null) { input.requestFocus(); toast("请先输入数值"); return; }
                BigDecimal next=number.add(BigDecimal.valueOf(direction,1));
                if(next.signum()<=0) return;
                input.setText(next.stripTrailingZeros().toPlainString());
                input.setSelection(input.length());
            } catch(IllegalArgumentException invalid) { toast(invalid.getMessage()); }
        });
        button.setTextSize(20);
        Runnable describe=() -> button.setContentDescription((direction>0?"增加":"减少")+" 0.1 "+
                (input.getTag() instanceof com.shilei.gym.training.MassUnit unit?unit:Units.symbol(metric)));
        describe.run();
        TextChanges.after(input,ignored -> describe.run());
        return button;
    }

    private void edit(State seen, Measurement original) {
        Sheet form = new Sheet();
        ZonedDateTime start = original == null ? ZonedDateTime.now() : localTime(original);
        var history=Body.history(seen,metric);
        Measurement previous=original==null && !history.isEmpty() ? history.get(0) : null;
        EditText input = measurementInput(form,metric,metric + " · " + Units.symbol(metric),
                original == null ? null : Units.display(original),previous);
        MaterialButton day = softButton(original == null ? start.toLocalDate().toString() : original.day, null);
        day.setOnClickListener(v -> date(day.getText().toString(), day::setText));
        LinearLayout stamp = line(form.fields);
        stamp.addView(day);
        flex(day);
        ((LinearLayout.LayoutParams)day.getLayoutParams()).setMarginEnd(dp(8));
        MaterialButton time = softButton(start.format(CLOCK), null);
        time.setOnClickListener(v -> {
            LocalTime current = LocalTime.parse(time.getText(), CLOCK);
            show(new TimePickerDialog(requireContext(),
                    (picker,h,m) -> time.setText(LocalTime.of(h,m).format(CLOCK)),
                    current.getHour(), current.getMinute(), true));
        });
        stamp.addView(time);
        time.setStrokeWidth(0);
        time.setContentDescription(start.getZone().getId() + " " + time.getText());
        if (original != null || !start.getZone().equals(ZoneId.systemDefault()))
            caption(form.fields,start.getZone().getId(),13,color(R.color.muted));
        if (original!=null) {
            var remove=row(form.fields,"删除这次测量",() -> confirm("删除这次测量？",
                    original.day+"  "+start.format(CLOCK)+"  "+value(original),"删除",() -> {
                        form.dialog.dismiss();
                        gym.write(seen,s -> Body.delete(s,original.id,original.revision));
                    }));
            remove.setTextColor(color(R.color.pink_text));
            remove.setGravity(android.view.Gravity.CENTER);
        }
        form.open(original == null ? "记录" + metric : "更正" + metric, "保存", () -> {
            String date = day.getText().toString();
            LocalTime chosen = LocalTime.parse(time.getText(), CLOCK);
            long at = LocalDate.parse(date).atTime(chosen.withSecond(start.getSecond()).withNano(start.getNano()))
                    .atZone(start.getZone()).toInstant().toEpochMilli();
            Measurement updated = Body.create(metric, date, measurementValue(metric,input), at);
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

    // A goal starts halfway between adjacent date ticks. Keep the last day's segment visible.
    static float goalBoundary(long day, long from, long to) {
        if (day <= from) return 0f;
        if (day > to) return 1f;
        return (day - from - 0.5f) / (to - from);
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
            for (int i=0;i<ticks.length;i++) ticks[i] = String.valueOf(LocalDate.ofEpochDay(from+i).getDayOfMonth());
            if (extended && ("体重".equals(metric) || "腰围".equals(metric))) {
                Goal initial = effectiveGoal(state,startDay,metric);
                boolean weight="体重".equals(metric);
                if (initial!=null) targets.put(from,weight?initial.weightGrams:initial.waistMillimeters);
                for (Goal g : state.goals) {
                    Integer value=weight?g.weightGrams:g.waistMillimeters;
                    if(value==null) continue;
                    long at = LocalDate.parse(g.day).toEpochDay();
                    if (at > from && at <= to) targets.put(at,value);
                }
                for (int target : targets.values()) {
                    top = Math.max(top, target);
                    bottom = Math.min(bottom, target);
                }
            }
            StringBuilder description = new StringBuilder("最低 " + value(low) + "，最高 " + value(high));
            for (Measurement m : points) description.append("。").append(m.day).append(" ").append(value(m));
            setContentDescription(description);
            paint.setColor(color(R.color.pine));
            paint.setTextSize(dp(13));
            paint.setStrokeWidth(dp(2));
        }

        private int selected=-1;
        private float touchedX=Float.NaN;
        private TextView summaryTitle,summaryAmount;
        private CharSequence meanTitle,meanValue;

        void linkSummary(TextView title,TextView amount) {
            summaryTitle=title;
            summaryAmount=amount;
            meanTitle=title.getText();
            meanValue=amount.getText();
            setClickable(true);
            setFocusable(true);
            setContentDescription(getContentDescription()+"。点按查看对应日期，再点恢复均值");
        }

        // Preserve the system click and accessibility handling. Only retain the pointer
        // position for a tap, letting vertical gestures stay with the page scroller.
        @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
            if (event.getActionMasked()==android.view.MotionEvent.ACTION_UP) touchedX=event.getX();
            else touchedX=Float.NaN;
            return super.dispatchTouchEvent(event);
        }

        @Override public boolean performClick() {
            super.performClick();
            if (summaryTitle==null) return false;
            int hit=selected+1;
            if(!Float.isNaN(touchedX)) {
                double offset=(touchedX-dp(10))*(to-from)/Math.max(1d,getWidth()-dp(20));
                touchedX=Float.NaN;
                hit=0;
                for (int i=1;i<days.length;i++) {
                    if (Math.abs(days[i]-from-offset)<Math.abs(days[hit]-from-offset)) hit=i;
                }
            }
            selected=(hit==selected || hit>=days.length)?-1:hit;
            if (selected<0) {
                summaryTitle.setText(meanTitle);
                summaryAmount.setText(meanValue);
            } else {
                var m=points.get(selected);
                summaryTitle.setText(m.day);
                summaryAmount.setText(value(m));
            }
            invalidate();
            return true;
        }

        @Override protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            float baseline = getHeight() - dp(22);
            float height = baseline - dp(29);
            float width = getWidth() - dp(20);
            long span = Math.max(1,to-from);
            float lastX = 0, lastY = 0;
            float range = top == bottom ? 1 : top - bottom;
            int blue = dark() ? 0xff87b5ff : 0xff548aff;
            if (!targets.isEmpty()) {
                paint.setColor(color(R.color.pink_text));
                paint.setPathEffect(goalLine);
                for (var entry : targets.entrySet()) {
                    Long until = targets.higherKey(entry.getKey());
                    float left = dp(10) + goalBoundary(entry.getKey(),from,to) * width;
                    float right = dp(10) + (until == null ? 1f : goalBoundary(until,from,to)) * width;
                    float y = dp(21) + (top == bottom ? height / 2 : (top - entry.getValue()) * height / range);
                    if (right - left < dp(4)) canvas.drawCircle((left + right) / 2, y, dp(2), paint);
                    else canvas.drawLine(left, y, right, y, paint);
                }
                paint.setPathEffect(null);
            }
            for (int i = 0; i < points.size(); i++) {
                float x = dp(10) + (to == from ? width / 2 : (days[i] - from) * width / span);
                float y = dp(21) + (top == bottom ? height / 2 :
                        (top - points.get(i).value) * height / range);
                if (i > 0 && days[i] == days[i-1] + 1) {
                    fill.rewind();
                    fill.moveTo(lastX,baseline);
                    fill.lineTo(lastX,lastY);
                    fill.lineTo(x,y);
                    fill.lineTo(x,baseline);
                    fill.close();
                    paint.setShader(shade);
                    canvas.drawPath(fill,paint);
                    paint.setShader(null);
                    paint.setColor(blue);
                    paint.setStrokeWidth(dp(3));
                    canvas.drawLine(lastX, lastY, x, y, paint);
                }
                lastX = x;
                lastY = y;
            }
            for (int i = 0; i < points.size(); i++) {
                float x = dp(10) + (to == from ? width / 2 : (days[i] - from) * width / span);
                float y = dp(21) + (top == bottom ? height / 2 : (top - points.get(i).value) * height / range);
                int radius = i == selected ? 7 : i == points.size()-1 ? 6 : 5;
                if(i==selected) {
                    paint.setColor((blue & 0x00ffffff)|0x30000000);
                    canvas.drawLine(x,dp(8),x,baseline,paint);
                    canvas.drawCircle(x,y,dp(10),paint);
                }
                paint.setColor(blue);
                canvas.drawCircle(x,y,dp(radius),paint);
                paint.setColor(color(R.color.card_surface));
                canvas.drawCircle(x,y,dp(radius-2),paint);
            }
            if (!extended) {
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setColor(color(R.color.muted));
                for (int i=0;i<ticks.length;i++)
                    canvas.drawText(ticks[i],dp(10)+i*width/6,getHeight()-dp(5),paint);
            }
        }

        private final Path fill = new Path();
        private Shader shade;
        private final String[] ticks = new String[7];

        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
            super.onSizeChanged(w,h,oldw,oldh);
            shade = new LinearGradient(0,dp(21),0,Math.max(dp(22),h-dp(22)),
                    0x78599fff,0x02599fff,Shader.TileMode.CLAMP);
        }
    }
}
