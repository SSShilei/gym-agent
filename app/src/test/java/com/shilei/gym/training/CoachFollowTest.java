package com.shilei.gym.training;

import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import org.junit.Test;
import java.time.*;
import java.util.*;
import static com.shilei.gym.training.CoachFollow.*;
import static com.shilei.gym.training.Training.*;
import static org.junit.Assert.*;

public class CoachFollowTest {
    private static final Clock MON = Clock.fixed(Instant.parse("2026-12-14T10:00:00Z"),ZoneOffset.UTC);
    private static final Clock WED = Clock.offset(MON,Duration.ofDays(2));
    private static final Clock NEXT = Clock.offset(MON,Duration.ofDays(7));
    private static final String DAY = "2026-12-16", AFTER = "2026-12-23";
    private final State s = new State();

    private Plan plan(String day,int rest) {
        Plan p = editPlan(s,day);
        p.entries.add(entry(s,"bench-press",3,60000,10,rest));
        p.entries.add(entry(s,"cable-row",3,20000,10,rest));
        p.entries.add(entry(s,"lateral-raise",3,5000,10,rest));
        p.entries.add(entry(s,"dumbbell-curl",3,8000,10,rest));
        return applyPlan(s,p);
    }

    private Preview issue(boolean follow) {
        plan(DAY,155);
        Preview p = preview(s,DAY,30,List.of(),List.of(),MON);
        apply(s,p,follow,MON);
        return p;
    }

    private Session completeWednesday(boolean skipLast) {
        Time start = new Time(WED.millis(),100,1,"UTC");
        Session w = start(s,s.plan(DAY),start);
        for (Entry e : w.entries) for (SetRow r : e.sets) {
            if (skipLast && e == w.entries.get(3)) continue;
            complete(s,w.id,r.id,r.grams,r.count,start);
        }
        return finish(s,w.id,skipLast,new Time(start.wall()+28*60000L,100+28*60000L,1,"UTC"));
    }

    @Test public void mondayToNextWeekWithDifferentPlanAndIndependentConfirmation() {
        Plan next = plan(AFTER,140);
        Preview p = issue(true);
        assertEquals(2,s.plan(DAY).revision);
        assertEquals(3,PlanFill.groupCount(p.plan().entries.get(0)));
        assertEquals(2,PlanFill.groupCount(p.plan().entries.get(2)));
        assertEquals(2,PlanFill.groupCount(p.plan().entries.get(3)));
        assertTrue(p.summary().contains("29 分钟"));
        assertFalse(reviews(s,MON).get(0).ready());
        apply(s,p,true,MON);
        assertEquals(2,s.plan(DAY).revision);
        assertEquals(1,reviews(s,MON).size());
        Session w = completeWednesday(false);
        assertTrue(reviewsFor(s,AFTER,NEXT).isEmpty());
        var report = reviewsFor(s,DAY,NEXT).get(0);
        assertTrue(report.summary().contains("28 分钟"));
        assertFalse(report.canRetry());
        Review r = reviews(s,NEXT).get(0);
        assertEquals(w.id,r.sessionId());
        assertTrue(r.summary(),r.summary().contains("28 分钟，在时间内"));
        assertTrue(r.summary().contains("3/3"));
        assertTrue(r.summary().contains("按约定"));
        assertTrue(r.canRetry());
        Preview again = retry(s,r.id(),NEXT);
        assertEquals(AFTER,again.day());
        assertEquals(3,again.plan().entries.get(2).sets.size());
        assertEquals(2,again.plan().entries.get(3).sets.size());
        assertEquals(3,next.entries.get(3).sets.size());
        assertSame(next,s.plan(AFTER));
        apply(s,again,false,NEXT);
        assertTrue(reviews(s,NEXT).isEmpty());
        assertEquals(2,s.plan(AFTER).revision);
        assertEquals(10,com.shilei.gym.stats.TrainingStats.completedGroups(w));
    }

    @Test public void pausedWatchHidesEvidenceAndResumesWithoutExtendingExpiry() {
        plan(AFTER,140);
        var p=issue(true);
        pause(s,p.id(),true,MON);
        completeWednesday(false);
        assertEquals(DAY,paused(s,NEXT).get(p.id()));
        assertTrue(receipt(s,p.id()).contains("已暂停"));
        assertTrue(reviewsFor(s,DAY,WED).isEmpty());
        assertTrue(reviews(s,NEXT).isEmpty());
        assertThrows(IllegalArgumentException.class,()->retry(s,p.id(),NEXT));
        pause(s,p.id(),false,NEXT);
        assertTrue(reviews(s,NEXT).get(0).canRetry());
        assertTrue(reviews(s,Clock.offset(NEXT,Duration.ofDays(7))).isEmpty());
    }

    @Test public void ambiguousTrialNeedsExplicitMatchAndFeedbackNeverMovesBetweenSessions() {
        var trial=issue(true);
        Session first=completeWednesday(false);
        Session second=completeWednesday(true);
        String id=trial.id();
        assertFalse(reviews(s,NEXT).get(0).ready());
        assertEquals(2,choices(s,id,NEXT).size());
        assertThrows(IllegalArgumentException.class,()->associate(s,id,"unrelated",NEXT));
        associate(s,id,first.id,NEXT);
        feedback(s,id,"太赶");
        assertTrue(reviews(s,NEXT).get(0).summary().contains("太赶"));
        s.sessions.remove(first);
        assertFalse(reviews(s,NEXT).get(0).ready());
        associate(s,id,second.id,NEXT);
        assertFalse(reviews(s,NEXT).get(0).summary().contains("太赶"));
        assertTrue(reviews(s,NEXT).get(0).summary().contains("未完整执行"));
        pause(s,id,true,NEXT);
        assertTrue(choices(s,id,NEXT).isEmpty());
    }

    @Test public void onlyObserveCarriesTheFocusAndLimitButNeverTheUnacceptedEdits() {
        Plan original = plan(DAY,155);
        plan(AFTER,140);
        String id = original.entries.get(2).id;
        Preview proposal = preview(s,DAY,30,List.of(new Edit(id,1,5,45)),List.of(id),MON);
        Preview watch = observe(s,proposal,MON);
        assertNotEquals(proposal.id(),watch.id());
        assertEquals(watch.id(),observe(s,proposal,MON).id());
        assertTrue(proposal.changed());
        assertFalse(watch.changed());
        assertEquals(30,watch.minutes());
        assertEquals(List.of(id),watch.keep());
        assertTrue(watch.edits().isEmpty());
        assertTrue(watch.summary().contains("预计超出观察目标"));
        assertFalse(watch.summary().contains("原计划已符合"));
        assertEquals(3,PlanFill.groupCount(watch.plan().entries.get(2)));
        watch.plan().entries.clear();
        assertSame(original,s.plan(DAY));
        assertTrue(s.local.isEmpty());
        assertThrows(IllegalArgumentException.class,()->apply(s,watch,false,MON));
        apply(s,watch,true,MON);
        apply(s,watch,true,MON);
        assertNull(s.local(RECEIPT,proposal.id()));
        assertTrue(receipt(s,watch.id()).contains("仅观察原计划"));
        assertSame(original,s.plan(DAY));
        assertEquals(1,original.revision);
        assertEquals(1,reviews(s,MON).size());
        assertTrue(reviews(s,MON).get(0).summary().contains("3 组"));
        completeWednesday(false);
        Review result = reviews(s,NEXT).get(0);
        assertTrue(result.summary().contains("3/3"));
        assertTrue(result.summary().contains("按约定"));
        assertTrue(result.summary().contains("仅观察原计划"));
        assertFalse(result.summary().contains("实际休息"));
        assertFalse(result.canRetry());
        assertThrows(IllegalArgumentException.class,()->retry(s,watch.id(),NEXT));
    }

    @Test public void reviewFactsUseVerifiedEvidenceAndIgnoreRenderedTextOrForgedRetryFlags() {
        plan(AFTER,140);
        var applied=issue(true);
        Session w=completeWednesday(false);
        Review r=reviews(s,NEXT).get(0);
        var reference=new Review(r.id(),r.day(),"伪造 1 分钟",true,r.minutes(),w.id,r.nextDay(),true);
        assertEquals(new ReviewFacts(30,1680,true),reviewFacts(s,reference,NEXT));
        assertNull(reviewFacts(s,new Review(r.id(),r.day(),"",true,r.minutes(),"other",r.nextDay(),true),NEXT));
        assertNull(reviewFacts(s,new Review(r.id(),r.day(),"",true,15,w.id,r.nextDay(),true),NEXT));
        assertNull(reviewFacts(s,reference,Clock.offset(NEXT,Duration.ofDays(7))));
        pause(s,applied.id(),true,NEXT);
        assertNull(reviewFacts(s,reference,NEXT));
        pause(s,applied.id(),false,NEXT);
        feedback(s,applied.id(),"太赶");
        assertNull(reviewFacts(s,reference,NEXT));
        stop(s,applied.id());
        assertNull(reviewFacts(s,reference,NEXT));
    }

    @Test public void observationIsBoundToOriginalDatasetClockVenuePlanAndUnstartedDate() {
        Plan original = plan(DAY,155);
        Preview proposal = preview(s,DAY,30,List.of(),List.of(),MON);
        assertThrows(IllegalArgumentException.class,()->observe(s,proposal,WED));
        assertThrows(IllegalArgumentException.class,()->observe(s,proposal,MON.withZone(ZoneOffset.ofHours(8))));
        String dataset=s.dataset;
        s.dataset="restored";
        assertThrows(IllegalArgumentException.class,()->observe(s,proposal,MON));
        s.dataset=dataset;
        Venue other = new Venue();
        other.active = true;
        s.venues.add(other);
        assertThrows(IllegalArgumentException.class,()->observe(s,proposal,MON));
        s.venues.clear();
        Preview watch=observe(s,proposal,MON);
        original.revision++;
        assertThrows(IllegalArgumentException.class,()->observe(s,proposal,MON));
        assertThrows(IllegalArgumentException.class,()->apply(s,watch,true,MON));
        original.revision--;
        s.startedDays.add(DAY);
        assertThrows(IllegalArgumentException.class,()->observe(s,proposal,MON));
        assertThrows(IllegalArgumentException.class,()->apply(s,watch,true,MON));
        assertThrows(IllegalArgumentException.class,()->LocalChanges.preview(s,DAY,30,MON));
        assertTrue(s.local.isEmpty());
    }

    @Test public void sameDayReplacesOneWatchAndAStaleReplayNeverReopensIt() {
        plan(DAY,155);
        var proposal = preview(s,DAY,30,List.of(),List.of(),MON);
        var observer = observe(s,proposal,MON);
        apply(s,observer,true,MON);
        Preview replacement = preview(s,DAY,31,List.of(),List.of(),MON);
        assertTrue(replacement.summary().contains("旧复查"));
        apply(s,replacement,true,MON);
        apply(s,observer,true,MON);
        assertEquals(1,reviews(s,MON).size());
        assertEquals(replacement.id(),reviews(s,MON).get(0).id());
        assertTrue(receipt(s,observer.id()).contains("复查已结束"));
        String first = s.plan(DAY).entries.get(0).id;
        Preview onlyChange=preview(s,DAY,0,List.of(new Edit(first,null,9,null)),List.of(),MON);
        apply(s,onlyChange,false,MON);
        assertTrue(reviews(s,MON).isEmpty());
        assertTrue(receipt(s,replacement.id()).contains("复查已结束"));
    }

    @Test public void onlyChangeAndUndoNeverCreateFollowUp() {
        Preview p = issue(false);
        assertTrue(reviews(s,MON).isEmpty());
        assertTrue(receipt(s,p.id()).contains("3 → 2 组"));
        assertFalse(receipt(s,p.id()).contains("复查重点"));
        assertThrows(IllegalArgumentException.class, () -> apply(s,p,true,MON));
        undo(s,p,MON);
        assertEquals(3,s.plan(DAY).entries.get(3).sets.size());
        apply(s,p,false,MON);
        assertEquals(3,s.plan(DAY).revision);
        assertTrue(reviews(s,MON).isEmpty());
    }

    @Test public void successfulTrialDoesNotOfferAnImpossibleOrAmbiguousNextDate() {
        Plan next = plan(AFTER,450);
        Preview p = issue(true);
        assertTrue(receipt(s,p.id()).contains("复查重点"));
        completeWednesday(false);
        Review r = reviews(s,NEXT).get(0);
        assertFalse(r.canRetry());
        assertTrue(r.summary().contains("超时"));
        next.entries.add(entry(s,"bench-press",3,50000,8,60));
        r = reviews(s,NEXT).get(0);
        assertFalse(r.canRetry());
        assertTrue(r.summary().contains("不唯一"));
    }

    @Test public void editsShowAndPersistAutomaticWarmupDifferences() {
        Plan day = plan(DAY,90);
        Entry first = day.entries.get(0);
        warmup(s,first);
        Preview change = preview(s,DAY,0,List.of(new Edit(first.id,null,5,null)),List.of(),MON);
        assertTrue(change.summary().contains("自动热身"));
        apply(s,change,false,MON);
        assertTrue(receipt(s,change.id()).contains("自动热身"));
    }

    @Test public void correctionsMissingTimeSubjectiveFeedbackDeletionAndExpiry() {
        Preview p = issue(true);
        Session w = completeWednesday(true);
        assertTrue(reviews(s,NEXT).get(0).summary().contains("未完整执行"));
        feedback(s,p.id(),"太赶");
        assertTrue(reviews(s,NEXT).get(0).summary().contains("太赶"));
        w.startedAt = 0;
        assertTrue(reviews(s,NEXT).get(0).summary().contains("用时无法核对"));
        assertFalse(reviews(s,NEXT).get(0).summary().contains("在时间内"));
        s.sessions.remove(w);
        assertFalse(reviews(s,NEXT).get(0).ready());
        assertTrue(reviews(s,Clock.offset(NEXT,Duration.ofDays(7))).isEmpty());
        stop(s,p.id());
        assertTrue(reviews(s,NEXT).isEmpty());
        assertEquals(2,s.plan(DAY).revision);
    }

    @Test public void differentSnapshotCannotBeAttributedEvenWithSameTime() {
        issue(true);
        Plan changed = editPlan(s,DAY);
        changed.entries.get(3).sets.add(target(8000,10,155,false));
        applyPlan(s,changed);
        completeWednesday(false);
        assertTrue(reviews(s,NEXT).get(0).summary().contains("不能归因"));
    }

    @Test public void exactLimitAndCorrectionsAreCheckedAgainstSourceRowsEveryTime() {
        plan(AFTER,140);
        issue(true);
        Session w = completeWednesday(false);
        w.endedAt = w.startedAt+30*60000L;
        assertTrue(reviews(s,NEXT).get(0).canRetry());
        w.endedAt++;
        assertFalse(reviews(s,NEXT).get(0).canRetry());
        assertTrue(reviews(s,NEXT).get(0).summary().contains("超出 30 分钟"));
        w.endedAt--;
        SetRow first = w.entries.get(0).sets.get(0);
        SetRow second = w.entries.get(1).sets.get(0);
        String source = first.sourceId;
        first.sourceId = second.sourceId;
        second.sourceId = source;
        Review review = reviews(s,NEXT).get(0);
        assertFalse(review.canRetry());
        assertTrue(review.summary().contains("2/3"));
    }

    @Test public void batchRejectsStaleObjectAndOnlyModifiesNamedOccurrence() {
        Plan original = plan(DAY,155);
        original.entries.add(entry(s,"bench-press",3,60000,10,90));
        String id = original.entries.get(4).id;
        Edit edit = new Edit(id,4,8,60);
        assertThrows(IllegalArgumentException.class,
                () -> preview(s,DAY,0,List.of(edit,new Edit("missing",4,null,null)),List.of(),MON));
        Preview p = preview(s,DAY,0,List.of(edit),List.of(),MON);
        assertEquals(3,p.plan().entries.get(0).sets.size());
        assertEquals(4,p.plan().entries.get(4).sets.size());
        p.plan().entries.clear();
        assertThrows(IllegalArgumentException.class,() -> apply(s,p,false,WED));
        assertThrows(IllegalArgumentException.class,() -> apply(s,p,false,MON.withZone(ZoneId.of("Asia/Shanghai"))));
        Venue v = new Venue();
        v.active = true;
        s.venues.add(v);
        assertThrows(IllegalArgumentException.class,() -> apply(s,p,false,MON));
        s.venues.clear();
        assertEquals(3,original.entries.get(4).sets.size());
        apply(s,p,false,MON);
        assertEquals(4,s.plan(DAY).entries.get(4).sets.size());
        assertEquals(8,(int)s.plan(DAY).entries.get(4).sets.get(3).count);
        assertEquals(60,s.plan(DAY).entries.get(4).sets.get(3).restSeconds);
    }

    @Test public void priorityAndStartedLock() {
        Plan original = plan(DAY,155);
        List<String> keep = List.of(original.entries.get(2).id,original.entries.get(3).id);
        Preview p = preview(s,DAY,30,List.of(),keep,WED);
        assertEquals(3,p.plan().entries.get(3).sets.size());
        assertEquals(2,p.plan().entries.get(0).sets.size());
        assertThrows(IllegalArgumentException.class, () -> preview(s,DAY,5,List.of(),keep,WED));
        completeWednesday(false);
        assertThrows(IllegalArgumentException.class,() -> apply(s,p,true,WED));
        assertSame(original,s.plan(DAY));
        assertTrue(reviews(s,WED).isEmpty());
    }

    @Test public void goalUsesEffectiveDistinctDaysAndSilencesOnlyThisWeek() {
        goal(s,3,MON);
        for (int i=0; i<4; i++) {
            Session w = new Session();
            w.day = i == 0 ? "2026-12-14" : i == 1 ? "2026-12-15" : DAY;
            w.phase = i == 0 ? Phase.ABANDONED : Phase.COMPLETED;
            Entry e = entry(s,"push-up",1,null,10,90);
            SetRow row = e.sets.get(0);
            row.actualCount = 10;
            row.status = Status.DONE;
            row.warmup = i == 1;
            w.entries.add(e);
            s.sessions.add(w);
        }
        assertTrue(progress(s,WED).contains("1 / 3"));
        s.sessions.remove(3);
        s.sessions.remove(2);
        assertTrue(progress(s,WED).contains("0 / 3"));
        assertTrue(progress(s,NEXT).isEmpty());
        mute(s,WED);
        assertTrue(progress(s,WED).isEmpty());
        assertEquals(3,goalDays(s,WED));
    }

    @Test public void validTrialDoesNotSuggestAnotherAdjustmentIfNewWeekAlreadyFits() {
        plan(AFTER,60);
        Preview p = issue(true);
        completeWednesday(false);
        assertFalse(reviews(s,NEXT).get(0).canRetry());
        assertTrue(reviews(s,NEXT).get(0).summary().contains("无需再改"));
        assertThrows(IllegalArgumentException.class,() -> retry(s,p.id(),NEXT));
        assertTrue(receipt(s,p.id()).contains("复查一次"));
    }

    @Test public void uncertainTimingOrFeedbackSuppressesTheRepeatRecommendation() {
        plan(AFTER,140);
        Preview p = issue(true);
        Session w = completeWednesday(false);
        long start = w.startedAt;
        w.startedAt = 0;
        assertFalse(reviews(s,NEXT).get(0).canRetry());
        w.startedAt = start;
        feedback(s,p.id(),"计时不准");
        feedback(s,p.id(),"太赶");
        var result = reviews(s,NEXT).get(0);
        assertFalse(result.canRetry());
        assertTrue(result.summary().contains("太赶"));
        assertTrue(result.summary().contains("用时无法核对"));
    }

    @Test public void replacementNeverInheritsTheOriginalExerciseResult() {
        plan(AFTER,140);
        issue(true);
        Time start = new Time(WED.millis(),100,1,"UTC");
        Session w = start(s,s.plan(DAY),start);
        swap(s,w.id,w.entries.get(0).id,"push-up",10);
        for (Entry e : w.entries) for (SetRow r : e.sets) complete(s,w.id,r.id,r.grams,r.count,start);
        finish(s,w.id,false,new Time(start.wall()+28*60000L,100+28*60000L,1,"UTC"));
        Review r = reviews(s,NEXT).get(0);
        assertFalse(r.canRetry());
        assertTrue(r.summary().contains("0/3"));
        assertTrue(r.summary().contains("未完整执行"));
    }

    @Test public void correctedClockAndDuplicateSourceNeverProveACompleteTrial() {
        plan(AFTER,140);
        issue(true);
        Session w = completeWednesday(false);
        var rows = w.entries.get(0).sets;
        SetRow first = rows.get(0);
        first.completedAt = w.endedAt + 1;
        Review uncertain = reviews(s,NEXT).get(0);
        assertFalse(uncertain.canRetry());
        assertTrue(uncertain.summary().contains("用时无法核对"));
        assertTrue(uncertain.summary().contains("3/3"));
        first.completedAt = w.endedAt;
        assertTrue(reviews(s,NEXT).get(0).canRetry());
        rows.get(1).sourceId = first.sourceId;
        Review ambiguous = reviews(s,NEXT).get(0);
        assertFalse(ambiguous.canRetry());
        assertTrue(ambiguous.summary().contains("1/3"));
        assertTrue(ambiguous.summary().contains("未完整执行"));
    }

    @Test public void staleVenueAndSupersedingWatchPreventUndoEvenWithSamePlanRevision() {
        Venue venue = new Venue();
        venue.active = true;
        s.venues.add(venue);
        plan(DAY,155);
        Preview stale = preview(s,DAY,30,List.of(),List.of(),MON);
        venue.revision++;
        assertThrows(IllegalArgumentException.class,() -> apply(s,stale,true,MON));
        Preview change = preview(s,DAY,30,List.of(),List.of(),MON);
        apply(s,change,true,MON);
        Preview replacement = preview(s,DAY,31,List.of(),List.of(),MON);
        assertFalse(replacement.changed());
        apply(s,replacement,true,MON);
        assertThrows(IllegalArgumentException.class,() -> undo(s,change,MON));
        assertEquals(replacement.id(),reviews(s,MON).get(0).id());
        stop(s,replacement.id());
        venue.revision++;
        assertThrows(IllegalArgumentException.class,() -> undo(s,change,MON));
        assertEquals(2,s.plan(DAY).revision);
    }

    @Test public void undoRevalidatesNewConstraintsAndPreservesTheExistingReview() {
        Preview change = issue(true);
        Preference cap = new Preference();
        cap.key = "minutes";
        cap.value = "30";
        cap.fromDay = DAY;
        cap.scope = "all";
        s.preferences.add(cap);
        assertThrows(IllegalArgumentException.class,() -> undo(s,change,MON));
        assertEquals(2,s.plan(DAY).revision);
        assertEquals(change.id(),reviews(s,MON).get(0).id());
        assertThrows(IllegalArgumentException.class,() -> feedback(s,change.id(),"太赶"));
        completeWednesday(false);
        pause(s,change.id(),true,NEXT);
        assertThrows(IllegalArgumentException.class,() -> feedback(s,change.id(),"计时不准"));
        pause(s,change.id(),false,NEXT);
        assertTrue(reviews(s,NEXT).get(0).summary().contains("28 分钟"));
    }
}
