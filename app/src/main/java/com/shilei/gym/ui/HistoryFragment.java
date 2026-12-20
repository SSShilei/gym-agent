package com.shilei.gym.ui;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import com.shilei.gym.Hub;
import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModelProvider;
import com.shilei.gym.R;
import com.shilei.gym.assistant.Insights;
import com.shilei.gym.body.Body;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.nutrition.Nutrition;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.stats.TrainingStats.*;
import com.shilei.gym.training.Training;
import com.shilei.gym.ui.HistoryModel.Tab;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class HistoryFragment extends TrainingPage {
    private HistoryModel model;

    @Override public void onViewCreated(@NonNull View view, Bundle saved) {
        model = new ViewModelProvider(this).get(HistoryModel.class);
        if (saved != null) {
            model.tab = Tab.valueOf(saved.getString("tab", Tab.CALENDAR.name()));
            model.period = Period.valueOf(saved.getString("window", Period.FOUR.name()));
            model.selected = saved.getString("exercise");
            model.allDays = saved.getBoolean("allDays");
            model.strength = saved.getBoolean("strength");
            model.filter = saved.getString("filter");
            model.four = saved.getBoolean("four");
            model.shortcuts = saved.getBoolean("shortcuts");
        } else if (id != null && id.startsWith("exercise/")) {
            model.tab = Tab.EXERCISE;
            model.selected = id.substring("exercise/".length());
            model.period = Period.ALL;
            day = LocalDate.now().toString();
            id = null;
        }
        super.onViewCreated(view, saved);
        model.result.observe(getViewLifecycleOwner(), ignored -> redraw());
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("tab", model.tab.name());
        out.putString("window", model.period.name());
        out.putString("exercise", model.selected);
        out.putBoolean("allDays", model.allDays);
        out.putBoolean("strength", model.strength);
        out.putString("filter",model.filter);
        out.putBoolean("four",model.four);
        out.putBoolean("shortcuts",model.shortcuts);
    }

    @Override protected void render() {
        title("历史",false);
        boolean overview = model.tab == Tab.OVERVIEW;
        page.pageTitle.setVisibility(overview ? View.GONE : View.VISIBLE);
        if (overview) new HistoryOverview(this,model).header();
        else button(page.top, "选日期", false, () -> datePicker(this::selectDay));
        if (model.tab == Tab.CALENDAR) button(page.top, model.allDays ? "按日看" : "全部日期", false, () -> {
            model.allDays = !model.allDays;
            top();
        });
        if (!overview || model.shortcuts) card(box -> {
            box.setPadding(dp(4),dp(4),dp(4),dp(4));
            var tabs = line(box);
            String[] names = {"概览","日历","动作","报告"};
            for (Tab tab : Tab.values()) button(tabs,names[tab.ordinal()],model.tab == tab,() -> {
                model.tab = tab;
                model.shortcuts = false;
                top();
            });
            if (overview) {
                button(box,"查看本机四周统计",false,() -> LocalPanels.evidence(this,null));
                button(box,"复盘最近四周",false,() -> Hub.coach(this,"four",null,null));
            }
        });
        LocalDate selected = model.tab == Tab.OVERVIEW ? LocalDate.now() : LocalDate.parse(day);
        HistoryModel.Data result = model.request(data, selected);
        if (result == null) {
            card(box -> label(box, "正在整理本地记录…", 15, false));
            return;
        }
        if (model.tab == Tab.OVERVIEW) {
            new HistoryOverview(this,model).show(result);
            return;
        }
        if (model.tab == Tab.CALENDAR) {
            calendar(selected, result.current());
            return;
        }
        period(selected, result.range());
        if (model.tab == Tab.EXERCISE) exercise(result.current());
        else report(result);
    }

    private void selectDay(String value) {
        day = value;
        model.allDays = false;
        top();
    }

    private void period(LocalDate date, Range range) {
        card(box -> {
            box.setPadding(dp(6), dp(6), dp(6), dp(6));
            var controls = line(box);
            int count = 0;
            for (Period period : Period.values()) {
                if (count++ == 3) controls = line(box);
                var b = button(controls,period.label,model.period == period,() -> {
                    model.period = period;
                    top();
                });
                b.setPadding(0,dp(6),0,dp(6));
            }
            if (model.period != Period.ALL) {
                var bar = line(box);
                button(bar,"上一期",false,() -> selectDay(model.period.move(date,-1).toString()));
                button(bar,"回到今天",false,() -> selectDay(LocalDate.now().toString()));
                button(bar,"下一期",false,() -> selectDay(model.period.move(date,1).toString()));
            }
            label(box, (model.period == Period.ALL ? "全部记录" : range.start()) + " 至 " + range.end(), 14, false)
                    .setGravity(Gravity.CENTER);
        });
    }

    private void calendar(LocalDate selected, Report report) {
        if (!model.allDays) card(box -> {
            box.setPadding(dp(4), dp(4), dp(4), dp(4));
            var controls = line(box);
            button(controls,"上月",false,() -> selectDay(selected.minusMonths(1).toString()));
            button(controls,day.substring(0,7),false,() -> datePicker(this::selectDay));
            button(controls,"下月",false,() -> selectDay(selected.plusMonths(1).toString()));
            var header = line(box);
            for (String token : new String[]{"一","二","三","四","五","六","日"})
                label(header,token,14,false).setGravity(Gravity.CENTER);
            LocalDate first = selected.withDayOfMonth(1);
            int offset = first.getDayOfWeek().getValue() - 1;
            int cells = ((first.lengthOfMonth() + offset + 6) / 7) * 7;
            LinearLayout row = header;
            for (int i=0; i<cells; i++) {
                if (i%7 == 0) row = line(box);
                LocalDate date = first.plusDays(i-offset);
                if (date.getMonth() != first.getMonth()) {
                    add(row,new View(requireContext()));
                    continue;
                }
                String key = date.toString();
                int count = report.heat.getOrDefault(key,0);
                var mark = button(row,date.getDayOfMonth() + "\n" + (count > 0 ? count : "·"),true,
                        () -> selectDay(key));
                mark.setPadding(0,dp(6),0,dp(6));
                mark.setCornerRadius(dp(12));
                int color = count == 0 ? R.color.fog : count < 6 ? R.color.blue_panel
                        : count < 12 ? R.color.lime : R.color.pink_panel;
                mark.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(color)));
                if (key.equals(day)) {
                    mark.setStrokeWidth(dp(2));
                    mark.setSelected(true);
                    mark.setStrokeColor(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.pine)));
                }
                mark.setTextColor(requireContext().getColor(R.color.ink));
                mark.setTextSize(14);
                mark.setContentDescription(key + "，" + count + " 个工作组");
            }
            label(box,"下行数字为工作组数，粉色为 12 组及以上",14,false).setGravity(Gravity.CENTER);
            button(box,"本月 " + report.heat.size() + " 天 · " + report.groups + " 组  ›",false,() -> {
                model.tab = Tab.REPORT;
                model.period = Period.MONTH;
                top();
            });
        });
        Map<String,List<Session>> days = new TreeMap<>(Comparator.reverseOrder());
        for (Session w : Training.history(data)) days.computeIfAbsent(w.day,d -> new ArrayList<>()).add(w);
        for (Meal meal : data.meals) days.computeIfAbsent(meal.day,d -> new ArrayList<>());
        for (Measurement m : data.measurements) days.computeIfAbsent(m.day,d -> new ArrayList<>());
        if (days.isEmpty()) card(box -> label(box,"还没有历史记录",18,true));
        if (!model.allDays) dayCard(day,days.getOrDefault(day,Collections.emptyList()));
        else days.forEach(this::dayCard);
    }

    private void dayCard(String date, List<Session> sessions) {
        card(box -> {
            label(box,date,20,true);
            if (sessions.isEmpty()) label(box,"当日没有已完成的训练",14,false);
            for (Session w : sessions) {
                String time = Instant.ofEpochMilli(w.startedAt).atZone(ZoneId.of(w.zone))
                        .format(DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA));
                int groups = TrainingStats.completedGroups(w);
                String title = w.snapshot == null || w.snapshot.title == null ? "训练" : w.snapshot.title;
                label(box, time + " · " + title + " · " + (groups == 0 ? "仅热身" : groups + " 个工作组"), 16,true);
                label(box, w.startedAt <= 0 || w.endedAt < w.startedAt ? "时长未知" : duration(w.endedAt-w.startedAt), 14,false);
                Set<String> shown = new HashSet<>();
                for (Entry e : w.entries) if (TrainingStats.groups(e,false)>0 && shown.add(token(Key.of(e))))
                    button(box,e.name + " · " + load(e.load) + "  ›",false,() -> {
                        day = date;
                        model.period = Period.FOUR;
                        trend(Key.of(e),false);
                    });
                button(box,"训练报告",true,() -> go(R.id.report,date,w.id));
                if (groups>0) button(box,"复盘这场 · "+date+" "+time,false,() -> Hub.coach(this,"review",date,w.id));
                button(box,"查看实绩与纠错",false,() -> go(R.id.workout,date,w.id));
            }
            long meals = data.meals.stream().filter(m -> date.equals(m.day)).count();
            label(box,meals == 0 ? "当日未记餐" : meals + " 餐 · " + Nutrition.total(data,date,null).label(),15,true);
            var actions = line(box);
            button(actions,"饮食日记",false,() -> go(R.id.diary,date,null));
            button(actions,"每日计划",false,() -> go(R.id.plan,date,null));
            List<Measurement> measured = new ArrayList<>();
            for (Measurement m : data.measurements) if (m.day.equals(date)) measured.add(m);
            measured.sort(Comparator.comparingLong((Measurement m) -> m.measuredAt).reversed());
            if (measured.isEmpty()) label(box,"当日未测量",15,false);
            for (Measurement m : measured)
                label(box,m.metric + "  " + Units.display(m).toPlainString() + " " + Units.symbol(m.metric),15,false);
            button(box,"身体趋势",false,() -> go(R.id.body,date,null));
        });
    }

    static String duration(long millis) {
        return millis / 60000 + " 分 " + millis / 1000 % 60 + " 秒";
    }

    private static String token(Key k) { return k.exerciseId() + "/" + k.load() + "/" + k.timed(); }

    private void trend(Key key, boolean strength) {
        model.tab = Tab.EXERCISE;
        model.strength = strength;
        model.selected = token(key);
        top();
    }

    private static String display(double value) {
        return BigDecimal.valueOf(value).setScale(2,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static String amount(Key k, Volume v) {
        if (k.timed()) return v.seconds + " 秒";
        if (k.load() == Load.BODY) return v.reps + " 次";
        if (v.known == 0) return "缺重量";
        return Units.training().label(v.gramReps) + "·次"
                + (v.missing == 0 ? "" : " · 部分统计");
    }

    private static String estimate(Strength strength) {
        if (strength == null) return "缺少可估算组";
        String ratio = strength.relative() == null ? "" : " · 相对力量 " + display(strength.relative())
                + " 倍（体重测于 " + strength.measuredDay() + "）";
        return "估算 e1RM " + display(Units.training().fromKg(strength.kg())) + " "+Units.training()+" · 来源第 " + strength.source().position() + " 组" + ratio;
    }

    private void exercise(Report result) {
        if (result.series.isEmpty()) {
            card(box -> label(box,"这段时间没有已完成的工作组，可切换日期或查看全部。",16,false));
            return;
        }
        Map<String, Runnable> options = new LinkedHashMap<>();
        Key chosen = null;
        for (var item : result.series.entrySet()) {
            Key key = item.getKey();
            if (token(key).equals(model.selected) || chosen == null && key.exerciseId().equals(model.selected)) chosen = key;
            String name = item.getValue().get(0).name + " · " + load(key.load()) + (key.timed() ? " · 计时" : "");
            options.put((options.size()+1) + "  " + name, () -> trend(key,false));
        }
        if (chosen == null && model.selected != null) {
            card(box -> {
                label(box,"所选动作在本期没有可比组。",16,false);
                button(box,"选择其他动作",false,() -> optionsSheet("选择动作",options));
            });
            return;
        }
        Key key = chosen == null ? result.series.keySet().iterator().next() : chosen;
        List<Sample> values = result.series.get(key);
        model.selected = token(key);
        boolean canEstimate = key.load() == Load.TOTAL && !key.timed();
        boolean strength = canEstimate && model.strength;
        card(box -> {
            Sample last = values.get(values.size()-1);
            button(box,last.name + " · " + load(key.load()) + "  ▾",false,() -> optionsSheet("选择动作",options));
            if (canEstimate) {
                var tabs = line(box);
                button(tabs,"容量",!strength,() -> trend(key,false));
                button(tabs,"估算力量",strength,() -> trend(key,true));
            }
            label(box,strength ? estimate(last.estimate) : "最近一次  " + amount(key,last.volume),18,true);
            chart(box,values,strength);
            if (values.size() < 2) label(box,"再完成一次同口径训练后可比较。",14,false);
            else {
                Sample prior = values.get(values.size()-2);
                Double a = strength ? estimateValue(last) : last.volume.value(key);
                Double b = strength ? estimateValue(prior) : prior.volume.value(key);
                String unit = strength ? " "+Units.training() : key.timed() ? " 秒" : key.load() == Load.BODY ? " 次" : " "+Units.training()+"·次";
                var comparison = label(box, a == null || b == null ? "缺少完整实绩，暂不比较" :
                        "较上次 " + (a > b ? "+" : "") + display(strength || !key.timed() && key.load()!=Load.BODY ? Units.training().fromKg(a-b) : a-b) + unit,15,true);
                comparison.setTextColor(requireContext().getColor(R.color.pink_text));
                var panel = new android.graphics.drawable.GradientDrawable();
                panel.setColor(requireContext().getColor(R.color.pink_panel));
                panel.setCornerRadius(dp(12));
                comparison.setBackground(panel);
                comparison.setPadding(dp(12),dp(8),dp(12),dp(8));
            }
            if (strength) label(box,"仅总重、正重量、1–10 次的普通工作组。缺少记录时断线。",14,false);
        });
        for (int i=values.size()-1; i>=0; i--) {
            Sample sample = values.get(i);
            card(box -> {
                label(box,sample.day + " · " + sample.groups + " 个工作组",16,true);
                label(box,amount(key,sample.volume),16,true);
                if (canEstimate) label(box,estimate(sample.estimate),14,false);
                button(box,"查看实绩与纠错",false,() -> open(sample));
            });
        }
    }

    private static Double estimateValue(Sample sample) {
        return sample.estimate == null ? null : sample.estimate.kg();
    }

    private void open(Sample sample) { go(R.id.workout,sample.day,sample.sessionId); }
    private void chart(LinearLayout box, List<Sample> points, boolean strength) {
        if (strength && points.stream().noneMatch(p -> p.estimate != null)) return;
        box.addView(new HistoryChart(requireContext(),points,strength,this::open),-1,dp(142));
        label(box,"每场一个位置 · 点按可回看实绩",14,false);
    }

    private void report(HistoryModel.Data result) {
        Report current = result.current();
        Report prior = result.prior();
        card(box -> {
            label(box,"训练概览",20,true);
            label(box,summary(current),18,true);
            if (prior != null) label(box,"上期 " + summary(prior),14,false);
            label(box,current.due == 0 ? "未排课" : "排课完成 " + current.completed + "/" + current.due
                    + " 天 · " + display(100.0 * current.completed / current.due) + "%",15,false);
            label(box,"自由训练 " + current.free + " 场",15,false);
            if (current.sessions == 0) label(box,"本期还没有完成的工作组",15,false);
            current.volumes.forEach((basis,v) -> label(box,load(basis) + " · "
                    + amount(new Key("",basis,false),v),15,false));
            if (current.seconds > 0) label(box,"计时动作 · " + current.seconds + " 秒",15,false);
            if (model.period == Period.WEEK)
                button(box,"请教练分析这一周",false,() -> Insights.week(this,data,result.range().start()));
            if (model.period == Period.FOUR)
                button(box,"复盘最近四周",false,() -> Hub.coach(this,"four",null,null));
        });
        Set<String> muscles = new TreeSet<>(current.muscles.keySet());
        muscles.addAll(current.planned.keySet());
        if (!muscles.isEmpty()) card(box -> {
            label(box,"主练肌群 · 工作组",18,true);
            for (String muscle : muscles)
                label(box,muscle + "  实际 " + current.muscles.getOrDefault(muscle,0)
                        + "  计划 " + current.planned.getOrDefault(muscle,0),15,false);
            if (!current.secondary.isEmpty()) {
                label(box,"辅助参与 · 单独统计",16,true);
                current.secondary.forEach((name,n) -> label(box,name + "  " + n + " 组",15,false));
            }
        });
        current.series.forEach((key,points) -> card(box -> {
            label(box,points.get(points.size()-1).name + " · " + load(key.load()),18,true);
            boolean strength = points.stream().anyMatch(p -> p.estimate != null);
            label(box,strength ? "估算力量 · "+Units.training() : "训练容量",15,false);
            chart(box,points,strength);
            button(box,"查看趋势与实绩",false,() -> trend(key,strength));
        }));
        card(box -> {
            label(box,"个人纪录与里程碑",18,true);
            label(box,"首场作为基线，比较历次同口径最佳组，持平不计。",14,false);
            if (current.records.isEmpty()) label(box,"本期暂无新纪录",15,false);
            for (Milestone milestone : current.records) milestone(box,milestone);
            for (Milestone milestone : current.achievements) milestone(box,milestone);
        });
        card(box -> {
            label(box,"身体变化",18,true);
            if (current.changes.isEmpty()) label(box,"本期还没有测量",15,false);
            current.changes.forEach((metric,change) -> {
                Measurement first = change.first(), last = change.last();
                String unit = " " + Units.symbol(metric);
                label(box,metric + " · 测量 " + change.days() + " 天",16,true);
                button(box,first.day + "   " + Units.display(first).toPlainString() + unit,false,
                        () -> go(R.id.body,first.day,null));
                if (change.days() > 1) {
                    button(box,last.day + "   " + Units.display(last).toPlainString() + unit,false,
                            () -> go(R.id.body,last.day,null));
                    BigDecimal diff = Units.difference(last,first);
                    label(box,"变化 " + (diff.signum() > 0 ? "+" : "") + diff.toPlainString() + unit,15,false);
                }
            });
        });
        if (!current.heat.isEmpty()) card(box -> label(box,"训练日明细",18,true));
        new TreeMap<>(current.heat).descendingMap().forEach((date,count) -> card(box ->
                button(box,date + " · " + count + " 个工作组  ›",false,() -> {
                    model.tab = Tab.CALENDAR;
                    selectDay(date);
                })));
    }

    private void milestone(LinearLayout box, Milestone milestone) {
        Evidence source = milestone.source();
        button(box,milestone.title() + " · " + source.day() + " 第 " + source.position() + " 组",false,
                () -> go(R.id.workout,source.day(),source.sessionId()));
    }

    private static String summary(Report r) {
        return r.heat.size() + " 天 · " + r.sessions + " 场 · " + r.groups + " 组 · " + duration(r.millis)
                + (r.unknownDurations > 0 ? "（另有 " + r.unknownDurations + " 场时长未知）" : "");
    }
}
