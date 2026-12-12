package com.shilei.gym.coach;

import static com.shilei.gym.coach.Jsons.*;
import com.google.gson.*;
import com.shilei.gym.agent.AgentRunner.Invalid;
import com.shilei.gym.agent.PreferenceRules;
import com.shilei.gym.agent.PreferenceRules.Value;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import java.util.*;

/** Apply the entire proposal on a private copy. No model-supplied identities, revisions, or actuals. */
final class Drafts {
    private final Coach.Input in;
    private final Coach.Ports ports;
    private final Map<String,Exercise> allowed;

    Drafts(Coach.Input in, Coach.Ports ports, Map<String,Exercise> allowed) {
        this.in = in;
        this.ports = ports;
        this.allowed = allowed;
    }
    Coach.Result decode(JsonObject obj) {
        number(obj, "schemaVersion", 1, 1);
        Coach.Result out = new Coach.Result();
        out.kind = text(obj, "kind", 16);
        switch (out.kind) {
            case "question" -> {
                keys(obj, "schemaVersion", "kind", "question", "preferenceCandidates");
                out.text = text(obj, "question", 300);
            }
            case "infeasible" -> {
                keys(obj, "schemaVersion", "kind", "reason", "preferenceCandidates");
                out.text = text(obj, "reason", 500);
            }
            case "draft" -> {
                String mode = text(obj, "mode", 8);
                Plan plan;
                if (in.plan == null) {
                    check("create".equals(mode));
                    keys(obj, "schemaVersion","kind","mode","entries","reason","preferenceCandidates");
                    plan = new Plan();
                    plan.day = in.day;
                    for (JsonElement e : array(obj, "entries", 1, 24)) {
                        JsonObject item = object(e);
                        keys(item, "exerciseId", "sets");
                        plan.entries.add(entry(item));
                    }
                } else {
                    check("edit".equals(mode));
                    keys(obj, "schemaVersion","kind","mode","operations","reason","preferenceCandidates");
                    plan = edit(obj);
                }
                check(!plan.entries.isEmpty() && plan.entries.size() <= 24 && in.day.equals(plan.day));
                for (Entry e : plan.entries) check(allowed.containsKey(e.exerciseId));
                plan.source = "coach";
                try {
                    out.seconds = ports.validate(plan);
                    check(out.seconds > 0);
                } catch (IllegalArgumentException invalid) { throw new Invalid(); }
                out.plan = plan;
                out.text = has(obj, "reason") ? text(obj, "reason", 500) : "根据本次条件调整";
            }
            default -> throw new Invalid();
        }
        if (has(obj, "preferenceCandidates")) candidates(obj, out);
        return out;
    }
    private Plan edit(JsonObject obj) {
        Plan p = GSON.fromJson(GSON.toJson(in.plan), Plan.class);
        Set<String> original = new HashSet<>(), touched = new HashSet<>();
        for (Entry e : p.entries) original.add(e.id);
        for (JsonElement element : array(obj, "operations", 1, 24)) {
            JsonObject op = object(element);
            String type = text(op, "type", 24);
            if (has(op, "reason")) text(op, "reason", 500);
            if ("addEntry".equals(type)) {
                keys(op, "type","afterEntryId","exerciseId","sets","reason");
                String after = has(op, "afterEntryId") ? text(op, "afterEntryId", 128) : null;
                check(after == null || original.contains(after));
                int index = after == null ? 0 : p.entries.indexOf(find(p, after)) + 1;
                p.entries.add(index, entry(op));
                continue;
            }
            String id = text(op, "entryId", 128);
            check(original.contains(id) && touched.add(id));
            Entry e = find(p, id);
            switch (type) {
                case "removeEntry" -> {
                    keys(op, "type","entryId","reason");
                    p.entries.remove(e);
                }
                case "replaceSets" -> {
                    keys(op, "type","entryId","sets","reason");
                    e.sets = sets(op, e.timed);
                }
                case "replaceExercise" -> {
                    keys(op, "type","entryId","exerciseId","reason");
                    Exercise x = exercise(op);
                    check(!x.id.equals(e.exerciseId));
                    // The edit protocol carries no new targets. Do not reinterpret reps as seconds.
                    check(x.timed == e.timed);
                    e.sets.removeIf(row -> row.warmup);
                    for (SetRow row : e.sets) row.grams = null;
                    assign(e, x);
                }
                default -> throw new Invalid();
            }
        }
        return p;
    }
    private static Entry find(Plan p, String id) {
        try { return State.require(p.entries, id); }
        catch (IllegalArgumentException e) { throw new Invalid(); }
    }
    private Entry entry(JsonObject obj) {
        Entry e = new Entry();
        assign(e, exercise(obj));
        e.sets = sets(obj, e.timed);
        return e;
    }
    private Exercise exercise(JsonObject obj) {
        Exercise x = allowed.get(text(obj, "exerciseId", 128));
        check(x != null);
        return x;
    }
    private static void assign(Entry e, Exercise x) {
        e.exerciseId = x.id;
        e.name = x.name;
        e.equipment = x.equipment;
        e.load = x.load;
        e.timed = x.timed;
    }
    private static List<SetRow> sets(JsonObject item, boolean timed) {
        List<SetRow> result = new ArrayList<>();
        for (JsonElement element : array(item, "sets", 1, 20)) {
            JsonObject s = object(element);
            String count = timed ? "durationSeconds" : "reps";
            keys(s, count, "weightGrams", "restSeconds");
            SetRow row = new SetRow();
            row.count = number(s, count, 1, timed ? 3600 : 1000);
            row.restSeconds = number(s, "restSeconds", 0, 1800);
            // Never adopt a generated load without comparable evidence and user review.
            check(!has(s, "weightGrams"));
            result.add(row);
        }
        return result;
    }
    private void candidates(JsonObject obj, Coach.Result out) {
        if (!obj.get("preferenceCandidates").isJsonArray()) return;
        JsonArray items = obj.getAsJsonArray("preferenceCandidates");
        if (items.size() > 4) return;
        List<Value> known = new ArrayList<>();
        for (Preference p : in.preferences) {
            if ("minutes".equals(p.key) && p.enabled && p.value != null && p.value.matches("[0-9]{1,3}"))
                known.add(new Value(p.scope, Integer.parseInt(p.value)));
        }
        for (JsonElement element : items) {
            try {
                JsonObject o = object(element);
                keys(o, "key","scope","value");
                check("minutes".equals(text(o, "key", 16)));
                Value v = new Value(text(o, "scope", 16), number(o, "value", 1, 300));
                if (!PreferenceRules.verify(in.instruction, v, known).isPresent()) continue;
                Preference candidate = new Preference();
                candidate.key = "minutes";
                candidate.value = String.valueOf(v.minutes());
                candidate.scope = v.scope();
                candidate.fromDay = in.day;
                candidate.source = "coach";
                out.candidates.add(candidate);
                known.add(v);
            } catch (Invalid ignored) {
                // A malformed optional suggestion must not discard a valid plan.
            }
        }
    }
}
