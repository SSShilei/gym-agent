package com.shilei.gym.coach;

import static com.shilei.gym.coach.Jsons.*;
import com.google.gson.*;
import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.agent.AgentRunner.*;
import java.util.*;

/** Week requests are single-shot, with no training write tools or prior raw messages. */
public final class WeekProtocol {
    public record Choice(String name, String gear, String muscle, String unit) {}
    public record Day(int minutes, Set<String> gear, String focus,Set<String> excluded) {
        public Day(int minutes,Set<String> gear,String focus){this(minutes,gear,focus,Set.of());}
    }
    public record Input(String goal, String experience, String style, int remaining, int warmups,
                        Set<Integer> required, Map<Integer,Day> editable, Map<String,Choice> choices,
                        String history) {}
    public record Item(String exercise, int sets, int min, int max, int restSec) {}
    public interface Ports {
        boolean valid();
        void spending(Checkpoint state);
        void event(String text);
    }
    private final AgentRunner<Map<Integer,List<Item>>> runner;
    private static final Clock CLOCK = new Clock() {
        @Override public long now() { return System.currentTimeMillis(); }
        @Override public void pause(int ms) throws InterruptedException { Thread.sleep(ms); }
    };
    private static final Tools NONE = new Tools() {
        @Override public void validate(Call call) { throw new Invalid(); }
        @Override public Evidence read(Call call) { throw new Invalid(); }
    };
    private final Input input;
    public WeekProtocol(String key, String model, String run, Input input, Ports ports) {
        this(new DeepSeek(key, model, GSON.toJsonTree(input).getAsJsonObject()), run, input, ports);
    }
    WeekProtocol(Model model, String run, Input input, Ports ports) {
        this.input = input;
        runner = new AgentRunner<>(run, run, Limits.SINGLE, model, NONE, CLOCK,
                cp -> { if (cp != null) ports.spending(cp); }, ports::valid,
                event -> { if (!"answer.delta".equals(event.type())) ports.event(event.text()); }, null);
    }
    public Map<Integer,List<Item>> generate() {
        if (input.remaining <= 0) throw new IllegalStateException("无需生成，直接预览");
        return runner.run(text -> parseWeek(input, text));
    }
    public void cancel() { runner.cancel(); }
    public Checkpoint stats() { return runner.stats(); }

    public static Map<Integer,List<Item>> parseWeek(Input input, String text) {
        JsonObject root = parse(text);
        keys(root, "schema", "routines", "days");
        check("week.v1".equals(text(root, "schema", 12)));
        Map<String,List<Item>> routines = new HashMap<>();
        for (JsonElement entry : array(root, "routines", 1, 7)) {
            JsonObject routine = object(entry);
            keys(routine, "ref", "items");
            String ref = text(routine, "ref", 8);
            List<Item> items = new ArrayList<>();
            check(ref.matches("[A-Za-z0-9_-]+") && routines.put(ref, items) == null);
            for (JsonElement movement : array(routine, "items", 1, 8)) {
                JsonObject obj = object(movement);
                keys(obj, "exercise", "sets", "unit", "min", "max", "restSec");
                String id = text(obj, "exercise", 12);
                Choice choice = input.choices.get(id);
                check(choice != null && choice.unit.equals(text(obj, "unit", 10)));
                int limit = "seconds".equals(choice.unit) ? 3600 : 300;
                int min = number(obj, "min", 1, limit);
                items.add(new Item(id, number(obj, "sets", 1, 10), min,
                        number(obj, "max", min, limit), number(obj, "restSec", 0, 600)));
            }
        }
        Set<String> used = new HashSet<>();
        Map<Integer,List<Item>> result = new LinkedHashMap<>();
        int active = 0;
        for (JsonElement entry : array(root, "days", 1, 7)) {
            JsonObject day = object(entry);
            int i = number(day, "index", 0, 6);
            Day available = input.editable.get(i);
            check(available != null && !result.containsKey(i));
            if (day.has("rest")) {
                keys(day, "index", "rest");
                check(new JsonPrimitive(true).equals(day.get("rest")) && !input.required.contains(i));
                result.put(i, Collections.emptyList());
            } else {
                keys(day, "index", "routine");
                String ref = text(day, "routine", 8);
                used.add(ref);
                List<Item> items = routines.get(ref);
                check(items != null);
                for (Item item : items) check(!available.excluded.contains(item.exercise) && available.gear.contains(input.choices.get(item.exercise).gear));
                if (available.focus != null) {
                    boolean split = "胸、背、肩、腿分日".equals(input.style);
                    check(split ? available.focus.equals(input.choices.get(items.get(0).exercise).muscle)
                            : items.stream().anyMatch(x -> available.focus.equals(input.choices.get(x.exercise).muscle)));
                }
                result.put(i, items);
                active++;
            }
        }
        check(active == input.remaining && result.keySet().equals(input.editable.keySet())
                && used.equals(routines.keySet()));
        return result;
    }
}
