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

    /** Uses the same archived-day values and effective goal as the home summary. */
    void nutritionCard(State state, String day, String comparison) {
        Goal goal = Nutrients.goal(state, day, false);
        var totals = Nutrients.day(state, day).values();
        var energy = totals.get(Nutrients.Metric.ENERGY);
        LinearLayout box = card();
        boolean stack = getResources().getConfiguration().fontScale > 1.25f ||
                getResources().getConfiguration().screenWidthDp <= 320;
        LinearLayout main = new LinearLayout(requireContext());
        main.setGravity(android.view.Gravity.CENTER_VERTICAL);
        main.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        main.setPadding(0,dp(1),0,dp(5));
        box.addView(main,-1,-2);
        FrameLayout ring = new FrameLayout(requireContext());
        int size = dp(getResources().getConfiguration().screenWidthDp < 355 ? 86 : 100);
        var arc = new com.google.android.material.progressindicator.CircularProgressIndicator(requireContext());
        arc.setIndicatorSize(size);
        arc.setIndicatorInset(0);
        arc.setTrackThickness(dp(9));
        arc.setIndicatorColor(dark() ? 0xff9dbbff : 0xff527fdd);
        arc.setTrackCornerRadius(0);
        arc.setIndicatorTrackGapSize(0);
        arc.setTrackColor(dark() ? color(R.color.edge) : 0xffe7eefb);
        arc.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        arc.setMax(1000);
        arc.setProgressCompat(energy.progress(Nutrients.Metric.ENERGY.target(goal)), false);
        ring.addView(arc,new FrameLayout.LayoutParams(size,size,android.view.Gravity.CENTER));
        LinearLayout center = column();
        TextView amount = caption(center, energy.known()==0 ? energy.missing()>0 ? "待补" : "未记录" :
                (energy.approximate() ? "约 " : "") + decimal(energy.sum()),21,color(R.color.ink));
        amount.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        amount.setMaxLines(1);
        amount.setFontFeatureSettings("tnum");
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(amount,9,22,1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        amount.setGravity(android.view.Gravity.CENTER);
        TextView unit = caption(center,"已记千卡",12,color(R.color.muted));
        unit.setGravity(android.view.Gravity.CENTER);
        ring.addView(center,new FrameLayout.LayoutParams(size-dp(20),-2,android.view.Gravity.CENTER));
        LinearLayout.LayoutParams ringParams = new LinearLayout.LayoutParams(size,size);
        ringParams.gravity = android.view.Gravity.CENTER;
        main.addView(ring,ringParams);
        LinearLayout meta = column();
        meta.setPadding(stack ? 0 : dp(18),0,0,0);
        main.addView(meta,stack ? new LinearLayout.LayoutParams(-1,-2) : new LinearLayout.LayoutParams(0,-2,1));
        if (goal == null || goal.kcal == null) caption(meta, "未设能量目标", 16,color(R.color.ink));
        else {
            if (energy.complete()) {
                BigDecimal delta = goal.kcal.subtract(energy.sum());
                caption(meta, delta.signum()<0 ? "超出目标" :
                        (day.equals(java.time.LocalDate.now().toString()) ? "今日剩余" : "当日剩余"),13,color(R.color.muted));
                String text = (energy.approximate() ? "约 " : "")+decimal(delta.abs())+" 千卡";
                var remaining = caption(meta,text,text.length() > 9 ? 23 : 33,
                        color(delta.signum()<0 ? R.color.pink_text : R.color.ink));
                remaining.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                remaining.setIncludeFontPadding(false);
                remaining.setPadding(0,0,0,0);
                android.text.SpannableString styled = new android.text.SpannableString(text);
                styled.setSpan(new android.text.style.RelativeSizeSpan(.48f),text.length()-2,text.length(),0);
                remaining.setText(styled);
            }
            caption(meta,"目标 "+new java.text.DecimalFormat("#,##0.#",
                    java.text.DecimalFormatSymbols.getInstance(Locale.CHINA)).format(goal.kcal)+" 千卡",13,color(R.color.muted))
                    .setContentDescription("目标 " + decimal(goal.kcal) + " 千卡，" + goal.day + " 起生效");
        }
        if (energy.missing()>0) caption(meta,(energy.known()>0 ? "部分统计 · " : "") + energy.missing()+" 项待补",
                14,color(R.color.pink_text));

        divider(box,10);
        for (var metric : Nutrients.Metric.values()) {
            if (metric==Nutrients.Metric.ENERGY) continue;
            var total = totals.get(metric);
            var row = line(box);
            row.setPadding(0,dp(4),0,dp(4));
            var name = caption(row,metric.title,13,color(R.color.ink));
            name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            String label = total.label(metric,goal).substring(metric.title.length()).trim().replace(" g / ", " / ");
            var value = caption(row,label,13,color(R.color.muted));
            value.setGravity(android.view.Gravity.END);
            flex(value);
            BigDecimal target = metric.target(goal);
            if (target!=null && total.known()>0) {
                var track = new com.google.android.material.progressindicator.LinearProgressIndicator(requireContext());
                track.setTrackThickness(dp(6));
                track.setIndicatorTrackGapSize(0);
                track.setTrackStopIndicatorSize(0);
                track.setTrackCornerRadius(dp(3));
                track.setTrackColor(dark() ? color(R.color.edge) : 0xffedf1f8);
                track.setIndicatorColor(metric == Nutrients.Metric.PROTEIN ? 0xff5886eb :
                        metric == Nutrients.Metric.CARBS ? 0xffdd86b1 : 0xffe9b457);
                track.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                track.setMax(1000);
                track.setProgressCompat(total.progress(target),false);
                box.addView(track,-1,dp(6));
            }
        }
        if (!comparison.isEmpty()) caption(box, comparison,13,color(R.color.muted)).setPadding(0,dp(10),0,0);
        meta.setOnClickListener(v -> goals(state,day));
        meta.setFocusable(true);
    }

    private static String decimal(BigDecimal value) {
        return value.setScale(1,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    void dailyActions(State state, String day) {
        pair("设置目标", () -> goals(state, day), "本周饮食", () -> week(state, day));
        pair("再吃一次", () -> recent(state, day), "常用餐与食谱", () -> recipes(state, day, null));
    }

    private void goals(State seen, String day) {
        Goal before = Nutrients.goal(seen, day, false);
        Sheet form = new Sheet();
        EditText kcal = form.amount("能量 · 千卡", before == null ? null : before.kcal);
        EditText protein = form.amount("蛋白质 · g", before == null ? null : before.protein);
        EditText carbs = form.amount("碳水 · g", before == null ? null : before.carbs);
        EditText fat = form.amount("脂肪 · g", before == null ? null : before.fat);
        var effective = action(day, null);
        effective.setContentDescription("选择营养目标生效日");
        effective.setOnClickListener(v -> date(effective.getText().toString(), effective::setText));
        form.fields.addView(effective,-1,-2);
        form.open("营养目标与生效日 · 留空表示不设", "保存目标", () -> {
            Goal goal = new Goal();
            goal.day = effective.getText().toString();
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
