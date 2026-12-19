package com.shilei.gym.training;

import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import java.time.*;
import java.util.*;
import org.junit.Test;
import static com.shilei.gym.training.LocalChanges.*;
import static com.shilei.gym.training.Training.*;
import static org.junit.Assert.*;

public class LocalChangesTest {
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"),ZoneOffset.UTC);
    private final State state = new State();
    private final String today = "2026-12-14";

    private Plan fixture() {
        var past = editPlan(state,"2026-12-13");
        Plan target = editPlan(state,today);
        for (int i=0;i<3;i++) {
            var a = entry(state,"bench-press",1,60000,8,90);
            var b = entry(state,"bench-press",1,60000,8,90);
            a.slotId = b.slotId = Models.id();
            b.progression = "linear";
            past.entries.add(a);
            target.entries.add(b);
        }
        var time = new Time(NOW.millis()-86400000L,10,1,"UTC");
        var w = start(state,applyPlan(state,past),time);
        for(int i=0;i<3;i++) complete(state,w.id,w.focusSetId,60000,8,time);
        finish(state,w.id,false,time);
        return applyPlan(state,target);
    }

    @Test public void twoOfThreeByEntryAndHistoricalReceiptOnly() {
        Plan before = fixture();
        Preview p = preview(state,today,0,NOW);
        assertEquals(3,p.changes().size());
        var ids = Set.of(before.entries.get(0).id,before.entries.get(2).id);
        assertThrows(IllegalArgumentException.class, () -> decide(state,p,Set.of(),false,"none",NOW));
        assertThrows(IllegalArgumentException.class, () -> decide(state,p,Set.of("missing"),false,"bad",NOW));
        for(int n=0;n<20;n++) assertEquals(p,preview(state,today,0,NOW));
        decide(state,p,ids,false,"accepted",NOW);
        assertEquals(List.of(62500,60000,62500),state.plan(today).entries.stream()
                .map(e->e.sets.stream().filter(r->!r.warmup).findFirst().orElseThrow().grams).collect(java.util.stream.Collectors.toList()));
        assertTrue(receipt(state,state.local(KIND,"accepted")).decisions().get(1).contains("未采用"));
        assertThrows(IllegalArgumentException.class, () -> decide(state,p,ids,false,"old",NOW));
        state.sessions.get(0).revision++;
        assertNull(receipt(state,state.local(KIND,"accepted")));
    }

    @Test public void staleEvidenceAndChangedDatesNeverWrite() {
        fixture();
        Preview p = preview(state,today,0,NOW);
        assertThrows(IllegalArgumentException.class, () -> decide(state,p,Set.of(),true,"stale",
                NOW.withZone(ZoneId.of("Asia/Shanghai"))));
        assertThrows(IllegalArgumentException.class, () -> decide(state,p,Set.of(),true,"tomorrow",
                Clock.offset(NOW,Duration.ofDays(1))));
        state.sessions.get(0).revision++;
        assertThrows(IllegalArgumentException.class, () -> decide(state,p,Set.of(),true,"old",NOW));
        assertNull(state.local(KIND,"old"));
        decide(state,preview(state,today,0,NOW),Set.of(),true,"no",NOW);
        assertTrue(receipt(state,state.local(KIND,"no")).declined());
        assertEquals(1,state.plan(today).revision);
    }

    @Test public void localDurationCannotDropWarmupOrPartiallyApply() {
        Plan plan = editPlan(state,today);
        var a = entry(state,"bench-press",5,60000,8,120);
        a.sets.add(0,target(20000,8,20,true));
        String id = a.sets.get(0).id;
        plan.entries.add(a);
        plan.entries.add(entry(state,"push-up",4,null,10,120));
        applyPlan(state,plan);
        var p = preview(state,today,6,NOW);
        assertTrue(p.after() <= 360 && p.before() > 360);
        assertEquals(2,p.changes().size());
        assertThrows(IllegalArgumentException.class, () -> decide(state,p,Set.of(a.id),false,"part",NOW));
        assertThrows(IllegalArgumentException.class, () -> preview(state,today,1,NOW));
        assertEquals(6,state.plan(today).entries.get(0).sets.size());
        decide(state,p,Set.of(a.id,plan.entries.get(1).id),false,"short",NOW);
        assertEquals(id,state.plan(today).entries.get(0).sets.get(0).id);
        assertEquals(2,state.plan(today).entries.size());
        assertEquals(p.after(),estimateSeconds(state,state.plan(today)));
    }

    @Test public void disabledWarmupsAndVenueRevisionAreHonoredEvenForAnUnboundPlan() {
        Plan plan = editPlan(state,today);
        Entry e = entry(state,"bench-press",4,null,10,120);
        e.warmupEnabled = false;
        plan.entries.add(e);
        applyPlan(state,plan);
        assertEquals(estimateSeconds(state,plan),coachSeconds(state,plan));
        Venue venue = new Venue();
        venue.active = true;
        state.venues.add(venue);
        var p = preview(state,today,6,NOW);
        assertEquals(1,p.changes().size());
        venue.revision++;
        assertThrows(IllegalArgumentException.class,() -> decide(state,p,Set.of(e.id),false,"old",NOW));
        assertNull(state.local(KIND,"old"));
        assertEquals(4,state.plan(today).entries.get(0).sets.size());
    }
}
