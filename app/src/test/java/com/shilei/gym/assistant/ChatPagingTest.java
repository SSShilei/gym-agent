package com.shilei.gym.assistant;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.content.SharedPreferences;
import android.os.Looper;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.SavedStateHandle;
import androidx.room.Room;
import com.shilei.gym.data.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

/** Real Room ordering and ViewModel handoff. No network client is created. */
@RunWith(RobolectricTestRunner.class)
public class ChatPagingTest {
    private GymDatabase db;
    private State source;
    private ChatViewModel chat;
    private ConversationStore store;
    private SharedPreferences preferences;
    private static final String THREAD = "synthetic-dialogue";

    @Before public void init() {
        var app = RuntimeEnvironment.getApplication();
        db = Room.inMemoryDatabaseBuilder(app,GymDatabase.class).allowMainThreadQueries().build();
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",db);
        source = new GymRepository(db).read();
        store = new ConversationStore(db);
        preferences = app.getSharedPreferences("private_cloud",0);
        preferences.edit().putBoolean("enabled",true).putLong("version",7).putString("cipher","fixture").commit();
        chat = new ChatViewModel(app,new SavedStateHandle());
    }
    @After public void close() {
        chat.onCleared();
        preferences.edit().clear().commit();
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",null);
        db.close();
    }

    private void insert(String id,int size,int corrupted,long consent) {
        store.edit(source.dataset,id,0,c -> {
            var h = new DailyThreads.Header();
            h.consent = consent;
            h.title = "训练问答";
            h.taskKind = "chat";
            h.day = "2026-12-13";
            h.status = "已答复";
            c.thread.payload = CoachTask.JSON.toJson(h);
            for (int i=1;i<=size;i++) {
                var row = new Conversation.MessageRow();
                row.sequence = 1000L*i + i*i;
                row.payload = i == corrupted ? "{" : CoachTask.JSON.toJson(new DailyThreads.Turn("问题"+i,"回答"+i));
                c.messages.add(row);
            }
        });
    }
    private static void await(BooleanSupplier done) throws InterruptedException {
        for (int i=0;i<500;i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if (done.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("等待异步结果超时");
    }
    private static <T> T result(LiveData<T> data) throws InterruptedException {
        var delivered = new AtomicBoolean();
        androidx.lifecycle.Observer<T> observer = unused -> delivered.set(true);
        data.observeForever(observer);
        try {
            await(delivered::get);
            return data.getValue();
        } finally {
            data.removeObserver(observer);
        }
    }
    private ChatViewModel.Page open() throws InterruptedException {
        chat.request(ChatViewModel.route("daily",THREAD));
        chat.attach(source);
        await(() -> chat.page.getValue()!=null);
        var page = chat.page.getValue();
        assertNotNull(page.card());
        return page;
    }

    @Test public void sparseSequencesPageInAscendingOrderAndPrepareUsesAllTurns() throws Exception {
        insert(THREAD,29,-1,7);
        var page = open();
        var turns = page.card().turns();
        assertEquals(ChatViewModel.WINDOW + 1,turns.size());
        assertEquals("问题17",turns.get(0).question());
        assertEquals("问题29",turns.get(12).question());
        var middle = result(chat.older(page,12));
        assertEquals(13,middle.size());
        assertEquals("问题5",middle.get(0).question());
        assertEquals("问题17",middle.get(12).question());
        var first = result(chat.older(page,24));
        assertEquals(5,first.size());
        assertEquals("问题1",first.get(0).question());
        assertEquals("问题5",first.get(4).question());
        assertEquals(List.of(),result(chat.older(page,29)));
        assertEquals("训练问答 · 问题1",result(chat.history()).rows().get(0).title());
        chat.compose("再讲讲",page.card());
        var task = result(chat.prepare(chat.page.getValue(),chat.question));
        assertNotNull(task);
        assertEquals(30,task.dialogueRound);
        assertEquals(THREAD,task.threadId);
        assertEquals(1,task.threadRevision);
        assertEquals(29,store.read(source.dataset,THREAD).messages.size());
    }

    @Test public void listAndLatestPageDoNotDecodeOldBodiesOrUnauthorizedTitles() throws Exception {
        insert(THREAD,30,2,7);
        insert("revoked",1,1,6);
        var page = open();
        var items = result(chat.history()).rows();
        assertEquals(2,items.size());
        assertTrue(items.stream().anyMatch(row -> "训练问答".equals(row.title()) && row.id().equals("revoked")));
        assertTrue(items.stream().anyMatch(row -> "训练问答 · 问题1".equals(row.title())));
        assertEquals(13,page.card().turns().size());
        assertNull(result(chat.older(page,24)));
        assertNull(result(chat.prepare(page,"继续")));
    }

    @Test public void changesInRevisionGrantOrOwnerRejectOldWork() throws Exception {
        insert(THREAD,16,-1,7);
        var page = open();
        store.edit(source.dataset,THREAD,page.card().revision(),c -> {});
        assertNull(result(chat.older(page,12)));
        assertNull(result(chat.prepare(page,"继续")));
        chat.compose("新对话",null);
        assertNull(result(chat.older(page,12)));
        var first = chat.page.getValue();
        assertEquals(1,result(chat.prepare(first,chat.question)).dialogueRound);
        assertNotNull(result(chat.usage()));
        preferences.edit().putLong("version",8).commit();
        assertNull(result(chat.prepare(first,chat.question)));
    }
}
