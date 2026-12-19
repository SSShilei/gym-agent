package com.shilei.gym.backup;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.shilei.gym.body.Body;
import com.shilei.gym.data.State;
import com.shilei.gym.data.GymRepository;
import com.shilei.gym.nutrition.Nutrition;
import com.shilei.gym.training.Training;
import static com.shilei.gym.data.Models.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** A backup is a closed set of user-owned categories. Never serialize State directly. */
public final class BackupCodec {
    static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAX_OBJECTS = 60000;
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private BackupCodec() {}

    private static final class Archive {
        int format = 3, exerciseLibrary = 1, foodLibrary = 1;
        List<Exercise> exercises;
        List<Profile> profiles;
        List<Plan> plans;
        List<Session> sessions;
        List<Measurement> measurements;
        List<Food> foods;
        List<Meal> meals;
        List<Preference> preferences;
        List<Template> templates;
        List<Schedule> schedules;
        List<RestDay> restDays;
        List<Venue> venues;
        List<Split> splits;
        List<Favorite> favorites;
        List<Goal> goals;
        List<Recipe> recipes;
        List<Barcode> barcodes;
        List<String> startedDays;
        Archive(State s) {
            templates = s.templates;
            schedules = s.schedules;
            restDays = s.restDays;
            venues = s.venues;
            splits = s.splits;
            favorites = s.favorites;
            goals = s.goals;
            recipes = s.recipes;
            barcodes = s.barcodes;
            TreeSet<String> days = new TreeSet<>(s.startedDays);
            for (Local m : s.local) if ("started".equals(m.kind)) days.add(m.day);
            for (Session w : s.sessions) days.add(w.day);
            startedDays = new ArrayList<>(days);
            exercises = s.exercises;
            profiles = s.profiles;
            plans = s.plans;
            sessions = s.sessions.stream().filter(w -> w.phase == Phase.COMPLETED).collect(Collectors.toList());
            measurements = s.measurements;
            meals = s.meals;
            foods = s.foods;
            preferences = s.preferences;
        }
        State restore() {
            State s = new State();
            s.templates = templates;
            s.schedules = schedules;
            s.restDays = restDays;
            s.venues = venues;
            s.splits = splits;
            s.favorites = favorites;
            s.goals = goals;
            s.recipes = recipes;
            s.barcodes = barcodes;
            s.startedDays = startedDays;
            s.exercises = exercises;
            s.profiles = profiles;
            s.plans = plans;
            s.sessions = sessions;
            s.measurements = measurements;
            s.meals = meals;
            s.foods = foods;
            s.preferences = preferences;
            return s;
        }
    }

    public static byte[] encode(State state) throws IOException {
        byte[] data = JSON.toJson(new Archive(state)).getBytes(StandardCharsets.UTF_8);
        if (data.length > MAX_BYTES) throw new IOException("备份超过 8 MiB");
        decode(new ByteArrayInputStream(data)); // never produce a file that this version rejects
        return data;
    }

    /** Immutable binding to the validated archive. Never re-open the provider URI on confirmation. */
    public static final class Seal {
        private final byte[] digest;
        private final LocalDate date;
        private final java.time.ZoneId zone;
        private final boolean legacy;
        private Seal(State s, java.time.Clock clock) {
            digest = digest(s);
            zone = clock.getZone();
            date = LocalDate.now(clock);
            legacy = s.legacyBackup;
        }
        private static byte[] digest(State s) {
            try {
                return java.security.MessageDigest.getInstance("SHA-256")
                        .digest(JSON.toJson(new Archive(s)).getBytes(StandardCharsets.UTF_8));
            } catch (java.security.NoSuchAlgorithmException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
        public void verify(State s, java.time.Clock now) {
            if (!zone.equals(now.getZone()) || !date.equals(LocalDate.now(now)))
                throw new IllegalStateException("日期或时区已变化，请重新核对备份");
            if (legacy != s.legacyBackup || !java.security.MessageDigest.isEqual(digest, digest(s)))
                throw new IllegalStateException("导入内容已变化，请重新核对备份");
        }
    }

    public static State decode(InputStream input) throws IOException {
        return decode(input, java.time.Clock.systemDefaultZone());
    }
    static State decode(InputStream input, java.time.Clock previewClock) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] block = new byte[8192];
        for (int n; (n = input.read(block)) != -1;) {
            if (bytes.size() + n > MAX_BYTES) throw new IOException("文件超过 8 MiB");
            bytes.write(block, 0, n);
        }
        try {
            String data = StandardCharsets.UTF_8.newDecoder()
                    .decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString();
            try (JsonReader reader = new JsonReader(new StringReader(data))) {
                reader.setStrictness(Strictness.STRICT);
                scan(reader, 0, new int[2]);
                require(reader.peek() == JsonToken.END_DOCUMENT);
            }
            JsonObject tree = JSON.fromJson(data, JsonObject.class);
            boolean legacy = new JsonPrimitive(1).equals(tree.get("format"));
            if (legacy) {
                for (String name : new String[]{"templates", "schedules", "restDays", "venues", "splits", "favorites", "goals", "recipes", "barcodes", "startedDays"}) {
                    require(!tree.has(name));
                    tree.add(name, new JsonArray());
                }
                TreeSet<String> days = new TreeSet<>();
                for (JsonElement w : tree.getAsJsonArray("sessions"))
                    days.add(w.getAsJsonObject().get("day").getAsString());
                tree.add("startedDays", JSON.toJsonTree(days));
                tree.addProperty("format", 2);
            }
            if (new JsonPrimitive(2).equals(tree.get("format"))) {
                rejectNewMarkings(tree);
                tree.addProperty("format", 3);
            }
            Archive archive = JSON.fromJson(tree, Archive.class);
            require(archive.format == 3 && archive.exerciseLibrary == 1 && archive.foodLibrary == 1);
            State s = archive.restore();
            // Require the exact exported structure, including IDs and mandatory defaults.
            require(JSON.toJsonTree(new Archive(s)).equals(tree));
            for (String day : s.startedDays) require(LocalDate.parse(day).getYear() > 0 && day.length() == 10);
            s.legacyBackup = legacy;
            String localDay = LocalDate.now(previewClock).toString();
            if (legacy && !s.startedDays.contains(localDay)) s.startedDays.add(localDay);
            for (List<? extends Item> group : groups(s)) {
                Set<String> ids = new HashSet<>();
                for (Item i : group) {
                    require(i.id != null && i.id.matches("[a-zA-Z0-9_-]{1,100}")
                            && ids.add(i.id) && i.revision > 0 && i.revision < Long.MAX_VALUE);
                    GymRepository.checkSize(JSON.toJson(i));
                }
            }
            require(s.profiles.size() <= 1);
            Set<String> days = new HashSet<>();
            for (Plan p : s.plans) require(days.add(p.day));
            for (RestDay d : s.restDays) require(days.add(d.day) && LocalDate.parse(d.day).getYear() > 0);
            for (Session w : s.sessions) require(w.phase == Phase.COMPLETED);
            for (Preference p : s.preferences) {
                validatePreference(p);
                if ("venue".equals(p.key)) State.require(s.venues, p.value);
            }
            Training.validateBackup(s);
            Body.validateBackup(s);
            Nutrition.validateBackup(s);
            s.importSeal = new Seal(s, previewClock);
            return s;
        } catch (RuntimeException e) {
            throw new IOException("格式、版本或记录无效");
        }
    }

    private static void scan(JsonReader r, int depth, int[] objects) throws IOException {
        require(depth < 18 && ++objects[1] <= 500000);
        switch (r.peek()) {
            case BEGIN_OBJECT -> {
                require(++objects[0] <= MAX_OBJECTS);
                Set<String> keys = new HashSet<>();
                r.beginObject();
                while (r.hasNext()) {
                    require(keys.add(r.nextName()));
                    scan(r, depth + 1, objects);
                }
                r.endObject();
            }
            case BEGIN_ARRAY -> {
                r.beginArray();
                int count = 0;
                while (r.hasNext()) {
                    require(++count <= MAX_OBJECTS);
                    scan(r, depth + 1, objects);
                }
                r.endArray();
            }
            case STRING -> require(r.nextString().length() <= 4096);
            case NUMBER -> {
                String number = r.nextString();
                require(number.length() <= 40 && Math.abs((long) new java.math.BigDecimal(number).scale()) <= 18);
            }
            case BOOLEAN -> r.skipValue();
            default -> throw new IOException("文件内容无效");
        }
    }
    private static void rejectNewMarkings(JsonElement value) {
        if (value.isJsonArray()) {
            for (JsonElement child : value.getAsJsonArray()) rejectNewMarkings(child);
        } else if (value.isJsonObject()) {
            for (var field : value.getAsJsonObject().entrySet()) {
                require(!field.getKey().endsWith("MilliLb"));
                rejectNewMarkings(field.getValue());
            }
        }
    }

    private static void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException("备份字段无效");
    }

    public static void validatePreference(Preference p) {
        require(p.scope.matches("all|weekdays|weekends") && p.value != null);
        require(switch (p.key) {
            case "minutes" -> p.value.matches("[1-9][0-9]{0,2}") && Integer.parseInt(p.value) <= 300;
            case "goal" -> "manual".equals(p.source) && com.shilei.gym.agent.WeekSurvey.Key.GOAL.choices.contains(p.value);
            case "venue" -> "manual".equals(p.source) && p.value.matches("[a-zA-Z0-9_-]{1,100}");
            case "equipment" -> "manual".equals(p.source) && p.value.matches("哑铃|杠铃|弹力带|壶铃|固定器械|徒手");
            default -> "manual".equals(p.source) && p.key.equals("exclude/"+p.value)
                    && Training.exercises(new State()).stream().anyMatch(e->e.id.equals(p.value));
        });
        LocalDate start = LocalDate.parse(p.fromDay);
        require(p.untilDay == null || !LocalDate.parse(p.untilDay).isBefore(start));
        require("manual".equals(p.source) || "coach".equals(p.source));
    }

    private static List<List<? extends Item>> groups(State s) {
        return Arrays.asList(s.exercises, s.profiles, s.plans, s.sessions, s.measurements,
                s.foods, s.meals, s.preferences,
                s.templates, s.schedules, s.restDays, s.venues, s.splits, s.favorites, s.goals, s.recipes, s.barcodes);
    }

    public static String preview(State current, State restored) {
        String[] names = {"自建动作", "器械配置", "计划", "场次", "测量", "自建食物", "餐次", "偏好",
                "模板", "周期规则", "休息例外", "场地", "训练日配置", "收藏", "目标", "食谱", "条码"};
        StringBuilder report = new StringBuilder("分类　新增 / 替换 / 移除\n");
        for (int i = 0; i < names.length; i++) {
            Set<String> before = new HashSet<>();
            for (Item item : groups(current).get(i)) before.add(item.id);
            int replaced = 0, added = 0;
            for (Item item : groups(restored).get(i)) {
                if (before.remove(item.id)) replaced++; else added++;
            }
            report.append(names[i]).append("　").append(added).append(" / ").append(replaced)
                    .append(" / ").append(before.size()).append('\n');
        }
        if (restored.legacyBackup) report.append("\n旧备份缺少完整的开练标记，今天仅允许手动修改计划。");
        return report + "\n" + exclusions(current) + "\n替换将清除这些本地内容、旧任务、草案、授权和回执。本机密钥保留。";
    }

    public static String exclusions(State s) {
        long media = s.local.stream().filter(l -> "media".equals(l.kind)).count();
        long ignored = s.sessions.stream().filter(w -> w.phase != Phase.COMPLETED).count();
        long pending = s.local.stream().filter(l -> "coachTask".equals(l.kind)
                || "preferenceCandidate".equals(l.kind)).count();
        return "不迁移 " + s.conversationCount + " 个会话（含周草案）、" + media + " 份私有媒体、"
                + ignored + " 场进行中或放弃的训练和 " + pending + " 项本地教练任务或待确认偏好。"
                + "未保存输入、凭据、授权、回执、缓存与诊断均不导出。";
    }
}
