package com.shilei.gym.assistant;

import android.text.InputType;
import android.view.View;
import android.widget.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.button.MaterialButton;
import com.shilei.gym.*;
import com.shilei.gym.agent.AssistDecision;
import com.shilei.gym.coach.AssistProtocol;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.*;
import com.shilei.gym.security.Vault;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;

/** View-lifetime controls. All buttons act on the displayed object and bypass model routing. */
final class AssistPanel {
    private final CoachFragment host;
    private final AssistViewModel vm;
    private final GymViewModel gym;
    private final LinearLayout content;
    private final ChatCards cards;
    private final Vault vault;
    TextView status;

    AssistPanel(CoachFragment host, AssistViewModel vm, GymViewModel gym, LinearLayout content,Vault vault) {
        this.host=host;
        this.vm=vm;
        this.gym=gym;
        this.content=content;
        this.cards=new ChatCards(content);
        this.vault=vault;
    }

    private State state(){return host.snapshot();}
    private static Clock clock(){return Clock.systemDefaultZone();}
    private boolean working(){return host.page()!=null && "assist".equals(host.page().mode());}
    private MaterialAlertDialogBuilder dialog(String title){
        return new MaterialAlertDialogBuilder(host.requireContext()).setTitle(title);
    }
    private void safely(Runnable operation) {
        try {operation.run();}
        catch(IllegalArgumentException | IllegalStateException ex) {
            host.inform(ex.getMessage()==null?"条件已变化，请重新选择":ex.getMessage());
        }
    }
    private void action(LinearLayout box,String label,boolean primary,Runnable click) {
        MaterialButton button=new MaterialButton(host.requireContext(),null,primary?
                com.google.android.material.R.attr.materialButtonStyle:
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(label);
        button.setAllCaps(false);
        var owner=vm.session;
        int revision=owner.revision;
        button.setOnClickListener(v->safely(()->{
            if(!working() || vm.session!=owner || owner.revision!=revision || button.getParent()!=box)
                throw new IllegalStateException("任务已变化，请重新核对");
            click.run();
        }));
        box.addView(button,-1,-2);
    }
    private String closest() {
        for (var r:vm.reviews.getValue()) if (r.canRetry()) return r.nextDay();
        String today=LocalDate.now().toString();
        return state().plans.stream().map(p->p.day)
                .filter(d->d.compareTo(today)>=0 && !Planning.locked(state(),d))
                .min(String::compareTo).orElse(today);
    }
    void bind(ChatViewModel.Page page) {
        boolean task="assist".equals(page.mode());
        if(task && vm.session==null){
            String id=vm.reviewToOpen;
            vm.open(page.day()==null?closest():page.day());
            if(id!=null)safely(()->stageRetry(id));
        }
        if(!task && !"week".equals(page.mode()) && vm.session!=null)vm.clear();
        label();
    }
    private void label() {
        if (!vault.enabled()) status.setText("本地模式 · 未联网");
        else if (working())status.setText(vm.multi?"训练协助 · 计划与近四周":"训练协助 · 单次核对");
        else status.setText("普通问答 · 确认后发送");
    }

    void homeHint() {
        if(vm.busy || vm.paused)return;
        for(var review:vm.reviews.getValue()){
            if(!review.ready())continue;
            var record=state().local(CoachFollow.RECEIPT,review.id());
            if(record==null || record.expiresAt<=clock().millis())continue;
            var link=new MaterialButton(host.requireContext(),null,
                    androidx.appcompat.R.attr.borderlessButtonStyle);
            link.setText(host.getString(R.string.coach_review_link,review.day()));
            link.setAllCaps(false);
            link.setOnClickListener(view->safely(()->{
                if(!vm.reviews.getValue().contains(review) || record.expiresAt<=clock().millis())
                    throw new IllegalStateException("复查已变化，请重新打开");
                if(vm.reviews.getValue().stream().anyMatch(r->r.day().equals(review.nextDay())))
                    review(review);
                else host.openAssist(review.nextDay());
            }));
            content.addView(link,-1,-2);
            break;
        }
    }

    void manage() {
        var menu=host.options("本周目标与跟进");
        String progress=CoachFollow.progress(state(),clock());
        int goal=CoachFollow.goalDays(state(),clock());
        menu.option(goal==0?"设置本周训练日目标":progress.isEmpty()?"已静音 · 修改并恢复目标":progress+" · 修改",
                ()->number("本周练几天？同日多场计一天",String.valueOf(goal==0?3:goal),
                n->gym.write(state(),s->CoachFollow.goal(s,n,clock()))));
        if(goal>0){
            if(!progress.isEmpty())menu.option("静音本周目标",()->gym.write(state(),s->CoachFollow.mute(s,clock())));
            menu.option("结束本周目标",()->gym.write(state(),s->CoachFollow.goal(s,0,clock())));
        }
        for(var r:vm.reviews.getValue())
            menu.option(r.day()+" · "+r.summary(),()->review(r));
        CoachFollow.paused(state(),clock()).forEach((id,day)->menu.option(day+" · 已暂停复查",()->{
            var manage=host.options(day+" · 已暂停");
            manage.option("恢复一次复查 · 原期限不变",()->gym.write(state(),s->CoachFollow.pause(s,id,false,clock())));
            manage.option("结束复查 · 保留计划",()->gym.write(state(),s->CoachFollow.stop(s,id)));
            manage.show();
        }));
        var receipts=state().local.stream().filter(l->CoachFollow.RECEIPT.equals(l.kind) && l.expiresAt>clock().millis())
                .sorted(Comparator.comparing((Local l)->l.day).reversed()).collect(java.util.stream.Collectors.toList());
        if(!receipts.isEmpty())menu.option("查看调整回执",()->{
            var history=host.options("调整回执 · 仅本机");
            for(var l:receipts)history.option(CoachFollow.receipt(state(),l.id),null);
            history.show();
        });
        menu.option("调整训练日",()->host.openAssist(null));
        menu.show();
    }
    private void review(CoachFollow.Review r) {
        State source=state();
        if(!vm.reviews.getValue().contains(r)){host.inform("复查记录已变化，请重新打开");return;}
        var menu=host.options("复查 · "+r.day());
        menu.option(r.summary(),null);
        var choices=CoachFollow.choices(source,r.id(),clock());
        if(choices.size()>1 || !r.ready() && !choices.isEmpty()){
            menu.option("关联已有记录",()->{
                var select=host.options("选择 "+r.day()+" 的场次");
                select.option("更换场次会移除原场次的复查反馈，不改训练记录。",null);
                for(var option:choices)select.option(option.label()+(option.id().equals(r.sessionId())?" · 当前":""),
                        ()->gym.write(source,s->CoachFollow.associate(s,r.id(),option.id(),clock())));
                select.show();
            });
        }
        if(r.canRetry())menu.option("再试一次 · 预览 "+r.nextDay(),()->retry(r));
        if(r.ready()){
            for(String note:List.of("太赶","计时不准"))
                menu.option("这次"+note,()->gym.write(source,s->CoachFollow.feedback(s,r.id(),note)));
        }
        menu.option("暂停复查 · 可在本周目标与复查中恢复",()->gym.write(source,s->CoachFollow.pause(s,r.id(),true,clock())));
        menu.option("结束本次复查 · 保留计划",()->gym.write(source,s->CoachFollow.stop(s,r.id())));
        menu.show();
    }
    private void retry(CoachFollow.Review r) {
        safely(()->{
            if(!vm.reviews.getValue().contains(r))throw new IllegalStateException("复查已变化，请重新核对");
            if(vm.busy || vm.paused || working() && vm.session.preview()!=null)
                throw new IllegalStateException("请先处理当前任务或预览");
            if(!working()) {
                host.openAssist(r.nextDay());
                vm.reviewToOpen=r.id();
                return;
            }
            stageRetry(r.id());
            host.refreshAssist();
        });
    }
    private void stageRetry(String id) {
        var next=CoachFollow.retry(state(),id,clock());
        selectRetry(next,id);
        vm.session.message("再试一次","已按新日期的计划和场地重新试算。");
    }
    private void selectRetry(CoachFollow.Preview next,String id) {
        vm.open(next.day());
        host.rememberAssist(next.day());
        vm.session.stage(next);
        vm.session.retryId=id;
    }
    private void number(String title,String initial,Consumer<Integer> submit) {
        var field=new EditText(host.requireContext());
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setText(initial);
        field.selectAll();
        var before=vm.session;
        State source=state();
        host.display(dialog(title).setView(field).setPositiveButton("确定",(d,i)->safely(()->{
            if(source!=state() || before!=vm.session)throw new IllegalStateException("讨论对象已变化");
            String raw=field.getText().toString();
            if(raw.length()>4 || raw.isEmpty() || Integer.parseInt(raw)<=0)throw new IllegalArgumentException("请填写正整数");
            submit.accept(Integer.valueOf(raw));
        })).setNegativeButton("取消",null));
    }
    void convert(){
        var field=new EditText(host.requireContext());
        field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setHint("输入重量，如 135");
        host.display(dialog("重量换算 · 本机").setView(field)
                .setPositiveButton("lb → kg",(d,i)->showMass(field,"lb"))
                .setNeutralButton("kg → lb",(d,i)->showMass(field,"kg")).setNegativeButton("取消",null));
    }
    private void showMass(EditText field,String unit) {
        safely(()->host.display(dialog("换算结果").setMessage(AssistSession.convert(field.getText().toString(),unit))
                .setPositiveButton("关闭",null)));
    }
    private void chooseDay() {
        var menu=host.options("选择正式计划 · 切换会放弃未应用预览");
        List<String> days=new ArrayList<>();
        for (Plan p:state().plans) if(p.day.compareTo(LocalDate.now().toString())>=0 && !Planning.locked(state(),p.day))
            days.add(p.day);
        Collections.sort(days);
        for(String day:days) {
            Plan p=state().plan(day);
            menu.option(day+" · 周"+"一二三四五六日".charAt(LocalDate.parse(day).getDayOfWeek().getValue()-1)
                    +" · "+p.entries.size()+" 项",()->selectDay(day));
        }
        if(days.isEmpty())menu.option("暂无可调整日期，去计划页",()->Hub.plan(host,LocalDate.now().toString()));
        menu.show();
    }
    private void selectDay(String day) {
        vm.open(day);
        host.rememberAssist(day);
        host.refreshAssist();
    }
    private void chooseEntry() {
        var task=vm.session;
        var plan=task.plan(state());
        var menu=host.options("选择动作 · "+task.day);
        int i=0;
        for(var e:plan.entries)menu.option(++i+" · "+e.name+" · "+PlanFill.groupCount(e)+" 组",()->safely(()->{
            if(task!=vm.session)throw new IllegalStateException("列表已变化");
            task.select(state(),e.id);
            host.refreshAssist();
        }));
        menu.show();
    }
    private void edit(Entry e) {
        var task=vm.session;
        var menu=host.options(e.name);
        menu.option("工作组数",()->number("工作组数",String.valueOf(PlanFill.groupCount(e)),
                n->propose(0,List.of(new CoachFollow.Edit(e.id,n,null,null)))));
        if(!e.timed)menu.option("每组次数",()->number("每组次数","8",
                n->propose(0,List.of(new CoachFollow.Edit(e.id,null,n,null)))));
        menu.option("休息秒数",()->number("组间休息（秒）","90",
                n->propose(0,List.of(new CoachFollow.Edit(e.id,null,null,n)))));
        menu.option("查看最近可比记录",()->{
            if(vm.session!=task)return;
            host.display(dialog("本地实绩").setMessage(AssistSession.trend(state(),e)).setPositiveButton("关闭",null));
        });
        menu.show();
    }
    private void propose(int minutes,List<CoachFollow.Edit> changes) {
        var task=vm.session;
        try { task.stage(task.propose(state(),minutes,changes,List.of(),clock())); }
        catch(IllegalArgumentException | IllegalStateException e){host.refreshAssist();throw e;}
        vm.status=vm.progress=vm.usage="";
        host.refreshAssist();
        host.scrollResult();
    }
    private void priorities(AssistSession task,CoachFollow.Preview current){
        var entries=current.plan().entries;
        var checked=new boolean[entries.size()];
        var names=new String[entries.size()];
        for(int i=0;i<entries.size();i++){
            checked[i]=current.keep().contains(entries.get(i).id);
            names[i]=(i+1)+" · "+entries.get(i).name;
        }
        host.display(dialog("本次保留并复查哪些动作？")
                .setMultiChoiceItems(names,checked,(d,i,on)->checked[i]=on)
                .setNegativeButton("取消",null)
                .setPositiveButton("重新试排",(d,i)->safely(()->{
                    if(vm.session!=task || task.preview()!=current)throw new IllegalStateException("预览已变化");
                    List<String> keep=new ArrayList<>();
                    for(int j=0;j<checked.length;j++)if(checked[j])keep.add(entries.get(j).id);
                    if(keep.isEmpty())throw new IllegalArgumentException("请至少选择一个重点动作");
                    try {task.stage(task.propose(state(),current.minutes(),List.of(),keep,clock()));}
                    finally {host.refreshAssist();}
                    host.scrollResult();
                })));
    }
    private void observe(AssistSession task,CoachFollow.Preview original) {
        var observation=CoachFollow.observe(state(),original,clock());
        host.display(dialog("只观察原计划？").setMessage(observation.summary()
                +"\n不应用这次修改。复查只在本机进行，不会发起模型请求。")
                .setNegativeButton("返回预览",null)
                .setPositiveButton("保留原计划，仅复查一次",(d,i)->safely(()->apply(task,original,observation,true))));
    }
    private void apply(AssistSession task,CoachFollow.Preview p,boolean follow) {
        apply(task,p,p,follow);
    }
    private void apply(AssistSession task,CoachFollow.Preview expected,CoachFollow.Preview p,boolean follow) {
        if(!working() || vm.busy || vm.paused || task!=vm.session || expected!=task.preview()
                || task.blocked || follow && task.planOnly)
            throw new IllegalStateException("预览已变化");
        long grant=task.scope.grant();
        var source=state();
        String retryId=task.retryId;
        vm.awaitingReceipt=p;
        gym.confirm(source,CoachFollow.RECEIPT,p.id(),s->{
            if(grant!=(vault.enabled()?vault.version():-1))throw new IllegalStateException("授权已变化，请重新核对");
            CoachFollow.apply(s,p,follow,clock());
            if(retryId!=null)CoachFollow.stop(s,retryId);
            if(grant!=(vault.enabled()?vault.version():-1))throw new IllegalStateException("授权已变化，请重新核对");
        },null);
    }
    void render() {
        if(vm.session==null)vm.open(closest());
        label();
        var task=vm.session;
        if(!vm.receipt.isBlank()){
            var confirmation=cards.card(R.drawable.v22_sparkle,"操作回执","本机",true,false);
            cards.detail(confirmation,vm.receipt);
            var applied=vm.applied;
            if(applied!=null)action(confirmation,"查看 "+applied.day()+" 计划",false,()->Hub.plan(host,applied.day()));
            if(applied!=null && CoachFollow.undoAvailable(state(),applied,clock()))action(confirmation,"撤销本次调整",false,()->
                    host.display(dialog("撤销本次调整？").setMessage("仅在尚未开练且计划未再修改时恢复原安排，并结束对应复查。")
                            .setPositiveButton("撤销调整",(d,i)->gym.write(state(),s->CoachFollow.undo(s,applied,clock())))
                            .setNegativeButton("取消",null)));
        }
        if(!task.notice.isBlank() && !vm.busy && !vm.paused) {
            if(task.canRecalculate()){
                var box=cards.card(R.drawable.coach22_chart,"计划有新修改","本机",false,false);
                cards.detail(box,task.notice);
                int revision=task.revision;
                cards.actions(box,"放弃预览",()->{
                    if(task==vm.session && revision==task.revision)selectDay(task.day);
                },"保留新重量重新试排",true,()->safely(()->{
                    if(task!=vm.session || revision!=task.revision || vm.busy || vm.paused)
                        throw new IllegalStateException("任务已改变，请重新核对");
                    task.recalculate(state(),clock());
                    host.refreshAssist();
                    host.scrollResult();
                }));
            } else cards.detail(content,task.notice);
        }
        if(!vm.busy && !vm.paused && task.preview()==null && task.week==null){
            String progress=CoachFollow.progress(state(),clock());
            var rows=vm.reviews.getValue();
            var r=rows.stream().filter(item->item.day().equals(task.day)).findFirst().orElseGet(()->
                    rows.stream().filter(item->item.ready() && item.nextDay().equals(task.day)).findFirst().orElse(null));
            var card=cards.card(R.drawable.v22_sparkle,"持续跟进","仅本机",false,false);
            if(!progress.isEmpty())cards.detail(card,progress);
            if(r==null)cards.actions(card,"重量换算",this::convert,"本周目标",false,this::manage);
            else {
                cards.detail(card,r.day()+" · "+r.summary());
                if(r.canRetry()){
                    cards.actions(card,"本次反馈",()->review(r),"再试一次 · 看差异",true,()->retry(r));
                    if(vault.enabled() && task.day.equals(r.nextDay()) && task.focus==null)
                        cards.detail(card,"可在输入框追问。选择「允许查记录」并确认后，才会发送复查指标供分析。");
                    State source=state();
                    action(card,"这周按原计划 · 结束复查",false,()->gym.write(source,s->CoachFollow.stop(s,r.id())));
                } else action(card,r.ready()?"本次反馈":"管理本次复查",false,()->review(r));
            }
        }
        var plan=task.plan(state());
        if(!vm.busy && !vm.paused){
            var box=cards.card(R.drawable.coach22_chart,task.day+" · 周"+
                    "一二三四五六日".charAt(LocalDate.parse(task.day).getDayOfWeek().getValue()-1),
                    task.preview()!=null?"未应用":plan==null?"未安排":"正式计划",false,false);
            if(Planning.locked(state(),task.day) || task.day.compareTo(LocalDate.now().toString())<0){
                cards.detail(box,"本日计划已锁定。已完成的组保持不变，进行中的训练请在本场调整。");
                cards.actions(box,"切换日期",this::chooseDay,"查看当日安排",false,()->Hub.plan(host,task.day));
            } else if(plan!=null && !plan.entries.isEmpty()){
                StringJoiner names=new StringJoiner("　");
                int i=0;
                for(var e:plan.entries)names.add((++i)+" "+e.name+" × "+PlanFill.groupCount(e)+"组");
                cards.detail(box,names.toString());
                cards.actions(box,"切换日期",this::chooseDay,"选择动作",false,this::chooseEntry);
                if(task.focus!=null){
                    Entry e=State.require(plan.entries,task.focus);
                    action(box,"编辑或查看趋势 · "+e.name,false,()->edit(e));
                }
                cards.actions(box,"其他时长",()->number("总时长上限（分钟）","30",n->propose(n,List.of())),
                        "试排 30 分钟",true,()->propose(30,List.of()));
            } else {
                cards.detail(box,"未绑定可调整的动作，可直接提问或选择已有计划。");
                cards.actions(box,"选择日期",this::chooseDay,"手动排课",false,()->Hub.plan(host,task.day));
            }
            if(vault.enabled())action(box,vm.multi?"范围 · 近四周与本日计划 ›":"范围 · 只发本日计划 ›",false,this::scope);
            else cards.detail(box,"未联网 · 按钮可直接试算，不会自动发送消息。");
        }
        var turns=task.turns();
        boolean evidenceBeforeReply=!vm.busy && !vm.paused && !vm.usage.isEmpty()
                && vm.status.isEmpty() && !turns.isEmpty();
        for(int i=0;i<turns.size();i++) {
            var t=turns.get(i);
            cards.message(t.question(),true);
            if(evidenceBeforeReply && i==turns.size()-1)process(task);
            cards.message(t.reply(),false);
        }
        if(!vm.status.isEmpty())cards.message(vm.status,false);
        if(vm.busy || vm.paused){
            var run=cards.card(R.drawable.v22_sparkle,"执行进度",vm.paused?"已暂停":"运行中",false,false);
            if(!vm.progress.isEmpty())cards.detail(run,vm.progress);
            if(vm.paused)action(run,"核对并继续原任务",true,()->authorize(vm.suspended()));
            else {
                cards.detail(run,"可输入补充内容，再点下方插话，旧结果将被丢弃。");
                action(run,"插话并重新核对",false,()->{
                    String text=host.typed().trim();
                    if(text.isEmpty()){host.inform("请先输入新的要求");return;}
                    vm.stop();
                    intercept(text);
                });
                if(vm.multi)action(run,"暂停查询",false,vm::pause);
            }
            action(run,"停止",false,vm::stop);
            return;
        }
        if(!vm.usage.isEmpty() && !evidenceBeforeReply)process(task);
        if(task.week!=null){
            var seed=task.week;
            var box=cards.card(R.drawable.v22_sparkle,"周计划条件","尚未排课",false,false);
            cards.detail(box,"可用日（周一为 1）"+(seed.keep().isEmpty()?"待选":seed.keep())
                    +" · "+(seed.minutes()>0?seed.minutes()+" 分钟":"时长待定")
                    +"\n沿用本机场地与现有排除项，经验暂选不确定，分配由教练建议，均可在问卷核对。");
            LocalDate monday=LocalDate.now().with(DayOfWeek.MONDAY);
            int revision=task.revision;
            Consumer<LocalDate> prefill=week->safely(()->{
                if(!working() || vm.busy || vm.paused || vm.session!=task || task.week!=seed
                        || task.revision!=revision || !vault.enabled() ||
                        !task.scope.equals(AssistSession.Scope.of(state(),vault.version(),clock())))
                    throw new IllegalStateException("排课条件或授权已变化，请重新核对");
                host.toWeek(seed,week);
            });
            cards.actions(box,"本周",()->prefill.accept(monday),"预填下周条件",false,()->prefill.accept(monday.plusWeeks(1)));
        }
        var p=task.preview();
        if(p!=null) {
            var box=cards.card(R.drawable.v22_sparkle,"调整预览","未应用",false,false);
            cards.detail(box,p.summary());
            if(p.minutes()>0 && !task.planOnly)action(box,"修改本次重点",false,()->priorities(task,p));
            if(task.blocked){
                cards.detail(box,"最新要求尚未满足，旧版已暂停提交。可以继续调整。");
                action(box,"恢复上一次可用预览",false,()->{task.blocked=false;vm.status="";host.refreshAssist();});
            } else {
                if(task.retryId!=null)cards.detail(box,"确认后将结束上次复查。放弃预览可保留上次复查。");
                if(!task.planOnly){
                    cards.detail(box,"复查一次只读取对应训练的完成情况和用时。下周调整需另行确认。");
                    action(box,p.changed()?"应用 "+p.day()+" 并复查一次":"保留原计划，仅复查一次",true,()->apply(task,p,true));
                    if(p.changed())action(box,"只观察原计划",false,()->observe(task,p));
                }
                if(p.changed())action(box,"只改 "+p.day(),task.planOnly,()->apply(task,p,false));
            }
            cards.actions(box,"撤回上一步",()->{task.previous();host.refreshAssist();},"放弃预览",false,()->selectDay(task.day));
        }
        if(!Planning.locked(state(),task.day) && task.day.compareTo(LocalDate.now().toString())>=0)
            action(content,"在计划页手动编辑",false,()->Hub.plan(host,task.day));
    }
    private void process(AssistSession task) {
        var trace=vm.trace;
        var toggle=new MaterialButton(host.requireContext(),null,androidx.appcompat.R.attr.borderlessButtonStyle);
        toggle.setText(host.getString(trace.expanded?R.string.coach_process_open:R.string.coach_process_closed,trace.title()));
        toggle.setAllCaps(false);
        toggle.setOnClickListener(v->safely(()->{
            if(vm.session!=task || vm.busy || vm.paused || !task.scope.equals(AssistSession.Scope.of(
                    state(),vault.enabled()?vault.version():-1,clock())))
                throw new IllegalStateException("执行依据已变化，请重新核对");
            trace.expanded=!trace.expanded;
            host.refreshAssist();
        }));
        content.addView(toggle,-1,-2);
        if(trace.expanded)cards.detail(content,vm.progress+"\n"+vm.usage);
    }
    private void scope(){
        var menu=host.options("本轮可用范围");
        menu.option("单次回答 · 本日计划和当前焦点，不查历史",()->{vm.multi=false;host.refreshAssist();});
        menu.option("受限查询 · 允许查近四周汇总及可比记录",()->{vm.multi=true;host.refreshAssist();});
        host.localOption(menu);
        menu.show();
    }

    private String awaitingPreview;
    void pageShown() {
        String text=awaitingPreview;
        awaitingPreview=null;
        if(working() && vault.enabled() && text!=null && text.equals(host.typed().trim()))
            intercept(text);
    }

    boolean intercept(String text) {
        if(working()){
            safely(()->{
                var task=vm.session;
                if(task==null)throw new IllegalStateException("请重新选择日期");
                String focus=host.referenceFocus(task);
                var retry=task.preview()==null && focus==null && task.week==null
                        && vm.reviews.getValue().stream().noneMatch(r->r.day().equals(task.day)) ? vm.reviews.getValue().stream()
                        .filter(r->r.canRetry() && task.day.equals(r.nextDay())).findFirst().orElse(null):null;
                var p=new AssistProtocol(state(),task.day,task.plan(state()),focus,List.of(),text,task.context(state()),vm.multi,clock(),retry);
                authorize(new AssistViewModel.Send(task,task.revision,Models.id(),text,vault.model(),vm.multi,p,null));
            });
            return true;
        }
        if("week".equals(host.page().mode()) && host.weekPage()!=null && host.weekPage().canAssist()){
            safely(()->host.weekPage().offerAssist(text,vm,this::authorize));
            return true;
        }
        if(List.of("home","review","four","planChoice","suggestions").contains(host.page().mode())){
            host.display(dialog("本次使用哪些资料？").setMessage(text+"\n\n普通问答不附训练数据。训练协助可选计划和动作，核对后才发送。")
                    .setPositiveButton("训练协助",(d,i)->{
                        if(!text.equals(host.typed().trim()))return;
                        awaitingPreview=text;
                        host.openAssist(null);
                    })
                    .setNeutralButton("普通问答",(d,i)->host.ordinary(text)).setNegativeButton("取消",null));
            return true;
        }
        return false;
    }
    private void authorize(AssistViewModel.Send request) {
        var s=state();
        var owner=host.page();
        var skill=request.weekKey()==null?CoachSkill.ADJUST:CoachSkill.PLAN;
        if(!request.protocol().withinTools(skill.tools))
            throw new IllegalStateException("已超出当前任务的可用工具，请重新选择任务");
        int references=host.referenceRevision();
        String preview=request.protocol().preview();
        String remaining=vm.offer(request);
        var confirm=dialog("发送到 DeepSeek？").setMessage(remaining+preview+"\n\n"
                +"服务商可能收费。")
                .setPositiveButton("确认发送",(d,i)->safely(()->{
                    if(s!=state() || owner!=host.page() || references!=host.referenceRevision() || !vm.active(request)
                            || !vm.paused && !request.question().equals(host.typed().trim())
                            || request.weekKey()!=null && (host.weekPage()==null || !host.weekPage().matchesAssist(request.weekKey())))
                        throw new IllegalStateException("对象已变化，请重新选择");
                    vm.start(s,request);
                    host.sentReferences();
                    if(request.question().equals(host.typed().trim()))host.composeText("");
                })).setNegativeButton("保留输入",(d,i)->{vm.dismiss(request);host.refreshAssist();})
                .setOnCancelListener(d->{vm.dismiss(request);host.refreshAssist();});
        if(working() && !vm.paused)confirm.setNeutralButton(request.multi()?"仅本日":"允许查记录",(d,i)->safely(()->{
            if(s!=state() || owner!=host.page() || references!=host.referenceRevision() || !vm.canConfirm(request))
                throw new IllegalStateException("发送范围或授权已变化，请重新核对");
            vm.multi=!request.multi();
            host.refreshAssist();
            intercept(request.question());
        }));
        host.display(confirm);
    }
    void update() {
        if(state()==null || host.page()==null)return;
        boolean weekly="week".equals(host.page().mode());
        if(weekly && (host.weekPage()==null || host.weekPage().current()==null
                || !host.weekPage().boundTo(host.page().id())))return;
        var result=vm.take(working(),weekly);
        if(result!=null && vm.active(result.send())){
            var request=result.send();
            try {
                if(request.weekKey()!=null){
                    if(host.weekPage()==null || !host.weekPage().matchesAssist(request.weekKey()))
                        throw new IllegalStateException("周草案或选项已变，请重新选择");
                    host.weekPage().receiveAssist(result);
                } else if(working()){
                    var decision=result.decision();
                    if(decision.kind()==AssistDecision.Kind.SHORTEN && !decision.value().isEmpty()
                            && !decision.value().equals(vm.session.day)){
                        if(vm.session.preview()!=null)throw new IllegalStateException("还有未处理的预览，请先放弃或应用，再切换日期");
                        var next=new AssistSession(vm.session.scope,decision.value());
                        next.accept(state(),decision,request.protocol(),request.question(),result.toolsUsed(),clock());
                        vm.session=next;
                        host.rememberAssist(next.day);
                    } else vm.session.accept(state(),decision,request.protocol(),request.question(),result.toolsUsed(),clock());
                }
            } catch(IllegalArgumentException|IllegalStateException e) {
                if(vm.session!=null && vm.session.preview()!=null)vm.session.blocked=true;
                vm.status=Objects.toString(e.getMessage(),"未采用，条件已变化");
                vm.retryText=request.question();
            }
        }
        if(!vm.busy && !vm.retryText.isEmpty() && host.typed().isEmpty())host.composeText(vm.retryText);
        if(!working() && !vm.status.isBlank()){
            if(vm.busy)status.setText(vm.status);
            else host.inform(vm.status);
        } else label();
        host.refreshAssist();
        if(working() && (vm.busy || result!=null))host.scrollResult();
    }
}
