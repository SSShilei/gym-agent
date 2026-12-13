package com.shilei.gym.assistant;

import androidx.room.Room;
import com.shilei.gym.data.GymDatabase;
import com.shilei.gym.data.GymRepository;
import com.shilei.gym.data.Models.Preference;
import com.shilei.gym.data.State;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class CoachMemoryTest {
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-12-13T12:15:00Z"), ZoneId.of("Asia/Shanghai"));

    @Test public void temporaryAndAmbiguousInputsNeverProposeLongTermChanges() {
        for (String text : List.of("今天只有 30 分钟","那我只有30分钟呢？","这周只能练三天","这次不想练腿",
                "以后每次最多 45 分钟吗？","假如以后每次最多45分钟","以后每次热身20分钟",
                "以后每次至少45分钟","以后每次最多45分钟，今天只有30分钟","以后每次最多301分钟",
                "以后每次最多1450分钟","以后工作日和周末各45分钟","教练建议以后每次最多45分钟"))
            assertNull(text,CoachMemory.parse(text));
        assertEquals("今天只有 45 分钟",CoachMemory.parse("以后每次最多 45 分钟").once());
        assertNull(CoachMemory.parse(CoachMemory.parse("以后每次最多 45 分钟").once()));
        assertEquals("weekends",CoachMemory.parse("今后周末每次只练半小时").scope());
        assertEquals("goal",CoachMemory.parse("以后以增肌为目标").key());
    }

    @Test public void declineAndDismissOnlySuppressTheSameCandidateInThisConversation() {
        State s = new State();
        var offered = new CoachMemory.Offers();
        var intent = CoachMemory.parse("以后每次最多45分钟");
        assertTrue(offered.first(s.dataset,1,"a",intent,NOW));
        assertFalse(offered.first(s.dataset,1,"a",CoachMemory.parse("以后每天只练45分钟"),NOW));
        assertTrue(offered.first(s.dataset,1,"a",CoachMemory.parse("以后每天只练35分钟"),NOW));
        assertTrue(offered.first(s.dataset,1,"b",intent,NOW));
        assertTrue(s.local.isEmpty());
        assertTrue(s.preferences.isEmpty());
    }

    @Test public void equipmentAndExclusionsHaveDistinctKeysAndSurviveBackup() throws Exception {
        State s=new State();
        var unknown=CoachMemory.parse("以后不要安排这个动作");
        assertFalse(unknown.supported());
        assertThrows(IllegalArgumentException.class,()->CoachMemory.preview(s,unknown,7,NOW));
        for(String text:List.of("我一般喜欢用哑铃","以后别给我安排俯卧撑")) {
            var intent=CoachMemory.parse(text);
            assertTrue(intent.supported());
            assertNull(CoachMemory.parse(intent.once()));
            var proposal=CoachMemory.preview(s,intent,7,NOW);
            proposal.apply(s,7,NOW);
        }
        var restored=com.shilei.gym.backup.BackupCodec.decode(new java.io.ByteArrayInputStream(
                com.shilei.gym.backup.BackupCodec.encode(s)));
        assertEquals(2,restored.preferences.size());
        var task=new CoachTask();
        task.day="2026-12-14";
        assertEquals(2,task.preferences(restored).size());
        assertTrue(task.preferences(restored).stream().anyMatch(p->p.key.equals("exclude/"+p.value)));
        assertTrue(restored.local.isEmpty());
    }

    @Test public void undoNewGoalDoesNotTouchPlansOrRecreateItOnLateConfirmation() {
        State s = new State();
        var proposal = CoachMemory.preview(s,CoachMemory.parse("以后以增肌为目标"),7,NOW);
        proposal.apply(s,7,NOW);
        assertEquals("增肌",s.preferences.get(0).value);
        assertEquals("manual",s.preferences.get(0).source);
        proposal.undo(s);
        proposal.apply(s,7,NOW);
        assertTrue(s.plans.isEmpty());
        assertTrue(s.preferences.isEmpty());
        assertEquals(1,s.local.size());
        assertNull(s.local.get(0).payload);
    }

    @Test public void confirmedOnceSurvivesDeletionWithoutRevivingAndHonorsActiveScope() {
        var db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(),GymDatabase.class)
                .allowMainThreadQueries().build();
        try {
            var repo = new GymRepository(db);
            State s = repo.read();
            var proposal = CoachMemory.preview(s,CoachMemory.parse("以后工作日每次最多45分钟"),7,NOW);
            assertTrue(repo.read().preferences.isEmpty());
            State saved = repo.confirm(s,CoachMemory.RECEIPT,proposal.id(),n -> proposal.apply(n,7,NOW));
            assertEquals(1,saved.preferences.size());
            assertEquals("45",saved.preferences.get(0).value);
            assertTrue(saved.plans.isEmpty());
            var task = new CoachTask();
            task.day = "2026-12-13";
            assertTrue(task.preferences(saved).isEmpty());
            task.day = "2026-12-14";
            assertEquals(1,task.preferences(saved).size());
            State replay = repo.confirm(s,CoachMemory.RECEIPT,proposal.id(),n -> fail());
            assertEquals(saved.version,replay.version);
            State disabled = repo.write(saved,n -> { n.preferences.get(0).enabled = false; n.preferences.get(0).revision++; });
            assertTrue(task.preferences(disabled).isEmpty());
            assertThrows(IllegalStateException.class,()->proposal.undo(disabled));
            repo.write(disabled,n -> n.preferences.clear());
            assertTrue(repo.confirm(s,CoachMemory.RECEIPT,proposal.id(),n -> fail()).preferences.isEmpty());
        } finally { db.close(); }
    }

    @Test public void staleSnapshotsAndRevokedGrantCannotRememberAnything() {
        State s = new State();
        var offer = CoachMemory.preview(s,CoachMemory.parse("以后每次最多45分钟"),7,NOW);
        assertThrows(IllegalStateException.class,()->offer.apply(s,8,NOW));
        assertThrows(IllegalStateException.class,()->offer.apply(s,7,Clock.offset(NOW,Duration.ofDays(1))));
        assertThrows(IllegalStateException.class,()->offer.apply(s,7,NOW.withZone(ZoneId.of("UTC"))));
        assertThrows(IllegalStateException.class,()->offer.apply(new State(),7,NOW));
        s.version++;
        assertThrows(IllegalStateException.class,()->offer.apply(s,7,NOW));
        assertTrue(s.preferences.isEmpty());
        assertTrue(s.local.isEmpty());
    }

    @Test public void undoRestoresReplacedValueAndKeepsTheOriginalIdAndReplayGuard() {
        State s = new State();
        Preference original = new Preference();
        original.key = "minutes";
        original.value = "30";
        original.scope = "all";
        original.source = "manual";
        original.fromDay = "2026-12-13";
        s.preferences.add(original);
        var proposal = CoachMemory.preview(s,CoachMemory.parse("以后每次最多45分钟"),7,NOW);
        proposal.apply(s,7,NOW);
        assertEquals("45",original.value);
        proposal.undo(s);
        assertEquals("30",original.value);
        assertEquals("manual",original.source);
        assertEquals(3,original.revision);
        assertSame(original,s.preferences.get(0));
        proposal.apply(s,7,NOW);
        assertEquals("30",original.value);
        assertEquals(1,s.preferences.size());
    }
}
