package com.shilei.gym.nutrition;

import com.shilei.gym.data.Models.Food;
import com.shilei.gym.data.Models.Item;
import com.shilei.gym.data.Models.Local;
import com.shilei.gym.data.Models.Meal;
import com.shilei.gym.data.Models.Portion;
import com.shilei.gym.data.State;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Pure commands on a single repository transaction's detached state. */
public final class Nutrition {
    public static final List<String> TYPES = Collections.unmodifiableList(
            Arrays.asList("早餐", "午餐", "晚餐", "加餐"));
    public static final List<String> UNITS = Collections.unmodifiableList(Arrays.asList("g", "ml", "份"));
    public static final String RECEIPT = "mealReceipt";
    private static final BigDecimal KJ_PER_KCAL = new BigDecimal("4.184");
    private static final BigDecimal MAX_VALUE = BigDecimal.valueOf(1_000_000);
    private static final int MAX_PORTIONS = 200;
    private Nutrition() {}

    /** Independent copies prevent an edited search result from mutating the live food library. */
    public static List<Food> foods(State state) {
        List<Food> list = new ArrayList<>();
        for (Food f : state.foods) list.add(copy(f));
        // USDA FoodData Central SR Legacy 2018-04 CSV. Per 100 g, IDs 1008, 1003, 1005, 1004.
        list.add(reference("168878", "白米饭", "长粒白米，煮熟", 130, "2.69", "28.17", "0.28"));
        list.add(reference("173905", "燕麦粥", "水煮", 71, "2.54", "12", "1.52"));
        list.add(reference("174924", "白面包", "普通市售", 266, "8.85", "49.42", "3.33"));
        list.add(reference("168483", "红薯", "烤熟，可食部分", 90, "2.01", "20.71", "0.15"));
        list.add(reference("173424", "水煮鸡蛋", "熟全蛋，去壳", 155, "12.58", "1.12", "10.61"));
        list.add(reference("171477", "鸡胸肉", "烤熟，仅肉", 165, "31.02", "0", "3.57"));
        list.add(reference("172475", "硬豆腐", "生，硫酸钙凝固", 144, "17.27", "2.78", "8.72"));
        list.add(reference("171265", "全脂牛奶", "乳脂约 3.25%，按重量", 61, "3.15", "4.8", "3.25"));
        list.add(reference("171688", "苹果", "生，带皮", 52, "0.26", "13.81", "0.17"));
        list.add(reference("173944", "香蕉", "生，去皮", 89, "1.09", "22.84", "0.33"));
        list.add(reference("170379", "西兰花", "生重", 34, "2.82", "6.64", "0.37"));
        list.add(reference("171413", "橄榄油", "实际摄入重量", 884, "0", "0", "100"));
        return list;
    }

    private static Food reference(String fdcId, String name, String state, int kcal,
                                  String protein, String carbs, String fat) {
        Food f = new Food();
        f.id = "fdc-" + fdcId;
        f.fdcId = fdcId;
        f.name = name;
        f.state = state;
        f.basis = BigDecimal.valueOf(100);
        f.energy = BigDecimal.valueOf(kcal);
        f.protein = new BigDecimal(protein);
        f.carbs = new BigDecimal(carbs);
        f.fat = new BigDecimal(fat);
        f.source = "USDA FDC SR Legacy 2018";
        return f;
    }

    public static List<Food> search(State state, String query) {
        String term = query.trim().toLowerCase(Locale.ROOT);
        List<Food> found = foods(state);
        found.removeIf(f -> !(f.name + " " + f.state + " " + (f.fdcId == null ? "" : f.fdcId))
                .toLowerCase(Locale.ROOT).contains(term));
        return found;
    }

    public static void saveFood(State state, Food value) {
        checkFood(value, true);
        Food result = copy(value);
        for (int i = 0; i < state.foods.size(); i++) {
            Food old = state.foods.get(i);
            if (old.id.equals(value.id)) {
                checkRevision(old.revision, value.revision);
                result.revision++;
                state.foods.set(i, result);
                return;
            }
        }
        checkRevision(1, value.revision);
        state.foods.add(result);
    }

    public static void deleteFood(State state, String id, long revision) {
        Food old = State.require(state.foods, id);
        checkRevision(old.revision, revision);
        state.foods.remove(old);
        state.barcodes.removeIf(b -> id.equals(b.foodId));
    }

    public static Portion portion(Food food, BigDecimal amount, String unit, boolean estimated) {
        checkFood(food, false);
        Portion result = new Portion();
        result.food = copy(food);
        result.amount = amount;
        result.unit = unit;
        result.estimated = estimated;
        checkPortion(result);
        return result;
    }

    /** Null denotes missing evidence. Keep full precision until the final display. */
    public static BigDecimal kcal(Portion portion) {
        return value(portion, Nutrients.Metric.ENERGY);
    }

    static BigDecimal value(Portion portion, Nutrients.Metric metric) {
        checkPortion(portion);
        Food f = portion.food;
        BigDecimal basisValue = switch (metric) {
            case ENERGY -> f.energy;
            case PROTEIN -> f.protein;
            case CARBS -> f.carbs;
            case FAT -> f.fat;
        };
        if (portion.amount == null || basisValue == null || f.basis == null) return null;
        BigDecimal numerator = basisValue.multiply(portion.amount);
        BigDecimal denominator = f.basis;
        if (!f.unit.equals(portion.unit)) {
            BigDecimal actual = gramsPer(f, portion.unit);
            BigDecimal reference = gramsPer(f, f.unit);
            if (actual == null || reference == null) return null;
            numerator = numerator.multiply(actual);
            denominator = denominator.multiply(reference);
        }
        if (metric == Nutrients.Metric.ENERGY && "kJ".equals(f.energyUnit)) denominator = denominator.multiply(KJ_PER_KCAL);
        return numerator.divide(denominator, MathContext.DECIMAL128).stripTrailingZeros();
    }

    private static BigDecimal gramsPer(Food food, String unit) {
        return switch (unit) {
            case "g" -> BigDecimal.ONE;
            case "ml" -> food.gramsPerMl;
            case "份" -> food.gramsPerServing;
            default -> throw new IllegalArgumentException("不支持该份量单位");
        };
    }

    public static Meal draft(String day, String type) {
        Meal draft = new Meal();
        draft.type = type;
        draft.day = day;
        draft.zone = ZoneId.systemDefault().getId();
        checkDate(draft);
        return draft;
    }

    /** The same draft ID always returns the first receipt, including after the meal is deleted. */
    public static String confirm(State state, Meal draft, String appendId, long appendRevision) {
        checkItem(draft);
        Local previous = state.local(RECEIPT, draft.id);
        if (previous != null) return previous.payload;
        checkRevision(1, draft.revision);
        checkMeal(draft, existingPortions(state, null));
        for (Meal existing : state.meals) {
            if (existing.id.equals(draft.id)) throw new IllegalArgumentException("餐次编号已存在");
        }
        Meal result;
        int position;
        if (appendId == null) {
            result = copy(draft);
            position = -1;
        } else {
            Meal old = State.require(state.meals, appendId);
            checkRevision(old.revision, appendRevision);
            if (draft.whole || old.whole || !old.day.equals(draft.day) || !old.type.equals(draft.type)) {
                throw new IllegalArgumentException("只能向同日同类的分项餐次追加食物");
            }
            position = state.meals.indexOf(old);
            result = copy(old);
            result.portions.addAll(copy(draft).portions);
            result.revision++;
            checkMeal(result, new HashSet<>());
        }
        Local receipt = new Local();
        receipt.kind = RECEIPT;
        receipt.id = draft.id;
        receipt.day = draft.day;
        receipt.payload = result.id;
        if (position < 0) state.meals.add(result);
        else state.meals.set(position, result);
        state.local.add(receipt);
        return result.id;
    }

    public static void update(State state, Meal value) {
        checkItem(value);
        Meal old = State.require(state.meals, value.id);
        checkRevision(old.revision, value.revision);
        checkMeal(value, existingPortions(state, old.id));
        Meal result = copy(value);
        result.revision++;
        state.meals.set(state.meals.indexOf(old), result);
    }

    public static void delete(State state, String id, long revision) {
        Meal old = State.require(state.meals, id);
        checkRevision(old.revision, revision);
        state.meals.remove(old);
    }

    private static Set<String> existingPortions(State state, String excludeMeal) {
        Set<String> ids = new HashSet<>();
        for (Meal meal : state.meals) {
            if (!meal.id.equals(excludeMeal)) for (Portion p : meal.portions) ids.add(p.id);
        }
        return ids;
    }

    public static List<Meal> meals(State state, String day) {
        List<Meal> result = new ArrayList<>();
        for (Meal meal : state.meals) if (meal.day.equals(day)) result.add(copy(meal));
        result.sort(Comparator.comparingInt(meal -> TYPES.indexOf(meal.type)));
        return result;
    }

    public static final class Total {
        public final BigDecimal kcal;
        public final int known, missing;
        public final boolean estimated;

        private Total(List<Meal> meals) {
            int counted = 0, pending = 0;
            boolean approximate = false;
            BigDecimal sum = BigDecimal.ZERO;
            for (Meal meal : meals) {
                for (Portion p : meal.portions) {
                    BigDecimal n = kcal(p);
                    if (n == null) {
                        pending++;
                    } else {
                        counted++;
                        sum = sum.add(n);
                        approximate |= p.estimated;
                    }
                }
            }
            kcal = sum;
            known = counted;
            missing = pending;
            estimated = approximate;
        }

        public String label() {
            if (known == 0) return missing == 0 ? "未记录" : "待补（" + missing + " 项）";
            String amount = kcal.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
            return (estimated ? "约 " : "") + amount + " 千卡" +
                    (missing == 0 ? "" : " · 部分统计，" + missing + " 项待补");
        }
    }

    public static Total total(Meal meal) {
        return new Total(Collections.singletonList(meal));
    }

    public static Total total(State state, String day, String typeOrNull) {
        List<Meal> selected = new ArrayList<>();
        for (Meal meal : state.meals) {
            if (meal.day.equals(day) && (typeOrNull == null || typeOrNull.equals(meal.type))) {
                selected.add(meal);
            }
        }
        return new Total(selected);
    }

    public static Food copy(Food f) {
        Food result = new Food();
        result.id = f.id;
        result.revision = f.revision;
        result.name = f.name;
        result.state = f.state;
        result.unit = f.unit;
        result.energyUnit = f.energyUnit;
        result.source = f.source;
        result.fdcId = f.fdcId;
        result.basis = f.basis;
        result.energy = f.energy;
        result.protein = f.protein;
        result.carbs = f.carbs;
        result.fat = f.fat;
        result.recipeId = f.recipeId;
        result.recipeRevision = f.recipeRevision;
        result.gramsPerServing = f.gramsPerServing;
        result.gramsPerMl = f.gramsPerMl;
        return result;
    }

    public static Meal copy(Meal m) {
        Meal result = new Meal();
        result.id = m.id;
        result.revision = m.revision;
        result.day = m.day;
        result.type = m.type;
        result.zone = m.zone;
        result.whole = m.whole;
        for (Portion p : m.portions) {
            Portion snapshot = portion(p.food, p.amount, p.unit, p.estimated);
            snapshot.id = p.id;
            snapshot.revision = p.revision;
            snapshot.method = p.method;
            result.portions.add(snapshot);
        }
        return result;
    }

    public static void validateBackup(State state) {
        Nutrients.validateBackup(state);
        Kitchen.validateBackup(state);
        if (state.foods == null || state.meals == null) throw new IllegalArgumentException("饮食数据不完整");
        Set<String> foodIds = new HashSet<>(), mealIds = new HashSet<>(), portions = new HashSet<>();
        for (Food f : state.foods) {
            checkFood(f, true);
            if (!foodIds.add(f.id)) throw new IllegalArgumentException("自建食物编号重复");
        }
        for (Meal meal : state.meals) {
            checkMeal(meal, portions);
            if (!mealIds.add(meal.id)) throw new IllegalArgumentException("餐次编号重复");
        }
    }

    private static void checkRevision(long current, long expected) {
        if (current != expected) throw new IllegalStateException("记录已变更，请重新核对");
    }

    private static void checkItem(Item item) {
        if (item == null || !text(item.id, 128) || item.revision < 1 || item.revision == Long.MAX_VALUE) {
            throw new IllegalArgumentException("记录编号或版本无效");
        }
    }

    private static void checkDate(Meal meal) {
        if (!TYPES.contains(meal.type) || !text(meal.day, 10) || meal.day.length() != 10 ||
                !text(meal.zone, 96)) throw new IllegalArgumentException("请检查餐次日期和类型");
        try {
            if (LocalDate.parse(meal.day).getYear() < 1) throw new DateTimeException("year");
            ZoneId.of(meal.zone);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("请检查进食日期和时区");
        }
    }

    private static void checkMeal(Meal meal, Set<String> portions) {
        checkItem(meal);
        checkDate(meal);
        if (meal.portions == null || meal.portions.isEmpty() || meal.portions.size() > MAX_PORTIONS) {
            throw new IllegalArgumentException("每餐须有 1 到 " + MAX_PORTIONS + " 个条目");
        }
        for (Portion p : meal.portions) {
            checkPortion(p);
            if (!portions.add(p.id)) throw new IllegalArgumentException("餐食条目重复");
            if (meal.whole && (meal.portions.size() != 1 || !"份".equals(p.unit) ||
                    !"份".equals(p.food.unit) || p.food.energy == null || p.food.basis == null ||
                    BigDecimal.ONE.compareTo(p.food.basis) != 0 || p.amount == null ||
                    BigDecimal.ONE.compareTo(p.amount) != 0)) {
                throw new IllegalArgumentException("整份录入仅可保存一份标签热量");
            }
        }
    }

    static void checkPortion(Portion p) {
        checkItem(p);
        checkFood(p.food, false);
        if (!UNITS.contains(p.unit) || !("manual".equals(p.method) || "photo".equals(p.method)
                || "label".equals(p.method))) throw new IllegalArgumentException("份量单位或记录方式无效");
        checkNumber(p.amount, true);
    }

    private static void checkFood(Food f, boolean custom) {
        checkItem(f);
        if (!text(f.name, 100) || f.state == null || f.state.length() > 100 ||
                !text(f.source, 120) || !UNITS.contains(f.unit) ||
                !("kcal".equals(f.energyUnit) || "kJ".equals(f.energyUnit))) {
            throw new IllegalArgumentException("请检查食物名称、状态和单位");
        }
        if (custom && (f.id.startsWith("fdc-") || f.fdcId != null)) {
            throw new IllegalArgumentException("内置食物不可覆盖，请新建食物");
        }
        if (f.fdcId != null && (!f.fdcId.matches("[0-9]{1,12}") || !f.id.equals("fdc-" + f.fdcId))) {
            throw new IllegalArgumentException("食物来源编号无效");
        }
        if ((f.recipeId == null) != (f.recipeRevision == null) || f.recipeId != null &&
                (custom || f.fdcId != null || !f.recipeId.matches("[A-Za-z0-9_-]{1,100}")
                || f.recipeRevision < 1 || f.recipeRevision == Long.MAX_VALUE))
            throw new IllegalArgumentException("食谱来源无效");
        checkNumber(f.energy, true);
        checkNumber(f.protein, true);
        checkNumber(f.carbs, true);
        checkNumber(f.fat, true);
        checkNumber(f.basis, false);
        checkNumber(f.gramsPerServing, false);
        checkNumber(f.gramsPerMl, false);
        if ((f.energy != null || f.protein != null || f.carbs != null || f.fat != null) && f.basis == null)
            throw new IllegalArgumentException("请填写营养值对应的基准量");
    }

    private static boolean text(String s, int max) {
        return s != null && s.length() <= max && !s.trim().isEmpty();
    }

    static void checkNumber(BigDecimal n, boolean zeroAllowed) {
        if (n != null && (n.scale() < -6 || n.scale() > 6 || n.precision() > 13 ||
                n.signum() < (zeroAllowed ? 0 : 1) || n.compareTo(MAX_VALUE) > 0)) {
            throw new IllegalArgumentException("请检查食物数值，基准量和换算系数须大于零，最多保留六位小数");
        }
    }
}
