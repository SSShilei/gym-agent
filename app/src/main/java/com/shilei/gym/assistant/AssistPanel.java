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
        var button=new MaterialButton(host.requireContext());
        if(!primary)com.shilei.gym.ui.ViewStyles.secondary(button);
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
    void label() {
        boolean active=working() && vm.session!=null;
        String line=vault.enabled()?"发送前核对资料":"本地模式 · 未联网";
        if(active){
            String day=vm.session.day;
            String scope=!vault.enabled()?"本机":vm.granted()?
                    (vm.historyAllowed()?"可查近 28 天记录":"仅当日计划"):"发送前确认";
            line=(day.equals(LocalDate.now().toString())?"今天":day)+" · "+scope+"  ⌄";
        }
        status.setText(line);
        var heading=(View)status.getParent();
        heading.setOnClickListener(active?v->safely(this::tools):null);
        heading.setClickable(active);
        heading.setContentDescription(active?"AI 教练，"+line+"，查看计划与发送范围":null);
    }

    private String automaticDay(){
        String today=LocalDate.now().toString();
        if(state().plan(today)!=null || Planning.locked(state(),today) || Planning.resting(state(),today))return today;
        String only=null;
        for(var p:state().plans){
            if(p.day.compareTo(today)<=0 || p.entries.isEmpty() || Planning.locked(state(),p.day))continue;
            if(only!=null)return today;
            only=p.day;
        }
        return only==null?today:only;
    }

    private boolean editable(AssistSession task){
        return !Planning.locked(state(),task.day) && task.day.compareTo(LocalDate.now().toString())>=0;
    }

    void tools(){ tools(false); }
    private void tools(boolean exercisesOnly){
        var task=vm.session;
        if(!working() || task==null)return;
        var menu=host.options(task.day+" · 训练安排");
        int revision=task.revision;
        Consumer<Runnable> run=action->safely(()->{
            if(!working() || vm.session!=task || revision!=task.revision || vm.busy || vm.paused)
                throw new IllegalStateException("请先结束当前查询或重新核对计划");
            action.run();
        });
        if(!exercisesOnly && vm.granted())menu.option("关闭本次对话授权",()->{
            vm.forgetGrant();
            if(vm.busy || vm.paused)vm.stop();
            else host.refreshAssist();
        });
        if(!vm.busy && !vm.paused){
            if(!exercisesOnly){
                if(vault.enabled())menu.option("发送范围与本机处理",()->run.accept(this::scope));
                menu.option("切换日期",()->run.accept(this::chooseDay));
            }
            var plan=task.plan(state());
            if(plan!=null && !plan.entries.isEmpty() && editable(task)){
                int index=0;
                for(var e:plan.entries)menu.option(++index+" · "+e.name+"   "+PlanFill.groupCount(e)+" 组",()->run.accept(()->{
                    task.select(state(),e.id);
                    host.refreshAssist();
                    edit(e);
                }));
            }
            if(!exercisesOnly)menu.option(editable(task)?"在计划页手动编辑":"查看当日安排",()->run.accept(()->Hub.plan(host,task.day)));
        }
        if(menu.body().getChildCount()>0)menu.show();
    }
    private void duration(){
        number("总时长上限（分钟）",30,1,300,5,n->propose(n,List.of()));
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
                ()->number("本周训练天数",goal==0?3:goal,1,7,1,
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
    private void number(String title,int initial,int min,int max,int step,Consumer<Integer> submit) {
        var before=vm.session;
        State source=state();
        var menu=host.options(title);
        var field=com.shilei.gym.ui.SheetCounter.number(menu.body(),"范围 "+min+"–"+max,initial,min,max,step);
        var done=new MaterialButton(host.requireContext());
        done.setText("确定");
        done.setOnClickListener(v->safely(()->{
            if(source!=state() || before!=vm.session)throw new IllegalStateException("讨论对象已变化");
            int value;
            try {value=Integer.parseInt(field.getText().toString().trim());}
            catch(NumberFormatException invalid){field.setError("请输入整数");return;}
            if(value<min || value>max){field.setError("请输入 "+min+" 至 "+max+" 之间的整数");return;}
            menu.dismiss();
            submit.accept(value);
        }));
        menu.pin(done);
        menu.show();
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
    private void edit(Entry e) {
        var task=vm.session;
        var menu=host.options(e.name);
        var first=e.sets.stream().filter(PlanFill::ordinary).findFirst().orElse(null);
        menu.option("工作组数",()->number("工作组数",PlanFill.groupCount(e),1,100,1,
                n->propose(0,List.of(new CoachFollow.Edit(e.id,n,null,null)))));
        if(!e.timed)menu.option("每组次数",()->number("每组次数",first==null || first.count==null?8:first.count,1,10000,1,
                n->propose(0,List.of(new CoachFollow.Edit(e.id,null,n,null)))));
        menu.option("休息秒数",()->number("组间休息（秒）",first==null?90:first.restSeconds,0,3600,15,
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
        for(var t:task.turns()) {
            cards.message(t.question(),true);
            cards.message(t.reply(),false);
        }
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
        boolean quiet=!vm.busy && !vm.paused;
        boolean fresh=quiet && task.preview()==null && task.week==null && task.turns().isEmpty()
                && task.notice.isBlank() && vm.status.isEmpty();
        boolean reviewVisible=false;
        if(quiet && task.preview()==null && task.week==null && (fresh || !vm.receipt.isBlank())){
            var rows=vm.reviews.getValue();
            var r=rows.stream().filter(item->item.day().equals(task.day)).findFirst().orElseGet(()->
                    rows.stream().filter(item->item.ready() && item.nextDay().equals(task.day)).findFirst().orElse(null));
            if(r!=null){
                reviewVisible=true;
                var card=cards.card(R.drawable.v22_sparkle,"持续跟进","仅本机",false,false);
                cards.detail(card,r.day()+" · "+r.summary());
                if(r.canRetry()){
                    cards.actions(card,"本次反馈",()->review(r),"再试一次 · 看差异",true,()->retry(r));
                    action(card,"这周按原计划 · 结束复查",false,()->gym.write(state(),s->CoachFollow.stop(s,r.id())));
                } else action(card,r.ready()?"本次反馈":"管理本次复查",false,()->review(r));
            }else if(!vm.receipt.isBlank())link(content,"本周目标",this::manage);
        }
        if(fresh && vm.direct && !reviewVisible && vm.receipt.isBlank()){
            cards.message("你可以继续编辑问题，发送前再核对资料。",false);
        }
        if((fresh || quiet && !vm.status.isEmpty() && task.turns().isEmpty() && task.preview()==null)
                && !reviewVisible && vm.receipt.isBlank() && !vm.direct){
            var plan=task.plan(state());
            if(!editable(task)){
                cards.message("这天已经锁定，完成的组会保留。进行中的训练请在本场调整。",false);
                cards.actions(content,"切换日期",this::chooseDay,"查看当日安排",false,()->Hub.plan(host,task.day));
            }else if(plan==null || plan.entries.isEmpty()){
                cards.message("这天还没有动作。你可以直接提问，也可以选一份计划。",false);
                cards.actions(content,"选择日期",this::chooseDay,"手动排课",false,()->Hub.plan(host,task.day));
            }else{
                cards.message("想怎么调整这次训练？可以直接告诉我时间或想保留的动作。",false);
                cards.actions(content,"其他时长",this::duration,"试排 30 分钟",false,()->propose(30,List.of()));
                link(content,"查看 "+task.day+" 的 "+plan.entries.size()+" 个动作  ›",()->tools(true));
            }
        }
        if((reviewVisible || !vm.receipt.isBlank()) && editable(task))
            link(content,"在计划页手动编辑",()->Hub.plan(host,task.day));
        if(reviewVisible && vault.enabled())
            link(content,vm.multi?"范围 · 近四周与本日计划 ›":"范围 · 只发本日计划 ›",this::scope);
        if(vm.busy || vm.paused){
            if(!vm.runningQuestion().isEmpty())cards.message(vm.runningQuestion(),true);
            cards.detail(content,vm.status);
            if(vm.paused)action(content,"核对并继续原任务",true,()->authorize(vm.suspended()));
            else {
                link(content,"插话并重新核对",()->{
                    String text=host.typed().trim();
                    if(text.isEmpty()){host.inform("请先输入新的要求");return;}
                    vm.stop();
                    intercept(text);
                });
                if(vm.multi)link(content,"暂停查询",vm::pause);
            }
            link(content,"停止",vm::stop);
            return;
        }
        if(!vm.status.isEmpty())cards.message(vm.status,false);
        if(!vm.usage.isEmpty())process(task);
        if(task.offersReasons() && vm.status.isEmpty()){
            var row=new LinearLayout(host.requireContext());
            for(String answer:List.of("时间不够","后面没力了")){
                link(row,answer,()->{
                    if(host.typed().isBlank())host.composeText(answer);
                    else host.inform("已保留你正在输入的内容");
                });
            }
            content.addView(row,-1,-2);
        }
        if(task.focus!=null && task.preview()==null && task.plan(state())!=null){
            var e=State.require(task.plan(state()).entries,task.focus);
            link(content,"编辑或查看趋势 · "+e.name,()->edit(e));
        }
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
            if(task.blocked){
                cards.detail(box,"最新要求尚未满足，旧版已暂停提交。可以继续调整。");
                action(box,"恢复上一次可用预览",false,()->{task.blocked=false;vm.status="";host.refreshAssist();});
            } else {
                if(task.retryId!=null)cards.detail(box,"确认后将结束上次复查。放弃预览可保留上次复查。");
                if(!task.planOnly){
                    cards.detail(box,"复查只看本次完成情况和用时。下周调整需另行确认。");
                    action(box,p.changed()?"应用 "+p.day()+" 并复查一次":"保留原计划，仅复查一次",true,()->apply(task,p,true));
                }
                if(p.changed())action(box,"只改 "+p.day(),task.planOnly,()->apply(task,p,false));
            }
            var row=new LinearLayout(host.requireContext());
            row.setGravity(android.view.Gravity.CENTER);
            link(row,"更多调整",()->previewMenu(task,p));
            link(row,"放弃预览",()->selectDay(task.day));
            box.addView(row,-1,-2);
        }
    }
    private void previewMenu(AssistSession task,CoachFollow.Preview p){
        var menu=host.options("调整预览 · "+p.day());
        int revision=task.revision;
        boolean blocked=task.blocked;
        Consumer<Runnable> run=action->safely(()->{
            if(!working() || task!=vm.session || task.revision!=revision || task.preview()!=p
                    || task.blocked!=blocked || vm.busy || vm.paused)
                throw new IllegalStateException("预览已变化，请重新核对");
            action.run();
        });
        if(p.minutes()>0 && !task.planOnly)menu.option("修改本次重点",()->run.accept(()->priorities(task,p)));
        menu.option("撤回上一步",()->run.accept(()->{task.previous();host.refreshAssist();}));
        if(!blocked && !task.planOnly && p.changed())menu.option("只观察原计划",()->run.accept(()->observe(task,p)));
        menu.show();
    }
    private void link(LinearLayout box,String label,Runnable click){
        var owner=vm.session;
        int revision=owner.revision;
        var button=new MaterialButton(host.requireContext(),null,androidx.appcompat.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setTextSize(13);
        button.setAllCaps(false);
        button.setOnClickListener(v->safely(()->{
            if(!working() || owner!=vm.session || revision!=owner.revision || !button.isAttachedToWindow())
                throw new IllegalStateException("讨论内容已变化，请重新核对");
            click.run();
        }));
        box.addView(button,-2,-2);
    }
    private void process(AssistSession task) {
        var trace=vm.trace;
        var toggle=new MaterialButton(host.requireContext(),null,androidx.appcompat.R.attr.borderlessButtonStyle);
        toggle.setText(host.getString(trace.expanded?R.string.coach_process_open:R.string.coach_process_closed,trace.title()));
        toggle.setAllCaps(false);
        toggle.setTextSize(12);
        toggle.setTextColor(host.requireContext().getColor(R.color.muted));
        toggle.setOnClickListener(v->safely(()->{
            if(vm.session!=task || vm.busy || vm.paused || !task.scope.equals(AssistSession.Scope.of(
                    state(),vault.enabled()?vault.version():-1,clock())))
                throw new IllegalStateException("执行依据已变化，请重新核对");
            trace.expanded=!trace.expanded;
            host.refreshAssist();
        }));
        content.addView(toggle,-2,-2);
        if(trace.expanded){
            var details=new LinearLayout(host.requireContext());
            details.setOrientation(LinearLayout.VERTICAL);
            details.setBackground(com.shilei.gym.ui.ViewStyles.round(host.requireContext(),14,host.requireContext().getColor(R.color.fog)));
            int pad=Math.round(host.getResources().getDisplayMetrics().density*12);
            details.setPadding(pad,pad/2,pad,pad);
            content.addView(details,-1,-2);
            cards.detail(details,vm.progress);
            cards.detail(details,vm.usage);
        }
    }
    private void scope(){
        var menu=host.options("本轮可用范围");
        menu.option("单次回答 · 本日计划和当前焦点，不查历史",()->setScope(false));
        menu.option("受限查询 · 允许查近四周汇总及可比记录",()->setScope(true));
        host.localOption(menu);
        menu.show();
    }

    private String awaitingPreview;
    private int awaitingRevision;
    private long awaitingForeground;
    private void setScope(boolean history){
        vm.forgetGrant();
        vm.direct=false;
        vm.multi=history;
        host.refreshAssist();
    }
    void fromComposer(String text,String day){
        awaitingPreview=text;
        awaitingRevision=host.referenceRevision();
        awaitingForeground=CoachForeground.ticket();
        host.openAssist(day==null?automaticDay():day);
    }
    void pageShown() {
        String text=awaitingPreview;
        awaitingPreview=null;
        if(working() && vault.enabled() && text!=null && text.equals(host.typed().trim())
                && awaitingRevision==host.referenceRevision() && CoachForeground.current(awaitingForeground)){
            vm.direct=true;
            host.refreshAssist();
            intercept(text);
        }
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
                if(host.hasReferences())vm.forgetGrant();
                boolean history=vm.granted()?vm.historyAllowed():vm.direct || vm.multi;
                var p=new AssistProtocol(state(),task.day,task.plan(state()),focus,List.of(),text,task.context(state()),history,clock(),retry);
                authorize(new AssistViewModel.Send(task,task.revision,Models.id(),text,vault.model(),history,p,null));
            });
            return true;
        }
        if("week".equals(host.page().mode()) && host.weekPage()!=null && host.weekPage().canAssist()){
            safely(()->host.weekPage().offerAssist(text,vm,this::authorize));
            return true;
        }
        if(List.of("home","review","four","planChoice","suggestions").contains(host.page().mode())){
            fromComposer(text,host.page().day());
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
        if(working() && !vm.paused && !host.hasReferences() && request.question().equals(host.typed().trim())
                && vm.continueMessage(s,request)){
            host.composeText("");
            return;
        }
        String preview=request.protocol().preview();
        String remaining=vm.offer(request);
        boolean daily=working() && !vm.paused;
        boolean reusable=daily && request.protocol().reusable() && !host.hasReferences();
        Runnable check=()->{
            if(s!=state() || owner!=host.page() || references!=host.referenceRevision() || !vm.canConfirm(request)
                    || !vm.paused && !request.question().equals(host.typed().trim())
                    || request.weekKey()!=null && (host.weekPage()==null || !host.weekPage().matchesAssist(request.weekKey())))
                throw new IllegalStateException("对象或授权已变化，请重新核对");
        };
        Consumer<Boolean> send=remember->safely(()->{
            check.run();
            if(reusable && remember)vm.allowConversation(s,request);
            else vm.start(s,request);
            host.sentReferences();
            if(request.question().equals(host.typed().trim()))host.composeText("");
        });
        Runnable change=()->safely(()->{
            check.run();
            setScope(!request.multi());
            intercept(request.question());
        });
        Runnable dismiss=()->{vm.dismiss(request);host.refreshAssist();};
        var remember=new CheckBox(host.requireContext());
        remember.setText("本次对话沿用此范围");
        if(daily && vm.direct){
            boolean first=request.session().turns().isEmpty() && request.session().preview()==null;
            Runnable plain=()->safely(()->{
                check.run();
                vm.clear();
                host.sendQuestionOnly(request.question());
            });
            directConsent(request,preview,reusable?remember:null,send,change,first?plain:null,dismiss);
            return;
        }
        var confirm=dialog("发送到 DeepSeek？").setMessage(remaining+preview+"\n\n服务商可能收费。")
                .setPositiveButton("确认发送",(d,i)->send.accept(remember.isChecked()))
                .setNegativeButton("保留输入",(d,i)->dismiss.run())
                .setOnCancelListener(d->dismiss.run());
        if(reusable){
            var column=new LinearLayout(host.requireContext());
            column.setOrientation(LinearLayout.VERTICAL);
            int pad=Math.round(host.getResources().getDisplayMetrics().density*20);
            column.setPadding(pad,0,pad,pad/2);
            conversationOption(column,remember);
            confirm.setView(column);
        }
        if(daily)confirm.setNeutralButton(request.multi()?"仅本日":"允许查记录",(d,i)->change.run());
        host.showScope(confirm);
    }
    private void conversationOption(LinearLayout column,CheckBox remember){
        remember.setMinHeight(Math.round(host.getResources().getDisplayMetrics().density*48));
        column.addView(remember,-1,-2);
        var note=new TextView(host.requireContext());
        note.setText(host.getString(R.string.coach_conversation_limits,
                AssistViewModel.CONSENT_MINUTES,AssistViewModel.CONSENT_MESSAGES));
        note.setTextSize(12);
        note.setTextColor(host.requireContext().getColor(R.color.muted));
        column.addView(note);
    }
    private void directConsent(AssistViewModel.Send request,String preview,CheckBox remember,
                               Consumer<Boolean> send,Runnable change,Runnable plain,Runnable cancel){
        var ctx=host.requireContext();
        var menu=host.options("发送到 DeepSeek？");
        menu.findViewById(R.id.coach22_close).setOnClickListener(v->menu.cancel());
        var column=menu.body();
        int inset=Math.round(ctx.getResources().getDisplayMetrics().density*6);
        column.setPadding(inset,0,inset,inset*2);
        var info=new ChatCards(column);
        info.detail(column,request.protocol().scopeSummary()+"可能收费。");
        if(!request.protocol().reusable())info.detail(column,"含上次复查信息，请单独核对。");
        var more=new MaterialButton(ctx,null,androidx.appcompat.R.attr.borderlessButtonStyle);
        more.setText("核对或更改资料  ›");
        column.addView(more);
        var details=new LinearLayout(ctx);
        details.setOrientation(LinearLayout.VERTICAL);
        new ChatCards(details).detail(details,preview);
        var narrow=new MaterialButton(ctx,null,androidx.appcompat.R.attr.borderlessButtonStyle);
        narrow.setText(request.multi()?"不查历史，仅发当日资料":"允许查询近 28 天");
        narrow.setOnClickListener(v->{menu.dismiss();change.run();});
        details.addView(narrow);
        column.addView(details);
        details.setVisibility(request.protocol().reusable()?View.GONE:View.VISIBLE);
        more.setOnClickListener(v->{
            boolean show=details.getVisibility()!=View.VISIBLE;
            details.setVisibility(show?View.VISIBLE:View.GONE);
            more.setText(show?"收起发送明细  ▴":"核对或更改资料  ›");
        });
        if(remember!=null)conversationOption(column,remember);
        if(plain!=null)info.detail(column,"仅发问题时不附训练资料，问答保存在本机。");
        var row=new LinearLayout(ctx);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        if(plain!=null){
            var question=new MaterialButton(ctx,null,androidx.appcompat.R.attr.borderlessButtonStyle);
            question.setText("仅发问题");
            question.setOnClickListener(v->{menu.dismiss();plain.run();});
            row.addView(question,new LinearLayout.LayoutParams(0,-2,1));
        }
        var submit=new MaterialButton(ctx);
        submit.setText("确认发送");
        submit.setOnClickListener(v->{menu.dismiss();send.accept(remember!=null && remember.isChecked());});
        row.addView(submit,new LinearLayout.LayoutParams(0,-2,1.5f));
        menu.pin(row);
        menu.setOnCancelListener(d->cancel.run());
        menu.show();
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
