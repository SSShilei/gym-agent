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

/** Version 1 is a closed set of user-owned categories. Never serialize State directly. */
public final class BackupCodec {
    static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAX_OBJECTS = 60000;
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private BackupCodec() {}

    private static final class Archive {
        int format = 1, exerciseLibrary = 1, foodLibrary = 1;
        List<Exercise> exercises;
        List<Profile> profiles;
        List<Plan> plans;
        List<Session> sessions;
        List<Measurement> measurements;
        List<Food> foods;
        List<Meal> meals;
        List<Preference> preferences;
        Archive(State s) {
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

    public static State decode(InputStream input) throws IOException {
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
            Archive archive = JSON.fromJson(tree, Archive.class);
            require(archive.format == 1 && archive.exerciseLibrary == 1 && archive.foodLibrary == 1);
            State s = archive.restore();
            // Require the exact exported structure, including IDs and mandatory defaults.
            require(JSON.toJsonTree(new Archive(s)).equals(tree));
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
            for (Session w : s.sessions) require(w.phase == Phase.COMPLETED);
            for (Preference p : s.preferences) validatePreference(p);
            Training.validateBackup(s);
            Body.validateBackup(s);
            Nutrition.validateBackup(s);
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
    private static void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException("备份字段无效");
    }

    public static void validatePreference(Preference p) {
        require(p.scope.matches("all|weekdays|weekends") && "minutes".equals(p.key)
                && p.value.matches("[1-9][0-9]{0,2}") && Integer.parseInt(p.value) <= 300);
        LocalDate start = LocalDate.parse(p.fromDay);
        require(p.untilDay == null || !LocalDate.parse(p.untilDay).isBefore(start));
        require("manual".equals(p.source) || "coach".equals(p.source));
    }

    private static List<List<? extends Item>> groups(State s) {
        return Arrays.asList(s.exercises, s.profiles, s.plans, s.sessions, s.measurements,
                s.foods, s.meals, s.preferences);
    }

    public static String preview(State current, State restored) {
        String[] names = {"自建动作", "器械配置", "计划", "场次", "测量", "自建食物", "餐次", "偏好"};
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
        return report + "\n将清除旧任务、草案、授权和回执。本机密钥保留。";
    }
}
