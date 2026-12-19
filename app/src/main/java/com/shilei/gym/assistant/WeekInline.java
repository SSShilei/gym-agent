package com.shilei.gym.assistant;

import static com.shilei.gym.assistant.WeekPlanner.check;
import static com.shilei.gym.agent.WeekSurvey.Key.*;
import com.shilei.gym.agent.AssistDecision;
import com.shilei.gym.agent.WeekSurvey;
import com.shilei.gym.agent.WeekSurvey.Answer;
import com.shilei.gym.data.State;
import java.time.*;
import java.util.*;

/** Structured local answers only. Unconfirmed checkmarks, question text and grants live elsewhere. */
final class WeekInline {
    enum Step { COUNT, GOAL, MINUTES, DAYS, READY }
    String target="", goal="";
    int minutes;
    Set<Integer> days=new TreeSet<>();
    Map<Integer,String> overrides=new TreeMap<>();
    boolean advanced;

    Step next() {
        if(target.isEmpty())return Step.COUNT;
        if(goal.isEmpty())return Step.GOAL;
        if(minutes==0)return Step.MINUTES;
        return days.size()<Integer.parseInt(target)?Step.DAYS:Step.READY;
    }
    String known() {
        StringJoiner values=new StringJoiner(" · ");
        if(!target.isEmpty())values.add(target+" 天");
        if(!goal.isEmpty())values.add(goal);
        if(minutes>0)values.add(minutes+" 分钟"+(overrides.isEmpty()?"":"（分日）"));
        if(!days.isEmpty())values.add(names(days));
        return values.length()==0?"待补充":values.toString();
    }
    static String names(Collection<Integer> selected) {
        StringJoiner items=new StringJoiner("、");
        for(int i:selected)items.add("周"+"一二三四五六日".charAt(i));
        return items.toString();
    }
    static AssistDecision fields(String goal,String target,int minutes,Collection<Integer> selected) {
        List<String> days=new ArrayList<>();
        for(int i:selected)days.add(String.valueOf(i+1));
        return new AssistDecision(AssistDecision.Kind.WEEK,goal,"",target,"",minutes,List.of(),days);
    }

    /** Reuse the offline survey's exact answer vocabulary; no online routing or fuzzy matching. */
    static AssistDecision offline(String input,Step step,LocalDate today) {
        String count="",goal="";
        int minutes=0;
        Set<Integer> days=new TreeSet<>();
        for(String part:input.replace('，',',').replace('、',',').split(",",-1)){
            String text=part.trim();
            if(text.isEmpty())return null;
            if(text.length()==2 && text.startsWith("周") && "一二三四五六日".contains(text.substring(1))){
                days.add("一二三四五六日".indexOf(text.charAt(1)));
                continue;
            }
            if(step==Step.COUNT && text.length()==1 && "1234567".contains(text))text+="天";
            var n=WeekSurveyReply.answer(AVAILABILITY,text,today);
            if(n!=null){
                check(count.isEmpty() || count.equals(n.value),"想练几天？请确认一个目标天数");
                count=n.value;
                continue;
            }
            if(text.startsWith("主要想"))text=text.substring(3);
            var g=WeekSurveyReply.answer(GOAL,text,today);
            if(g!=null){
                check(goal.isEmpty() || goal.equals(g.value),"请确认这周的主要目标");
                goal=g.value;
                continue;
            }
            var m=WeekSurveyReply.answer(DURATION,text,today);
            if(m==null || step!=Step.MINUTES && !text.endsWith("分钟") && !text.endsWith("小时"))return null;
            int value=Integer.parseInt(m.value);
            check(minutes==0 || minutes==value,"请确认每次时长，或选择每次不一样");
            minutes=value;
        }
        return fields(goal,count,minutes,days);
    }

    WeekSurvey apply(State s,LocalDate monday,AssistDecision update,Map<Integer,String> perDay,Clock clock) {
        LocalDate today=LocalDate.now(clock);
        if(update!=null){
            check(update.kind()==AssistDecision.Kind.WEEK,"这次只补充排课条件");
            check(!update.value().isEmpty() || !update.text().isEmpty() || update.minutes()>0
                    || !update.keep().isEmpty(),"请先补充一项排课条件");
            if(!update.value().isEmpty())target=String.valueOf(WeekSurvey.number(update.value(),7));
            if(!update.text().isEmpty()){
                check(GOAL.choices.contains(update.text()),"请重新选择训练目标");
                goal=update.text();
            }
            if(update.minutes()!=0){
                minutes=WeekSurvey.number(String.valueOf(update.minutes()),300);
                if(perDay!=null)overrides=new TreeMap<>(perDay);
            }
            if(!update.keep().isEmpty()){
                days.clear();
                for(String day:update.keep())days.add(WeekSurvey.number(day,7)-1);
            }
        }
        days.removeIf(i->WeekPlanner.locked(s,monday.plusDays(i).toString(),today));
        overrides.keySet().retainAll(days);
        // Keep an insufficient subset visible for correction. It never becomes an availability answer.
        var schedule=target.isEmpty() || days.size()<Integer.parseInt(target)?Set.<Integer>of():days;
        WeekSurvey form=new WeekSurvey(List.of());
        for(Answer answer:WeekSeed.answers(s,fields(goal,target,minutes,schedule),monday)){
            if(answer.key==DURATION)answer.overrides.putAll(overrides);
            form.submit(answer,today,WeekPlanner.conflicts(s,form,today),clock.millis());
        }
        return form;
    }
}
