package com.shilei.gym.assistant;

import static com.shilei.gym.agent.WeekSurvey.Key.*;
import static org.junit.Assert.*;
import androidx.room.Room;
import com.shilei.gym.agent.WeekSurvey.Answer;
import com.shilei.gym.assistant.WeekPlanner.Draft;
import com.shilei.gym.assistant.WeekSessions.*;
import com.shilei.gym.coach.WeekProtocol;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import java.time.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class WeekSessionsTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-28T01:00:00Z"), ZoneOffset.UTC);
    private GymDatabase db;
    private GymRepository repo;
    private State state;
    private WeekSessions sessions;
    private long permission = 11;

    @Before public void init() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GymDatabase.class)
                .allowMainThreadQueries().build();
        repo = new GymRepository(db);
        state = repo.read();
        sessions = new WeekSessions(db, clock, () -> permission);
    }
    @After public void close() { db.close(); }

    @Test public void inlineAnswersSurviveRestartNeverGrantPermissionOrApplyAPlan() {
        LocalDate monday=LocalDate.parse("2027-01-04");
        var start=sessions.inline(state,monday,null);
        assertEquals(WeekInline.Step.COUNT,start.header().inline.next());
        var fields=WeekInline.offline("3 天，主要想增肌",WeekInline.Step.COUNT,LocalDate.now(clock));
        View goal=sessions.inlineAnswer(start,state,fields,null,0);
        assertEquals(WeekInline.Step.MINUTES,goal.header().inline.next());
        assertEquals("增肌",goal.survey().value(GOAL));
        assertNull(goal.survey().get(AVAILABILITY));
        var duration=WeekInline.fields("","",45,List.of());
        View selected=sessions.inlineAnswer(goal,state,duration,null,0);
        assertThrows(RuntimeException.class,()->sessions.inlineAnswer(goal,state,duration,null,0));
        assertThrows(RuntimeException.class,()->sessions.inlineAnswer(selected,state,duration,null,permission+1));
        var opened=new WeekSessions(db,clock,()->permission).open(state.dataset,start.id());
        assertEquals(WeekInline.Step.DAYS,opened.header().inline.next());
        assertEquals(45,opened.header().inline.minutes);
        assertNull(opened.survey().get(AVAILABILITY));
        var choices=WeekInline.fields("","",0,List.of(0,2,4));
        var ready=sessions.inlineAnswer(opened,state,choices,null,0);
        assertEquals("核对",ready.header().status);
        assertEquals(Set.of(0,2,4),ready.survey().get(AVAILABILITY).days);
        assertTrue(ready.survey().get(AVAILABILITY).required.isEmpty());
        assertEquals("45",ready.survey().value(DURATION));
        var revised=sessions.inlineAnswer(ready,state,WeekInline.fields("","",60,List.of()),Map.of(),0);
        assertEquals(Set.of(0,2,4),revised.survey().get(AVAILABILITY).days);
        assertEquals("60",revised.survey().value(DURATION));
        assertEquals("增肌",revised.survey().value(GOAL));
        assertNull(revised.draft());
        assertTrue(repo.read().plans.isEmpty());
        assertEquals(1,sessions.list(state.dataset).size());
        var advanced=sessions.advanced(revised);
        assertTrue(advanced.header().inline.advanced);
        assertThrows(RuntimeException.class,()->sessions.inlineAnswer(advanced,state,duration,null,0));
    }

    @Test public void inlineSeedDoesNotInventDatesOrApproveAnExistingPlan() {
        LocalDate monday=LocalDate.parse("2027-01-04");
        Plan p=Training.editPlan(state,monday.toString());
        p.entries.add(Training.entry(state,"push-up",3,null,10,60));
        Training.applyPlan(state,p);
        var seed=WeekInline.fields("增肌","3",0,List.of());
        var v=sessions.inline(state,monday,seed);
        assertEquals(WeekInline.Step.MINUTES,v.header().inline.next());
        var mem=new WeekInlineUi.Memory();
        mem.bind(v,state,LocalDate.now(clock),permission);
        mem.toggle(0);mem.toggle(2);mem.toggle(4);
        mem.bind(sessions.open(state.dataset,v.id()),state,LocalDate.now(clock),permission);
        assertEquals(Set.of(0,2,4),mem.picked);
        assertNull(sessions.open(state.dataset,v.id()).survey().get(AVAILABILITY));
        var confirmed=sessions.inlineAnswer(v,state,WeekInline.fields("","",30,mem.picked),
                Map.of(0,"30",2,"45",4,"60"),0);
        assertEquals(EXISTING,confirmed.header().question);
        assertNull(confirmed.survey().get(EXISTING));
        assertEquals("45",confirmed.survey().get(DURATION).overrides.get(2));
        var other=sessions.inline(state,monday,seed);
        mem.bind(other,state,LocalDate.now(clock),permission);
        assertTrue(mem.picked.isEmpty());
        assertEquals("增肌",sessions.open(state.dataset,v.id()).survey().value(GOAL));
    }

    private View answer(View v, Answer a) { return sessions.answer(v, state, a, a.key.prompt + a.value); }
    private View form() {
        View v = sessions.create(state);
        v = answer(v, new Answer(WEEK, "2026-12-28"));
        v = answer(v, new Answer(GOAL, "增肌"));
        v = answer(v, new Answer(EXPERIENCE, "规律训练"));
        Answer days = new Answer(AVAILABILITY, "2");
        days.days.addAll(Arrays.asList(0, 2, 4));
        v = answer(v, days);
        v = answer(v, new Answer(DURATION, "45"));
        Answer equipment = new Answer(EQUIPMENT);
        equipment.items.add("徒手");
        v = answer(v, equipment);
        v = answer(v, new Answer(STYLE, "全身"));
        return answer(v, new Answer(EXCLUSIONS));
    }
    private WeekPlanner planner(View v) { return new WeekPlanner(state, v.survey(), clock); }
    private Draft manual(View v) {
        WeekPlanner p = planner(v);
        Draft d = p.blank(v.header().answers, v.header().zone);
        for (int i : new int[] {0, 2}) {
            d.plans[i] = p.newPlan(i);
            d.plans[i].entries.add(p.entry(i, "push-up", 3, 8, 10, 60, null));
        }
        return d;
    }
    private View preview(View v, Draft d) { return sessions.preview(v, d, "七天", null, () -> true); }

    @Test public void draftEditorChangesOnlyChosenStableIdsBeforeExplicitImport() {
        View v = form();
        WeekPlanner p = planner(v);
        Draft d = manual(v);
        Entry original = d.plans[0].entries.get(0);
        original.sets.get(1).count = 9;
        original.sets.get(1).minCount = 9;
        original.sets.get(1).maxCount = 12;
        Entry duplicate = p.entry(0, "push-up", 2, 6, 10, 45, null);
        d.plans[0].entries.add(duplicate);
        View first = preview(v, d);
        WeekDraftEdit editor = new WeekDraftEdit(p, first.draft(), 0);
        var action = editor.new Action(original.id, null);
        assertThrows(IllegalArgumentException.class, () -> action.update(action.original));
        assertThrows(IllegalArgumentException.class, () ->
                action.update(new WeekDraftEdit.Target(3, null, 11, 10, 60)));
        Draft changed = action.update(new WeekDraftEdit.Target(3, null, 8, 10, 120));
        assertEquals(first.draft().id, changed.parentId);
        assertNotEquals(first.draft().commitId, changed.commitId);
        assertEquals(60, first.draft().plans[0].entries.get(0).sets.get(0).restSeconds);
        Entry edited = changed.plans[0].entries.get(0);
        assertEquals(original.id, edited.id);
        assertEquals(original.sets.get(1).id, edited.sets.get(1).id);
        assertEquals(Integer.valueOf(9), edited.sets.get(1).count);
        assertEquals(Integer.valueOf(12), edited.sets.get(1).maxCount);
        assertTrue(edited.sets.stream().allMatch(r -> r.restSeconds == 120));
        assertEquals(45, changed.plans[0].entries.get(1).sets.get(0).restSeconds);
        View newer = preview(first, changed);
        assertThrows(IllegalStateException.class, () -> preview(first, editor.rest(90)));
        assertTrue(repo.read().plans.isEmpty());
        WeekDraftEdit next = new WeekDraftEdit(p, newer.draft(), 0);
        Draft moved = next.reorder(duplicate.id, -1);
        assertEquals(duplicate.id, moved.plans[0].entries.get(0).id);
        assertEquals(original.id, newer.draft().plans[0].entries.get(0).id);
        Draft removed = new WeekDraftEdit(p, moved, 0).reorder(duplicate.id, 0);
        assertEquals(1, removed.plans[0].entries.size());
        assertEquals(original.id, removed.plans[0].entries.get(0).id);
        State saved = sessions.applyWeek(state, newer);
        assertEquals(120, saved.plan(p.day(0)).entries.get(0).sets.get(1).restSeconds);
        var applied = sessions.open(state.dataset, newer.id());
        assertThrows(IllegalArgumentException.class, () -> new WeekDraftEdit(p, applied.draft(), 0));
    }

    @Test public void draftAddResizeAndDayRestRetainAuthorizationAndTimeLimits() {
        View v = form();
        WeekPlanner p = planner(v);
        Draft d = manual(v);
        d.consent = permission;
        View first = preview(v, d);
        WeekDraftEdit edit = new WeekDraftEdit(p, first.draft(), 4);
        var add = edit.new Action(null, State.require(p.choices(d, 4), "air-squat"));
        Draft added = add.update(new WeekDraftEdit.Target(4, null, 8, 12, 60));
        assertNull(first.draft().plans[4]);
        assertEquals(4, added.plans[4].entries.get(0).sets.size());
        assertEquals(permission, added.consent);
        assertThrows(IllegalArgumentException.class, () -> p.validate(added));
        WeekDraftEdit day = new WeekDraftEdit(p, first.draft(), 0);
        Draft rested = day.rest(90);
        assertEquals("week", rested.plans[0].source);
        assertTrue(rested.plans[0].entries.get(0).sets.stream().allMatch(r -> r.restSeconds == 90));
        assertEquals(60, rested.plans[2].entries.get(0).sets.get(0).restSeconds);
        assertThrows(IllegalArgumentException.class, () -> p.validate(day.rest(3600)));
        Draft off = p.toggle(first.draft(), 0);
        assertThrows(IllegalArgumentException.class, () -> new WeekDraftEdit(p, off, 0));
        permission++;
        assertThrows(IllegalArgumentException.class, () -> preview(first, rested));
        assertTrue(repo.read().plans.isEmpty());
    }

    @Test public void draftEditorRejectsBothEndsOfLinkedMove() {
        View first = movePreview(false);
        WeekPlanner p = planner(first);
        assertThrows(IllegalArgumentException.class, () -> new WeekDraftEdit(p, first.draft(), 2));
        assertThrows(IllegalArgumentException.class, () -> new WeekDraftEdit(p, first.draft(), 4));
        originalUnchanged();
    }

    @Test public void sameMondayRoutesAndProcessedCardsRemainReadOnly() {
        View original=form();
        assertEquals(original.id(),ChatViewModel.candidates(sessions.list(state.dataset),"2026-12-28").get(0).id());
        View other=form();
        assertEquals(2,ChatViewModel.candidates(sessions.list(state.dataset),"2026-12-28").size());
        View rejected=sessions.reject(preview(other,manual(other)));
        assertThrows(IllegalArgumentException.class,()->sessions.applyWeek(state,rejected));
        assertEquals(1,ChatViewModel.candidates(sessions.list(state.dataset),"2026-12-28").size());
        View proposal=preview(original,manual(original));
        sessions.applyWeek(state,proposal);
        View applied=sessions.open(state.dataset,proposal.id());
        assertTrue(applied.draft().receipt.contains("已导入 2 个训练日"));
        assertEquals(clock.millis(),applied.draft().appliedAt);
        assertTrue(ChatViewModel.candidates(sessions.list(state.dataset),"2026-12-28").isEmpty());
        assertThrows(IllegalArgumentException.class,()->answer(applied,new Answer(GOAL,"提高力量")));
    }
    @Test public void deletingEvidenceClearsDependentVersionsButRetainsAppliedPlan() {
        Session past = new Session();
        past.day = "2026-12-22";
        past.phase = Phase.COMPLETED;
        state = repo.write(state, s -> s.sessions.add(past));
        View v = form();
        Draft used = manual(v);
        used.consent = permission;
        used.historyIds.add(past.id);
        View waiting = preview(v, used);
        State applied = sessions.applyWeek(state, waiting);
        State edited = repo.write(applied, s -> Training.deleteHistory(s, past.id));
        View cleaned = sessions.open(edited.dataset, waiting.id());
        assertTrue(cleaned.versions().isEmpty());
        assertEquals("已应用",cleaned.header().status);
        assertNotNull(cleaned.header().firstWrittenDay);
        assertTrue(cleaned.header().receipt.contains("已导入"));
        assertTrue(cleaned.messages().stream().noneMatch(m -> used.id.equals(m.draftId())));
        assertEquals(2, edited.plans.size());
        assertEquals(edited.version, sessions.applyWeek(state, waiting).version);
    }

    @Test public void openRepairsInterruptedPermissionCleanup() {
        View v = form();
        Draft d = manual(v);
        d.consent = permission;
        View before = preview(v, d);
        permission++;
        View clean = sessions.open(state.dataset, before.id());
        assertNull(clean.header().current);
        assertEquals(clean.revision(), sessions.open(state.dataset, before.id()).revision());
        assertNotNull(preview(clean, manual(clean)).draft());
    }

    @Test public void sameDeviceClockReadsChangedZoneWithoutRecreatingViewModel() {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            Clock current = WeekViewModel.deviceClock();
            ZoneId old = current.getZone();
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
            assertNotEquals(old, current.getZone());
            assertEquals("Asia/Shanghai", current.getZone().getId());
        } finally { TimeZone.setDefault(original); }
    }

    @Test public void weeklyExceptionsOnlyAdvanceExplicitlyLinkedSlotsInOrder() {
        state = repo.write(state, s -> {
            Schedule r = new Schedule();
            r.mode = "rotation";
            r.startDay = "2026-12-28";
            r.enabled = true;
            for (String key : Arrays.asList("seed-full", "seed-upper", "seed-full")) {
                Slot slot = new Slot();
                slot.templateId = key;
                r.slots.add(slot);
            }
            com.shilei.gym.training.Planning.save(s, r);
        });
        View v = form();
        WeekPlanner p = planner(v);
        Draft d = manual(v);
        assertNull(d.plans[0].rotationSlotId);
        p.linkRotation(d, 2, true);
        assertEquals("seed-full", d.plans[2].templateId);
        p.linkRotation(d, 0, true);
        assertThrows(IllegalArgumentException.class, () -> p.validate(d));
        p.linkRotation(d, 2, true);
        assertEquals("seed-upper", d.plans[2].templateId);
        State saved = sessions.applyWeek(state, preview(v, d));
        assertEquals(0, saved.schedules.get(0).pointer);
        assertEquals(saved.schedules.get(0).slots.get(1).id, saved.plan("2026-12-30").rotationSlotId);
    }

    @Test public void olderMessagesArePagedWithinOneRevision() {
        View v = form();
        for (int i = 0; i < 24; i++) v = answer(v, new Answer(GOAL, "增肌"));
        View seen = v;
        assertEquals(20, seen.messages().size());
        assertTrue(seen.bytes() > 0 && seen.before() > 0);
        Page page = sessions.earlier(seen, seen.before());
        assertFalse(page.messages().isEmpty());
        assertTrue(page.before() < seen.before());
        sessions.rename(seen, "新标题");
        assertThrows(IllegalStateException.class, () -> sessions.earlier(seen, seen.before()));
    }

    @Test public void offlineResumeIsolationConflictAndArchive() {
        state = repo.write(state, s -> { RestDay rest = new RestDay(); rest.day = "2027-01-02"; s.restDays.add(rest); });
        View v = form();
        assertEquals(EXISTING, v.header().question);
        View complete = answer(v, new Answer(EXISTING));
        View next = sessions.create(state);
        WeekSessions reopened = new WeekSessions(db, clock, () -> permission);
        assertEquals(WEEK, reopened.open(state.dataset, next.id()).header().question);
        assertNull(reopened.open(state.dataset, v.id()).header().question);
        assertEquals(state.version, repo.read().version);
        assertThrows(IllegalStateException.class, () -> answer(v, new Answer(EXISTING)));
        View edited = answer(complete, new Answer(WEEK, "2027-01-04"));
        assertNull(edited.survey().get(EXISTING));
        assertEquals(AVAILABILITY, edited.header().question);
        View archived = sessions.archive(edited);
        assertThrows(IllegalArgumentException.class, () -> answer(archived, new Answer(GOAL, "一般体能")));
        sessions.delete(archived);
        assertEquals(1, sessions.list(state.dataset).size());
    }
    @Test public void atomicApplyReplayAndReplacementBlockOldIds() {
        View v = form();
        View first = preview(v, manual(v));
        Draft changed = WeekPlanner.derive(first.draft());
        changed.plans[2].entries.add(planner(first).entry(2, "push-up", 1, 5, 8, 45, null));
        View latest = preview(first, changed);
        assertThrows(IllegalStateException.class, () -> sessions.applyWeek(state, first));
        State saved = sessions.applyWeek(state, latest);
        assertEquals(2, saved.plans.size());
        assertEquals(5, saved.restDays.size());
        assertEquals(2, saved.plan("2026-12-30").entries.size());
        assertEquals(saved.version, sessions.applyWeek(state, latest).version);
        latest.draft().selected.remove(3);
        assertThrows(IllegalStateException.class, () -> sessions.applyWeek(state, latest));
        sessions.delete(sessions.open(state.dataset, v.id()));
        assertEquals(2, repo.read().plans.size());
        repo.replace(repo.read(), com.shilei.gym.ValidArchive.empty());
        assertThrows(IllegalStateException.class, () -> sessions.applyWeek(state, latest));
    }
    @Test public void concurrentStartRejectsWholeWeek() {
        View v = form();
        View waiting = preview(v, manual(v));
        repo.write(state, s -> {
            Local marker = new Local();
            marker.kind = "started";
            marker.day = marker.id = "2026-12-30";
            s.local.add(marker);
        });
        assertThrows(IllegalStateException.class, () -> sessions.applyWeek(state, waiting));
        assertThrows(IllegalArgumentException.class, () -> sessions.applyWeek(repo.read(), waiting));
        assertTrue(repo.read().plans.isEmpty());
        assertTrue(repo.read().restDays.isEmpty());
    }
    private View movePreview(boolean requiredFriday) {
        state = repo.write(state, s -> {
            Plan wed = Training.editPlan(s, "2026-12-30");
            wed.entries.add(Training.entry(s, "push-up", 2, null, 10, 60));
            Training.applyPlan(s, wed);
        });
        View v = form();
        if (requiredFriday) {
            Answer availability = new Answer(AVAILABILITY, "2");
            availability.days.addAll(List.of(0, 2, 4));
            availability.required.add(4);
            v = answer(v, availability);
        }
        Answer move = new Answer(EXISTING);
        move.days.add(2);
        move.overrides.put(2, "4");
        v = answer(v, move);
        WeekPlanner p = planner(v);
        Draft d = p.blank(v.header().answers, v.header().zone);
        d.plans[0] = p.newPlan(0);
        d.plans[0].entries.add(p.entry(0, "air-squat", 3, 8, 10, 30, null));
        p.validate(d);
        return preview(v, d);
    }
    private void originalUnchanged() {
        State latest = repo.read();
        assertEquals(1, latest.plans.size());
        assertEquals("push-up", latest.plan("2026-12-30").entries.get(0).exerciseId);
        assertTrue(latest.restDays.isEmpty());
    }
    @Test public void moveTogglesFromEitherSideThenRejectsOldVersionAndReplaysReceipt() {
        View first = movePreview(false);
        WeekPlanner p = planner(first);
        Draft off = p.toggle(first.draft(), 4);
        assertFalse(off.selected.contains(2));
        assertFalse(off.selected.contains(4));
        assertTrue(off.selected.contains(0));
        assertTrue(first.draft().selected.containsAll(List.of(2, 4)));
        assertEquals(2, p.planned(off));
        View cancelled = preview(first, off);
        View reopened = sessions.open(state.dataset, first.id());
        Draft on = p.toggle(reopened.draft(), 2);
        assertTrue(on.selected.containsAll(List.of(0, 2, 4)));
        assertNull(on.plans[2]);
        assertEquals("push-up", on.plans[4].entries.get(0).exerciseId);
        assertEquals(first.draft().plans[4].id, on.plans[4].id);
        assertNotEquals(first.draft().commitId, on.commitId);
        View restored = preview(reopened, on);
        assertTrue(restored.draft().preview > cancelled.draft().preview);
        assertThrows(IllegalStateException.class, () -> sessions.applyWeek(state, first));
        assertThrows(IllegalStateException.class, () -> sessions.applyWeek(state, cancelled));
        originalUnchanged();
        State result = sessions.applyWeek(state, restored);
        assertTrue(WeekPlanner.rest(result, "2026-12-30"));
        assertNull(result.plan("2026-12-30"));
        assertEquals("push-up", result.plan("2027-01-01").entries.get(0).exerciseId);
        assertEquals("air-squat", result.plan("2026-12-28").entries.get(0).exerciseId);
        State replay = sessions.applyWeek(state, restored);
        assertEquals(result.version, replay.version);
        assertEquals(result.plan("2027-01-01").id, replay.plan("2027-01-01").id);
    }

    @Test public void cancelledMoveLeavesBothDaysUntouchedAndAppliesIndependentEdit() {
        View first = movePreview(false);
        View cancelled = preview(first, planner(first).toggle(first.draft(), 2));
        State result = sessions.applyWeek(state, cancelled);
        assertEquals(state.plan("2026-12-30").id, result.plan("2026-12-30").id);
        assertNull(result.plan("2027-01-01"));
        assertFalse(WeekPlanner.rest(result, "2027-01-01"));
        assertFalse(WeekPlanner.rest(result, "2026-12-30"));
        assertNotNull(result.plan("2026-12-28"));
    }

    @Test public void requiredMoveDestinationCannotBeDroppedAtCommit() {
        View first = movePreview(true);
        View cancelled = preview(first, planner(first).toggle(first.draft(), 2));
        assertThrows(IllegalArgumentException.class, () -> sessions.applyWeek(state, cancelled));
        originalUnchanged();
    }
    @Test public void sourceOnlyMoveIsRejectedEvenAtMatchingTargetCount() {
        View v = movePreview(false);
        Draft d = WeekPlanner.derive(v.draft());
        d.selected.remove(4);
        d.target = 1;
        View corrupted = preview(v, d);
        assertThrows(IllegalArgumentException.class, () -> sessions.applyWeek(state, corrupted));
        originalUnchanged();
    }
    @Test public void destinationOnlyMoveIsRejectedEvenAtMatchingTargetCount() {
        View v = movePreview(false);
        Draft d = WeekPlanner.derive(v.draft());
        d.selected.remove(2);
        d.target = 3;
        View corrupted = preview(v, d);
        assertThrows(IllegalArgumentException.class, () -> sessions.applyWeek(state, corrupted));
        originalUnchanged();
    }
    @Test public void missingOrMismatchedMovedPlanNeverRemovesSource() {
        View v = movePreview(false);
        Draft altered = WeekPlanner.derive(v.draft());
        altered.plans[4].entries.get(0).sets.get(0).count++;
        View changed = preview(v, altered);
        assertThrows(IllegalArgumentException.class, () -> sessions.applyWeek(state, changed));
        Draft lost = WeekPlanner.derive(changed.draft());
        lost.plans[4] = null;
        lost.target = 1;
        View missing = preview(changed, lost);
        assertThrows(IllegalArgumentException.class, () -> sessions.applyWeek(state, missing));
        originalUnchanged();
    }
    @Test public void moveDestinationStartingConcurrentlyLeavesSourceAndSnapshotIntact() {
        View v = movePreview(false);
        State started = repo.write(state, s -> {
            Training.Time friday = new Training.Time(clock.millis() + 4 * 86400000L, 9000, 1, "UTC");
            com.shilei.gym.training.Splits.start(s, "chest", friday, null);
        });
        assertThrows(IllegalStateException.class, () -> sessions.applyWeek(state, v));
        assertThrows(IllegalArgumentException.class, () -> sessions.applyWeek(started, v));
        originalUnchanged();
        assertEquals(started.active().id, repo.read().active().id);
    }
    @Test public void moveDestinationBecomingExplicitRestCannotBeOverwritten() {
        View v = movePreview(false);
        State changed = repo.write(state, s -> {
            RestDay r = new RestDay();
            r.day = "2027-01-01";
            s.restDays.add(r);
        });
        assertThrows(IllegalStateException.class, () -> sessions.applyWeek(state, v));
        assertThrows(IllegalArgumentException.class, () -> sessions.applyWeek(changed, v));
        assertTrue(WeekPlanner.rest(repo.read(), "2027-01-01"));
        assertNotNull(repo.read().plan("2026-12-30"));
        assertNull(repo.read().plan("2026-12-28"));
    }
    @Test public void restoredWarmupOnlyAndDeletedHistoryRemainLockedButDoNotUseQuota() throws Exception {
        State source = new State();
        Training.Time monday = new Training.Time(clock.millis(), 9000, 1, "UTC");
        Plan p = Training.editPlan(source, "2026-12-28");
        Entry e = Training.entry(source, "push-up", 1, null, 10, 60);
        e.sets.add(0, Training.target(null, 5, 30, true));
        p.entries.add(e);
        Training.applyPlan(source, p);
        Session legacy = Training.start(source, p, monday);
        Training.complete(source, legacy.id, legacy.entries.get(0).sets.get(0).id, null, 5, monday);
        legacy.entries.get(0).sets.get(1).status = Status.SKIPPED;
        legacy.phase = Phase.COMPLETED;
        legacy.endedAt = clock.millis() + 10000;
        legacy.rest = null;
        source.startedDays.add("2026-12-30");
        byte[] archive = com.shilei.gym.backup.BackupCodec.encode(source);
        State decoded = com.shilei.gym.backup.BackupCodec.decode(new java.io.ByteArrayInputStream(archive));
        assertTrue(WeekPlanner.locked(decoded, "2026-12-30", LocalDate.now(clock)));
        state = repo.replace(state, decoded);
        View v = form();
        WeekPlanner planner = planner(v);
        Draft draft = planner.blank(v.header().answers, v.header().zone);
        assertEquals(0, planner.planned(draft));
        assertTrue(planner.locked.containsAll(List.of(0, 2)));
        assertFalse(draft.selected.contains(0));
        assertFalse(draft.selected.contains(2));
        assertEquals(1, state.sessions.size());
        assertTrue(state.sessions.get(0).entries.get(0).sets.get(0).warmup);
    }

    @Test public void cannotSplitMoveOrMutateLockedDay() {
        state = repo.write(state, s -> {
            Plan p = Training.editPlan(s, "2026-12-30");
            p.entries.add(Training.entry(s, "push-up", 2, null, 10, 60));
            Training.applyPlan(s, p);
            Local marker = new Local();
            marker.kind = "started";
            marker.day = marker.id = "2026-12-29";
            s.local.add(marker);
        });
        View v = form();
        Answer a = new Answer(EXISTING);
        a.days.add(2);
        a.overrides.put(2, "4");
        View reviewed = answer(v, a);
        WeekPlanner planner = planner(reviewed);
        Draft d = planner.blank(reviewed.header().answers, reviewed.header().zone);
        assertFalse(d.selected.contains(1));
        d.selected.remove(4);
        d.target = 0;
        View half = preview(reviewed, d);
        assertThrows(IllegalArgumentException.class, () -> sessions.applyWeek(state, half));
        assertNotNull(repo.read().plan("2026-12-30"));
    }
    @Test public void generationInterruptReopenAndRevoke() {
        View v = form();
        Run run = new Run();
        run.consent = permission;
        run.requests = 1;
        run.deadline = clock.millis() + 45000;
        View pending = sessions.start(v, run, "生成");
        View reopened = sessions.open(state.dataset, v.id());
        assertNull(reopened.header().run);
        Draft d = manual(v);
        d.consent = permission;
        assertThrows(IllegalStateException.class, () -> sessions.preview(pending, d, "迟到", run, () -> true));
        View visible = preview(reopened, d);
        permission++;
        assertThrows(IllegalArgumentException.class, () -> sessions.applyWeek(state, visible));
        WeekSessions.revoke(db, permission);
        assertTrue(sessions.open(state.dataset, v.id()).versions().isEmpty());
        assertTrue(repo.read().plans.isEmpty());
    }
    @Test public void newWeekReusesOnlyReviewableAnswersAndNoAuthorizations() {
        View saved = form();
        View copy = sessions.reuse(state, saved);
        assertNotEquals(saved.id(), copy.id());
        assertEquals("2027-01-04", copy.header().monday);
        assertEquals(EQUIPMENT, copy.header().question);
        assertNull(copy.survey().get(EXISTING));
        assertNull(copy.header().run);
        assertNull(copy.draft());
    }

    @Test public void midnightAndZoneChangeNeverSubmitAnOldMonday() {
        View saved = form();
        View waiting = preview(saved, manual(saved));
        WeekSessions next = new WeekSessions(db, Clock.offset(clock, Duration.ofDays(1)), () -> permission);
        assertThrows(IllegalArgumentException.class, () -> next.applyWeek(state, waiting));
        WeekSessions shifted = new WeekSessions(db, clock.withZone(ZoneId.of("Asia/Shanghai")), () -> permission);
        assertThrows(IllegalArgumentException.class, () -> shifted.applyWeek(state, waiting));
        assertTrue(repo.read().plans.isEmpty());
        assertTrue(repo.read().restDays.isEmpty());
    }

    @Test public void replacementPermissionIsBoundToTheOriginallySeenPlan() {
        state = repo.write(state, s -> {
            Plan p = Training.editPlan(s, "2026-12-30");
            p.entries.add(Training.entry(s, "push-up", 2, null, 10, 60));
            Training.applyPlan(s, p);
        });
        Answer replace = new Answer(EXISTING);
        replace.days.add(2);
        View reviewed = answer(form(), replace);
        state = repo.write(state, s -> {
            Plan newer = Training.editPlan(s, "2026-12-30");
            newer.entries.add(Training.entry(s, "push-up", 2, null, 10, 60));
            Training.applyPlan(s, newer);
        });
        assertThrows(IllegalArgumentException.class, () -> planner(reviewed));
        assertEquals(2, repo.read().plan("2026-12-30").entries.size());
    }

    @Test public void elapsedUntrainedAndAbandonedDaysStayLockedWithoutUsingTargets() {
        state = repo.write(state, s -> {
            for (String date : List.of("2026-12-28", "2026-12-29")) {
                Plan p = Training.editPlan(s, date);
                p.entries.add(Training.entry(s, "push-up", 2, null, 10, 60));
                Training.applyPlan(s, p);
            }
            Training.Time time = new Training.Time(clock.millis() + 86400000L, 1000, 1, "UTC");
            Session started = Training.start(s, s.plan("2026-12-29"), time);
            Training.abandon(s, started.id, time);
        });
        View v = answer(form(), new Answer(STYLE, "胸、背、肩、腿分日"));
        WeekPlanner p = new WeekPlanner(state, v.survey(), Clock.offset(clock, Duration.ofDays(1)));
        Draft d = p.blank(v.header().answers, v.header().zone);
        assertEquals(0, p.planned(d));
        assertTrue(p.locked.containsAll(List.of(0, 1)));
        assertTrue(p.missing(d).contains("胸部"));
        WeekProtocol.Input request = p.input(d, null, null);
        assertEquals(2, request.remaining());
        assertEquals(Set.of(2, 4), request.editable().keySet());
    }

    @Test public void freeTrainingDoesNotConsumeSplitQuota() {
        state = repo.write(state, s -> {
            Training.Time time = new Training.Time(clock.millis(), 1000, 1, "UTC");
            Plan free = new Plan();
            free.source = "split-free";
            free.day = "2026-12-28";
            free.entries.add(Training.entry(s, "push-up", 1, null, 10, 30));
            Training.applyPlan(s, free);
            Session session = Training.start(s, free, time);
            Training.complete(s, session.id, session.focusSetId, null, 9, time);
            Training.finish(s, session.id, true, time);
            Training.deletePlan(s, free.day);
        });
        View v = answer(form(), new Answer(STYLE, "胸、背、肩、腿分日"));
        WeekPlanner p = planner(v);
        Draft d = p.blank(v.header().answers, v.header().zone);
        assertEquals(0, p.planned(d));
        assertEquals(2, p.input(d, null, null).remaining());
        assertTrue(p.locked.contains(0));
        assertTrue(p.missing(d).contains("胸部"));
    }

    @Test public void moveCannotBypassGearOrExclusions() {
        state = repo.write(state, s -> {
            Plan p = Training.editPlan(s, "2026-12-30");
            p.entries.add(Training.entry(s, "dumbbell-row", 2, null, 10, 60));
            Training.applyPlan(s, p);
        });
        Answer move = new Answer(EXISTING);
        move.days.add(2);
        move.overrides.put(2, "4");
        View v = answer(form(), move);
        WeekPlanner noGear = planner(v);
        assertThrows(IllegalArgumentException.class, () -> noGear.blank(1, "Z"));
        Answer gear = new Answer(EQUIPMENT);
        gear.items.add("哑铃");
        Answer exclusions = new Answer(EXCLUSIONS);
        exclusions.items.add("dumbbell-row");
        View updated = answer(answer(answer(v, gear), exclusions), move);
        WeekPlanner blocked = planner(updated);
        assertThrows(IllegalArgumentException.class, () -> blocked.blank(1, "Z"));
        assertNotNull(repo.read().plan("2026-12-30"));
    }

    @Test public void venuesStayLocalAndOnlyRemainingGroupsAreScheduled() {
        Venue home = new Venue();
        home.name = "私有地址甲";
        home.profile = Training.profile(state);
        home.profile.gear.forEach(g -> g.enabled = "徒手".equals(g.name));
        Venue gym = new Venue();
        gym.name = "私有地址乙";
        gym.profile = Training.profile(state);
        gym.profile.gear.forEach(g -> g.enabled = "哑铃".equals(g.name));
        state = repo.write(state, s -> {
            com.shilei.gym.training.Equipment.save(s, home);
            com.shilei.gym.training.Equipment.save(s, gym);
            com.shilei.gym.training.Equipment.activate(s, home.id);
            Plan p = Training.editPlan(s, "2026-12-28");
            p.entries.add(Training.entry(s, "push-up", 3, null, 10, 75));
            Training.applyPlan(s, p);
            Training.Time time = new Training.Time(clock.millis(), 1000, 1, "UTC");
            Session started = Training.start(s, p, time);
            Training.complete(s, started.id, started.focusSetId, null, 9, time);
            Training.finish(s, started.id, true, time);
        });
        Answer schedule = new Answer(AVAILABILITY, "4");
        schedule.days.addAll(Arrays.asList(0, 1, 2, 4));
        schedule.required.add(2);
        View v = answer(form(), schedule);
        Answer gear = new Answer(EQUIPMENT);
        gear.items.addAll(Arrays.asList("徒手", "哑铃"));
        gear.overrides.put(1, WeekVenues.PREFIX + home.id);
        gear.overrides.put(2, WeekVenues.PREFIX + gym.id);
        gear.overrides.put(4, WeekVenues.PREFIX + home.id);
        v = answer(v, gear);
        v = answer(v, new Answer(STYLE, "胸、背、肩、腿分日"));
        WeekPlanner p = planner(v);
        Draft d = p.blank(v.header().answers, v.header().zone);
        WeekProtocol.Input in = p.input(d, null, null);
        assertEquals(3, in.remaining());
        assertFalse(in.editable().containsKey(0));
        assertEquals("肩部", in.editable().get(2).focus());
        assertEquals(Set.of("哑铃"), in.editable().get(2).gear());
        assertEquals(Set.of("徒手"), in.editable().get(4).gear());
        assertEquals(Set.of(1, 2, 4), in.required());
        String wire = CoachTask.JSON.toJson(in);
        assertFalse(wire.contains("私有地址") || wire.contains(gym.id) || wire.contains(home.id));
        Map<Integer,List<WeekProtocol.Item>> response = new TreeMap<>();
        for (int index : in.required()) {
            WeekProtocol.Day day = in.editable().get(index);
            String code = in.choices().entrySet().stream().filter(e -> e.getValue().muscle().equals(day.focus())
                    && day.gear().contains(e.getValue().gear())).findFirst().get().getKey();
            response.put(index, List.of(new WeekProtocol.Item(code, 2, 8, 10, 45)));
        }
        p.expand(d, response);
        assertTrue(p.missing(d).isEmpty());
        assertEquals("肩部", p.input(d, 2, null).editable().get(2).focus());
        Draft duplicate = WeekPlanner.derive(d);
        duplicate.plans[4].entries.clear();
        duplicate.plans[4].entries.add(p.entry(4, "push-up", 2, 8, 10, 45, null));
        assertThrows(IllegalArgumentException.class, () -> p.validate(duplicate));
        State result = sessions.applyWeek(state, preview(v, d));
        assertEquals(gym.id, result.plan("2026-12-30").venueId);
        assertEquals(home.id, result.plan("2027-01-01").venueId);
        assertEquals("练肩日", result.plan("2026-12-30").title);
        assertEquals(state.plan("2026-12-28").id, result.plan("2026-12-28").id);
        assertTrue(State.require(result.venues, home.id).active);
    }

    @Test public void fourSplitDoesNotRelaxUnreachableShoulderDayOrLeakUnselectedGear() {
        Answer days = new Answer(AVAILABILITY, "4");
        days.days.addAll(Arrays.asList(0, 1, 2, 3));
        View v = answer(form(), days);
        v = answer(v, new Answer(STYLE, "胸、背、肩、腿分日"));
        WeekPlanner p = planner(v);
        Draft d = p.blank(v.header().answers, v.header().zone);
        assertThrows(IllegalArgumentException.class, () -> p.input(d, null, null));
        assertTrue(repo.read().plans.isEmpty());
    }

    @Test public void fullAndSingleDayProtocolUseOnlyWhitelistedInputs() {
        View v = form();
        WeekPlanner p = planner(v);
        Draft d = p.blank(v.header().answers, v.header().zone);
        WeekProtocol.Input input = p.input(d, null, null);
        assertEquals(2, input.remaining());
        assertEquals(3, input.editable().size());
        String code = p.catalog.entrySet().stream().filter(e -> "push-up".equals(e.getValue().id))
                .findFirst().get().getKey();
        String response = """
                {"schema":"week.v1","routines":[{"ref":"A","items":[
                {"exercise":"CODE","sets":3,"unit":"reps","min":8,"max":10,"restSec":60}]}],
                "days":[{"index":0,"routine":"A"},{"index":2,"routine":"A"},{"index":4,"rest":true}]}
                """.replace("CODE", code);
        p.expand(d, WeekProtocol.parseWeek(input, response));
        assertEquals(1, p.input(d, 2, null).editable().size());
        String frozen = d.plans[0].id;
        p.expand(d, Map.of(2, Collections.singletonList(new WeekProtocol.Item(code, 1, 5, 5, 30))));
        assertEquals(frozen, d.plans[0].id);
        d.minutes.put(0, 1);
        assertThrows(IllegalArgumentException.class, () -> p.validate(d));
        assertTrue(repo.read().plans.isEmpty());
    }
}
