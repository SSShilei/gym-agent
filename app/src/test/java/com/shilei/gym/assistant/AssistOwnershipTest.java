package com.shilei.gym.assistant;

import static org.junit.Assert.*;
import android.content.Context;
import android.os.Looper;
import androidx.room.Room;
import com.shilei.gym.CoachForeground;
import com.shilei.gym.agent.AgentRunner.*;
import com.shilei.gym.coach.AssistProtocol;
import com.shilei.gym.data.*;
import com.shilei.gym.security.Vault;
import com.shilei.gym.training.*;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class AssistOwnershipTest {
    private final List<Request> requests=new CopyOnWriteArrayList<>();
    private final CountDownLatch dispatched=new CountDownLatch(1), release=new CountDownLatch(1);
    private final String day=LocalDate.now().plusDays(2).toString();
    private GymDatabase db;
    private GymRepository repo;
    private State state;
    private AssistViewModel vm;
    private AssistViewModel.Send send;
    private boolean useTool;
    private int holdAt;

    private void enter(){
        ReflectionHelpers.callStaticMethod(CoachForeground.class,"enter",
                ReflectionHelpers.ClassParameter.from(Context.class,RuntimeEnvironment.getApplication()));
    }
    private void leave(){ ReflectionHelpers.callStaticMethod(CoachForeground.class,"leave"); }
    private void awaitIdle() throws Exception {
        for(int i=0;i<500;i++){
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if(!vm.busy)return;
            Thread.sleep(10);
        }
        fail(vm.status);
    }
    @Before public void setup(){
        var app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("private_cloud",0).edit()
                .putBoolean("enabled",true).putLong("version",9).putString("cipher","test-marker").commit();
        db=Room.inMemoryDatabaseBuilder(app,GymDatabase.class).allowMainThreadQueries().build();
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",db);
        repo=new GymRepository(db);
        state=repo.write(repo.read(),s->{
            var p=Training.editPlan(s,day);
            p.entries.add(Training.entry(s,"bench-press",3,60000,10,155));
            Training.applyPlan(s,p);
        });
        enter();
        vm=new AssistViewModel(app,(protocol,model)->new Model(){
            public void cancel(){release.countDown();}
            public int estimate(Request r){return 120;}
            public Reply complete(Request r,Runnable guard,Consumer<String> delta){
                guard.run();
                requests.add(r);
                if(r.attempt()==holdAt){
                    dispatched.countDown();
                    try{ release.await(5,TimeUnit.SECONDS); }
                    catch(InterruptedException ex){ throw new IllegalStateException(ex); }
                }
                if(useTool && r.attempt()==1)
                    return new Reply("",List.of(new Call("first","training_overview","{}")),null);
                return new Reply("{\"kind\":\"ANSWER\",\"text\":\"请核对实绩\"}",List.of(),null);
            }
        });
        vm.attach(state);
        vm.open(day);
        String question="分析训练";
        var protocol=new AssistProtocol(state,day,state.plan(day),null,List.of(),question,"",true);
        send=new AssistViewModel.Send(vm.session,vm.session.revision,"run",question,
                new Vault(app).model(),true,protocol,null);
    }
    @After public void close(){
        release.countDown();
        if(vm!=null)vm.onCleared();
        leave();
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",null);
        db.close();
        RuntimeEnvironment.getApplication().getSharedPreferences("private_cloud",0).edit().clear().commit();
    }

    private AssistViewModel.Send next(String id,boolean history){
        String text="继续 "+id;
        return new AssistViewModel.Send(vm.session,vm.session.revision,id,text,send.model(),history,
                new AssistProtocol(state,day,state.plan(day),null,List.of(),text,"",history),null);
    }
    private void allow() throws Exception {
        vm.offer(send);
        vm.allowConversation(state,send);
        awaitIdle();
        assertNotNull(vm.take(true,false));
        assertTrue(vm.granted());
    }

    @Test public void optingInCoversSixDeliberateMessagesWithoutExtraRequests()throws Exception{
        allow();
        for(int i=2;i<=6;i++){
            var turn=next("msg"+i,true);
            assertTrue(vm.continueMessage(state,turn));
            awaitIdle();
            assertSame(turn,vm.take(true,false).send());
            assertEquals(i,requests.size());
        }
        assertFalse(vm.granted());
        assertFalse(vm.continueMessage(state,next("seventh",true)));
        assertEquals(6,requests.size());
        assertEquals(state.version,repo.read().version);
    }
    @Test public void backgroundAndScopeChangeEndConversationConsent()throws Exception{
        allow();
        leave();
        enter();
        assertFalse(vm.continueMessage(state,next("return",true)));
        send=next("single",false);
        allow();
        assertFalse(vm.continueMessage(state,next("wider",true)));
        assertFalse(vm.granted());
        assertEquals(2,requests.size());
    }
    @Test public void tenMinuteLimitAndExplicitRevocation()throws Exception{
        allow();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(10));
        assertFalse(vm.continueMessage(state,next("late",true)));
        send=next("again",true);
        allow();
        vm.forgetGrant();
        assertFalse(vm.continueMessage(state,next("revoked",true)));
        assertEquals(2,requests.size());
    }

    @Test public void backgroundInvalidatesConfirmationAndOnlyOriginalModeConsumesOnce() throws Exception {
        vm.offer(send);
        assertTrue(vm.canConfirm(send));
        leave();
        enter();
        assertFalse(vm.canConfirm(send));
        assertThrows(IllegalStateException.class,()->vm.start(state,send));
        assertTrue(requests.isEmpty());
        vm.offer(send);
        vm.start(state,send);
        awaitIdle();
        assertTrue(vm.status,vm.hasResult());
        assertNull(vm.take(false,true));
        assertTrue(vm.hasResult());
        assertSame(send,vm.take(true,false).send());
        assertNull(vm.take(true,false));
        assertEquals(1,requests.size());
    }

    @Test public void interruptedAfterToolRoundResumesOnlyByConfirmationAndKeepsBudget() throws Exception {
        useTool=true;
        holdAt=2;
        vm.offer(send);
        vm.start(state,send);
        assertTrue(dispatched.await(5,TimeUnit.SECONDS));
        leave();
        release.countDown();
        awaitIdle();
        assertTrue(vm.status,vm.paused);
        assertFalse(vm.hasResult());
        assertSame(send,vm.suspended());
        enter();
        vm.attach(state);
        assertTrue(vm.offer(send).contains("最多还可请求 2 次"));
        assertEquals(2,requests.size());
        vm.start(state,send);
        awaitIdle();
        assertTrue(vm.status,vm.hasResult());
        assertEquals(3,requests.size());
        assertEquals(3,requests.get(2).attempt());
        assertEquals(requests.get(0).deadline(),requests.get(2).deadline());
        assertTrue(vm.progress,vm.progress.contains("近 28 天 · 0 场有效训练"));
        vm.open(LocalDate.now().toString());
        assertFalse(vm.hasResult());
        assertTrue(vm.trace.details().isBlank());
        assertFalse(vm.active(send));
    }

    @Test public void firstRequestInterruptedCannotContinueToolsOrRememberAPause() throws Exception {
        useTool=true;
        holdAt=1;
        vm.offer(send);
        vm.start(state,send);
        assertTrue(dispatched.await(5,TimeUnit.SECONDS));
        leave();
        enter(); // A fast foreground return does not revalidate a queued tool call.
        release.countDown();
        awaitIdle();
        assertFalse(vm.hasResult());
        assertFalse(vm.paused);
        assertNull(vm.suspended());
        assertEquals(send.question(),vm.retryText);
        assertEquals(1,requests.size());
        assertFalse(vm.progress.contains("训练概况"));
    }

    @Test public void committedReceiptRecoveredAfterMissedDeliverySurvivesUnrelatedVersionChange(){
        Clock clock=Clock.systemDefaultZone();
        var edit=new CoachFollow.Edit(state.plan(day).entries.get(0).id,2,null,null);
        var proposal=vm.session.propose(state,0,List.of(edit),List.of(),clock);
        vm.session.stage(proposal);
        vm.awaitingReceipt=proposal;
        repo.confirm(state,CoachFollow.RECEIPT,proposal.id(),s->CoachFollow.apply(s,proposal,false,clock));
        vm.attach(repo.read());
        assertSame(proposal,vm.applied);
        assertFalse(vm.receipt.isBlank());
        assertNull(vm.session.preview());
        var latest=repo.write(repo.read(),s->{
            var meal=new Models.Meal();
            meal.day=LocalDate.now().toString();
            meal.type="晚餐";
            s.meals.add(meal);
        });
        vm.attach(latest);
        assertSame(proposal,vm.applied);
        assertEquals(CoachFollow.receipt(latest,proposal.id()),vm.receipt);
        assertTrue(requests.isEmpty());
    }
}
