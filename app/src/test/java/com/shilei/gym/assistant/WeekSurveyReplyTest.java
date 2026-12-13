package com.shilei.gym.assistant;

import com.shilei.gym.agent.WeekSurvey;
import com.shilei.gym.agent.WeekSurvey.Answer;
import java.time.LocalDate;
import java.util.List;
import org.junit.Test;
import static com.shilei.gym.agent.WeekSurvey.Key.*;
import static org.junit.Assert.*;

public class WeekSurveyReplyTest {
    private final LocalDate today = LocalDate.of(2026,12,30);
    @Test public void firstCommandOnlyFillsUnansweredFields() {
        String command = "帮我安排一周增肌训练，每周四天";
        var empty = new WeekSurvey(List.of());
        var seed = WeekSurveyReply.seed(command, empty);
        assertEquals("增肌", seed.goal());
        assertEquals("4", seed.days());
        assertEquals("3", WeekSurveyReply.seed("请给我规划下周力量训练计划，每周 3 天", empty).days());
        assertEquals("提高力量", WeekSurveyReply.seed("请给我规划下周力量训练计划，每周 3 天", empty).goal());
        var existing = new WeekSurvey(List.of(new Answer(GOAL,"保持状态"), new Answer(AVAILABILITY,"2")));
        assertNull(WeekSurveyReply.seed(command,existing).goal());
        assertNull(WeekSurveyReply.seed(command,existing).days());
        assertNull(WeekSurveyReply.seed("每周四天适合增肌吗？", empty).goal());
        assertNull(WeekSurveyReply.seed("帮我安排一周增肌训练，每周四天或五天", empty).days());
        assertNull(WeekSurveyReply.seed("帮我安排一周减脂训练，每周三天", empty).goal());
        assertNull(WeekSurveyReply.seed(null,empty).days());
    }

    @Test public void typedAnswerIsScopedToDisplayedChoiceOrderAndQuestion() {
        assertEquals("增肌",WeekSurveyReply.answer(GOAL,"第二个",today).value);
        assertEquals("规律训练",WeekSurveyReply.answer(EXPERIENCE,"第二个吧",today).value);
        assertEquals("请教练安排",WeekSurveyReply.answer(STYLE,"选第4项",today).value);
        assertEquals("增肌",WeekSurveyReply.answer(GOAL,"我想增肌",today).value);
        assertEquals("30",WeekSurveyReply.answer(DURATION,"30 分钟",today).value);
        assertEquals("45",WeekSurveyReply.answer(DURATION,"每次最多45分钟",today).value);
        assertEquals("30",WeekSurveyReply.answer(DURATION,"半小时",today).value);
        assertEquals("2027-01-04",WeekSurveyReply.answer(WEEK,"第一个",today).value);
        assertEquals("2026-12-28",WeekSurveyReply.answer(WEEK,"本周",today).value);
        assertEquals("3",WeekSurveyReply.answer(AVAILABILITY,"每周三天",today).value);
        assertNull(WeekSurveyReply.answer(GOAL,"30 分钟",today));
        assertNull(WeekSurveyReply.answer(GOAL,"为什么想增肌？",today));
        assertNull(WeekSurveyReply.answer(DURATION,"上次训练30分钟",today));
        assertNull(WeekSurveyReply.answer(EXISTING,"第二个",today));
        assertNull(WeekSurveyReply.answer(EQUIPMENT,"第二个",today));
        assertThrows(IllegalArgumentException.class,()->WeekSurveyReply.answer(STYLE,"第5个",today));
        assertThrows(IllegalArgumentException.class,()->WeekSurveyReply.answer(DURATION,"301 分钟",today));
    }
}
