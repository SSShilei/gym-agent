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
import com.shilei.gym.Hub;
import com.shilei.gym.ui.LocalPanels;
import com.shilei.gym.ui.ReviewCard;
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
import static com.shilei.gym.data.Models.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

public final class CoachFragment extends ToolsFragment {
    private CoachViewModel vm;
    private ChatViewModel chat;
    private ChatViewModel.Page active;
    private TextView live, events;
    private ImageButton send;
    private HorizontalScrollView shortcuts;
    private EditText input;
    private FragmentContainerView week;
    private View scroll;
    private State seen;
    private final List<String> excluded = new ArrayList<>();
    private boolean weeklyBusy;
    private CoachMenu menu;
    private String requestedMonday;

    public CoachFragment() { super(R.string.coach); }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup parent, Bundle saved) {
        LinearLayout root = (LinearLayout) super.onCreateView(inflater,parent,saved);
        vm = new ViewModelProvider(requireActivity()).get(CoachViewModel.class);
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
        status.setTextSize(11);
        status.setGravity(Gravity.CENTER);
        status.setTextColor(requireContext().getColor(R.color.muted));
        status.setText(vm.vault.enabled()?"确认后才发送":"本地模式 · 未联网");
        center.addView(status);
        header.addView(center,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(icon(R.id.coach22_new,R.drawable.coach22_plus,"新建会话",()->go("home")));
        binding.bar.setVisibility(View.GONE);
        root.addView(header,0,new LinearLayout.LayoutParams(-1,-2));
        scroll = (View)binding.content.getParent();
        week = new FragmentContainerView(requireContext());
        week.setId(R.id.coach22_week);
        week.setVisibility(View.GONE);
        root.addView(week,new LinearLayout.LayoutParams(-1,0,1));
        shortcuts=new HorizontalScrollView(requireContext());
        shortcuts.setHorizontalScrollBarEnabled(false);
        shortcuts.setVisibility(View.VISIBLE);
        LinearLayout links=new LinearLayout(requireContext());
        links.setPadding(dp(12),0,dp(12),dp(4));
        shortcuts.addView(links);
        for (String[] link:new String[][]{{"调整建议","suggestions"},{"四周复盘","four"},{"复盘上次","review"},{"AI 排课","week"}}) {
            MaterialButton chip=flat(link[0],()->go(link[1]));
            chip.setTextSize(13);
            chip.setPadding(dp(10),0,dp(10),0);
            chip.setStrokeWidth(dp(1));
            chip.setStrokeColor(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.edge)));
            if("suggestions".equals(link[1])) {
                chip.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.blue_panel)));
                chip.setIconPadding(dp(4));
                chip.setIconResource(R.drawable.v22_sparkle);
                chip.setIconSize(dp(16));
            }
            chip.setCornerRadius(dp(20));
            var p=new LinearLayout.LayoutParams(-2,-2);
            p.setMarginEnd(dp(6));
            links.addView(chip,p);
        }
        root.addView(shortcuts,-1,-2);
        LinearLayout composer = new LinearLayout(requireContext());
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(dp(2),dp(2),dp(2),dp(2));
        var pill=rounded(R.color.card_surface);
        pill.setCornerRadius(dp(30));
        pill.setStroke(dp(1),requireContext().getColor(R.color.edge));
        composer.setBackground(pill);
        composer.addView(icon(R.id.coach22_more,R.drawable.coach22_plus,"快捷提问和设置",this::shortcuts));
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
        input.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(160)});
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v,id,event) -> { if(id != EditorInfo.IME_ACTION_SEND)return false; talk(); return true; });
        composer.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        send = icon(R.id.coach22_send,R.drawable.coach22_send,"发送",this::talk);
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
        send.setContentDescription(busy?"停止":"发送");
        send.setImageResource(busy?R.drawable.coach22_stop:R.drawable.coach22_send);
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
            // attach clears the old draft if a backup was restored while the coach tab was detached.
            chat.attach(s);
            if (bindDraft) input.setText(chat.unsent);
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
    }
    @Override public void onResume() {
        super.onResume();
        if (seen!=null) {
            chat.attach(seen);
            vm.attach(seen);
        }
    }
    private void entry(Bundle args) {
        if (busy()) { toast("先停止当前任务再切换会话"); return; }
        requestedMonday="week".equals(args.getString("taskKind")) && args.getString("sessionId")==null
                ? args.getString("dayOrMonday",LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY)).toString()) : null;
        vm.select(seen,null);
        chat.request(args);
    }
    private void go(String mode) { entry(ChatViewModel.route(mode,null)); }
    private boolean busy() {
        return weeklyBusy || (vm.screen.getValue()!=null && vm.screen.getValue().busy());
    }
    private WeekFragment weekly() {
        return (WeekFragment)getChildFragmentManager().findFragmentById(R.id.coach22_week);
    }
    void weekChanged(WeekSessions.View current, boolean busy) {
        if (active == null || !"week".equals(active.mode()) || binding==null) return;
        weeklyBusy=busy;
        updateSend(busy);
        if (current != null) {
            chat.revisitWeek(current.id(),current.header().monday);
            input.setHint(current.draft()!=null && !current.draft().applied ? "试试「周五只有 30 分钟」":"给教练发消息…");
        }
    }
    void history() { go("history"); }

    private void show(ChatViewModel.Page page) {
        if (binding == null || seen==null || getChildFragmentManager().isStateSaved()) return;
        boolean embedded=page!=null && "week".equals(page.mode());
        input.setHint("给教练发消息…");
        week.setVisibility(embedded?View.VISIBLE:View.GONE);
        scroll.setVisibility(embedded?View.GONE:View.VISIBLE);
        active = page;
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
        if ("daily".equals(page.mode()) && !page.card().header().archived && !busy()) vm.select(seen,page.id());
        render(vm.screen.getValue());
        if (page.mode().equals("duration") && chat.consumePanel(page))
            LocalPanels.duration(this,page.day()==null?today():page.day());

    }
    private static String today() { return LocalDate.now().toString(); }
    private CoachMenu sheet(String title) {
        if(menu!=null)menu.dismiss();
        CoachMenu current=new CoachMenu(requireContext(),title);
        menu=current;
        current.setOnDismissListener(ignored->{if(menu==current)menu=null;});
        return current;
    }
    private void openHistory() {
        if(busy()){toast("先停止当前任务再切换会话");return;}
        var owner=active;
        chat.history().observe(getViewLifecycleOwner(),page->{
            if(owner!=active || busy() || seen==null || !isResumed() || !page.dataset().equals(seen.dataset))return;
            var dialog=sheet("历史会话");
            dialog.option("＋ 新建会话",()->go("home"));
            if(!page.message().isEmpty())dialog.option(page.message(),null);
            else if(page.rows().isEmpty())dialog.option("还没有会话",null);
            for(var row:page.rows())dialog.option(row.title()+"\n"+row.detail(),
                    ()->entry(ChatViewModel.route(row.daily()?"daily":"week",row.id())));
            if(!page.rows().isEmpty())dialog.option("清空本机会话",()->confirm("清空 "+page.rows().size()+" 个会话？",
                    "已确认的计划、训练和长期偏好保留。","清空",()->{
                        if(active==owner && !busy()){vm.select(seen,null);chat.deleteAll(page);}
                    }));
            dialog.show();
        });
    }
    private void shortcuts() {
        var dialog=sheet("快捷提问");
        for(var link:new String[][]{{"安排一周","week"},{"导入训练计划","import"},{"调整今天的时长","duration"},
                {"复盘上次训练","review"},{"看最近四周","four"},{"今日计划","today"},{"本地进阶建议","suggestions"}})
            dialog.option(link[0],()->go(link[1]));
        dialog.option("手动编辑计划",()->Hub.plan(this,today()));
        dialog.option("云端设置",()->NavHostFragment.findNavController(this).navigate(R.id.cloud));
        dialog.show();
    }
    private void talk() {
        if (seen==null) return;
        if (weeklyBusy && weekly()!=null) { weekly().stop(); return; }
        if (busy()) { vm.cancel(); return; }
        String value=input.getText().toString().trim();
        if (value.isBlank()) { shortcuts(); return; }
        if (active!=null && "week".equals(active.mode()) && weekly()!=null && weekly().adjust(value)) {
            input.setText(""); return;
        }
        String kind=intent(value);
        if (kind == null) { shortcuts(); return; }
        Bundle args=ChatViewModel.route(kind,null);
        if (kind.equals("week") && value.contains("本周")) args.putString("dayOrMonday",today());
        input.setText("");
        ((android.view.inputmethod.InputMethodManager)requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(input.getWindowToken(),0);
        entry(args);
    }
    static String intent(String text) {
        if (text.matches(".*(导入计划|导入训练计划|一键导入).*")) return "import";
        if (text.matches(".*(四周|4周|28天|图表|趋势).*")) return "four";
        if (text.matches(".*(复盘|上次训练).*")) return "review";
        if (text.matches(".*(排课|一周|周计划|安排下周|安排本周|下周训练).*")) return "week";
        if (text.matches(".*(调整今天|今天.*分钟|[0-9]+分钟).*")) return "duration";
        if (text.matches(".*(今日计划|今天怎么练).*")) return "today";
        if (text.matches(".*(进阶|下次目标|建议|优化|怎么改|改进).*")) return "suggestions";
        return null;
    }
    private GradientDrawable rounded(int color) {
        GradientDrawable background=new GradientDrawable();
        background.setCornerRadius(dp(16));
        background.setColor(requireContext().getColor(color));
        return background;
    }
    private void action(String title,int icon,int tint,int tile,String mode) {
        TextView item=add(new TextView(requireContext()));
        item.setText(title);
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
        item.setOnClickListener(v->go(mode));
    }
    private void welcome() {
        boolean compact=getResources().getConfiguration().screenHeightDp<850;
        binding.content.addView(new Space(requireContext()),-1,dp(5));
        ImageView logo=new ImageView(requireContext());
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        logo.setImageResource(R.drawable.v22_robot);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        binding.content.addView(logo,-1,dp(compact?60:66));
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
        action("导入训练计划",R.drawable.tab_week,R.color.coach22_green,R.color.coach22_mint,"import");
        action("查看调整建议",R.drawable.v22_sparkle,R.color.coach22_rose,R.color.coach22_blush,"suggestions");
        action("AI 排课",R.drawable.v22_sparkle,R.color.coach22_primary,R.color.coach22_sky,"week");
        if(seen.plan(today())!=null && !Planning.locked(seen,today()))
            action("调整今天的训练",R.drawable.v22_dumbbell,R.color.coach22_rose,R.color.coach22_blush,"duration");
        action("复盘上次训练",R.drawable.coach22_history,R.color.coach22_violet,R.color.coach22_lilac,"review");
        action("看看最近四周",R.drawable.coach22_chart,R.color.coach22_green,R.color.coach22_mint,"four");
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
    private void list() {
        heading("历史会话 · "+active.rows().size());
        if (active.rows().isEmpty()) text("还没有会话。点新建后选择任务即可开始。");
        for (var item:active.rows())
            button(item.title()+"\n"+item.detail(),false,
                    () -> entry(ChatViewModel.route(item.daily()?"daily":"week",item.id())));
        if ("choose".equals(active.mode())) {
            button("另建本周会话",false,()->{
                Bundle args=ChatViewModel.route("newWeek",null);
                args.putString("dayOrMonday",active.day());
                entry(args);
            });
        } else if (!active.rows().isEmpty()) {
            var rows=active;
            button("清空本机会话",false,()->confirm("清空 "+rows.rows().size()+" 个会话？",
                    "已确认的计划、训练和长期偏好保留。","清空",()->{
                        if (active==rows && !busy()) { vm.select(seen,null); chat.deleteAll(rows); }
                    }));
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
        feed.message("哪些地方可以调整？",true);
        var p=chat.preview(seen,active.day());
        if(p==null || p.changes().isEmpty()) {
            feed.message(p==null?"请选择尚未开练的计划，或先安排训练。":"这一天暂无可自动调整的目标。可查看依据或选择其他日期。",false);
            button("选择训练日与查看决定",false,()->LocalPanels.suggestions(this,null));
            button("去计划页",true,()->Hub.plan(this,active.day()==null?today():active.day()));
            return;
        }
        String title=seen.plan(p.day()).title;
        if(title==null || title.isBlank())title="训练计划";
        int count=p.changes().size();
        feed.message("整理了 "+count+" 条本地建议。先看看前后差异，选择后再应用。",false);
        var card=feed.card(R.drawable.v22_sparkle,"计划建议 · 本地","待选择",false,true);
        feed.title(card,title+" · "+count+" 条建议",p.day()+" · 依据最近可比训练");
        for(var change:p.changes())feed.delta(card,change.title(),change.detail());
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
            if(split>0)feed.delta(card,line.substring(0,split),line.substring(split+1));
            else feed.detail(card,line);
        }
        feed.actions(card,"查看决定",()->LocalPanels.receipt(this,id),"查看当前计划",false,
                ()->Hub.plan(this,receipt.day()));
        feed.message(receipt.declined()?"已保留原计划。":"已应用选中的调整，训练实绩保持不变。",false);
    }
    private void report(String selected,String title) {
        ChatCards feed=new ChatCards(binding.content);
        var card=feed.card(R.drawable.coach22_chart,title,"本地统计",true,false);
        card.addView(ReviewCard.report(this,seen,selected),-1,-2);
        feed.actions(card,"完整复盘",()->LocalPanels.evidence(this,selected),"查看调整建议",false,
                ()->go("suggestions"));
    }
    private void inspect(String workout,boolean four) {
        if (!four && workout==null) {
            var newest=Training.history(seen).stream().filter(CoachTask::effective).findFirst();
            if (newest.isPresent()) workout=newest.get().id;
        }
        final String selected=workout;
        var records=Training.history(seen).stream().filter(CoachTask::effective)
                .filter(w -> four ? w.day.compareTo(LocalDate.now().minusDays(27).toString())>=0 && w.day.compareTo(today())<=0
                        : w.id.equals(selected)).collect(java.util.stream.Collectors.toList());
        if (records.isEmpty()) { heading("没有可复盘的有效场次"); button("去计划页",true,()->Hub.plan(this,today()));return; }
        var record=records.get(0);
        String title=record.snapshot==null ? null : record.snapshot.title;
        ChatCards feed=new ChatCards(binding.content);
        feed.message(four?"看看最近四周":"复盘这次训练",true);
        feed.message("找到 "+records.size()+" 场有效训练。以下统计仅在本机计算。",false);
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
    private void card(DailyThreads.Card card) {
        var h=card.header();
        heading((h.title==null || h.title.isBlank()?"教练会话":h.title)+(h.day==null?"":" · "+h.day));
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
        if (!h.archived) button("修改名称",false,()->{
            EditText name=new EditText(requireContext());
            name.setText(h.title);
            showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("会话名称").setView(name)
                    .setPositiveButton("保存",(d,i)->chat.manage(card,"rename",name.getText().toString())).setNegativeButton("取消",null));
        });
        button(h.archived?"恢复会话":"归档为只读",false,()->chat.manage(card,"archive",null));
        button("删除此会话",false,()->confirm("删除此会话？","已确认的计划及偏好保留。","删除",()->{
            if (busy() || active.card()!=card) return;
            vm.select(seen,null);
            chat.manage(card,"delete",null);
        }));
    }
    private void render(CoachViewModel.Screen screen) {
        if (seen==null || binding==null || active==null || "week".equals(active.mode())) return;
        updateSend(busy());
        if (screen!=null && screen.busy() && live!=null) {
            live.setText(screen.message());
            events.setText(screen.events());
            return;
        }
        live=events=null;
        binding.content.removeAllViews();
        if (!active.message().isEmpty()) text(active.message());
        if (screen!=null && screen.busy()) {
            ChatCards feed=new ChatCards(binding.content);
            if(vm.userTurn()!=null)feed.message(vm.userTurn(),true);
            live=feed.message(screen.message(),false);
            events=text(screen.events());
            events.setTextSize(12);
            events.setTextColor(requireContext().getColor(R.color.muted));
            MaterialButton latest=add(flat("回到最新",()->scroll.scrollTo(0,binding.content.getHeight())));
            latest.setVisibility(View.GONE);
            live.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                if(scroll!=null)latest.setVisibility(scroll.canScrollVertically(1)?View.VISIBLE:View.GONE);
            });
            return;
        }
        if (screen!=null && !screen.message().isEmpty()) {
            new ChatCards(binding.content).message(screen.message(),false);
            if(screen.task()==null && ("home".equals(active.mode()) || "recent".equals(active.mode())))return;
        }
        CoachTask task = screen==null?null:screen.task();
        if ("daily".equals(active.mode()) && (task==null || active.card().header().archived || !task.id.equals(active.id()))) {
            card(active.card());
            return;
        }
        if ("history".equals(active.mode()) || "choose".equals(active.mode())) { list(); return; }
        if ("chooseImport".equals(active.mode())) {
            for(var row:active.rows())button(row.title()+"\n"+row.detail(),false,
                    ()->entry(ChatViewModel.route(row.daily()?"daily":"week",row.id())));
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
                    + " 次\n已知输入 " + result.promptTokens + " token（缓存命中 " + result.cacheHitTokens
                    + "）· 输出 " + result.completionTokens + " · 未知用量 " + result.unknownUsage + " 次");
        }
        if (!screen.events().isEmpty()) {
            button("查看操作记录", false, () -> showDialog(new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("操作记录").setMessage(screen.events()).setPositiveButton("关闭", null)));
        }
    }

    private void form(CoachTask previous) {
        String day = LocalDate.now().toString();
        boolean started = seen.local("started", day) != null || seen.sessions.stream().anyMatch(w -> day.equals(w.day));
        String reason = CoachTask.manualReason(seen, day);
        if (!started && reason != null) text(reason);
        else if (!started) {
            heading(previous == null ? "今天想怎么练？" : "补充后重新确认");
            EditText prompt = field("训练目标和要求", previous == null ? "" : previous.goal + "\n",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            EditText minutes = field("时长上限（分钟，可留空）", previous != null && previous.minutes > 0
                    ? String.valueOf(previous.minutes) : "", InputType.TYPE_CLASS_NUMBER);
            text("硬性限制请使用上限和排除列表设置。仅发送内置动作，不会发送自建名称、饮食和备注。");
            if (previous != null) { excluded.clear(); excluded.addAll(previous.excluded); }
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
            String details = task.review ? in.context : "今日计划、器械、" + in.exercises.size()
                    + " 个可用动作和生效时长偏好。" + (task.react ? "允许查近 90 天内的相关训练，每动作最多四场。" : "")
                    + "\n" + in.context;
            confirm("发送到 DeepSeek？", task.goal + "\n\n" + details
                    + "\n\n服务商可能收费。请勿在指令中填写隐私信息。", "确认发送", () -> {
                if (binding == null || snapshot != seen) return;
                try { vm.start(snapshot, task); } catch (RuntimeException e) { toast("已过期，请重新发起"); }
            });
        } catch (RuntimeException e) { toast(e.getMessage()); }
    }

    private void preview(CoachTask task) {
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
            if (e.load != Load.BODY) button("填写工作重量", false, () -> editWeight(task, e));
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
                    BigDecimal.valueOf(row.grams, 3).stripTrailingZeros().toPlainString() + " kg";
            lines.add((row.warmup ? "热身 " : "工作 ") + load + " × " + row.count
                    + (e.timed ? " 秒" : " 次") + " · 休 " + row.restSeconds + " 秒");
        }
        return lines.toString();
    }

    private void editWeight(CoachTask task, Entry e) {
        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setHint("千克");
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle(e.name + " · 全部工作组")
                .setView(input).setNegativeButton("取消", null).setPositiveButton("更新预览", (d, i) -> {
                    try {
                        int grams = new BigDecimal(input.getText().toString()).movePointRight(3).intValueExact();
                        CoachTask copy = CoachTask.JSON.fromJson(CoachTask.JSON.toJson(task), CoachTask.class);
                        for (SetRow row : State.require(copy.result.plan.entries, e.id).sets)
                            if (!row.warmup) row.grams = grams;
                        vm.revise(copy);
                    } catch (RuntimeException error) { toast("请输入有效千克数，最多三位小数"); }
                }));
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
    @Override public void onDestroyView() {
        if (menu!=null)menu.dismiss();
        menu=null;
        if (input!=null) chat.unsent = input.getText().toString();
        excluded.clear();
        input=null; send=null; shortcuts=null; week=null; scroll=null; active=null; seen=null;
        weeklyBusy=false;
        live = events = null;
        super.onDestroyView();
    }
}
