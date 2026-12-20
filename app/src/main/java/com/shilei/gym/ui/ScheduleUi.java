package com.shilei.gym.ui;

import android.text.InputType;
import android.widget.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Planning;
import com.shilei.gym.training.Training;
import java.time.LocalDate;
import java.util.*;

/** Rule previews are independent of confirmed calendar exceptions. */
final class ScheduleUi {
    private ScheduleUi() {}
    private static final String[] DAYS = {"周一","周二","周三","周四","周五","周六","周日"};

    static void show(TrainingPage page, String monday) {
        State seen = page.data;
        Editor panel = new Editor(page,new PlanSheet(page,"排课规则"));
        page.label(panel.box, "固定周按星期重复。轮换随有效训练完成推进，休息和自由训练不占位。", 15, false);
        creation(page,panel,monday,false);
        creation(page,panel,monday,true);
        for (Schedule rule : seen.schedules) {
            boolean rotation = "rotation".equals(rule.mode);
            String state = rule.enabled ? "生效中" : "已停用";
            page.label(panel.box, rule.name + " · " + state, 17, true);
            page.label(panel.box, rule.startDay + " 至 " + (rule.endDay == null ? "长期" : rule.endDay)
                    + (rotation ? " · 下一项 " + (rule.pointer + 1) + "/" + rule.slots.size()
                    : " · " + (rule.slots.size() / 7) + " 周循环"), 14, false);
            page.button(panel.box, "查看或编辑规则", false, () -> {
                panel.sheet.dismiss();
                configure(page, seen, rule, rotation);
            });
            if (rule.enabled) page.button(panel.box, "停用规则", false, () -> page.confirm("停止预排？",
                    "已确认日期和训练记录均会保留。", "停用", () -> {
                        panel.sheet.dismiss();
                        page.gym.write(seen, s -> {
                            Schedule current = State.require(s.schedules, rule.id);
                            current.enabled = false;
                            current.revision++;
                        });
                    }));
        }
        if (seen.schedules.stream().noneMatch(rule -> rule.enabled)) {
            panel.show();
            return;
        }
        page.label(panel.box, "本周预排", 18, true);
        PlanDate dates=PlanDate.now();
        List<Plan> proposals = new ArrayList<>();
        LocalDate start = LocalDate.parse(monday);
        for (int i = 0; i < 7; i++) {
            String date = start.plusDays(i).toString();
            String label = date + " · " + DAYS[i];
            if (Planning.locked(seen, date)) label += " · 已开练，锁定";
            else if (seen.plan(date) != null) label += " · 保留已排计划";
            else if (Planning.resting(seen, date)) label += " · 已确认休息";
            else if (date.compareTo(dates.today().toString()) < 0) label += " · 已过去";
            else {
                try {
                    Plan preview = Planning.estimate(seen, date);
                    if (preview != null) {
                        proposals.add(preview);
                        label += " · 预计 " + preview.title + " · " + TrainingPage.duration(seen, preview);
                    } else label += " · 无训练预排";
                } catch (IllegalArgumentException invalid) { label += " · " + invalid.getMessage(); }
            }
            page.label(panel.box, label, 14, false);
        }
        if (proposals.isEmpty()) panel.show();
        else panel.save("确认排入 " + proposals.size() + " 天", () -> page.gym.write(seen, dates.guard(s -> {
            for (Plan p : proposals) {
                if (Planning.locked(s, p.day) || s.plan(p.day) != null || Planning.resting(s, p.day)
                        || p.day.compareTo(LocalDate.now().toString()) < 0)
                    throw new IllegalStateException(p.day + " 安排有变化，请重新预览");
                Training.applyPlan(s, p);
            }
        },proposals.stream().map(p -> p.day).toArray(String[]::new))));
    }

    private static void creation(TrainingPage page, Editor panel, String monday, boolean rotation) {
        int limit=rotation?364:52;
        EditText size=panel.count(rotation?"轮换项数":"周期周数",rotation?3:1,1,limit);
        PlanSheet.chip(page,panel.box,rotation?"新建轮换":"新建固定周或多周周期",
                com.shilei.gym.R.color.v22_chip,com.shilei.gym.R.drawable.plan22_plus,() -> {
            int count=Editor.number(size,1,limit);
            panel.sheet.dismiss();
            Schedule rule = new Schedule();
            rule.mode = rotation ? "rotation" : "fixed";
            rule.name = rotation ? count + " 项轮换" : count + " 周固定周期";
            rule.startDay = monday;
            for (int i = 0; i < count * (rotation ? 1 : 7); i++) rule.slots.add(new Slot());
            configure(page, page.data, rule, rotation);
        });
    }

    private static void configure(TrainingPage page, State seen, Schedule original, boolean rotation) {
        Editor edit = new Editor(page,new PlanSheet(page,"编辑排课规则"));
        EditText name = edit.field("名称", original.name, InputType.TYPE_CLASS_TEXT);
        EditText from = edit.field("开始日期 yyyy-MM-dd", original.startDay, InputType.TYPE_CLASS_TEXT);
        EditText until = edit.field("结束日期，可留空", original.endDay, InputType.TYPE_CLASS_TEXT);
        List<Template> all = Planning.templates(seen);
        List<String> options = new ArrayList<>();
        if (!rotation) options.add("休息");
        for (Template t : all) options.add(t.name);
        List<Spinner> choices = new ArrayList<>();
        List<EditText> percents = new ArrayList<>();
        for (int i = 0; i < original.slots.size(); i++) {
            Slot old = original.slots.get(i);
            if (rotation || i % 7 == 0) {
                page.label(edit.box, rotation ? "第 " + (i + 1) + " 项" : "第 " + (i / 7 + 1) + " 周", 17, true);
                percents.add(edit.count("目标比例 %", old.percent,1,200));
            }
            LinearLayout line = page.line(edit.box);
            if (!rotation) page.label(line, DAYS[i % 7], 15, false)
                    .setLayoutParams(new LinearLayout.LayoutParams(page.dp(64),-2));
            Spinner choice = edit.choice(line, options);
            for (int j = 0; j < all.size(); j++)
                if (all.get(j).id.equals(old.templateId)) choice.setSelection(j + (rotation ? 0 : 1));
            choices.add(choice);
        }
        edit.save("预览变更", () -> {
            Schedule next = new Schedule();
            next.id = original.id;
            next.revision = original.revision;
            next.name = Editor.value(name);
            next.startDay = Editor.value(from);
            next.endDay = Editor.value(until).isEmpty() ? null : Editor.value(until);
            next.mode = original.mode;
            next.pointer = original.pointer;
            next.enabled = true;
            if (next.name.isEmpty() || next.name.length() > 64) throw new IllegalArgumentException("请输入 1 到 64 字的名称");
            StringBuilder summary = new StringBuilder(next.startDay).append(" 起 · ").append(next.name);
            for (int i = 0; i < choices.size(); i++) {
                Slot slot = new Slot();
                Slot old = original.slots.get(i);
                int selected = choices.get(i).getSelectedItemPosition();
                int index = selected - (rotation ? 0 : 1);
                slot.templateId = index < 0 ? null : all.get(index).id;
                if (Objects.equals(old.templateId, slot.templateId)) slot.id = old.id;
                slot.percent = Editor.number(percents.get(rotation ? i : i / 7), 1, 200);
                next.slots.add(slot);
                if (rotation || i % 7 == 0) summary.append("\n").append(rotation ? "第 " + (i+1) + " 项" :
                        "第 " + (i/7+1) + " 周").append(" · ").append(slot.percent).append("%");
                summary.append("\n").append(rotation ? "" : DAYS[i % 7] + "  ").append(options.get(selected));
            }
            State trial = new State();
            trial.templates.addAll(seen.templates);
            if (seen.schedules.contains(original)) trial.schedules.add(original);
            trial.exercises.addAll(seen.exercises);
            trial.profiles.addAll(seen.profiles);
            Planning.save(trial, next);
            for (Schedule r : seen.schedules)
                if (!r.id.equals(next.id) && r.enabled && (r.endDay == null || next.startDay.compareTo(r.endDay) <= 0)
                        && (next.endDay == null || r.startDay.compareTo(next.endDay) <= 0))
                    summary.append("\n将停用重叠规则 · ").append(r.name);
            summary.append("\n已排计划和实绩保留。新预排需另行确认。");
            page.confirm("启用这份规则？", summary.toString(), "确认启用", () ->
                    page.gym.write(seen, s -> Planning.save(s, next), saved -> {
                        if (page.page != null) show(page, LocalDate.parse(next.startDay).with(java.time.DayOfWeek.MONDAY).toString());
                    }));
        });
    }
}
