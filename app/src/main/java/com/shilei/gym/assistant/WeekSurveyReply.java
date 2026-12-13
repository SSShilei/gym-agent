package com.shilei.gym.assistant;

import com.shilei.gym.agent.WeekSurvey;
import com.shilei.gym.agent.WeekSurvey.Answer;
import com.shilei.gym.agent.WeekSurvey.Key;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.regex.Pattern;
import static com.shilei.gym.agent.WeekSurvey.Key.*;
import static com.shilei.gym.assistant.WeekPlanner.check;

/** Offline, exact replies to the displayed question. Never infer consent, availability or date permissions. */
final class WeekSurveyReply {
    private WeekSurveyReply() {}
    record Seed(String goal, String days) {}
    private static final Pattern FIRST = Pattern.compile(
            "(?:请)?(?:帮我|给我|我想|我要|麻烦|我)?(?:安排|制定|生成|规划|排)(?:一下|一个)?"
            + "(?:一周|本周|这周|下周)(增肌|力量|减脂|耐力)?训练(?:计划)?[，,]每周([一二三四五六七1-7])天");
    private static final Pattern DAYS = Pattern.compile("(?:每周|这周|一周)?(?:练)?([一二三四五六七1-7])天");
    private static final Pattern MINUTES = Pattern.compile("(?:每次|我)?(?:最多|只有|可以练|练)?([0-9]{1,3})(?:分钟)?");
    private static String compact(String input) {
        return input == null ? "" : input.replaceAll("\\s+","").replaceFirst("[吧。!！]$","");
    }
    private static String dayCount(String token) {
        int index="一二三四五六七".indexOf(token);
        return index<0?token:String.valueOf(index+1);
    }
    static Seed seed(String command, WeekSurvey survey) {
        var match=FIRST.matcher(compact(command));
        if(!match.matches())return new Seed(null,null);
        String goal=match.group(1);
        if("力量".equals(goal))goal="提高力量";
        if(goal==null || !GOAL.choices.contains(goal) || survey.get(GOAL)!=null)goal=null;
        return new Seed(goal,survey.get(AVAILABILITY)==null?dayCount(match.group(2)):null);
    }

    static Answer answer(Key question, String input, LocalDate today) {
        String text=compact(input);
        if(question==DURATION) {
            if("半小时".equals(text))return new Answer(question,"30");
            if("一小时".equals(text)||"一个小时".equals(text))return new Answer(question,"60");
            var minutes=MINUTES.matcher(text);
            if(!minutes.matches())return null;
            return new Answer(question,String.valueOf(WeekSurvey.number(minutes.group(1),300)));
        }
        if(question==AVAILABILITY) {
            var days=DAYS.matcher(text);
            return days.matches()?new Answer(question,dayCount(days.group(1))):null;
        }
        if(question==EXCLUSIONS && text.matches("没有|没有排除项|不排除|无"))return new Answer(question);
        if(question!=WEEK && question!=GOAL && question!=EXPERIENCE && question!=STYLE)return null;
        var pick=WeekFollowUp.parse(text);
        int ordinal=pick.kind()==WeekFollowUp.Kind.PICK?pick.number():0;
        if(question==WEEK) {
            LocalDate monday=today.with(DayOfWeek.MONDAY);
            if(ordinal==1 || "下周".equals(text))return new Answer(WEEK,monday.plusWeeks(1).toString());
            if(ordinal==2 || text.matches("本周|这周|本周剩余"))return new Answer(WEEK,monday.toString());
            check(ordinal==0,"其他日期请点「选择未来周」");
            return null;
        }
        if(question==GOAL) {
            text=text.replaceFirst("^(?:我想|我要|我的目标是|目标是)","");
            if("力量".equals(text))text="提高力量";
        }
        // The last two style entries require a separate template or per-day selection.
        int count=question==STYLE?4:question.choices.size();
        check(ordinal<=count,"请按当前题目的选项选择");
        if(ordinal>0)return new Answer(question,question.choices.get(ordinal-1));
        return question.choices.subList(0,count).contains(text)?new Answer(question,text):null;
    }
}
