package com.shilei.gym.assistant;

import static com.shilei.gym.agent.WeekSurvey.Key.*;
import static com.shilei.gym.assistant.WeekFollowUp.*;
import static com.shilei.gym.assistant.WeekFollowUp.Kind.*;
import static org.junit.Assert.*;
import com.shilei.gym.agent.WeekSurvey;
import com.shilei.gym.agent.WeekSurvey.Answer;
import com.shilei.gym.assistant.WeekPlanner.Draft;
import com.shilei.gym.data.State;
import java.time.*;
import java.util.*;
import org.junit.Test;

public class WeekFollowUpTest {
    // Fixed before implementing the follow-up router. Unrelated questions must reach read-only chat.
    @Test public void weeklyIntentReplay() {
        Map<String, Kind> samples = new LinkedHashMap<>();
        samples.put("周三只有 30 分钟", TIME);
        samples.put("那我只有 30 分钟呢？", TIME);
        samples.put("30分钟", TIME);
        samples.put("把第二个动作换成哑铃", REPLACE);
        samples.put("周三第 2 项换成哑铃", REPLACE);
        samples.put("那换一个呢？", REPLACE);
        samples.put("第二个吧", PICK);
        samples.put("就第一个", PICK);
        samples.put("周五也一样", REPEAT);
        samples.put("周五同样调整", REPEAT);
        samples.put("为什么这么安排？", WHY);
        samples.put("为什么放最后？", WHY);
        samples.put("还是之前那个好", PREVIOUS);
        samples.put("再少一点", LESS);
        samples.put("周一俯卧撑改成 4 组", INPUT);
        samples.put("周三休息改成 90 秒", INPUT);
        samples.put("周三和周五交换", SWAP);
        samples.put("安排一周", OTHER);
        samples.put("上次训练完成得怎么样？", OTHER);
        samples.put("为什么周三只有 30 分钟？", OTHER);
        samples.put("周三要不要把第一个动作换成哑铃？", OTHER);
        samples.put("如果每天只有 30 分钟可以增肌吗？", OTHER);
        samples.put("周三第2项改成8次合理吗", OTHER);
        samples.put("不要把第二个动作换成哑铃", OTHER);
        samples.put("周三第1项改成4组每组8次", OTHER);
        samples.forEach((input, expected) -> assertEquals(input, expected, parse(input).kind()));
        assertEquals(2, parse("周三只有 30 分钟").day());
        assertEquals(30, parse("周三只有 30 分钟").number());
        assertEquals(2, parse("第二个吧").number());
        assertEquals(1, parse("就第一个").number());
        assertEquals(4, parse("周五也一样").day());
    }

    private final State state = new State();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-28T01:00:00Z"), ZoneOffset.UTC);
    private WeekPlanner planner(boolean limitFriday) {
        Answer days = new Answer(AVAILABILITY, "2");
        days.days.addAll(List.of(2, 4));
        Answer equipment = new Answer(EQUIPMENT);
        equipment.items.addAll(List.of("徒手", "哑铃"));
        if (limitFriday) equipment.overrides.put(4, "徒手");
        return new WeekPlanner(state, new WeekSurvey(List.of(
                new Answer(WEEK, "2026-12-28"), new Answer(GOAL, "增肌"),
                new Answer(EXPERIENCE, "规律训练"), days, new Answer(DURATION, "45"), equipment,
                new Answer(STYLE, "全身"), new Answer(EXCLUSIONS))), clock);
    }
    private Draft draft(WeekPlanner p) {
        Draft d = p.blank(1, clock.getZone().getId());
        for (int i : List.of(2, 4)) {
            d.plans[i] = p.newPlan(i);
            for (int n = 0; n < 2; n++)
                d.plans[i].entries.add(p.entry(i, "push-up", 3, 8, 10, 60, null));
        }
        p.validate(d);
        return d;
    }

    @Test public void orderedChoicesAndCrossDayRepeatAreDetachedUntilConfirmation() {
        var p = planner(false);
        Draft d = draft(p);
        Draft shorter = time(p, d, 2, 30);
        assertTrue(d.minutes.isEmpty());
        assertEquals(30, p.limit(shorter, 2));
        assertEquals(45, p.limit(shorter, 4));
        var options = choices(p, shorter, 2, parse("把第二个动作换成哑铃"), null);
        assertEquals(d.plans[2].entries.get(1).id, options.entryId());
        assertTrue(options.ids().size() >= 2);
        String chosen = options.ids().get(0);
        Draft replacement = pick(p, shorter, options, 1);
        assertEquals("push-up", replacement.plans[2].entries.get(0).exerciseId);
        assertEquals(chosen, replacement.plans[2].entries.get(1).exerciseId);
        assertEquals(options.entryId(), replacement.plans[2].entries.get(1).id);
        assertEquals("push-up", replacement.plans[4].entries.get(1).exerciseId);
        Draft repeated = repeat(p, shorter, replacement, 2, 4);
        assertEquals(chosen, repeated.plans[4].entries.get(1).exerciseId);
        assertEquals(d.plans[4].entries.get(1).id, repeated.plans[4].entries.get(1).id);
        assertEquals("push-up", d.plans[2].entries.get(1).exerciseId);
        assertTrue(state.plans.isEmpty());
    }

    @Test public void staleChoicesUnclearTargetAndInvalidDestinationRejectWholeOperation() {
        var p = planner(true);
        Draft d = draft(p);
        assertThrows(IllegalArgumentException.class, () -> choices(p, d, 2, parse("那换一个呢？"), null));
        var options = choices(p, d, 2, parse("把第二个动作换成哑铃"), null);
        Draft changed = pick(p, d, options, 2);
        assertEquals(options.ids().get(1), changed.plans[2].entries.get(1).exerciseId);
        assertThrows(IllegalArgumentException.class, () -> pick(p, changed, options, 1));
        assertThrows(IllegalArgumentException.class, () -> repeat(p, d, changed, 2, 4));
        assertThrows(IllegalArgumentException.class, () -> time(p, d, 2, 1));
        state.startedDays.add(p.day(4));
        assertThrows(IllegalArgumentException.class, () -> time(p, d, 4, 30));
        assertTrue(d.minutes.isEmpty());
        assertTrue(state.plans.isEmpty());
    }

    private WeekSessions.View session(WeekPlanner p,Draft d,long revision) {
        WeekSessions.Header header = new WeekSessions.Header();
        header.status = "待确认";
        header.current = d.id;
        return new WeekSessions.View(state.dataset,"synthetic",revision,header,p.survey,d,
                List.of(),List.of(d),0,0);
    }

    @Test public void batchCreatesOneChildAndCannotBeReplayedAfterChanges() {
        WeekPlanner p = planner(false);
        Draft d = draft(p);
        var v = session(p,d,1);
        var topic = new WeekTopic();
        topic.bind(v);
        Draft timed = time(p,d,2,30);
        topic.stage(d,timed,2,null);
        var options = choices(p,timed,2,parse("把第二个动作换成哑铃"),null);
        Draft swapped = pick(p,timed,options,1);
        topic.stage(d,swapped,2,options.entryId());
        Draft repeated = repeat(p,topic.parent(v),topic.current(d),topic.day,4);
        topic.stage(d,repeated,4,null);
        Draft result = topic.confirmation(v,p);
        assertEquals(d.id,result.parentId);
        assertEquals(d.preview+1,result.preview);
        assertNotEquals(d.commitId,result.commitId);
        assertEquals(30,p.limit(result,2));
        assertEquals(45,p.limit(result,4));
        for(int i : List.of(2,4)) {
            assertEquals(options.ids().get(0),result.plans[i].entries.get(1).exerciseId);
            assertEquals("push-up",d.plans[i].entries.get(1).exerciseId);
        }
        assertThrows(IllegalArgumentException.class,()->topic.confirmation(session(p,d,2),p));
        state.startedDays.add(p.day(4));
        assertThrows(IllegalArgumentException.class,()->topic.confirmation(v,p));
        assertTrue(state.plans.isEmpty());
        topic.bind(session(p,d,2));
        assertNull(topic.proposed);
        assertTrue(topic.touched.isEmpty());
        assertEquals(-1,topic.day);
    }

    @Test public void durationFitsByRemovingOnlyTrailingOrdinaryGroups() {
        var p=planner(false);
        var d=draft(p);
        Draft result=time(p,d,2,5);
        assertTrue(p.seconds(result,2)<=300);
        assertEquals(2,result.plans[2].entries.size());
        for(int i=0;i<2;i++) {
            var original=d.plans[2].entries.get(i);
            var edited=result.plans[2].entries.get(i);
            assertEquals(3,original.sets.size());
            assertEquals(2,edited.sets.size());
            assertEquals(original.sets.get(0).id,edited.sets.get(0).id);
        }
        assertEquals(3,result.plans[4].entries.get(0).sets.size());
    }

    @Test public void discussionDoesNotSurviveDatasetChangesArchiveAndAuthorizationChanges() {
        var p = planner(false);
        Draft d = draft(p);
        var v = session(p,d,3);
        var topic = new WeekTopic();
        topic.bind(v);
        topic.choices=choices(p,d,2,parse("把第二个动作换成哑铃"),null);
        state.dataset="replacement";
        var next=session(p,d,3);
        assertThrows(IllegalArgumentException.class,()->topic.require(next));
        topic.bind(next);
        assertNull(topic.choices);
        topic.focus(2,d.plans[2].entries.get(1).id);
        d.consent++;
        assertThrows(IllegalArgumentException.class,()->topic.require(next));
        topic.bind(next);
        assertNull(topic.entryId);
        next.header().archived=true;
        assertThrows(IllegalArgumentException.class,()->topic.require(next));
    }
}
