package com.shilei.gym.assistant;

import com.shilei.gym.agent.AssistDecision;
import com.shilei.gym.agent.WeekSurvey;
import com.shilei.gym.agent.WeekSurvey.Answer;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Training;
import java.time.LocalDate;
import java.util.*;
import static com.shilei.gym.agent.WeekSurvey.Key.*;

/** Fill only the contiguous validated answers. Existing-plan conflicts always stay unanswered. */
final class WeekSeed {
    /** Only non-contiguous form defaults. Never save raw questions or infer unavailable dates. */
    record Hints(String dataset,String session,long grant,String monday,String target,
                 List<String> days,int minutes) {
        boolean matches(WeekSessions.View v,long permission) {
            return permission>0 && permission==grant && v!=null && dataset.equals(v.dataset())
                    && session.equals(v.id()) && !v.header().archived && "答题".equals(v.header().status)
                    && v.survey().get(WEEK)!=null && v.survey().get(WEEK).version==1
                    && monday.equals(v.survey().value(WEEK));
        }
    }

    static List<Answer> answers(State s, AssistDecision d, LocalDate monday) {
        if(d.kind()!=AssistDecision.Kind.WEEK || monday.getDayOfWeek()!=java.time.DayOfWeek.MONDAY
                || d.minutes()<0 || d.minutes()>300 || !d.text().isEmpty() && !GOAL.choices.contains(d.text()))
            throw new IllegalArgumentException("请重新核对周条件");
        int count=d.value().isEmpty()?0:WeekSurvey.number(d.value(),7);
        for(String day:d.keep())WeekSurvey.number(day,7);
        if(!d.keep().isEmpty() && d.keep().size()<count)
            throw new IllegalArgumentException("可用日少于目标天数，请核对");
        List<Answer> list=new ArrayList<>();
        list.add(new Answer(WEEK,monday.toString()));
        if(!GOAL.choices.contains(d.text()))return list;
        list.add(new Answer(GOAL,d.text()));
        list.add(new Answer(EXPERIENCE,"不确定"));
        if(d.value().isEmpty() || d.keep().isEmpty())return list;
        var availability=new Answer(AVAILABILITY,d.value());
        for(String n:d.keep())availability.days.add(Integer.parseInt(n)-1);
        list.add(availability);
        if(d.minutes()==0)return list;
        list.add(new Answer(DURATION,String.valueOf(d.minutes())));
        var allowed=new Answer(EQUIPMENT);
        for(var e:Training.search(s,"",null,null))allowed.items.add(e.equipment);
        if(allowed.items.isEmpty())return list;
        list.add(allowed);
        list.add(new Answer(STYLE,"请教练安排"));
        list.add(new Answer(EXCLUSIONS));
        return list;
    }
}
