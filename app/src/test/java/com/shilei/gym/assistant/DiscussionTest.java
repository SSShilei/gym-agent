package com.shilei.gym.assistant;

import com.shilei.gym.data.State;
import static com.shilei.gym.data.Models.*;
import static org.junit.Assert.*;
import org.junit.Test;
import java.time.LocalDate;

public class DiscussionTest {
    @Test public void reviewNeverSubstitutesTheLatestSession() {
        State s=new State();
        Session w=workout(s,7);
        workout(s,99);
        var ref=Discussion.review(s,w.id,1);
        String answer=ref.answer(s,1,"那下次呢？");
        assertTrue(answer,answer.contains("7 次"));
        assertFalse(answer.contains("99"));
        assertNull(ref.answer(s,1,"如何热身？"));
        assertTrue(ref.answer(s,2,"下次呢").contains("变化"));
        w.revision++;
        assertTrue(ref.answer(s,1,"下次呢").contains("变化"));
        s.sessions.remove(w);
        assertTrue(ref.answer(s,1,"下次呢").contains("变化"));
    }
    @Test public void dropSegmentsCountOnceAndKeepLoadBasis() {
        State s=new State();
        Session w=workout(s,6);
        Entry e=w.entries.get(0);
        e.load=Load.EACH;
        SetRow last=e.sets.get(0);
        last.dropId="same";
        last.actualGrams=12000;
        e.sets.add(last);
        String answer=Discussion.review(s,w.id,1).answer(s,1,"那下次呢？");
        assertTrue(answer,answer.contains("1 个工作组中，1 组"));
        assertTrue(answer,answer.contains("单手12 kg"));
    }
    private Session workout(State s,int reps) {
        Session w=new Session();
        w.phase=Phase.COMPLETED;
        w.day=LocalDate.now().toString();
        Entry e=new Entry();
        e.name="卧推";
        SetRow r=new SetRow();
        r.count=8;
        r.actualCount=reps;
        r.status=Status.DONE;
        e.sets.add(r);
        w.entries.add(e);
        s.sessions.add(w);
        return w;
    }
    @Test public void repliesKeepTheThread() {
        for(String q:new String[]{"今天只有半小时","今天练30分钟","今天只有30分钟","第二个","上次训练","四周","一周"})
            assertNull(q,CoachFragment.intent(q,true));
        assertEquals("week",CoachFragment.intent("帮我安排一周增肌训练，每周四天",true));
        assertEquals("review",CoachFragment.intent("复盘上次训练",true));
    }
}
