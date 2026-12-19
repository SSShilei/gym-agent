package com.shilei.gym.nutrition;

import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import java.math.BigDecimal;
import org.junit.Test;
import static com.shilei.gym.nutrition.Nutrition.*;
import static org.junit.Assert.*;

public class NutritionTest {
    private final State state = new State();
    private final String day = "2026-05-01";
    private final Meal lunch = draft(day, "午餐");

    private Portion item(String name, String n) {
        return portion(search(state, name).get(0), new BigDecimal(n), "g", false);
    }

    @Test public void exampleLunchAndMove() {
        lunch.portions.add(item("白米饭", "150"));
        lunch.portions.add(item("鸡胸肉", "100"));
        lunch.portions.add(item("橄榄油", "5"));
        assertEquals(new BigDecimal("404.2"), total(lunch).kcal);
        confirm(state, lunch, null, 0);
        Meal moved = meals(state, day).get(0);
        moved.day = "2026-05-02";
        update(state, moved);
        assertEquals("未记录", total(state, day, null).label());
        assertEquals("404.2 千卡", total(state, moved.day, "午餐").label());
        validateBackup(state);
    }

    @Test public void halfServingsAndKjUseHistoricalSnapshots() {
        Food food = new Food();
        food.name = "合成食品";
        food.unit = "ml";
        food.basis = new BigDecimal("100");
        food.energyUnit = "kJ";
        food.energy = new BigDecimal("418.4");
        food.gramsPerServing = new BigDecimal("200");
        assertNull(kcal(portion(food, new BigDecimal("0.5"), "份", true)));
        food.gramsPerMl = new BigDecimal("2");
        saveFood(state, food);
        lunch.portions.add(portion(food, new BigDecimal("0.5"), "份", true));
        lunch.portions.add(portion(food, new BigDecimal("2.5"), "ml", false));
        confirm(state, lunch, null, 0);
        food.energy = BigDecimal.ZERO;
        saveFood(state, food);
        deleteFood(state, food.id, 2);
        assertEquals("约 52.5 千卡", total(state, day, null).label());
        validateBackup(state);
    }

    @Test public void dayAndMealTotalsAgreeOnEstimatesMissingPortionsAndDateFilters() {
        Portion rice = item("白米饭", "150");
        rice.estimated = true;
        lunch.portions.add(rice);
        lunch.portions.add(portion(rice.food, null, "g", false));
        Meal dinner = draft(day, "晚餐");
        dinner.portions.add(item("鸡胸肉", "100"));
        Meal tomorrow = draft("2026-05-02", "晚餐");
        tomorrow.portions.add(item("鸡胸肉", "200"));
        state.meals.addAll(java.util.List.of(lunch, dinner, tomorrow));
        assertEquals("约 195 千卡 · 部分统计，1 项待补", total(state, day, "午餐").label());
        assertEquals("165 千卡", total(state, day, "晚餐").label());
        var card = Nutrients.day(state, day).values().get(Nutrients.Metric.ENERGY);
        assertEquals(0, new BigDecimal("360").compareTo(card.sum()));
        assertEquals(2, card.known());
        assertTrue(card.approximate());
        assertEquals(1, card.missing());
        assertEquals(card.sum(), total(state, day, null).kcal);
    }

    @Test public void missingAndZeroAreDifferent() {
        Food food = new Food();
        food.name = "测试";
        lunch.portions.add(portion(food, null, "g", false));
        assertTrue(total(lunch).label().startsWith("待补"));
        food.basis = BigDecimal.ONE;
        food.energy = BigDecimal.ZERO;
        lunch.portions.add(portion(food, BigDecimal.ONE, "g", true));
        assertEquals("约 0 千卡 · 部分统计，1 项待补", total(lunch).label());
        food.basis = BigDecimal.ZERO;
        assertThrows(IllegalArgumentException.class, () -> saveFood(state, food));
    }

    @Test public void duplicateConfirmDoesNotReplayOrRecreate() {
        lunch.portions.add(item("苹果", "100"));
        String target = confirm(state, lunch, null, 0);
        Meal add = draft(day, "午餐");
        add.portions.add(item("香蕉", "100"));
        assertEquals(target, confirm(state, add, target, 1));
        assertEquals(target, confirm(state, add, target, 1));
        assertEquals(2, total(state, day, null).known);
        Meal next = draft(day, "午餐");
        next.portions.add(item("西兰花", "100"));
        assertThrows(IllegalStateException.class, () -> confirm(state, next, target, 1));
        assertEquals(2, state.local.size());
        confirm(state, next, null, 0);
        assertEquals(2, state.meals.size());
        delete(state, target, 2);
        assertEquals(target, confirm(state, lunch, null, 0));
        assertEquals(1, state.meals.size());
    }

    @Test public void wholeMealAndSplitAreExclusive() {
        lunch.whole = true;
        lunch.portions.add(item("苹果", "100"));
        assertThrows(IllegalArgumentException.class, () -> confirm(state, lunch, null, 0));
        assertTrue(state.local.isEmpty());
        lunch.whole = false;
        lunch.portions.add(lunch.portions.get(0));
        assertThrows(IllegalArgumentException.class, () -> confirm(state, lunch, null, 0));
        assertTrue(state.meals.isEmpty());
    }
}
