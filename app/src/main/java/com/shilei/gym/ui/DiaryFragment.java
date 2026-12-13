package com.shilei.gym.ui;

import android.os.Bundle;
import android.view.View;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.google.gson.Gson;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.nutrition.Nutrition;
import com.shilei.gym.nutrition.Nutrients;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

public final class DiaryFragment extends HealthMeals {
    /** Draft and pending photo target stay in memory only, including during configuration changes. */
    public static final class Editor extends ViewModel {
        String day, dataset;
        Meal draft, append;
        boolean editing, saving, quick;
        final MutableLiveData<String> success = new MutableLiveData<>();

        void begin(Meal value, boolean edit, Meal target) {
            draft = value;
            append = target;
            editing = edit;
        }

        void reset() {
            begin(null, false, null);
            saving = false;
            quick = false;
        }
    }

    private Editor editor;
    private State state;
    private OnBackPressedCallback back;

    @Override public void onViewCreated(@NonNull View view, Bundle saved) {
        formatPage();
        editor = new ViewModelProvider(this).get(Editor.class);
        if (editor.day == null) {
            Bundle args = getArguments() == null ? Bundle.EMPTY : getArguments();
            String today = LocalDate.now().toString();
            editor.day = saved == null ? args.getString("day", today) : saved.getString("day", today);
            if (saved == null && ("new".equals(args.getString("id")) || args.getBoolean("quickMeal"))) {
                editor.quick = true;
                int hour = LocalTime.now().getHour();
                String type = hour < 10 ? "早餐" : hour < 15 ? "午餐" : hour < 21 ? "晚餐" : "加餐";
                editor.begin(Nutrition.draft(editor.day, type), false, null);
            }
        }
        back = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() { back(); }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), back);
        editor.success.observe(getViewLifecycleOwner(), dataset -> {
            if (dataset == null) return;
            editor.success.setValue(null);
            render();
            top();
            State current = gym.state().getValue();
            if (current != null && dataset.equals(current.dataset)) returnToSource();
        });
        gym.state().observe(getViewLifecycleOwner(), latest -> {
            if (editor.dataset != null && !editor.dataset.equals(latest.dataset)) editor.reset();
            editor.dataset = latest.dataset;
            state = latest;
            editor.saving = false;
            render();
        });
        getParentFragmentManager().setFragmentResultListener("photoCandidates",
                getViewLifecycleOwner(), (key, result) -> {
                    Meal meal = editor.draft;
                    if (meal == null || meal.whole || editor.saving) return;
                    try {
                        Portion[] items = new Gson().fromJson(result.getString("portions"), Portion[].class);
                        if (items == null || items.length == 0 || items.length + meal.portions.size() > 200)
                            throw new IllegalArgumentException();
                        for (Portion p : items) Nutrition.kcal(p);
                        meal.portions.addAll(Arrays.asList(items));
                        render();
                        toast("请核对食物和份量，可补充油、酱料或饮料");
                    } catch (RuntimeException e) {
                        toast("无法使用识别结果，请手动添加");
                    }
                });
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("day", editor.day);
    }

    @Override public void onDestroyView() {
        state = null;
        back = null;
        super.onDestroyView();
    }

    @Override protected void back() {
        if (editor.draft == null) super.back();
        else if (!editor.saving) {
            if (editor.draft.portions.isEmpty() && !editor.editing) discard();
            else confirm("放弃本次编辑？", "原有餐次不会改变。", "放弃", this::discard);
        }
    }

    private void discard() {
        boolean quick = editor.quick;
        editor.reset();
        if (quick) { super.back(); return; }
        render();
        top();
    }

    private void render() {
        if (state == null || binding == null) return;
        binding.content.removeAllViews();
        back.setEnabled(editor.draft != null);
        if (editor.draft == null) diary();
        else preview(editor.draft);
    }

    private void diary() {
        binding.bar.setTitle(R.string.diary);
        String day = editor.day;
        LocalDate date = LocalDate.parse(day);
        Runnable create = () -> choose("选择餐次", Nutrition.TYPES, index ->
                begin(Nutrition.draft(day, Nutrition.TYPES.get(index)), false, null));
        pageTitle("饮食日记", date.format(java.time.format.DateTimeFormatter.ofPattern(
                date.getYear() == LocalDate.now().getYear() ? "M 月 d 日 · EEEE" : "yyyy 年 M 月 d 日 · EEEE",
                Locale.CHINA)), "记一餐", create, this::back);
        Nutrition.Total today = Nutrition.total(state, day, null);
        Nutrition.Total yesterday = Nutrition.total(state, date.minusDays(1).toString(), null);
        String hint = "仅汇总已确认的记录";
        if (today.known > 0 && yesterday.known > 0) {
            BigDecimal difference = today.kcal.subtract(yesterday.kcal).setScale(1, RoundingMode.HALF_UP);
            hint = "已知热量较前一日 " + (today.estimated || yesterday.estimated ? "约 " : "")
                    + (difference.signum() > 0 ? "+" : "") + difference.toPlainString() + " 千卡"
                    + (today.missing + yesterday.missing > 0 ? "（部分统计）" : "");
        }
        nutritionCard(state, day, hint);
        primary("记一餐", create);
        List<Meal> meals = Nutrition.meals(state, day);
        var title = line(null);
        var heading = caption(title, "当天餐次",16,color(R.color.ink));
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        flex(heading);
        caption(title, meals.size() + " 条记录",13,color(R.color.muted));
        var box = card();
        if (meals.isEmpty()) caption(box,"暂无记录",15,color(R.color.muted));
        else box.setPadding(dp(13),0,dp(13),0);
        int count = 0;
        for (String type : Nutrition.TYPES) {
            for (Meal meal : meals) {
                if (!meal.type.equals(type)) continue;
                if (count++ > 0) divider(box,0);
                var protein = Nutrients.Metric.PROTEIN;
                var event = line(box);
                var text = column();
                event.addView(text);
                flex(text);
                event.setPadding(0,dp(9),0,dp(9));
                caption(text, type + " · " + describe(meal),15,color(R.color.ink))
                        .setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                caption(text, Nutrition.total(meal).label() + " · "
                        + Nutrients.total(meal.portions,protein).label(protein,null),13,color(R.color.muted));
                var chevron = new android.widget.ImageView(requireContext());
                chevron.setImageResource(R.drawable.v22_chevron);
                event.addView(chevron,dp(18),dp(18));
                event.setFocusable(true);
                event.setOnClickListener(v -> existing(meal));
            }
        }
        button("选择日期  ·  " + day, false, () -> date(day, this::change));
        pair("前一天", () -> change(date.minusDays(1).toString()), "后一天",
                () -> change(date.plusDays(1).toString()));
        button("各餐合计与补录", false, () -> {
            List<String> labels = new ArrayList<>();
            for (String type : Nutrition.TYPES)
                labels.add(type + "    " + Nutrition.total(state,day,type).label());
            choose("选择餐次补录", labels, i -> begin(Nutrition.draft(day,Nutrition.TYPES.get(i)), false, null));
        });
        dailyActions(state, day);
        button("管理自建食物", false, () -> search(state, null));
    }

    private void change(String day) {
        if (day.length() != 10 || day.startsWith("0000")) return;
        editor.day = day;
        render();
        top();
    }

    private static String describe(Meal meal) {
        StringBuilder title = new StringBuilder();
        for (Portion p : meal.portions) {
            if (title.length() > 0) title.append("、");
            title.append(p.food.name);
            if (title.length() > 28) {
                title.append("…");
                break;
            }
        }
        return title + "  ·  " + meal.portions.size() + " 项";
    }

    private void existing(Meal meal) {
        State seen = state;
        List<String> choices = new ArrayList<>(Arrays.asList("查看与编辑", "移动日期或餐次", "删除这餐", "再吃一次", "另存常用餐或食谱"));
        if (!meal.whole) choices.add("向这餐追加食物");
        choose(describe(meal), choices, i -> {
            if (i == 2) confirm("删除这餐？", meal.day + " " + meal.type + "\n" + describe(meal),
                    "删除", () -> gym.write(seen, s -> Nutrition.delete(s, meal.id, meal.revision)));
            else if (i == 3) repeat(seen, meal, LocalDate.now().toString());
            else if (i == 4) saveRecipe(seen, meal, null);
            else if (i == 5) begin(Nutrition.draft(meal.day, meal.type), false, meal);
            else {
                begin(Nutrition.copy(meal), true, null);
                if (i == 1) editDay(meal);
            }
        });
    }

    @Override Meal currentDraft() { return editor.draft; }
    @Override void startDraft(Meal draft) { begin(draft, false, null); }
    @Override void addToMeal(Meal draft, Portion part) { put(draft, null, part); }

    private void begin(Meal meal, boolean edit, Meal target) {
        editor.begin(meal, edit, target);
        render();
        top();
    }

    private void editDay(Meal meal) {
        date(meal.day, day -> {
            editor.draft.day = day;
            render();
        });
    }

    private void preview(Meal m) {
        String mode = editor.editing ? "编辑餐次" : editor.append != null ? "追加食物" : "新建餐次";
        binding.bar.setVisibility(View.VISIBLE);
        binding.bar.setTitle(mode);
        String note = editor.append == null ? "确认后才会计入当天" : "追加至 " + describe(editor.append);
        summary(m.day + "  ·  " + m.type + "  ·  " + mode, Nutrition.total(m).label(), note);
        if (editor.saving) { text("正在保存…"); return; }
        if (editor.append == null) {
            pair(m.day, () -> editDay(m), m.type, () -> choose("选择餐次", Nutrition.TYPES, i -> {
                m.type = Nutrition.TYPES.get(i);
                render();
            }));
        }
        if (!editor.editing && !m.whole) {
            button(editor.append == null ? "选择追加到已有餐次" : "改为新建餐次", false,
                    () -> append(m));
        }
        if (!m.portions.isEmpty()) {
            detail(Nutrients.summary(m.portions, null));
            button("确认" + mode, true, () -> submit(m));
            if (m.portions.stream().noneMatch(p -> p.food.recipeId != null))
                button("另存常用餐或食谱", false, () -> saveRecipe(state, m, null));
            for (Portion p : m.portions) {
                String quantity = p.amount == null ? "份量待补" : p.amount.toPlainString() + " " + p.unit;
                BigDecimal kcal = Nutrition.kcal(p);
                String energy = kcal == null ? "热量待补" : kcal.setScale(1, RoundingMode.HALF_UP).toPlainString() + " 千卡";
                button(p.food.name + "  " + p.food.state + "\n" + quantity + "  ·  "
                        + (p.estimated ? "约 " : "") + energy + "  ·  编辑", false, () -> editPortion(m, p));
            }
        }
        if (!m.whole) {
            button("添加食物", m.portions.isEmpty(), () -> search(state, f ->
                    amount(f, null, p -> put(m, null, p))));
            pair("手输标签", () -> label(new Food(), false, "手输食物或包装标签", "设置份量",
                            f -> amount(f, null, p -> put(m, null, p))),
                    "餐照识别", () -> NavHostFragment.findNavController(this).navigate(R.id.photo));
            extraTools(state, m);
            if (m.portions.isEmpty() && editor.append == null) button("直接录入整份热量", false, () -> whole(m, null));
        }
        button("取消编辑", false, this::back);
    }

    private void append(Meal m) {
        if (editor.append != null) {
            editor.append = null;
            render();
            return;
        }
        List<Meal> targets = Nutrition.meals(state, m.day);
        targets.removeIf(old -> old.whole || !old.type.equals(m.type));
        if (targets.isEmpty()) { toast("当前日期没有可追加的同类分项餐次"); return; }
        List<String> labels = new ArrayList<>();
        for (Meal old : targets) labels.add(describe(old) + "\n" + Nutrition.total(old).label());
        choose("选择要追加的餐次", labels, index -> {
            editor.append = targets.get(index);
            render();
        });
    }

    private void whole(Meal m, Portion previous) {
        label(previous == null ? new Food() : previous.food, true, "整份热量", "放入草稿", f -> {
            Portion p = Nutrition.portion(f, BigDecimal.ONE, "份", previous != null && previous.estimated);
            p.method = "label";
            m.whole = true;
            put(m, previous, p);
        });
    }

    private void editPortion(Meal m, Portion p) {
        List<String> actions = new ArrayList<>(Arrays.asList("移除此项", p.estimated ? "标为准确" : "标为估算"));
        if (m.whole) actions.add("修改整份热量");
        else actions.addAll(Arrays.asList("修改份量", "更换食物", "修订名称、状态或标签"));
        choose(p.food.name, actions, index -> {
            switch (index) {
                case 0 -> { m.portions.remove(p); m.whole = false; render(); }
                case 1 -> { p.estimated = !p.estimated; render(); }
                case 2 -> {
                    if (m.whole) whole(m, p);
                    else amount(p.food, p, updated -> put(m, p, updated));
                }
                case 3 -> search(state, f -> amount(f, p, updated -> put(m, p, updated)));
                case 4 -> label(p.food, false, "修订本条记录", "设置份量",
                        f -> amount(f, p, updated -> put(m, p, updated)));
                default -> throw new IllegalArgumentException();
            }
        });
    }

    private void put(Meal m, Portion previous, Portion p) {
        if (m != editor.draft) return;
        if (previous == null) {
            if (m.portions.size() >= 200) { toast("单餐最多 200 项"); return; }
            m.portions.add(p);
        } else {
            p.id = previous.id;
            p.revision = previous.revision + 1;
            p.method = previous.method;
            m.portions.set(m.portions.indexOf(previous), p);
        }
        render();
    }

    private void submit(Meal m) {
        State seen = state;
        Meal copy = Nutrition.copy(m);
        Meal target = editor.append;
        boolean editing = editor.editing;
        String message = copy.day + "  " + copy.type + "\n" + describe(copy) + "\n"
                + Nutrients.summary(copy.portions, null) + (target == null ? "" : "\n追加至 " + describe(target));
        confirm(editing ? "确认修改？" : target == null ? "另建这一餐？" : "追加到已有餐次？",
                message, "保存", () -> {
                    if (editor.saving || m != editor.draft) return;
                    editor.saving = true;
                    render();
                    if (editing) gym.write(seen, s -> Nutrition.update(s, copy), updated -> saved(m));
                    else gym.confirm(seen, Nutrition.RECEIPT, copy.id, s -> Nutrition.confirm(s, copy,
                            target == null ? null : target.id, target == null ? 0 : target.revision), updated -> saved(m));
                });
    }

    private void saved(Meal draft) {
        if (editor.draft != draft) return;
        editor.day = draft.day;
        String returnDataset = editor.quick ? editor.dataset : "";
        editor.reset();
        editor.success.setValue(returnDataset);
    }
}
