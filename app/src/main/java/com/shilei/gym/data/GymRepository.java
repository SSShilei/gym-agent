package com.shilei.gym.data;

import static com.shilei.gym.data.Models.*;
import com.google.gson.Gson;
import java.util.*;
import java.util.function.Consumer;

/** Runs on a worker. Mutations work on a freshly decoded transaction-local copy. */
public final class GymRepository {
    private final GymDatabase db;
    private final GymDao dao;
    private final Gson gson = new Gson();
    public GymRepository(GymDatabase db) {
        this.db = db;
        this.dao = db.dao();
    }
    public State read() { return transaction(null, null, null); }
    public State write(State seen, Consumer<State> action) {
        return transaction(Objects.requireNonNull(seen), Objects.requireNonNull(action), null);
    }
    /** A lost UI acknowledgement may retry against an older version, never another dataset. */
    public State confirm(State seen, String kind, String id, Consumer<State> action) {
        return db.runInTransaction(() -> {
            State latest = read();
            if (!seen.dataset.equals(latest.dataset)) throw new IllegalStateException("数据集已变化");
            if (latest.local(kind, id) != null) return latest;
            return write(seen, s -> {
                action.accept(s);
                if (s.local(kind, id) == null) throw new IllegalStateException("提交缺少回执");
            });
        });
    }
    public State replace(State seen, State restored) {
        return transaction(Objects.requireNonNull(seen), null, Objects.requireNonNull(restored));
    }
    public List<WorkFact> recent(String exercise, long since) { return dao.recent(exercise, since); }

    /** A checkpoint is local-only and must not invalidate its own source revision. */
    public void checkpoint(State seen, Local task, java.util.function.BooleanSupplier valid) {
        db.runInTransaction(() -> {
            List<GymRow> rows = dao.rows();
            State current = decode(rows);
            if (!valid.getAsBoolean() || !current.dataset.equals(seen.dataset) || current.version != seen.version)
                throw new IllegalStateException("来源记录已变更");
            current.local.removeIf(l -> "coachTask".equals(l.kind));
            if (task != null) {
                if (!"coachTask".equals(task.kind)) throw new IllegalArgumentException();
                current.local.add(task);
            }
            persist(rows, current);
            if (!valid.getAsBoolean()) throw new IllegalStateException("任务已取消");
        });
    }

    private State transaction(State seen, Consumer<State> action, State restored) {
        return db.runInTransaction(() -> {
            List<GymRow> rows = dao.rows();
            State current = decode(rows);
            if (seen != null && (!current.dataset.equals(seen.dataset) || current.version != seen.version))
                throw new IllegalStateException("内容已更新，请刷新后再确认");
            if (restored != null) {
                if (current.active() != null) throw new IllegalStateException("请先结束当前训练");
                restored.dataset = Models.id();
                restored.version = 0;
                current = restored;
            }
            if (action != null) {
                action.accept(current);
                current.local.removeIf(l -> "coachTask".equals(l.kind)
                        || (l.expiresAt > 0 && l.expiresAt <= System.currentTimeMillis()));
                current.version++;
            }
            if (rows.isEmpty() || seen != null) persist(rows, current);
            return current;
        });
    }

    private State decode(List<GymRow> rows) {
        State s = new State();
        boolean meta = false;
        for (GymRow r : rows) {
            switch (r.kind) {
                case "dataset" -> { s.dataset = r.id; s.version = Long.parseLong(r.json); meta = true; }
                case "exercise" -> s.exercises.add(gson.fromJson(r.json, Exercise.class));
                case "profile" -> s.profiles.add(gson.fromJson(r.json, Profile.class));
                case "plan" -> s.plans.add(gson.fromJson(r.json, Plan.class));
                case "session" -> s.sessions.add(gson.fromJson(r.json, Session.class));
                case "measurement" -> s.measurements.add(gson.fromJson(r.json, Measurement.class));
                case "food" -> s.foods.add(gson.fromJson(r.json, Food.class));
                case "meal" -> s.meals.add(gson.fromJson(r.json, Meal.class));
                case "preference" -> s.preferences.add(gson.fromJson(r.json, Preference.class));
                default -> {
                    if (!r.kind.startsWith("local/")) throw new IllegalStateException("数据格式不兼容");
                    s.local.add(gson.fromJson(r.json, Local.class));
                }
            }
        }
        if (!meta && !rows.isEmpty()) throw new IllegalStateException("缺少数据集信息");
        return s;
    }

    private void persist(List<GymRow> old, State s) {
        Map<String,GymRow> next = new LinkedHashMap<>();
        GymRow header = new GymRow();
        header.kind = header.slot = "dataset";
        header.id = s.dataset;
        header.json = String.valueOf(s.version);
        next.put(key(header), header);
        for (Exercise e : s.exercises) add(next, "exercise", e, null, null);
        for (Profile p : s.profiles) add(next, "profile", p, null, "profile");
        for (Plan p : s.plans) add(next, "plan", p, Objects.requireNonNull(p.day), "plan/" + p.day);
        for (Session w : s.sessions) add(next, "session", w, w.day, w.phase == Phase.ACTIVE ? "active" : null);
        for (Measurement m : s.measurements) add(next, "measurement", m, m.day, null);
        for (Food f : s.foods) add(next, "food", f, null, null);
        for (Meal m : s.meals) add(next, "meal", m, m.day, null);
        for (Preference p : s.preferences) add(next, "preference", p, null, null);
        for (Local l : s.local) add(next, "local/" + Objects.requireNonNull(l.kind), l, l.day, null);
        for (GymRow row : old) {
            GymRow replacement = next.get(key(row));
            if (replacement != null && replacement.json.equals(row.json)) {
                next.remove(key(row));
            } else {
                if ("session".equals(row.kind)) dao.removeFacts(row.id);
                dao.remove(row);
            }
        }
        for (GymRow row : next.values()) {
            dao.add(row);
            if ("session".equals(row.kind)) index(State.require(s.sessions, row.id));
        }
    }

    private static String key(GymRow row) { return row.kind + "\n" + row.id; }

    private void add(Map<String,GymRow> rows, String kind, Item item, String day, String slot) {
        GymRow row = new GymRow();
        row.id = Objects.requireNonNull(item.id);
        row.kind = kind;
        row.day = day;
        row.slot = slot;
        row.json = gson.toJson(item);
        if (rows.put(key(row), row) != null) throw new IllegalArgumentException("记录编号重复");
    }

    private void index(Session w) {
        if (w.phase != Phase.COMPLETED) return;
        for (Entry entry : w.entries) {
            for (SetRow row : entry.sets) {
                if (row.warmup || row.status != Status.DONE) continue;
                WorkFact f = new WorkFact();
                f.setId = row.id;
                f.sessionId = w.id;
                f.exerciseId = entry.exerciseId;
                f.revision = w.revision;
                f.endedAt = w.endedAt;
                f.grams = row.actualGrams;
                f.count = row.actualCount;
                f.timed = entry.timed;
                f.load = entry.load.name();
                dao.addFact(f);
            }
        }
    }
}
