package com.shilei.gym.ui;

import android.text.Editable;
import android.text.TextWatcher;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.Food;
import com.shilei.gym.data.Models.Portion;
import com.shilei.gym.data.State;
import com.shilei.gym.nutrition.Nutrition;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

abstract class HealthFoodEditor extends HealthPage {
    private static final List<String> ENERGY = Arrays.asList("kcal", "kJ");

    HealthFoodEditor() { super(R.string.diary); }

    void search(State seen, Consumer<Food> select) {
        Form form = new Form();
        EditText query = form.input("食物名称、烹调状态或 FDC 编号", "", false);
        LinearLayout results = column();
        form.fields.addView(results);
        AlertDialog dialog = form.open(select == null ? "自建食物" : "选择食物", "新建食物", null);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            dialog.dismiss();
            Food f = new Food();
            f.name = query.getText().toString().trim();
            label(f, false, "新建食物", "保存到食物库", food ->
                    gym.write(seen, s -> Nutrition.saveFood(s, food), updated -> {
                        if (binding != null && select != null) select.accept(food);
                    }));
        });
        Runnable filter = () -> {
            results.removeAllViews();
            List<Food> found = Nutrition.search(seen, query.getText().toString());
            int count = 0;
            for (Food f : found) {
                if (select == null && f.fdcId != null) continue;
                if (++count > 50) break;
                String title = f.name + (f.state.isEmpty() ? "" : " · " + f.state) + "\n" + detail(f);
                results.addView(action(title, () -> {
                    dialog.dismiss();
                    if (select != null) select.accept(f);
                    else choose(f.name, Arrays.asList("修改食物", "删除食物"), i -> {
                        if (i == 0) label(f, false, "修改食物", "保存",
                                updated -> gym.write(seen, s -> Nutrition.saveFood(s, updated)));
                        else confirm("删除食物？", "将解除这个食物的条码绑定，已记录餐次和食谱会保留原营养值。", "删除",
                                () -> gym.write(seen, s -> Nutrition.deleteFood(s, f.id, f.revision)));
                    });
                }), -1, -2);
            }
            if (count == 0 || count > 50) {
                TextView help = new TextView(requireContext());
                help.setText(count == 0 ? "没有匹配的食物，可新建。" : "已显示前 50 项，请细化搜索。");
                results.addView(help);
            }
        };
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable e) { filter.run(); }
        });
        filter.run();
    }

    private static String detail(Food f) {
        if (f.energy == null) return "热量待补";
        return f.energy.toPlainString() + " " + f.energyUnit + " / " + f.basis.toPlainString() + " " + f.unit;
    }

    void amount(Food food, Portion previous, Consumer<Portion> commit) {
        Form form = new Form();
        EditText actual = form.amount("食用量（未知可留空）", previous == null ? null : previous.amount);
        Spinner unit = form.list("食用单位", Nutrition.UNITS, previous == null ? food.unit : previous.unit);
        MaterialCheckBox estimated = new MaterialCheckBox(requireContext());
        estimated.setText("份量或热量为估算");
        estimated.setChecked(previous != null && previous.estimated);
        form.fields.addView(estimated);
        TextView source = new TextView(requireContext());
        source.setText(food.fdcId == null ? food.source :
                getString(com.shilei.gym.R.string.food_reference, food.source, food.fdcId));
        form.fields.addView(source);
        form.open(food.name + "\n" + detail(food), "放入草稿", () -> {
            Portion next = Nutrition.portion(food, number(actual), unit.getSelectedItem().toString(), estimated.isChecked());
            commit.accept(next);
        });
    }

    void label(Food original, boolean whole, String title, String positive, Consumer<Food> commit) {
        Form form = new Form();
        EditText name = form.input("食物名称", original.name, false);
        EditText state = form.input("烹调状态或品牌（可选）", original.state, false);
        EditText energy = form.amount(whole ? "整份热量" : "基准热量（未知可留空）", original.energy);
        Spinner energyUnit = form.list("能量单位", ENERGY, original.energyUnit);
        EditText basis = whole ? null : form.amount("基准量",
                original.basis == null ? BigDecimal.valueOf(100) : original.basis);
        Spinner unit = whole ? null : form.list("基准单位", Nutrition.UNITS, original.unit);
        EditText serving = whole ? null : form.amount("每份克数（可选）", original.gramsPerServing);
        EditText density = whole ? null : form.amount("每毫升克数（可选）", original.gramsPerMl);
        EditText protein = form.amount("蛋白质 g（未知留空）", original.protein);
        EditText carbs = form.amount("碳水 g（未知留空）", original.carbs);
        EditText fat = form.amount("脂肪 g（未知留空）", original.fat);
        form.open(title, positive, () -> {
            Food f = Nutrition.copy(original);
            if (f.fdcId != null) {
                f.fdcId = null;
                f.id = new Food().id;
                f.revision = 1;
            }
            f.source = "manual";
            f.name = name.getText().toString().trim();
            f.state = state.getText().toString().trim();
            f.energy = number(energy);
            f.protein = number(protein);
            f.carbs = number(carbs);
            f.fat = number(fat);
            f.recipeId = null;
            f.recipeRevision = null;
            if (whole && f.energy == null) throw new IllegalArgumentException("请填写整份热量");
            f.energyUnit = energyUnit.getSelectedItem().toString();
            f.unit = whole ? "份" : unit.getSelectedItem().toString();
            f.basis = whole ? BigDecimal.ONE : number(basis);
            f.gramsPerServing = whole ? null : number(serving);
            f.gramsPerMl = whole ? null : number(density);
            Nutrition.portion(f, null, f.unit, false);
            commit.accept(f);
        });
    }
}
