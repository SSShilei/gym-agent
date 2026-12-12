package com.shilei.gym.ui;

import android.widget.*;
import com.shilei.gym.R;
import com.shilei.gym.body.Body;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.nutrition.*;
import com.shilei.gym.scan.BarcodeScanner;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Consumer;

/** Diary dialogs use the immutable snapshot active when the user opened each operation. */
abstract class HealthMeals extends HealthFoodEditor {
    private final BarcodeScanner scanner = new BarcodeScanner(this, this::scanResult);
    private String scanDraft, scanDataset;
    abstract Meal currentDraft();
    abstract void addToMeal(Meal draft, Portion part);
    abstract void startDraft(Meal draft);

    void dailyActions(State state, String day) {
        detail(Nutrients.summary(state, day));
        pair("设置目标", () -> goals(state, day), "本周饮食", () -> week(state, day));
        pair("再吃一次", () -> recent(state, day), "常用餐与食谱", () -> recipes(state, day, null));
    }

    private void goals(State seen, String day) {
        Goal before = Nutrients.goal(seen, day, false);
        Form form = new Form();
        EditText kcal = form.amount("能量 · 千卡", before == null ? null : before.kcal);
        EditText protein = form.amount("蛋白质 · g", before == null ? null : before.protein);
        EditText carbs = form.amount("碳水 · g", before == null ? null : before.carbs);
        EditText fat = form.amount("脂肪 · g", before == null ? null : before.fat);
        form.open(day + " 起生效 · 留空表示不设", "保存目标", () -> {
            Goal goal = new Goal();
            goal.day = day;
            goal.kcal = number(kcal);
            goal.protein = number(protein);
            goal.carbs = number(carbs);
            goal.fat = number(fat);
            Nutrients.saveGoal(new State(), goal);
            gym.write(seen, s -> Nutrients.saveGoal(s, goal));
        });
    }

    private void week(State seen, String day) {
        Nutrients.Week week = Nutrients.week(seen, day);
        Form form = new Form();
        TextView overview = new TextView(requireContext());
        overview.setText(getString(R.string.week_nutrition_mean, Nutrients.report(week)));
        overview.setTextSize(16);
        overview.setTextColor(color(R.color.ink));
        form.fields.addView(overview);
        for (Nutrients.Day entry : week.days()) {
            StringJoiner text = new StringJoiner("\n");
            text.add(entry.day() + "   ·   " + (entry.weight() == null ? "未称重" :
                    Body.display(entry.weight()).toPlainString() + " kg"));
            boolean complete = true;
            for (Nutrients.Metric metric : Nutrients.Metric.values()) {
                Nutrients.Value value = entry.values().get(metric);
                text.add(value.label(metric, null));
                complete &= value.complete();
            }
            TextView block = new TextView(requireContext());
            block.setPadding(dp(12), dp(10), dp(12), dp(10));
            block.setBackgroundColor(color(complete ? R.color.blue_panel : R.color.card_surface));
            block.setTextColor(color(R.color.ink));
            text.add(complete ? "营养数据完整" : "缺少部分或全部记录");
            block.setText(text.toString());
            form.fields.addView(block, -1, -2);
        }
        form.open("一周饮食与体重", "返回日记", null);
    }

    void extraTools(State seen, Meal draft) {
        pair("扫描条码", () -> {
            scanDraft = draft.id;
            scanDataset = seen.dataset;
            scanner.scan();
        }, "手输商品码", () -> {
            Form form = new Form();
            EditText input = form.input("8、12、13 或 14 位数字", "", true);
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            form.open("本地条码查询", "查找", () -> barcode(seen, draft, input.getText().toString().trim()));
        });
        button("添加常用餐或食谱", false, () -> recipes(seen, draft.day, draft));
    }

    private void scanResult(String raw) {
        State state = gym.state().getValue();
        Meal current = currentDraft();
        if (binding == null || state == null || current == null || !current.id.equals(scanDraft)
                || !state.dataset.equals(scanDataset)) return;
        try { barcode(state, current, raw); }
        catch (IllegalArgumentException e) { toast(e.getMessage()); }
    }

    private void barcode(State seen, Meal draft, String raw) {
        Food existing = Kitchen.lookup(seen, raw);
        Consumer<Food> use = f -> amount(f, null, p -> addToMeal(draft, p));
        if (existing != null) {
            choose(raw + " · " + existing.name, Arrays.asList("填写份量", "解除绑定"), index -> {
                if (index == 0) use.accept(existing);
                else confirm("解除这个商品码？", "食物库和原有餐次会保留。", "解除", () ->
                        gym.write(seen, s -> s.barcodes.removeIf(b -> b.code.equals(Kitchen.code(raw)))));
            });
            return;
        }
        choose("未绑定 · " + raw, Arrays.asList("录入包装标签并绑定", "绑定已有食物"), index -> {
            if (index == 0) label(new Food(), false, "按标签录入营养值", "保存并绑定", food ->
                    gym.write(seen, s -> {
                        Nutrition.saveFood(s, food);
                        Kitchen.bind(s, raw, food.id);
                    }, updated -> {
                        if (binding != null && currentDraft() == draft) use.accept(food);
                    }));
            else search(seen, food -> {
                State current = gym.state().getValue();
                if (current == null || !current.dataset.equals(seen.dataset)) return;
                confirm("绑定 " + raw + "？", food.name, "确认绑定", () ->
                        gym.write(current, s -> Kitchen.bind(s, raw, food.id), saved -> {
                            if (binding != null && currentDraft() == draft) use.accept(food);
                        }));
            });
        });
    }

    private void recent(State state, String day) {
        List<Meal> history = new ArrayList<>(state.meals);
        history.sort(Comparator.comparing((Meal m) -> m.day).reversed());
        if (history.isEmpty()) { toast("还没有已确认的餐次"); return; }
        List<String> labels = new ArrayList<>();
        for (Meal meal : history) labels.add(meal.day + "  " + meal.type + " · "
                + meal.portions.get(0).food.name + " 等 " + meal.portions.size() + " 项");
        choose("选择历史餐次", labels, index -> repeat(state, history.get(index), day));
    }

    void repeat(State seen, Meal meal, String day) {
        Form form = new Form();
        var when = action(day, null);
        when.setOnClickListener(v -> date(when.getText().toString(), when::setText));
        form.fields.addView(when, -1, -2);
        Spinner type = form.list("餐次", Nutrition.TYPES, meal.type);
        EditText multiplier = form.amount("原餐的份数", BigDecimal.ONE);
        CheckBox refresh = new androidx.appcompat.widget.AppCompatCheckBox(requireContext());
        refresh.setText("用当前食物库或食谱更新基准值，未收录的食物保留原值");
        form.fields.addView(refresh);
        form.open("再吃一次", "预览新餐次", () -> startDraft(Kitchen.repeat(seen, meal,
                when.getText().toString(), type.getSelectedItem().toString(), number(multiplier), refresh.isChecked())));
    }

    void saveRecipe(State seen, Meal source, Recipe original) {
        Form form = new Form();
        EditText name = form.input("常用餐或食谱名称", original == null ? "" : original.name, false);
        Spinner unit = form.list("分摊方式", Arrays.asList("总份数", "成品总重 g"),
                original == null || original.servings != null ? "总份数" : "成品总重 g");
        EditText amount = form.amount("共制成几份或多少克", original == null ? BigDecimal.ONE :
                original.servings != null ? original.servings : original.finishedGrams);
        form.open(original == null ? "另存常用餐或食谱" : "保存新版本", "保存食谱", () -> {
            boolean perServing = unit.getSelectedItemPosition() == 0;
            Recipe r = Kitchen.recipe(source, name.getText().toString().trim(), perServing ? number(amount) : null,
                    perServing ? null : number(amount));
            if (original != null) {
                r.id = original.id;
                r.revision = original.revision;
            }
            Kitchen.food(r);
            gym.write(seen, s -> Kitchen.save(s, r), updated -> toast("已保存到常用餐与食谱"));
        });
    }

    private void recipes(State seen, String day, Meal target) {
        if (seen.recipes.isEmpty()) {
            toast("先在已记餐次或草稿中选择「另存常用餐或食谱」");
            return;
        }
        List<String> names = new ArrayList<>();
        for (Recipe recipe : seen.recipes) names.add(recipe.name + " · 第 " + recipe.revision + " 版");
        choose("常用餐与食谱", names, i -> {
            Recipe r = seen.recipes.get(i);
            Food f = Kitchen.food(r);
            choose(r.name + " · 共 " + f.basis.toPlainString() + " " + f.unit,
                    Arrays.asList("按份量记入草稿", "查看与修改配方", "删除食谱"), action -> {
                if (action == 2) {
                    confirm("删除 " + r.name + "？", "已记录的餐次保留原营养快照。", "删除",
                            () -> gym.write(seen, s -> Kitchen.remove(s, r)));
                } else if (action == 1) {
                    Meal ingredients = Nutrition.draft(day, "午餐");
                    ingredients.portions = r.ingredients;
                    ingredients(seen, r, Nutrition.copy(ingredients));
                } else {
                    Form form = new Form();
                    Spinner type = target == null ? form.list("餐次", Nutrition.TYPES, "午餐") : null;
                    EditText quantity = form.amount("食用量 · " + f.unit, "份".equals(f.unit) ? BigDecimal.ONE : null);
                    form.open(r.name, "放入草稿", () -> {
                        Portion p = Kitchen.serving(r, number(quantity));
                        if (target == null) {
                            Meal next = Nutrition.draft(day, type.getSelectedItem().toString());
                            next.portions.add(p);
                            startDraft(next);
                        } else addToMeal(target, p);
                    });
                }
            });
        });
    }

    private void ingredients(State seen, Recipe r, Meal ingredients) {
        Form form = new Form();
        LinearLayout list = column();
        form.fields.addView(list);
        Runnable redraw = () -> {
            list.removeAllViews();
            for (Portion p : ingredients.portions) {
                var part = action(p.food.name + " · " + p.amount.toPlainString() + " " + p.unit + " · 移除", null);
                part.setOnClickListener(v -> { ingredients.portions.remove(p); list.removeView(v); });
                list.addView(part, -1, -2);
            }
        };
        redraw.run();
        form.fields.addView(action("添加食材", () -> {
            State now = gym.state().getValue();
            if (now == null || !seen.dataset.equals(now.dataset)) return;
            search(now, f -> amount(f, null, p -> {
                if (p.amount == null || p.amount.signum() <= 0) throw new IllegalArgumentException("请填写使用量");
                ingredients.portions.add(p);
                redraw.run();
            }));
        }), -1, -2);
        form.open(r.name + " · 第 " + r.revision + " 版", "修改名称和产量", () -> {
            if (ingredients.portions.isEmpty()) throw new IllegalArgumentException("请添加食材");
            State current = gym.state().getValue();
            if (current != null && current.dataset.equals(seen.dataset)) saveRecipe(current, ingredients, r);
        });
    }
}
