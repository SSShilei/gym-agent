package com.shilei.gym.coach;

import static com.shilei.gym.coach.Jsons.*;
import static org.junit.Assert.*;
import org.junit.Test;
import com.google.gson.*;
import com.shilei.gym.agent.AgentRunner.*;
import com.shilei.gym.data.Models.*;
import java.util.*;
import java.util.function.Consumer;

public class CoachTest {
    private static final String NEW = """
            {"schemaVersion":1,"kind":"draft","mode":"create","entries":[
              {"exerciseId":"squat","sets":[{"reps":8,"restSeconds":30,"weightGrams":null}]}],
             "reason":"轻量练习","preferenceCandidates":[{"key":"minutes","value":30,"scope":"weekdays"},
                 {"key":"minutes","value":30,"scope":"weekdays"},{"key":"unknown"}]}
            """;
    private static final String EDIT = """
            {"schemaVersion":1,"kind":"draft","mode":"edit","operations":[
                {"type":"replaceExercise","entryId":"second","exerciseId":"press"}]}
            """;
    private static final class Host implements Coach.Ports {
        int recent, weight, validated;
        String checkpoint, completeTurn;
        @Override public boolean valid() { return true; }
        @Override public String recent(String exercise, int days) { recent++; return "8 reps"; }
        @Override public String weight() { weight++; return "99877 g"; }
        @Override public int validate(Plan plan) { validated++; return 80; }
        @Override public void save(String value) {
            checkpoint = value;
            if (value != null && completeTurn == null && parse(value).get("completedRounds").getAsInt() > 0)
                completeTurn = value;
        }
        @Override public void event(String type, String text) {}
    }
    private static Exercise exercise(String id) {
        Exercise x = new Exercise();
        x.id = id;
        x.name = id;
        x.instructions = "sensitive notes";
        x.equipment = "器械";
        x.muscle = "腿";
        x.load = Load.TOTAL;
        return x;
    }
    private static Coach.Input input(boolean edit) {
        Coach.Input in = new Coach.Input();
        in.taskId = "local-task";
        in.dataset = "local-dataset";
        in.version = "auth-version";
        in.day = "2026-01-01";
        in.zone = "Asia/Shanghai";
        in.instruction = "以后工作日都按半小时安排";
        in.exercises.add(exercise("squat"));
        in.exercises.add(exercise("press"));
        if (edit) {
            in.plan = new Plan();
            in.plan.day = in.day;
            for (String id : Arrays.asList("first","second")) {
                Entry e = new Entry();
                e.id = id;
                e.name = "private name";
                e.exerciseId = "squat";
                SetRow set = new SetRow();
                set.count = 10;
                set.grams = 15000;
                e.sets.add(set);
                in.plan.entries.add(e);
            }
        }
        return in;
    }

    @Test public void onlyValidNewPreferencesSurviveAndNoModelCanWrite() {
        Host host = new Host();
        Coach.Input in = input(false);
        Model fake = new Model() {
            @Override public int estimate(Request req) { return 500; }
            @Override public Reply complete(Request req, Runnable check, Consumer<String> delta) {
                assertFalse(req.tools());
                return new Reply(NEW, Collections.emptyList(), new Usage(120,35,20,100));
            }
            @Override public void cancel() {}
        };
        Coach.Result result = new Coach(fake).run(in, host);
        assertNull(host.checkpoint);
        assertNull(in.plan);
        assertTrue(in.preferences.isEmpty());
        assertEquals(1, result.candidates.size());
        assertEquals("30", result.candidates.get(0).value);
        assertEquals(120, result.promptTokens);
        assertEquals(80, result.seconds);
        assertEquals("squat", result.plan.entries.get(0).exerciseId);
        in.instruction = "今天只有30分钟";
        assertTrue(new Coach(fake).run(in, host).candidates.isEmpty());
    }

    @Test public void invalidSecondOperationDoesNotChangeFirst() {
        Coach.Input in = input(true);
        Host host = new Host();
        Contract contract = new Contract(in, host);
        String bad = EDIT.replace("]}", ",{\"type\":\"removeEntry\",\"entryId\":\"unknown\"}]}");
        assertThrows(Invalid.class, () -> contract.decode(bad));
        assertEquals(0, host.validated);
        Coach.Result result = contract.decode(EDIT);
        assertEquals("squat", in.plan.entries.get(1).exerciseId);
        assertEquals("squat", result.plan.entries.get(0).exerciseId);
        assertEquals("press", result.plan.entries.get(1).exerciseId);
        assertNull(result.plan.entries.get(1).sets.get(0).grams);
        assertEquals(Integer.valueOf(15000), result.plan.entries.get(0).sets.get(0).grams);
    }
    @Test public void checkpointMatchesExactScopeAndDoesNotReplayACompletedQuery() {
        Coach.Input in = input(false);
        in.react = true;
        Host host = new Host();
        Model fake = new Model() {
            @Override public int estimate(Request request) { return 500; }
            @Override public Reply complete(Request request, Runnable guard, Consumer<String> delta) {
                if (request.attempt() == 1) return new Reply("", Collections.singletonList(
                        new Call("a","get_recent_training","{\"exerciseId\":\"squat\",\"days\":30}")), null);
                assertEquals(2, request.attempt());
                if (request.history().isEmpty()) assertEquals(1, request.summaries().size());
                return new Reply(NEW, Collections.emptyList(), null);
            }
            @Override public void cancel() {}
        };
        new Coach(fake).run(in, host);
        assertEquals(1,host.recent);
        assertFalse(host.completeTurn.contains("sensitive notes"));
        assertFalse(host.completeTurn.contains("get_recent_training"));
        assertFalse(host.completeTurn.contains(in.instruction));
        in.checkpoint = host.completeTurn;
        assertEquals(2, new Coach(fake).run(in, host).requests);
        assertEquals(1,host.recent);
        in.allowWeight = true;
        assertThrows(IllegalStateException.class, () -> new Coach(fake).run(in, host));
        in.allowWeight = false;
        in.dataset = "replacement";
        assertThrows(IllegalStateException.class, () -> new Coach(fake).run(in, host));
        assertEquals(1,host.recent);
    }

    @Test public void protocolRejectsFieldsTypesAndOutOfScopeIds() {
        Contract contract = new Contract(input(false), new Host());
        for (String s : Arrays.asList(
                NEW.replace("squat","unknown"), NEW.replace("null","15000"),
                NEW.replace(":8",":0"), NEW.replace(":8",":\"8\""),
                NEW.replace("reps","durationSeconds"), NEW.replace(":8",":8,\"reps\":10"),
                NEW.replace("entries\":", "day\":\"2024-01-01\",\"entries\":"),
                NEW + "{}", EDIT))
            assertThrows(Invalid.class, () -> contract.decode(s));
    }

    @Test public void bodyToolRequiresExplicitPermissionAndValidArguments() {
        Coach.Input in = input(false);
        in.react = true;
        Host host = new Host();
        Contract contract = new Contract(in, host);
        Call body = new Call("a","get_body_summary","{}");
        assertFalse(contract.definitions().toString().contains("get_body_summary"));
        assertThrows(Invalid.class, () -> contract.read(body));
        assertThrows(Invalid.class, () -> contract.read(new Call("b","get_recent_training",
                "{\"exerciseId\":\"squat\",\"days\":91}")));
        assertThrows(Invalid.class, () -> contract.read(new Call("c","get_day_plan","{\"date\":\"other\"}")));
        assertEquals(0, host.weight + host.recent);
        in.allowWeight = true;
        assertEquals("99877 g", contract.read(body).result());
    }

    @Test public void requestWhitelistDoesNotSerializePrivateFields() {
        Coach.Input in = input(true);
        Exercise custom = exercise(UUID.randomUUID().toString());
        custom.name = "custom private";
        in.exercises.add(custom);
        DeepSeek model = new DeepSeek("sentinel-key","test",new Contract(in,new Host()));
        Request req = new Request(Collections.emptyList(), Collections.emptyList(),false,false,1,1000L);
        String body = model.body(req);
        for (String forbidden : Arrays.asList("private name","custom private","sensitive notes","sentinel-key",
                "auth-version","local-task","local-dataset","get_body_summary","99877"))
            assertFalse(body.contains(forbidden));
        JsonObject json = parse(body);
        assertFalse(json.has("tools"));
        assertEquals("disabled", json.getAsJsonObject("thinking").get("type").getAsString());
        assertEquals(1500, json.get("max_tokens").getAsInt());
        assertTrue(json.get("stream").getAsBoolean());
    }

    private static String frame(String delta, String finish) {
        return "{\"choices\":[{\"index\":0,\"delta\":" + delta + ",\"finish_reason\":" + GSON.toJson(finish) + "}]}";
    }
    private static String piece(int index, String id, String args) {
        JsonObject item = new JsonObject(), fn = new JsonObject();
        item.addProperty("index", index);
        if (id != null) {
            item.addProperty("id", id);
            item.addProperty("type","function");
            fn.addProperty("name","get_day_plan");
        }
        fn.addProperty("arguments",args);
        item.add("function",fn);
        return frame("{\"tool_calls\":[" + item + "]}", null);
    }
    @Test public void interleavedCallsOnlyBecomeExecutableAfterDone() {
        StreamFrames f = new StreamFrames();
        assertNull(f.append(piece(1, "b", "{"), null));
        assertNull(f.append(piece(0, "a", "{}"), null));
        assertNull(f.append(piece(1, null, "}"), null));
        assertNull(f.append(frame("{}", "tool_calls"), null));
        Reply reply = f.append("[DONE]", null);
        assertEquals("a", reply.calls().get(0).id());
        assertEquals("b", reply.calls().get(1).id());
        assertEquals("{}", reply.calls().get(1).arguments());
        assertThrows(Invalid.class, () -> f.append("[DONE]", null));
    }
    @Test public void reviewIgnoresReasoningAndReadsUsageOnFinalChunk() {
        StringBuilder ui = new StringBuilder();
        StreamFrames f = new StreamFrames();
        f.append(frame("{\"reasoning_content\":\"private\",\"content\":\"ok\"}", null), ui::append);
        String last = frame("{}", "stop");
        f.append(last.substring(0,last.length()-1)
                + ",\"usage\":{\"prompt_tokens\":25,\"completion_tokens\":10,\"prompt_cache_hit_tokens\":8,\"prompt_cache_miss_tokens\":17}}", ui::append);
        assertEquals(8, (int) f.append("[DONE]",ui::append).usage().hit());
        assertEquals("ok",ui.toString());
    }
    @Test public void malformedStreamsNeverYieldResults() {
        StreamFrames duplicate = new StreamFrames();
        duplicate.append(piece(0,"a","{}"),null);
        duplicate.append(piece(1,"a","{}"),null);
        duplicate.append(frame("{}","tool_calls"),null);
        assertThrows(Invalid.class, () -> duplicate.append("[DONE]",null));
        StreamFrames unfinished = new StreamFrames();
        unfinished.append(piece(0,"a","{}"),null);
        assertThrows(Invalid.class, () -> unfinished.append("[DONE]",null));
        StreamFrames blank = new StreamFrames();
        blank.append(frame("{}","stop"),null);
        assertThrows(Invalid.class, () -> blank.append("[DONE]",null));
        assertThrows(Invalid.class, () -> new StreamFrames().append(frame("{}","length"),null));
    }
}
