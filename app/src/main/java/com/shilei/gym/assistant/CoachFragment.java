package com.shilei.gym.assistant;

import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shilei.gym.R;
import com.shilei.gym.ui.ViewStyles;
import com.shilei.gym.ui.TextChanges;
import com.shilei.gym.Hub;
import com.shilei.gym.ui.LocalPanels;
import com.shilei.gym.ui.ReviewCard;
import com.shilei.gym.ui.DraftPlanControls;
import com.shilei.gym.training.PlanFill;
import com.shilei.gym.training.LocalChanges;
import com.shilei.gym.training.Planning;
import com.google.android.material.button.MaterialButton;
import androidx.fragment.app.FragmentContainerView;
import android.graphics.drawable.*;
import android.view.inputmethod.EditorInfo;
import com.shilei.gym.coach.Coach;
import com.shilei.gym.common.ToolsFragment;
import com.shilei.gym.data.*;
import com.shilei.gym.security.CloudFragment;
import com.shilei.gym.training.Training;
import com.shilei.gym.stats.TrainingStats;
import static com.shilei.gym.data.Models.*;
import com.shilei.gym.ui.Units;
import java.time.*;
import java.util.*;

public final class CoachFragment extends ToolsFragment {
    private CoachViewModel vm;
    private AssistViewModel assist;
    private AssistPanel assistance;
    private ChatViewModel chat;
    private ChatViewModel.Page active;
    private TextView live, events;
    private LinearLayout contextBar;
    private MaterialButton subject;
    private MaterialButton jumpToLatest;
    private boolean readingEarlier;
    private Discussion discussion;
    private CoachTask candidatePlan;
    private EditText clarification,clarificationLimit;
    private boolean detachedTopic,preparing;
    private int readingY=-1;
    private ImageButton send;
    private LinearLayout attachments;
    private String pendingReference;
    private int pendingRevision;
    private EditText input;
    private FragmentContainerView week;
    private View scroll;
    private State seen;
    private final List<String> excluded = new ArrayList<>();
    private boolean weeklyBusy;
    private android.app.Dialog menu;
    private String requestedMonday;

    public CoachFragment() { super(R.string.coach); }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup parent, Bundle saved) {
        LinearLayout root = (LinearLayout) super.onCreateView(inflater,parent,saved);
        vm = new ViewModelProvider(requireActivity()).get(CoachViewModel.class);
        assist = new ViewModelProvider(this).get(AssistViewModel.class);
        assistance = new AssistPanel(this,assist,gym,binding.content,vm.vault);
        chat = new ViewModelProvider(this).get(ChatViewModel.class);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{
                androidx.core.graphics.ColorUtils.blendARGB(requireContext().getColor(R.color.fog),
                        requireContext().getColor(R.color.blue_panel),0.55f),requireContext().getColor(R.color.fog),
                requireContext().getColor(R.color.fog)}));
        LinearLayout header = new LinearLayout(requireContext());
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(10),dp(6),dp(10),dp(4));
        int margin=dp(getResources().getConfiguration().screenWidthDp<=360?10:15);
        binding.content.setPadding(margin,0,margin,dp(8));
        header.addView(icon(R.id.coach22_history,R.drawable.coach22_menu,"历史会话",this::openHistory));
        TextView title = new TextView(requireContext());
        title.setText(R.string.coach);
        title.setTextSize(17);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setTextColor(requireContext().getColor(R.color.ink));
        LinearLayout center=new LinearLayout(requireContext());
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.addView(title);
        TextView status=new TextView(requireContext());
        status.setTextSize(12);
        status.setGravity(Gravity.CENTER);
        status.setTextColor(requireContext().getColor(R.color.muted));
        status.setText(vm.vault.enabled()?"发送前核对资料":"本地模式 · 未联网");
        center.setMinimumHeight(dp(48));
        assistance.status=status;
        center.addView(status);
        header.addView(center,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(icon(R.id.coach22_new,R.drawable.coach_write,"新建对话",()->go("home")));
        binding.bar.setVisibility(View.GONE);
        root.addView(header,0,new LinearLayout.LayoutParams(-1,-2));
        scroll = (View)binding.content.getParent();
        week = new FragmentContainerView(requireContext());
        week.setId(R.id.coach22_week);
        week.setVisibility(View.GONE);
        root.addView(week,new LinearLayout.LayoutParams(-1,0,1));
        contextBar=new LinearLayout(requireContext());
        contextBar.setPadding(dp(12),0,dp(12),0);
        subject=flat("",()->scroll.scrollTo(0,0));
        subject.setMaxLines(2);
        subject.setTextSize(13);
        contextBar.addView(subject,new LinearLayout.LayoutParams(0,-2,1));
        MaterialButton close=flat("×",()->{
            detachedTopic=true;
            clearTopic();
        });
        close.setContentDescription("结束本次讨论");
        contextBar.addView(close,dp(48),dp(48));
        contextBar.setVisibility(View.GONE);
        root.addView(contextBar,-1,-2);
        jumpToLatest=flat("回到最新",()->{
            chat.readingY=readingY=-1;
            readingEarlier=false;
            jumpToLatest.setVisibility(View.GONE);
            latest();
        });
        jumpToLatest.setVisibility(View.GONE);
        root.addView(jumpToLatest,-1,-2);
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
            if(v!=scroll)return;
            if(!v.canScrollVertically(1)){
                readingEarlier=false;
                jumpToLatest.setVisibility(View.GONE);
            }else if(y<oldY)readingEarlier=true;
        });
        attachments=new LinearLayout(requireContext());
        attachments.setPadding(dp(14),0,dp(14),0);
        attachments.setVisibility(View.GONE);
        var strip=new HorizontalScrollView(requireContext());
        strip.setHorizontalScrollBarEnabled(false);
        strip.addView(attachments);
        root.addView(strip,-1,-2);
        LinearLayout composer = new LinearLayout(requireContext());
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(dp(2),dp(2),dp(2),dp(2));
        var pill=rounded(R.color.card_surface);
        pill.setCornerRadius(dp(30));
        pill.setStroke(dp(1),requireContext().getColor(R.color.edge));
        composer.setBackground(pill);
        composer.addView(icon(R.id.coach22_more,R.drawable.coach22_plus,"教练技能和引用",this::shortcuts));
        input = new EditText(requireContext());
        input.setHint("给教练发消息…");
        input.setContentDescription("教练消息");
        input.setId(R.id.coach22_input);
        input.setSaveEnabled(false);
        input.setSingleLine(true);
        input.setTextColor(requireContext().getColor(R.color.ink));
        input.setHintTextColor(requireContext().getColor(R.color.muted));
        input.setPadding(dp(2),dp(6),dp(2),dp(6));
        input.setBackground(null);
        input.setMinHeight(dp(48));
        input.setTextSize(16);

        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        Runnable submit=this::talk;
        input.setOnEditorActionListener((v,id,event) -> {
            if (id != EditorInfo.IME_ACTION_SEND) return false;
            if ((assist.busy || assist.paused) && !input.getText().toString().isBlank()) {
                assist.stop();
                submit.run();
            } else if (!busy()) submit.run();
            return true;
        });
        composer.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        send = icon(R.id.coach22_send,R.drawable.coach22_send,"发送",()->{
            if (assist.busy) assist.stop();
            else if (assist.paused) {
                assist.stop();
                submit.run();
            }
            else if (weeklyBusy && weekly()!=null) weekly().stop();
            else if (busy()) vm.cancel();
            else submit.run();
        });
        TextChanges.after(input, s -> {
            chat.draft(active,s.toString());
            if (send != null) updateSend(busy());
        });
        updateSend(busy());
        var circle=rounded(R.color.coach22_primary);
        circle.setShape(GradientDrawable.OVAL);
        send.setBackground(new InsetDrawable(circle,dp(4)));
        send.setPadding(dp(13),dp(13),dp(13),dp(13));
        composer.addView(send);
        var composerParams=new LinearLayout.LayoutParams(-1,-2);
        composerParams.setMargins(dp(14),0,dp(14),dp(10));
        root.addView(composer,composerParams);
        return root;
    }
    private ImageButton icon(int id,int drawable,String description,Runnable click) {
        ImageButton button=new ImageButton(requireContext());
        button.setId(id);
        button.setContentDescription(description);
        button.setBackground(null);
        button.setPadding(dp(14),dp(14),dp(14),dp(14));
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        button.setImageResource(drawable);
        button.setOnClickListener(v->click.run());
        button.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x203163D8),
                null,rounded(R.color.card_surface)));
        return button;
    }
    private void updateSend(boolean busy) {
        boolean saving=vm!=null && vm.revising();
        boolean enabled = !saving && (busy || !input.getText().toString().isBlank());
        send.setEnabled(enabled);
        send.setAlpha(enabled ? 1f : .45f);
        send.setContentDescription(saving?"正在更新草案":busy?"停止":"发送");
        send.setImageResource(busy&&!saving?R.drawable.coach22_stop:R.drawable.coach22_send);
    }
    private MaterialButton flat(String label,Runnable click) {
        MaterialButton button = new MaterialButton(requireContext(),null,com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(label);
        button.setMinHeight(dp(48));
        button.setStrokeWidth(0);
        button.setCornerRadius(dp(16));
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.card_surface)));
        button.setMinimumWidth(dp(48));
        button.setMinWidth(dp(48));
        button.setPadding(dp(12),0,dp(12),0);
        button.setOnClickListener(v -> click.run());
        return button;
    }
    @Override public void onViewCreated(@NonNull View view, Bundle state) {
        gym.state().observe(getViewLifecycleOwner(), s -> {
            boolean bindDraft=seen==null || !seen.dataset.equals(s.dataset);
            if (bindDraft) active=null;
            seen = s;
            assist.attach(s);
            // attach clears the old draft if a backup was restored while the coach tab was detached.
            chat.attach(s);
            renderReferences();
            vm.attach(s);
        });
        Hub.receive(this, this::entry);
        requireActivity().getSupportFragmentManager().setFragmentResultListener("coach22.decision",
                getViewLifecycleOwner(),(key,data)->{
                    if(active!=null && ("suggestions".equals(active.mode()) || "duration".equals(active.mode())) && !busy())
                        entry(ChatViewModel.route("decision",data.getString("commitId")));
                });
        chat.page.observe(getViewLifecycleOwner(), this::show);
        vm.screen.observe(getViewLifecycleOwner(), this::render);
        assist.changed.observe(getViewLifecycleOwner(), ignored->{
            // A grant may be revoked during a request without a lifecycle transition.
            if(seen!=null && !assist.busy && !chat.ownsInput(active)){
                chat.attach(seen);
                vm.attach(seen);
            }
            assistance.update();
        });
        assist.reviews.observe(getViewLifecycleOwner(), ignored->refreshAssist());
    }
    @Override public void onResume() {
        super.onResume();
        if (seen!=null) {
            assist.attach(seen);
            chat.attach(seen);
            vm.attach(seen);
            if(assistance!=null && active!=null)assistance.label();
        }
    }
    private void entry(Bundle args) {
        entry(args,null);
    }
    private void entry(Bundle args, String original) {
        switchTask(()->navigate(args,original,false));
    }
    private void switchTask(Runnable next){
        var owner=active;
        if(!busy() && !assist.paused){
            var task=assist.session;
            if(task==null || task.preview()==null){next.run();return;}
            var preview=task.preview();
            confirm("切换任务？","当前未应用的预览将放弃，正式计划和已有复查不受影响。","放弃并切换",()->{
                if(binding!=null && owner==active && task==assist.session && preview==task.preview()
                        && !busy() && !assist.paused)next.run();
            });
            return;
        }
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("切换对话？")
                .setMessage("切换会停止当前任务，已保存的计划和复查不受影响。")
                .setNegativeButton("留在当前",null).setPositiveButton("停止并切换",(d,i)->{
                    if(binding==null || owner!=active)return;
                    if(assist.busy || assist.paused)assist.stop();
                    else if(weeklyBusy && weekly()!=null)weekly().stop();
                    else if(busy())vm.cancel();
                    next.run();
                }));
    }
    private void navigate(Bundle args,String original,boolean carry) {
        String draft=carry?typed():"";
        if(!carry)chat.references.clear();
        chat.readingY=-1;
        readingEarlier=false;
        jumpToLatest.setVisibility(View.GONE);
        chat.reviewingSteps=false;
        assist.clear();
        if ("home".equals(args.getString("taskKind"))) CoachMemory.clear(this);
        detachedTopic=false;
        excluded.clear();
        readingY=-1;
        requestedMonday="week".equals(args.getString("taskKind")) && args.getString("sessionId")==null
                ? args.getString("dayOrMonday",LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY)).toString()) : null;
        // select() emits synchronously. Do not rebuild the old day's session before the new route arrives.
        active=null;
        vm.select(seen,null);
        chat.request(args,original);
        if(carry)chat.draftAfterSwitch(draft);
        if (input!=null) {
            input.setText("");
            input.setEnabled(false);
        }
    }
    private void go(String mode) { entry(ChatViewModel.route(mode,null)); }
    private boolean busy() {
        return assist.busy || weeklyBusy || (vm.screen.getValue()!=null && vm.screen.getValue().busy());
    }
    private WeekFragment weekly() {
        return (WeekFragment)getChildFragmentManager().findFragmentById(R.id.coach22_week);
    }
    void weekChanged(WeekSessions.View current, boolean busy) {
        if (active == null || !"week".equals(active.mode()) || binding==null) return;
        weeklyBusy=busy;
        updateSend(busy());
        if (current != null) {
            chat.revisitWeek(current.id(),current.header().monday);
            input.setHint(weekly()!=null && weekly().inlineQuestion()?"也可以直接回答…":weekHint(current));
            if(assist.hasResult())assistance.update();
        }
    }
    private String weekHint(WeekSessions.View current) {
        var draft=current.draft();
        if (seen!=null && draft!=null && !draft.applied && !current.header().archived
                && "待确认".equals(current.header().status)) {
            try {
                WeekPlanner planner = new WeekPlanner(seen,current.survey(),WeekViewModel.deviceClock());
                planner.current(draft);
                for (int i=0; i<7; i++)
                    if (draft.selected.contains(i) && planner.editable.contains(i) && !planner.linked(i)
                            && draft.plans[i]!=null && !draft.plans[i].entries.isEmpty())
                        return "试试「周"+"一二三四五六日".charAt(i)+"第1项改成4组」";
            } catch (IllegalStateException | IllegalArgumentException stale) {
                // An expired proposal can still be opened read-only.
            }
        }
        return "给教练发消息…";
    }
    String initialCommand() { return chat.command; }
    void history() { go("history"); }

    private void show(ChatViewModel.Page page) {
        if (binding == null || seen==null || getChildFragmentManager().isStateSaved()) return;
        boolean embedded=page!=null && "week".equals(page.mode());
        input.setHint("和教练聊聊…");
        week.setVisibility(embedded?View.VISIBLE:View.GONE);
        scroll.setVisibility(embedded?View.GONE:View.VISIBLE);
        clearTopic();
        active = page;
        if(page!=null && page.dataset().equals(seen.dataset)) assistance.bind(page);
        renderReferences();
        String draft=chat.draft(page);
        input.setEnabled(chat.ownsInput(page));
        if (!draft.contentEquals(input.getText())) {
            input.setText(draft);
            input.setSelection(input.length());
        }
        live=events=null;
        weeklyBusy=false;
        binding.content.removeAllViews();
        WeekFragment old = weekly();
        if (page==null || !page.dataset().equals(seen.dataset)) {
            if (old!=null) getChildFragmentManager().beginTransaction().remove(old).commit();
            return;
        }
        if (embedded) {
            boolean resume=requestedMonday!=null && requestedMonday.equals(page.day());
            if(resume)requestedMonday=null;
            if (old == null || !old.boundTo(page.id())) {
                WeekFragment fragment = new WeekFragment();
                Bundle args = new Bundle();
                args.putString("sessionId",page.id());
                fragment.setArguments(args);
                getChildFragmentManager().beginTransaction().replace(R.id.coach22_week,fragment).commit();
            } else {
                weekChanged(old.current(),old.busy());
                if(resume)old.continueSurvey();
            }
            return;
        }
        if (old!=null) getChildFragmentManager().beginTransaction().remove(old).commit();
        if ("daily".equals(page.mode()) && !page.card().header().archived && !busy())
            vm.select(seen,"chat".equals(page.card().header().taskKind) ? null : page.id());
        render(vm.screen.getValue());
        if (page.mode().equals("duration") && chat.consumePanel(page))
            LocalPanels.duration(this,page.day()==null?today():page.day());
        assistance.pageShown();
        if(assist.hasResult())assistance.update();
        if(pendingReference!=null && "assist".equals(page.mode())){
            String text=pendingReference;
            pendingReference=null;
            if(pendingRevision==chat.references.revision && text.equals(typed().trim())
                    && vm.vault.enabled())assistance.intercept(text);
        }
        restoreReading();

    }
    private static String today() { return LocalDate.now().toString(); }
    private CoachMenu sheet(String title) {
        if(menu!=null)menu.dismiss();
        CoachMenu current=new CoachMenu(requireContext(),title);
        menu=current;
        current.setOnDismissListener(ignored->{if(menu==current)menu=null;});
        return current;
    }
    private CoachOverlays overlay(){
        if(menu!=null)menu.dismiss();
        var current=new CoachOverlays(requireContext());
        menu=current;
        current.setOnDismissListener(d->{if(menu==current)menu=null;});
        return current;
    }
    private void openHistory() {
        if(active==null || !chat.ownsInput(active))return;
        var owner=active;
        chat.history().observe(getViewLifecycleOwner(),page->{
            if(page==null || owner!=active || seen==null || !isResumed() || !page.dataset().equals(seen.dataset))return;
            if(!page.message().isEmpty()){toast(page.message());return;}
            overlay().drawer(page.rows(),owner.id(),()->go("home"),row->{
                if(!row.id().equals(owner.id()))openItem(row);
            },this::manageItem,assistance::manage,()->settings(owner,page));
        });
    }
    private void manageItem(ChatViewModel.Item item){
        var options=sheet(item.title());
        boolean archived=item.detail().startsWith("归档");
        if(!archived)options.option("重命名",()->{
            EditText field=new EditText(requireContext());
            field.setText(item.title());
            field.selectAll();
            showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("会话名称").setView(field)
                    .setNegativeButton("取消",null).setPositiveButton("保存",(d,i)->
                            changeItem(item,"rename",field.getText().toString())));
        });
        options.option(archived?"恢复会话":"归档",()->changeItem(item,"archive",null));
        options.option("删除会话",()->confirm("删除会话？","已确认的计划、训练和长期偏好保留。","删除",
                ()->changeItem(item,"delete",null)));
        options.show();
    }
    private void changeItem(ChatViewModel.Item item,String action,String name){
        switchTask(()->{
            if(active==null || !chat.ownsInput(active))return;
            assist.clear();
            vm.select(seen,null);
            chat.references.clear();
            chat.manageItem(item,action,name);
        });
    }
    private void settings(ChatViewModel.Page owner,ChatViewModel.Page history){
        var dialog=sheet("教练设置");
        dialog.option("模型、授权与教练偏好",()->NavHostFragment.findNavController(this).navigate(R.id.cloud));
        dialog.option("对话用量（本机）",()->chat.usage().observe(getViewLifecycleOwner(),summary->{
            if(binding!=null && summary!=null)showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("对话用量")
                    .setMessage(summary).setPositiveButton("关闭",null));
        }));
        localOption(dialog);
        dialog.option("重量换算 · 本机",assistance::convert);
        dialog.option("手动编辑计划",()->Hub.plan(this,today()));
        dialog.option("计划草案与导入",()->go("import"));
        dialog.option("完整周排课",()->go("newWeek"));
        if(seen.local.stream().anyMatch(l->"preferenceCandidate".equals(l.kind)
                && l.revision==vm.vault.version() && l.expiresAt>System.currentTimeMillis()))
            dialog.option("待确认的教练偏好",()->go("preferences"));
        dialog.option("本地数据管理",()->NavHostFragment.findNavController(this).navigate(R.id.settings));
        if(!history.rows().isEmpty())dialog.option("清空本机会话",()->clearHistory(owner,history));
        dialog.show();
    }
    private void shortcuts() {
        if(active==null)return;
        var anchor=requireView().findViewById(R.id.coach22_more);
        var popup=overlay();
        popup.plus(anchor,()->{
            var menu=sheet("教练技能");
            for(var skill:CoachSkill.values())menu.option(skill.title,()->skill(skill));
            menu.show();
        },()->plans(false),this::records,()->plans(true));
    }
    private void skill(CoachSkill skill){
        if(!chat.ownsInput(active))return;
        if(!chat.references.refresh(seen)){renderReferences();toast("引用已变化，请重新选择");return;}
        String day=chat.references.day();
        if(skill==CoachSkill.ADJUST && "assist".equals(active.mode()) && assist.session!=null
                && (day==null || day.equals(assist.session.day))){
            assistance.tools();
            return;
        }
        if(day==null && assist.session!=null && "assist".equals(active.mode()))day=assist.session.day;
        if(skill==CoachSkill.PLAN && day!=null){Hub.plan(this,day);return;}
        if(skill==CoachSkill.ADJUST && seen.active()!=null && day==null){
            var choice=sheet("调整哪次训练？");
            choice.option("继续本场 · 保留已完成组",()->requireActivity().findViewById(R.id.resume_workout).performClick());
            choice.option("调整未开练的计划",()->carry("assist",null,null));
            choice.show();
            return;
        }
        carry(skill.route,skill==CoachSkill.ADJUST || skill==CoachSkill.NEXT?day:null,
                skill==CoachSkill.REVIEW?chat.references.recordId():null);
    }
    private void carry(String kind,String day,String workout){
        var args=ChatViewModel.route(kind,null);
        args.putString("dayOrMonday",day);
        args.putString("workoutId",workout);
        switchTask(()->navigate(args,null,true));
    }
    private void planning(){
        var cards=new ChatCards(binding.content);
        cards.message(CoachSkill.PLAN.title,true);
        cards.message("想安排哪段时间的训练？",false);
        LocalDate mon=LocalDate.now().with(DayOfWeek.MONDAY);
        var row=new LinearLayout(requireContext());
        for(String label:List.of("今天","本周","下周","选日期")){
            var option=flat(label,()->{
                if("选日期".equals(label)){
                    var date=LocalDate.now();
                    var picker=new android.app.DatePickerDialog(requireContext(),(v,y,m,d)->
                            Hub.plan(this,LocalDate.of(y,m+1,d).toString()),date.getYear(),date.getMonthValue()-1,date.getDayOfMonth());
                    menu=picker;
                    picker.show();
                }else if("今天".equals(label))carry("today",today(),null);
                else carry("inlineWeek",("本周".equals(label)?mon:mon.plusWeeks(1)).toString(),null);
            });
            option.setPadding(dp(2),0,dp(2),0);
            row.addView(option,new LinearLayout.LayoutParams(0,-2,1));
        }
        binding.content.addView(row,-1,-2);
        button("手动排课",false,()->Hub.plan(this,today()));
        button("完整周排课",false,()->carry("week",null,null));
        button("计划草案与导入",false,()->carry("import",null,null));
    }
    private void plans(boolean actions){
        if(actions && chat.references.day()!=null){entries(seen.plan(chat.references.day()));return;}
        State snapshot=seen;
        var dialog=sheet(actions?"先选择动作所在的计划":"引用计划 · 发送前另行核对");
        var days=new ArrayList<>(snapshot.plans);
        days.sort(Comparator.comparing((Plan p)->p.day.compareTo(today())<0)
                .thenComparingLong(p->Math.abs(LocalDate.parse(p.day).toEpochDay()-LocalDate.now().toEpochDay())));
        for(Plan p:days){
            if(p.entries.isEmpty())continue;
            dialog.option(p.day+" · "+p.entries.size()+" 项"+(Planning.locked(seen,p.day)?" · 已锁定":""),()->{
                if(snapshot!=seen){toast("计划已变化，请重新选择");return;}
                if(actions)entries(p);
                else {chat.references.select(seen,p,null);renderReferences();}
            });
        }
        if(days.stream().noneMatch(p->!p.entries.isEmpty()))
            dialog.option("还没有动作计划 · 去排课",()->Hub.plan(this,today()));
        dialog.show();
    }
    private void entries(Plan plan){
        if(plan==null)return;
        var dialog=sheet("选择动作 · "+plan.day);
        int i=0;
        for(Entry e:plan.entries){
            dialog.option((++i)+" · "+e.name+" · "+com.shilei.gym.ui.TrainingPage.load(e.load)
                    +" · "+PlanFill.groupCount(e)+" 组",()->{
                if(seen==null || seen.plan(plan.day)!=plan){toast("动作已变化，请重新选择");return;}
                chat.references.select(seen,plan,e);
                renderReferences();
            });
        }
        dialog.show();
    }
    private void records(){
        State source=seen;
        var dialog=sheet("引用记录 · 仅用于本机复盘");
        int count=0;
        for(var record:Training.history(seen)){
            if(!TrainingStats.validSession(record))continue;
            String start=Instant.ofEpochMilli(record.startedAt).atZone(ZoneId.systemDefault()).toLocalTime()
                    .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
            dialog.option((++count)+" · "+record.day+" "+start+" · "+TrainingStats.completedGroups(record)+" 组",()->{
                if(source!=seen){toast("记录已变化，请重新选择");return;}
                chat.references.select(seen,record);
                renderReferences();
            });
        }
        if(count==0)dialog.option("没有可引用的有效场次",null);
        dialog.show();
    }
    private void attachment(String title,Runnable remove){
        var chip=flat(title+"  ×",()->{remove.run();renderReferences();});
        chip.setContentDescription("移除引用 "+title);
        chip.setTextSize(13);
        chip.setMinHeight(dp(48));
        attachments.addView(chip);
    }
    private void renderReferences(){
        if(attachments==null || seen==null)return;
        attachments.removeAllViews();
        var refs=chat.references;
        if(!refs.empty())assist.forgetGrant();
        if(!refs.refresh(seen))toast("已移除来源发生变化的引用");
        attachments.setVisibility(refs.empty()?View.GONE:View.VISIBLE);
        if(refs.day()!=null)attachment(refs.day()+" 计划",refs::removePlan);
        var action=refs.action(seen);
        if(action!=null)attachment(action.name+" · 第 "+(seen.plan(refs.day()).entries.indexOf(action)+1)+" 项",refs::removeEntry);
        if(refs.recordId()!=null){
            attachment(refs.recordDay()+" 记录 · 本机",refs::removeRecord);
            attachments.addView(flat("查看复盘",()->carry("review",null,refs.recordId())));
        }
    }
    String referenceFocus(AssistSession task){
        return chat.references.focus(seen,task);
    }
    int referenceRevision(){return chat.references.revision;}
    boolean hasReferences(){return !chat.references.empty();}
    void sentReferences(){chat.references.clear();renderReferences();}
    private boolean sendReferences(String value){
        var refs=chat.references;
        if(refs.empty())return false;
        if(!refs.refresh(seen)){renderReferences();toast("引用变化，请核对后重新发送");return true;}
        if(!vm.vault.enabled()){
            if(refs.recordId()!=null){
                if("review".equals(active.mode()) && refs.recordId().equals(active.workout()))
                    toast("这条记录仅供本机复盘，移除引用后可继续其他提问");
                else carry("review",null,refs.recordId());
            }else if("assist".equals(active.mode()) && assist.session!=null && assist.session.day.equals(refs.day())){
                try{
                    var focus=referenceFocus(assist.session);
                    if(focus!=null)assist.session.select(seen,focus);
                    sentReferences();
                    refreshAssist();
                    toast("已在本机选中，请用调整控件预览变化。输入已保留");
                } catch(IllegalArgumentException | IllegalStateException stale){
                    toast("当前预览中找不到该动作，请重新选择");
                }
            }else carry("assist",refs.day(),null);
            return true;
        }
        if("week".equals(active.mode())){
            toast("周排课只使用本周条件，请先移除单日引用");
            return true;
        }
        if(refs.recordId()==null && "assist".equals(active.mode()) && assist.session!=null
                && assist.session.day.equals(refs.day()))return false;
        if(refs.recordId()==null && refs.day()!=null && List.of("home","review","four","planChoice","suggestions").contains(active.mode())){
            assistance.fromComposer(value,refs.day());
            return true;
        }
        var owner=active;
        int revision=refs.revision;
        long ticket=com.shilei.gym.CoachForeground.ticket();
        String note=refs.recordId()==null?"":"记录仅供本机查看，不随本次提问发送。\n";
        var dialog=new MaterialAlertDialogBuilder(requireContext()).setTitle("本次使用哪些资料？")
                .setMessage(note+"普通问答只发送提问。训练协助会先展示本轮可用的计划与动作。")
                .setNegativeButton("保留输入",null)
                .setNeutralButton("普通问答",(d,i)->{
                    if(owner==active && revision==refs.revision && value.equals(typed().trim())
                            && com.shilei.gym.CoachForeground.current(ticket))ordinary(value);
                });
        if(refs.day()!=null)dialog.setPositiveButton("训练协助",(d,i)->{
            if(active!=owner || revision!=refs.revision || !value.equals(typed().trim())
                    || !com.shilei.gym.CoachForeground.current(ticket))return;
            if("assist".equals(active.mode()) && assist.session!=null && assist.session.day.equals(refs.day())){
                assistance.intercept(value);
            }else if(assist.session!=null && assist.session.preview()!=null){
                toast("请先处理当前日期的预览");
            }else{
                pendingReference=value;
                pendingRevision=revision;
                carry("assist",refs.day(),null);
            }
        });
        else dialog.setPositiveButton("本机复盘",(d,i)->{
            if(owner==active && revision==refs.revision)carry("review",null,refs.recordId());
        });
        showDialog(dialog);
        return true;
    }
    private void talk() {
        if (seen==null || busy() || !chat.ownsInput(active)) return;
        String value=input.getText().toString().trim();
        if (value.isBlank()) return;
        if(value.length()>Coach.DIALOGUE_QUESTION_CHARS) {
            input.setError("请缩短至 "+Coach.DIALOGUE_QUESTION_CHARS+" 字符以内，原文已保留");
            return;
        }
        ((android.view.inputmethod.InputMethodManager)requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(input.getWindowToken(),0);
        if(sendReferences(value))return;
        if(vm.vault.enabled()) {
            if(assistance.intercept(value))return;
            ordinary(value);
            return;
        }
        localOnly(value);
    }
    void localOption(CoachMenu menu){
        if(!vm.vault.enabled() || typed().isBlank())return;
        var owner=active;
        menu.option("仅在本机处理输入",()->{
            if(owner!=active || !chat.ownsInput(owner) || busy() || assist.paused || typed().isBlank())return;
            if(!chat.references.empty()){
                toast("本机指令不附带引用，请先移除引用或选择对应技能");
                return;
            }
            localOnly(typed().trim());
        });
    }
    private void localOnly(String value) {
        if (active!=null && "week".equals(active.mode()) && weekly()!=null && weekly().adjust(value)) {
            input.setText("");
            return;
        }
        if(CoachMemory.offer(this,gym,seen,chat,active,value,once->{
            if("week".equals(active.mode()) && weekly()!=null) {weekly().temporary(once);return;}
            input.setText(once);
            if(!busy())localOnly(once);
        })) {input.setText("");return;}
        if(localReply(value)) return;
        if(vm.vault.enabled()){
            String local=intent(value,false);
            if(local==null){toast("未匹配本机操作，请使用控件，输入未发送");return;}
            Bundle route=ChatViewModel.route(local,null);
            if("week".equals(local) && currentWeek(value))route.putString("dayOrMonday",today());
            entry(route,value);
        }else ordinary(value);
    }

    /** Explicit "question only" on a new conversation. No thread, tools, attachments or history. */
    void sendQuestionOnly(String text){
        if(busy() || !chat.ownsInput(active) || !text.equals(typed().trim()) || !vm.vault.enabled())return;
        var task=CoachTask.ask(seen,vm.vault.version(),text,null,vm.vault.model());
        input.setText("");
        vm.select(seen,null);
        chat.compose(text,null);
        vm.start(seen,task);
        sentReferences();
    }

    void ordinary(String value) {
        var old = active == null ? null : active.card();
        if (old!=null && (!"chat".equals(old.header().taskKind) || old.header().archived
                || old.header().consent != chat.grant())) old = null;
        String kind=vm.vault.enabled()?null:intent(value,old!=null);
        input.setText("");
        if (kind != null) {
            Bundle args=ChatViewModel.route(kind,null);
            if (kind.equals("week") && currentWeek(value)) args.putString("dayOrMonday",today());
            entry(args,value);
            return;
        }
        vm.select(seen,null);
        chat.compose(value,old);
        if (vm.vault.enabled()) ask();
    }
    enum Prompt {
        WEEK("帮我安排一周训练","帮我排一周","week"),
        SHORTER("今天时间不够，能缩短训练吗？","缩短训练","duration"),
        REVIEW("上次训练完成得怎么样？","上次练得如何？","review"),
        NEXT("下次训练该怎么调整？","下次怎么练？","suggestions"),
        TREND("近四周的训练有什么变化？","近四周有进步吗？","four"),
        IMPORT("有哪些计划可以导入？","导入计划","import"),
        TODAY("帮我制定今日计划","今日计划","today");
        final String title, shortText, mode;
        Prompt(String title,String shortText,String mode) {
            this.title=title;
            this.shortText=shortText;
            this.mode=mode;
        }
    }
    static String intent(String text) {
        return intent(text,false);
    }
    static boolean currentWeek(String text) {
        String value=text.replaceAll("\\s+","");
        return value.contains("本周") || value.contains("这周");
    }
    static String intent(String text, boolean followUp) {
        String command = text.replaceAll("\\s+","").replaceFirst("^(请)?(帮我|给我|我想|我要|麻烦|我)?","")
                .replaceFirst("[吧。！!？?]$","");
        for(Prompt prompt:Prompt.values()) {
            if(text.equals(prompt.title) || text.equals(prompt.shortText)
                    || (text+"？").equals(prompt.title) || (text+"？").equals(prompt.shortText))return prompt.mode;
        }
        if (followUp && command.matches("((今天)?(只有|只练|练)?([0-9]+分钟|半小时)|一周|四周|4周|28天|上次训练)")) return null;
        if(command.matches("(安排|制定|生成|规划|排)(一下|一个)?(一周|本周|这周|下周)(增肌|减脂|力量|耐力)?训练(计划)?[，,]每周[一二三四五六七1-7]天"))return "week";
        if (command.matches("(一键)?导入(训练)?(计划)?")) return "import";
        if (command.matches("(看|看看|查看|复盘|分析)?(最近|近|过去)?(四周|4周|28天)(的)?(训练)?(图表|趋势|统计|复盘|数据)?")
                || command.matches("(查看|看)?(训练)?(图表|趋势)")) return "four";
        if (command.matches("复盘(一下)?((上次|这次|最近一次)(的)?)?(训练)?|上次训练(复盘)?")) return "review";
        if (command.matches("(AI)?排课|(安排|生成|制定|规划|排)(一下|一个)?(一周|这周|本周|下周)(的)?(训练)?(计划)?|周计划|(本周|下周)(训练)?(计划|排课)|下周训练")) return "week";
        if (command.matches("(调整)?今天(的)?(训练)?(时长|只有|只练|改成|练|限时)?([0-9]+分钟|半小时)|调整今天(的)?(时长)?|[0-9]+分钟")) return "duration";
        if (command.matches("(生成|安排|调整|查看)?(今日|今天)(的)?(训练)?计划|今天怎么练")) return "today";
        if (command.matches("(查看|看看|看)?(本地|训练|计划)?(进阶|调整|优化|改进)?建议|进阶|下次目标|哪些地方可以调整")) return "suggestions";
        return null;
    }
    private GradientDrawable rounded(int color) {
        return ViewStyles.round(requireContext(),16,requireContext().getColor(color));
    }
    private void action(CoachSkill prompt,int icon,int tint,int tile) {
        TextView item=add(new TextView(requireContext()));
        item.setText(prompt.title);
        item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        item.setTextColor(requireContext().getColor(R.color.ink));
        item.setTextSize(15);
        item.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        boolean compact=getResources().getConfiguration().screenHeightDp<850;
        item.setMinHeight(dp(compact?50:56));
        item.setPadding(dp(13),dp(compact?5:9),dp(13),dp(compact?5:9));
        if(compact)((LinearLayout.LayoutParams)item.getLayoutParams()).topMargin=dp(7);
        item.setCompoundDrawablePadding(dp(12));
        var square=rounded(tile);
        square.setCornerRadius(dp(14));
        var art=Objects.requireNonNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(requireContext(),icon)).mutate();
        art.setTint(requireContext().getColor(tint));
        var start=new LayerDrawable(new Drawable[]{square,new InsetDrawable(art,dp(9))});
        start.setBounds(0,0,dp(40),dp(40));
        var end=Objects.requireNonNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(requireContext(),R.drawable.v22_chevron));
        end.setBounds(0,0,dp(17),dp(17));
        item.setCompoundDrawablesRelative(start,null,end,null);
        var bg=rounded(R.color.card_surface);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1),requireContext().getColor(R.color.edge));
        item.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x203163D8),bg,null));
        item.setOnClickListener(v->skill(prompt));
    }
    private void welcome() {
        boolean compact=getResources().getConfiguration().screenHeightDp<850;
        binding.content.addView(new Space(requireContext()),-1,dp(compact?26:65));
        ImageView logo=new ImageView(requireContext());
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        logo.setImageResource(R.drawable.v22_robot);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        binding.content.addView(logo,-1,dp(compact?76:92));
        TextView title=heading("今天想怎么练？");
        title.setGravity(Gravity.CENTER);
        title.setTextSize(22);
        if(compact)((LinearLayout.LayoutParams)title.getLayoutParams()).topMargin=dp(5);
        title.setPadding(0,0,0,0);
        title.setTextColor(requireContext().getColor(R.color.ink));
        TextView subtitle=text("从一个目标开始，或聊聊上次训练。");
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setTextSize(13);
        if(compact)((LinearLayout.LayoutParams)subtitle.getLayoutParams()).topMargin=dp(4);
        subtitle.setPadding(0,0,0,dp(compact?4:12));
        subtitle.setTextColor(requireContext().getColor(R.color.muted));
        for(var skill:CoachSkill.HOME){
            switch(skill){
                case REVIEW -> action(skill,R.drawable.coach22_history,R.color.coach22_violet,R.color.coach22_lilac);
                case PLAN -> action(skill,R.drawable.v22_sparkle,R.color.coach22_primary,R.color.coach22_sky);
                case RECENT -> action(skill,R.drawable.coach22_chart,R.color.coach22_green,R.color.coach22_mint);
                default -> throw new IllegalStateException();
            }
        }
        assistance.homeHint();
    }
    private void preferences(){
        for (Local l : seen.local)
            if ("preferenceCandidate".equals(l.kind) && l.revision == vm.vault.version()
                    && l.expiresAt > System.currentTimeMillis())
                candidate(null, CoachTask.JSON.fromJson(l.payload, Preference.class));

    }
    private void offline() {
        text("云端未启用。仍可在本地答题、手动排课和查看统计。");
        button("配置云端功能",false,() -> NavHostFragment.findNavController(this).navigate(R.id.cloud));
        button("手动安排训练",false,() -> Hub.plan(this,today()));
    }
    private void openItem(ChatViewModel.Item item) {
        entry(ChatViewModel.route(item.daily()?"daily":"week",item.id()));
    }
    private void clearHistory(ChatViewModel.Page owner,ChatViewModel.Page history) {
        confirm("清空 "+history.rows().size()+" 个会话？","已确认的计划、训练和长期偏好保留。","清空",()->{
            if(active!=owner || busy())return;
            vm.select(seen,null);
            chat.deleteAll(history);
        });
    }
    private void list() {
        if("history".equals(active.mode()))button("新建周排课",false,()->go("newWeek"));
        heading("历史会话 · "+active.rows().size());
        if (active.rows().isEmpty()) text("还没有会话。点新建后选择任务即可开始。");
        for (var item:active.rows())
            button(item.title()+"\n"+item.detail(),false,
                    () -> openItem(item));
        if ("choose".equals(active.mode())) {
            button("另建本周会话",false,()->{
                Bundle args=ChatViewModel.route("newWeek",null);
                args.putString("dayOrMonday",active.day());
                entry(args);
            });
        } else if (!active.rows().isEmpty()) {
            var rows=active;
            button("清空本机会话",false,()->clearHistory(rows,rows));
        }
    }
    private void bubble(TextView view,boolean me) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(requireContext().getColor(me?R.color.blue_panel:R.color.card_surface));
        bg.setCornerRadius(dp(16));
        view.setBackground(bg);
        view.setTextColor(requireContext().getColor(R.color.ink));
        view.setPadding(dp(16),dp(12),dp(16),dp(12));
        var params=(LinearLayout.LayoutParams)view.getLayoutParams();
        params.width=ViewGroup.LayoutParams.WRAP_CONTENT;
        params.gravity=me?Gravity.END:Gravity.START;
        view.setMaxWidth(dp(Math.max(128,getResources().getConfiguration().screenWidthDp-68)));
        view.setLayoutParams(params);
    }
    private void ideas() {
        ChatCards feed=new ChatCards(binding.content);
        feed.message(chat.command==null?"哪些地方可以调整？":chat.command,true);
        var p=chat.preview(seen,active.day());
        if(p==null || p.changes().isEmpty()) {
            feed.message(p==null?"请选择尚未开练的计划，或先安排训练。":"这一天暂无可自动调整的目标。可查看依据或选择其他日期。",false);
            button("选择训练日与查看决定",false,()->LocalPanels.suggestions(this,null));
            button("去计划页",true,()->Hub.plan(this,active.day()==null?today():active.day()));
            return;
        }
        topic(p.day()+" · 调整建议");
        String title=seen.plan(p.day()).title;
        if(title==null || title.isBlank())title="训练计划";
        int count=p.changes().size();
        feed.message("整理了 "+count+" 条本地建议。先看看前后差异，选择后再应用。",false);
        var card=feed.card(R.drawable.v22_sparkle,"计划建议 · 本地","待选择",false,true);
        feed.title(card,title+" · "+count+" 条建议",p.day()+" · 依据最近可比训练");
        for(var change:p.changes())feed.delta(card,change.title(),Units.changeDetail(change.detail()));
        feed.actions(card,"查看依据",()->LocalPanels.evidence(this,null),"逐项选择",false,
                ()->LocalPanels.suggestions(this,p.day()));
        TextView another=text("选择其他训练日或查看决定  ›");
        another.setGravity(Gravity.CENTER);
        another.setMinHeight(dp(48));
        another.setTextSize(13);
        another.setTextColor(requireContext().getColor(R.color.pine));
        another.setOnClickListener(v->LocalPanels.suggestions(this,null));
    }
    private void decision() {
        ChatCards feed=new ChatCards(binding.content);
        String id=active.id();
        Local marker=seen.local(LocalChanges.KIND,id);
        var receipt=marker==null?null:LocalChanges.receipt(seen,marker);
        if(receipt==null) {
            feed.message("相关记录已变化，原建议依据不再展示。",false);
            return;
        }
        var card=feed.card(R.drawable.v22_sparkle,"计划建议 · 本地",receipt.declined()?"已拒绝":"已处理",true,true);
        feed.title(card,"调整结果",receipt.day());
        for(String line:receipt.decisions()) {
            int split=line.indexOf('\n');
            if(split>0)feed.delta(card,line.substring(0,split),Units.changeDetail(line.substring(split+1)));
            else feed.detail(card,line);
        }
        feed.actions(card,"查看决定",()->LocalPanels.receipt(this,id),"查看当前计划",false,
                ()->Hub.plan(this,receipt.day()));
        feed.message(receipt.declined()?"已保留原计划。":"已应用选中的调整，训练实绩保持不变。",false);
    }
    private void report(String selected,String title) {
        ChatCards feed=new ChatCards(binding.content);
        if(!detachedTopic && (active.card()==null || (!active.card().header().archived && active.card().header().consent==chat.grant()))) {
            discussion=Discussion.review(seen,selected,chat.grant());
            topic(title);
        }
        var card=feed.card(R.drawable.coach22_chart,title,"本地统计",true,false);
        card.addView(ReviewCard.report(this,seen,selected),-1,-2);
        feed.actions(card,"完整复盘",()->LocalPanels.evidence(this,selected),"查看调整建议",false,
                ()->go("suggestions"));
    }
    private void inspect(String workout,boolean four) {
        if (!four && workout==null) {
            var newest=Training.history(seen).stream().filter(TrainingStats::validSession).findFirst();
            if (newest.isPresent()) workout=newest.get().id;
        }
        final String selected=workout;
        if(!four && selected!=null && active.workout()==null)chat.remember("review",null,null,selected);
        var records=Training.history(seen).stream().filter(TrainingStats::validSession)
                .filter(w -> four ? w.day.compareTo(LocalDate.now().minusDays(27).toString())>=0 && w.day.compareTo(today())<=0
                        : w.id.equals(selected)).collect(java.util.stream.Collectors.toList());
        ChatCards feed=new ChatCards(binding.content);
        feed.message(chat.command!=null?chat.command:four?"看看最近四周":"复盘这次训练",true);
        String range=four?LocalDate.now().minusDays(27)+" 至 "+today():
                records.isEmpty()?"所选训练":records.get(0).day;
        int groups=records.stream().mapToInt(TrainingStats::completedGroups).sum();
        String source=range+" · "+records.size()+" 场有效训练 · "+groups+" 个工作组";
        StringJoiner days=new StringJoiner("\n");
        for(var w:records)days.add(w.day+" · "+TrainingStats.completedGroups(w)+" 个工作组"
                +(w.snapshot==null?" · 手动训练":" · 计划 "+TrainingStats.plannedGroups(w.snapshot)+" 组"));
        String count="本机 · 已核对 "+records.size()+" 场训练";
        var toggle=flat(count+(chat.reviewingSteps?"  ⌃":"  ›"),()->{
            chat.reviewingSteps=!chat.reviewingSteps;
            render(vm.screen.getValue());
        });
        binding.content.addView(toggle);
        if(chat.reviewingSteps)text(source+"\n按已结束的有效训练筛选，排除热身及无效组。"
                +(records.isEmpty()?"未找到符合条件的记录。":"\n"+days));
        if (records.isEmpty()) { heading("没有可复盘的有效场次"); button("去计划页",true,()->Hub.plan(this,today()));return; }
        var record=records.get(0);
        if(four)feed.message(source+"。总量变化不代表力量增长，需要对照同动作、同口径实绩。",false);
        else{
            long duration=record.endedAt-record.startedAt;
            boolean reliable=record.startedAt>0 && duration>0 && record.entries.stream().flatMap(e->e.sets.stream())
                    .noneMatch(row->row.status==Status.DONE && (row.completedAt<record.startedAt || row.completedAt>record.endedAt));
            feed.message(record.day+" · 实际完成 "+groups+" 个工作组"
                    +(reliable?" · 记录用时 "+((duration+59999)/60000)+" 分钟":" · 用时无法核对"),false);
        }
        String title=record.snapshot==null ? null : record.snapshot.title;
        report(selected,four?"近四周复盘":record.day+" · "+(title==null || title.isBlank()?"训练复盘":title));
        if (!vm.vault.enabled()) return;
        button("核对并请求云端复盘",false,()->{
            CoachTask task=CoachTask.create(seen,vm.vault.version(),four?
                    "只读总结近四周频次、内置动作工作组和未达目标的可比记录。指出证据不足，不安排训练。":
                    "概括这次训练的实绩和下一次可关注的事项。",true,false,false,0,Collections.emptyList());
            task.workoutId=selected;
            task.fourWeeks=four;
            authorize(task);
        });
    }
    record ReviewPeriod(String label,boolean current) {}
    static ReviewPeriod period(String day,boolean four,long version,State state,LocalDate today) {
        try {
            LocalDate end=LocalDate.parse(day);
            String label=four?"原复盘时段 · "+end.minusDays(27)+" 至 "+end:"原回答日期 · "+end;
            return new ReviewPeriod(label,end.equals(today) && version==state.version);
        } catch(DateTimeException | NullPointerException old) {
            return new ReviewPeriod("原复盘日期不可用",false);
        }
    }
    private void reviewEvidence(String day,boolean four,long version,String workoutId) {
        var range=period(day,four,version,seen,LocalDate.now());
        text(range.label());
        if(range.current()) {
            text("图表由本机单独计算，包含本地记录。自建动作未发送给模型。");
            report(four?null:workoutId,"同期本地统计");
        } else {
            text("日期或数据已变化，当前统计与原回答分开查看。");
            button("查看最新本地统计",false,()->LocalPanels.evidence(this,four?null:workoutId));
        }
    }
    private void ask() {
        if (chat.question==null || busy() || active==null || !"chat".equals(active.mode())) return;
        if(preparing)return;
        preparing=true;
        var owner=active;
        var source=seen;
        chat.prepare(owner,chat.question).observe(getViewLifecycleOwner(),task->{
            preparing=false;
            if(active!=owner || !chat.ownsInput(owner) || busy() || source!=seen)return;
            if(task==null){toast("会话已变化或内容过长，请重新核对或缩小范围");return;}
            authorize(task);
        });
    }

    private void transcript(ChatCards feed, DailyThreads.Card card) {
        if (card==null || card.header().consent!=chat.grant()) return;
        int start=Math.max(0,card.turns().size()-chat.visibleTurns);
        if(start>0) {
            var owner=active;
            LinearLayout previous=new LinearLayout(requireContext());
            previous.setOrientation(LinearLayout.VERTICAL);
            binding.content.addView(previous,-1,-2);
            int[] loaded={card.turns().size()-start};
            MaterialButton more=flat("查看更早消息",()->{});
            previous.addView(more);
            more.setOnClickListener(v->{
                more.setEnabled(false);
                chat.older(owner,loaded[0]).observe(getViewLifecycleOwner(),items->{
                    if(owner!=active || !chat.ownsInput(owner) || !previous.isAttachedToWindow())return;
                    if(items==null){toast("会话已变化，请重新打开");return;}
                    int height=previous.getHeight(), y=scroll.getScrollY();
                    LinearLayout block=new LinearLayout(requireContext());
                    block.setOrientation(LinearLayout.VERTICAL);
                    previous.addView(block,1);
                    ChatCards older=new ChatCards(block);
                    int from=Math.max(0,items.size()-ChatViewModel.WINDOW);
                    for(var turn:items.subList(from,items.size())) {
                        older.message(turn.question(),true);
                        older.message(com.shilei.gym.coach.AssistProtocol.displayReply(turn.answer()),false);
                        loaded[0]++;
                    }
                    chat.visibleTurns=loaded[0];
                    more.setVisibility(from>0?View.VISIBLE:View.GONE);
                    more.setEnabled(true);
                    previous.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
                        @Override public void onLayoutChange(View view,int l,int t,int r,int b,int ol,int ot,int or,int ob) {
                            view.removeOnLayoutChangeListener(this);
                            if(active==owner && scroll!=null)scroll.scrollTo(0,y+view.getHeight()-height);
                        }
                    });
                });
            });
        }
        for (var turn:card.turns().subList(start,card.turns().size())) {
            feed.message(turn.question(),true);
            feed.message(com.shilei.gym.coach.AssistProtocol.displayReply(turn.answer()),false);
        }
    }
    private void latest() {
        if(chat.readingY>=0 || readingEarlier){
            jumpToLatest.setVisibility(View.VISIBLE);
            return;
        }
        var target=scroll;
        var content=binding.content;
        content.post(()->{if (target==scroll) target.scrollTo(0,content.getHeight());});
    }
    private void restoreReading(){
        if(chat.readingY<0 || scroll==null)return;
        View target=scroll;
        int y=chat.readingY;
        target.post(()->{
            if(target==scroll && chat.readingY==y){
                target.scrollTo(0,y);
                readingEarlier=target.canScrollVertically(1);
                if(!readingEarlier)jumpToLatest.setVisibility(View.GONE);
                chat.readingY=-1;
            }
        });
    }
    static Exercise localExample(String question) {
        if (question.matches(".*(痛|疼|受伤|损伤|不适|治疗|康复|诊断|扭伤|拉伤).*")) return null;
        Exercise best = null;
        int length = 0;
        for (Exercise x : Training.exercises(new State())) {
            for (String label : List.of(x.name,x.aliases)) {
                if (label.length()>length && question.contains(label)) {
                    best = x;
                    length = label.length();
                }
            }
            if (best==null && x.name.startsWith("杠铃") && x.name.length()>=4
                    && question.contains(x.name.substring(2))) best=x;
        }
        return best;
    }
    private void pendingQuestion(CoachViewModel.Screen screen) {
        ChatCards feed=new ChatCards(binding.content);
        transcript(feed,active.card());
        String question=chat.question;
        feed.message(question,true);
        if (screen!=null && !screen.message().isBlank()) feed.message(screen.message(),false);
        if (!vm.vault.enabled()) {
            var card=feed.card(R.drawable.v22_robot,"本地模式 · 消息未发送","仅本机",false,false);
            Plan plan=seen.plan(today());
            String tip=plan!=null && !plan.entries.isEmpty() ? "今天已安排 "+plan.entries.size()+" 个动作，可在计划页查看每组目标。"
                    : Planning.resting(seen,today()) ? "今天是休息日，可在计划页查看后续安排。"
                    : "今天还没有计划，可在计划页选择动作并设置组数。";
            Exercise example=localExample(question);
            feed.title(card,example==null?"云端问答未开启":"本地动作库 · "+example.name,
                    (example==null?tip:example.instructions)+" 开启云端后仍需核对发送内容。");
            feed.actions(card,"查看今日计划",()->Hub.plan(this,today()),"云端设置",false,
                    ()->NavHostFragment.findNavController(this).navigate(R.id.cloud));
        } else {
            button("核对并发送",true,this::ask);
        }
        add(flat("重新编辑",()->{
            if (!input.getText().toString().isBlank()) { toast("请先处理输入框中的草稿"); return; }
            input.setText(question);
            input.setSelection(input.length());
            input.requestFocus();
        }));
        latest();
    }
    private void card(DailyThreads.Card card) {
        var h=card.header();
        heading((h.title==null || h.title.isBlank()?"教练会话":h.title)+(h.day==null?"":" · "+h.day));
        if ("chat".equals(h.taskKind)) {
            add(flat("会话管理",()->{
                var dialog=sheet("会话管理");
                if (!h.archived) dialog.option("修改名称",()->rename(card));
                dialog.option(h.archived?"恢复会话":"归档为只读",()->chat.manage(card,"archive",null));
                dialog.option("删除此会话",()->remove(card));
                dialog.show();
            }));
            if (h.archived || card.turns().isEmpty()) text(h.archived?"归档只读":h.status);
            transcript(new ChatCards(binding.content),card);
            if(readingY>=0) {
                int position=readingY;
                readingY=-1;
                scroll.post(()->{if(scroll!=null)scroll.scrollTo(0,position);});
            } else latest();
            return;
        }
        bubble(text(("已导入".equals(h.status)?"✓ ":"") + h.status + (h.archived?" · 归档只读":"")),true);
        if (!card.body().isEmpty() && h.consent==chat.grant()) bubble(text(card.body()),false);
        if ("已导入".equals(h.status)) {
            Local receipt=seen.local(CoachTask.RECEIPT,card.id());
            if (receipt!=null && receipt.revision>1000000000000L)
                text("导入时间 · "+Instant.ofEpochMilli(receipt.revision).atZone(ZoneId.systemDefault()).toLocalDateTime().withNano(0));
            button("查看计划",true,()->Hub.plan(this,h.day));
        } else if ("已完成".equals(h.status) && ("four".equals(h.taskKind)||h.workoutId!=null)) {
            reviewEvidence(h.day,"four".equals(h.taskKind),h.sourceVersion,h.workoutId);
        }
        text("本机保存 · 约 "+((card.bytes()+1023)/1024)+" KiB");
        if (!h.archived) button("修改名称",false,()->rename(card));
        button(h.archived?"恢复会话":"归档为只读",false,()->chat.manage(card,"archive",null));
        button("删除此会话",false,()->remove(card));
    }
    private void rename(DailyThreads.Card card) {
        EditText name=new EditText(requireContext());
        name.setText(card.header().title);
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("会话名称").setView(name)
                .setPositiveButton("保存",(d,i)->chat.manage(card,"rename",name.getText().toString())).setNegativeButton("取消",null));
    }
    private void remove(DailyThreads.Card card) {
        confirm("删除此会话？","已确认的计划及偏好保留。","删除",()->{
            if (busy() || active.card()!=card) return;
            vm.select(seen,null);
            chat.manage(card,"delete",null);
        });
    }
    private void render(CoachViewModel.Screen screen) {
        if (seen==null || binding==null || active==null || "week".equals(active.mode())) return;
        updateSend(busy());
        if (screen!=null && screen.busy() && live!=null) {
            boolean pinned = !scroll.canScrollVertically(1);
            live.setText(screen.message().stripLeading().startsWith("{")?"正在核对回复…":screen.message());
            events.setText(screen.events());
            if (pinned) latest();
            return;
        }
        if(live!=null && scroll.canScrollVertically(1))readingY=scroll.getScrollY();
        else if(live!=null)chat.visibleTurns=ChatViewModel.WINDOW;
        clearTopic();
        live=events=null;
        binding.content.removeAllViews();
        if (!active.message().isEmpty()) text(active.message());
        if ("assist".equals(active.mode())) {
            assistance.render();
            return;
        }
        if (screen!=null && screen.busy()) {
            ChatCards feed=new ChatCards(binding.content);
            if ("chat".equals(active.mode())) transcript(feed,active.card());
            if(vm.userTurn()!=null)feed.message(vm.userTurn(),true);
            live=feed.message(screen.message(),false);
            events=text(screen.events());
            events.setTextSize(12);
            events.setTextColor(requireContext().getColor(R.color.muted));
            latest();
            return;
        }
        if (screen!=null && screen.task()!=null && screen.task().reply!=null) {
            CoachTask done=screen.task();
            if (seen.dataset.equals(done.dataset) && chat.grant()==done.consent) {
                vm.select(seen,null);
                chat.answered(done.reply);
            }
            return;
        }
        if ("chat".equals(active.mode()) && chat.question!=null) {
            pendingQuestion(screen);
            return;
        }
        if (screen!=null && !screen.message().isEmpty()) {
            new ChatCards(binding.content).message(screen.message(),false);
            if(screen.task()==null && ("home".equals(active.mode()) || "recent".equals(active.mode())))return;
        }
        CoachTask task = screen==null?null:screen.task();
        if (chat.command!=null && Set.of("today","duration","chooseImport").contains(active.mode()))
            new ChatCards(binding.content).message(chat.command,true);
        if ("daily".equals(active.mode()) && (task==null || active.card().header().archived || !task.id.equals(active.id()))) {
            card(active.card());
            return;
        }
        if ("history".equals(active.mode()) || "choose".equals(active.mode())) { list(); return; }
        if ("chooseImport".equals(active.mode())) {
            for(var row:active.rows())button(row.title()+"\n"+row.detail(),false,
                    ()->openItem(row));
            button("AI 排课",true,()->go("week"));
            return;
        }
        if ("suggestions".equals(active.mode())) {ideas();return;}
        if ("decision".equals(active.mode())) {decision();return;}
        if (task!=null && (!vm.vault.enabled() || task.consent!=vm.vault.version()
                || !task.dataset.equals(seen.dataset) || task.version!=seen.version)) {
            text("授权或训练记录已变化，请重新核对。");
            return;
        }
        if (task==null) {
            switch(active.mode()) {
                case "planChoice" -> planning();
                case "preferences" -> preferences();
                case "today" -> { if (vm.vault.enabled()) form(null); else offline(); }
                case "review","four" -> inspect(active.workout(),"four".equals(active.mode()));
                default -> welcome();
            }
            return;
        }
        if (task.result == null) {
            heading("上次查询中断");
            text(task.goal);
            if (task.deadline > System.currentTimeMillis())
                button("继续本次查询", true, () -> authorize(task));
            button("放弃并重新发起", false, vm::cancel);
        } else {
            Coach.Result result = task.result;
            heading(switch (result.kind) {
                case "draft" -> task.day + " · 计划预览 " + task.preview;
                case "review" -> task.fourWeeks ? "近四周复盘" : "所选训练复盘";
                case "question" -> "还需补充";
                default -> "条件冲突";
            });
            if (result.text != null) new ChatCards(binding.content).message(result.text,false);
            if (task.review) reviewEvidence(task.day,task.fourWeeks,task.version,task.workoutId);
            if (task.review) button("去计划页",false,()->Hub.plan(this,today()));
            if (result.plan != null) preview(task);
            for (Preference p : result.candidates) candidate(task, p);
            if ("question".equals(result.kind)) form(task);
            if (!task.review) button("取消任务并清除候选", false, vm::cancel);
            text("请求 " + result.requests + " 次 · 工具 " + result.toolCalls + " 次 · 压缩 " + result.compactions
                    + " 次\n已知输入 " + (result.requests>result.unknownUsage?result.promptTokens:"未知") + " token（缓存命中 " + (result.cacheSamples>0?result.cacheHitTokens:"未知")
                    + "）· 输出 " + (result.requests>result.unknownUsage?result.completionTokens:"未知") + " · 未知用量 " + result.unknownUsage + " 次");
        }
        if (!screen.events().isEmpty()) {
            button("查看操作记录", false, () -> showDialog(new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("操作记录").setMessage(screen.events()).setPositiveButton("关闭", null)));
        }
    }

    private void form(CoachTask previous) {
        String day = LocalDate.now().toString();
        boolean started = seen.startedDays.contains(day) || seen.local("started", day) != null || seen.sessions.stream().anyMatch(w -> day.equals(w.day));
        String reason = CoachTask.manualReason(seen, day);
        if (!started && reason != null) text(reason);
        else if (!started) {
            heading(previous == null ? "今天想怎么练？" : "补充后重新确认");
            EditText prompt = field("训练目标和要求", previous == null ? Objects.toString(chat.command,"") : previous.goal + "\n",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            EditText minutes = field("时长上限（分钟，可留空）", previous != null && previous.minutes > 0
                    ? String.valueOf(previous.minutes) : "", InputType.TYPE_CLASS_NUMBER);
            text("硬性限制请使用上限和排除列表设置。仅发送内置动作，不会发送自建名称、饮食和备注。");
            if (previous != null) {
                excluded.clear();
                excluded.addAll(previous.excluded);
                clarification=prompt;
                clarificationLimit=minutes;
                topic(previous.day+" · 补充训练条件");
            }
            button("排除本次不做的动作", false, this::chooseExclusions);
            MaterialCheckBox react = add(new MaterialCheckBox(requireContext()));
            react.setText("分步查证 · 可查询最近训练，最多 4 次请求");
            react.setChecked(previous != null && previous.react);
            MaterialCheckBox weight = add(new MaterialCheckBox(requireContext()));
            weight.setText("仅本次授权最近一次体重");
            button(seen.plan(day) == null ? "生成今日计划" : "调整今日计划", true, () -> {
                try {
                    int limit = minutes.length() == 0 ? 0 : Integer.parseInt(minutes.getText().toString());
                    String goal = prompt.getText().toString().trim();
                    if (goal.isEmpty()) { toast("请填写本次训练目标"); return; }
                    authorize(CoachTask.create(seen, vm.vault.version(), goal, false, react.isChecked(),
                            weight.isChecked(), limit, excluded));
                } catch (RuntimeException failure) { toast("请检查指令、时长和授权"); }
            });
        } else text("今天已经开练，训练中请使用「调整本场」。");
    }

    private void chooseExclusions() {
        List<Exercise> choices = Training.search(seen, "", "", "");
        choices.removeIf(x -> seen.exercises.stream().anyMatch(e -> e.id.equals(x.id)));
        String[] names = new String[choices.size()];
        boolean[] selected = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = choices.get(i).name;
            selected[i] = excluded.contains(choices.get(i).id);
        }
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("本次排除")
                .setMultiChoiceItems(names, selected, (d, i, checked) -> selected[i] = checked)
                .setPositiveButton("确定", (d, i) -> {
                    excluded.clear();
                    for (int j = 0; j < names.length; j++) if (selected[j]) excluded.add(choices.get(j).id);
                    toast("本次已排除 " + excluded.size() + " 个动作");
                }).setNegativeButton("取消", null));
    }

    private void authorize(CoachTask task) {
        try {
            Coach.Input in = task.input(seen);
            State snapshot = seen;
            String details = task.threadId!=null ? "只读问答 · 最多 1 次请求。不会读取训练、饮食或身体记录。"
                    + task.dialoguePreview()
                    +"\n答复完成后，问答将保存在本机会话中。"
                    : task.review ? in.context : "今日计划、器械、" + in.exercises.size()
                    + " 个可用动作和生效时长偏好。" + (task.react ? "允许查近 90 天内的相关训练，每动作最多四场。" : "")
                    + "\n" + in.context;
            var owner=active;
            long foreground=com.shilei.gym.CoachForeground.ticket();
            confirm("发送到 DeepSeek？", task.goal + "\n\n" + details
                    + "\n\n服务商可能收费。请勿在指令中填写隐私信息。", "确认发送", () -> {
                if (binding == null || snapshot != seen || active!=owner) return;
                if(!com.shilei.gym.CoachForeground.current(foreground)){toast("发送授权已失效，请重新核对");return;}
                try { vm.start(snapshot, task); sentReferences(); } catch (RuntimeException e) { toast("已过期，请重新发起"); }
            });
        } catch (RuntimeException e) { toast(e.getMessage()); }
    }

    private void clearTopic() {
        discussion=null;
        candidatePlan=null;
        clarification=clarificationLimit=null;
        if(contextBar!=null)contextBar.setVisibility(View.GONE);
    }
    private void topic(String label) {
        if(detachedTopic)return;
        subject.setText(getString(R.string.coach_discussing,label));
        contextBar.setVisibility(View.VISIBLE);
    }
    private boolean localReply(String value) {
        if(detachedTopic || active==null)return false;
        String response=null;
        if(clarification!=null && intent(value,true)==null) {
            String updated=clarification.getText().toString().stripTrailing()+"\n"+value;
            if(updated.length()>1000) {toast("补充后目标超过 1000 字符，请缩短内容");return true;}
            var duration=java.util.regex.Pattern.compile("(?:今天|本次|这次)?(?:只有|只练|最多)?([0-9]{1,3})分钟").matcher(value.replace(" ",""));
            if(duration.matches()) {
                int n=Integer.parseInt(duration.group(1));
                if(n<1 || n>300){toast("时长应为 1 至 300 分钟");return true;}
                clarificationLimit.setText(duration.group(1));
            }
            clarification.setText(updated);
            input.setText("");
            clarification.requestRectangleOnScreen(new android.graphics.Rect(0,0,clarification.getWidth(),clarification.getHeight()),true);
            toast("已补充到训练目标，请核对后生成");
            return true;
        }
        if(discussion!=null)response=discussion.answer(seen,chat.grant(),value);
        else if("suggestions".equals(active.mode()) && Discussion.follow(value)) {
            var p=chat.preview(seen,active.day());
            if(p==null || p.changes().isEmpty())return false;
            StringJoiner lines=new StringJoiner("\n",p.day()+" · 根据最近可比训练\n","");
            for(var item:p.changes())lines.add(item.title()+" · "+Units.changeDetail(item.detail()));
            response=lines.toString();
        } else if(candidatePlan!=null) {
            CoachTask task=candidatePlan;
            Plan plan=task.result.plan;
            try {
                task.check(seen,chat.grant());
                var edit=DraftInstruction.parse(plan,value.replaceAll("\\s+","").replace("个动作","项"));
                if(edit!=null) {
                    if(edit.entryId()==null) {toast("请指定动作，例如第1项休息改成60秒");return true;}
                    Entry e=State.require(plan.entries,edit.entryId());
                    if(e.sets.stream().noneMatch(PlanFill::ordinary)) {toast("此项没有可调整的普通工作组");return true;}
                    editTargets(task,e,edit);
                    input.setText("");
                    return true;
                }
                if(Discussion.follow(value)) {
                    StringJoiner lines=new StringJoiner("\n",task.day+" · "+task.goal+" · 预计 "+(task.result.seconds+59)/60+" 分钟\n","");
                    int i=0;
                    for(Entry e:plan.entries)lines.add("第"+(++i)+"项 "+e.name+" · "+DraftPlanControls.summary(e));
                    response=lines+"\n顺序以当前草案为准。可直接说「第1项改成4组」查看差异。";
                }
            } catch(IllegalStateException | IllegalArgumentException bad) {toast(bad.getMessage());return true;}
        }
        if(response==null)return false;
        input.setText("");
        var feed=new ChatCards(binding.content);
        feed.message(value,true);
        feed.message(response,false);
        latest();
        return true;
    }

    private void preview(CoachTask task) {
        candidatePlan=task;
        topic(task.day+" · 第 "+task.preview+" 版");
        Coach.Result result = task.result;
        Plan old = seen.plan(task.day);
        text("预计 " + (result.seconds + 59) / 60 + " 分钟 · " + (old == null ? "新计划" : "替换版本 " + old.revision)
                + "\n依据当天器械、候选与生效限制" + (task.weight ? "，已授权最近体重" : ""));
        if (old != null) {
            for (Entry e : old.entries)
                if (result.plan.entries.stream().noneMatch(n -> n.id.equals(e.id))) text("移除 · " + e.name);
        }
        for (Entry e : result.plan.entries) {
            Entry before = old == null ? null : old.entries.stream().filter(x -> x.id.equals(e.id)).findFirst().orElse(null);
            heading((before == null ? "新增 · " : before.exerciseId.equals(e.exerciseId) ? "" : before.name + " → ") + e.name);
            if (before != null && !describe(before).equals(describe(e))) text("原目标　" + describe(before));
            text(describe(e));
            if (e.sets.stream().anyMatch(PlanFill::ordinary))
                button("编辑工作组 · " + e.name, false, () -> editTargets(task, e));
        }
        button(old==null?"确认导入今日计划":"核对并导入今日计划", true, () -> {
            State current = seen;
            Runnable apply = () -> {
                if (current != seen || vm.screen.getValue().task() != task) { toast("预览已变化，请重新核对");return; }
                gym.confirm(current, CoachTask.RECEIPT, task.id, s -> task.apply(s, vm.vault.version()),
                        s -> entry(ChatViewModel.route("daily",task.id)));
            };
            if (old==null) apply.run();
            else confirm("替换 " + task.day + " 的原计划？","仅导入上述整份计划，偏好、模板与轮换不会更改。","确认导入",apply);
        });
        button("拒绝这份计划", false, () -> gym.write(seen, s -> {
            task.check(s, vm.vault.version());
            task.feedback(s, false);
        },s -> entry(ChatViewModel.route("daily",task.id))));
    }

    private static String describe(Entry e) {
        StringJoiner lines = new StringJoiner("\n");
        for (SetRow row : e.sets) {
            String load = e.load == Load.BODY ? "自重" : row.grams == null ? "重量待填" :
                    Units.training().label(row.grams);
            lines.add((row.warmup ? "热身 " : "工作 ") + load + " × " + row.count
                    + (e.timed ? " 秒" : " 次") + " · 休 " + row.restSeconds + " 秒");
        }
        return lines.toString();
    }

    private void editTargets(CoachTask task, Entry e) { editTargets(task,e,null); }
    private void editTargets(CoachTask task, Entry e,DraftInstruction edit) {
        State source=seen;
        var dialog=sheet("编辑草案 · "+e.name);
        var controls=new DraftPlanControls(dialog.body());
        SetRow first=e.sets.stream().filter(PlanFill::ordinary).findFirst().orElseThrow();
        int groups=PlanFill.groupCount(e);
        EditText size=controls.count("工作组数",edit!=null && edit.sets()!=null?edit.sets():groups,100);
        controls.weight(e.load,first.grams,task.fill(source,e.id)::step);
        EditText count=controls.count(e.timed?"每组秒数":"每组次数",edit!=null && edit.count()!=null?edit.count():first.count,e.timed?86400:10000);
        controls.rest(edit!=null && edit.rest()!=null?edit.rest():first.restSeconds);
        TextView note=new TextView(requireContext());
        note.setTextColor(requireContext().getColor(R.color.ink));
        note.setPadding(dp(12),dp(12),dp(12),dp(12));
        note.setBackground(rounded(R.color.fog));
        dialog.body().addView(note,-1,-2);
        MaterialButton save=flat("更新草案",()->{});
        save.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.v22_primary)));
        save.setTextColor(android.graphics.Color.WHITE);
        dialog.pin(save);
        controls.preview(()->{
            save.setEnabled(false);
            save.setAlpha(.5f);
            try {
                int n=controls.number(size,100), reps=controls.number(count,e.timed?86400:10000);
                Integer grams=controls.grams();
                int rest=controls.seconds();
                boolean dirty=n!=groups || !Objects.equals(grams,first.grams) || reps!=first.count || rest!=first.restSeconds;
                String summary="工作组预览 · "+DraftPlanControls.summary(e);
                if(!dirty) {
                    note.setText(getString(R.string.coach_daily_original,summary));
                    return;
                }
                CoachTask next=task.withTargets(source,e.id,n,grams,reps,rest);
                Entry edited=State.require(next.result.plan.entries,e.id);
                note.setText(getString(R.string.coach_daily_delta,summary,DraftPlanControls.summary(edited),(next.result.seconds+59)/60));
                save.setEnabled(true);
                save.setAlpha(1f);
                Runnable commit=()->{
                    if(binding==null || menu!=dialog || source!=seen || vm.screen.getValue().task()!=task) {
                        toast("预览已变化，请重新核对");return;
                    }
                    dialog.dismiss();
                    vm.revise(next);
                };
                save.setOnClickListener(v->{
                    if(n<groups)confirm("减少工作组？","将从草案末尾移除 "+(groups-n)+" 组。","更新草案",commit);
                    else commit.run();
                });
            } catch(IllegalArgumentException | IllegalStateException invalid) { note.setText(invalid.getMessage()); }
        });
        dialog.show();
    }

    private void candidate(CoachTask task, Preference p) {
        heading("独立确认 · 长期偏好");
        text("建议从 " + p.fromDay + " 起长期生效\n" + CloudFragment.describe(p));
        for (Preference old : seen.preferences) if (old.enabled) text("现有　" + CloudFragment.describe(old));
        button("保存该偏好", false, () -> confirm("单独保存偏好？",
                "相同范围和有效期的旧值会被替换。未采用的计划需要重新生成。", "保存", () -> handle(task, p, true)));
        button("忽略偏好", false, () -> handle(task, p, false));
    }
    private void handle(CoachTask task, Preference p, boolean accept) {
        if (task != null && !accept) {
            task.result.candidates.removeIf(c -> c.id.equals(p.id));
            if (task.result.plan != null) { vm.revise(task); return; }
        }
        gym.write(seen, s -> {
            if (task != null) task.check(s, vm.vault.version());
            else {
                Local l = s.local("preferenceCandidate", p.id);
                if (l == null || l.revision != vm.vault.version() || l.expiresAt <= System.currentTimeMillis())
                    throw new IllegalStateException("偏好候选已失效");
                s.local.remove(l);
            }
            if (accept) CloudFragment.remember(s, p);
        });
    }
    void rememberAssist(String day){chat.remember("assist",null,day,null);}
    void openAssist(String day) {
        carry("assist",day,null);
    }
    void refreshAssist() {
        if(binding==null || active==null || seen==null || !chat.ownsInput(active))return;
        updateSend(busy());
        if ("assist".equals(active.mode()) || "home".equals(active.mode()) && !busy())render(vm.screen.getValue());
    }
    State snapshot(){ return seen; }
    ChatViewModel.Page page(){return active;}
    WeekFragment weekPage(){return weekly();}
    void composeText(String value){ input.setText(value);input.setSelection(input.length()); }
    String typed(){return input.getText().toString();}
    void toWeek(com.shilei.gym.agent.AssistDecision decision,LocalDate monday){
        assist.clear();
        chat.seedWeek(decision,monday);
    }
    CoachMenu options(String name){ return sheet(name); }
    void display(MaterialAlertDialogBuilder dialog){showDialog(dialog);}
    void showScope(MaterialAlertDialogBuilder dialog){
        if(menu!=null)menu.dismiss();
        var current=dialog.create();
        menu=current;
        current.setOnDismissListener(d->{if(menu==current)menu=null;});
        current.show();
    }
    void inform(String text){toast(text);}
    void scrollResult(){ latest(); }
    @Override public void onDestroyView() {
        if(scroll!=null && active!=null && !"week".equals(active.mode()))
            chat.readingY=scroll.canScrollVertically(1)?scroll.getScrollY():-1;
        jumpToLatest=null;
        readingEarlier=false;
        pendingReference=null;
        assistance=null;
        if (menu!=null)menu.dismiss();
        menu=null;
        excluded.clear();
        clearTopic();
        contextBar=null;
        subject=null;
        preparing=false;
        input=null; send=null; attachments=null; week=null; scroll=null; active=null; seen=null;
        weeklyBusy=false;
        live = events = null;
        super.onDestroyView();
    }
}
