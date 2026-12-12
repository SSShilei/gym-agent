package com.shilei.gym.agent;

import java.util.*;
import java.util.regex.*;

/** Candidates require an unambiguous, explicit and independently verifiable long-term instruction. */
public final class PreferenceRules {
    private PreferenceRules() {}
    private static final Pattern INTENT = Pattern.compile(
            "(?:以后|今后|往后|长期|从今起)([^。；，！？\\n]{0,35}?)(半小时|[1-9][0-9]{0,2}\\s*分钟)");
    private static final Pattern UNSAFE = Pattern.compile("今天|本次|这次|临时|不要|取消|不再|别|改回|下周|明天|如果|假如|本周|仅限|到期|周[一二三四五六日天]|星期|每周|休息|热身");

    public record Value(String scope, int minutes) {}

    /** A proposed value is only returned when it matches the original instruction and is new. */
    public static Optional<Value> verify(String instruction, Value proposed, Collection<Value> existing) {
        if (proposed == null || proposed.minutes < 1 || proposed.minutes > 300
                || existing.contains(proposed)) return Optional.empty();
        Matcher m = INTENT.matcher(instruction);
        if (!m.find() || UNSAFE.matcher(instruction).find()) return Optional.empty();
        String clause = m.group(1);
        String scope = clause.contains("工作日") ? "weekdays" : clause.contains("周末") ? "weekends"
                : clause.contains("每天") || clause.contains("每次") || clause.contains("都") ? "all" : "";
        if (clause.contains("工作日") && clause.contains("周末")) return Optional.empty();
        int minutes = "半小时".equals(m.group(2)) ? 30 : Integer.parseInt(m.group(2).replaceAll("\\D",""));
        if (m.find() || scope.isEmpty() || !scope.equals(proposed.scope) || proposed.minutes != minutes)
            return Optional.empty();
        return Optional.of(proposed);
    }
}
