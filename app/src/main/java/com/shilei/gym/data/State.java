package com.shilei.gym.data;

import static com.shilei.gym.data.Models.*;
import java.util.ArrayList;
import java.util.List;

public final class State {
    public String dataset = Models.id();
    public long version;
    public transient long protection;
    public transient int conversationCount;
    public transient boolean legacyBackup;
    public transient com.shilei.gym.backup.BackupCodec.Seal importSeal;
    public transient List<String> startedDays = new ArrayList<>();
    public List<Exercise> exercises = new ArrayList<>(); // custom only
    public List<Profile> profiles = new ArrayList<>(); // zero or one
    public List<Plan> plans = new ArrayList<>();
    public List<Session> sessions = new ArrayList<>();
    public List<Measurement> measurements = new ArrayList<>();
    public List<Food> foods = new ArrayList<>(); // custom only
    public List<Meal> meals = new ArrayList<>();
    public List<Preference> preferences = new ArrayList<>();
    public List<Template> templates = new ArrayList<>();
    public List<Schedule> schedules = new ArrayList<>();
    public List<RestDay> restDays = new ArrayList<>();
    public List<Venue> venues = new ArrayList<>();
    public List<Split> splits = new ArrayList<>();
    public List<Favorite> favorites = new ArrayList<>();
    public List<Goal> goals = new ArrayList<>();
    public List<Recipe> recipes = new ArrayList<>();
    public List<Barcode> barcodes = new ArrayList<>();
    public List<Local> local = new ArrayList<>();

    public Plan plan(String day) {
        for (Plan p : plans) if (p.day.equals(day)) return p;
        return null;
    }
    public Session active() {
        for (Session s : sessions) if (s.phase == Phase.ACTIVE) return s;
        return null;
    }
    public Local local(String kind, String id) {
        for (Local l : local) if (l.kind.equals(kind) && l.id.equals(id)) return l;
        return null;
    }
    public static <T extends Item> T require(List<T> items, String id) {
        for (T item : items) if (item.id.equals(id)) return item;
        throw new IllegalArgumentException("记录已变更，请刷新后重试");
    }
}
