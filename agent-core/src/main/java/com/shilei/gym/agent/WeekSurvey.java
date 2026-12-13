package com.shilei.gym.agent;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;

/** Local-only questionnaire. The server never decides the current question or date permissions. */
public final class WeekSurvey {
    public static final int VERSION = 1;
    public enum Key {
        WEEK("你想从哪一周开始练？"),
        GOAL("这一周，你最想达成什么目标？", "提高力量", "增肌", "建立习惯", "保持状态", "一般体能"),
        EXPERIENCE("最近的训练状态更像哪一种？", "刚开始", "规律训练", "自主编排", "重新开始", "不确定"),
        AVAILABILITY("想练几天？哪几天有空？"),
        DURATION("算上热身和休息，每次能练多久？"),
        EQUIPMENT("你会在哪儿练？能用哪些器械？"),
        STYLE("不同训练日，你想怎么分配部位？", "全身", "上下肢", "胸、背、肩、腿分日", "请教练安排", "自定义安排", "沿用模板"),
        EXCLUSIONS("有哪些动作或器械想先跳过？"),
        EXISTING("这周已有计划，哪些天要保留？");
        public final String prompt;
        public final List<String> choices;
        Key(String prompt, String... choices) {
            this.prompt = prompt;
            this.choices = Collections.unmodifiableList(Arrays.asList(choices));
        }
    }

    public static final class Answer {
        public Key key;
        public String value = "";
        public Set<String> items = new LinkedHashSet<>();
        public Set<Integer> days = new LinkedHashSet<>(), required = new LinkedHashSet<>();
        public Map<Integer,String> overrides = new LinkedHashMap<>();
        public long version, updated;
        public Answer(Key key) { this.key = key; }
        public Answer(Key key, String value) { this(key); this.value = value; }
    }

    private final Map<Key, Answer> answers = new EnumMap<>(Key.class);
    public WeekSurvey(Collection<Answer> stored) {
        for (Answer answer : stored) answers.put(answer.key, answer);
    }
    public Answer get(Key key) { return answers.get(key); }
    public String value(Key key) { return get(key).value; }
    public Collection<Answer> all() { return Collections.unmodifiableCollection(answers.values()); }
    public LocalDate date(int index) { return LocalDate.parse(value(Key.WEEK)).plusDays(index); }
    public Key next(boolean conflicts) {
        for (Key key : Key.values())
            if (!answers.containsKey(key) && (conflicts || key != Key.EXISTING)) return key;
        return null;
    }

    public void submit(Answer a, LocalDate today, Set<Integer> conflicts, long now) {
        if (!answers.containsKey(a.key) && next(!conflicts.isEmpty()) != a.key)
            throw new IllegalArgumentException("请按顺序回答");
        for (int day : a.days) checkIndex(day);
        for (int day : a.overrides.keySet()) checkIndex(day);
        if (!a.key.choices.isEmpty() && !a.key.choices.contains(a.value))
            throw new IllegalArgumentException("请选择列出的答案");
        switch (a.key) {
            case WEEK -> {
                LocalDate monday = LocalDate.parse(a.value);
                if (monday.getDayOfWeek() != DayOfWeek.MONDAY || monday.plusDays(6).isBefore(today))
                    throw new IllegalArgumentException("请选择本周或未来的周一");
                answers.remove(Key.AVAILABILITY);
                answers.remove(Key.DURATION);
                answers.remove(Key.EQUIPMENT);
                answers.remove(Key.STYLE);
            }
            case AVAILABILITY -> {
                int target = number(a.value, 7);
                if (!a.days.containsAll(a.required) || a.required.size() > target)
                    throw new IllegalArgumentException("必练日期须可用，且不超过目标天数");
                if (answers.containsKey(Key.STYLE)
                        && !a.days.containsAll(get(Key.STYLE).overrides.keySet())) answers.remove(Key.STYLE);
                for (Key key : Arrays.asList(Key.DURATION, Key.EQUIPMENT))
                    if (answers.containsKey(key) && !a.days.containsAll(get(key).overrides.keySet())) answers.remove(key);
            }
            case DURATION -> {
                number(a.value, 300);
                for (String minutes : a.overrides.values()) number(minutes, 300);
            }
            case EQUIPMENT -> {
                if (a.items.isEmpty()) throw new IllegalArgumentException("请选择至少一种器械或徒手");
            }
            case STYLE -> {
                if ("自定义安排".equals(a.value) && a.overrides.isEmpty())
                    throw new IllegalArgumentException("请为指定日期选择训练部位");
                if ("沿用模板".equals(a.value) && a.items.size() != 1)
                    throw new IllegalArgumentException("请选择一份模板");
            }
            case EXISTING -> {
                if (!conflicts.containsAll(a.days)) throw new IllegalArgumentException("日期已锁定，请重新核对");
            }
            default -> { }
        }
        if (a.key != Key.EXISTING) answers.remove(Key.EXISTING);
        Answer previous = answers.get(a.key);
        a.updated = now;
        a.version = previous == null ? 1 : previous.version + 1;
        answers.put(a.key, a);
    }

    private static void checkIndex(int index) {
        if (index < 0 || index > 6) throw new IllegalArgumentException("日期超出本周");
    }
    public static int number(String value, int max) {
        if (value != null && value.matches("[1-9][0-9]{0,2}") && Integer.parseInt(value) <= max)
            return Integer.parseInt(value);
        throw new IllegalArgumentException("请输入 1 到 " + max + " 之间的整数");
    }
}
