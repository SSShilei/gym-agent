package com.shilei.gym.coach;

import com.shilei.gym.agent.AgentRunner;
import static com.shilei.gym.coach.WeekProtocol.*;
import static org.junit.Assert.*;
import java.util.*;
import java.util.function.Consumer;
import org.junit.Test;

public class WeekProtocolTest {
    private final Input in = new Input("增肌", "刚开始", "全身", 1, 0,
            Collections.singleton(0), Map.of(0, new Day(30, Set.of("徒手"), null),
            6, new Day(30, Set.of("徒手"), null)),
            Map.of("e01", new Choice("俯卧撑", "徒手", "胸部", "reps")), null);
    private static final String RESPONSE = """
        {"schema":"week.v1","routines":[{"ref":"A","items":[
        {"exercise":"e01","sets":3,"unit":"reps","min":8,"max":10,"restSec":60}]}],
        "days":[{"index":0,"routine":"A"},{"index":6,"rest":true}]}
        """;
    @Test public void exactDayAndChoiceScope() {
        assertEquals(3, parseWeek(in, RESPONSE).get(0).get(0).sets());
        for (String bad : Arrays.asList(RESPONSE.replace("e01", "e02"), RESPONSE.replace("reps", "seconds"),
                RESPONSE.replace(":6,", ":0,"), RESPONSE.replace(":6,", ":1,"),
                RESPONSE.replace(",{\"index\":6,\"rest\":true}", ""),
                RESPONSE.replace("\"rest\":true", "\"rest\":false"), RESPONSE.replace(":8,", ":30,"),
                RESPONSE.replace("\"routine\":\"A\"", "\"routine\":\"B\""),
                RESPONSE.replace("60}", "60,\"weight\":100}"), RESPONSE.substring(0, RESPONSE.length()-3),
                RESPONSE.replace("\"index\":0", "\"index\":0,\"index\":0")))
            assertThrows(AgentRunner.Invalid.class, () -> parseWeek(in, bad));
    }

    @Test public void exclusionsApplyOnlyOnTheirTargetDay() {
        Day unrestricted=new Day(30,Set.of("徒手"),null);
        Day excluded=new Day(30,Set.of("徒手"),null,Set.of("e01"));
        Input weekday=new Input("增肌","刚开始","全身",1,0,Set.of(0),
                Map.of(0,excluded,6,unrestricted),in.choices(),null);
        assertThrows(AgentRunner.Invalid.class,()->parseWeek(weekday,RESPONSE));
        Input weekend=new Input("增肌","刚开始","全身",1,0,Set.of(0),
                Map.of(0,unrestricted,6,excluded),in.choices(),null);
        assertEquals(3,parseWeek(weekend,RESPONSE).get(0).get(0).sets());
    }

    @Test public void splitMustStartWithTheAssignedGroup() {
        Input shoulder = new Input("增肌", "刚开始", "胸、背、肩、腿分日", 1, 0,
                Set.of(0), Map.of(0, new Day(30, Set.of("徒手"), "肩部"),
                6, new Day(30, Set.of("徒手"), null)), in.choices(), null);
        assertThrows(AgentRunner.Invalid.class, () -> parseWeek(shoulder, RESPONSE));
    }

    private static final class Synthetic implements AgentRunner.Model, Ports {
        int calls, spent;
        boolean active = true, revoke;
        @Override public int estimate(AgentRunner.Request r) { return 12; }
        @Override public AgentRunner.Reply complete(AgentRunner.Request r, Runnable guard, Consumer<String> delta) {
            assertFalse(r.tools());
            calls++;
            assertEquals(1, spent);
            if (revoke) active = false;
            return new AgentRunner.Reply(RESPONSE, Collections.emptyList(), null);
        }
        @Override public void cancel() { active = false; }
        @Override public void spending(AgentRunner.Checkpoint cp) { spent = cp.requests; }
        @Override public boolean valid() { return active; }
        @Override public void event(String t) { assertFalse(t.contains("week.v1")); }
    }
    @Test public void consumesOneRequestAndRejectsLateResult() {
        Synthetic model = new Synthetic();
        assertEquals(2, new WeekProtocol(model, "run", in, model).generate().size());
        assertEquals(1, model.calls);
        Synthetic cancelled = new Synthetic();
        cancelled.revoke = true;
        assertThrows(IllegalStateException.class,
                () -> new WeekProtocol(cancelled, "again", in, cancelled).generate());
        assertEquals(1, cancelled.calls);
    }
}
