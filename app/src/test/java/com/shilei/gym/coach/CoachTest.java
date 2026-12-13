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
        StringBuilder deltas=new StringBuilder();
        @Override public boolean valid() { return true; }
        @Override public String recent(String exercise, int days) { recent++; return "8 reps"; }
        @Override public String weight() { weight++; return "99877 g"; }
        @Override public int validate(Plan plan) { validated++; return 80; }
        @Override public void save(String value) {
            checkpoint = value;
            if (value != null && completeTurn == null && parse(value).get("completedRounds").getAsInt() > 0)
                completeTurn = value;
        }
        @Override public void event(String type, String text) {
            if ("answer.delta".equals(type)) deltas.append(text);
        }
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

    @Test public void dialogueUsesOneStreamingReadOnlyRequestWithoutExtraToolsOrBusinessPayload() {
        Host host=new Host();
        Coach.Input in=input(false);
        in.review=true;
        in.dialogue=true;
        in.exercises.clear();
        in.instruction="现在能做三个";
        in.dialogueHistory=List.of(new Coach.DialogueTurn("俯卧撑怎么练？","目前能做几个？"));
        var wire=new DeepSeek("offline","test",new Contract(in,host));
        int[] calls={0};
        Model fake=new Model(){
            @Override public int estimate(Request req) {return wire.estimate(req);}
            @Override public Reply complete(Request req,Runnable check,Consumer<String> delta) {
                calls[0]++;
                assertFalse(req.tools());
                var body=parse(wire.body(req));
                assertFalse(body.has("tools"));
                assertEquals(1500,body.get("max_tokens").getAsInt());
                assertTrue(body.get("stream").getAsBoolean());
                var messages=body.getAsJsonArray("messages");
                assertEquals(4,messages.size());
                assertMessage(messages,0,"system",null);
                assertMessage(messages,1,"user","俯卧撑怎么练？");
                assertMessage(messages,2,"assistant","目前能做几个？");
                assertMessage(messages,3,"user",in.instruction);
                assertFalse(body.toString().contains(in.dataset));
                assertFalse(body.toString().contains(in.day));
                delta.accept("答");
                delta.accept("复");
                return new Reply("答复",List.of(),new Usage(80,2,0,80));
            }
            @Override public void cancel() {}
        };
        var result=new Coach(fake).run(in,host);
        assertEquals("chat",result.kind);
        assertEquals("答复",result.text);
        assertEquals(result.text,host.deltas.toString());
        assertNull(result.plan);
        assertTrue(result.candidates.isEmpty());
        assertEquals(1,result.requests);
        assertEquals(0,result.toolCalls+host.recent+host.validated+host.weight);
        assertEquals(80,result.promptTokens);
        assertEquals(2,result.completionTokens);
        in.allowWeight=true;
        assertThrows(IllegalStateException.class,()->new Coach(fake).run(in,host));
        in.allowWeight=false;
        in.instruction="  ";
        assertThrows(IllegalStateException.class,()->new Coach(fake).run(in,host));
        assertEquals(1,calls[0]);
    }

    @Test public void baselineThreePairWindowLosesItsFirstMessageOnTheFifthRequest() {
        Coach.Input in=input(false);
        in.review=true;
        in.dialogue=true;
        in.exercises.clear();
        var wire=new DeepSeek("offline","test",new Contract(in,new Host()));
        var request=new Request(List.of(),List.of(),false,false,1,0);
        List<Coach.DialogueTurn> history=new ArrayList<>();
        JsonArray previous=null;
        for(int i=0;i<=3;i++) {
            in.instruction="我的问题 "+i;
            in.dialogueHistory=List.copyOf(history);
            var messages=parse(wire.body(request)).getAsJsonArray("messages");
            if(previous!=null) {
                assertEquals(previous.size()+2,messages.size());
                for(int j=0;j<previous.size();j++) assertEquals(previous.get(j),messages.get(j));
                assertMessage(messages,previous.size(),"assistant","教练回答 "+(i-1));
            }
            assertMessage(messages,messages.size()-1,"user",in.instruction);
            history.add(new Coach.DialogueTurn(in.instruction,"教练回答 "+i));
            previous=messages;
        }
        in.dialogueHistory=List.copyOf(history.subList(1,history.size()));
        in.instruction="下一条追问";
        var rolled=parse(wire.body(request)).getAsJsonArray("messages");
        assertEquals(previous.size(),rolled.size());
        assertEquals(previous.get(0),rolled.get(0));
        assertMessage(rolled,1,"user","我的问题 1");
        assertMessage(rolled,rolled.size()-1,"user","下一条追问");
    }
    @Test public void summaryRemainsUserDataAndTheNextTenTurnsShareAnExactPrefix() {
        var in=input(false);
        in.review=true;
        in.dialogue=true;
        in.exercises.clear();
        in.dialogueSummary="本地摘要 · 用户此前说明的条件\n增肌\n每周四天";
        in.dialogueHistory=new ArrayList<>();
        var request=new Request(List.of(),List.of(),false,false,1,0);
        var wire=new DeepSeek("offline","test",new Contract(in,new Host()));
        JsonArray previous=null;
        for(int i=0;i<10;i++) {
            in.instruction="问题 "+i;
            var messages=parse(wire.body(request)).getAsJsonArray("messages");
            assertMessage(messages,1,"user",in.dialogueSummary);
            assertFalse(messages.get(0).toString().contains("每周四天"));
            assertEquals(wire.estimate(request),Coach.estimateDialogue("test",in.instruction,
                    in.dialogueSummary,in.dialogueHistory));
            if(previous!=null) for(int j=0;j<previous.size();j++) assertEquals(previous.get(j),messages.get(j));
            previous=messages;
            in.dialogueHistory.add(new Coach.DialogueTurn(in.instruction,"答复 "+i));
        }
    }

    @Test public void restoredPlanToolsRebuildLegacyCountsButRejectOutOfScopeReferences() {
        var in=input(true);
        in.react=true;
        var contract=new Contract(in,new Host());
        var plan=contract.read(new Call("read","get_day_plan","{}"));
        String summary=plan.conclusion();
        assertTrue(summary.contains("first=squat×1组"));
        // The edit fixture starts with two squats. They must retain distinct entry IDs.
        assertTrue(summary.contains("second=squat×1组"));
        assertFalse(summary.contains("second=press"));
        assertFalse(summary.contains("private name"));
        var saved=new Checkpoint();
        saved.summaries.add("已读取目标日计划，动作数 2");
        contract.recover(saved);
        assertEquals(summary,saved.summaries.get(0));
        saved.summaries.set(0,"已读取目标日计划，动作数 3");
        assertThrows(Invalid.class,()->contract.recover(saved));
        saved.summaries.set(0,"other/30d 8次");
        assertThrows(Invalid.class,()->contract.recover(saved));
        saved.summaries.set(0,"匹配动作 [squat, other]");
        assertThrows(Invalid.class,()->contract.recover(saved));
        saved.summaries.set(0,"授权最近体重 99877 g");
        assertThrows(Invalid.class,()->contract.recover(saved));
    }

    private static void assertMessage(JsonArray messages,int index,String role,String content) {
        var message=messages.get(index).getAsJsonObject();
        assertEquals(role,message.get("role").getAsString());
        if(content!=null) assertEquals(content,message.get("content").getAsString());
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
    @Test public void repeatedLocalProjectionDoesNotGrowReviewMessagesOrSpend() {
        Host host = new Host();
        Coach.Input in=input(false);
        in.review=true;
        in.instruction="概括这次训练的实绩和下一次可关注的事项。";
        in.context="2026-01-01 已完成工作组，重量单位为克。杠铃卧推 8次 TOTAL 60000。";
        var reference=new DeepSeek("","test",new Contract(in,host));
        Request request=new Request(List.of(),List.of(),false,false,1,1000L);
        String baseline=reference.body(request);
        assertEquals(1500,parse(baseline).get("max_tokens").getAsInt());
        assertFalse(parse(baseline).has("tools"));
        int[] sent={0};
        Model fake=new Model() {
            public int estimate(Request r) {return 500;}
            public void cancel() {}
            public Reply complete(Request current,Runnable guard,Consumer<String> delta) {
                sent[0]++;
                assertTrue(baseline.equals(reference.body(current)));
                StreamFrames f=new StreamFrames();
                f.append(frame("{\"content\":\"已核对\",\"reasoning_content\":\"hidden\"}",null),delta);
                f.append(frame("{\"content\":\"\"}",null),delta);
                f.append(frame("{\"content\":\"训练。\"}","stop"),delta);
                f.append("{\"choices\":[],\"usage\":{\"prompt_tokens\":25,\"completion_tokens\":10}}",delta);
                return f.append("[DONE]",delta);
            }
        };
        Coach.Result result=new Coach(fake).run(in,host);
        assertEquals("已核对训练。",result.text);
        assertEquals(25,result.promptTokens);
        assertEquals(10,result.completionTokens);
        assertEquals(0,result.unknownUsage);
        assertEquals(0,result.toolCalls);
        for(int i=0;i<20;i++) {
            in.exercises.get(0).instructions="本地依据 "+i;
            assertTrue(baseline.equals(new DeepSeek("","test",new Contract(in,host)).body(request)));
        }
        assertEquals(1,sent[0]);
        assertEquals(1,result.requests);
    }

    @Test public void simulatedHttpExchangeStaysIdenticalWithTwentyLocalProjections() {
        // Inject a closed transport. Exercise the real HTTP request builder and SSE listener without sockets.
        List<String> requests=new ArrayList<>();
        okhttp3.sse.EventSource.Factory local=(exchange,listener) -> {
            var buffer=new okio.Buffer();
            try { Objects.requireNonNull(exchange.body()).writeTo(buffer); }
            catch(java.io.IOException e) {throw new AssertionError(e);}
            assertEquals("POST",exchange.method());
            requests.add(buffer.readUtf8());
            var source=new okhttp3.sse.EventSource() {
                public okhttp3.Request request() { return exchange; }
                public void cancel() {}
            };
            listener.onEvent(source,null,null,frame("{\"content\":\"同步\",\"reasoning_content\":\"hidden\"}",null));
            listener.onEvent(source,null,null,frame("{\"content\":\"完成\"}","stop"));
            listener.onEvent(source,null,null,"{\"choices\":[],\"usage\":{\"prompt_tokens\":25,\"completion_tokens\":10}}");
            listener.onEvent(source,null,null,"[DONE]");
            return source;
        };
        for(int round=0;round<2;round++) {
            Host host=new Host();
            Coach.Input in=input(false);
            in.review=true;
            in.instruction="概括这次训练的实绩和下一次可关注的事项。";
            in.context="2026-01-01 已完成工作组，重量单位为克。杠铃卧推 8次 TOTAL 60000。";
            var model=new DeepSeek("offline","test",new Contract(in,host),local);
            Coach.Result result=new Coach(model).run(in,host);
            assertEquals(1,result.requests);
            assertEquals(0,result.toolCalls);
            assertEquals(25,result.promptTokens);
            assertEquals(10,result.completionTokens);
            assertEquals(0,result.unknownUsage);
            assertEquals("同步完成",result.text);
            if(round==1) for(int i=0;i<20;i++) {
                in.exercises.get(0).instructions="仅本地展示 "+i;
                String rebuilt=new DeepSeek("offline","test",new Contract(in,host),local)
                        .body(new Request(List.of(),List.of(),false,false,1,1000L));
                assertTrue(requests.get(0).equals(rebuilt));
            }
            assertEquals(round+1,requests.size());
        }
        assertTrue(requests.get(0).equals(requests.get(1)));
        assertFalse(parse(requests.get(0)).has("tools"));
        assertEquals(1500,parse(requests.get(0)).get("max_tokens").getAsInt());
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
