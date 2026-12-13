package com.shilei.gym.data;

import static com.shilei.gym.data.Models.*;
import com.google.gson.Gson;
import java.util.*;
import java.util.function.Consumer;

/** Runs on a worker. Mutations work on a freshly decoded transaction-local copy. */
public final class GymRepository {
    // Keep each selected row comfortably below a 2 MiB Android cursor window.
    public static void checkSize(String json) {
        if (json.length() > 768 * 1024 ||
                json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 768 * 1024)
            throw new IllegalArgumentException("单条记录过大，请减少条目后重试");
    }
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
    /** A refusal protects restore previews without changing plan evidence or expiring another task. */
    public State declineTargets(State seen,com.shilei.gym.training.LocalChanges.Preview preview,String id) {
        return db.runInTransaction(() -> {
            List<GymRow> rows=dao.rows();
            State current=decode(rows);
            if(!current.dataset.equals(seen.dataset)) throw new IllegalStateException("数据集已变化");
            if(current.local(com.shilei.gym.training.LocalChanges.KIND,id)!=null) return current;
            com.shilei.gym.training.LocalChanges.decide(current,preview,Collections.emptySet(),true,id,
                    java.time.Clock.systemDefaultZone());
            current.protection++;
            persist(rows,current);
            return current;
        });
    }
    public State replace(State seen, State restored) {
        return transaction(Objects.requireNonNull(seen), null, Objects.requireNonNull(restored));
    }
    public boolean current(State seen) {
        return dao.current(seen.dataset, Long.toString(seen.version));
    }
    public List<WorkFact> recent(State seen, String exercise, long since) {
        return db.runInTransaction(() -> {
            if (!current(seen)) throw new IllegalStateException("来源记录已变更");
            return dao.recent(exercise, since);
        });
    }

    /** Keep at most 100 anonymous summaries for 14 days. Diagnostics may not fail a user operation. */
    public void metrics(State seen, RunMetrics value) {
        try {
            db.runInTransaction(() -> {
                List<GymRow> rows = dao.rows();
                State s = decode(rows);
                if (!seen.dataset.equals(s.dataset) || seen.version != s.version) return;
                long now = System.currentTimeMillis();
                List<Local> previous = new ArrayList<>();
                for (Local l : s.local) if ("metrics".equals(l.kind)) previous.add(l);
                previous.sort(Comparator.comparingLong(l -> l.expiresAt));
                for (int i = 0; i < previous.size(); i++) {
                    if (i < previous.size() - 99 || previous.get(i).expiresAt <= now)
                        s.local.remove(previous.get(i));
                }
                Local l = new Local();
                l.kind = "metrics";
                l.expiresAt = now + 14 * 86400000L;
                l.payload = gson.toJson(value);
                s.local.add(l);
                persist(rows, s);
            });
        } catch (RuntimeException ignored) { /* Best effort, no diagnostic logging. */ }
    }

    /** A checkpoint is local-only and must not invalidate its own source revision. */
    public void checkpoint(State seen, Local task, java.util.function.BooleanSupplier valid) {
        checkpoint(seen,task,valid,ignored->{});
    }
    public void checkpoint(State seen, Local task, java.util.function.BooleanSupplier valid, Consumer<State> verify) {
        Objects.requireNonNull(task);
        db.runInTransaction(() -> {
            List<GymRow> rows = dao.rows();
            State current = decode(rows);
            if (!valid.getAsBoolean() || !current.dataset.equals(seen.dataset) || current.version != seen.version)
                throw new IllegalStateException("来源记录已变更");
            verify.accept(current);
            current.local.removeIf(l -> "coachTask".equals(l.kind)
                    && (task.id.equals(l.id) || l.expiresAt <= System.currentTimeMillis()));
            if (!"coachTask".equals(task.kind)) throw new IllegalArgumentException();
            current.local.add(task);
            current.protection++;
            persist(rows, current);
            if (!valid.getAsBoolean()) throw new IllegalStateException("任务已取消");
        });
    }

    public void clearCheckpoint(State seen, String taskId) {
        if (taskId == null) return;
        db.runInTransaction(() -> {
            List<GymRow> rows = dao.rows();
            State current = decode(rows);
            if (seen.dataset.equals(current.dataset) && seen.version == current.version
                    && current.local.removeIf(l -> "coachTask".equals(l.kind) && taskId.equals(l.id))) {
                current.protection++;
                persist(rows, current);
            }
        });
    }

    private State transaction(State seen, Consumer<State> action, State restored) {
        return db.runInTransaction(() -> {
            List<GymRow> rows = dao.rows();
            State current = decode(rows);
            long now = System.currentTimeMillis();
            boolean expired = current.local.removeIf(l -> l.expiresAt > 0 && l.expiresAt <= now);
            if (seen != null && (!current.dataset.equals(seen.dataset) || current.version != seen.version))
                throw new IllegalStateException(restored == null ? "内容已更新，请刷新后再确认" : "预览后本机记录有变化，请重新核对");
            if (restored != null) {
                if (current.active() != null) throw new IllegalStateException("请先结束当前训练");
                if (current.protection != seen.protection)
                    throw new IllegalStateException("预览后本机记录有变化，请重新核对");
                if (restored.importSeal == null) throw new IllegalStateException("请先预览并校验备份");
                restored.importSeal.verify(restored, java.time.Clock.systemDefaultZone());
                ConversationStore.clear(dao, current.dataset);
                restored.dataset = Models.id();
                restored.version = 0;
                restored.local.clear();
                restored.protection = 0;
                restored.conversationCount = 0;
                for (String day : restored.startedDays) {
                    Local marker = new Local();
                    marker.kind = "started";
                    marker.id = marker.day = day;
                    restored.local.add(marker);
                }
                for (Session w : restored.sessions) {
                    if (w.phase != Phase.COMPLETED) throw new IllegalArgumentException("只能恢复已完成场次");
                    if (restored.local("started", w.day) != null) continue;
                    Local marker = new Local();
                    marker.id = marker.day = w.day;
                    marker.kind = "started";
                    restored.local.add(marker);
                }
                current = restored;
            }
            Set<String> changed = new HashSet<>();
            if (action != null) {
                Map<String, Long> completed = new HashMap<>();
                if (current.conversationCount > 0)
                    for (Session w : current.sessions)
                        if (w.phase == Phase.COMPLETED) completed.put(w.id, w.revision);
                String preferences = gson.toJson(current.preferences);
                action.accept(current);
                if (!completed.isEmpty()) {
                    for (Session w : current.sessions)
                        if (w.phase == Phase.COMPLETED) completed.remove(w.id, w.revision);
                    changed.addAll(completed.keySet());
                }
                if (!preferences.equals(gson.toJson(current.preferences)))
                    current.local.removeIf(l -> "preferenceCandidate".equals(l.kind));
                current.local.removeIf(l -> "coachTask".equals(l.kind)
                        || (l.expiresAt > 0 && l.expiresAt <= System.currentTimeMillis()));
                current.version++;
            }
            if (rows.isEmpty() || seen != null || expired) persist(rows, current);
            if (!changed.isEmpty()) {
                com.shilei.gym.assistant.WeekSessions.invalidateHistory(db, current.dataset, changed);
                return decode(dao.rows());
            }
            return current;
        });
    }

    private State decode(List<GymRow> rows) {
        State s = new State();
        boolean meta = false;
        for (GymRow r : rows) {
            switch (r.kind) {
                case "protection" -> s.protection = Long.parseLong(r.json);
                case "dataset" -> { s.dataset = r.id; s.version = Long.parseLong(r.json); meta = true; }
                case "exercise" -> s.exercises.add(gson.fromJson(r.json, Exercise.class));
                case "profile" -> s.profiles.add(gson.fromJson(r.json, Profile.class));
                case "plan" -> s.plans.add(gson.fromJson(r.json, Plan.class));
                case "session" -> s.sessions.add(gson.fromJson(r.json, Session.class));
                case "measurement" -> s.measurements.add(gson.fromJson(r.json, Measurement.class));
                case "food" -> s.foods.add(gson.fromJson(r.json, Food.class));
                case "meal" -> s.meals.add(gson.fromJson(r.json, Meal.class));
                case "preference" -> s.preferences.add(gson.fromJson(r.json, Preference.class));
                case "templates" -> s.templates.add(gson.fromJson(r.json, Template.class));
                case "schedules" -> s.schedules.add(gson.fromJson(r.json, Schedule.class));
                case "restDays" -> s.restDays.add(gson.fromJson(r.json, RestDay.class));
                case "venues" -> s.venues.add(gson.fromJson(r.json, Venue.class));
                case "splits" -> s.splits.add(gson.fromJson(r.json, Split.class));
                case "favorites" -> s.favorites.add(gson.fromJson(r.json, Favorite.class));
                case "goals" -> s.goals.add(gson.fromJson(r.json, Goal.class));
                case "recipes" -> s.recipes.add(gson.fromJson(r.json, Recipe.class));
                case "barcodes" -> s.barcodes.add(gson.fromJson(r.json, Barcode.class));
                default -> {
                    if (!r.kind.startsWith("local/")) throw new IllegalStateException("数据格式不兼容");
                    s.local.add(gson.fromJson(r.json, Local.class));
                }
            }
        }
        s.conversationCount = dao.conversationCount(s.dataset);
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
        if (s.protection > 0) {
            GymRow guard = new GymRow();
            guard.kind = "protection";
            guard.id = "local";
            guard.json = String.valueOf(s.protection);
            next.put(key(guard), guard);
        }
        for (Exercise e : s.exercises) add(next, "exercise", e, null, null);
        for (Profile p : s.profiles) add(next, "profile", p, null, "profile");
        for (Plan p : s.plans) add(next, "plan", p, Objects.requireNonNull(p.day), "plan/" + p.day);
        for (Session w : s.sessions) add(next, "session", w, w.day, w.phase == Phase.ACTIVE ? "active" : null);
        for (Measurement m : s.measurements) add(next, "measurement", m, m.day, null);
        for (Food f : s.foods) add(next, "food", f, null, null);
        for (Meal m : s.meals) add(next, "meal", m, m.day, null);
        for (Preference p : s.preferences) add(next, "preference", p, null, null);
        for (Template value : s.templates) add(next, "templates", value, null, null);
        for (Schedule value : s.schedules) add(next, "schedules", value, null, null);
        for (RestDay value : s.restDays) add(next, "restDays", value, value.day, "plan/" + value.day);
        for (Venue value : s.venues) add(next, "venues", value, null, null);
        for (Split value : s.splits) add(next, "splits", value, null, null);
        for (Favorite value : s.favorites) add(next, "favorites", value, null, null);
        for (Goal value : s.goals) add(next, "goals", value, null, null);
        for (Recipe value : s.recipes) add(next, "recipes", value, null, null);
        for (Barcode value : s.barcodes) add(next, "barcodes", value, null, null);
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
        checkSize(row.json);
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
