package com.shilei.gym.coach;

import static com.shilei.gym.coach.Jsons.*;
import com.google.gson.*;
import com.shilei.gym.agent.AgentRunner.*;
import com.shilei.gym.data.Models.*;
import java.util.*;

/** Outbound allowlist. No notes, input DTO serialization, plan names or unrestricted tools. */
final class Contract implements Tools {
    private final Coach.Input in;
    private final Coach.Ports ports;
    private final Map<String,Exercise> allowed = new LinkedHashMap<>();
    private final Drafts drafts;

    Contract(Coach.Input in, Coach.Ports ports) {
        this.in = in;
        this.ports = ports;
        for (Exercise x : in.exercises) {
            if (x.enabled && x.id.matches("[A-Za-z0-9_-]{1,80}") && !x.id.matches("[a-fA-F0-9-]{36}"))
                allowed.put(x.id, x);
        }
        drafts = new Drafts(in, ports, allowed);
    }
    boolean review() { return in.review; }
    boolean dialogue() { return Boolean.TRUE.equals(in.dialogue); }
    Coach.Result decode(String content) {
        if (!in.review) return drafts.decode(parse(content));
        Coach.Result answer = new Coach.Result();
        answer.kind = dialogue() ? "chat" : "review";
        answer.text = content.trim();
        return answer;
    }
    private JsonArray candidates(Collection<Exercise> xs) {
        JsonArray array = new JsonArray();
        for (Exercise x : xs) {
            JsonArray row = new JsonArray();
            row.add(x.id);
            row.add(x.name);
            row.add(x.equipment);
            row.add(x.muscle);
            row.add(x.timed ? "durationSeconds" : "reps");
            row.add(x.load.name());
            array.add(row);
        }
        return array;
    }
    private JsonArray plan() {
        JsonArray entries = new JsonArray();
        if (in.plan == null) return entries;
        for (Entry e : in.plan.entries) {
            JsonObject item = new JsonObject();
            check(e.id != null && e.id.matches("[A-Za-z0-9_-]{1,100}"));
            item.addProperty("entryId", e.id);
            item.addProperty("exerciseId", allowed.containsKey(e.exerciseId) ? e.exerciseId : "unavailable");
            JsonArray sets = new JsonArray();
            for (SetRow row : e.sets) {
                if (row.warmup) continue;
                JsonObject set = new JsonObject();
                set.addProperty(e.timed ? "durationSeconds" : "reps", row.count);
                set.addProperty("restSeconds", row.restSeconds);
                sets.add(set);
            }
            item.add("sets", sets);
            entries.add(item);
        }
        return entries;
    }
    JsonObject context() {
        JsonObject data = new JsonObject();
        data.addProperty("day", in.day);
        data.addProperty("instruction", in.instruction);
        data.addProperty("evidence", in.context);
        if (in.review) return data;
        data.addProperty("mode", in.plan == null ? "create" : "edit");
        data.add("currentPlan", plan());
        data.add("choices", candidates(allowed.values()));
        JsonArray limits = new JsonArray();
        for (Preference p : in.preferences) {
            if ("minutes".equals(p.key) && p.enabled && p.value != null && p.value.matches("[0-9]{1,3}")
                    && Arrays.asList("all","weekdays","weekends").contains(p.scope)) {
                JsonObject limit = new JsonObject();
                limit.addProperty("scope", p.scope);
                limit.addProperty("minutes", Integer.parseInt(p.value));
                limits.add(limit);
            }
        }
        data.add("preferences", limits);
        return data;
    }

    JsonArray definitions() {
        JsonArray tools = new JsonArray();
        if (dialogue()) return tools;
        define(tools, "get_day_plan", "读取已绑定目标日的计划", "");
        define(tools, "get_recent_training", "同口径训练，最多四场，days 为 1 到 90", "exerciseId:string,days:integer");
        define(tools, "search_exercises", "按部位、器械和排除列表筛选最多五个候选", "?muscle:string,?equipment:string,?exclude:array");
        if (in.allowWeight) define(tools, "get_body_summary", "仅最近一次体重", "");
        define(tools, "validate_plan_draft", "在副本上验证完整计划草案对象 draft 的约束与用时", "draft:object");
        return tools;
    }
    private static void define(JsonArray tools, String name, String description, String spec) {
        JsonObject function = new JsonObject(), parameters = new JsonObject(), properties = new JsonObject();
        JsonArray required = new JsonArray();
        function.addProperty("name", name);
        function.addProperty("description", description);
        if (!spec.isEmpty()) {
            for (String field : spec.split(",")) {
                String[] pair = field.replace("?", "").split(":");
                JsonObject schema = new JsonObject();
                schema.addProperty("type", pair[1]);
                if ("array".equals(pair[1])) {
                    JsonObject element = new JsonObject();
                    element.addProperty("type", "string");
                    schema.add("items", element);
                }
                if (!field.startsWith("?")) required.add(pair[0]);
                properties.add(pair[0], schema);
            }
        }
        parameters.addProperty("type", "object");
        parameters.add("properties", properties);
        parameters.add("required", required);
        parameters.addProperty("additionalProperties", false);
        function.add("parameters", parameters);
        JsonObject tool = new JsonObject();
        tool.addProperty("type", "function");
        tool.add("function", function);
        tools.add(tool);
    }

    @Override public void validate(Call c) {
        check(in.react && !in.review && c.name() != null);
        JsonObject args = parse(c.arguments());
        switch (c.name()) {
            case "get_day_plan" -> keys(args);
            case "get_body_summary" -> { keys(args); check(in.allowWeight); }
            case "get_recent_training" -> {
                keys(args, "exerciseId","days");
                check(allowed.containsKey(text(args, "exerciseId", 80)));
                number(args, "days", 1, 90);
            }
            case "search_exercises" -> {
                keys(args, "muscle","equipment","exclude");
                if (args.has("muscle")) text(args, "muscle", 32);
                if (args.has("equipment")) text(args, "equipment", 32);
                if (args.has("exclude")) {
                    for (JsonElement e : array(args, "exclude", 0, 24)) check(allowed.containsKey(string(e,80)));
                }
            }
            case "validate_plan_draft" -> {
                keys(args, "draft");
                check("draft".equals(text(object(args.get("draft")), "kind", 16)));
            }
            default -> throw new Invalid();
        }
    }
    @Override public Evidence read(Call c) {
        validate(c);
        JsonObject args = parse(c.arguments());
        switch (c.name()) {
            case "get_day_plan": {
                JsonArray entries = plan();
                String summary = "已读取目标日计划，动作数 " + entries.size();
                return new Evidence(entries.toString(), summary, summary);
            }
            case "get_recent_training": {
                String id = text(args, "exerciseId", 80);
                int days = number(args, "days", 1, 90);
                String result = bounded(ports.recent(id, days), 1800);
                String label = "已查 " + allowed.get(id).name + " 近 " + days + " 天";
                return new Evidence(result, id + "/" + days + "d " + result, label);
            }
            case "get_body_summary": {
                String result = bounded(ports.weight(), 120);
                return new Evidence(result, "授权最近体重 " + result, "已查本次授权的最近体重");
            }
            case "search_exercises": {
                Set<String> exclude = new HashSet<>();
                if (args.has("exclude")) for (JsonElement e : args.getAsJsonArray("exclude")) exclude.add(e.getAsString());
                List<Exercise> matches = new ArrayList<>();
                List<String> ids = new ArrayList<>();
                for (Exercise x : allowed.values()) {
                    if (exclude.contains(x.id)
                            || (args.has("equipment") && !x.equipment.equals(text(args, "equipment", 32)))
                            || (args.has("muscle") && !x.muscle.equals(text(args, "muscle", 32)))) continue;
                    matches.add(x);
                    ids.add(x.id);
                    if (matches.size() == 5) break;
                }
                return new Evidence(candidates(matches).toString(), "匹配动作 " + ids, "匹配 " + matches.size() + " 个动作");
            }
            case "validate_plan_draft": {
                String result;
                try { result = "本地校验通过，预计 " + drafts.decode(object(args.get("draft"))).seconds + " 秒"; }
                catch (Invalid invalid) { result = "草案校验未通过，检查动作、计量和时间限制"; }
                return new Evidence(result, result, result);
            }
            default: throw new Invalid();
        }
    }
    private static String bounded(String value, int max) {
        if (value == null || value.isEmpty()) return "无数据";
        if (value.length() > max) throw new IllegalStateException("查询结果过长，请缩小范围");
        return value;
    }
}
