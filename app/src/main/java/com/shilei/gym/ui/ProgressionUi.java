package com.shilei.gym.ui;

import android.app.DatePickerDialog;
import android.widget.*;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.*;
import java.time.LocalDate;
import java.util.*;

final class ProgressionUi {
    private ProgressionUi() {}
    private static final List<String> RULES = Arrays.asList("off", "linear", "double");

    static void next(TrainingPage page, Session session) {
        Editor choose = new Editor(page, "下一次训练目标");
        State seen = page.data;
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        page.label(choose.box, "选择要调整的计划。只修改未开练的日期，模板和历史不变。", 15, false);
        List<Plan> upcoming = new ArrayList<>(seen.plans);
        upcoming.sort(Comparator.comparing(p -> p.day));
        for (Plan p : upcoming) {
            if (p.day.compareTo(tomorrow.toString()) < 0 || Planning.locked(seen, p.day)) continue;
            for (Entry e : p.entries) {
                if (session.entries.stream().noneMatch(a -> e.exerciseId.equals(a.exerciseId))) continue;
                page.button(choose.box, p.day + " · " + e.name, false, () -> {
                    choose.sheet.dismiss();
                    show(page, p, e);
                });
            }
        }
        page.button(choose.box, "将本场目标带入新计划", true, () -> {
            choose.sheet.dismiss();
            page.track(new DatePickerDialog(page.requireContext(), (picker, y, m, d) -> {
                String day = LocalDate.of(y, m + 1, d).toString();
                PlanDate copied=PlanDate.now();
                if (seen.plan(day) != null || Planning.resting(seen, day) || Planning.locked(seen, day)
                        || day.compareTo(LocalDate.now().toString()) < 0) {
                    page.toast("请选择尚未安排的未来日期");
                    return;
                }
                try {
                    Template copy = Planning.fromSession(session, "本场目标", false);
                    Plan p = new Plan();
                    p.day = day;
                    p.entries = copy.entries;
                    p.title = session.snapshot.title;
                    p.source = "copy";
                    Training.validatePlan(seen, p);
                    Editor panel = new Editor(page, "带入 " + day);
                    page.label(panel.box, "复制全部目标，点一个动作预览进阶。保存后仍可逐项修改。", 15, false);
                    for (Entry e : p.entries) page.button(panel.box, e.name, false, () -> {
                        panel.sheet.dismiss();
                        show(page, p, e);
                    });
                    panel.save("确认复制原目标", () -> commit(page, seen, p,copied));
                } catch (IllegalArgumentException invalid) { page.toast(invalid.getMessage()); }
            }, tomorrow.getYear(), tomorrow.getMonthValue() - 1, tomorrow.getDayOfMonth())).show();
        });
        choose.show();
    }

    static void show(TrainingPage page, Plan plan, Entry source) {
        State seen = page.data;
        if (Planning.locked(seen, plan.day) || plan.day.compareTo(LocalDate.now().toString()) < 0) {
            page.toast("已开练或过去的日期不能应用进阶");
            return;
        }
        Plan copy = Training.editPlan(seen, plan.day);
        if (seen.plan(plan.day) == null) copy = plan;
        else if (!copy.id.equals(plan.id) || copy.revision != plan.revision) {
            page.toast("计划已变化，请重新打开");
            return;
        }
        Plan draft = copy;
        Entry target = State.require(draft.entries, source.id);
        SetRow first = null;
        for (SetRow row : target.sets) if (!row.warmup) { first = row; break; }
        if (first == null) { page.toast("缺少工作组"); return; }
        Editor edit = new Editor(page, source.name + " · 进阶");
        page.label(edit.box, "线性进阶要求全部达到固定目标。双重进阶先提高次数，全部达到上限再调整重量。", 14, false);
        Spinner rule = edit.choice(edit.box, Arrays.asList("沿用原计划", "线性进阶", "双重进阶"));
        rule.setSelection(Math.max(0, RULES.indexOf(target.progression)));
        String unit = target.timed ? "秒" : "次";
        int limit = target.timed ? 86400 : 10000;
        EditText min = edit.count("双重进阶下限 · " + unit, first.minCount == null ? first.count : first.minCount,1,limit);
        EditText max = edit.count("双重进阶上限 · " + unit, first.maxCount == null ? Math.min(limit,first.count + 2) : first.maxCount,1,limit);
        List<String> levels = new ArrayList<>();
        levels.add("不限制用力程度");
        for (int i = 0; i <= 5; i++) levels.add("最低 RIR " + i);
        levels.add("RIR 5 以上");
        for (int i = 2; i <= 20; i++) levels.add("最高 RPE " + i / 2.0);
        Spinner effort = edit.choice(edit.box, levels);
        if (target.targetHalf != null) effort.setSelection("RIR".equals(target.targetScale)
                ? (target.targetHalf == 11 ? 7 : 1 + target.targetHalf / 2) : target.targetHalf + 6);
        edit.save("查看下次目标", () -> {
            target.progression = RULES.get(rule.getSelectedItemPosition());
            int index = effort.getSelectedItemPosition();
            target.targetScale = index == 0 ? null : index < 8 ? "RIR" : "RPE";
            target.targetHalf = index == 0 ? null : (index == 7 ? 11 : index < 7 ? 2 * (index - 1) : index - 6);
            for (SetRow row : target.sets) if (!row.warmup) {
                if ("double".equals(target.progression)) {
                    row.minCount = Editor.number(min, 1, limit);
                    row.maxCount = Editor.number(max, row.minCount, limit);
                    row.count = Math.min(row.maxCount, Math.max(row.count, row.minCount));
                } else row.minCount = row.maxCount = null;
            }
            preview(page, seen, draft, target, Progression.preview(seen, target));
        });
    }

    private static void preview(TrainingPage page, State seen, Plan draft, Entry target, Progression.Suggestion suggestion) {
        PlanDate dates=PlanDate.now();
        Editor editor = new Editor(page, draft.day + " · " + target.name);
        if (suggestion.sessionId() != null) {
            Session source = State.require(seen.sessions, suggestion.sessionId());
            page.label(editor.box, "依据 " + source.day + " 的实绩", 14, false);
        }
        page.label(editor.box, suggestion.reason(), 17, true);
        if (!"off".equals(target.progression) && target.load != Load.ASSISTED)
            page.button(editor.box, "手动选择可比实绩", false, () -> {
                if (page.data != seen) { page.toast("记录已变更，请重新打开"); return; }
                Map<String,Runnable> options = new LinkedHashMap<>();
                for (Session w : Training.history(seen)) for (Entry e : w.entries) {
                    if (!target.exerciseId.equals(e.exerciseId) || e.timed != target.timed || e.load != target.load) continue;
                    StringJoiner values = new StringJoiner(" / ");
                    for (SetRow r : e.sets) if (!r.warmup && r.status == Status.DONE)
                        values.add(TrainingPage.amount(e, r.actualGrams, r.actualCount));
                    if (values.length() == 0) continue;
                    String label = (options.size()+1) + " · " + w.day + " · " + values;
                    options.put(label, () -> {
                        editor.sheet.dismiss();
                        preview(page, seen, draft, target, Progression.fromHistory(seen, target, w.id, e.id));
                    });
                }
                if (options.isEmpty()) page.toast("还没有相同口径的工作组");
                else page.optionsSheet("选择进阶依据", options);
            });
        if (Training.exercises(new State()).stream().anyMatch(x -> x.id.equals(target.exerciseId)))
            page.button(editor.box, "请教练解释进阶依据", false, () ->
                    com.shilei.gym.assistant.Insights.progression(page, seen, suggestion));
        List<Runnable> changes = new ArrayList<>();
        var equipment=PlanFillUi.localDraft(page,target);
        int i = 0;
        for (SetRow row : suggestion.entry().sets) if (!row.warmup) {
            page.label(editor.box, "工作组 " + (++i), 15, true);
            EditText weight = target.load == Load.BODY ? null : PlanFillUi.weight(page,editor.box,target,row.grams,equipment);
            EditText count = editor.count(target.timed ? "秒数" : "次数",row.count,1,target.timed?86400:10000);
            changes.add(() -> {
                row.grams = Editor.grams(weight);
                row.count = Editor.number(count, 1, target.timed ? 86400 : 10000);
            });
        }
        if (suggestion.changed()) page.button(editor.box, "只保存规则和原目标", false, () -> {
            editor.sheet.dismiss();
            commit(page, seen, draft,dates);
        });
        editor.save("确认这一天的目标", () -> {
            for (Runnable apply : changes) apply.run();
            Training.warmup(seen, suggestion.entry());
            draft.entries.set(draft.entries.indexOf(State.require(draft.entries, target.id)), suggestion.entry());
            Training.validatePlan(seen, draft);
            commit(page, seen, draft,dates);
        });
    }

    private static void commit(TrainingPage page, State seen, Plan draft, PlanDate dates) {
        page.gym.write(seen, dates.guard(s -> {
            if (Planning.locked(s, draft.day) || draft.day.compareTo(LocalDate.now().toString()) < 0)
                throw new IllegalStateException("日期已过或已经开练");
            Training.estimateSeconds(s, draft);
            Training.applyPlan(s, draft);
        },draft.day), s -> {
            if (page.page != null && !draft.day.equals(page.day)) page.go(R.id.plan, draft.day, null);
            else page.toast("已更新 " + draft.day + " 的目标");
        });
    }
}
