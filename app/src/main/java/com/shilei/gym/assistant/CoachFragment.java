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
import com.google.android.material.button.MaterialButton;
import androidx.fragment.app.FragmentContainerView;
import android.graphics.drawable.GradientDrawable;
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
    private MaterialButton send;
    private EditText input;
    private FragmentContainerView week;
    private View scroll;
    private State seen;
    private final List<String> excluded = new ArrayList<>();
    private boolean weeklyBusy;

    public CoachFragment() { super(R.string.coach); }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup parent, Bundle saved) {
        LinearLayout root = (LinearLayout) super.onCreateView(inflater,parent,saved);
        vm = new ViewModelProvider(requireActivity()).get(CoachViewModel.class);
        chat = new ViewModelProvider(this).get(ChatViewModel.class);
        binding.bar.setNavigationIcon(null);
        binding.bar.setTitle(null);
        LinearLayout header = new LinearLayout(requireContext());
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16),dp(8),dp(16),dp(6));
        binding.content.setPadding(dp(16),dp(6),dp(16),dp(24));
        header.addView(flat("历史", () -> go("history")));
        TextView title = new TextView(requireContext());
        title.setText(R.string.coach);
        title.setTextSize(20);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setTextColor(requireContext().getColor(R.color.ink));
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(flat("新建", () -> go("home")));
        binding.bar.setVisibility(View.GONE);
        root.addView(header,0,new LinearLayout.LayoutParams(-1,-2));
        scroll = (View)binding.content.getParent();
        week = new FragmentContainerView(requireContext());
        week.setId(R.id.coach22_week);
        week.setVisibility(View.GONE);
        root.addView(week,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout composer = new LinearLayout(requireContext());
        composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(dp(8),dp(4),dp(8),dp(4));
        composer.setBackgroundColor(requireContext().getColor(R.color.card_surface));
        MaterialButton actions = flat("＋",this::shortcuts);
        actions.setContentDescription("快捷提问");
        composer.addView(actions);
        input = new EditText(requireContext());
        input.setHint("试试「安排下周」");
        input.setContentDescription("教练消息");
        input.setId(R.id.coach22_input);
        input.setSaveEnabled(false);
        input.setText(chat.unsent);
        input.setSingleLine(true);
        input.setTextColor(requireContext().getColor(R.color.ink));
        input.setHintTextColor(requireContext().getColor(R.color.muted));
        input.setPadding(dp(12),dp(8),dp(12),dp(8));
        input.setBackground(rounded(R.color.fog));
        input.setMinHeight(dp(48));
        input.setTextSize(16);
        input.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(160)});
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v,id,event) -> { if(id != EditorInfo.IME_ACTION_SEND)return false; talk(); return true; });
        composer.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        send = flat("发送",this::talk);
        send.setId(R.id.coach22_send);
        send.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.lime)));
        send.setTextColor(requireContext().getColor(R.color.ink));
        LinearLayout.LayoutParams submitParams=new LinearLayout.LayoutParams(-2,-2);
        submitParams.leftMargin=dp(6);
        composer.addView(send,submitParams);
        root.addView(composer,new LinearLayout.LayoutParams(-1,-2));
        return root;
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
            if (seen != null && !seen.dataset.equals(s.dataset)) {
                input.setText("");
                active = null;
            }
            seen = s;
            chat.attach(s);
            vm.attach(s);
        });
        Hub.receive(this, this::entry);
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
        send.setText(busy?"停止":"发送");
        if (current != null) chat.remember("week",current.id(),current.header().monday,null);
    }
    void history() { go("history"); }

    private void show(ChatViewModel.Page page) {
        if (binding == null || seen==null || getChildFragmentManager().isStateSaved()) return;
        boolean embedded=page!=null && "week".equals(page.mode());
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
            if (old == null || !old.boundTo(page.id())) {
                WeekFragment fragment = new WeekFragment();
                Bundle args = new Bundle();
                args.putString("sessionId",page.id());
                fragment.setArguments(args);
                getChildFragmentManager().beginTransaction().replace(R.id.coach22_week,fragment).commit();
            } else weekChanged(old.current(),old.busy());
            return;
        }
        if (old!=null) getChildFragmentManager().beginTransaction().remove(old).commit();
        if ("daily".equals(page.mode()) && !page.card().header().archived && !busy()) vm.select(seen,page.id());
        render(vm.screen.getValue());
        if (page.mode().equals("duration") && chat.consumePanel(page))
            LocalPanels.duration(this,page.day()==null?today():page.day());
        if (page.mode().equals("suggestions") && chat.consumePanel(page))
            LocalPanels.suggestions(this,page.day());
    }
    private static String today() { return LocalDate.now().toString(); }
    private void shortcuts() {
        String[] labels={"安排一周","调整今天的时长","复盘上次训练","看最近四周","今日计划","本地进阶建议","手动编辑计划","云端设置"};
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("快捷提问")
                .setItems(labels,(d,i) -> {
                    if (i==6) Hub.plan(this,today());
                    else if (i==7) NavHostFragment.findNavController(this).navigate(R.id.cloud);
                    else go(new String[]{"week","duration","review","four","today","suggestions"}[i]);
                }));
    }
    private void talk() {
        if (seen==null) return;
        if (weeklyBusy && weekly()!=null) { weekly().stop(); return; }
        if (busy()) { vm.cancel(); return; }
        String value=input.getText().toString().trim();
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
        if (text.matches(".*(四周|4周|28天).*")) return "four";
        if (text.matches(".*(复盘|上次训练).*")) return "review";
        if (text.matches(".*(排课|一周|周计划|安排下周|安排本周|下周训练).*")) return "week";
        if (text.matches(".*(调整今天|今天.*分钟|[0-9]+分钟).*")) return "duration";
        if (text.matches(".*(今日计划|今天怎么练).*")) return "today";
        if (text.matches(".*(进阶|下次目标|调整建议).*")) return "suggestions";
        return null;
    }
    private GradientDrawable rounded(int color) {
        GradientDrawable background=new GradientDrawable();
        background.setCornerRadius(dp(16));
        background.setColor(requireContext().getColor(color));
        return background;
    }
    private void action(String title,int icon,boolean pink,String mode) {
        MaterialButton item=add(flat(title,()->go(mode)));
        item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        item.setTextColor(requireContext().getColor(R.color.ink));
        item.setTextSize(16);
        item.setMinHeight(dp(60));
        item.setIconPadding(dp(12));
        item.setIconSize(dp(24));
        item.setIconResource(icon);
        item.setIconTint(android.content.res.ColorStateList.valueOf(requireContext().getColor(pink?R.color.pink_text:R.color.pine)));
        item.setPadding(dp(16),dp(8),dp(16),dp(8));
    }
    private void welcome() {
        ImageView logo=add(new ImageView(requireContext()));
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        logo.setImageResource(R.drawable.coach22_mark);
        logo.setAdjustViewBounds(true);
        logo.setMaxHeight(dp(72));
        TextView title=heading("今天想怎么练？");
        title.setGravity(Gravity.CENTER);
        title.setTextSize(24);
        title.setTextColor(requireContext().getColor(R.color.ink));
        TextView subtitle=text(vm.vault.enabled()?"从一个目标开始，或聊聊上次训练。":"可离线答题、排课和查看训练数据");
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setTextColor(requireContext().getColor(R.color.muted));
        action("安排一周",R.drawable.tab_week,false,"week");
        action("调整今天的训练",R.drawable.coach22_time,true,"duration");
        action("复盘上次训练",R.drawable.tab_coach,false,"review");
        action("分析最近四周",R.drawable.tab_history,true,"four");
        LinearLayout extra=add(new LinearLayout(requireContext()));
        extra.setGravity(Gravity.CENTER);
        if(getResources().getConfiguration().fontScale>1.3f)extra.setOrientation(LinearLayout.VERTICAL);
        extra.addView(flat("今日计划",()->go("today")));
        extra.addView(flat("本地建议",()->go("suggestions")));
        if(!vm.vault.enabled())extra.addView(flat("云端设置",()->NavHostFragment.findNavController(this).navigate(R.id.cloud)));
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
        heading(four?"近四周复盘":records.get(0).day+" · "+records.get(0).snapshot.title);
        text("本机统计 · "+records.size()+" 场训练 · 尚未发送");
        button("查看训练依据与图表",true,()->LocalPanels.evidence(this,selected));
        if (!vm.vault.enabled()) { offline();return; }
        button("核对并请求云端复盘",false,()->{
            CoachTask task=CoachTask.create(seen,vm.vault.version(),four?
                    "只读总结近四周频次、内置动作工作组和未达目标的可比记录。指出证据不足，不安排训练。":
                    "概括这次训练的实绩和下一次可关注的事项。",true,false,false,0,Collections.emptyList());
            task.workoutId=selected;
            task.fourWeeks=four;
            authorize(task);
        });
    }
    private void card(DailyThreads.Card card) {
        var h=card.header();
        heading(h.title+" · "+h.day);
        bubble(text(("已导入".equals(h.status)?"✓ ":"") + h.status + (h.archived?" · 归档只读":"")),true);
        if (!card.body().isEmpty() && h.consent==chat.grant()) bubble(text(card.body()),false);
        if ("已导入".equals(h.status)) {
            Local receipt=seen.local(CoachTask.RECEIPT,card.id());
            if (receipt!=null && receipt.revision>1000000000000L)
                text("导入时间 · "+Instant.ofEpochMilli(receipt.revision).atZone(ZoneId.systemDefault()).toLocalDateTime().withNano(0));
            button("查看计划",true,()->Hub.plan(this,h.day));
        } else if ("已完成".equals(h.status) && ("four".equals(h.taskKind)||h.workoutId!=null)) {
            button("查看同期本地统计",false,()->LocalPanels.evidence(this,h.workoutId));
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
        send.setText(busy()?"停止":"发送");
        if (screen!=null && screen.busy() && live!=null) {
            live.setText(screen.message());
            events.setText(screen.events());
            return;
        }
        live=events=null;
        binding.content.removeAllViews();
        if (!active.message().isEmpty()) text(active.message());
        if (screen!=null && screen.busy()) {
            heading("正在请求教练");
            live=text(screen.message());
            bubble(live,false);
            events=text(screen.events());
            MaterialButton latest=add(flat("回到最新",()->scroll.scrollTo(0,binding.content.getHeight())));
            latest.setVisibility(View.GONE);
            live.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                if(scroll!=null)latest.setVisibility(scroll.canScrollVertically(1)?View.VISIBLE:View.GONE);
            });
            return;
        }
        if (screen!=null && !screen.message().isEmpty()) text(screen.message());
        CoachTask task = screen==null?null:screen.task();
        if ("daily".equals(active.mode()) && (task==null || active.card().header().archived || !task.id.equals(active.id()))) {
            card(active.card());
            return;
        }
        if ("history".equals(active.mode()) || "choose".equals(active.mode())) { list(); return; }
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
            if (result.text != null) bubble(text(result.text),false);
            if (task.review) button("同期本地统计",false,() -> LocalPanels.evidence(this,task.workoutId));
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
        if (input!=null) chat.unsent = input.getText().toString();
        excluded.clear();
        input=null; send=null; week=null; scroll=null; active=null; seen=null;
        live = events = null;
        super.onDestroyView();
    }
}
