package com.shilei.gym.assistant;

import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.stats.TrainingStats;
import java.util.Objects;

/** Ephemeral composer attachments. Only stable references survive, never records or consent. */
final class CoachReferences {
    record Source(String dataset,String day,String id,long revision){
        boolean matches(State s,Item row){
            return row!=null && dataset.equals(s.dataset) && id.equals(row.id) && revision==row.revision;
        }
    }
    private Source plan,workout,entry;
    int revision;
    String day(){return plan==null?null:plan.day;}
    String recordId(){return workout==null?null:workout.id;}
    String recordDay(){return workout==null?null:workout.day;}
    boolean empty(){return plan==null && workout==null;}
    void clear(){plan=workout=entry=null;revision++;}
    void removePlan(){plan=entry=null;revision++;}
    void removeRecord(){workout=null;revision++;}
    void removeEntry(){entry=null;revision++;}
    void select(State s,Plan p,Entry e){
        if(p==null || s.plan(p.day)!=p || e!=null && !p.entries.contains(e))
            throw new IllegalArgumentException("当前列表已变化，请重新选择");
        plan=new Source(s.dataset,p.day,p.id,p.revision);
        entry=e==null?null:new Source(s.dataset,p.day,e.id,e.revision);
        revision++;
    }
    void select(State s,Session w){
        if(!s.sessions.contains(w) || !TrainingStats.validSession(w))
            throw new IllegalArgumentException("请选择有效的已结束场次");
        workout=new Source(s.dataset,w.day,w.id,w.revision);
        revision++;
    }
    boolean refresh(State s){
        int before=revision;
        if(plan!=null){
            var p=s.plan(plan.day);
            if(!plan.matches(s,p) || entry!=null && p.entries.stream().noneMatch(e->entry.matches(s,e)))removePlan();
        }
        if(workout!=null && s.sessions.stream().noneMatch(w->workout.matches(s,w)
                && workout.day.equals(w.day) && TrainingStats.validSession(w)))removeRecord();
        return revision==before;
    }
    Entry action(State s){
        if(!refresh(s))throw new IllegalStateException("引用来源已变化，请重新选择");
        return entry==null?null:State.require(s.plan(day()).entries,entry.id);
    }
    String focus(State s,AssistSession task){
        var e=action(s);
        if(plan==null)return task.focus;
        if(!Objects.equals(task.day,day()))throw new IllegalStateException("请选择同一日期的计划");
        if(e==null)return null;
        return State.require(task.plan(s).entries,e.id).id;
    }
}
