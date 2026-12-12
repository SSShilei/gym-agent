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
            d.plans[i].entries.add(p.entry("push-up", 3, 8, 10, 60, null));
        }
        return d;
    }
    private View preview(View v, Draft d) { return sessions.preview(v, d, "七天", null, () -> true); }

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
        changed.plans[2].entries.add(planner(first).entry("push-up", 1, 5, 8, 45, null));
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
        repo.replace(repo.read(), new State());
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
