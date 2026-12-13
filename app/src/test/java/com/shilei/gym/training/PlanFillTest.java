package com.shilei.gym.training;

import static org.junit.Assert.*;
import static com.shilei.gym.training.PlanFill.Field.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import org.junit.Test;

public class PlanFillTest {
    private static final String DAY="2026-12-21";
    private final State s=new State();
    private Plan fixture() {
        Plan p=Training.editPlan(s,DAY);
        Entry first=Training.entry(s,"bench-press",3,60000,8,90);
        first.sets.get(1).count=7;
        first.sets.get(2).grams=57500;
        first.slotId="first";
        first.targetScale="RPE";
        first.targetHalf=15;
        first.sets.add(0,Training.target(20000,8,30,true));
        p.entries.add(first);
        p.entries.add(Training.entry(s,"bench-press",1,40000,6,60));
        return Training.applyPlan(s,p);
    }
    private Entry first() { return s.plan(DAY).entries.get(0); }
    private PlanFill.Draft draft() {
        return new PlanFill.Draft(s,s.plan(DAY),first().id);
    }
    private void commit(PlanFill.Preview p) { p.apply(s); s.version++; }

    @Test public void fillOnlyEditedColumnAndUndoOneCommit() {
        Entry old=fixture().entries.get(0);
        var rest=draft();
        rest.fill(REST,120);
        commit(rest.preview());
        assertEquals(7,(int)first().sets.get(2).count);
        assertEquals(57500,(int)first().sets.get(3).grams);
        var weight=draft();
        weight.fill(WEIGHT,62500);
        commit(weight.preview());
        assertEquals(7,(int)first().sets.get(2).count);
        assertEquals("first",first().slotId);
        assertEquals(15,(int)first().targetHalf);
        var count=draft();
        count.fill(COUNT,8);
        var preview=count.preview();
        commit(preview);
        for(int i=1;i<=3;i++){
            SetRow row=first().sets.get(i);
            assertEquals(old.sets.get(i).id,row.id);
            assertEquals(62500,(int)row.grams);
            assertEquals(120,row.restSeconds);
            assertEquals(8,(int)row.count);
        }
        assertEquals(30,first().sets.get(0).restSeconds);
        assertEquals(60,s.plan(DAY).entries.get(1).sets.get(0).restSeconds);
        preview.undo(s);
        assertEquals(7,(int)first().sets.get(2).count);
        assertThrows(IllegalArgumentException.class,() -> preview.undo(s));
    }
    @Test public void importedRangeTracksOnlyFinalExplicitCountAndUndoRestoresIt() {
        Plan p=fixture();
        SetRow row=first().sets.get(1);
        row.minCount=8;
        row.maxCount=10;
        var initial=Training.estimateSeconds(s,p);
        var d=draft();
        d.edit(row.id,COUNT,20);
        var larger=d.preview();
        assertEquals(initial+10*Training.profile(s).secondsPerRep,larger.seconds);
        assertEquals(10,(int)row.maxCount);
        d.edit(row.id,COUNT,6);
        var lower=d.preview().result().entries.get(0).sets.get(1);
        assertEquals(6,(int)lower.minCount);
        assertEquals(10,(int)lower.maxCount);
        d.fill(COUNT,9);
        var within=d.preview().result().entries.get(0).sets.get(1);
        assertEquals(8,(int)within.minCount);
        assertEquals(10,(int)within.maxCount);
        var onlyRest=draft();
        onlyRest.fill(REST,120);
        var untouched=onlyRest.preview().result().entries.get(0).sets.get(1);
        assertEquals(8,(int)untouched.minCount);
        assertEquals(10,(int)untouched.maxCount);
        commit(larger);
        assertEquals(20,(int)first().sets.get(1).maxCount);
        larger.undo(s);
        assertEquals(10,(int)first().sets.get(1).maxCount);
    }

    @Test public void dailyRestExcludesWarmupSupersetsAndDropSeries() {
        Plan p=fixture();
        first().sets.get(2).dropId=first().sets.get(3).dropId="d";
        p.entries.get(1).supersetId="pair";
        var preview=PlanFill.rest(s,p,0);
        assertEquals(1,preview.rows);
        assertEquals(1,preview.entries);
        commit(preview);
        assertEquals(0,first().sets.get(1).restSeconds);
        assertEquals(90,first().sets.get(2).restSeconds);
        assertEquals(60,s.plan(DAY).entries.get(1).sets.get(0).restSeconds);
        var resize=draft();
        resize.resize(1);
        var smaller=resize.preview();
        assertEquals(1,smaller.removed.size());
        commit(smaller);
        assertEquals(2,first().sets.size());
        assertFalse(preview.canUndo(s));
    }
    @Test public void replayChangedRevisionOldDatasetAndStaleUndoNeverWrite() {
        Plan p=fixture();
        var preview=PlanFill.rest(s,p,180);
        first().sets.get(2).revision++;
        assertThrows(IllegalArgumentException.class,()->preview.apply(s));
        var next=PlanFill.rest(s,p,180);
        commit(next);
        assertThrows(IllegalArgumentException.class,()->next.apply(s));
        s.version++;
        assertThrows(IllegalArgumentException.class,()->next.undo(s));
        s.version--;
        s.dataset="replaced";
        assertThrows(IllegalArgumentException.class,()->next.undo(s));
        assertEquals(180,first().sets.get(2).restSeconds);
    }
    @Test public void resizeAndIndividualOverridesPreserveIdentityAndManualWarmups() {
        fixture();
        first().warmupEnabled=true;
        var d=draft();
        String old=first().sets.get(2).id;
        d.resize(4);
        d.fill(COUNT,10);
        d.edit(old,COUNT,7);
        assertThrows(IllegalArgumentException.class,()->d.fill(WEIGHT,63250));
        d.fill(WEIGHT,62500);
        var preview=d.preview();
        assertTrue(preview.warmupsChanged);
        commit(preview);
        assertEquals(4,PlanFill.groupCount(first()));
        assertEquals(7,(int)State.require(first().sets,old).count);
        assertEquals(20000,(int)first().sets.get(0).grams);
        assertTrue(first().sets.get(0).edited);
    }
    @Test public void reversingResizeBeforeCommitRestoresOriginalRowsAndDrops() {
        fixture();
        first().sets.get(2).dropId=first().sets.get(3).dropId="drops";
        var draft=draft();
        draft.resize(1);
        assertEquals(1,draft.preview().rows);
        draft.resize(2);
        assertEquals(0,draft.preview().rows);
        assertEquals(first().sets.get(3).id,draft.snapshot().sets.get(3).id);
        assertEquals(57500,(int)draft.snapshot().sets.get(3).grams);
    }

    @Test public void unknownAndZeroOnExtraLoadRemainDistinct() {
        Plan p=Training.editPlan(s,DAY);
        p.entries.add(Training.entry(s,"pull-up",2,2500,6,0));
        Training.applyPlan(s,p);
        var d=draft();
        d.fill(WEIGHT,0);
        d.edit(first().sets.get(1).id,WEIGHT,null);
        commit(d.preview());
        assertEquals(0,(int)first().sets.get(0).grams);
        assertNull(first().sets.get(1).grams);
    }

    @Test public void futureCopyDoesNotLinkOrConsumeRotation() {
        Plan source=fixture();
        source.scheduleId="cycle";
        source.rotationSlotId="B";
        Plan copy=PlanFill.copyToday(s,source,"2026-12-20");
        assertNull(copy.scheduleId);
        assertNull(copy.rotationSlotId);
        assertNotEquals(source.entries.get(0).id,copy.entries.get(0).id);
        assertEquals("B",source.rotationSlotId);
        assertEquals(1,s.plans.size());
    }
}
