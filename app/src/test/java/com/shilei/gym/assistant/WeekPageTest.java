package com.shilei.gym.assistant;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.room.Room;
import com.shilei.gym.MainActivity;
import com.shilei.gym.R;
import com.shilei.gym.data.*;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w320dp-h640dp-night")
public class WeekPageTest {
    private GymDatabase db;
    private View root;

    @Before public void init() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GymDatabase.class)
                .allowMainThreadQueries().build();
        ReflectionHelpers.setStaticField(GymDatabase.class, "instance", db);
    }
    @After public void close() {
        ReflectionHelpers.setStaticField(GymDatabase.class, "instance", null);
        db.close();
    }
    private View find(View v, String label) {
        if (v instanceof TextView t && t.getText().toString().startsWith(label)) return t;
        if (v instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), label);
                if (found != null) return found;
            }
        return null;
    }
    private View sheet() {
        var dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog();
        return dialog!=null && dialog.isShowing()?dialog.getWindow().getDecorView():null;
    }
    private void choose(String label) throws Exception {
        await(()->find(sheet(),label)!=null,label);
        assertTrue(label,find(sheet(),label).performClick());
    }
    private void click(String label) throws Exception {
        await(() -> find(root, label) != null, label);
        assertTrue(label, find(root, label).performClick());
    }
    private static void await(BooleanSupplier ready, String description) throws Exception {
        for (int i = 0; i < 500; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if (ready.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail(description);
    }

    @Test public void inlineSkillAccumulatesConditionsAndKeepsUnconfirmedDaysOnRotation() throws Exception {
        try(var controller=Robolectric.buildActivity(MainActivity.class).setup()){
            var activity=controller.get();
            root=activity.getWindow().getDecorView();
            var gym=new ViewModelProvider(activity).get(GymViewModel.class);
            await(()->gym.state().getValue()!=null,"loaded");
            var host=(NavHostFragment)activity.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            var monday=java.time.LocalDate.now().with(java.time.DayOfWeek.MONDAY).plusWeeks(1);
            com.shilei.gym.Hub.coach(host.getChildFragmentManager().getPrimaryNavigationFragment(),
                    "inlineWeek",monday.toString(),null);
            await(()->find(root,"下周想练几天")!=null,"inline question");
            assertNull(find(root,"选择答案"));
            var input=(android.widget.EditText)root.findViewById(R.id.coach22_input);
            input.setText("3 天，主要想增肌");
            input.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
            await(()->find(root,"每次不一样")!=null,"duration");
            click("修改条件");
            assertNotNull(find(root,"训练天数    3 天"));
            assertNull(sheet());
            click("收起条件");
            assertNull(find(root,"已知条件 · "));
            View stale=find(root,"30 分钟");
            View picked=find(root,"45 分钟");
            picked.performClick();
            picked.performClick();
            await(()->find(root,"下周哪几天方便")!=null,"available days");
            stale.performClick();
            assertFalse(find(root,"还需选择 3 天").isEnabled());
            click("一");
            click("三");
            click("五");
            assertTrue(find(root,"确认这 3 天").isEnabled());
            var store=new WeekSessions(db,java.time.Clock.systemDefaultZone(),()->-1);
            String dataset=gym.state().getValue().dataset;
            String id=store.list(dataset).get(0).id();
            assertNull(store.open(dataset,id).survey().get(com.shilei.gym.agent.WeekSurvey.Key.AVAILABILITY));
            input.setText("周五可能想换时间");
            for(int tab:new int[]{R.id.week,R.id.history}){
                root.findViewById(tab).performClick();
                await(()->root.findViewById(R.id.coach22_input)==null,"leave coach");
                root.findViewById(R.id.coach).performClick();
                await(()->find(root,"确认这 3 天")!=null,"restored choices after tab");
                assertEquals("周五可能想换时间",((TextView)root.findViewById(R.id.coach22_input)).getText().toString());
            }
            controller.recreate();
            root=controller.get().getWindow().getDecorView();
            await(()->find(root,"确认这 3 天")!=null,"restored pending selection");
            assertEquals("周五可能想换时间",((TextView)root.findViewById(R.id.coach22_input)).getText().toString());
            click("确认这 3 天");
            await(()->find(root,"核对条件与排课方式")!=null,"ready, not submitted");
            var view=store.open(dataset,id);
            assertEquals("45",view.survey().value(com.shilei.gym.agent.WeekSurvey.Key.DURATION));
            assertEquals(java.util.Set.of(0,2,4),view.survey().get(com.shilei.gym.agent.WeekSurvey.Key.AVAILABILITY).days);
            assertNull(view.draft());
            assertTrue(new GymRepository(db).read().plans.isEmpty());
        }
    }

    @Test public void keyboardCannotCancelGenerationOrDropTheNextQuestion() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();
            var model=new ViewModelProvider(activity).get(CoachViewModel.class);
            root=activity.getWindow().getDecorView();
            root.findViewById(R.id.coach).performClick();
            await(()->find(root,"今天想怎么练")!=null,"coach attached");
            var input=(android.widget.EditText)root.findViewById(R.id.coach22_input);
            View send=root.findViewById(R.id.coach22_send);
            assertFalse(send.isEnabled());
            int action=android.view.inputmethod.EditorInfo.IME_ACTION_SEND;
            input.setText("长".repeat(1001));
            input.onEditorAction(action);
            assertEquals(1001,input.length());
            assertNotNull(input.getError());
            input.setText("    ");
            input.onEditorAction(action);
            assertFalse(send.isEnabled());
            input.setText("为什么一周只练两次？");
            input.onEditorAction(action);
            await(()->find(root,"本地模式 · 消息未发送")!=null,"offline card");
            assertNotNull(find(root,"为什么一周只练两次？"));
            assertTrue(new ConversationStore(db).list(new GymRepository(db).read().dataset).isEmpty());
            model.screen.setValue(new CoachViewModel.Screen(null,true,"可见正文",""));
            assertTrue(send.isEnabled());
            assertEquals("停止",send.getContentDescription());
            input.setText("只有30分钟可以吗？");
            input.onEditorAction(action);
            assertTrue(model.screen.getValue().busy());
            assertEquals("只有30分钟可以吗？",input.getText().toString());
            send.performClick();
            assertFalse(model.screen.getValue().busy());
            assertEquals("发送",send.getContentDescription());
            assertNotNull(find(root,"本次任务已取消"));
            assertEquals("只有30分钟可以吗？",input.getText().toString());
        }
    }

    @Test public void unsentTextSurvivesReturnOnlyInOriginalDataset() throws Exception {
        try(var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();
            var gym=new ViewModelProvider(activity).get(GymViewModel.class);
            root=activity.getWindow().getDecorView();
            await(()->gym.state().getValue()!=null,"loaded");
            State original=gym.state().getValue();
            for(int pass=0;pass<2;pass++) {
                root.findViewById(R.id.coach).performClick();
                await(()->find(root,"今天想怎么练")!=null,"coach attached");
                var input=(android.widget.EditText)root.findViewById(R.id.coach22_input);
                if(pass==1) assertEquals("临时草稿",input.getText().toString());
                input.setText("临时草稿");
                root.findViewById(R.id.today).performClick();
                await(()->root.findViewById(R.id.coach22_input)==null,"coach detached");
            }
            gym.replace(original,com.shilei.gym.ValidArchive.empty(),null);
            await(()->!original.dataset.equals(gym.state().getValue().dataset),"restore finished");
            root.findViewById(R.id.coach).performClick();
            await(()->find(root,"今天想怎么练")!=null,"new dataset loaded");
            assertEquals("",((TextView)root.findViewById(R.id.coach22_input)).getText().toString());
        }
    }

    @Test public void newChatIsEmptyAndEachConversationRestoresOnlyItsOwnUnsentText() throws Exception {
        State s=new GymRepository(db).read();
        var threads=new DailyThreads(db);
        String[] ids=new String[2];
        for (int i=0;i<2;i++) {
            var task=CoachTask.create(s,-1,"本地测试",true,false,false,0,java.util.List.of());
            task.result=new com.shilei.gym.coach.Coach.Result();
            task.result.text="测试会话 "+i;
            threads.begin(s,task,()->true);
            threads.finish(s,task,()->true);
            ids[i]=task.id;
        }
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();
            root=activity.getWindow().getDecorView();
            root.findViewById(R.id.coach).performClick();
            await(()->find(root,"测试会话")!=null,"history loaded");
            for(String label:java.util.List.of("修改名称","归档为只读","删除此会话","本机保存 ·"))
                assertNull(label,find(root,label));
            var host=(NavHostFragment)activity.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            var fragment=host.getChildFragmentManager().getPrimaryNavigationFragment();
            var chat=new ViewModelProvider(fragment).get(ChatViewModel.class);
            var input=(android.widget.EditText)root.findViewById(R.id.coach22_input);
            String[] expected={"",""};
            for(int index:new int[]{0,1,0,1}) {
                var last=chat.page.getValue();
                chat.request(ChatViewModel.route("daily",ids[index]));
                assertFalse(chat.ownsInput(last));
                await(()->chat.page.getValue()!=last && ids[index].equals(chat.page.getValue().id()),"selected");
                assertEquals(expected[index],input.getText().toString());
                expected[index]=index==0?"甲草稿":"乙草稿";
                input.setText(expected[index]);
                root.findViewById(R.id.coach22_new).performClick();
                assertEquals("",input.getText().toString());
                await(()->"home".equals(chat.page.getValue().mode()),"new chat");
                assertEquals("",input.getText().toString());
                assertFalse(root.findViewById(R.id.coach22_send).isEnabled());
                input.setText("新建待发");
            }
            var prefs=activity.getSharedPreferences("private_cloud",0);
            prefs.edit().putLong("version",prefs.getLong("version",0)+1).commit();
            assertFalse(chat.ownsInput(chat.page.getValue()));
            chat.attach(s);
            await(()->chat.page.getValue()!=null && chat.ownsInput(chat.page.getValue()),"new grant");
            assertEquals("",input.getText().toString());
            chat.request(ChatViewModel.route("daily",ids[0]));
            await(()->ids[0].equals(chat.page.getValue().id()),"reopen");
            assertEquals("",input.getText().toString());
        }
    }

    @Test public void unifiedCoachReopensByMondayFromAnotherRootWithoutDuplicateThread() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();
            var gym=new ViewModelProvider(activity).get(GymViewModel.class);
            await(()->gym.state().getValue()!=null,"state");
            root=activity.getWindow().getDecorView();
            var host=(NavHostFragment)activity.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            var nav=host.getNavController();
            String monday=java.time.LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY)).toString();
            var caller=host.getChildFragmentManager().getPrimaryNavigationFragment();
            com.shilei.gym.Hub.coach(caller,"week",monday,null);
            await(()->org.robolectric.shadows.ShadowDialog.getLatestDialog()!=null,"question");
            var sheet=org.robolectric.shadows.ShadowDialog.getLatestDialog();
            await(()->find(sheet.getWindow().getDecorView(),"增肌")!=null,"goal");
            find(sheet.getWindow().getDecorView(),"增肌").performClick();
            await(()->find(root,"增肌")!=null,"saved answer");
            var sessions=new WeekSessions(db,java.time.Clock.systemDefaultZone(),()->-1);
            State s=gym.state().getValue();
            String id=sessions.list(s.dataset).get(0).id();
            org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss();
            nav.navigate(R.id.week);
            await(()->host.getChildFragmentManager().getPrimaryNavigationFragment() instanceof com.shilei.gym.ui.WeekFragment,"calendar");
            com.shilei.gym.Hub.coach(host.getChildFragmentManager().getPrimaryNavigationFragment(),"week",monday,null);
            await(()->find(root,"增肌")!=null,"same answer");
            assertEquals(1,sessions.list(s.dataset).size());
            assertEquals("增肌",sessions.open(s.dataset,id).survey().value(com.shilei.gym.agent.WeekSurvey.Key.GOAL));
            assertEquals(0,new GymRepository(db).read().version);
            assertFalse(WeekSessions.isRunning());
            assertEquals("four",CoachFragment.intent("复盘最近四周"));
            assertNull(CoachFragment.intent("不确定该怎么做"));
        }
    }

    @Test public void typedWeeklyAnswersStayInQuestionnaireAndPreserveExplicitDays() throws Exception {
        try (var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            root=controller.get().getWindow().getDecorView();
            root.findViewById(R.id.coach).performClick();
            await(()->find(root,"今天想怎么练")!=null,"coach attached");
            var input=(android.widget.EditText)root.findViewById(R.id.coach22_input);
            int action=android.view.inputmethod.EditorInfo.IME_ACTION_SEND;
            input.setText("帮我安排一周增肌训练，每周三天");
            input.onEditorAction(action);
            await(()->find(root,"最近的训练状态")!=null,"goal accepted from first command");
            assertNotNull(find(root,"增肌"));
            var experience=org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertNotNull(experience);
            experience.dismiss();
            shadowOf(Looper.getMainLooper()).idle();
            input.setText("第二个吧");
            input.onEditorAction(action);
            await(()->find(root,"想练几天")!=null,"ordinal answer");
            var dates=org.robolectric.shadows.ShadowDialog.getLatestDialog();
            var dateRoot=dates.getWindow().getDecorView();
            assertNotNull(find(dateRoot,"3"));
            assertTrue(find(dateRoot,"确定 · 已选").performClick());
            await(()->find(root,"算上热身")!=null,"duration question");
            org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss();
            shadowOf(Looper.getMainLooper()).idle();
            input.setText("30 分钟");
            input.onEditorAction(action);
            await(()->find(root,"你会在哪儿练")!=null,"duration stayed in weekly thread");
            var sessions=new WeekSessions(db,java.time.Clock.systemDefaultZone(),()->-1);
            var state=new GymRepository(db).read();
            assertEquals(1,sessions.list(state.dataset).size());
            var survey=sessions.open(state.dataset,sessions.list(state.dataset).get(0).id()).survey();
            assertEquals("增肌",survey.value(com.shilei.gym.agent.WeekSurvey.Key.GOAL));
            assertEquals("规律训练",survey.value(com.shilei.gym.agent.WeekSurvey.Key.EXPERIENCE));
            assertEquals("3",survey.value(com.shilei.gym.agent.WeekSurvey.Key.AVAILABILITY));
            assertEquals("30",survey.value(com.shilei.gym.agent.WeekSurvey.Key.DURATION));
            assertTrue(state.plans.isEmpty());
            assertEquals(0,state.version);
        }
    }

    @Test public void legacyWeekEntryReusesCoachWithoutLeavingAnExtraBackStackEntry() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity = controller.get();
            root = activity.getWindow().getDecorView();
            var host = (NavHostFragment) activity.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            var nav = host.getNavController();
            int start = nav.getCurrentDestination().getId();
            nav.navigate(R.id.coach);
            await(() -> find(root,"今天想怎么练") != null, "教练首页");
            nav.navigate(R.id.weekly);
            await(() -> find(root,"新建周排课") != null, "兼容入口转到教练历史");
            assertEquals(R.id.coach, nav.getCurrentDestination().getId());
            assertTrue(nav.popBackStack());
            assertEquals(start, nav.getCurrentDestination().getId());
            assertTrue(new ConversationStore(db).list(new GymRepository(db).read().dataset).isEmpty());
        }
    }

    @Test public void offlineQuestionnaireRotatesReopensAndEditsWithoutCreatingPlans() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            GymViewModel gym = new ViewModelProvider(activity).get(GymViewModel.class);
            await(() -> gym.state().getValue() != null, "数据");
            root = activity.getWindow().getDecorView();
            NavHostFragment host = (NavHostFragment) activity.getSupportFragmentManager().findFragmentById(R.id.nav_host);
            host.getNavController().navigate(R.id.weekly);
            click("新建周排课");
            assertEquals(R.id.coach,host.getNavController().getCurrentDestination().getId());
            choose("下周 · ");
            choose("增肌");
            choose("规律训练");
            await(() -> find(sheet(),"确定 · 已选 7 项") != null, "下周默认全选");
            var monday = (android.widget.CheckBox) find(sheet(), "周一 · ");
            monday.performClick();
            assertFalse(monday.isChecked());
            assertNotNull(find(sheet(), "确定 · 已选 6 项"));
            monday.performClick();
            assertTrue(monday.isChecked());
            choose("确定 · 已选 7 项");
            choose("保存时长");
            await(() -> find(sheet(), "确定 · 已选") != null, "器械");
            controller.recreate();
            root = controller.get().getWindow().getDecorView();
            choose("确定 · 已选");
            choose("胸、背、肩、腿分日");
            await(() -> find(sheet(),"确定 · 已选 0 项") != null, "排除项默认空");
            View exclusions = sheet();
            choose("勾选要排除的动作");
            var picker = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
            var list = picker.getListView();
            list.performItemClick(list.getAdapter().getView(0, null, list), 0, 0);
            picker.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
            await(() -> find(exclusions,"确定 · 已选 1 项") != null, "排除动作计入已选数量");
            assertTrue(find(exclusions,"没有排除项").performClick());
            click("核对条件与排课方式");
            choose("手动排这一周");
            await(() -> find(root, "七日训练计划") != null, "预览");
            click("查看条件与会话记录");
            await(()->find(root,"最近消息")!=null,"条件与消息");
            for(String label:java.util.List.of("保存名称","归档为只读","删除此会话","返回会话列表"))
                assertNull(label,find(root,label));
            root.findViewById(R.id.coach22_new).performClick();
            await(()->find(root,"今天想怎么练")!=null,"新建对话");
            root.findViewById(R.id.coach22_history).performClick();
            choose("安排一周  · 待确认");
            click("查看条件与会话记录");
            click("修改 · 增肌");
            choose("提高力量");
            await(() -> find(root, "核对条件与排课方式") != null, "重新核对");
            State current = new GymRepository(db).read();
            assertTrue(current.plans.isEmpty());
            assertEquals(0, current.version);
            assertEquals(1, new ConversationStore(db).list(current.dataset).size());
        }
    }
}
