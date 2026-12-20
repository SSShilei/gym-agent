package com.shilei.gym.assistant;

import static org.junit.Assert.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.room.Room;
import com.shilei.gym.*;
import com.shilei.gym.agent.AgentRunner.*;
import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.data.*;
import com.shilei.gym.training.*;
import java.time.LocalDate;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w320dp-h640dp-night")
public class AssistPageTest {
    private GymDatabase db;
    private GymRepository repository;
    private View root;
    private final String day=LocalDate.now().plusDays(2).toString();

    @Before public void setup(){
        // Robolectric swaps Application instances between cases. AndroidX caches the first factory.
        ReflectionHelpers.setStaticField(ViewModelProvider.AndroidViewModelFactory.class,"_instance",null);
        var app=RuntimeEnvironment.getApplication();
        db=Room.inMemoryDatabaseBuilder(app,GymDatabase.class).allowMainThreadQueries().build();
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",db);
        repository=new GymRepository(db);
        repository.write(repository.read(),s->{
            var p=Training.editPlan(s,day);
            p.entries.add(Training.entry(s,"bench-press",3,60000,10,155));
            p.entries.add(Training.entry(s,"cable-row",3,20000,10,155));
            p.entries.add(Training.entry(s,"lateral-raise",3,5000,10,155));
            p.entries.add(Training.entry(s,"dumbbell-curl",3,8000,10,155));
            for(var e:p.entries)e.warmupEnabled=false;
            Training.applyPlan(s,p);
        });
    }
    @After public void close(){
        ReflectionHelpers.setStaticField(ViewModelProvider.AndroidViewModelFactory.class,"_instance",null);
        ReflectionHelpers.setStaticField(GymDatabase.class,"instance",null);
        db.close();
    }
    private View find(View parent,String text){
        if(parent instanceof TextView t && text.equals(t.getText().toString()))return t;
        if(parent instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            var v=find(group.getChildAt(i),text);
            if(v!=null)return v;
        }
        return null;
    }
    private void await(BooleanSupplier done,String label)throws Exception{
        for(int i=0;i<500;i++){
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if(done.getAsBoolean())return;
            Thread.sleep(10);
        }
        fail(label);
    }
    private void click(String label)throws Exception{
        await(()->find(root,label)!=null,label);
        assertTrue(find(root,label).performClick());
    }
    private CoachFragment enter(MainActivity activity)throws Exception{
        root=activity.getWindow().getDecorView();
        root.findViewById(R.id.coach).performClick();
        await(()->find(root,"帮我安排训练")!=null,"home");
        root.findViewById(R.id.coach22_more).performClick();
        option("教练技能  ›");
        option("调整训练");
        await(()->find(root,"试排 30 分钟")!=null,"plan selected");
        var nav=(NavHostFragment)activity.getSupportFragmentManager().findFragmentById(R.id.nav_host);
        return (CoachFragment)nav.getChildFragmentManager().getPrimaryNavigationFragment();
    }

    private void option(String title)throws Exception{
        await(()->find(ShadowDialog.getLatestDialog().getWindow().getDecorView(),title)!=null,title);
        find(ShadowDialog.getLatestDialog().getWindow().getDecorView(),title).performClick();
    }
    private AlertDialog dialog(){return (AlertDialog)ShadowDialog.getLatestDialog();}
    private void submit(CoachFragment page,String text){
        page.composeText(text);
        assertTrue(root.findViewById(R.id.coach22_send).performClick());
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    }

    @Test public void m7Discard()throws Exception{handoff("放弃预览",false,false);}
    @Test public void m7PlanOnly()throws Exception{handoff("只改 "+day,true,false);}
    @Test public void m7Observe()throws Exception{handoff("只观察原计划",false,true);}
    @Test public void m7ApplyAndReview()throws Exception{handoff("应用 "+day+" 并复查一次",true,true);}
    private void handoff(String button,boolean edit,boolean follow)throws Exception{
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("private_cloud",0);
        prefs.edit().putString("cipher","test-marker").putLong("version",9).putBoolean("enabled",true).commit();
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            var page=enter(activity.get());
            var vm=new ViewModelProvider(page).get(AssistViewModel.class);
            var calls=new AtomicInteger();
            AssistViewModel.Client fake=(protocol,model)->new Model(){
                public void cancel(){}
                public int estimate(Request r){return 850;}
                public Reply complete(Request r,Runnable guard,Consumer<String> delta){
                    guard.run();
                    String result=calls.incrementAndGet()==1?"{\"kind\":\"SHORTEN\",\"minutes\":30}"
                            :"{\"kind\":\"ANSWER\",\"text\":\"请核对预览\"}";
                    return new Reply(result,List.of(),null);
                }
            };
            ReflectionHelpers.setField(vm,"client",fake);
            var baseline=repository.read();
            submit(page,"这天缩到半小时");
            await(()->!vm.busy && vm.session.preview()!=null,"ready");
            var prior=vm.session.preview();
            submit(page,"好");
            await(()->!vm.busy && vm.session.turns().size()==2,"verbal approval");
            assertSame(prior,vm.session.preview());
            assertFalse(WeekSessions.BUSY.get());
            assertEquals(baseline.version,repository.read().version);
            assertTrue(CoachFollow.reviews(repository.read(),Clock.systemDefaultZone()).isEmpty());
            if(button.equals("只观察原计划")){
                click("更多调整");
                option(button);
            }else click(button);
            if(!edit && follow)dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            if(edit && follow){
                activity.recreate();
                root=activity.get().getWindow().getDecorView();
            }
            if(edit || follow)await(()->find(root,"操作回执")!=null,"handoff");
            else await(()->vm.session.preview()==null,"discard");
            State saved=repository.read();
            assertEquals(baseline.plan(day).revision+(edit?1:0),saved.plan(day).revision);
            assertEquals(follow?1:0,CoachFollow.reviews(saved,Clock.systemDefaultZone()).size());
            assertEquals(edit||follow?1:0,saved.local.stream().filter(l->CoachFollow.RECEIPT.equals(l.kind)).count());
            assertTrue(saved.sessions.isEmpty() && saved.preferences.isEmpty());
            assertEquals(2,calls.get());
        } finally {prefs.edit().clear().commit();}
    }

    @Test public void foregroundTabRetainsOriginalRunAndDraft()throws Exception{
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("private_cloud",0);
        prefs.edit().putString("cipher","test-marker").putLong("version",9).putBoolean("enabled",true).commit();
        var gate=new java.util.concurrent.CountDownLatch(1);
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            var page=enter(activity.get());
            var vm=new ViewModelProvider(page).get(AssistViewModel.class);
            var calls=new AtomicInteger();
            AssistViewModel.Client fake=(protocol,model)->new Model(){
                public int estimate(Request r){return 800;}
                public void cancel(){gate.countDown();}
                public Reply complete(Request r,Runnable guard,Consumer<String> delta){
                    calls.incrementAndGet();
                    try{gate.await(12,java.util.concurrent.TimeUnit.SECONDS);}
                    catch(InterruptedException e){Thread.currentThread().interrupt();}
                    guard.run();
                    return new Reply("{\"kind\":\"ANSWER\",\"text\":\"模拟结果只交付一次\"}",List.of(),null);
                }
            };
            ReflectionHelpers.setField(vm,"client",fake);
            submit(page,"最近有进步吗");
            await(()->calls.get()==1,"model started");
            page.composeText("未发送的新要求");
            root.findViewById(R.id.coach22_history).performClick();
            await(()->ShadowDialog.getLatestDialog() instanceof CoachOverlays,"drawer");
            ShadowDialog.getLatestDialog().dismiss();
            assertTrue(vm.busy);
            root.findViewById(R.id.history).performClick();
            await(()->root.findViewById(R.id.coach22_input)==null,"off tab");
            assertTrue(vm.busy);
            gate.countDown();
            await(()->!vm.busy,"settled in foreground");
            root.findViewById(R.id.coach).performClick();
            await(()->find(root,"模拟结果只交付一次")!=null,"return to task");
            assertEquals("未发送的新要求",((EditText)root.findViewById(R.id.coach22_input)).getText().toString());
            assertEquals(1,calls.get());
            assertEquals(1,vm.session.turns().size());
        } finally {gate.countDown();prefs.edit().clear().commit();}
    }

    @Test @Config(sdk=34,qualifiers="w320dp-h640dp-night")
    public void skillsDrawerAndOfflineFirstStep()throws Exception{
        var app=RuntimeEnvironment.getApplication();
        var settings=app.getResources().getConfiguration();
        var large=new android.content.res.Configuration(settings);
        large.fontScale=1.35f;
        app.getResources().updateConfiguration(large,app.getResources().getDisplayMetrics());
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            root=activity.get().getWindow().getDecorView();
            root.findViewById(R.id.coach).performClick();
            await(()->find(root,"帮我安排训练")!=null,"welcome");
            assertEquals(3,CoachSkill.HOME.size());
            assertEquals(5,Arrays.stream(CoachSkill.values()).map(s->s.id).distinct().count());
            for(var skill:CoachSkill.HOME)assertNotNull(find(root,skill.title));
            assertNull(find(root,"试排 30 分钟"));
            assertNull(find(root,"调整训练"));
            var start=repository.read();
            for(var skill:CoachSkill.values()){
                var input=(EditText)root.findViewById(R.id.coach22_input);
                input.setText("保留我的草稿");
                root.findViewById(R.id.coach22_more).performClick();
                option("教练技能  ›");
                option(skill.title);
                String result=switch(skill){
                    case REVIEW,RECENT->"没有可复盘的有效场次";
                    case PLAN->"完整周排课";
                    case ADJUST->"试排 30 分钟";
                    case NEXT->"选择训练日与查看决定";
                };
                await(()->find(root,result)!=null,skill.id);
                assertEquals("保留我的草稿",input.getText().toString());
                root.findViewById(R.id.coach22_new).performClick();
                await(()->find(root,"今天想怎么练？")!=null,"new");
                assertEquals("",input.getText().toString());
            }
            assertEquals(start.version,repository.read().version);
            assertTrue(new ConversationStore(db).list(start.dataset).isEmpty());
        }
    }

    @Test public void searchAndManageHistoryOnDeviceOnly()throws Exception{
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            var first=new ChatViewModel.Item("a",1,true,"卧推复盘","历史",System.currentTimeMillis(),false);
            var second=new ChatViewModel.Item("b",1,false,"下周安排","排课",1,false);
            var selected=new ArrayList<String>();
            for(boolean manage:List.of(false,true)){
                var drawer=new CoachOverlays(activity.get());
                drawer.drawer(List.of(first,second),"a",()->fail("new"),row->selected.add(row.id()),
                        row->selected.add("manage-"+row.id()),()->fail("goals"),()->fail("settings"));
                View decor=drawer.getWindow().getDecorView();
                assertTrue(find(decor,first.title()).isSelected());
                var search=(EditText)find(decor,"");
                search.setText("不匹配");
                assertNotNull(find(decor,"没有匹配的会话"));
                search.setText("排课");
                assertNull(find(decor,first.title()));
                assertNotNull(find(decor,second.title()));
                search.setText("");
                if(manage)assertTrue(find(decor,first.title()).performLongClick());
                else assertTrue(find(decor,second.title()).performClick());
                assertFalse(drawer.isShowing());
            }
            assertEquals(List.of("b","manage-a"),selected);
        }
    }

    @Test public void removingFocusInvalidatesConsentAndProjection()throws Exception{
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("private_cloud",0);
        prefs.edit().putString("cipher","test-marker").putLong("version",9).putBoolean("enabled",true).commit();
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            var page=enter(activity.get());
            var vm=new ViewModelProvider(page).get(AssistViewModel.class);
            var refs=new ViewModelProvider(page).get(ChatViewModel.class).references;
            var sent=new ArrayList<String>();
            AssistViewModel.Client fake=(protocol,model)->new Model(){
                public void cancel(){}
                public int estimate(Request r){return 1000;}
                public Reply complete(Request r,Runnable guard,Consumer<String> delta){
                    guard.run();
                    assertFalse(r.tools());
                    sent.add(ReflectionHelpers.getField(protocol,"projection").toString());
                    return new Reply("{\"kind\":\"ANSWER\",\"text\":\"已核对范围\"}",List.of(),null);
                }
            };
            ReflectionHelpers.setField(vm,"client",fake);
            var p=page.snapshot().plan(day);
            refs.select(page.snapshot(),p,p.entries.get(1));
            page.composeText("看一下安排");
            root.findViewById(R.id.coach22_send).performClick();
            assertTrue(((TextView)dialog().findViewById(android.R.id.message)).getText().toString().contains(" · 当前"));
            refs.removeEntry();
            dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertTrue(sent.isEmpty());
            assertEquals("看一下安排",page.typed());
            submit(page,"看一下安排");
            await(()->!vm.busy && sent.size()==1,"one approved request");
            assertFalse(sent.get(0).contains("\"focus\""));
            assertFalse(sent.get(0).contains(p.entries.get(1).id));
            assertTrue(refs.empty());
        } finally {prefs.edit().clear().commit();}
    }

    @Test public void referenceBoundToRevisionAndEntryNotName(){
        var state=repository.read();
        var p=state.plan(day);
        var second=Training.entry(state,"bench-press",3,60000,10,155);
        p.entries.add(second);
        var refs=new CoachReferences();
        refs.select(state,p,second);
        var task=new AssistSession(AssistSession.Scope.of(state,4,Clock.systemDefaultZone()),day);
        assertEquals(second.id,refs.focus(state,task));
        refs.removeEntry();
        assertNull(refs.focus(state,task));
        refs.select(state,p,second);
        p.revision++;
        assertFalse(refs.refresh(state));
        assertTrue(refs.empty());
        refs.select(state,p,second);
        state.dataset=Models.id();
        assertFalse(refs.refresh(state));
        assertTrue(refs.empty());
    }

    @Test public void groupedHistoryHasNoOverlappingCalendarDays(){
        var now=LocalDate.of(2026,1,1);
        var zone=java.time.ZoneId.of("Asia/Shanghai");
        int[] expected={0,1,2,2,2,2,2,3,3};
        for(int days=0;days<expected.length;days++)
            assertEquals(expected[days],CoachOverlays.group(now.minusDays(days).atStartOfDay(zone)
                    .toInstant().toEpochMilli(),now,zone));
    }

    @Test public void offlinePreviewRotationAndOneReview()throws Exception{
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            enter(activity.get());
            long before=repository.read().plan(day).revision;
            click("试排 30 分钟");
            String label="应用 "+day+" 并复查一次";
            await(()->find(root,label)!=null,"review offered");
            assertEquals(before,repository.read().plan(day).revision);
            activity.recreate();
            root=activity.get().getWindow().getDecorView();
            click(label);
            await(()->find(root,"操作回执")!=null,"receipt");
            var state=repository.read();
            assertEquals(before+1,state.plan(day).revision);
            assertEquals(1,CoachFollow.reviews(state,Clock.systemDefaultZone()).size());
            assertTrue(state.local.stream().noneMatch(l->"metrics".equals(l.kind)));
            click("撤销本次调整");
            ((AlertDialog)ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            await(()->CoachFollow.reviews(repository.read(),Clock.systemDefaultZone()).isEmpty(),"watch stopped");
        }
    }

    @Test public void homeScopePreviewDoesNotSendUntilConfirmedAndTwoToolsShareOneRound()throws Exception{
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("private_cloud",0);
        prefs.edit().putString("cipher","test-marker").putLong("version",9).putBoolean("enabled",true).commit();
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            root=activity.get().getWindow().getDecorView();
            root.findViewById(R.id.coach).performClick();
            await(()->find(root,"帮我安排训练")!=null,"home");
            var nav=(NavHostFragment)activity.get().getSupportFragmentManager().findFragmentById(R.id.nav_host);
            var page=(CoachFragment)nav.getChildFragmentManager().getPrimaryNavigationFragment();
            var vm=new ViewModelProvider(page).get(AssistViewModel.class);
            var calls=new AtomicInteger();
            AssistViewModel.Client fake=(protocol,model)->new Model(){
                public void cancel(){}
                public int estimate(Request request){return 1100;}
                public Reply complete(Request r,Runnable guard,Consumer<String> delta){
                    guard.run();
                    if(calls.incrementAndGet()==1){
                        assertTrue(r.tools());
                        return new Reply("",List.of(new Call("one","training_overview","{}"),
                                new Call("two","entry_history","{\"ref\":\"e1\"}")),null);
                    }
                    assertEquals(2,r.history().get(0).results().size());
                    return new Reply("{\"kind\":\"ANSWER\",\"text\":\"暂无可比记录\"}",List.of(),null);
                }
            };
            ReflectionHelpers.setField(vm,"client",fake);
            page.composeText("帮我分析最近的卧推");
            root.findViewById(R.id.coach22_send).performClick();
            await(()->ShadowDialog.getLatestDialog()!=null && ShadowDialog.getLatestDialog().isShowing()
                    && find(ShadowDialog.getLatestDialog().getWindow().getDecorView(),"本次对话沿用此范围")!=null,"single preview");
            var preview=ShadowDialog.getLatestDialog();
            assertNotNull(find(preview.getWindow().getDecorView(),"仅发问题"));
            assertFalse(((android.widget.CheckBox)find(preview.getWindow().getDecorView(),"本次对话沿用此范围")).isChecked());
            assertEquals(day,vm.session.day);
            option("本次对话沿用此范围");
            preview.findViewById(R.id.coach22_close).performClick();
            await(()->!preview.isShowing(),"cancel");
            assertEquals("帮我分析最近的卧推",page.typed());
            assertFalse(vm.granted());
            assertEquals(0,calls.get());
            root.findViewById(R.id.coach22_send).performClick();
            await(()->ShadowDialog.getLatestDialog()!=preview && ShadowDialog.getLatestDialog().isShowing(),"fresh consent");
            assertFalse(((android.widget.CheckBox)find(ShadowDialog.getLatestDialog().getWindow().getDecorView(),
                    "本次对话沿用此范围")).isChecked());
            assertEquals(0,calls.get());
            option("确认发送");
            await(()->!vm.busy && find(root,"暂无可比记录")!=null,"tool reply");
            assertEquals(2,calls.get());
            assertTrue(vm.usage.contains("工具 2 次"));
            assertFalse(vm.granted());
            assertNull(find(root,"试排 30 分钟"));
            assertNull(find(root,"本周目标"));
        } finally {prefs.edit().clear().commit();}
    }

    @Test public void seededWeekReusesValidAnswersAndNeverImports()throws Exception{
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("private_cloud",0);
        prefs.edit().putString("cipher","test-marker").putLong("version",9).putBoolean("enabled",true).commit();
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            var page=enter(activity.get());
            var s=repository.read();
            var protocol=new com.shilei.gym.coach.AssistProtocol(s,day,s.plan(day),null,List.of(),"下周增肌","",false);
            var decision=protocol.decode("{'kind':'WEEK','text':'增肌','value':'3','minutes':45,'keep':['1','3','6']}".replace('\'','"'));
            LocalDate monday=LocalDate.now().with(java.time.DayOfWeek.MONDAY).plusWeeks(1);
            page.toWeek(decision,monday);
            await(()->"week".equals(page.page().mode()),"seeded questionnaire");
            var sessions=new WeekSessions(db,Clock.systemDefaultZone(),()->9L);
            var view=sessions.open(s.dataset,page.page().id());
            var form=view.survey();
            assertEquals(Set.of(0,2,5),form.get(com.shilei.gym.agent.WeekSurvey.Key.AVAILABILITY).days);
            assertEquals("45",form.value(com.shilei.gym.agent.WeekSurvey.Key.DURATION));
            assertNull(form.next(false));
            assertNull(view.draft());
            assertEquals(s.version,repository.read().version);
        } finally {prefs.edit().clear().commit();}
    }

    @Test public void m9PausedTurnHasOneContinuationAndNoFreshBudget()throws Exception{
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("private_cloud",0);
        prefs.edit().putString("cipher","test-marker").putLong("version",9).putBoolean("enabled",true).commit();
        var gate=new java.util.concurrent.CountDownLatch(1);
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            var page=enter(activity.get());
            var vm=new ViewModelProvider(page).get(AssistViewModel.class);
            var requests=new java.util.concurrent.CopyOnWriteArrayList<Request>();
            AssistViewModel.Client fake=(protocol,model)->new Model(){
                public int estimate(Request r){return 750;}
                public void cancel(){gate.countDown();}
                public Reply complete(Request r,Runnable guard,Consumer<String> delta){
                    requests.add(r);
                    if(requests.size()==1)return new Reply("",List.of(new Call("q1","training_overview","{}")),null);
                    if(requests.size()==2){
                        try{gate.await(8,java.util.concurrent.TimeUnit.SECONDS);}
                        catch(InterruptedException e){Thread.currentThread().interrupt();}
                        guard.run();
                    }
                    return new Reply("{\"kind\":\"ANSWER\",\"text\":\"本次分析已完成\"}",List.of(),null);
                }
            };
            ReflectionHelpers.setField(vm,"client",fake);
            page.composeText("请分析最近训练");
            root.findViewById(R.id.coach22_send).performClick();
            var limited=dialog();
            limited.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            await(()->dialog()!=limited,"extended preview");
            dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            await(()->requests.size()==2,"second request");
            click("暂停查询");
            await(()->vm.paused,"paused");
            var frozen=vm.suspended();
            assertFalse(WeekSessions.BUSY.get());
            activity.recreate();
            root=activity.get().getWindow().getDecorView();
            click("核对并继续原任务");
            assertSame(frozen,vm.suspended());
            assertEquals(2,requests.size());
            TextView preview=dialog().findViewById(android.R.id.message);
            assertTrue(preview.getText().toString().contains("最多还可请求 2 次、查询 5 次"));
            dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            await(()->!vm.busy && vm.session.turns().size()==1,"resumed");
            assertEquals(3,requests.size());
            assertEquals(3,requests.get(2).attempt());
            assertEquals(requests.get(0).deadline(),requests.get(2).deadline());
            assertNull(vm.suspended());
            assertFalse(vm.multi);
            assertThrows(IllegalStateException.class,()->vm.start(repository.read(),frozen));
        } finally {gate.countDown();prefs.edit().clear().commit();}
    }

    @Test public void revokedBeforeReply()throws Exception{interrupted("revoke");}
    @Test public void replacedBeforeReply()throws Exception{interrupted("replace");}
    @Test public void offlineDuringSend()throws Exception{interrupted("offline");}
    private void interrupted(String reason)throws Exception{
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("private_cloud",0);
        prefs.edit().putString("cipher","test-marker").putLong("version",9).putBoolean("enabled",true).commit();
        var gate=new java.util.concurrent.CountDownLatch(1);
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            var page=enter(activity.get());
            var vm=new ViewModelProvider(page).get(AssistViewModel.class);
            var calls=new AtomicInteger();
            AssistViewModel.Client fake=(protocol,model)->new Model(){
                public int estimate(Request r){return 900;}
                public void cancel(){gate.countDown();}
                public Reply complete(Request r,Runnable guard,Consumer<String> delta){
                    calls.incrementAndGet();
                    try{gate.await(8,java.util.concurrent.TimeUnit.SECONDS);}
                    catch(InterruptedException e){Thread.currentThread().interrupt();}
                    if(reason.equals("offline"))throw new IllegalStateException("offline");
                    return new Reply("{\"kind\":\"SHORTEN\",\"minutes\":30}",List.of(),null);
                }
            };
            ReflectionHelpers.setField(vm,"client",fake);
            var before=repository.read();
            submit(page,"改成半小时");
            await(()->calls.get()==1,"request");
            var issued=ReflectionHelpers.<AssistViewModel.Send>getField(vm,"current");
            if(reason.equals("revoke"))prefs.edit().putLong("version",10).putBoolean("enabled",false).commit();
            if(reason.equals("replace"))repository.replace(before,
                    BackupCodec.decode(new java.io.ByteArrayInputStream(BackupCodec.encode(before))));
            gate.countDown();
            await(()->!vm.busy,"network settled");
            assertEquals(1,calls.get());
            assertThrows(IllegalStateException.class,()->vm.start(before,issued));
            assertNull(vm.suspended());
            assertTrue(vm.session==null || vm.session.preview()==null && vm.session.turns().isEmpty());
            var after=repository.read();
            assertTrue(CoachFollow.reviews(after,Clock.systemDefaultZone()).isEmpty());
            if(reason.equals("replace"))assertNotEquals(before.dataset,after.dataset);
            else assertEquals(before.plan(day).revision,after.plan(day).revision);
            if(!reason.equals("replace")){
                if(reason.equals("offline"))assertEquals("改成半小时",page.typed());
                if(reason.equals("revoke"))assertEquals(-1,vm.session.scope.grant());
                click("试排 30 分钟");
                assertNotNull(vm.session.preview());
                click("只改 "+day);
                await(()->find(root,"操作回执")!=null,"local confirmation");
                assertEquals(1,calls.get());
            }
        } finally {gate.countDown();prefs.edit().clear().commit();}
    }

    @Test public void stoppingBeforeLateReplyKeepsInputAndNeverApplies()throws Exception{
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("private_cloud",0);
        prefs.edit().putString("cipher","test-marker").putLong("version",9).putBoolean("enabled",true).commit();
        var latch=new java.util.concurrent.CountDownLatch(1);
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            var page=enter(activity.get());
            var vm=new ViewModelProvider(page).get(AssistViewModel.class);
            var calls=new AtomicInteger();
            var before=repository.read().version;
            AssistViewModel.Client fake=(protocol,model)->new Model(){
                public void cancel(){latch.countDown();}
                public int estimate(Request request){return 800;}
                public Reply complete(Request r,Runnable guard,Consumer<String> delta){
                    calls.incrementAndGet();
                    try {latch.await(6,java.util.concurrent.TimeUnit.SECONDS);}
                    catch(InterruptedException e){Thread.currentThread().interrupt();}
                    return new Reply("{\"kind\":\"SHORTEN\",\"minutes\":30}",List.of(),null);
                }
            };
            ReflectionHelpers.setField(vm,"client",fake);
            page.composeText("改成30分钟");
            View send=root.findViewById(R.id.coach22_send);
            send.performClick();
            ((AlertDialog)ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            await(()->calls.get()==1,"request started");
            assertEquals("停止",send.getContentDescription());
            send.performClick();
            var drained=ReflectionHelpers.<java.util.concurrent.ExecutorService>getField(vm,"io").submit(()->{});
            await(drained::isDone,"late reply delivered");
            assertEquals("改成30分钟",page.typed());
            assertTrue(vm.session.turns().isEmpty());
            assertNull(vm.session.preview());
            assertEquals(before,repository.read().version);
            activity.recreate();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1,calls.get());
        } finally {latch.countDown(); prefs.edit().clear().commit();}
    }

    @Test public void authorizedComposerUsesOneCallPerTurnAndButtonsUseNone()throws Exception{
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("private_cloud",0);
        prefs.edit().putString("cipher","test-marker").putLong("version",9).putBoolean("enabled",true).commit();
        try(var activity=Robolectric.buildActivity(MainActivity.class).setup()){
            var page=enter(activity.get());
            var vm=new ViewModelProvider(page).get(AssistViewModel.class);
            AtomicInteger requests=new AtomicInteger();
            String[] replies={"{'kind':'CONVERT','value':'135','unit':'lb'}",
                    "{'kind':'SELECT','ref':'e2'}","{'kind':'EDIT','edits':[{'ref':'e2','sets':4}]}"};
            AssistViewModel.Client fake=(protocol,model)->new Model(){
                public void cancel(){}
                public int estimate(Request request){return 1250;}
                public Reply complete(Request r,Runnable guard,Consumer<String> delta){
                    guard.run();
                    assertFalse(r.tools());
                    return new Reply(replies[requests.getAndIncrement()].replace('\'','"'),List.of(),null);
                }
            };
            ReflectionHelpers.setField(vm,"client",fake);
            var input=(EditText)root.findViewById(R.id.coach22_input);
            View send=root.findViewById(R.id.coach22_send);
            input.setText("保留输入");
            assertEquals("发送",send.getContentDescription());
            assertTrue(send.performClick());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNotNull(ShadowDialog.getLatestDialog());
            ((AlertDialog)ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("保留输入",input.getText().toString());
            assertEquals(0,requests.get());
            int count=0;
            for(String q:List.of("135 磅是多少公斤","第二个","改四组")){
                input.setText(q);
                send.performClick();
                ((AlertDialog)ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                final int expected=++count;
                await(()->!vm.busy && vm.session.turns().size()==expected,"turn "+q);
                assertEquals(count,requests.get());
            }
            assertTrue(vm.session.turns().get(0).reply().contains("61.235"));
            assertEquals(4,PlanFill.groupCount(vm.session.preview().plan().entries.get(1)));
            click("只改 "+day);
            await(()->find(root,"操作回执")!=null,"plan-only receipt");
            assertTrue(CoachFollow.reviews(repository.read(),Clock.systemDefaultZone()).isEmpty());
            assertEquals(3,requests.get());
        } finally {prefs.edit().clear().commit();}
    }
}
