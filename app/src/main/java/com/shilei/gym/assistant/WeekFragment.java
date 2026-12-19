package com.shilei.gym.assistant;

import static com.shilei.gym.agent.WeekSurvey.Key.*;
import static com.shilei.gym.assistant.WeekPlanner.check;
import static com.shilei.gym.data.Models.*;
import android.app.DatePickerDialog;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shilei.gym.R;
import com.shilei.gym.Hub;
import com.shilei.gym.CoachForeground;
import com.shilei.gym.agent.AssistDecision;
import com.shilei.gym.assistant.WeekInline.Step;
import com.google.android.material.button.MaterialButton;
import android.view.Gravity;
import android.graphics.drawable.GradientDrawable;
import com.shilei.gym.agent.WeekSurvey.*;
import com.shilei.gym.assistant.WeekPlanner.Draft;
import com.shilei.gym.coach.WeekProtocol;
import com.shilei.gym.common.ToolsFragment;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Training;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.training.PlanFill;
import com.shilei.gym.ui.DraftPlanControls;
import com.shilei.gym.ui.ViewStyles;
import com.shilei.gym.assistant.WeekDraftEdit.Target;
import com.shilei.gym.ui.Units;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.function.Consumer;

/** Fixed questions are local. No navigation, recreation or text change sends a request. */
public final class WeekFragment extends ToolsFragment {
    private static final String[] DAYS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
    private static final String[] MUSCLES = {"胸部", "背部", "肩部", "腿部", "臀部", "手臂", "核心"};
    private WeekViewModel vm;
    private State seen;
    private WeekSessions.View session;
    private WeekViewModel.Screen screen;
    private boolean editing;
    private boolean details;
    private int inlineGeneration;
    private TextView latest;
    private DatePickerDialog datePicker;

    private CoachMenu sheet;
    private LinearLayout panel;
    private boolean expanded, autoQuestion=true;
    private final Set<Integer> approvals=new HashSet<>();
    private String approvedDraft;
    private CoachFragment host() { return getParentFragment() instanceof CoachFragment host ? host : null; }
    boolean boundTo(String id) { return session==null ? Objects.equals(requireArguments().getString("sessionId"),id)
            : session.id().equals(id); }
    WeekSessions.View current() { return session; }
    void continueSurvey() {
        if(sheet!=null && sheet.isShowing())return;
        if(session==null) {autoQuestion=true;return;}
        if(session.header().archived || session.header().question==null || busy())return;
        prefillQuestion();
        details=false;
        autoQuestion=true;
        render();
    }
    boolean busy() { return screen!=null && screen.busy(); }
    boolean inlineQuestion() {
        if(session==null || session.draft()!=null || details)return false;
        var h=session.header();
        return h.inline!=null && !h.inline.advanced && !h.archived && h.run==null
                && ("答题".equals(h.status) || "核对".equals(h.status));
    }
    void stop() { vm.cancel(); }
    private String rationale(WeekPlanner p, Draft draft) {
        StringBuilder result=new StringBuilder("按").append(session.survey().value(GOAL))
                .append("目标和").append(session.survey().value(STYLE)).append("安排，目标每周 ")
                .append(draft.target).append(" 天。");
        for(int i:draft.selected) {
            Plan plan=draft.plans[i];
            if(plan==null)continue;
            int sets=0;
            for(Entry entry:plan.entries)for(SetRow row:entry.sets)if(!row.warmup)sets++;
            result.append("\n").append(DAYS[i]).append(" · ").append(sets).append(" 个工作组，预计 ")
                    .append((p.seconds(draft,i)+59)/60).append(" 分钟，上限 ").append(p.limit(draft,i)).append(" 分钟");
        }
        return result.append("\n已开练和未选日期保持不变，导入前可点日期微调。").toString();
    }

    private WeekTopic topic;
    private LinearLayout topicBar;
    private String seedSession, seedDataset, seedMonday, seedCommand, suggestedDays;
    private boolean acceptedGoal;
    private String onceEquipment,onceExclusion;

    private void prefillQuestion() {
        if (host()==null || session==null || session.header().archived || session.draft()!=null
                || !"答题".equals(session.header().status)) return;
        String command=host().initialCommand();
        if (!session.id().equals(seedSession) || !session.dataset().equals(seedDataset)
                || !Objects.equals(seedMonday,session.header().monday) || !Objects.equals(seedCommand,command)) {
            boolean sameThread=session.id().equals(seedSession) && session.dataset().equals(seedDataset);
            boolean changedWeek=sameThread && seedMonday!=null && !Objects.equals(seedMonday,session.header().monday);
            seedSession=session.id();
            seedDataset=session.dataset();
            seedMonday=session.header().monday;
            seedCommand=command;
            suggestedDays=null;
            onceEquipment=onceExclusion=null;
            acceptedGoal=false;
            if (changedWeek || !Objects.equals(seedSession,requireArguments().getString("sessionId"))) return;
            WeekSurveyReply.Seed seed=WeekSurveyReply.seed(command,session.survey());
            suggestedDays=seed.days();
        }
        if (session.survey().get(AVAILABILITY)!=null)suggestedDays=null;
        if (session.survey().get(EQUIPMENT)!=null)onceEquipment=null;
        if (session.survey().get(EXCLUSIONS)!=null)onceExclusion=null;
    }

    /** The caller already validated the one-use preference. Keep it on this thread and offline. */
    boolean temporary(String once) {
        if (session==null || session.header().archived || seen==null || !session.dataset().equals(seen.dataset)
                || busy() || once==null) {
            toast("会话已变化，请重新打开周计划。");
            return true;
        }
        String text=once.replaceAll("\\s+","");
        String minutes=text.matches("今天只有[0-9]{1,3}分钟")?text.substring(4):null;
        String goal=text.matches("这次以.+为目标")?text.substring(3,text.length()-3):null;
        String gear=text.startsWith("这次优先用")?text.substring(5):null;
        String exclude=text.startsWith("这次不要安排")?text.substring(6):null;
        if (session.draft()==null && "答题".equals(session.header().status)) {
            Key next=session.header().question;
            if (minutes!=null && next==DURATION && replyToQuestion(minutes))return true;
            if (goal!=null && next==GOAL && replyToQuestion(goal))return true;
            if (gear!=null && next==EQUIPMENT && WeekVenues.available(seen).contains(gear)) {
                onceEquipment=gear;
                ask(next);
                return true;
            }
            if (exclude!=null && next==EXCLUSIONS) {
                for(Exercise e:Training.exercises(new State())) if(e.name.equals(exclude)) {
                    onceExclusion=e.id;
                    ask(next);
                    return true;
                }
            }
        } else if(session.draft()!=null && !session.draft().applied && !topic.closed
                && "待确认".equals(session.header().status)) {
            if(minutes!=null)return adjust(minutes);
            if(gear!=null || exclude!=null) {
                var request=new WeekFollowUp.Request(WeekFollowUp.Kind.REPLACE,-1,0,
                        exclude==null?"":exclude,gear==null?"":gear);
                safely(()->follow(request));
                return true;
            }
        }
        toast("当前步骤无法套用，请在周计划中核对对应条件。已有回答和预览均已保留。");
        return true;
    }

    private boolean replyToQuestion(String text) {
        if (!"答题".equals(session.header().status) || seen==null || !seen.dataset.equals(session.dataset())
                || busy() || details) return false;
        Key next=session.survey().next(!conflicts().isEmpty());
        if(next==null || next!=session.header().question || session.survey().get(next)!=null)return false;
        Answer answer;
        try {
            answer=WeekSurveyReply.answer(next,text,LocalDate.now());
        } catch (IllegalArgumentException invalid) {
            toast(invalid.getMessage());
            return true;
        }
        if(answer==null)return false;
        if(next==AVAILABILITY) {
            suggestedDays=answer.value;
            ask(next); // The count alone grants no permission to use a particular date.
        } else submit(answer);
        return true;
    }

    boolean canAssist(){
        return inlineQuestion() && !busy() || session!=null && !session.header().archived && session.draft()!=null
                && !session.draft().applied && "待确认".equals(session.header().status) && !busy();
    }
    private String assistKey(){
        if(inlineQuestion()){
            check(!vm.waiting() && session.dataset().equals(seen.dataset),"请等本地条件保存完成");
            return session.dataset()+"/"+session.id()+"/"+session.revision()+"/"+session.header().monday
                    +"/"+vm.inline.revision+"/"+LocalDate.now()+"/"+ZoneId.systemDefault();
        }
        topic.require(session);
        var p=planner();
        editable(p,session.draft());
        Draft d=topic.current(session.draft());
        p.current(d);
        check(d.consent==0 || vm.vault.enabled() && d.consent==vm.vault.version(),"本次授权已撤销");
        return session.id()+"/"+session.revision()+"/"+d.id+"/"+d.preview+"/"+topic.day+"/"
                +topic.entryId+"/"+topic.choices+"/"+topic.focusVersion;
    }
    boolean matchesAssist(String key){
        if(key==null || !canAssist())return false;
        try { return key.equals(assistKey()); }
        catch(IllegalArgumentException | IllegalStateException stale){ return false; }
    }
    void offerAssist(String text,AssistViewModel model,Consumer<AssistViewModel.Send> send){
        if(inlineQuestion()){
            String key=assistKey();
            String monday=session.header().monday;
            var form=session.header().inline;
            String step=switch(vm.inline.step(form)){
                case COUNT -> "目标天数"; case GOAL -> "目标"; case MINUTES -> "每次时长";
                case DAYS -> "可用星期"; case READY -> "核对条件";
            };
            String context="正在排课，周一为 "+monday+"。已知条件 "+form.known()+"。当前问题为"+step
                    +"。补充或更正条件用 WEEK，不能替用户推断星期，改周请提示重新选择。";
            model.open(monday);
            var protocol=new com.shilei.gym.coach.AssistProtocol(seen,monday,null,null,List.of(),text,context,false);
            send.accept(new AssistViewModel.Send(model.session,model.session.revision,id(),text,vm.vault.model(),false,protocol,key));
            return;
        }
        var p=planner();
        Draft d=topic.current(session.draft());
        String key=assistKey();
        int day=topic.day;
        var available=new ArrayList<Integer>();
        for(int i:d.selected)if(d.plans[i]!=null && !p.linked(i)
                && p.survey.get(AVAILABILITY).days.contains(i))available.add(i);
        check(!available.isEmpty(),"没有可编辑的训练日，请先核对本周安排");
        if(!available.contains(day) || topic.closed){
            if(available.size()==1 && day<0 && !topic.closed){
                topic.focus(available.get(0),null);
                offerAssist(text,model,send);
                return;
            }
            var menu=new CoachMenu(requireContext(),"选择本轮可调整的日期");
            for(int i:available)
                menu.option(DAYS[i]+" · "+d.plans[i].day,()->safely(()->{
                    check(matchesAssist(key),"草案已更新，请重新选择");
                    topic.focus(i,null);
                    offerAssist(text,model,send);
                }));
            if(sheet!=null)sheet.dismiss();
            sheet=menu;
            menu.show();
            return;
        }
        Plan plan=d.plans[day];
        List<Exercise> choices=new ArrayList<>();
        if(topic.choices!=null)for(String id:topic.choices.ids())choices.add(State.require(p.choices(d,day),id));
        model.open(plan.day);
        var protocol=new com.shilei.gym.coach.AssistProtocol(seen,plan.day,plan,topic.entryId,choices,text,"",false);
        send.accept(new AssistViewModel.Send(model.session,model.session.revision,com.shilei.gym.data.Models.id(),
                text,new com.shilei.gym.security.Vault(requireContext()).model(),false,protocol,key));
    }
    void receiveAssist(AssistViewModel.Result result){
        check(matchesAssist(result.send().weekKey()),"讨论目标已变化，请重新选择");
        long grant=result.send().session().scope.grant();
        check(vm.vault.enabled() && grant>0 && grant==vm.vault.version(),"本次授权已撤销");
        var decision=result.decision();
        if(inlineQuestion()){
            switch(decision.kind()){
                case WEEK -> vm.answerInline(session,decision,null,grant);
                case QUESTION,ANSWER,INFEASIBLE,CONVERT -> {
                    vm.inline.explanation=decision.kind()==AssistDecision.Kind.CONVERT
                            ? AssistSession.convert(decision.value(),decision.unit()):decision.text();
                    vm.inline.explanationGrant=grant;
                    vm.inline.revision++;
                    render();
                }
                default -> throw new IllegalArgumentException("请先补充本周排课条件");
            }
            return;
        }
        var protocol=result.send().protocol();
        var p=planner();
        Draft base=session.draft(), current=topic.current(base);
        int day=topic.day;
        editable(p,base);
        switch(decision.kind()){
            case SELECT -> {
                if(topic.choices==null)topic.focus(day,protocol.entryId(decision.ref()));
                else {
                    var c=topic.choices;
                    int choice=c.ids().indexOf(protocol.choiceId(decision.ref()))+1;
                    Draft next=WeekFollowUp.pick(p,current,c,choice);
                    next.consent=grant;
                    topic.stage(base,next,day,c.entryId());
                }
            }
            case EDIT, SHORTEN -> {
                Draft next=current;
                Set<String> keep=new HashSet<>();
                for(String ref:decision.keep())keep.add(protocol.entryId(ref));
                if(decision.minutes()>0 && keep.isEmpty() && next.plans[day].entries.size()>2){
                    keep.add(next.plans[day].entries.get(0).id);
                    keep.add(next.plans[day].entries.get(1).id);
                }
                for(var edit:decision.edits()){
                    String id=protocol.entryId(edit.ref());
                    keep.add(id);
                    var action=new WeekDraftEdit(p,next,day).new Action(id,null);
                    var old=action.original;
                    check(edit.reps()==null || !action.entry.timed,"计时动作不能改次数");
                    next=action.update(new Target(edit.sets()==null?old.sets():edit.sets(),old.grams(),
                            edit.reps()==null?old.min():edit.reps(),edit.reps()==null?old.max():edit.reps(),
                            edit.rest()==null?old.rest():edit.rest()));
                }
                if(decision.minutes()>0)next=WeekFollowUp.time(p,next,day,decision.minutes(),keep);
                p.validate(next);
                next.parentId=current.id;
                next.consent=grant;
                String focus=decision.edits().size()==1 ? protocol.entryId(decision.edits().get(0).ref())
                        :decision.edits().isEmpty()?topic.entryId:null;
                topic.stage(base,next,day,focus);
            }
            case PREVIOUS -> {
                Draft previous=topic.parent(session);
                new WeekDraftEdit(p,previous,day);
                Draft next=WeekPlanner.derive(current);
                next.plans[day]=WeekPlanner.derive(previous).plans[day];
                if(previous.minutes.containsKey(day))next.minutes.put(day,previous.minutes.get(day));
                else next.minutes.remove(day);
                p.validate(next);
                next.consent=grant;
                topic.stage(base,next,day,null);
            }
            case CONVERT -> topic.answer=AssistSession.convert(decision.value(),decision.unit());
            case ANSWER,QUESTION,INFEASIBLE -> topic.answer=decision.text();
            default -> throw new IllegalArgumentException("请先退出当前周草案，再开启新的任务");
        }
        topic.assistanceGrant=grant;
        expanded=false;
        render();
    }

    boolean adjust(String instruction) {
        if (session==null || session.header().archived) return false;
        if(inlineQuestion()){
            safely(()->{
                check(!vm.waiting(),"排课条件正在保存，请稍后再试");
                var fields=WeekInline.offline(instruction,vm.inline.step(session.header().inline),LocalDate.now());
                check(fields!=null,"请选择下方条件，或用天数、目标、分钟、星期直接回答");
                vm.answerInline(session,fields,null,0);
            });
            return true;
        }
        if (session.draft()==null)return replyToQuestion(instruction);
        if (session.draft().applied || !"待确认".equals(session.header().status)) return false;
        var request=WeekFollowUp.parse(instruction);
        if(request.kind()==WeekFollowUp.Kind.OTHER) return false;
        if(request.kind()==WeekFollowUp.Kind.CLOSE) { closeTopic(); return true; }
        if(topic.closed && request.day()<0 && request.kind()!=WeekFollowUp.Kind.SWAP)return false;
        safely(()->follow(request));
        return true;
    }

    private void closeTopic() {
        topic.clear();
        topic.bind(session);
        topic.closed=true;
        expanded=false;
        render();
    }

    private void follow(WeekFollowUp.Request request) {
        WeekPlanner p=planner();
        Draft base=session.draft();
        topic.require(session);
        editable(p,base);
        Draft d=topic.current(base);
        p.current(d);
        if(request.kind()==WeekFollowUp.Kind.SWAP) {
            if(conflicts().isEmpty()) {toast("请在计划页核对要交换的两天");return;}
            edit(EXISTING);
            return;
        }
        if(request.kind()==WeekFollowUp.Kind.PICK) {
            var pending=topic.waiting;
            if(pending==null)check(topic.choices!=null,"当前没有有效候选，请重新选择要替换的动作");
            else if(topic.day<0) {
                List<Integer> possible=new ArrayList<>();
                for(int i:d.selected)if(d.plans[i]!=null && !p.linked(i))possible.add(i);
                check(request.number()<=possible.size(),"请按列表中的序号选择日期");
                request=new WeekFollowUp.Request(pending.kind(),possible.get(request.number()-1),
                        pending.number(),pending.key(),pending.filter());
            } else request=new WeekFollowUp.Request(pending.kind(),topic.day,request.number(),"",pending.filter());
        }
        int day=request.day()>=0?request.day():topic.day;
        if(request.kind()==WeekFollowUp.Kind.WHY && day<0 && !request.key().contains("最后") && topic.proposed==null) {
            vm.explain(session,rationale(p,d));
            return;
        }
        if(day<0) {
            List<Integer> possible=new ArrayList<>();
            for(int i:d.selected)if(d.plans[i]!=null && !p.linked(i))possible.add(i);
            if(possible.size()==1)day=possible.get(0);
            else {
                check(!possible.isEmpty(),"没有可编辑的训练日");
                topic.question=request.kind()==WeekFollowUp.Kind.WHY?"想了解哪一天的安排？":"想调整哪一天？";
                topic.waiting=request;
                render();
                return;
            }
        }
        WeekDraftEdit editor=new WeekDraftEdit(p,d,day);
        String focused=day==topic.day?topic.entryId:null;
        switch(request.kind()) {
            case WHY -> {
                check(d.plans[day]!=null,"请指定当前草案里的训练日");
                var entries=d.plans[day].entries;
                if(day!=topic.day)topic.focus(day,null);
                topic.answer=DAYS[day]+" · "+session.survey().value(GOAL)+" · "+session.survey().value(STYLE)
                        +"\n"+describe(d.plans[day])+"\n预计 "+((p.seconds(d,day)+59)/60)+" 分钟，上限 "+p.limit(d,day)
                        +" 分钟。"+entries.get(entries.size()-1).name+" 排在最后。草案保留了顺序，没有记录排序理由。";
            }
            case DAY -> {
                if(topic.waiting!=null && topic.day<0) {
                    var q=topic.waiting;
                    topic.waiting=null;
                    follow(new WeekFollowUp.Request(q.kind(),day,q.number(),q.key(),q.filter()));
                    return;
                }
                check(topic.proposed==null,"请先更新或取消当前预览");
                topic.focus(day,null);
                editDay(p,d,day);
                return;
            }
            case INPUT -> {
                check(topic.proposed==null,"请先更新或取消当前预览");
                DraftInstruction proposal=DraftInstruction.parse(d.plans[day],request.key());
                if(proposal==null)editDay(p,d,day);
                else {
                    topic.focus(day,proposal.entryId());
                    editSuggested(p,d,day,proposal.entryId(),proposal.sets(),proposal.count(),proposal.rest());
                }
                return;
            }
            case TIME -> topic.stage(base,WeekFollowUp.time(p,d,day,request.number()),day,focused);
            case REPLACE -> {
                try {
                    var options=WeekFollowUp.choices(p,d,day,request,focused);
                    topic.focus(day,options.entryId());
                    topic.choices=options;
                } catch (IllegalArgumentException invalid) {
                    if(!"想换当天第几个动作？".equals(invalid.getMessage()))throw invalid;
                    topic.focus(day,null);
                    topic.waiting=request;
                    topic.question=invalid.getMessage();
                }
            }
            case PICK -> {
                var choices=topic.choices;
                check(choices!=null,"当前没有有效候选，请重新选择要替换的动作");
                topic.stage(base,WeekFollowUp.pick(p,d,choices,request.number()),choices.day(),choices.entryId());
            }
            case REPEAT -> {
                check(topic.day>=0,"请先指定要复用的修改");
                Draft next=WeekFollowUp.repeat(p,topic.parent(session),d,topic.day,day);
                topic.stage(base,next,day,null);
            }
            case PREVIOUS -> {
                Draft previous=topic.parent(session);
                new WeekDraftEdit(p,previous,day);
                Draft next=WeekPlanner.derive(d);
                next.plans[day]=WeekPlanner.derive(previous).plans[day];
                if(previous.minutes.containsKey(day))next.minutes.put(day,previous.minutes.get(day));
                else next.minutes.remove(day);
                p.validate(next);
                topic.stage(base,next,day,null);
            }
            case LESS -> {
                Plan plan=d.plans[day];
                check(plan!=null,"请先选择训练日");
                if(focused==null && plan.entries.size()==1)focused=plan.entries.get(0).id;
                check(focused!=null,"请先点日期选择要调整的动作");
                var action=editor.new Action(focused,null);
                var t=action.original;
                boolean weight=request.key().matches("再轻一点|重量");
                if(request.key().equals("再少一点") && t.grams()!=null) {
                    topic.focus(day,focused);
                    topic.question="想减重量还是组数？";
                    render();
                    return;
                }
                Integer grams=weight?action.step(t.grams(),-1):t.grams();
                check(!weight || t.grams()!=null && grams!=null,"没有可用的更轻档位");
                Draft next=action.update(new Target(weight?t.sets():t.sets()-1,grams,t.min(),t.max(),t.rest()));
                p.validate(next);
                topic.stage(base,next,day,focused);
            }
            default -> {return;}
        }
        expanded=false;
        render();
    }

    private String changes(WeekPlanner p,Draft base,Draft next) {
        StringJoiner result=new StringJoiner("\n\n");
        for(int i:topic.touched) {
            int old=p.limit(base,i),limit=p.limit(next,i);
            StringJoiner section=new StringJoiner("\n");
            section.add(DAYS[i]+" · "+(old==limit?"上限 "+limit:"上限 "+old+" → "+limit)+" 分钟");
            String[] before=describe(base.plans[i]).split("\n");
            String[] after=describe(next.plans[i]).split("\n");
            if(before.length!=after.length || base.plans[i]==null || next.plans[i]==null) {
                section.add("原安排\n"+describe(base.plans[i])+"\n调整后\n"+describe(next.plans[i]));
            } else for(int j=0;j<before.length;j++) {
                if(before[j].equals(after[j]))continue;
                section.add("第 "+(j+1)+" 项 · "+before[j]+"\n→ "+after[j]);
            }
            result.add(section.toString());
        }
        return result.toString();
    }

    private void discussionBar(Draft d, View card) {
        if(topic.closed || topicBar==null)return;
        topicBar.removeAllViews();
        topicBar.setVisibility(View.VISIBLE);
        String target=topic.day<0?"七日计划":DAYS[topic.day]+"训练";
        if(topic.entryId!=null && topic.day>=0){
            var plan=topic.current(d).plans[topic.day];
            if(plan!=null)for(int i=0;i<plan.entries.size();i++){
                Entry entry=plan.entries.get(i);
                if(entry.id.equals(topic.entryId))target=DAYS[topic.day]+"第 "+(i+1)+" 项 · "+entry.name;
            }
        }
        var label=ViewStyles.text(requireContext(),"正在讨论 · "+target
                +" · 第 "+d.preview+" 版",13,true,requireContext().getColor(R.color.v22_active));
        label.setMinHeight(dp(48));
        label.setOnClickListener(v->card.requestRectangleOnScreen(new android.graphics.Rect(0,0,card.getWidth(),dp(80)),true));
        topicBar.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        var close=new ImageButton(requireContext());
        close.setBackground(null);
        close.setImageResource(R.drawable.coach22_plus);
        close.setRotation(45);
        close.setContentDescription("结束本次讨论");
        close.setOnClickListener(v->closeTopic());
        topicBar.addView(close,dp(48),dp(48));
    }

    private void discussion(WeekPlanner p, Draft d, View card) {
        if(topic.closed || topicBar==null)return;
        discussionBar(d,card);
        if(topic.answer!=null)info(topic.answer);
        if(topic.question!=null) {
            info(topic.question);
            if(topic.waiting==null) {
                for(String key:List.of("重量","组数"))button(key,false,()->adjust(key));
            } else if(topic.day<0) {
                for(int i:d.selected)if(d.plans[i]!=null && !p.linked(i))button(DAYS[i],false,()->adjust(DAYS[i]));
            } else {
                int n=0;
                for(Entry e:topic.current(d).plans[topic.day].entries) {
                    int index=++n;
                    button("第 "+index+" 项 · "+e.name,false,()->adjust("第"+index+"个"));
                }
            }
        } else if(topic.choices!=null) {
            var choices=topic.choices;
            Draft working=topic.current(d);
            Entry old=State.require(working.plans[choices.day()].entries,choices.entryId());
            info("替换 "+DAYS[choices.day()]+"第 "+(working.plans[choices.day()].entries.indexOf(old)+1)
                    +" 项 · "+old.name+"\n点选动作，或回复「第一个」。");
            binding.content.getChildAt(binding.content.getChildCount()-1).setTag(choices);
            var library=p.choices(working,choices.day());
            int i=0;
            for(String id:choices.ids()) {
                Exercise e=State.require(library,id);
                int index=++i;
                button("候选 "+index+" · "+e.name+" · "+e.equipment,false,()->safely(()->{
                    check(choices==topic.choices && session.draft()==d,"候选已更新，请重新选择");
                    adjust("第"+index+"个");
                }));
            }
        }
        if(topic.proposed!=null) {
            Draft shown=topic.proposed;
            info("修改预览 · 仅调整草案\n"+changes(p,d,shown));
            if(topic.choices==null && topic.question==null) {
                button("更新草案",true,()->safely(()->{
                    editable(p,d);
                    check(topic.proposed==shown,"请重新核对草案");
                    Draft next=topic.confirmation(session,p);
                    check(next.consent==0 || vm.vault.enabled() && vm.vault.version()==next.consent,"本次授权已撤销");
                    topic.saving(next,topic.day);
                    String changed=names(topic.touched);
                    expanded=false;
                    vm.save(session,p,next,"已更新草案 · "+changed+" · 仅本周生效，尚未写入正式计划。");
                }));
            }
        }
        if(topic.pending()){
            button("取消本次修改",false,()->{
                topic.clear();
                topic.bind(session);
                render();
            });
        }
    }
    public WeekFragment() { super(R.string.weekly); }

    @Override public void onViewCreated(@NonNull View view, Bundle saved) {
        // The old navigation destination forwards to CoachFragment without owning a second session.
        if(host()==null)return;
        vm = new ViewModelProvider(this).get(WeekViewModel.class);
        topic = new ViewModelProvider(this).get(WeekTopic.class);
        topicBar = new LinearLayout(requireContext());
        topicBar.setBackground(ViewStyles.round(requireContext(),18,requireContext().getColor(R.color.blue_panel)));
        topicBar.setVisibility(View.GONE);
        var barParams = new LinearLayout.LayoutParams(-1,-2);
        barParams.setMargins(dp(14),0,dp(14),dp(5));
        binding.getRoot().addView(topicBar,barParams);
        latest=ViewStyles.text(requireContext(),"回到最新 ↓",14,true,requireContext().getColor(R.color.v22_active));
        latest.setGravity(Gravity.CENTER);
        latest.setMinHeight(dp(48));
        latest.setVisibility(View.GONE);
        latest.setOnClickListener(button->{
            vm.reading=null;
            latest.setVisibility(View.GONE);
            ((View)binding.content.getParent()).scrollTo(0,binding.content.getHeight());
        });
        binding.getRoot().addView(latest,-1,-2);
        binding.bar.setVisibility(View.GONE);
        int margin=dp(getResources().getConfiguration().screenWidthDp<=360?10:15);
        binding.content.setPadding(margin,0,margin,dp(10));
        if(saved!=null) {
            autoQuestion=saved.getBoolean("question",false);
            expanded=saved.getBoolean("expanded");
        }
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new OnBackPressedCallback(true) {
                    @Override public void handleOnBackPressed() { back(); }
                });
        gym.state().observe(getViewLifecycleOwner(), s -> {
            if(seen==null && saved==null) vm.target(s.dataset,requireArguments().getString("sessionId"));
            seen = s;
            vm.attach(s);
        });
        vm.screen.observe(getViewLifecycleOwner(), this::displayScreen);
    }
    private void rememberReading(){
        if(session==null || binding==null || details || busy() || binding.content.getHeight()==0)return;
        View scroll=(View)binding.content.getParent();
        if(inlineQuestion()){
            vm.inline.scroll=scroll.getScrollY();
            return;
        }
        if(scroll.getHeight()<=0)return;
        boolean reading=binding.content.getHeight()-scroll.getScrollY()-scroll.getHeight()>dp(56);
        vm.reading=reading?new WeekViewModel.Reading(session.dataset(),session.id(),session.revision(),scroll.getScrollY()):null;
    }
    private void displayScreen(WeekViewModel.Screen value) {
        if(seen==null || binding==null)return;
        rememberReading();
        boolean answered = session!=null && value.current()!=null && session.id().equals(value.current().id())
                && value.current().header().answers>session.header().answers;
        if (answered || (sheet!=null && sheet.isShowing() && panelQuestion && !editing)) autoQuestion=true;
        screen = value;
        session = value.current();
        details=false;
        if(inlineQuestion())vm.inline.bind(session,seen,LocalDate.now(),vm.vault.enabled()?vm.vault.version():-1);
        topic.bind(session);
        vm.remember(session);
        host().weekChanged(session,value.busy());
        if(session==null) { host().history(); return; }
        prefillQuestion();
        editing = false;
        if (value.applied()) gym.refresh();
        render();
    }
    @Override public void onResume() {
        super.onResume();
        if(host()==null) {
            requireView().post(()->{
                if(!isResumed() || binding==null)return;
                var nav=NavHostFragment.findNavController(this);
                if(nav.getCurrentDestination()==null || nav.getCurrentDestination().getId()!=R.id.weekly)return;
                Bundle args=getArguments();
                String id=args==null?null:args.getString("sessionId");
                String day=args==null?null:args.getString("dayOrMonday");
                String draft=args==null?null:args.getString("draftId");
                nav.popBackStack();
                Hub.coach(this,id==null && day==null?"history":"week",day,id,null,draft);
            });
            return;
        }
        if(topic!=null && topic.assistanceGrant!=0 &&
                (!vm.vault.enabled() || topic.assistanceGrant!=vm.vault.version())){
            topic.clear();
            topic.bind(session);
            if(session!=null)render();
        }
        if(inlineQuestion()){
            vm.inline.bind(session,seen,LocalDate.now(),vm.vault.enabled()?vm.vault.version():-1);
            if(sheet==null || !sheet.isShowing())render();
        } else if (session != null && !screen.busy() && (sheet == null || !sheet.isShowing())) vm.open(session.id());
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("question",sheet!=null && sheet.isShowing() && panelQuestion);
        out.putBoolean("expanded",expanded);
    }
    @Override protected void back() {
        if(sheet!=null) sheet.dismiss();
        else if(details) { details=false;render(); }
        else super.back();
    }
    @Override public void onDestroyView() {
        rememberReading();
        latest=null;
        inlineGeneration++;
        topicBar=null;
        if (sheet!=null) sheet.dismiss();
        if (datePicker != null) datePicker.dismiss();
        datePicker = null;
        session = null;
        screen = null;
        seen = null;
        super.onDestroyView();
    }
    private void info(String message) {
        TextView t = text(message);
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        android.graphics.drawable.GradientDrawable card = new android.graphics.drawable.GradientDrawable();
        card.setColor(com.google.android.material.color.MaterialColors.getColor(t,
                com.google.android.material.R.attr.colorSecondaryContainer));
        card.setCornerRadius(dp(16));
        t.setBackground(card);
        t.setTextColor(com.google.android.material.color.MaterialColors.getColor(t,
                com.google.android.material.R.attr.colorOnSecondaryContainer));
    }
    private void safely(Runnable action) {
        try { action.run(); }
        catch (RuntimeException error) {
            String message = error.getMessage();
            toast(message != null && message.matches("[\\p{IsHan}0-9].{0,100}") ? message : "请检查输入和日期");
        }
    }
    private void render() {
        if (binding == null || screen == null || seen == null) return;
        inlineGeneration++;
        if(topicBar!=null)topicBar.setVisibility(View.GONE);
        if(latest!=null)latest.setVisibility(View.GONE);
        if(sheet!=null) {
            var previous=sheet;
            sheet=null;
            previous.dismiss();
        }
        binding.content.removeAllViews();
        ((View) binding.content.getParent()).scrollTo(0, 0);
        if (!screen.message().isEmpty()) info(screen.message());
        if (screen.busy()) {
            heading("正在生成七日草案");
            text("不会自动重试。取消后不采用迟到的结果。");
            button("取消本次请求", false, vm::cancel);
            return;
        }
        if (session == null) return;
        if (!session.dataset().equals(seen.dataset)) { vm.open(null); return; }
        WeekSessions.Header h = session.header();
        if (h.appliedAt>0 && h.current==null) {
            heading("✓ 已导入");
            text(h.receipt);
            info("相关记录或权限已更改。原证据已清理，已导入的安排保留。");
            button("查看计划",true,()->Hub.plan(this,h.firstWrittenDay));
            conditions();
            return;
        }
        if (details || h.archived) { conditions(); return; }
        var trace=vm.trace;
        if(trace!=null && trace.dataset().equals(seen.dataset) && trace.session().equals(session.id())
                && trace.consent()==vm.vault.version() && vm.vault.enabled()
                && (session.draft()==null || trace.run().equals(session.draft().runId)))
            progress(trace.status(),trace.detail());
        if(inlineQuestion()){ inlineConversation(); return; }
        conversation();
    }
    private boolean panelQuestion;
    private void progress(String label,String detail){
        var toggle=text(getString(vm.traceExpanded?R.string.coach_process_open:R.string.coach_process_closed,label));
        toggle.setMinHeight(dp(48));
        toggle.setTextSize(13);
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setTextColor(requireContext().getColor(R.color.v22_active));
        var body=text(detail);
        body.setVisibility(vm.traceExpanded?View.VISIBLE:View.GONE);
        body.setTextSize(14);
        body.setTextColor(requireContext().getColor(R.color.muted));
        toggle.setOnClickListener(v->{
            vm.traceExpanded=body.getVisibility()!=View.VISIBLE;
            body.setVisibility(vm.traceExpanded?View.VISIBLE:View.GONE);
            toggle.setText(getString(vm.traceExpanded?R.string.coach_process_open:R.string.coach_process_closed,label));
        });
    }

    private void inlineConversation(){
        var owner=session;
        var form=owner.header().inline;
        var memory=vm.inline;
        int generation=inlineGeneration;
        var today=LocalDate.now();
        java.util.function.BooleanSupplier valid=()->binding!=null && owner==session
                && generation==inlineGeneration && inlineQuestion() && !vm.waiting() && !busy()
                && today.equals(LocalDate.now()) && owner.dataset().equals(seen.dataset);
        Consumer<Step> change=step->{
            if(!valid.getAsBoolean())return;
            if(step==null && memory.editing==Step.DAYS && form.next()==Step.READY){
                memory.picked.clear();
                memory.picked.addAll(form.days);
                memory.bind(owner,seen,today,vm.vault.enabled()?vm.vault.version():-1);
            }
            memory.edit(step);
            render();
        };
        Runnable all=()->openPanel("已知条件",false,()->{
            text(owner.header().monday+" 至 "+owner.survey().date(6));
            button("目标天数 · "+(form.target.isEmpty()?"待选":form.target+" 天"),false,()->change.accept(Step.COUNT));
            if(!form.target.isEmpty())button("训练目标 · "+(form.goal.isEmpty()?"待选":form.goal),false,()->change.accept(Step.GOAL));
            if(!form.goal.isEmpty() && !form.target.isEmpty()){
                button("修改每次时长",false,()->change.accept(Step.MINUTES));
                if(form.minutes>0)button("修改方便训练的日期",false,()->change.accept(Step.DAYS));
            }
            text("可用日只说明有空，必练日、各日场地与器械、动作排除及原安排可在完整问卷中核对。");
            button("查看全部条件",true,()->{if(valid.getAsBoolean())vm.advanced(owner);});
        });
        Runnable custom=()->openPanel("每次不一样",false,()->{
            text("填写有空的日期和可用分钟。留空的日期不会列入可用日。");
            Map<Integer,EditText> inputs=new TreeMap<>();
            for(int i=0;i<7;i++){
                if(WeekPlanner.locked(seen,owner.survey().date(i).toString(),today))continue;
                String initial=form.days.contains(i) && form.minutes>0
                        ? form.overrides.getOrDefault(i,String.valueOf(form.minutes)):"";
                inputs.put(i,field(day(i)+" · 分钟",initial,InputType.TYPE_CLASS_NUMBER));
            }
            pin(button("确认分日时长与可用日",true,()->safely(()->{
                if(!valid.getAsBoolean())return;
                Map<Integer,String> values=new TreeMap<>();
                inputs.forEach((i,item)->{
                    if(item.length()>0)values.put(i,String.valueOf(com.shilei.gym.agent.WeekSurvey.number(item.getText().toString(),300)));
                });
                check(values.size()>=Integer.parseInt(form.target),"请为足够的可用日填写时长，或修改目标天数");
                var fields=WeekInline.fields("","",Integer.parseInt(values.values().iterator().next()),values.keySet());
                vm.answerInline(owner,fields,values,0);
            })));
        });
        Runnable ready=()->{
            Key missing=owner.survey().next(!conflicts().isEmpty());
            if(vm.trace==null)progress("本机 · 已核对排课条件",form.known()+"\n"
                    +"经验暂选不确定，按本机可用器械与既有排除项安排。尚未发送或写入正式计划。");
            if(missing==null){
                button("核对条件与排课方式",true,()->{
                    if(valid.getAsBoolean())openPanel("发送前核对",false,this::review);
                });
            }else button(missing==EXISTING?"核对已有安排":"补充"+missing.prompt,true,()->{
                if(valid.getAsBoolean())ask(missing);
            });
        };
        var ui=new WeekInlineUi(binding.content,owner,seen,memory,valid,fields->{
            inlineGeneration++;
            vm.answerInline(owner,fields,fields.minutes()>0?Map.of():null,0);
        },change);
        ui.draw(custom,all,ready);
        View scroll=(View)binding.content.getParent();
        int previous=memory.scroll;
        scroll.post(()->{
            if(binding==null || generation!=inlineGeneration || session!=owner)return;
            scroll.scrollTo(0,previous<0?binding.content.getHeight():previous);
        });
    }
    private void conversation() {
        var h=session.header();
        var d=session.draft();
        boolean readOnly="已应用".equals(h.status)||"已拒绝".equals(h.status);
        ChatCards chat=new ChatCards(binding.content);
        TextView link=text("查看条件与会话记录  ›");
        link.setTextColor(requireContext().getColor(R.color.pine));
        link.setTextSize(13);
        link.setGravity(Gravity.CENTER);
        link.setMinHeight(dp(48));
        link.setOnClickListener(v->{ details=true; render(); });
        for(Answer a:session.survey().all()) {
            chat.message(a.key.prompt,false);
            TextView answer=chat.message(summary(a)+(readOnly?"":"   ›"),true);
            if(!readOnly) {
                answer.setContentDescription("修改 · "+summary(a));
                answer.setMinHeight(dp(48));
                answer.setGravity(Gravity.CENTER_VERTICAL);
                answer.setOnClickListener(v->edit(a.key));
            }
        }
        Key next=session.survey().next(!conflicts().isEmpty());
        if(!session.messages().isEmpty()) {
            var m=session.messages().get(session.messages().size()-1);
            // Old saved questions may use earlier wording. Render the current question only once.
            boolean sameQuestion=next!=null && (next.prompt.equals(m.text())
                    || (h.question==next && "教练".equals(m.role()) && m.text().endsWith("？")));
            if(!"我".equals(m.role()) && !sameQuestion)chat.message(m.text(),false);
        }
        if("已拒绝".equals(h.status)) {
            chat.message("已拒绝，原安排未修改。",false);
            button("沿用并检查",false,()->vm.reuse(session));
        } else if(d!=null && d.applied) {
            weekCard(chat,d,null);
        } else if(next!=null) {
            chat.message(next.prompt,false);
            button("选择答案 · "+(next.ordinal()+1)+" / "+(conflicts().isEmpty()?8:9),true,()->ask(next));
            if(next==GOAL && !acceptedGoal && session.id().equals(seedSession) && session.dataset().equals(seedDataset)
                    && session.header().question==GOAL && "答题".equals(h.status)) {
                String goal=WeekSurveyReply.seed(seedCommand,session.survey()).goal();
                if(goal!=null) {
                    acceptedGoal=true;
                    var shown=session;
                    binding.content.post(()->{
                        if(binding!=null && isResumed() && session==shown && seen!=null
                                && session.dataset().equals(seen.dataset) && host()!=null
                                && Objects.equals(seedCommand,host().initialCommand())
                                && (sheet==null || !sheet.isShowing()))replyToQuestion(goal);
                    });
                    return;
                }
            }
            if(autoQuestion) {
                autoQuestion=false;
                ask(next);
            }
        } else if(d==null) {
            chat.message("条件已收齐，点蓝色答案可修改。核对后可以选择手动排课或请求云端。",false);
            button("核对条件与排课方式",true,()->openPanel("发送前核对",false,this::review));
        } else {
            try {
                WeekPlanner p=planner();
                p.current(d);
                weekCard(chat,d,p);
                if(expanded && !topic.pending()) openPanel("核对导入范围",false,()->preview(d));
            } catch(IllegalArgumentException | IllegalStateException error) {
                info("日期、来源或约束已变化，旧草案只能查看。");
                if(vm.canRecheck(session) && !topic.pending()){
                    var displayed=session;
                    button("本机重新核对原草案",true,()->{
                        if(session==displayed && binding!=null && !busy())vm.recheck(displayed);
                    });
                }
                button("返回核对",true,()->vm.review(session));
            }
        }
        View scroll=(View)binding.content.getParent();
        var content=binding.content;
        View options=topic.choices==null?null:content.findViewWithTag(topic.choices);
        var owner=session;
        var reading=vm.reading;
        int generation=inlineGeneration;
        scroll.post(()->{
            if(binding==null || binding.content!=content || owner!=session || generation!=inlineGeneration)return;
            if(options!=null && options.getParent()==content)scroll.scrollTo(0,Math.max(0,options.getTop()-dp(6)));
            else if(reading!=null && reading.dataset().equals(owner.dataset()) && reading.session().equals(owner.id())){
                scroll.scrollTo(0,reading.offset());
                if(owner.revision()!=reading.revision())latest.setVisibility(View.VISIBLE);
            }
            else scroll.scrollTo(0,content.getHeight());
        });
    }
    private void weekCard(ChatCards chat,Draft draft,WeekPlanner planner) {
        var shown=session;
        LocalDate monday=LocalDate.parse(draft.monday);
        LocalDate thisWeek=LocalDate.now().with(DayOfWeek.MONDAY);
        String prefix=monday.equals(thisWeek)?"本周":monday.equals(thisWeek.plusWeeks(1))?"下周":"本次";
        int count=0,groups=0,minutes=0,replace=0,moved=0,exercises=0;
        String[] names=new String[7];
        StringJoiner summary=new StringJoiner(" · ");
        for(int i:draft.selected) {
            var plan=draft.plans[i];
            if(planner!=null) {
                if(planner.moves.containsKey(i))moved++;
                if(seen.plan(planner.day(i))!=null || WeekPlanner.rest(seen,planner.day(i))) replace++;
            }
            if(plan==null)continue;
            count++;
            exercises+=plan.entries.size();
            names[i]=plan.title!=null && !plan.title.isBlank() && !"周计划".equals(plan.title)
                    ?plan.title:plan.entries.isEmpty()?"待补动作":plan.entries.get(0).name;
            summary.add(DAYS[i]+" "+names[i]+(plan.entries.size()>1?"等":""));
            groups+=TrainingStats.plannedGroups(plan);
            if(planner!=null)minutes+=(planner.seconds(draft,i)+59)/60;
        }
        var card=chat.card(R.drawable.tab_week,"七日训练计划 · 第 "+draft.preview+" 版",
                draft.applied?"✓ 已导入":"待确认",draft.applied,false);
        var fmt=java.time.format.DateTimeFormatter.ofPattern("M 月 d 日");
        chat.title(card,count>0?prefix+"练 "+count+" 天":"本次安排休息",
                fmt.format(monday)+" – "+fmt.format(monday.plusDays(6))+" · "+groups+" 个工作组");
        chat.dates(card,monday,names,i->openPanel(DAYS[i]+" · "+monday.plusDays(i),false,()->{
            if(!draft.selected.contains(i))text("保留原安排");
            else text(describe(draft.plans[i]));
            if(planner!=null && !draft.applied && !topic.pending() && draft.selected.contains(i) && !planner.linked(i)
                    && session.survey().get(AVAILABILITY).days.contains(i)) {
                topic.focus(i,null);
                discussionBar(draft,card);
                button("编辑当天动作",false,()->editDay(planner,draft,i));
            }
        }));
        if(summary.length()>0)chat.detail(card,summary.toString());
        Runnable details=()->openPanel(draft.applied?"导入时的安排":"七日计划明细",false,()->preview(draft));
        if(draft.applied) {
            chat.actions(card,"查看全部",details,"查看计划",false,()->Hub.plan(this,
                    monday.plusDays(Collections.min(draft.selected)).toString()));
            String receipt=draft.receipt==null?"已写入 "+draft.selected.size()+" 天":draft.receipt;
            if(draft.appliedAt>0)receipt+="\n"+Instant.ofEpochMilli(draft.appliedAt).atZone(ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            chat.message(receipt,false);
            return;
        }
        int rest=draft.selected.size()-count;
        boolean fast=count>0 && replace==0 && rest==0 && moved==0 && planner.locked.isEmpty()
                && planner.target==draft.target && draft.target==count;
        if(fast) {
            try {planner.validate(draft);}
            catch(IllegalArgumentException | IllegalStateException invalid) {fast=false;}
        }
        chat.detail(card,exercises+" 项动作 · 约 "+minutes+" 分钟 · 目标 "+draft.target+" 天");
        if(topic.pending()) {
            chat.detail(card,"当前有待核对的修改，更新或取消后可导入。");
            discussion(planner,draft,card);
            return;
        }
        if(fast) {
            chat.actions(card,"查看全部",details,"一键导入 "+count+" 天",true,()->safely(()->{
                check(shown==session && planner.state==seen,"请重新核对草案");
                check(!topic.pending(),"请先核对或取消本次修改");
                editable(planner,draft);
                planner.validate(draft);
                vm.confirm(shown);
            }));
        } else {
            chat.detail(card,"替换 "+(replace-moved)+" · 休息 "+rest+" · 移动 "+moved+" · 锁定 "+planner.locked.size());
            chat.actions(card,"查看全部",details,"核对并导入",true,
                    ()->openPanel("核对导入范围",false,()->preview(draft)));
        }
        discussion(planner,draft,card);
    }
    private void ask(Key key) {
        openPanel("问题 "+(key.ordinal()+1)+" / "+(conflicts().isEmpty()?8:9),true,()->question(key));
    }
    @Override protected <T extends View> T add(T child) {
        if(panel==null)return super.add(child);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(10);
        panel.addView(child,params);
        return child;
    }
    private void pin(View button) {
        panel.removeView(button);
        sheet.pin(button);
    }
    private Runnable selectionButton(Collection<CheckBox> boxes, Collection<String> exercises, Runnable submit) {
        MaterialButton save = button("", true, submit);
        pin(save);
        Runnable update = () -> {
            int count = exercises.size();
            for (CheckBox box : boxes) if (box.isChecked()) count++;
            save.setText(getString(R.string.coach22_selected, count));
        };
        for (CheckBox box : boxes) box.setOnCheckedChangeListener((v, checked) -> update.run());
        update.run();
        return update;
    }
    private void openPanel(String title,boolean question,Runnable build) {
        if(!isAdded() || binding==null)return;
        if(sheet!=null)sheet.dismiss();
        var dialog=new CoachMenu(requireContext(),title);
        sheet=dialog;
        panelQuestion=question;
        expanded=!question && session.draft()!=null && !session.draft().applied;
        panel=dialog.body();
        try {
            build.run();
        } finally {panel=null;}
        dialog.setOnDismissListener(d->{if(sheet==dialog){sheet=null;expanded=false;}});
        dialog.show();
    }
    private Set<Integer> conflicts() {
        return WeekPlanner.conflicts(seen, session.survey(), LocalDate.now());
    }
    private WeekPlanner planner() {
        return new WeekPlanner(seen, session.survey(), WeekViewModel.deviceClock());
    }
    private String day(int i) { return DAYS[i] + " · " + session.survey().date(i); }
    private void edit(Key key) {
        details=false;
        editing=true;
        ask(key);
    }

    private void conditions() {
        WeekSessions.Header h = session.header();
        heading((h.archived ? "已归档 · " : "") + h.status);
        if (!h.archived && !(h.appliedAt>0 && h.current==null)) button("返回会话", true, this::back);
        for (Key key : Key.values()) {
            Answer a = session.survey().get(key);
            if (a == null) continue;
            text(key.prompt);
            if (h.archived || "已应用".equals(h.status) || "已拒绝".equals(h.status)) info(summary(a));
            else button("修改 · " + summary(a), false, () -> edit(key));
        }
        button("沿用并检查 · 另排下周", false, () -> confirm("新建下周会话？",
                "沿用目标、经验、星期选择与时长。请重新核对器械、分化、排除项和已有安排。", "新建",
                () -> vm.reuse(session)));
        heading("最近消息");
        text("会话内容约 " + ((session.bytes() + 1023) / 1024) + " KiB，保存在本机。");
        if (session.before() > 0) button("更早的消息", false, () -> earlier(session, session.before()));
        for (WeekSessions.Message entry : session.messages()) text(entry.role() + "  ·  " + entry.text());
        for (Draft d : session.versions()) button("预览 " + d.preview + (d.applied ? " · 已应用" :
                d.id.equals(h.current) ? " · 当前" : " · 已替代"), false, () -> {
            StringBuilder body = new StringBuilder();
            for (int i = 0; i < 7; i++) body.append(DAYS[i]).append("  ").append(d.selected.contains(i)
                    ? describe(d.plans[i]) : "保留原安排").append("\n");
            showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle(d.monday + " · 只读")
                    .setMessage(body.toString()).setPositiveButton("关闭", null));
        });
        if (!h.archived) {
            EditText title = field("会话名称", h.title, InputType.TYPE_CLASS_TEXT);
            button("保存名称", false, () -> vm.rename(session, title.getText().toString()));
        }
        button(h.archived ? "恢复会话" : "归档为只读", false, () -> vm.archive(session));
        button("删除此会话", false, () -> confirm("删除此会话和 " + session.versions().size() + " 份草案？",
                "将清除本会话答案与消息，保留已确认的计划和偏好。", "删除", () -> vm.delete(session)));
        button("返回会话列表", false, host()::history);
    }
    private void earlier(WeekSessions.View source, long before) {
        long permission = vm.vault.version();
        vm.earlier(source, before).observe(getViewLifecycleOwner(), result -> {
            if (source != session || permission != vm.vault.version() || result == null) {
                toast("会话已变化，请重新查看");
                return;
            }
            StringBuilder messages = new StringBuilder();
            for (WeekSessions.Message m : result.messages())
                messages.append(m.role()).append(" · ").append(m.text()).append("\n\n");
            var dialog = new MaterialAlertDialogBuilder(requireContext()).setTitle("会话记录")
                    .setMessage(messages).setNegativeButton("关闭", null);
            if (result.before() > 0) dialog.setPositiveButton("更早", (d, i) -> earlier(source, result.before()));
            showDialog(dialog);
        });
    }
    private static String names(Collection<Integer> days) {
        StringJoiner out = new StringJoiner("、");
        for (int i : days) out.add(DAYS[i]);
        return out.toString();
    }
    private String summary(Answer a) {
        String value = switch (a.key) {
            case WEEK -> a.value + " 至 " + LocalDate.parse(a.value).plusDays(6);
            case AVAILABILITY -> a.value + " 天 · " + names(a.days)
                    + (a.required.isEmpty() ? "" : " · 必练 " + names(a.required));
            case DURATION -> a.value + " 分钟";
            case EQUIPMENT -> String.join("、", a.items);
            case EXCLUSIONS -> {
                Map<String,String> labels = new HashMap<>();
                for (Exercise e : Training.exercises(new State())) labels.put(e.id, e.name);
                StringJoiner list = new StringJoiner("、");
                for (String item : a.items) list.add(labels.getOrDefault(item, item));
                yield a.items.isEmpty() ? "不排除" : "排除 " + list;
            }
            case EXISTING -> a.days.isEmpty() ? "全部保留" : "允许调整 " + names(a.days);
            default -> a.value;
        };
        for (Map.Entry<Integer,String> override : a.overrides.entrySet()) {
            String detail = override.getValue();
            if (a.key == EXISTING) detail = "移至" + DAYS[Integer.parseInt(detail)];
            if (a.key == EQUIPMENT) detail = WeekVenues.name(seen, detail);
            value += "\n" + DAYS[override.getKey()] + " · " + detail;
        }
        return value;
    }
    private void submit(Answer answer) {
        vm.answer(session, answer, answer.key == EQUIPMENT
                ? "已核对器械与每日场地 · " + String.join("、", answer.items) : summary(answer));
    }

    private void preferences(Key key) {
        Map<String,Set<Integer>> hints = new LinkedHashMap<>();
        Map<String,String> namesById = new HashMap<>();
        if (key==EXCLUSIONS) for (Exercise exercise : Training.exercises(new State()))
            namesById.put(exercise.id,exercise.name);
        for (int i = 0; i < 7; i++) {
            CoachTask scope = new CoachTask();
            scope.day = session.survey().date(i).toString();
            for (Preference p : scope.preferences(seen)) {
                String label;
                if (key == GOAL && "goal".equals(p.key) && GOAL.choices.contains(p.value)) label = p.value;
                else if (key==EQUIPMENT && "equipment".equals(p.key)) label="优先使用"+p.value;
                else if (key==EXCLUSIONS && ("exclude/"+p.value).equals(p.key) && namesById.containsKey(p.value))
                    label="排除"+namesById.get(p.value);
                else if (key == EQUIPMENT && "venue".equals(p.key))
                    label = WeekVenues.name(seen, WeekVenues.PREFIX + p.value);
                else continue;
                hints.computeIfAbsent(label, ignored -> new TreeSet<>()).add(i);
            }
        }
        hints.forEach((label, days) -> info("长期偏好 · " + names(days) + " · " + label
                + (key==EXCLUSIONS?"\n这是排课的强约束。本次选择「没有排除项」仍会保留已生效的排除。":"\n仅供参考，请自行选择。")));
    }

    private void question(Key key) {
        TextView title=heading(key.prompt);
        title.setPadding(0,0,0,0);
        title.setTextColor(requireContext().getColor(R.color.ink));
        TextView hint=text(switch(key) {
            case WEEK -> "选好日期后，再按你的时间安排训练。";
            case GOAL -> "先选最重要的一项，之后可以再改。";
            case EXPERIENCE -> "按最近的状态选，停练后回来也算重新开始。";
            case AVAILABILITY -> "有空的日子可以多选，确定要练的那天勾选「必练」。";
            case DURATION -> "先定每次的上限。某天时间少，可以单独填。";
            case EQUIPMENT -> "勾选能用的器械，在家练也可以只选徒手。";
            case STYLE -> "不确定怎么分？可以选「请教练安排」。";
            case EXCLUSIONS -> "不想做的动作和不想用的器械都能排除，无需说明原因。";
            case EXISTING -> "默认保留原计划。换日时需要一起核对两天。";
        });
        hint.setTextSize(13);
        hint.setTextColor(requireContext().getColor(R.color.muted));
        Answer old = session.survey().get(key);
        var defaults=new ViewModelProvider(host()).get(ChatViewModel.class).hints(session);
        var guided=session.header().inline;
        if (old != null) info("原答案  " + summary(old));
        if (key == GOAL || key == EQUIPMENT || key == EXCLUSIONS) preferences(key);
        switch (key) {
            case WEEK -> {
                LocalDate monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                text("按周一至周日排课 · " + ZoneId.systemDefault().getId());
                button("下周 · " + monday.plusDays(7) + " 至 " + monday.plusDays(13), true,
                        () -> submit(new Answer(key, monday.plusWeeks(1).toString())));
                button("本周剩余 · 至 " + monday.plusDays(6), false, () -> submit(new Answer(key, monday.toString())));
                button("选择未来周", false, () -> {
                    datePicker = new DatePickerDialog(requireContext(), (v, y, m, day) ->
                            submit(new Answer(key, LocalDate.of(y, m + 1, day)
                                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString())),
                            monday.getYear(), monday.getMonthValue()-1, monday.getDayOfMonth());
                    datePicker.getDatePicker().setMinDate(System.currentTimeMillis());
                    datePicker.show();
                });
            }
            case AVAILABILITY -> {
                String targetDays=old!=null?old.value:suggestedDays!=null?suggestedDays:
                        guided!=null && !guided.target.isEmpty()?guided.target:
                        defaults!=null && !defaults.target().isEmpty()?defaults.target():"4";
                EditText target = field("目标天数 · 1–7", targetDays, InputType.TYPE_CLASS_NUMBER);
                text("已练和保留的训练日都算在目标天数里。");
                List<CheckBox> days = new ArrayList<>(), must = new ArrayList<>();
                for (int i = 0; i < 7; i++) {
                    boolean locked = WeekPlanner.locked(seen, session.survey().date(i).toString(), LocalDate.now());
                    LinearLayout row = add(new LinearLayout(requireContext()));
                    boolean selected=old!=null ? old.days.contains(i) : guided!=null?guided.days.contains(i):
                            defaults==null || defaults.days().isEmpty()
                            || defaults.days().contains(String.valueOf(i+1));
                    CheckBox day = checkbox(day(i) + (locked ? " 已锁定" : ""), !locked && selected);
                    CheckBox required = checkbox("必练", !locked && old != null && old.required.contains(i));
                    day.setEnabled(!locked);
                    required.setEnabled(!locked);
                    row.addView(day, new LinearLayout.LayoutParams(0, -2, 1));
                    row.addView(required);
                    days.add(day);
                    must.add(required);
                }
                selectionButton(days, List.of(), () -> {
                    Answer a = new Answer(key, target.getText().toString());
                    for (int i = 0; i < 7; i++) {
                        if (days.get(i).isChecked()) a.days.add(i);
                        if (must.get(i).isChecked()) a.required.add(i);
                    }
                    submit(a);
                });
            }
            case DURATION -> {
                String duration=old!=null?old.value:guided!=null && guided.minutes>0?String.valueOf(guided.minutes):
                        defaults!=null && defaults.minutes()>0
                        ? String.valueOf(defaults.minutes()):"45";
                EditText minutes = field("分钟 · 1–300", duration, InputType.TYPE_CLASS_NUMBER);
                for (int n : new int[] {30, 45, 60, 90})
                    button(n + " 分钟", false, () -> minutes.setText(String.valueOf(n)));
                text("每天的时间可留空。如已设置长期上限，按更短的时间排课。");
                Map<Integer,EditText> inputs = new TreeMap<>();
                for (int i : session.survey().get(AVAILABILITY).days)
                    inputs.put(i, field(day(i), old == null ? "" : old.overrides.getOrDefault(i, ""), InputType.TYPE_CLASS_NUMBER));
                pin(button("保存时长", true, () -> {
                    Answer a = new Answer(key, minutes.getText().toString());
                    inputs.forEach((day, view) -> { if (view.length() > 0) a.overrides.put(day, view.getText().toString()); });
                    submit(a);
                }));
            }
            case EQUIPMENT, EXCLUSIONS -> equipment(key, old);
            case STYLE -> {
                text("四分化按每天首个动作确定主练部位。已有安排优先，新排日期先覆盖未练部位。");
                for (String s : key.choices) {
                    if ("自定义安排".equals(s) || "沿用模板".equals(s)) continue;
                    button(s, false, () -> submit(new Answer(key, s)));
                }
                if (Integer.parseInt(session.survey().value(AVAILABILITY)) < 4)
                    info("选择四分化时，本周不足四天，部分部位可能无法安排。");
                for (Template t : seen.templates) button("只选用模板动作 · " + t.name, false, () -> {
                    Answer a = new Answer(STYLE, "沿用模板");
                    a.items.add(t.id);
                    submit(a);
                });
                heading("自定义安排");
                text("选定部位的日期会作为必练日。");
                Map<Integer,Spinner> fields = new TreeMap<>();
                for (int i : session.survey().get(AVAILABILITY).days) {
                    text(day(i));
                    List<String> options = new ArrayList<>();
                    options.add("不指定");
                    options.addAll(Arrays.asList(MUSCLES));
                    fields.put(i, spinner(options, old == null ? "" : old.overrides.get(i)));
                }
                button("使用自定义安排", true, () -> {
                    Answer a = new Answer(STYLE, "自定义安排");
                    fields.forEach((i, item) -> {
                        if (item.getSelectedItemPosition() > 0) a.overrides.put(i, item.getSelectedItem().toString());
                    });
                    submit(a);
                });
            }
            case EXISTING -> existing();
            default -> options(key,old);
        }
    }

    private void options(Key key, Answer old) {
        for(String choice:key.choices) {
            boolean selected=old!=null && choice.equals(old.value);
            TextView item=new TextView(requireContext());
            item.setText(choice);
            item.setTextSize(15);
            item.setTextColor(requireContext().getColor(selected?R.color.pine:R.color.ink));
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setMinHeight(dp(52));
            item.setPadding(dp(12),dp(9),dp(12),dp(9));
            GradientDrawable bg=new GradientDrawable();
            bg.setCornerRadius(dp(15));
            bg.setColor(requireContext().getColor(selected?R.color.blue_panel:R.color.card_surface));
            bg.setStroke(dp(1),requireContext().getColor(selected?R.color.pine:R.color.edge));
            item.setBackground(bg);
            item.setSelected(selected);
            var end=Objects.requireNonNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(requireContext(),R.drawable.v22_chevron));
            end.setBounds(0,0,dp(17),dp(17));
            item.setCompoundDrawablesRelative(null,null,end,null);
            item.setOnClickListener(v->submit(new Answer(key,choice)));
            add(item);
        }
    }
    private CheckBox checkbox(String label, boolean checked) {
        MaterialCheckBox box = new MaterialCheckBox(requireContext());
        box.setText(label);
        box.setChecked(checked);
        box.setMinHeight(dp(48));
        return box;
    }
    private Spinner spinner(List<String> list, String current) {
        Spinner s = add(new Spinner(requireContext()));
        s.setMinimumHeight(dp(48));
        s.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, list));
        s.setSelection(Math.max(0, list.indexOf(current)));
        return s;
    }
    private void equipment(Key key, Answer old) {
        boolean gear = key == EQUIPMENT;
        if(gear && onceEquipment!=null && old==null)
            info("仅本次 · 优先使用"+onceEquipment+"。请核对所有可用器械。");
        if(!gear && onceExclusion!=null && old==null) {
            old=new Answer(EXCLUSIONS);
            old.items.add(onceExclusion);
            info("仅本次 · "+summary(old)+"。核对后再保存。");
        }
        Map<String,CheckBox> boxes = new LinkedHashMap<>();
        Set<String> available = WeekVenues.available(seen);
        Map<Integer,Spinner> locations = new TreeMap<>();
        List<String> codes = new ArrayList<>(Arrays.asList("", "徒手"));
        List<String> names = new ArrayList<>(Arrays.asList("按当前场地", "仅徒手"));
        for (Venue venue : seen.venues) {
            codes.add(WeekVenues.PREFIX + venue.id);
            names.add(venue.name + (venue.active ? " · 当前" : ""));
        }
        for (String name : available)
            boxes.put(name, add(checkbox(name, old == null ? gear : old.items.contains(name))));
        List<String> excluded = new ArrayList<>();
        Runnable updateCount = selectionButton(boxes.values(), excluded, () -> {
            Answer a = new Answer(key);
            a.items.addAll(excluded);
            locations.forEach((i, spinner) -> {
                String code = codes.get(spinner.getSelectedItemPosition());
                if (code.isEmpty()) code = WeekVenues.current(seen);
                if (!code.isEmpty()) a.overrides.put(i, code);
            });
            boxes.forEach((id, box) -> { if (box.isChecked()) a.items.add(id); });
            submit(a);
        });
        if (gear) {
            text("可勾选多个场地的器械。每天仅使用对应场地已启用的器械。场地名称只保留在本机。");
            for (int i : session.survey().get(AVAILABILITY).days) {
                text(day(i) + " · 场地");
                Spinner field = spinner(names, null);
                field.setSelection(Math.max(0, codes.indexOf(old == null ? "" : old.overrides.get(i))));
                locations.put(i, field);
            }
        } else {
            List<Exercise> all = Training.exercises(new State());
            boolean[] selected = new boolean[all.size()];
            String[] labels = new String[all.size()];
            for (int i = 0; i < all.size(); i++) {
                Exercise x = all.get(i);
                labels[i] = x.name;
                if (old != null && old.items.contains(x.id)) { selected[i] = true; excluded.add(x.id); }
            }
            updateCount.run();
            button("勾选要排除的动作", false, () -> {
                boolean[] temp = selected.clone();
                showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("不安排这些动作")
                        .setMultiChoiceItems(labels, temp, (d, i, checked) -> temp[i] = checked)
                        .setPositiveButton("保存", (d, i) -> {
                            excluded.clear();
                            for (int j = 0; j < temp.length; j++) {
                                selected[j] = temp[j];
                                if (selected[j]) excluded.add(all.get(j).id);
                            }
                            updateCount.run();
                            toast("已排除 " + excluded.size() + " 个动作");
                        }).setNegativeButton("取消", null));
            });
            button("没有排除项", false, () -> submit(new Answer(EXCLUSIONS)));
        }
    }

    private void existing() {
        text("过去的日期和已经开练的日期不能更改。");
        Answer a = new Answer(EXISTING);
        Map<Integer,Spinner> fields = new TreeMap<>();
        Map<String,Integer> destinations = new LinkedHashMap<>();
        for (int i : session.survey().get(AVAILABILITY).days)
            if (!conflicts().contains(i) && !WeekPlanner.locked(seen, session.survey().date(i).toString(), LocalDate.now()))
                destinations.put("移至" + day(i), i);
        for (int i : conflicts()) {
            Plan plan = seen.plan(session.survey().date(i).toString());
            info(day(i) + "\n" + describe(plan));
            List<String> options = new ArrayList<>(Arrays.asList("保留", "允许替换"));
            if (plan != null) options.addAll(destinations.keySet());
            fields.put(i, spinner(options, "保留"));
        }
        pin(button("保存已有安排的处理方式", true, () -> {
            fields.forEach((i, spinner) -> {
                if (spinner.getSelectedItemPosition() > 0) a.days.add(i);
                if (spinner.getSelectedItemPosition() > 1)
                    a.overrides.put(i, String.valueOf(destinations.get(spinner.getSelectedItem().toString())));
            });
            submit(a);
        }));
    }

    private void review() {
        heading("发送前核对");
        for (Answer answer : session.survey().all())
            button(summary(answer), false, () -> edit(answer.key));
        text("问卷、手改、预览与确认均在本地。模型只提出候选，不会写入计划。");
        safely(() -> {
            WeekPlanner p = planner();
            Draft d = p.blank(session.header().answers, session.header().zone);
            for (int i : p.editable) if (session.survey().get(AVAILABILITY).days.contains(i))
                text(day(i) + " · " + p.venue(i) + "\n最多 " + p.limits[i] + " 分钟（含长期偏好限制）"
                        + " · " + String.join("、", p.gear(d, i)));
            if (p.planned(d) == d.target) {
                button("保留的训练已足够 · 直接预览", true,
                        () -> vm.save(session, p, d, "本地预览，未发起请求"));
                return;
            }
            CheckBox history = add(checkbox("仅本次允许发送近四周训练汇总", false));
            if (vm.vault.enabled()) button("生成七日草案", true, () -> safely(() ->
                    authorize(p, d, null, history.isChecked(), "按核对的条件生成七日草案")));
            else info(vm.vault.hasKey() ? "云端功能已关闭，可手动排课。" : "未配置密钥，可手动排课。");
            button("手动排这一周", false, () -> vm.save(session, p, d, "手动草案，请添加动作后确认"));
        });
    }

    private void authorize(WeekPlanner p, Draft d, Integer only, boolean history, String question) {
        String summary = history ? CoachTask.historySummary(seen, LocalDate.now()) : null;
        WeekProtocol.Input input = p.input(d, only, summary);
        StringBuilder out = new StringBuilder(question + "\n" + input.goal() + " · " + input.experience()
                + " · " + input.style() + "\n还需安排 " + input.remaining() + " 天。");
        if (!input.required().isEmpty()) out.append("必练 ").append(names(input.required()));
        input.editable().forEach((index, day) -> out.append("\n").append(DAYS[index]).append(" · ")
                .append(day.minutes()).append(" 分钟 · ").append(String.join("、", day.gear()))
                .append(day.focus() == null ? "" : " · " + day.focus()));
        out.append("\n仅发送以上条件、热身组数和 ").append(input.choices().size())
                .append(" 个可选内置动作（名称、器械、部位、单位、短编号）。");
        if (history) out.append("\n").append(summary);
        out.append("\n不发送个人备注、其他会话、体重、饮食、照片或私有场地名。\n")
                .append(vm.vault.model()).append(" · 单次请求，最多 45 秒，服务商可能收费。");
        long consent = vm.vault.version();
        long ticket=CoachForeground.ticket();
        WeekSessions.View before = session;
        confirm("确认发送到 DeepSeek？", out.toString(), "确认发送", () -> {
            if(!CoachForeground.current(ticket))toast("发送确认已失效，请重新核对");
            else if (before == session && seen == p.state) vm.send(before, p, d, input, consent, question);
            else toast("内容已变化，请重新核对");
        });
    }
    private static String describe(Plan plan) {
        if (plan == null) return "休息";
        StringJoiner out = new StringJoiner("\n");
        for (Entry e : plan.entries) {
            int count = 0;
            SetRow first = null;
            for (SetRow r : e.sets) if (!r.warmup) { count++; if (first == null) first = r; }
            if (first == null) continue;
            String range = first.maxCount != null && !first.maxCount.equals(first.count)
                    ? first.count + "–" + first.maxCount : String.valueOf(first.count);
            String weight = e.load == Load.BODY ? "" : first.grams == null ? " · 开练前填重"
                    : " · " + Units.training().label(first.grams);
            out.add(e.name + " · " + e.equipment + " · " + count + " 组 × " + range + (e.timed ? " 秒" : " 次")
                    + weight + " · 休 " + first.restSeconds + " 秒");
        }
        return out.toString();
    }
    /** Group already-built detail controls, retaining the original callbacks and approval state. */
    private void fold(int start,String title,String summary,boolean open) {
        LinearLayout body=new LinearLayout(requireContext());
        body.setOrientation(LinearLayout.VERTICAL);
        while(panel.getChildCount()>start) {
            View child=panel.getChildAt(start);
            panel.removeViewAt(start);
            body.addView(child);
        }
        TextView row=add(new TextView(requireContext()));
        ((LinearLayout.LayoutParams)row.getLayoutParams()).topMargin=dp(8);
        var label=new android.text.SpannableStringBuilder(title);
        label.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,title.length(),0);
        if(!summary.isEmpty()) {
            label.append("\n").append(summary);
            label.setSpan(new android.text.style.RelativeSizeSpan(.93f),title.length()+1,label.length(),0);
            label.setSpan(new android.text.style.ForegroundColorSpan(requireContext().getColor(R.color.muted)),
                    title.length()+1,label.length(),0);
        }
        row.setText(label);
        row.setTextSize(14);
        row.setIncludeFontPadding(false);
        row.setLineSpacing(dp(4),1);
        row.setTextColor(requireContext().getColor(R.color.ink));
        row.setMinHeight(dp(summary.isEmpty()?48:61));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12),dp(9),dp(10),dp(9));
        row.setCompoundDrawablePadding(dp(4));
        var arrow=Objects.requireNonNull(androidx.appcompat.content.res.AppCompatResources
                .getDrawable(requireContext(),R.drawable.v22_chevron));
        arrow.setBounds(0,0,dp(17),dp(17));
        var bg=new GradientDrawable();
        bg.setCornerRadius(dp(15));
        bg.setStroke(dp(1),requireContext().getColor(R.color.edge));
        row.setBackground(bg);
        panel.addView(body,-1,-2);
        Consumer<Boolean> toggle=expanded->{
            body.setVisibility(expanded?View.VISIBLE:View.GONE);
            bg.setColor(requireContext().getColor(expanded?R.color.blue_panel:R.color.card_surface));
            row.setCompoundDrawablesRelative(null,null,expanded?null:arrow,null);
            row.setContentDescription(label.toString()+(expanded?"，收起详情":"，展开详情"));
        };
        toggle.accept(open);
        row.setOnClickListener(v->toggle.accept(body.getVisibility()!=View.VISIBLE));
    }
    private void foldDay(int start,Draft draft,WeekPlanner planner,int index,Plan plan,String status,boolean risk) {
        String title=DAYS[index]+"  "+status;
        String summary;
        if(plan==null) {
            summary=draft.selected.contains(index)?"休息":
                    draft.applied?"未导入，保留原安排":WeekPlanner.rest(seen,planner.day(index))?"休息":"未安排";
        } else {
            if(plan.title!=null && !plan.title.isBlank() && !"周计划".equals(plan.title))title+=" · "+plan.title;
            StringJoiner names=new StringJoiner("、");
            int n=0;
            for(Entry e:plan.entries) {
                if(n++<3)names.add(e.name);
            }
            summary=names+(n>3?"等 "+n+" 项":"");
            if(planner!=null && draft.selected.contains(index)) {
                try {summary+=" · "+((planner.seconds(draft,index)+59)/60)+" 分钟";}
                catch(IllegalArgumentException | IllegalStateException invalid) {summary+=" · 待核对";}
            }
        }
        fold(start,title,summary,risk);
    }
    private void range(Draft draft) {
        LocalDate begin=LocalDate.parse(draft.monday);
        var fmt=java.time.format.DateTimeFormatter.ofPattern("M 月 d 日");
        TextView sub=text(begin.format(fmt)+" – "+begin.plusDays(6).format(fmt)+" · 点日期查看详情");
        sub.setTextSize(13);
        sub.setTextColor(requireContext().getColor(R.color.muted));
        ((LinearLayout.LayoutParams)sub.getLayoutParams()).topMargin=dp(3);
        if (!draft.applied && !session.messages().isEmpty()) {
            var latest = session.messages().get(session.messages().size() - 1);
            if (draft.id.equals(latest.draftId()) && latest.text().startsWith("已更新草案"))
                info(latest.text());
        }
    }
    private void preview(Draft draft) {
        range(draft);
        if (draft.applied) {
            text(draft.receipt==null ? "本次写入 " + draft.selected.size() + " 天，已确认记录独立保留。"
                    : draft.receipt+"\n"+Instant.ofEpochMilli(draft.appliedAt).atZone(ZoneId.systemDefault()).toLocalDateTime().withNano(0));
            button("查看训练周历", true, () -> {
                Hub.plan(this,LocalDate.parse(draft.monday).plusDays(Collections.min(draft.selected)).toString());
            });
            for (int i=0;i<7;i++) {
                boolean selected=draft.selected.contains(i);
                int start=panel.getChildCount();
                text(selected?describe(draft.plans[i]):"未修改当天安排");
                foldDay(start,draft,null,i,selected?draft.plans[i]:null,selected?"已写入":"保留",false);
            }
            button("沿用并检查 · 另排下周", false, () -> vm.reuse(session));
            return;
        }
        if(!Objects.equals(approvedDraft,draft.id)) {approvedDraft=draft.id;approvals.clear();}
        WeekPlanner p;
        try {
            p = planner();
            p.current(draft);
        } catch (RuntimeException changed) {
            info("日期、来源或条件已变化。旧版可在会话记录中查看，请重新核对后再提交。");
            button("返回核对并重做草案",false,()->vm.review(session));
            return;
        }
        int added = 0, replaced = 0, rest = 0;
        Map<Integer,CheckBox> removalApprovals = new HashMap<>();
        for (int i = 0; i < 7; i++) {
            final int index = i;
            Plan old = seen.plan(p.day(i));
            boolean selected = draft.selected.contains(i);
            Plan plan = selected ? draft.plans[i] : old;
            String status = p.locked.contains(i) ? "已锁定" : !selected ? "保留" : plan == null ? "休息" :
                    old == null && !WeekPlanner.rest(seen, p.day(i)) ? "新增" : "替换";
            if (selected) {
                if (plan == null) rest++;
                else if ("新增".equals(status)) added++; else replaced++;
            }
            int start=panel.getChildCount();
            if (p.locked.contains(i) && !p.retainedTraining(i))
                text("无计入本周目标的训练，保留原安排。");
            text(!selected && plan == null && !WeekPlanner.rest(seen, p.day(i)) ? "未安排" : describe(plan));
            if (!p.editable.contains(i)) {
                foldDay(start,draft,p,i,plan,status,false);
                continue;
            }
            if (selected && old != null) {
                info("原安排\n" + describe(old));
                if (plan==null && !p.linked(i)) {
                    CheckBox approve=add(checkbox("确认移除"+day(i)+"的训练，改为休息",approvals.contains(i)));
                    removalApprovals.put(i,approve);
                }
                if (old.entries.stream().anyMatch(e -> e.progression != null && !"off".equals(e.progression)))
                    info("这天已有进阶目标。保留原安排或采用本周草案，二者不会叠加。");
            }
            if (selected && plan != null) {
                text("训练场地 · " + p.venue(i));
                if (!p.linked(i)) {
                    if (plan.rotationSlotId != null) button("已关联轮换 · 取消关联", false, () ->
                            revise(p, draft, index, d -> p.linkRotation(d, index, false), "取消轮换关联"));
                    else safely(() -> {
                        Plan slot = p.rotation(draft, index);
                        if (slot != null) button("关联预计轮换 · " + slot.title, false, () ->
                                confirm("将这天计入轮换？", "保留本周草案的训练内容。首次有效完成后按“"
                                        + slot.title + "”所在槽位推进。", "关联", () ->
                                        revise(p, draft, index, d -> p.linkRotation(d, index, true), "关联轮换")));
                    });
                }
                try { text("预计 " + (p.seconds(draft, i) + 59) / 60 + " 分钟 · 上限 " + p.limit(draft, i) + " 分钟"); }
                catch (RuntimeException error) { text("请检查组数、器械和热身设置"); }
            }
            String action;
            if (p.linked(i)) {
                int from = p.moveSource(i), to = p.moves.get(from);
                String route = DAYS[from] + " → " + DAYS[to];
                text(selected ? route + " · 源日改休息，目标日新增原训练" : route + " · 已取消，两天均保留原安排");
                action = (selected ? "取消整项换日" : "恢复整项换日") + " · " + route;
            } else {
                if (selected && session.survey().get(AVAILABILITY).days.contains(i))
                    button("编辑" + DAYS[i] + " · 动作与条件", false, () -> editDay(p, draft, index));
                action = selected ? "取消这一天的变更" : "恢复这一天的变更";
            }
            WeekSessions.View before = session;
            button(action, false, () -> safely(() -> {
                check(before == session && p.state == seen, "草案已更新，请重新核对");
                vm.save(before, p, p.toggle(draft, index), DAYS[index] + " · " + action);
            }));
            boolean risk=selected && (old!=null || p.linked(i) || WeekPlanner.rest(seen,p.day(i)));
            if(p.linked(i))status=selected?"换日":"保留";
            else if(selected && plan==null && old!=null)status="移除训练，改为休息";
            foldDay(start,draft,p,i,plan,status,risk);
        }
        if (p.split()) {
            Set<String> missing = p.missing(draft);
            if (!missing.isEmpty()) info("本周未排部位 · " + String.join("、", missing));
        }
        String explanation = "本周按" + session.survey().value(STYLE) + "安排，保留已锁定及未授权修改的日期。"
                + "仅新排 " + names(draft.selected) + " 范围内的训练或休息，按可用器械、排除项和较短的时长上限校验。";
        int extra=panel.getChildCount();
        button("为什么这样安排？", false, () -> {
            vm.explain(session, rationale(p,draft));
            toast(explanation);
        });
        button("返回核对并重做草案",false,()->vm.review(session));
        button("暂不采用",false,()->confirm("拒绝这份草案？","保留当前计划和训练记录。","拒绝",()->vm.reject(session)));
        fold(extra,"更多操作 · 草案第 "+draft.preview+" 版","",false);
        if (p.planned(draft) != draft.target) {
            int target = p.planned(draft);
            if (target > 0) button("改为本周练 " + target + " 天", false, () -> confirm("修改这份草案的目标？",
                    "本周训练天数由 " + draft.target + " 改为 " + target + "，其他约束保留。", "确认修改",
                    () -> revise(p, draft, -1, d -> d.target = target, "修改本周目标")));
            text("请先达到目标天数，或确认新的训练天数。");
            return;
        }
        if (draft.selected.isEmpty()) { text("没有要写入的日期。"); return; }
        try { p.validate(draft); }
        catch (IllegalArgumentException | IllegalStateException invalid) {
            info("暂时无法提交 · " + invalid.getMessage());
            return;
        }
        int moved=0;
        for(int from:p.moves.keySet()) if(draft.selected.contains(from))moved++;
        String action = moved==0 ? "确认新增 " + added + " 天、替换 " + replaced + " 天、休息 " + rest + " 天"
                : "确认移动 "+moved+" 项 · 新增 "+(added-moved)+" · 替换 "+replaced+" · 休息 "+(rest-moved);
        WeekSessions.View shown=session;
        MaterialButton apply=button(action,true,() -> safely(() -> {
            check(shown==session && p.state==seen && approvals.containsAll(removalApprovals.keySet()),"请重新核对待移除训练");
            check(!topic.pending(),"请先核对或取消本次修改");
            editable(p,draft);
            p.validate(draft);
            vm.confirm(shown);
        }));
        apply.setEnabled(approvals.containsAll(removalApprovals.keySet()));
        removalApprovals.forEach((index,box)->box.setOnCheckedChangeListener((v,checked)-> {
            if(checked) approvals.add(index);else approvals.remove(index);
            apply.setEnabled(approvals.containsAll(removalApprovals.keySet()));
        }));
        boolean pure=rest==0 && replaced==0 && moved==0;
        if(pure)apply.setText(getString(R.string.v22_confirm_added,added));
        apply.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(pure?R.color.lime:R.color.coach22_primary)));
        apply.setTextColor(pure?requireContext().getColor(R.color.ink):android.graphics.Color.WHITE);
        apply.setMinHeight(dp(58));
        apply.setTextSize(15);
        apply.setCornerRadius(dp(16));
        pin(apply);
    }

    private void revise(WeekPlanner p, Draft old, int index, Consumer<Draft> change, String reason) {
        safely(() -> {
            editable(p,old);
            Draft next = WeekPlanner.derive(old);
            change.accept(next);
            vm.save(session, p, next, (index < 0 ? "" : DAYS[index] + " · ") + reason);
        });
    }
    private void editable(WeekPlanner p, Draft d) {
        check(session != null && seen!=null && session.dataset().equals(seen.dataset)
                && session.draft() == d && seen == p.state && !busy()
                && !session.header().archived && !d.applied && "待确认".equals(session.header().status),
                "草案已变化，请重新核对");
        check(d.consent==0 || vm.vault.enabled() && vm.vault.version()==d.consent,"本次授权已撤销");
        p.current(d);
    }

    private void saveEdit(WeekPlanner p, Draft d, int day, Draft next, String change) {
        editable(p, d);
        topic.saving(next,day);
        vm.save(session, p, next, "已更新草案 · " + DAYS[day] + " " + change + "\n尚未写入正式计划。");
    }

    private TextView note(String value) {
        TextView label = text(value);
        label.setTextSize(13);
        label.setTextColor(requireContext().getColor(R.color.muted));
        return label;
    }

    private void editDay(WeekPlanner p, Draft d, int i) {
        safely(() -> {
            editable(p, d);
            new WeekDraftEdit(p, d, i);
            topic.focus(i,null);
            openPanel(day(i), false, () -> {
                Plan plan = d.plans[i];
                note("仅修改草案，确认导入后才写入正式计划。");
                if (plan != null) {
                    note(plan.entries.size() + " 项动作 · 预计 " + (p.seconds(d, i) + 59) / 60
                            + " 分钟 · 上限 " + p.limit(d, i) + " 分钟");
                    int index = 0;
                    for (Entry entry : plan.entries) {
                        String title = "编辑第 " + (++index) + " 项 · " + entry.name;
                        TextView row = text(title + "\n" + DraftPlanControls.summary(entry));
                        row.setPadding(dp(12), dp(14), dp(10), dp(14));
                        row.setBackground(ViewStyles.round(requireContext(), 16, requireContext().getColor(R.color.fog)));
                        row.setTextColor(requireContext().getColor(R.color.ink));
                        row.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.v22_dumbbell, 0, R.drawable.v22_chevron, 0);
                        row.setCompoundDrawablePadding(dp(9));
                        row.setOnClickListener(v -> safely(() -> editSuggested(p, d, i, entry.id, null, null, null)));
                    }
                    button("统一休息", false, () -> safely(() -> editSuggested(p, d, i, null, null, null, null)));
                    button("改为休息", false, () -> confirm("将" + DAYS[i] + "改为休息？",
                            "将从草案移除当天的 " + plan.entries.size() + " 项动作。正式计划保持不变。", "改为休息",
                            () -> revise(p, d, i, next -> next.plans[i] = null, "改为休息")));
                    if (vm.vault.enabled()) {
                        int start = panel.getChildCount();
                        for (String action : List.of("仅重新生成这一天", "改为居家徒手并重新生成", "缩短到 30 分钟并重新生成"))
                            button(action, false, () -> safely(() -> {
                                editable(p, d);
                                Draft next = WeekPlanner.derive(d);
                                if (action.contains("居家")) next.home.add(i);
                                if (action.contains("30")) next.minutes.put(i, Math.min(p.limit(d, i), 30));
                                authorize(p, next, i, false, DAYS[i] + " · " + action);
                            }));
                        fold(start, "重新生成当天安排", "发送前需再次核对", false);
                    }
                } else text("当天为休息日，添加动作后将改为训练日。");
                pin(button("添加动作", true, () -> safely(() -> {
                    editable(p, d);
                    List<Exercise> choices = p.choices(d, i);
                    check(!choices.isEmpty(), "没有可用动作，请调整器械或排除项");
                    String[] labels = choices.stream().map(x -> x.name + " · " + x.equipment).toArray(String[]::new);
                    showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("选择动作")
                            .setItems(labels, (dialog, which) -> safely(() ->
                                    editAction(p, d, i, null, choices.get(which), null, null, null))));
                })));
            });
        });
    }

    /** Prefill only. A typed instruction and a manual tap use the same validation and confirmation path. */
    private void editSuggested(WeekPlanner p, Draft d, int day, String entryId,
                               Integer sets, Integer count, Integer rest) {
        if (entryId != null) {
            editAction(p, d, day, entryId, null, sets, count, rest);
            return;
        }
        editable(p, d);
        WeekDraftEdit editor = new WeekDraftEdit(p, d, day);
        Plan plan = d.plans[day];
        check(plan != null && sets == null && count == null, "请选择要调整的动作");
        List<SetRow> rows = new ArrayList<>();
        Set<Integer> old = new LinkedHashSet<>();
        for (Entry e : plan.entries) if (e.supersetId == null)
            for (SetRow row : e.sets) if (PlanFill.ordinary(row)) {
                rows.add(row);
                old.add(row.restSeconds);
            }
        check(!rows.isEmpty(), "没有可统一调整的普通工作组");
        openPanel(DAYS[day] + " · 统一休息", false, () -> {
            note("只改当天草案中的普通工作组，保留热身、超级组与递减组。");
            DraftPlanControls controls = new DraftPlanControls(panel);
            controls.rest(rest == null ? rows.get(0).restSeconds : rest);
            TextView summary = previewBox();
            String before = old.size() == 1 ? rows.get(0).restSeconds + " 秒" : "逐组设置";
            MaterialButton save = saveButton(() -> saveEdit(p, d, day, editor.rest(controls.seconds()),
                    "统一休息 · " + before + " → " + controls.seconds() + " 秒"));
            previewEdit(controls, summary, save, () -> {
                int seconds = controls.seconds();
                long changed = rows.stream().filter(row -> row.restSeconds != seconds).count();
                summary.setText(getString(R.string.coach_rest_delta,changed,before,seconds));
                save.setEnabled(changed > 0);
            });
        });
    }

    private void previewEdit(DraftPlanControls controls, TextView summary, MaterialButton save, Runnable update) {
        controls.preview(() -> {
            try {
                update.run();
            } catch (IllegalArgumentException invalid) {
                summary.setText(invalid.getMessage());
                save.setEnabled(false);
            }
        });
    }

    private TextView previewBox() {
        TextView summary = text("");
        summary.setTextColor(requireContext().getColor(R.color.ink));
        summary.setTextSize(14);
        summary.setPadding(dp(12), dp(11), dp(12), dp(11));
        summary.setBackground(ViewStyles.round(requireContext(), 14, requireContext().getColor(R.color.fog)));
        return summary;
    }

    private MaterialButton saveButton(Runnable click) {
        MaterialButton save = button("更新草案", true, () -> safely(click));
        save.setCornerRadius(dp(16));
        save.setTextSize(16);
        save.setMinHeight(dp(58));
        save.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.v22_primary)));
        save.setTextColor(android.graphics.Color.WHITE);
        pin(save);
        return save;
    }

    private static String formatTarget(Entry entry, Target target) {
        String kg = entry.load == Load.BODY ? "" : target.grams() == null ? "待填重量 · " :
                Units.training().label(target.grams()) + " × ";
        return target.sets() + " 组 · " + kg + target.min() + (target.min() == target.max() ? "" : "–" + target.max())
                + (entry.timed ? " 秒" : " 次") + " · 休 " + target.rest() + " 秒";
    }

    private void editAction(WeekPlanner p, Draft d, int i, String id, Exercise addition,
                            Integer sets, Integer count, Integer rest) {
        editable(p, d);
        WeekDraftEdit editor = new WeekDraftEdit(p, d, i);
        WeekDraftEdit.Action action = editor.new Action(id, addition);
        topic.focus(i,id);
        Entry entry = action.entry;
        Target initial = action.original;
        openPanel(entry.name + " · " + DAYS[i], false, () -> {
            note(entry.equipment + " · " + (sets != null || count != null || rest != null ? "已按输入预填，" : "")
                    + "仅更新草案，不写入正式计划。");
            DraftPlanControls controls = new DraftPlanControls(panel);
            EditText size = controls.count("工作组数", sets == null ? initial.sets() : sets, 100);
            controls.weight(entry.load, initial.grams(), action::step);
            String unit = entry.timed ? "秒数" : "次数";
            EditText min = controls.count(unit + "下限", count == null ? initial.min() : count, 3600);
            EditText max = controls.count(unit + "上限", count == null ? initial.max() : count, 3600);
            controls.rest(rest == null ? initial.rest() : rest);
            java.util.function.Supplier<Target> read = () -> {
                Target target = new Target(controls.number(size, 100), controls.grams(), controls.number(min, 3600),
                        controls.number(max, 3600), controls.seconds());
                check(target.min() <= target.max(), unit + "下限不能高于上限");
                return target;
            };
            TextView summary = previewBox();
            String before = formatTarget(entry, initial);
            if (!action.adding) {
                note("仅统一改动的参数。调整顺序或移除时不保存未提交的输入。");
                LinearLayout tools = add(new LinearLayout(requireContext()));
                int pos = d.plans[i].entries.indexOf(entry);
                for (int delta : new int[]{-1, 1, 0}) {
                    String label = delta < 0 ? "上移" : delta > 0 ? "下移" : "移除动作";
                    var button = controls.chip(tools, label, () -> {
                        Runnable apply = () -> safely(() -> saveEdit(p, d, i, editor.reorder(id, delta),
                                entry.name + " · 第 " + (pos + 1) + " 项" +
                                        (delta == 0 ? "已移除" : " → 第 " + (pos + 1 + delta) + " 项")));
                        if (delta == 0) confirm("从草案移除" + entry.name + "？", d.plans[i].entries.size() == 1
                                ? "移除最后一个动作后当天将改为休息。正式计划保持不变。" : "正式计划保持不变。", "移除", apply);
                        else {
                            boolean dirty;
                            try { dirty = !read.get().equals(initial); }
                            catch (IllegalArgumentException ignored) { dirty = true; }
                            if (dirty) confirm("仅调整顺序？", "本次未保存的参数将丢弃。", "调整顺序", apply);
                            else apply.run();
                        }
                    });
                    button.setLayoutParams(new LinearLayout.LayoutParams(0, -2, delta == 0 ? 1.4f : 1f));
                    if (delta == 0) button.setTextColor(requireContext().getColor(R.color.pink_text));
                    else {
                        button.setEnabled(pos + delta >= 0 && pos + delta < d.plans[i].entries.size());
                        if (!button.isEnabled()) button.setAlpha(.45f);
                    }
                }
            }
            var save = saveButton(() -> {
                Target target = read.get();
                Draft next = action.update(target);
                String change = (action.adding ? "添加 " : "手动调整 ") + entry.name + "\n"
                        + (action.adding ? "" : before + " → ") + formatTarget(entry, target);
                Runnable commit = () -> safely(() -> saveEdit(p, d, i, next, change));
                if (!action.adding && target.sets() < initial.sets())
                    confirm("减少工作组？", "将从草案末尾移除 " + (initial.sets() - target.sets())
                            + " 组，保留其余训练组及正式计划。", "更新草案", commit);
                else commit.run();
            });
            previewEdit(controls, summary, save, () -> {
                Target target = read.get();
                boolean changed = action.adding || !initial.equals(target);
                summary.setText(changed && !action.adding
                        ? getString(R.string.coach_sets_delta,before,formatTarget(entry,target))
                        : getString(R.string.coach_sets_preview,formatTarget(entry,target)));
                save.setEnabled(changed);
                save.setAlpha(changed ? 1f : .55f);
            });
        });
    }
}
