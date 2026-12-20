package com.shilei.gym.assistant;

import com.shilei.gym.agent.AssistDecision;
import com.shilei.gym.coach.AssistProtocol;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.training.*;
import com.shilei.gym.ui.Units;
import java.time.*;
import java.util.*;

/** A single discussion object. Previews always derive from the original plan, never a live edit. */
final class AssistSession {
    record Scope(String dataset, long version, long grant, LocalDate today, ZoneId zone) {
        static Scope of(State s, long grant, Clock clock) {
            return new Scope(s.dataset,s.version,grant,LocalDate.now(clock),clock.getZone());
        }
    }
    record Turn(String question, String reply) {}
    final Scope scope;
    final String day;
    private final ArrayList<CoachFollow.Preview> versions = new ArrayList<>();
    private final ArrayList<Turn> turns = new ArrayList<>();
    private String pending = "";
    private int reasonPromptRevision=-1;
    boolean offersReasons(){return reasonPromptRevision==revision;}
    private CoachFollow.Preview manualWeight;
    String notice="";
    boolean planOnly, blocked;
    String focus;
    private TrainingStats.Key focusKey;
    private String focusPlan;
    AssistDecision week;
    String retryId;
    int revision;

    AssistSession(Scope scope, String day) {
        this.scope = scope;
        this.day = LocalDate.parse(day).toString();
    }
    /** Restore a discussion, never an in-flight request. Rebuild against the new snapshot
     * so even a meal-only change cannot reuse an old confirmation object. */
    AssistSession refresh(State s,Scope next,Clock clock,boolean submitted) {
        AssistSession fresh=new AssistSession(next,day);
        if(!scope.dataset().equals(next.dataset()) || scope.grant()!=next.grant())return fresh;
        fresh.turns.addAll(turns);
        fresh.revision=revision+1;
        if(submitted)return fresh;
        if(!scope.today().equals(next.today()) || !scope.zone().equals(next.zone())) {
            fresh.notice="日期或时区已变化，请核对训练日。";
            return fresh;
        }
        Plan plan=s.plan(day);
        if(focus!=null && plan!=null && plan.id.equals(focusPlan) && plan.entries.stream()
                .anyMatch(e->focus.equals(e.id) && TrainingStats.Key.of(e).equals(focusKey)))
            fresh.focus(plan,focus);
        fresh.week=week;
        fresh.planOnly=planOnly;
        fresh.pending=pending;
        fresh.blocked=blocked;
        var last=preview()!=null?preview():manualWeight;
        if(last==null)return fresh;
        if(retryId!=null && CoachFollow.reviews(s,clock).stream()
                .noneMatch(r->retryId.equals(r.id()) && r.canRetry() && r.nextDay().equals(day))){
            fresh.notice="上次复查的依据已变化，请重新核对。";
            fresh.pending="";
            return fresh;
        }
        fresh.retryId=retryId;
        try {
            if(manualWeight!=null)fresh.versions.add(CoachFollow.rebuild(s,manualWeight,false,clock));
            else for(var p:versions)fresh.versions.add(CoachFollow.rebuild(s,p,false,clock));
            fresh.notice="已在本机重新核对预览，尚未应用。";
        } catch(IllegalArgumentException | IllegalStateException stale) {
            fresh.versions.clear();
            fresh.pending="";
            fresh.focus=null;
            fresh.notice="原预览已失效，请核对当前计划。";
            try {
                String changes=CoachFollow.changedWeight(s,last,clock);
                if(!changes.isEmpty()) {
                    fresh.notice=changes+"\n旧版已失效，正式计划保持手动修改。";
                    fresh.manualWeight=last;
                }
            } catch(IllegalArgumentException | IllegalStateException invalid) {
                fresh.retryId=null;
            }
        }
        return fresh;
    }
    boolean canRecalculate(){ return manualWeight!=null; }
    void recalculate(State s,Clock clock) {
        if(manualWeight==null || !scope.equals(Scope.of(s,scope.grant(),clock)))
            throw new IllegalStateException("来源已变化，请重新核对");
        stage(CoachFollow.rebuild(s,manualWeight,true,clock));
        notice="已保留手动重量，重新试排如下。";
    }
    List<Turn> turns() { return List.copyOf(turns); }
    String context() { return pending; }
    String context(State s) {
        var current=preview();
        if(week!=null){
            return "正在拟定周计划，已知目标 "+week.text()+"，天数 "+week.value()+"，可用日（周一为1）"
                    +week.keep()+"，分钟 "+(week.minutes()==0?"待定":week.minutes())+"。"+pending;
        }
        if(current==null)return pending;
        StringJoiner facts=new StringJoiner("，","已有未应用预览，原计划工作组数 ","");
        int i=0;
        for(Entry e:s.plan(day).entries)facts.add("e"+(++i)+"="+PlanFill.groupCount(e));
        if(current.minutes()>0)facts.add("本次上限 "+current.minutes()+" 分钟");
        if(!pending.isBlank())facts.add(pending);
        return facts.toString();
    }
    void message(String question, String response) {
        if (turns.size() == 8) turns.remove(0);
        turns.add(new Turn(question,response));
        revision++;
    }
    CoachFollow.Preview preview() {
        return versions.isEmpty() ? null : versions.get(versions.size()-1);
    }
    Plan plan(State s) { return preview()==null ? s.plan(day) : preview().plan(); }
    void previous() {
        if (versions.isEmpty()) throw new IllegalArgumentException("当前没有可撤回的预览");
        versions.remove(versions.size()-1);
        blocked=false;
        if (versions.isEmpty()) retryId=null;
        revision++;
    }
    void stage(CoachFollow.Preview candidate) {
        if (!candidate.day().equals(day)) throw new IllegalArgumentException("目标日期已改变");
        manualWeight=null;
        notice="";
        week=null;
        if (versions.size()==12) versions.remove(0);
        versions.add(candidate);
        blocked=false;
        revision++;
    }
    void select(State s, String id) {
        focus(plan(s),id);
        revision++;
    }
    private void focus(Plan plan,String id) {
        Entry e=State.require(plan.entries,id);
        focus=e.id;
        focusKey=TrainingStats.Key.of(e);
        focusPlan=plan.id;
    }

    /** A new instruction overrides only supplied fields. Preserve prior manual edits across turns. */
    CoachFollow.Preview propose(State s,int minutes,List<CoachFollow.Edit> edits,List<String> keep,Clock clock) {
        var previous=preview();
        Map<String,CoachFollow.Edit> merged=new LinkedHashMap<>();
        if (previous!=null) {
            for (var item:previous.edits()) merged.put(item.entryId(),item);
            if (minutes==0) minutes=previous.minutes();
            if (keep.isEmpty()) keep=previous.keep();
        }
        for (var next:edits) {
            var old=merged.get(next.entryId());
            if (old==null) merged.put(next.entryId(),next);
            else merged.put(next.entryId(),new CoachFollow.Edit(next.entryId(),
                    next.sets()!=null?next.sets():old.sets(),next.reps()!=null?next.reps():old.reps(),
                    next.rest()!=null?next.rest():old.rest()));
        }
        try {
            return CoachFollow.preview(s,day,minutes,List.copyOf(merged.values()),keep,clock);
        } catch (IllegalArgumentException | IllegalStateException conflict) {
            if(previous!=null)blocked=true;
            throw conflict;
        }
    }

    static String convert(String value,String symbol) {
        MassUnit from=MassUnit.valueOf(symbol.toUpperCase(Locale.ROOT));
        return from.decimal(value).stripTrailingZeros().toPlainString()+" "+from+" ≈ "+from.convert(value)+" "+from.other();
    }

    static String trend(State s,Entry target) {return trend(s,target,LocalDate.now());}
    private static String trend(State s,Entry target,LocalDate today) {
        var key=TrainingStats.Key.of(target);
        StringJoiner result=new StringJoiner("\n");
        int samples=0;
        for (Session w:Training.history(s)) {
            if (!TrainingStats.validSession(w) || w.day.compareTo(today.minusDays(27).toString())<0
                    || w.day.compareTo(today.toString())>0) continue;
            var rows=new StringJoiner("、");
            for (Entry e:w.entries) if (TrainingStats.Key.of(e).equals(key)) {
                for (SetRow r:e.sets) if (TrainingStats.validWorkSet(r)) {
                    String mass=e.load==Load.BODY?"":r.actualGrams==null?"重量未知 × ":
                            Units.training().label(r.actualGrams)+" × ";
                    rows.add(mass+r.actualCount+(e.timed?" 秒":" 次"));
                }
            }
            if (rows.length()==0) continue;
            result.add(w.day+" · "+rows);
            if (++samples==4) break;
        }
        return target.name+" · "+com.shilei.gym.ui.TrainingPage.load(target.load)+" · "+samples+" 场可比训练\n"
                +(samples==0?"还没有同口径的工作组":result.toString());
    }

    /** Only the pending question may carry over, never a rendered card, tool response or analysis. */
    void accept(State s,AssistDecision d,AssistProtocol protocol,String question,boolean usedTools,Clock clock) {
        String response=switch(d.kind()) {
            case ANSWER,QUESTION -> d.text();
            case INFEASIBLE -> {
                if(preview()!=null)blocked=true;
                yield d.text();
            }
            case PLAN_ONLY -> {
                planOnly=true;
                yield "本次只改计划，不新增跟进。已有复查可在“本周目标与复查”中结束。";
            }
            case CONVERT -> convert(d.value(),d.unit());
            case SELECT -> {
                select(s,protocol.entryId(d.ref()));
                yield "已选中 "+State.require(plan(s).entries,focus).name+"，计划未修改。";
            }
            case PREVIOUS -> {
                previous();
                yield "已撤回上一次试算，正式计划未变。";
            }
            case OVERVIEW -> protocol.localOverview();
            case TREND -> trend(s,State.require(plan(s).entries,protocol.entryId(d.ref())),LocalDate.now(clock));
            case WEEK -> {
                if(preview()!=null)throw new IllegalArgumentException("请先处理未应用的单日预览，再开始周排课");
                week=d;
                yield "排课建议 · "+(d.text().isEmpty()?"目标待定":d.text())+" · "
                        +(d.value().isEmpty()?"天数待定":"每周 "+d.value()+" 天")+"。请核对可用日期和器械。";
            }
            case RETRY -> {
                if (preview()!=null || focus!=null || protocol.retryId()==null)
                    throw new IllegalArgumentException("请先选定要沿用的复查");
                stage(CoachFollow.retry(s,protocol.retryId(),clock));
                retryId=protocol.retryId();
                yield "已按 "+day+" 的计划和场地重新试算，尚未应用。";
            }
            case SHORTEN,EDIT -> {
                if(!d.value().isEmpty() && !day.equals(d.value()))throw new IllegalArgumentException("目标日不匹配");
                List<CoachFollow.Edit> edits=new ArrayList<>();
                for (var e:d.edits()) edits.add(new CoachFollow.Edit(protocol.entryId(e.ref()),e.sets(),e.reps(),e.rest()));
                List<String> keep=new ArrayList<>();
                for (String ref:d.keep()) keep.add(protocol.entryId(ref));
                var p=propose(s,d.minutes(),edits,keep,clock);
                if(d.planOnly())planOnly=true;
                stage(p);
                if(edits.size()==1)focus(p.plan(),edits.get(0).entryId());
                else if(!edits.isEmpty())focus=null;
                yield "已核对 "+day+" 的修改，正式计划尚未变更。";
            }
        };
        if (d.kind()==AssistDecision.Kind.QUESTION) {
            if(preview()!=null)blocked=true;
            // The user sees this bounded carry-over in the next send preview. Never echo evidence
            // from a wider tool grant, even when it was embedded in a clarifying question.
            String previous=pending;
            String prompt=usedTools || d.text().length()>250 ? "等待补充条件，未附上次查询结果" : d.text();
            pending="上次要求："+question+"\n待补充："+prompt;
            if(!previous.isBlank() && previous.length()+pending.length()<800)pending=previous+"\n"+pending;
        }
        else if (d.kind()!=AssistDecision.Kind.CONVERT && d.kind()!=AssistDecision.Kind.TREND) pending="";
        message(question,response);
        if(d.kind()==AssistDecision.Kind.QUESTION && "LIMIT".equals(d.value()))reasonPromptRevision=revision;
    }
}
