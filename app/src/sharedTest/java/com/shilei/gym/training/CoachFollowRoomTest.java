package com.shilei.gym.training;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.room.Room;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.gson.Gson;
import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import org.junit.*;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.time.*;
import java.util.List;
import static com.shilei.gym.training.Training.*;
import static com.shilei.gym.training.CoachFollow.*;
import static org.junit.Assert.*;

/** Exercises Room migration, interrupted UI acknowledgement and two restarts in an isolated file. */
@RunWith(AndroidJUnit4.class)
public class CoachFollowRoomTest {
    // Robolectric embeds the method name in its temp path. Leave space for SQLite sidecars.
    private final String name = "cf-"+Models.id().substring(0,12);
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private GymDatabase db;
    private final Clock mon = Clock.fixed(LocalDate.now(ZoneOffset.UTC).with(DayOfWeek.MONDAY)
            .atTime(10,0).toInstant(ZoneOffset.UTC),ZoneOffset.UTC);
    private final Clock wed = Clock.offset(mon, Duration.ofDays(2));
    private final Clock next = Clock.offset(mon,Duration.ofDays(7));
    private final String day = LocalDate.now(wed).toString();

    private GymRepository open() {
        if (db != null) db.close();
        db = Room.databaseBuilder(context,GymDatabase.class,name).allowMainThreadQueries()
                .addMigrations(GymDatabase.MIGRATION_1_2).build();
        return new GymRepository(db);
    }

    @After public void close() {
        if (db != null) db.close();
        context.deleteDatabase(name);
    }

    private Plan legacyPlan() {
        State s = new State();
        Plan plan = editPlan(s,day);
        plan.entries.add(entry(s,"bench-press",3,60000,10,155));
        plan.entries.add(entry(s,"cable-row",3,20000,10,155));
        plan.entries.add(entry(s,"lateral-raise",3,5000,10,155));
        plan.entries.add(entry(s,"dumbbell-curl",3,8000,10,155));
        try (SQLiteDatabase old = context.openOrCreateDatabase(name,0,null)) {
            old.execSQL("CREATE TABLE records (kind TEXT NOT NULL,id TEXT NOT NULL,json TEXT NOT NULL,day TEXT,slot TEXT,PRIMARY KEY(kind,id))");
            old.execSQL("CREATE UNIQUE INDEX index_records_slot ON records(slot)");
            old.execSQL("CREATE INDEX index_records_kind_day ON records(kind,day)");
            old.execSQL("CREATE TABLE work (setId TEXT NOT NULL,sessionId TEXT,exerciseId TEXT,load TEXT,timed INTEGER NOT NULL,"
                    +"endedAt INTEGER NOT NULL,revision INTEGER NOT NULL,count INTEGER NOT NULL,grams INTEGER,PRIMARY KEY(setId))");
            old.execSQL("CREATE INDEX index_work_exerciseId_endedAt ON work(exerciseId,endedAt)");
            old.execSQL("CREATE INDEX index_work_sessionId ON work(sessionId)");
            old.setVersion(1);
            old.execSQL("INSERT INTO records VALUES ('dataset',?,'42',null,'dataset')",new Object[]{s.dataset});
            old.execSQL("INSERT INTO records VALUES ('plan',?,?,?,?)",new Object[]{
                    plan.id,new Gson().toJson(plan),day,"plan/"+day});
        }
        return plan;
    }

    @Test public void undoAndReplayDoNotReopenFollowUpAfterRestart() {
        Plan legacy = legacyPlan();
        GymRepository repo = open();
        State before = repo.read();
        Preview p = preview(before,day,30,List.of(),List.of(),mon);
        State changed = repo.confirm(before,RECEIPT,p.id(),s -> apply(s,p,true,mon));
        assertEquals(1,reviews(changed,mon).size());
        repo.write(changed,s -> undo(s,p,mon));
        GymRepository restarted = open();
        State replayed = restarted.confirm(before,RECEIPT,p.id(),s -> fail("过期确认再次执行"));
        assertTrue(receipt(replayed,p.id()).contains("已撤销"));
        assertTrue(reviews(replayed,wed).isEmpty());
        assertEquals(legacy.id,replayed.plan(day).id);
        assertEquals(3,replayed.plan(day).revision);
        assertEquals(legacy.entries.get(3).sets.get(2).id,replayed.plan(day).entries.get(3).sets.get(2).id);
    }

    private enum Decision { DISCARD, APPLY, OBSERVE, APPLY_AND_REVIEW }

    @Test public void m7DiscardDoesNotCommit() { handoff(Decision.DISCARD); }
    @Test public void m7ApplyChangesOnlyPlan() { handoff(Decision.APPLY); }
    @Test public void m7ObserveCommitsOnlyWatchAndReceipt() { handoff(Decision.OBSERVE); }
    @Test public void m7ApplyAndReviewCommitTogether() { handoff(Decision.APPLY_AND_REVIEW); }

    /** Each choice begins in a fresh file. Roll back after all writes, then lose the UI
     * acknowledgement after a real commit and repeat confirmation against the original version. */
    private void handoff(Decision choice) {
        Plan legacy = legacyPlan();
        GymRepository repo = open();
        State before = repo.read();
        boolean change = choice == Decision.APPLY || choice == Decision.APPLY_AND_REVIEW;
        boolean follow = choice == Decision.OBSERVE || choice == Decision.APPLY_AND_REVIEW;
        Preview proposal = preview(before,day,30,List.of(),List.of(),mon);
        assertTrue(proposal.changed());
        Preview selected = choice == Decision.OBSERVE ? observe(before,proposal,mon) : proposal;
        assertEquals(0,before.local.size());
        assertTrue(reviews(before,mon).isEmpty());
        if (choice == Decision.DISCARD) {
            State discarded = open().read();
            assertEquals(before.version,discarded.version);
            assertEquals(legacy.revision,discarded.plan(day).revision);
            assertTrue(discarded.local.isEmpty());
            assertTrue(reviews(discarded,mon).isEmpty());
            return;
        }
        assertThrows(IllegalStateException.class,() -> repo.confirm(before,RECEIPT,selected.id(),s -> {
            apply(s,selected,follow,mon);
            throw new IllegalStateException("模拟事务中断");
        }));
        State rolledBack = repo.read();
        assertEquals(before.version,rolledBack.version);
        assertEquals(legacy.revision,rolledBack.plan(day).revision);
        assertTrue(rolledBack.local.isEmpty());
        assertTrue(reviews(rolledBack,mon).isEmpty());
        repo.confirm(before,RECEIPT,selected.id(),s -> apply(s,selected,follow,mon));
        GymRepository restarted = open();
        State saved = restarted.read();
        String acknowledgement = receipt(saved,selected.id());
        assertFalse(acknowledgement.isEmpty());
        State replay = restarted.confirm(before,RECEIPT,selected.id(),s -> fail("重复提交"));
        assertEquals(acknowledgement,receipt(replay,selected.id()));
        assertEquals(before.version+1,replay.version);
        assertEquals(legacy.revision+(change ? 1 : 0),replay.plan(day).revision);
        assertEquals(change ? 2 : 3,PlanFill.groupCount(replay.plan(day).entries.get(3)));
        assertEquals(follow ? 1 : 0,reviews(replay,mon).size());
        assertEquals(1,replay.local.stream().filter(l -> RECEIPT.equals(l.kind)).count());
        assertTrue(replay.preferences.isEmpty());
        assertTrue(replay.sessions.isEmpty());
        if (choice == Decision.OBSERVE) {
            Gson gson = new Gson();
            assertEquals(gson.toJson(before.plan(day)),gson.toJson(replay.plan(day)));
            assertTrue(acknowledgement.contains("仅观察原计划"));
            assertThrows(IllegalStateException.class,() -> restarted.confirm(before,RECEIPT,proposal.id(),
                    s -> apply(s,proposal,true,mon)));
            assertEquals(selected.id(),reviews(restarted.read(),mon).get(0).id());
        }
    }

    private Review checkViews(State state, String id) {
        var coach = reviews(state,next);
        assertEquals(1,coach.size());
        Review summary = coach.get(0);
        assertEquals(id,summary.id());
        assertEquals(coach,reviews(state,next));
        // Both calendar and report use the same training date, regardless of the current week.
        var report = reviewsFor(state,day,next);
        var calendar = reviewsFor(state,LocalDate.parse(summary.nextDay()).minusWeeks(1).toString(),next);
        assertEquals(report,calendar);
        assertEquals(1,report.size());
        assertEquals(summary.id(),report.get(0).id());
        assertEquals(summary.sessionId(),report.get(0).sessionId());
        assertEquals(summary.ready(),report.get(0).ready());
        assertTrue(summary.summary().startsWith(report.get(0).summary()));
        assertEquals(1,state.local.stream().filter(l -> RECEIPT.equals(l.kind)).count());
        return summary;
    }

    @Test public void m8WatchLifecycle() {
        Plan legacy = legacyPlan();
        GymRepository repo = open();
        State before = repo.read();
        Preview proposal = preview(before,day,30,List.of(
                new Edit(legacy.entries.get(0).id,null,8,null)),List.of(),mon);
        String id=proposal.id();
        repo.confirm(before,RECEIPT,id,s -> apply(s,proposal,true,mon));
        GymRepository restarted = open();
        State waiting = restarted.read();
        assertFalse(checkViews(waiting,id).ready());
        assertEquals(waiting.version,restarted.read().version);
        long expiry = waiting.local(RECEIPT,id).expiresAt;
        assertEquals(LocalDate.now(mon).plusWeeks(2).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),expiry);

        // A Wednesday record arrives after the next-week review was already opened.
        State late = restarted.write(waiting,s -> {
            Time started = new Time(wed.millis(),1,1,"UTC");
            Session w = start(s,s.plan(day),started);
            for (Entry entry : w.entries) for (SetRow row : entry.sets)
                complete(s,w.id,row.id,row.grams,row.count,started);
            finish(s,w.id,false,new Time(started.wall()+28*60000,28*60000+1,1,"UTC"));
        });
        Review result = checkViews(late,id);
        assertTrue(result.summary().contains("28 分钟"));
        assertTrue(result.summary().contains("按约定"));
        String session = result.sessionId();
        SetRow row = late.sessions.get(0).entries.get(0).sets.get(0);
        assertEquals(8,(int)row.actualCount);
        State corrected = restarted.write(late,s -> correct(s,session,row.id,row.grams,7));
        assertTrue(checkViews(corrected,id).summary().contains("未完整执行"));
        State repaired = restarted.write(corrected,s -> correct(s,session,row.id,row.grams,8));
        assertTrue(checkViews(repaired,id).summary().contains("按约定"));
        State feedback = restarted.write(repaired,s -> feedback(s,id,"计时不准"));
        assertTrue(checkViews(feedback,id).summary().contains("用时无法核对"));
        assertEquals(repaired.sessions.get(0).revision,feedback.sessions.get(0).revision);
        State hidden = restarted.write(feedback,s -> pause(s,id,true,next));
        assertEquals(day,paused(hidden,next).get(id));
        assertTrue(reviewsFor(hidden,day,next).isEmpty());
        assertTrue(choices(hidden,id,next).isEmpty());
        GymRepository resumed = open();
        State paused = resumed.read();
        assertTrue(reviews(paused,next).isEmpty());
        State visible = resumed.write(paused,s -> pause(s,id,false,next));
        assertTrue(checkViews(visible,id).summary().contains("用时无法核对"));
        State deleted = resumed.write(visible,s -> deleteHistory(s,session));
        assertFalse(checkViews(deleted,id).ready());
        assertFalse(checkViews(deleted,id).summary().contains("28 分钟"));
        State pausedAgain = resumed.write(deleted,s -> pause(s,id,true,next));
        Clock lastInstant=Clock.fixed(Instant.ofEpochMilli(expiry-1),ZoneOffset.UTC);
        Clock expired=Clock.fixed(Instant.ofEpochMilli(expiry),ZoneOffset.UTC);
        assertTrue(paused(pausedAgain,lastInstant).containsKey(id));
        assertTrue(paused(pausedAgain,expired).isEmpty());
        assertThrows(IllegalArgumentException.class,() ->
                resumed.write(pausedAgain,s -> pause(s,id,false,expired)));
        State finalState = resumed.read();
        assertEquals(2,finalState.plan(day).revision);
        assertTrue(reviews(finalState,expired).isEmpty());
        assertTrue(finalState.sessions.isEmpty());
        assertNull(finalState.plan(result.nextDay()));
    }

    @Test public void migrateApplyOnceRestartReviewAndRestoreWithoutLeakingWatch() throws Exception {
        Plan legacy = legacyPlan();
        GymRepository repo = open();
        State before = repo.read();
        assertEquals(42,before.version);
        assertEquals(legacy.id,before.plan(day).id);
        Preview p = preview(before,day,30,List.of(),List.of(),mon);
        assertThrows(IllegalStateException.class,() -> repo.confirm(before,RECEIPT,p.id(),s -> {
            apply(s,p,true,mon);
            throw new IllegalStateException("模拟提交前中断");
        }));
        assertEquals(1,repo.read().plan(day).revision);
        assertTrue(reviews(repo.read(),mon).isEmpty());
        State saved = repo.confirm(before,RECEIPT,p.id(),s -> apply(s,p,true,mon));
        assertEquals(2,saved.plan(day).revision);

        GymRepository restarted = open();
        State retry = restarted.confirm(before,RECEIPT,p.id(),s -> fail("重复回调"));
        assertEquals(saved.version,retry.version);
        assertEquals(1,reviews(retry,wed).size());
        restarted.write(retry,s -> {
            Time time = new Time(wed.millis(),1,1,"UTC");
            Session w = start(s,s.plan(day),time);
            for (Entry e : w.entries) for (SetRow r : e.sets)
                complete(s,w.id,r.id,r.grams,r.count,time);
            finish(s,w.id,false,new Time(time.wall()+28*60000,28*60000+1,1,"UTC"));
        });
        GymRepository finalRepo = open();
        State result = finalRepo.read();
        assertTrue(reviews(result,next).get(0).summary().contains("28 分钟"));
        assertTrue(reviews(result,next).get(0).summary().contains("按约定"));
        assertNull(result.plan(LocalDate.now(wed).plusWeeks(1).toString()));
        State archive = BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(result)));
        State restored = finalRepo.replace(result,archive);
        assertEquals(1,restored.sessions.size());
        assertTrue(reviews(restored,next).isEmpty());
        assertNull(restored.local(RECEIPT,p.id()));
        assertThrows(IllegalStateException.class,() ->
                finalRepo.confirm(before,RECEIPT,p.id(),s -> apply(s,p,true,mon)));
    }
}
