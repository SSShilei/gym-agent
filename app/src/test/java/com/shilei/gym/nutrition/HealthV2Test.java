package com.shilei.gym.nutrition;

import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.body.Body;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import java.io.*;
import java.math.BigDecimal;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.shilei.gym.nutrition.Nutrients.Metric.*;

public class HealthV2Test {
    private final State state = new State();
    private final String day = "2026-12-10";
    private final Meal meal = Nutrition.draft(day, "午餐");

    private static BigDecimal n(String value) { return new BigDecimal(value); }
    private static void same(String value, BigDecimal actual) { assertEquals(0, n(value).compareTo(actual)); }

    private Food food() {
        Food f = new Food();
        f.name = "合成食材";
        f.basis = n("100");
        f.energyUnit = "kJ";
        f.energy = n("418.4");
        f.fat = BigDecimal.ZERO;
        f.carbs = n("15");
        f.gramsPerServing = n("200");
        return f;
    }

    @Test public void dailyGaugesRespectEffectiveGoalsUnknownsAndOverages() {
        meal.portions.add(Nutrition.portion(food(), n("100"), "g", false));
        Nutrition.confirm(state,meal,null,0);
        Goal a = new Goal();
        a.day = "2026-12-09";
        a.kcal = n("80");
        Nutrients.saveGoal(state,a);
        Goal b = new Goal();
        b.day = "2026-12-11";
        b.kcal = n("200");
        Nutrients.saveGoal(state,b);
        var values = Nutrients.day(state,day).values();
        var kcal = values.get(ENERGY);
        assertEquals(1000,kcal.progress(Nutrients.goal(state,day,false).kcal));
        assertEquals(500,kcal.progress(b.kcal));
        assertEquals(0,kcal.progress(null));
        assertTrue(kcal.label(ENERGY,a).contains("100 千卡 / 80 千卡"));
        assertFalse(values.get(PROTEIN).complete());
        assertTrue(values.get(PROTEIN).label(PROTEIN,a).contains("待补"));
        assertTrue(values.get(FAT).complete());
        assertTrue(Nutrients.day(state,b.day).values().get(ENERGY).label(ENERGY,b).contains("未记录"));
    }

    @Test public void missingProteinDoesNotDiscardKnownEnergyOrZeroFat() {
        meal.portions.add(Nutrition.portion(food(), n("0.5"), "份", true));
        Nutrition.confirm(state, meal, null, 0);
        var week = Nutrients.week(state, day);
        same("100", week.means().get(ENERGY).amount());
        assertEquals(1, week.means().get(CARBS).count());
        assertTrue(week.means().get(CARBS).approximate());
        same("15", week.means().get(CARBS).amount());
        assertEquals(0, week.means().get(PROTEIN).count());
        assertNull(week.means().get(PROTEIN).amount());
        same("0", week.means().get(FAT).amount());
        Meal moved = Nutrition.copy(meal);
        moved.day = "2026-12-17";
        Nutrition.update(state, moved);
        assertNull(Nutrients.week(state, day).means().get(FAT).amount());
        same("100", Nutrients.week(state, moved.day).means().get(ENERGY).amount());
    }

    @Test public void libraryValuesAndSnapshotsSurviveChangesAndRepeatRequiresConfirmation() {
        Food f = food();
        Nutrition.saveFood(state, f);
        meal.portions.add(Nutrition.portion(f, n("100"), "g", false));
        Nutrition.confirm(state, meal, null, 0);
        f.protein = n("10");
        Nutrition.saveFood(state, f);
        Meal copy = Kitchen.repeat(state, meal, day, "早餐", n("2"), false);
        assertNotEquals(meal.id, copy.id);
        assertNotEquals(meal.portions.get(0).id, copy.portions.get(0).id);
        assertEquals(1, state.meals.size());
        assertEquals(1, Nutrients.total(copy.portions, PROTEIN).missing());
        Meal updated = Kitchen.repeat(state, meal, day, "早餐", n("2"), true);
        same("20", Nutrients.total(updated.portions, PROTEIN).sum());
        Nutrition.confirm(state, updated, null, 0);
        Nutrition.confirm(state, updated, null, 0);
        assertEquals(2, state.meals.size());
        Food rice = Nutrition.search(state, "白米饭").get(0);
        same("2.69", rice.protein);
        same("28.17", rice.carbs);
        same("0.28", rice.fat);
    }

    @Test public void recipeYieldSnapshotAndCycleChecks() {
        meal.portions.add(Nutrition.portion(food(), n("100"), "g", true));
        meal.portions.add(Nutrition.portion(Nutrition.search(state,"白米饭").get(0), n("100"), "g", false));
        Recipe recipe = Kitchen.recipe(meal,"合成食谱", n("4"), null);
        Kitchen.save(state, recipe);
        Portion serving = Kitchen.serving(recipe, n("1"));
        same("57.5", Nutrition.kcal(serving));
        assertNull(serving.food.protein);
        assertTrue(serving.estimated);
        recipe.servings = null;
        recipe.finishedGrams = n("100");
        Kitchen.save(state, recipe);
        assertEquals(2, state.recipes.get(0).revision);
        assertEquals(1, (long) serving.food.recipeRevision);
        same("115", Nutrition.kcal(Kitchen.serving(state.recipes.get(0), n("50"))));
        assertThrows(IllegalArgumentException.class, () -> Kitchen.recipe(meal,"合成", n("0"), null));
        meal.portions.add(serving);
        assertThrows(IllegalArgumentException.class, () -> Kitchen.recipe(meal,"合成", n("1"), null));
    }

    @Test public void barcodeChecksumLookupDeletionAndBackup() throws Exception {
        Food f = food();
        Nutrition.saveFood(state, f);
        assertNull(Kitchen.lookup(state, "4000000000006"));
        assertThrows(IllegalArgumentException.class, () -> Kitchen.lookup(state, "4000000000005"));
        Kitchen.bind(state, "036000291452", f.id);
        assertEquals(f.id, Kitchen.lookup(state,"0036000291452").id);
        assertThrows(IllegalArgumentException.class, () -> Kitchen.bind(state, "036000291452",f.id));
        meal.portions.add(Nutrition.portion(f, n("120"), "g", false));
        Kitchen.save(state, Kitchen.recipe(meal, "合成", n("2"), null));
        Nutrition.confirm(state, meal, null, 0);
        State copy = BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(state)));
        same("15", Kitchen.lookup(copy,"036000291452").carbs);
        same("60", Nutrition.kcal(Kitchen.serving(copy.recipes.get(0), BigDecimal.ONE)));
        Nutrition.deleteFood(copy, f.id, 1);
        assertNull(Kitchen.lookup(copy, "036000291452"));
        assertEquals(1, copy.meals.size());
        Nutrition.validateBackup(copy);
    }

    @Test public void effectiveDatesGoalsAreIndependentAndRoundTrip() throws Exception {
        Goal nutrition = new Goal();
        nutrition.day = day;
        nutrition.protein = n("85");
        Nutrients.saveGoal(state, nutrition);
        nutrition.day = "2026-12-12";
        nutrition.protein = n("90");
        Nutrients.saveGoal(state, nutrition);
        Goal weight = new Goal();
        weight.day = day;
        weight.weightGrams = 65000;
        Nutrients.saveGoal(state, weight);
        State copy = BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(state)));
        assertNull(Nutrients.goal(copy, "2026-12-09", false));
        same("85", Nutrients.goal(copy, "2026-12-11", false).protein);
        same("90", Nutrients.goal(copy, "2026-12-12", false).protein);
        assertEquals(65000, (int) Nutrients.goal(copy, "2026-12-12", true).weightGrams);
    }

    @Test public void rollingAverageUsesLastOfEachOfSevenCalendarDaysOnly() {
        assertNull(Body.average(state, day).kg());
        Body.save(state, Body.create("体重","2026-12-03", n("78"), 100));
        Body.save(state, Body.create("体重","2026-12-04", n("67"), 101));
        Body.save(state, Body.create("体重",day, n("69"), 102));
        Body.save(state, Body.create("体重",day, n("70"), 103));
        Body.save(state, Body.create("体重","2026-12-11", n("72"), 104));
        assertEquals(2, Body.average(state,day).days());
        same("68.5", Body.average(state,day).kg());
        assertEquals(70000, Body.on(state,"体重",day).value);
        assertNull(Body.on(state,"腰围",day));
    }
}
