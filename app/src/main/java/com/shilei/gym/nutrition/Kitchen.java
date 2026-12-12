package com.shilei.gym.nutrition;

import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import java.math.*;
import java.util.*;

/** Versioned recipes and barcode bindings. None of these commands confirm a meal. */
public final class Kitchen {
    private Kitchen() {}

    public static Meal repeat(State state, Meal original, String day, String type,
                              BigDecimal multiplier, boolean refresh) {
        positive(multiplier);
        Meal draft = Nutrition.draft(day, type);
        draft.whole = original.whole && multiplier.compareTo(BigDecimal.ONE) == 0;
        List<Food> library = refresh ? Nutrition.foods(state) : Collections.emptyList();
        for (Portion old : original.portions) {
            Food food = old.food;
            if (refresh && food.recipeId != null) {
                for (Recipe recipe : state.recipes) if (recipe.id.equals(food.recipeId)) {
                    food = food(recipe);
                    break;
                }
            } else if (refresh) {
                for (Food f : library) if (f.id.equals(food.id)) { food = f; break; }
            }
            BigDecimal amount = old.amount == null ? null : old.amount.multiply(multiplier).stripTrailingZeros();
            Portion next = Nutrition.portion(food, amount, old.unit, old.estimated);
            next.method = old.method;
            draft.portions.add(next);
        }
        return draft;
    }

    public static Recipe recipe(Meal meal, String name, BigDecimal servings, BigDecimal finishedGrams) {
        Recipe next = new Recipe();
        next.name = name;
        next.servings = servings;
        next.finishedGrams = finishedGrams;
        next.ingredients = Nutrition.copy(meal).portions;
        validate(next);
        return next;
    }

    public static void save(State state, Recipe recipe) {
        food(recipe); // Make sure the yield can be stored before accepting edits.
        Recipe snapshot = new Recipe();
        snapshot.id = recipe.id;
        snapshot.name = recipe.name;
        snapshot.servings = recipe.servings;
        snapshot.finishedGrams = recipe.finishedGrams;
        for (Portion part : recipe.ingredients) {
            Portion p = Nutrition.portion(part.food, part.amount, part.unit, part.estimated);
            p.method = part.method;
            snapshot.ingredients.add(p);
        }
        for (int i = 0; i < state.recipes.size(); i++) {
            Recipe old = state.recipes.get(i);
            if (!old.id.equals(recipe.id)) continue;
            if (old.revision != recipe.revision) throw new IllegalStateException("食谱已更新");
            snapshot.revision = old.revision + 1;
            state.recipes.set(i, snapshot);
            return;
        }
        if (recipe.revision != 1) throw new IllegalStateException("食谱已删除");
        state.recipes.add(snapshot);
    }

    public static void remove(State state, Recipe recipe) {
        Recipe current = State.require(state.recipes, recipe.id);
        if (current.revision != recipe.revision) throw new IllegalStateException("食谱已更新");
        state.recipes.remove(current);
    }

    private static void positive(BigDecimal value) {
        if (value == null) throw new IllegalArgumentException("请填写大于零的份数或成品总重");
        Nutrition.checkNumber(value, false);
    }

    private static void validate(Recipe recipe) {
        if (recipe.name == null || recipe.name.trim().isEmpty() || recipe.name.length() > 100
                || recipe.ingredients.isEmpty() || recipe.ingredients.size() > 200)
            throw new IllegalArgumentException("请填写食谱名称和 1 到 200 项食材");
        if ((recipe.servings == null) == (recipe.finishedGrams == null))
            throw new IllegalArgumentException("请选择按份或按成品总重分摊");
        positive(recipe.servings == null ? recipe.finishedGrams : recipe.servings);
        Set<String> seen = new HashSet<>();
        for (Portion p : recipe.ingredients) {
            Nutrition.checkPortion(p);
            if (!seen.add(p.id) || p.food.recipeId != null) throw new IllegalArgumentException("食材重复或引用了其他食谱");
            positive(p.amount);
        }
    }

    public static Food food(Recipe recipe) {
        validate(recipe);
        Food f = new Food();
        f.recipeId = recipe.id;
        f.recipeRevision = recipe.revision;
        f.name = recipe.name;
        f.source = "食谱第 " + recipe.revision + " 版";
        f.unit = recipe.servings == null ? "g" : "份";
        f.basis = recipe.servings == null ? recipe.finishedGrams : recipe.servings;
        f.energy = batch(recipe, Nutrients.Metric.ENERGY);
        f.carbs = batch(recipe, Nutrients.Metric.CARBS);
        f.protein = batch(recipe, Nutrients.Metric.PROTEIN);
        f.fat = batch(recipe, Nutrients.Metric.FAT);
        Nutrition.portion(f, BigDecimal.ONE, f.unit, false);
        return f;
    }

    // Store the batch totals (not a rounded per-serving value) at the supported snapshot precision.
    private static BigDecimal batch(Recipe recipe, Nutrients.Metric metric) {
        Nutrients.Value total = Nutrients.total(recipe.ingredients, metric);
        return total.complete() ? total.sum().setScale(6, RoundingMode.HALF_UP).stripTrailingZeros() : null;
    }

    public static Portion serving(Recipe recipe, BigDecimal amount) {
        positive(amount);
        Food f = food(recipe);
        return Nutrition.portion(f, amount, f.unit, recipe.ingredients.stream().anyMatch(p -> p.estimated));
    }

    /** GS1 GTIN-8, UPC-A, EAN-13 and GTIN-14. UPC-A and its zero-padded EAN-13 alias resolve together. */
    public static String code(String raw) {
        if (raw == null || !raw.matches("[0-9]{8}|[0-9]{12,14}"))
            throw new IllegalArgumentException("请填写 8、12、13 或 14 位数字商品码");
        int sum = 0;
        for (int i = raw.length() - 1, n = 0; i >= 0; i--, n++)
            sum += (raw.charAt(i) - '0') * (n % 2 == 0 ? 1 : 3);
        if (sum % 10 != 0) throw new IllegalArgumentException("条码校验位不正确");
        return raw.length() == 12 ? "0" + raw : raw;
    }

    public static Food lookup(State state, String raw) {
        String value = code(raw);
        for (Barcode barcode : state.barcodes)
            if (barcode.code.equals(value)) return State.require(Nutrition.foods(state), barcode.foodId);
        return null;
    }

    public static void bind(State state, String raw, String foodId) {
        String key = code(raw);
        State.require(Nutrition.foods(state), foodId);
        if (lookup(state, key) != null) throw new IllegalArgumentException("商品码已绑定，请先解除原绑定");
        Barcode barcode = new Barcode();
        barcode.code = key;
        barcode.foodId = foodId;
        state.barcodes.add(barcode);
    }

    static void validateBackup(State state) {
        Set<String> ids = new HashSet<>(), codes = new HashSet<>();
        for (Food f : Nutrition.foods(state)) ids.add(f.id);
        for (Barcode b : state.barcodes) {
            if (!code(b.code).equals(b.code) || !codes.add(b.code) || !ids.contains(b.foodId))
                throw new IllegalArgumentException("条码重复或指向不存在的食物");
        }
        for (Recipe r : state.recipes) food(r);
    }
}
