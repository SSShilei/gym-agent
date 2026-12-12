package com.shilei.gym.agent;

import static org.junit.Assert.*;
import static com.shilei.gym.agent.WeekSurvey.Key.*;
import com.shilei.gym.agent.WeekSurvey.Answer;
import org.junit.Test;
import java.time.LocalDate;
import java.util.Collections;

public class WeekSurveyTest {
    private static final LocalDate TODAY = LocalDate.parse("2026-12-28");
    @Test public void stableResumeRefusesSkippingAndRechecksDatesAcrossYear() {
        WeekSurvey form = new WeekSurvey(Collections.emptyList());
        assertThrows(IllegalArgumentException.class, () -> answer(form, new Answer(STYLE, "全身")));
        answer(form, new Answer(WEEK, TODAY.toString()));
        assertEquals("2027-01-03", form.date(6).toString());
        answer(form, new Answer(GOAL, "提高力量"));
        answer(form, new Answer(EXPERIENCE, "不确定"));
        WeekSurvey resumed = new WeekSurvey(form.all());
        assertEquals(AVAILABILITY, resumed.next(false));
        Answer days = new Answer(AVAILABILITY, "1");
        days.required.add(2);
        assertThrows(IllegalArgumentException.class, () -> answer(resumed, days));
        days.days.add(2);
        answer(resumed, days);
        answer(resumed, new Answer(WEEK, TODAY.plusWeeks(1).toString()));
        assertNull(resumed.get(AVAILABILITY));
        assertEquals(AVAILABILITY, resumed.next(false));
    }
    private void answer(WeekSurvey s, Answer a) {
        s.submit(a, TODAY, Collections.emptySet(), 1);
    }
    @Test public void fixedVocabularyLimitsAndPastWeeks() {
        WeekSurvey form = new WeekSurvey(Collections.emptyList());
        assertThrows(IllegalArgumentException.class, () -> answer(form, new Answer(WEEK, "2026-12-21")));
        answer(form, new Answer(WEEK, TODAY.toString()));
        assertThrows(IllegalArgumentException.class, () -> answer(form, new Answer(GOAL, "未知")));
        assertThrows(IllegalArgumentException.class, () -> WeekSurvey.number("301", 300));
        assertThrows(IllegalArgumentException.class, () -> WeekSurvey.number("0", 7));
    }
}
